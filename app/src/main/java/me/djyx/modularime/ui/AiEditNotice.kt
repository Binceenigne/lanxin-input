package me.djyx.modularime.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.PopupWindow
import android.widget.TextView
import me.djyx.modularime.core.AiNoticePreferences
import me.djyx.modularime.core.AiNoticePlacement

/** Resolve the first anchor before revealing; a fallback never jumps to a late caret. */
class AiEditNotice(private val timeoutMillis:Int?=null) {
    private val handler=Handler(Looper.getMainLooper())
    private var popup:PopupWindow?=null
    private var cleanup:(()->Unit)?=null
    private var cursorRequested=false
    private var cursorMissing:(()->Unit)?=null
    private var reposition:(()->Unit)?=null
    val showing get()=popup?.isShowing==true
    val active get()=cleanup!=null
    val wantsCursor get()=active&&cursorRequested
    fun cursorUnavailable(){cursorMissing?.invoke()}
    fun cursorChanged(){reposition?.invoke()}
    fun dismiss(){cleanup?.invoke()}

    fun show(root:KeyboardRoot,message:String,undo:()->Unit,expired:()->Unit,closed:()->Unit={},cursorResolved:()->Unit={}):Boolean {
        dismiss()
        if(!root.prefs.flag("aiUndoBadge",true)||!root.isAttachedToWindow||!root.isShown||root.windowToken==null)return false
        val requested=AiNoticePreferences.position(root.prefs.text("aiUndoPosition","caret"))
        val configuredDuration=timeoutMillis?:AiNoticePreferences.duration(root.prefs.number("aiUndoDuration",AiNoticePreferences.DEFAULT_DURATION))
        val animate=root.prefs.flag("aiUndoFade",true)&&root.prefs.flag("animations",true)&&android.animation.ValueAnimator.areAnimatorsEnabled()
        var resolved:AiNoticePreferences.Position?=requested.takeUnless {it==AiNoticePreferences.Position.CARET}
        val action=TextView(root.context).apply {
            this.text="撤销";textSize=10f;gravity=Gravity.CENTER;includeFontPadding=false
            contentDescription="$message，撤销本次 AI 输入或替换";tag="ai_edit_undo";isClickable=true;isFocusable=true
            accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val content=FrameLayout(root.context).apply {tag="ai_edit_notice";addView(action,FrameLayout.LayoutParams(-1,-1))}
        fun appearance(){
            val theme=root.theme
            val face=theme.accent or 0xff000000L
            action.setTextColor(me.djyx.modularime.core.ThemeContrast.textOn(face).toInt())
            fun shape(color:Int)=GradientDrawable().apply {cornerRadius=0f;setColor(color)}
            action.background=RippleDrawable(ColorStateList.valueOf(0x33ffffff),shape(face.toInt()),shape(Color.WHITE))
        }
        appearance()
        val window=PopupWindow(content,root.dp(36),root.dp(20),false).apply {
            isTouchable=true;isOutsideTouchable=false;setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT));elevation=0f;animationStyle=0
            inputMethodMode=PopupWindow.INPUT_METHOD_NOT_NEEDED
            if(Build.VERSION.SDK_INT>=29){setIsLaidOutInScreen(true);setIsClippedToScreen(true);setTouchModal(false)}
        }
        val token=root.windowToken;val tree=root.viewTreeObserver
        var isClosed=false;var consumed=false;var bounds:Rect?=null
        lateinit var listener:ViewTreeObserver.OnPreDrawListener
        lateinit var attachment:View.OnAttachStateChangeListener
        lateinit var timeout:Runnable
        lateinit var fade:Runnable
        lateinit var caretWait:Runnable
        var durationMillis=configuredDuration.coerceAtLeast(1)
        var expiresAt=0L
        fun close(){
            if(isClosed)return
            isClosed=true;handler.removeCallbacks(timeout);handler.removeCallbacks(caretWait);handler.removeCallbacks(fade);content.removeCallbacks(fade);root.removeOnAttachStateChangeListener(attachment)
            if(tree.isAlive)tree.removeOnPreDrawListener(listener)
            window.setOnDismissListener(null);window.dismiss()
            if(popup===window){popup=null;cleanup=null;cursorRequested=false;cursorMissing=null;reposition=null}
            if(!consumed)expired()
            closed()
        }
        fun position(fallback:Boolean=false):Boolean {
            if(!root.prefs.flag("aiUndoBadge",true)||!root.isAttachedToWindow||!root.isShown||root.windowToken!=token)return false
            val frame=Rect();root.getWindowVisibleDisplayFrame(frame)
            if(frame.isEmpty)return false
            val anchor=root.aiNoticeAnchorView;val location=IntArray(2);anchor.getLocationOnScreen(location)
            val width=minOf(root.dp(36),frame.width()).coerceAtLeast(1)
            val height=minOf(root.dp(20),frame.height()).coerceAtLeast(1)
            val baseline=location[1]+if(anchor===root.candidateContentView)0 else anchor.height
            val candidate=IntArray(2);root.candidateContentView.getLocationOnScreen(candidate)
            val caret=root.aiNoticeCaret
            // Some IME windows expose only their own visible frame; caret coordinates
            // are screen-relative and use the safe physical display instead.
            val screen=Rect(0,0,root.resources.displayMetrics.widthPixels,root.resources.displayMetrics.heightPixels)
            if(Build.VERSION.SDK_INT>=30)root.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())?.let {
                screen.set(it.left,it.top,screen.right-it.right,screen.bottom-it.bottom)
            }
            val viewport=if((resolved?:requested)==AiNoticePreferences.Position.CARET&&caret!=null)screen else frame
            fun area(value:Rect)=AiNoticePlacement.Bounds(value.left,value.top,value.right,value.bottom)
            val lane=AiNoticePlacement.Bounds(location[0],location[1],location[0]+anchor.width,baseline)
            var placed=AiNoticePlacement.place(area(viewport),lane,candidate[1],caret?.let(::area),width,height,root.dp(4),root.dp(3),resolved?:requested)
            if(resolved==null){
                if(placed.atCaret)resolved=AiNoticePreferences.Position.CARET
                else if(fallback){
                    resolved=AiNoticePreferences.Position.LEFT;cursorRequested=false
                    placed=AiNoticePlacement.place(area(frame),lane,candidate[1],null,width,height,root.dp(4),root.dp(3),AiNoticePreferences.Position.LEFT)
                    cursorResolved()
                }else return true // Still waiting: no popup and no lifetime timer yet.
            }
            if(resolved==AiNoticePreferences.Position.CARET&&!placed.atCaret)return false
            val left=placed.x;val top=placed.y
            val next=Rect(left,top,left+width,top+height)
            if(bounds!=next){
                bounds=next
                val origin=IntArray(2)
                if(Build.VERSION.SDK_INT<29){val screen=IntArray(2);root.rootView.getLocationOnScreen(screen);root.rootView.getLocationInWindow(origin);origin[0]=screen[0]-origin[0];origin[1]=screen[1]-origin[1]}
                if(window.isShowing)window.update(left-origin[0],top-origin[1],width,height)
                else {
                    window.width=width;window.height=height;window.showAtLocation(root,Gravity.TOP or Gravity.LEFT,left-origin[0],top-origin[1])
                    handler.removeCallbacks(caretWait)
                    val manager=root.context.getSystemService(AccessibilityManager::class.java)
                    durationMillis=if(Build.VERSION.SDK_INT>=29&&manager!=null)manager.getRecommendedTimeoutMillis(configuredDuration,AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS).coerceAtLeast(configuredDuration)else configuredDuration
                    durationMillis=durationMillis.coerceAtLeast(1);expiresAt=SystemClock.uptimeMillis()+durationMillis
                    if(animate)content.postOnAnimation(fade)
                    handler.postDelayed(timeout,durationMillis.toLong())
                }
            }
            return true
        }
        timeout=Runnable {close()}
        fade=Runnable {
            if(!isClosed){
                val remaining=expiresAt-SystemClock.uptimeMillis()
                if(remaining<=0)close()
                else {content.alpha=(remaining.toFloat()/durationMillis).coerceIn(0f,1f);content.postOnAnimation(fade)}
            }
        }
        listener=ViewTreeObserver.OnPreDrawListener {if(!runCatching {position()}.getOrDefault(false))close();true}
        attachment=object:View.OnAttachStateChangeListener {override fun onViewAttachedToWindow(v:View){};override fun onViewDetachedFromWindow(v:View){close()}}
        val accept=View.OnClickListener {if(!isClosed){root.feedback.tap(action);consumed=true;close();undo()}}
        action.setOnClickListener(accept);content.setOnClickListener(accept)
        caretWait=Runnable {if(!isClosed&&!runCatching {position(fallback=true)}.getOrDefault(false))close()}
        popup=window;cleanup=::close;cursorRequested=requested==AiNoticePreferences.Position.CARET
        cursorMissing={if(!isClosed&&resolved==null){handler.removeCallbacks(caretWait);caretWait.run()}}
        reposition={if(!isClosed&&!runCatching {position()}.getOrDefault(false))close()}
        window.setOnDismissListener {close()};root.addOnAttachStateChangeListener(attachment);tree.addOnPreDrawListener(listener)
        if(!runCatching {position()}.getOrDefault(false)){close();return false}
        if(resolved==null)handler.postDelayed(caretWait,AiNoticePreferences.CURSOR_WAIT_MILLIS)
        return true
    }
}

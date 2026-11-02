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
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView

/** A tappable, non-focus-taking toast inside the native IME. It never resizes the
 * keyboard or changes the host editor's cursor, unlike an Activity/dialog. */
class AiEditNotice(private val timeoutMillis:Int=8_000) {
    private val handler=Handler(Looper.getMainLooper())
    private var popup:PopupWindow?=null
    private var cleanup:(()->Unit)?=null
    val showing get()=popup?.isShowing==true
    fun dismiss(){cleanup?.invoke()}

    fun show(root:KeyboardRoot,message:String,undo:()->Unit,expired:()->Unit):Boolean {
        dismiss()
        if(!root.isAttachedToWindow||!root.isShown||root.windowToken==null)return false
        val text=root.label(message,14f).apply {setPadding(root.dp(12),0,root.dp(4),0);accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE}
        val action=TextView(root.context).apply {
            this.text="撤销";textSize=14f;gravity=Gravity.CENTER;minWidth=root.dp(60);minHeight=root.dp(44)
            contentDescription="撤销本次 AI 输入或替换";tag="ai_edit_undo";isClickable=true;isFocusable=true
        }
        val content=LinearLayout(root.context).apply {tag="ai_edit_notice";gravity=Gravity.CENTER_VERTICAL;addView(text,LinearLayout.LayoutParams(0,-1,1f));addView(action,LinearLayout.LayoutParams(-2,-1))}
        fun appearance(){
            val theme=root.theme
            content.background=GradientDrawable().apply {cornerRadius=root.dp(8).toFloat();setColor(theme.candidate.toInt());setStroke(root.dp(1),theme.border.toInt())}
            text.setTextColor(theme.label.toInt());action.setTextColor(theme.accent.toInt())
            action.background=RippleDrawable(ColorStateList.valueOf((theme.accent.toInt() and 0xffffff) or 0x24000000),null,ColorDrawable(Color.WHITE))
        }
        appearance()
        val window=PopupWindow(content,root.dp(240),root.dp(44),false).apply {
            isTouchable=true;isOutsideTouchable=false;setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT));elevation=root.dp(4).toFloat();animationStyle=0
            inputMethodMode=PopupWindow.INPUT_METHOD_NOT_NEEDED
            if(Build.VERSION.SDK_INT>=29){setIsLaidOutInScreen(true);setIsClippedToScreen(true);setTouchModal(false)}
        }
        val token=root.windowToken;val tree=root.viewTreeObserver
        var closed=false;var consumed=false;var bounds:Rect?=null
        lateinit var listener:ViewTreeObserver.OnPreDrawListener
        lateinit var attachment:View.OnAttachStateChangeListener
        lateinit var timeout:Runnable
        fun close(){
            if(closed)return
            closed=true;handler.removeCallbacks(timeout);root.removeOnAttachStateChangeListener(attachment)
            if(tree.isAlive)tree.removeOnPreDrawListener(listener)
            window.setOnDismissListener(null);window.dismiss()
            if(popup===window){popup=null;cleanup=null}
            if(!consumed)expired()
        }
        fun position():Boolean {
            if(!root.isAttachedToWindow||!root.isShown||root.windowToken!=token)return false
            val frame=Rect();root.getWindowVisibleDisplayFrame(frame)
            if(frame.isEmpty)return false
            val anchor=root.candidateContentView;val location=IntArray(2);anchor.getLocationOnScreen(location)
            val width=minOf(root.dp(320),maxOf(root.dp(180),anchor.width),frame.width()-root.dp(16)).coerceAtLeast(1)
            val height=minOf(root.dp(44),frame.height()).coerceAtLeast(1)
            val left=(location[0]+(anchor.width-width)/2).coerceIn(frame.left,(frame.right-width).coerceAtLeast(frame.left))
            val above=location[1]-height-root.dp(2)
            val top=(if(above>=frame.top)above else location[1]+anchor.height+root.dp(2)).coerceIn(frame.top,(frame.bottom-height).coerceAtLeast(frame.top))
            val next=Rect(left,top,left+width,top+height)
            if(bounds!=next){
                bounds=next
                val origin=IntArray(2)
                if(Build.VERSION.SDK_INT<29){val screen=IntArray(2);root.rootView.getLocationOnScreen(screen);root.rootView.getLocationInWindow(origin);origin[0]=screen[0]-origin[0];origin[1]=screen[1]-origin[1]}
                if(window.isShowing)window.update(left-origin[0],top-origin[1],width,height)
                else {window.width=width;window.height=height;window.showAtLocation(root,Gravity.TOP or Gravity.LEFT,left-origin[0],top-origin[1])}
            }
            return true
        }
        timeout=Runnable {close()}
        listener=ViewTreeObserver.OnPreDrawListener {if(!runCatching {position()}.getOrDefault(false))close();true}
        attachment=object:View.OnAttachStateChangeListener {override fun onViewAttachedToWindow(v:View){};override fun onViewDetachedFromWindow(v:View){close()}}
        action.setOnClickListener {root.feedback.tap(action);consumed=true;close();undo()}
        if(!runCatching {position()}.getOrDefault(false)){close();return false}
        popup=window;cleanup=::close;window.setOnDismissListener {close()};root.addOnAttachStateChangeListener(attachment);tree.addOnPreDrawListener(listener)
        val manager=root.context.getSystemService(AccessibilityManager::class.java)
        val timeoutMs=if(Build.VERSION.SDK_INT>=29&&manager!=null)manager.getRecommendedTimeoutMillis(timeoutMillis,AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS).coerceAtLeast(timeoutMillis)else timeoutMillis
        handler.postDelayed(timeout,timeoutMs.toLong());return true
    }
}

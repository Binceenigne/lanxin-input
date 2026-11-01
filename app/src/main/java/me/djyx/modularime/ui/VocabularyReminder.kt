package me.djyx.modularime.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Point
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import me.djyx.modularime.core.ThemeContrast
import me.djyx.modularime.core.ThemeTokens
import java.time.LocalDate
import java.util.WeakHashMap

/** A local reminder inside the existing ghost strip. Scheduling and opening the App belong to the caller. */
class VocabularyReminder(private val timeoutMillis:Long=6_000L,private val currentDay:()->Long={LocalDate.now().toEpochDay()}) {
    companion object {
        // Transient day buckets prevent repeated banners without suppressing a later week's review.
        private val shownRoots=WeakHashMap<KeyboardRoot,Long>()
        private const val CHECK_INTERVAL=200L
    }
    private val handler=Handler(Looper.getMainLooper())
    private var active:Display?=null
    val showing:Boolean get()=active?.popup?.isShowing==true

    /** Main thread only. False means no UI appeared and neither callback has been called. */
    fun show(root:KeyboardRoot,onReview:()->Unit,onLater:()->Unit):Boolean {
        check(Looper.myLooper()==Looper.getMainLooper())
        val day=currentDay()
        if(shownRoots[root]==day||!eligible(root))return false
        val bounds=placement(root)?:return false
        dismiss()
        // Callbacks may themselves open another reminder or window.
        if(active!=null||!eligible(root))return false
        val token=root.windowToken?:return false
        lateinit var display:Display
        val content=ReminderView(root,{finish(display,true)},{finish(display,false)})
        val popup=PopupWindow(content,bounds.width(),bounds.height(),false).apply {
            isFocusable=false;isTouchable=true;isOutsideTouchable=true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT));elevation=0f;animationStyle=0
            inputMethodMode=PopupWindow.INPUT_METHOD_NOT_NEEDED
            if(Build.VERSION.SDK_INT>=29){setIsLaidOutInScreen(true);setIsClippedToScreen(true);setTouchModal(false)}
        }
        display=Display(root,popup,content,token,bounds,onReview,onLater)
        active=display
        popup.setTouchInterceptor {_,event->if(event.actionMasked==MotionEvent.ACTION_OUTSIDE)finish(display,false);false}
        val position=windowPosition(root,bounds)
        val appeared=runCatching {popup.showAtLocation(root,Gravity.TOP or Gravity.LEFT,position.first,position.second);popup.isShowing}.getOrDefault(false)
        if(!appeared){finish(display,null);return false}
        shownRoots[root]=day
        popup.setOnDismissListener {finish(display,false)}
        root.addOnAttachStateChangeListener(display.attachment)
        display.tree.addOnPreDrawListener(display.preDraw)
        handler.postDelayed(display.tick,minOf(CHECK_INTERVAL,display.remaining()))
        return true
    }

    /** Counts an actually displayed reminder as Later, once, and removes all listeners/timers. */
    fun dismiss(){
        if(Looper.myLooper()!=Looper.getMainLooper()){handler.post {dismiss()};return}
        finish(active,false)
    }

    private fun eligible(root:KeyboardRoot)=root.isAttachedToWindow&&root.windowToken!=null&&root.isShown&&
        root.windowVisibility==View.VISIBLE&&!root.hardwareMode&&!root.floatingMode&&!root.captureCompact&&root.panel.isEmpty()&&
        root.keyboardContentView.isShown&&root.lastFrame.raw.isEmpty()&&root.lastFrame.preedit.isEmpty()&&
        root.preedit.text.isNullOrEmpty()&&root.ai.text.isNullOrEmpty()

    /** Screen coordinates, wholly inside this IME and above its unchanged candidate/toolbar slot. */
    private fun placement(root:KeyboardRoot):Rect? {
        val visible=visibleScreenRect(root)?:return null
        val frame=Rect();root.getWindowVisibleDisplayFrame(frame)
        if(!frame.isEmpty&&!visible.intersect(frame))return null
        val body=visibleScreenRect(root.keyboardContentView)?:return null
        val origin=IntArray(2);root.getLocationOnScreen(origin)
        val left=maxOf(visible.left,body.left)+root.dp(6)
        val right=minOf(visible.right,body.right)-root.dp(6)
        val width=minOf(right-left,root.dp(480))
        val top=maxOf(visible.top,origin[1])
        val bottom=minOf(visible.bottom,origin[1]+root.solidTop)
        val height=minOf(bottom-top,root.dp(40))
        if(width<root.dp(176)||height<root.dp(36))return null
        val start=left+(right-left-width)/2
        return Rect(start,bottom-height,start+width,bottom)
    }

    private fun visibleScreenRect(view:View):Rect? {
        val rect=Rect();val global=Point()
        if(!view.getGlobalVisibleRect(rect,global))return null
        val screen=IntArray(2);view.getLocationOnScreen(screen)
        rect.offset(screen[0]-global.x,screen[1]-global.y)
        return rect
    }

    private fun windowPosition(root:KeyboardRoot,bounds:Rect):Pair<Int,Int> {
        if(Build.VERSION.SDK_INT>=29)return bounds.left to bounds.top
        val screen=IntArray(2);val window=IntArray(2)
        root.rootView.getLocationOnScreen(screen);root.rootView.getLocationInWindow(window)
        return bounds.left-screen[0]+window[0] to bounds.top-screen[1]+window[1]
    }

    private fun recommendedTimeout(root:KeyboardRoot):Long {
        val original=timeoutMillis.coerceIn(1L,60_000L).toInt()
        val manager=root.context.getSystemService(AccessibilityManager::class.java)
        return if(Build.VERSION.SDK_INT>=29&&manager!=null)manager.getRecommendedTimeoutMillis(original,
            AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS).coerceAtLeast(original).toLong()else original.toLong()
    }

    private fun maintain(display:Display):Boolean {
        if(active!==display)return false
        if(!eligible(display.root)||display.root.windowToken!=display.token){finish(display,false);return false}
        val next=placement(display.root)
        if(next==null){finish(display,false);return false}
        if(next!=display.bounds){
            display.bounds.set(next)
            val position=windowPosition(display.root,next)
            if(runCatching {display.popup.update(position.first,position.second,next.width(),next.height())}.isFailure){finish(display,false);return false}
        }
        if(display.theme!=display.root.theme){display.theme=display.root.theme;display.content.appearance(display.theme)}
        return true
    }

    private fun finish(display:Display?,review:Boolean?) {
        if(display==null||active!==display)return
        active=null
        handler.removeCallbacks(display.tick)
        display.root.removeOnAttachStateChangeListener(display.attachment)
        if(display.tree.isAlive)display.tree.removeOnPreDrawListener(display.preDraw)
        display.popup.setOnDismissListener(null)
        display.popup.setTouchInterceptor(null)
        display.popup.dismiss()
        if(review==true)display.onReview()else if(review==false)display.onLater()
    }

    private inner class Display(val root:KeyboardRoot,val popup:PopupWindow,val content:ReminderView,val token:IBinder,
                                val bounds:Rect,val onReview:()->Unit,val onLater:()->Unit) {
        val tree=root.viewTreeObserver
        var theme=root.theme
        private val deadline=SystemClock.uptimeMillis()+recommendedTimeout(root)
        fun remaining()=(deadline-SystemClock.uptimeMillis()).coerceAtLeast(1L)
        val tick=object:Runnable {override fun run(){
            if(!maintain(this@Display))return
            if(SystemClock.uptimeMillis()>=deadline)finish(this@Display,false)
            else handler.postDelayed(this,minOf(CHECK_INTERVAL,remaining()))
        }}
        val preDraw=ViewTreeObserver.OnPreDrawListener {maintain(this);true}
        val attachment=object:View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view:View){}
            override fun onViewDetachedFromWindow(view:View){finish(this@Display,false)}
        }
    }

    private class ReminderView(private val root:KeyboardRoot,onReview:()->Unit,onLater:()->Unit):LinearLayout(root.context) {
        private val message=TextView(context).apply {
            text="建议整理本周词库";textSize=13f;maxLines=1;ellipsize=TextUtils.TruncateAt.END;includeFontPadding=false
            typeface=Typeface.create("sans-serif",Typeface.NORMAL);gravity=Gravity.CENTER_VERTICAL
            setPadding(root.dp(10),0,root.dp(2),0);isFocusable=false
        }
        private val review=TextView(context).apply {
            text="整理";contentDescription="整理本周词库";textSize=14f;gravity=Gravity.CENTER;includeFontPadding=false
            isClickable=true;isFocusable=true;tag="vocabulary_reminder_review"
            setOnClickListener {onReview()}
            accessibilityDelegate=object:View.AccessibilityDelegate(){override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(host,info);info.className="android.widget.Button"}}
        }
        private val later=ImageButton(context).apply {
            contentDescription="稍后整理词库";isFocusable=true;tag="vocabulary_reminder_later";setPadding(root.dp(10),root.dp(10),root.dp(10),root.dp(10))
            setOnClickListener {onLater()}
        }
        init {
            tag="vocabulary_reminder";orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;isFocusable=false;isClickable=true
            addView(message,LayoutParams(0,-1,1f));addView(review,LayoutParams(root.dp(48),-1));addView(later,LayoutParams(root.dp(40),-1))
            appearance(root.theme)
        }
        fun appearance(theme:ThemeTokens){
            background=GradientDrawable().apply {cornerRadius=root.dp(7).toFloat();setColor(theme.canvas.toInt());setStroke(root.dp(1),theme.border.toInt())}
            message.setTextColor(theme.label.toInt())
            val accent=ThemeContrast.readable(theme.accent,listOf(theme.canvas),4.5).toInt()
            review.setTextColor(accent);review.background=RippleDrawable(ColorStateList.valueOf((accent and 0xffffff) or 0x24000000),null,ColorDrawable(Color.WHITE))
            later.setImageDrawable(LucideIcons.drawable(context,"x",theme.muted.toInt(),root.dp(16)))
            later.background=RippleDrawable(ColorStateList.valueOf((theme.label.toInt() and 0xffffff) or 0x24000000),null,ColorDrawable(Color.WHITE))
        }
    }
}

package me.djyx.modularime.ui
import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs

class KeyView(context:Context,val spec:KeySpec,private val theme:ThemeTokens,private val prefs:AppPrefs,
              private val feedback:Feedback,private val action:(String)->Unit):View(context) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val h=Handler(Looper.getMainLooper())
    private val density=resources.displayMetrics.density
    private var downX=0f;private var downY=0f;private var cursorX=0f
    private var pointer=-1;private var flick=false;private var repeated=false;private var movedCursor=false
    private var held=false;private var visual=0f
    private val repeat=object:Runnable {override fun run(){if(pointer<0)return;repeated=true;action("backspace");feedback.tap(this@KeyView);h.postDelayed(this,65)}}
    private val hold=Runnable {if(pointer>=0 && !flick && !movedCursor && spec.hint.isNotEmpty()){held=true;flick=true;feedback.tap(this,"flick");invalidate()}}
    init {
        isClickable=spec.action!="spacer";isFocusable=isClickable
        contentDescription=when {spec.icon.isNotEmpty()->Layouts.actions[spec.icon]?:when(spec.icon){"space"->"空格";"backspace"->"删除";else->spec.icon};else->spec.label}
        if(spec.hint.isNotEmpty())contentDescription="$contentDescription，上滑输入 ${spec.hint}"
        importantForAccessibility=if(isClickable)IMPORTANT_FOR_ACCESSIBILITY_YES else IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    override fun onInitializeAccessibilityNodeInfo(info:AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(info);info.className="android.widget.Button"}
    private fun transition(value:Float){
        animate().cancel()
        visual=value
        if(prefs.flag("animations",true) && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            animate().scaleX(if(value>0).96f else 1f).scaleY(if(value>0).96f else 1f).setDuration(if(value>0)70 else 100).start()
        }
        invalidate()
    }
    override fun onDraw(c:Canvas){super.onDraw(c);if(spec.action=="spacer")return
        val d=density;val gap=prefs.number("gapDp",2).coerceIn(0,8)*d
        val rect=RectF(gap,gap,width-gap,height-gap)
        val radius=prefs.number("radiusDp",8).coerceIn(0,24)*d
        val style=prefs.text("keyStyle","bare")
        p.style=Paint.Style.FILL
        if(style=="filled" || visual>0){p.color=if(visual>0)((theme.label.toInt() and 0xffffff) or 0x26000000)else theme.fill.toInt();c.drawRoundRect(rect,radius,radius,p)}
        if((style=="outline" || style=="filled") && prefs.number("borderDp",0)>0) {p.style=Paint.Style.STROKE;p.strokeWidth=prefs.number("borderDp",1).coerceIn(1,3)*d;p.color=theme.border.toInt();c.drawRoundRect(rect,radius,radius,p);p.style=Paint.Style.FILL}
        p.textAlign=Paint.Align.CENTER;p.typeface=Typeface.create("sans-serif",Typeface.NORMAL)
        p.color=if(spec.action=="enter")theme.accent.toInt()else theme.label.toInt()
        if(spec.icon.isNotEmpty())LineIcons.draw(c,p,spec.icon,width/2f,height*.57f,if(spec.icon=="space")38*d else 25*d)
        else {
            p.textSize=when {spec.label.length==1->25*d;spec.label.length<=3->18*d;else->15*d}
            val label=if(flick)spec.hint else spec.label
            c.drawText(label,width/2f,height*.60f-(p.ascent()+p.descent())/2,p)
        }
        if(spec.hint.isNotEmpty() && !flick){p.textSize=10*d;p.color=theme.muted.toInt();c.drawText(spec.hint,width/2f,height*.22f,p)}
        if(flick){p.color=theme.accent2.toInt();p.textSize=12*d;c.drawText("↑",width/2f,height*.20f,p)}
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(!isClickable)return false
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN->{pointer=e.getPointerId(0);downX=e.x;downY=e.y;cursorX=e.x;flick=false;held=false;repeated=false;movedCursor=false;transition(1f);feedback.tap(this);parent.requestDisallowInterceptTouchEvent(true)
                if(spec.action=="backspace")h.postDelayed(repeat,360)else if(spec.hint.isNotEmpty() && prefs.flag("longPressHints",true))h.postDelayed(hold,420);return true}
            MotionEvent.ACTION_POINTER_DOWN->{/* Second fingers do not change this key's ownership. */return true}
            MotionEvent.ACTION_MOVE->{val i=e.findPointerIndex(pointer);if(i<0)return true;val x=e.getX(i);val y=e.getY(i)
                if(spec.action=="backspace" && (kotlin.math.abs(x-downX)>50*density || kotlin.math.abs(y-downY)>50*density))h.removeCallbacks(repeat)
                if(spec.action=="space" && kotlin.math.abs(x-downX)>12*density) {
                    movedCursor=true;h.removeCallbacks(hold)
                    while(kotlin.math.abs(x-cursorX)>14*density){val right=x>cursorX;action(if(right)"right"else"left");cursorX+=if(right)14*density else -14*density}
                }else if(spec.hint.isNotEmpty() && prefs.flag("flick",true) && GestureRules.classify(x-downX,y-downY,prefs.number("flickDp",16)*density,true)==TouchResult.FLICK_UP){
                    if(!flick){feedback.tap(this,"flick");flick=true;h.removeCallbacks(hold);invalidate()}
                };return true}
            MotionEvent.ACTION_POINTER_UP->{if(e.getPointerId(e.actionIndex)==pointer){h.removeCallbacksAndMessages(null);pointer=-1;flick=false;transition(0f)};return true}
            MotionEvent.ACTION_UP->{if(pointer<0)return true;val dx=e.x-downX;val dy=e.y-downY;h.removeCallbacksAndMessages(null);pointer=-1;transition(0f)
                if(!repeated && !movedCursor) {
                    if(flick || held)action("literal:"+spec.hint)
                    else if(GestureRules.classify(dx,dy,prefs.number("flickDp",16)*density,false)!=TouchResult.CANCEL)performClick()
                };flick=false;return true}
            MotionEvent.ACTION_CANCEL->{h.removeCallbacksAndMessages(null);pointer=-1;flick=false;transition(0f);return true}
        }
        return true
    }
    override fun performClick():Boolean {super.performClick();action(spec.action);return true}
    override fun onDetachedFromWindow(){h.removeCallbacksAndMessages(null);animate().cancel();super.onDetachedFromWindow()}
}

package me.djyx.modularime.ui

import android.graphics.*
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.TextView
import android.view.Gravity
import me.djyx.modularime.core.KeyboardTexture
import kotlin.math.*

/** Four annular sectors share one circular pad; the center toggles selection. */
internal class EditorDirectionPad(private val ui:KeyboardRoot,action:(String)->Unit):FrameLayout(ui.context) {
    internal val gapPx=ui.dp(4).toFloat()
    private val strokePx=ui.d
    val selection=object:androidx.appcompat.widget.AppCompatTextView(ui.context){
        private var down=false
        private fun inside(x:Float,y:Float):Boolean {val dx=x-width/2f;val dy=y-height/2f;val radius=min(width,height)/2f;return dx*dx+dy*dy<=radius*radius}
        override fun onTouchEvent(event:MotionEvent):Boolean {
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN->{if(!inside(event.x,event.y))return false;down=true;isPressed=true;return true}
                MotionEvent.ACTION_MOVE->{isPressed=down&&inside(event.x,event.y);return down}
                MotionEvent.ACTION_UP->{val clicked=down&&inside(event.x,event.y);down=false;isPressed=false;if(clicked)performClick();return true}
                MotionEvent.ACTION_CANCEL->{down=false;isPressed=false;return true}
            };return down
        }
        override fun onInitializeAccessibilityNodeInfo(info:AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(info);info.className="android.widget.Button"}
    }.apply {
        text="选择";gravity=Gravity.CENTER;isClickable=true;isFocusable=true;setTextColor(ui.theme.label.toInt())
        typeface=Typeface.create(if(ui.prefs.texture()==KeyboardTexture.LAN)"serif"else"sans-serif",Typeface.NORMAL)
        setOnClickListener {ui.feedback.tap(this);action("select")}
        setPadding(0,0,0,0);textSize=14f;minHeight=0
        background=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf((ui.theme.label.toInt() and 0xffffff) or 0x26000000),
            android.graphics.drawable.GradientDrawable().apply {shape=android.graphics.drawable.GradientDrawable.OVAL;setColor((ui.theme.label.toInt() and 0xffffff) or 0x09000000)},null)
    }
    init {
        listOf("up" to -90f,"right" to 0f,"down" to 90f,"left" to 180f).forEach {(id,angle)->
            addView(Sector(id,angle,action),LayoutParams(-1,-1))
        }
        addView(selection,LayoutParams(ui.dp(58),ui.dp(58),Gravity.CENTER))
    }
    override fun onMeasure(w:Int,h:Int){
        super.onMeasure(w,h)
        val size=(minOf(measuredWidth,measuredHeight)*.94f).toInt().let {it-it%2};val center=(size*.32f).toInt().let {it-it%2}
        for(i in 0..3)getChildAt(i).measure(MeasureSpec.makeMeasureSpec(size,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(size,MeasureSpec.EXACTLY))
        selection.measure(MeasureSpec.makeMeasureSpec(center,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(center,MeasureSpec.EXACTLY))
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int){
        for(i in 0 until childCount){val child=getChildAt(i);val x=(width-child.measuredWidth)/2;val y=(height-child.measuredHeight)/2;child.layout(x,y,x+child.measuredWidth,y+child.measuredHeight)}
    }
    private inner class Sector(val id:String,val angle:Float,val action:(String)->Unit):View(context){
        private val path=Path();private val paint=Paint(Paint.ANTI_ALIAS_FLAG);private var down=false
        private val handler=android.os.Handler(android.os.Looper.getMainLooper())
        private var repeated=false
        private val repeat=object:Runnable {override fun run(){if(!down)return;repeated=true;action(id);ui.feedback.lightHaptic();handler.postDelayed(this,75)}}
        private fun release(){handler.removeCallbacks(repeat);down=false;invalidate()}
        private var outerRadius=0f;private var innerRadius=0f
        init {isClickable=true;isFocusable=true;contentDescription=when(id){"up"->"向上移动一行";"down"->"向下移动一行";"left"->"向左移动";else->"向右移动"}}
        override fun onInitializeAccessibilityNodeInfo(info:AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(info);info.className="android.widget.Button"}
        override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
            val cx=w/2f;val cy=h/2f
            outerRadius=(min(cx,cy)-strokePx/2).coerceAtLeast(0f)
            innerRadius=selection.measuredWidth/2f+gapPx+strokePx/2
            path.reset();if(innerRadius>=outerRadius)return
            // Parallel diagonal edges keep one visible gap at every radius.
            // Account for border strokes so this also matches the center ring.
            val halfGap=(gapPx+strokePx)/2
            fun halfAngle(radius:Float)=45f-Math.toDegrees(asin((halfGap/radius).coerceIn(0f,1f)).toDouble()).toFloat()
            val outerAngle=halfAngle(outerRadius);val innerAngle=halfAngle(innerRadius)
            path.arcTo(RectF(cx-outerRadius,cy-outerRadius,cx+outerRadius,cy+outerRadius),angle-outerAngle,outerAngle*2)
            path.arcTo(RectF(cx-innerRadius,cy-innerRadius,cx+innerRadius,cy+innerRadius),angle+innerAngle,-innerAngle*2);path.close()
        }
        override fun onDraw(canvas:Canvas){
            paint.style=Paint.Style.FILL;paint.color=(ui.theme.label.toInt() and 0xffffff) or (if(down)0x26000000 else 0x09000000);canvas.drawPath(path,paint)
            paint.style=Paint.Style.STROKE;paint.strokeWidth=strokePx;paint.color=(ui.theme.label.toInt() and 0xffffff) or 0x18000000;canvas.drawPath(path,paint)
            paint.style=Paint.Style.FILL;paint.color=ui.theme.label.toInt()
            val radians=Math.toRadians(angle.toDouble());val radius=minOf(width,height)*.34f
            LucideIcons.draw(context,canvas,paint,id,width/2f+kotlin.math.cos(radians).toFloat()*radius,height/2f+kotlin.math.sin(radians).toFloat()*radius,ui.dp(25).toFloat())
        }
        private fun inside(x:Float,y:Float):Boolean {
            val dx=x-width/2f;val dy=y-height/2f;val radians=Math.toRadians(angle.toDouble())
            val u=dx*cos(radians).toFloat()+dy*sin(radians).toFloat();val v=-dx*sin(radians).toFloat()+dy*cos(radians).toFloat()
            val inner=innerRadius-strokePx/2;val outer=outerRadius+strokePx/2;val distance=dx*dx+dy*dy
            // Include the visible border; only the intentional empty gaps reject touch.
            return innerRadius<outerRadius&&distance in inner*inner..outer*outer&&(u-abs(v))/sqrt(2f)>=gapPx/2
        }
        override fun onTouchEvent(event:MotionEvent):Boolean {
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN->{if(!inside(event.x,event.y))return false;down=true;repeated=false;ui.feedback.tap(this);handler.postDelayed(repeat,350);parent.requestDisallowInterceptTouchEvent(true);invalidate();return true}
                MotionEvent.ACTION_MOVE->{if(down&&!inside(event.x,event.y))release();return true}
                MotionEvent.ACTION_UP->{val clicked=down&&!repeated&&inside(event.x,event.y);release();if(clicked)performClick();return true}
                MotionEvent.ACTION_CANCEL->{release();return true}
            }
            return down
        }
        override fun performClick():Boolean {super.performClick();action(id);return true}
        override fun onDetachedFromWindow(){release();super.onDetachedFromWindow()}
    }
}

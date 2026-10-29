package me.djyx.modularime.ui

import android.graphics.*
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.view.Gravity

/** Four annular sectors share one circular pad; the center toggles selection. */
internal class EditorDirectionPad(private val ui:KeyboardRoot,action:(String)->Unit):FrameLayout(ui.context) {
    val selection=ui.button("选择"){action("select")}.apply {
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
        val size=(minOf(measuredWidth,measuredHeight)*.94f).toInt();val center=(size*.32f).toInt()
        for(i in 0..3)getChildAt(i).measure(MeasureSpec.makeMeasureSpec(size,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(size,MeasureSpec.EXACTLY))
        selection.measure(MeasureSpec.makeMeasureSpec(center,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(center,MeasureSpec.EXACTLY))
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int){
        for(i in 0 until childCount){val child=getChildAt(i);val x=(width-child.measuredWidth)/2;val y=(height-child.measuredHeight)/2;child.layout(x,y,x+child.measuredWidth,y+child.measuredHeight)}
    }
    private inner class Sector(val id:String,val angle:Float,val action:(String)->Unit):View(context){
        private val path=Path();private val paint=Paint(Paint.ANTI_ALIAS_FLAG);private var down=false
        init {isClickable=true;isFocusable=true;contentDescription=when(id){"up"->"向上移动一行";"down"->"向下移动一行";"left"->"向左移动";else->"向右移动"}}
        override fun onInitializeAccessibilityNodeInfo(info:AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(info);info.className="android.widget.Button"}
        override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
            val cx=w/2f;val cy=h/2f;val radius=minOf(cx,cy)-ui.d;val inner=radius*.34f
            path.reset();path.arcTo(RectF(cx-radius,cy-radius,cx+radius,cy+radius),angle-44f,88f)
            path.arcTo(RectF(cx-inner,cy-inner,cx+inner,cy+inner),angle+44f,-88f);path.close()
        }
        override fun onDraw(canvas:Canvas){
            paint.style=Paint.Style.FILL;paint.color=(ui.theme.label.toInt() and 0xffffff) or (if(down)0x26000000 else 0x09000000);canvas.drawPath(path,paint)
            paint.style=Paint.Style.STROKE;paint.strokeWidth=ui.d;paint.color=(ui.theme.label.toInt() and 0xffffff) or 0x18000000;canvas.drawPath(path,paint)
            paint.style=Paint.Style.FILL;paint.color=ui.theme.label.toInt()
            val radians=Math.toRadians(angle.toDouble());val radius=minOf(width,height)*.34f
            LucideIcons.draw(context,canvas,paint,id,width/2f+kotlin.math.cos(radians).toFloat()*radius,height/2f+kotlin.math.sin(radians).toFloat()*radius,ui.dp(25).toFloat())
        }
        private fun inside(x:Float,y:Float):Boolean {
            val dx=x-width/2f;val dy=y-height/2f;val radius=minOf(width,height)/2f
            val distance=dx*dx+dy*dy
            val direction=Math.toDegrees(kotlin.math.atan2(dy,dx).toDouble()).toFloat()
            val delta=((direction-angle+540f)%360f)-180f
            return distance in radius*radius*.34f*.34f..radius*radius&&kotlin.math.abs(delta)<44f
        }
        override fun onTouchEvent(event:MotionEvent):Boolean {
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN->{if(!inside(event.x,event.y))return false;down=true;ui.feedback.tap(this);invalidate();return true}
                MotionEvent.ACTION_UP->{val clicked=down&&inside(event.x,event.y);down=false;invalidate();if(clicked)performClick();return true}
                MotionEvent.ACTION_CANCEL->{down=false;invalidate();return true}
            }
            return down
        }
        override fun performClick():Boolean {super.performClick();action(id);return true}
    }
}

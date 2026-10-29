package me.djyx.modularime.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import me.djyx.modularime.core.TouchpadMotion
import kotlin.math.abs

/** Optional editor surface. Hosts retain visual-line movement and selection semantics. */
class CursorTouchpad(private val ui:KeyboardRoot,private val action:(String)->Unit):View(ui.context) {
    private val handler=Handler(Looper.getMainLooper());private val d=resources.displayMetrics.density
    private val motion=TouchpadMotion();private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var pointer=-1;private var x=0f;private var y=0f;private var startX=0f;private var startY=0f
    private var selecting=false;private var moved=false
    private val hold=Runnable {if(pointer>=0&&!moved){selecting=true;action("cursor_end");action("cursor_select_begin");invalidate()}}
    private val edge=object:Runnable{override fun run(){
        if(pointer<0||!moved)return
        val col=TouchpadMotion.edge(x,width.toFloat(),20*d);val row=TouchpadMotion.edge(y,height.toFloat(),20*d)
        if(col!=0)action(if(col>0)"cursor_right"else"cursor_left")
        if(row!=0)action(if(row>0)"cursor_down"else"cursor_up")
        handler.postDelayed(this,75)
    }}
    init{contentDescription="触摸板，滑动移动光标，长按选择文字";isClickable=true;isFocusable=true}
    private fun finishPointer(){
        handler.removeCallbacksAndMessages(null)
        if(pointer>=0)action("cursor_end")
        pointer=-1;selecting=false;moved=false
    }
    override fun onDraw(canvas:Canvas){
        paint.color=ui.theme.label.toInt();paint.alpha=65;paint.textSize=13*d;paint.textAlign=Paint.Align.CENTER
        canvas.drawText(if(selecting)"滑动选择 · 靠近边缘连续移动"else"滑动移动光标 · 长按选择",width/2f,height/2f,paint)
        if(pointer>=0){paint.color=ui.theme.accent.toInt();paint.alpha=45;canvas.drawCircle(x,y,18*d,paint);paint.alpha=200;canvas.drawCircle(x,y,4*d,paint)}
        paint.alpha=255
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{finishPointer();pointer=e.getPointerId(0);x=e.x;y=e.y;startX=x;startY=y;motion.reset();action("cursor_begin");handler.postDelayed(hold,500);parent?.requestDisallowInterceptTouchEvent(true)}
            MotionEvent.ACTION_MOVE->{val index=e.findPointerIndex(pointer);if(index<0)return true
                val px=e.getX(index);val py=e.getY(index)
                if(!moved&&(abs(px-startX)>7*d||abs(py-startY)>7*d)){moved=true;handler.removeCallbacks(hold);handler.postDelayed(edge,120)}
                if(moved){val step=motion.move((px-x)/d,(py-y)/d);repeat(abs(step.first)){action(if(step.first>0)"cursor_right"else"cursor_left")};repeat(abs(step.second)){action(if(step.second>0)"cursor_down"else"cursor_up")}}
                x=px;y=py
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{val owned=pointer>=0;finishPointer();if(owned&&e.actionMasked==MotionEvent.ACTION_UP)performClick()}
            MotionEvent.ACTION_POINTER_UP->if(e.getPointerId(e.actionIndex)==pointer)finishPointer()
        };invalidate();return true
    }
    override fun performClick():Boolean {super.performClick();return true}
    override fun onDetachedFromWindow(){finishPointer();super.onDetachedFromWindow()}
}

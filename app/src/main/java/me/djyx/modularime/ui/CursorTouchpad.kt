package me.djyx.modularime.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import me.djyx.modularime.core.TouchpadJoystick
import kotlin.math.abs

/** Relative motion for fine movement, sustained movement only after entering the outer zone. */
class CursorTouchpad(private val ui:KeyboardRoot,private val compact:Boolean=false,private val action:(String)->Unit):View(ui.context) {
    private val handler=Handler(Looper.getMainLooper());private val d=resources.displayMetrics.density
    private val joystick=TouchpadJoystick(if(compact)100f else 120f,if(compact)56f else 80f)
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var pointer=-1;private var x=0f;private var y=0f;private var startX=0f;private var startY=0f
    private var selecting=false;private var moved=false;private var repeating=false
    private var lastTap=-1000L
    private fun inside()=x>=0f&&x<width&&y>=0f&&y<height
    private val hold=Runnable {if(pointer>=0&&!moved&&inside()){selecting=true;action("cursor_end");action("cursor_select_begin");ui.feedback.lightHaptic();invalidate()}}
    private val movement=object:Runnable{override fun run(){
        repeating=false
        if(pointer<0||!joystick.displaced)return
        if(!ui.prefs.flag("touchpadEdgeRepeat",false)){joystick.repeatEnabled=false;return}
        dispatch(joystick.tick());scheduleMovement()
    }}
    private fun dispatch(step:Pair<Int,Int>){
        repeat(abs(step.first)){action(if(step.first>0)"cursor_right"else"cursor_left")}
        repeat(abs(step.second)){action(if(step.second>0)"cursor_down"else"cursor_up")}
    }
    private fun scheduleMovement(){
        if(joystick.displaced&&!repeating){repeating=true;handler.postDelayed(movement,joystick.repeatDelayMillis)}
        else if(!joystick.displaced){handler.removeCallbacks(movement);repeating=false}
    }
    init{contentDescription="触摸板，滑动移动光标，按住400毫秒后滑动选择；外圈持续移动可在设置开启";isClickable=true;isFocusable=true}
    private fun finishPointer(){
        handler.removeCallbacksAndMessages(null)
        if(pointer>=0)action("cursor_end")
        pointer=-1;selecting=false;moved=false;repeating=false;if(joystick.displaced)ui.feedback.lightHaptic();joystick.reset();invalidate()
    }
    override fun onDraw(canvas:Canvas){
        paint.color=ui.theme.muted.toInt();paint.alpha=100;paint.textSize=(if(compact)11f else 13f)*d;paint.textAlign=Paint.Align.CENTER
        if(pointer<0){
            if(compact){LucideIcons.draw(context,canvas,paint,"edit",width/2f-37*d,height/2f,16*d);canvas.drawText("触摸板",width/2f+7*d,height/2f+4*d,paint)}
            else {canvas.drawText(if(ui.prefs.flag("touchpadEdgeRepeat",false))"滑动微调 · 移至外圈持续移动"else"滑动移动光标",width/2f,height/2f-6*d,paint);canvas.drawText("按住 0.4 秒后滑动选择",width/2f,height/2f+16*d,paint)}
        }else{
            paint.color=ui.theme.accent.toInt();paint.alpha=55;paint.style=Paint.Style.STROKE;paint.strokeWidth=1.5f*d
            canvas.drawCircle(startX,startY,10*d,paint);canvas.drawLine(startX,startY,x,y,paint);paint.style=Paint.Style.FILL
            paint.alpha=45;canvas.drawCircle(x,y,16*d,paint);paint.alpha=220;canvas.drawCircle(x,y,4*d,paint)
            if(!compact){paint.color=ui.theme.muted.toInt();paint.alpha=170;canvas.drawText(if(selecting)"正在选择 · 外圈持续扩展"else if(joystick.displaced)"外圈持续移动 · 回到内圈停止"else"滑动微调光标",width/2f,height-12*d,paint)}
        }
        paint.alpha=255
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{finishPointer();x=e.x;y=e.y;if(!inside())return false;pointer=e.getPointerId(0);startX=x;startY=y;joystick.reset();joystick.repeatEnabled=ui.prefs.flag("touchpadEdgeRepeat",false);joystick.geometry(width/d,height/d,startX/d,startY/d)
                selecting=ui.prefs.flag("spaceDoubleSwipeSelect",true)&&e.eventTime-lastTap in 1..320
                action(if(selecting)"cursor_select_begin"else"cursor_begin");if(!selecting)handler.postDelayed(hold,400);parent?.requestDisallowInterceptTouchEvent(true)}
            MotionEvent.ACTION_MOVE->{val index=e.findPointerIndex(pointer);if(index<0)return true
                x=e.getX(index);y=e.getY(index)
                if(!ui.prefs.flag("touchpadEdgeRepeat",false))joystick.repeatEnabled=false
                val outer=joystick.displaced;val step=joystick.update((x-startX)/d,(y-startY)/d)
                if(outer!=joystick.displaced)ui.feedback.lightHaptic()
                if(abs(x-startX)>4*d||abs(y-startY)>4*d||!inside()){moved=true;handler.removeCallbacks(hold)}
                dispatch(step);scheduleMovement()
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{val owned=pointer>=0;if(owned&&e.actionMasked==MotionEvent.ACTION_UP&&!moved&&!selecting)lastTap=e.eventTime;finishPointer();if(owned&&e.actionMasked==MotionEvent.ACTION_UP)performClick()}
            MotionEvent.ACTION_POINTER_UP->if(e.getPointerId(e.actionIndex)==pointer)finishPointer()
        };invalidate();return true
    }
    override fun performClick():Boolean {super.performClick();return true}
    override fun onDetachedFromWindow(){finishPointer();super.onDetachedFromWindow()}
}

package me.djyx.modularime.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import me.djyx.modularime.core.TouchpadJoystick
import kotlin.math.abs

/** Follow motion or a position-controlled joystick, sharing pointer and selection ownership. */
class CursorTouchpad(private val ui:KeyboardRoot,private val compact:Boolean=false,private val action:(String)->Unit):View(ui.context) {
    private val handler=Handler(Looper.getMainLooper());private val d=resources.displayMetrics.density
    private val joystick=TouchpadJoystick(if(compact)100f else 120f,if(compact)56f else 80f)
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var pointer=-1;private var x=0f;private var y=0f;private var startX=0f;private var startY=0f
    private var selecting=false;private var moved=false;private var repeating=false
    private var rootIndicator=false
    private var lastTap=-1000L
    private fun inside()=x>=0f&&x<width&&y>=0f&&y<height
    private val hold=Runnable {if(pointer>=0&&!moved&&inside()){selecting=true;action("cursor_end");action("cursor_select_begin");ui.feedback.lightHaptic();invalidate()}}
    private val movement=object:Runnable{override fun run(){
        repeating=false
        if(pointer<0||!joystick.displaced)return
        if(joystick.mode!=ui.prefs.touchpadMode()){finishPointer();return}
        if(joystick.mode==TouchpadJoystick.Mode.FOLLOW&&!ui.prefs.flag("touchpadEdgeRepeat",false)){joystick.repeatEnabled=false;return}
        joystick.speedPercent=ui.prefs.touchpadJoystickSpeed()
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
    private fun movePointer(px:Float,py:Float){
        x=px;y=py
        if(!ui.prefs.flag("touchpadEdgeRepeat",false))joystick.repeatEnabled=false
        joystick.speedPercent=ui.prefs.touchpadJoystickSpeed()
        val outer=joystick.displaced;val step=joystick.update((x-startX)/d,(y-startY)/d)
        if(outer!=joystick.displaced)ui.feedback.lightHaptic()
        rootIndicator=ui.showCursorJoystick(this,joystick.mode==TouchpadJoystick.Mode.JOYSTICK,startX,startY,x,y)
        if(joystick.mode==TouchpadJoystick.Mode.JOYSTICK&&joystick.displaced||abs(x-startX)>4*d||abs(y-startY)>4*d||!inside()){moved=true;handler.removeCallbacks(hold)}
        dispatch(step);scheduleMovement()
    }
    init{contentDescription="触摸板，跟手或摇杆移动，按住400毫秒后滑动选择；双击后滑动也可选择";isClickable=true;isFocusable=true}
    private fun finishPointer(){
        handler.removeCallbacksAndMessages(null)
        if(pointer>=0)action("cursor_end")
        pointer=-1;selecting=false;moved=false;repeating=false;if(joystick.displaced)ui.feedback.lightHaptic();joystick.reset();ui.showCursorJoystick(this,false);rootIndicator=false;invalidate()
    }
    override fun onDraw(canvas:Canvas){
        paint.color=ui.theme.muted.toInt();paint.alpha=100;paint.textSize=(if(compact)11f else 13f)*d;paint.textAlign=Paint.Align.CENTER
        val joystickMode=if(pointer>=0)joystick.mode==TouchpadJoystick.Mode.JOYSTICK else ui.prefs.touchpadMode()==TouchpadJoystick.Mode.JOYSTICK
        // Bottom touchpads are blank at rest. Only the joystick has a moving visual control.
        if(pointer>=0&&joystickMode&&!rootIndicator){
            paint.color=ui.theme.accent.toInt();paint.alpha=55;paint.style=Paint.Style.STROKE;paint.strokeWidth=1.5f*d
            canvas.drawCircle(startX,startY,10*d,paint);canvas.drawLine(startX,startY,x,y,paint);paint.style=Paint.Style.FILL
            paint.alpha=45;canvas.drawCircle(x,y,16*d,paint);paint.alpha=220;canvas.drawCircle(x,y,4*d,paint)
        }
        if(!compact){paint.color=ui.theme.muted.toInt();paint.alpha=130
            canvas.drawText(if(selecting)"正在选择"else if(joystickMode)"摇杆 · 偏移控制速度，回中心停止"else if(ui.prefs.flag("touchpadEdgeRepeat",false))"跟手 · 外圈可持续移动"else"滑动跟手移动",width/2f,if(pointer<0)height/2f-6*d else height-12*d,paint)
            if(pointer<0)canvas.drawText("按住 0.4 秒后滑动选择",width/2f,height/2f+16*d,paint)
        }
        paint.alpha=255
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{finishPointer();x=e.x;y=e.y;if(!inside())return false;pointer=e.getPointerId(0);startX=x;startY=y;joystick.reset();joystick.mode=ui.prefs.touchpadMode();joystick.speedPercent=ui.prefs.touchpadJoystickSpeed();joystick.repeatEnabled=ui.prefs.flag("touchpadEdgeRepeat",false);joystick.geometry(width/d,height/d,startX/d,startY/d)
                rootIndicator=ui.showCursorJoystick(this,joystick.mode==TouchpadJoystick.Mode.JOYSTICK,startX,startY,x,y)
                selecting=ui.prefs.flag("spaceDoubleSwipeSelect",true)&&e.eventTime-lastTap in 1..320
                action(if(selecting)"cursor_select_begin"else"cursor_begin");if(!selecting)handler.postDelayed(hold,400);parent?.requestDisallowInterceptTouchEvent(true)}
            MotionEvent.ACTION_MOVE->{val index=e.findPointerIndex(pointer);if(index<0)return true
                movePointer(e.getX(index),e.getY(index))
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{val owned=pointer>=0
                val index=e.findPointerIndex(pointer)
                if(owned&&e.actionMasked==MotionEvent.ACTION_UP&&index>=0)movePointer(e.getX(index),e.getY(index))
                if(owned&&e.actionMasked==MotionEvent.ACTION_UP&&!moved&&!selecting)lastTap=e.eventTime;finishPointer();if(owned&&e.actionMasked==MotionEvent.ACTION_UP)performClick()}
            MotionEvent.ACTION_POINTER_UP->if(e.getPointerId(e.actionIndex)==pointer)finishPointer()
        };invalidate();return true
    }
    override fun performClick():Boolean {super.performClick();return true}
    override fun onDetachedFromWindow(){finishPointer();super.onDetachedFromWindow()}
}

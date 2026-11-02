package me.djyx.modularime.ui

import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import me.djyx.modularime.core.TouchpadMotion
import me.djyx.modularime.core.TouchpadJoystick
import me.djyx.modularime.data.AppPrefs
import kotlin.math.abs

/** Space and delete own one pointer for their whole gesture, including hold-to-talk release. */
class KeyGestureRouter(private val key:KeyView,private val prefs:AppPrefs,private val feedback:Feedback,private val action:(String)->Unit) {
    private val history=HistoryToolGesture(key,feedback,{key.performClick()},{key.actionAvailability(it)},action,key::gesturePressed)
    private val handler=Handler(Looper.getMainLooper())
    private val d=key.resources.displayMetrics.density
    private val joystick=TouchpadJoystick()
    private var pointer=-1
    private var startX=0f;private var startY=0f
    private var moved=false;private var voice=false;private var cancelVoice=false;private var swiped=false;private var repeated=false
    private var select=false;private var lastTap=-1000L;private var lastSwipe=-1000L
    private var cursorActive=false
    private var cursorScheduled=false
    private val cursorRepeat=object:Runnable{override fun run(){
        cursorScheduled=false
        if(pointer<0||!cursorActive||!joystick.displaced)return
        if(joystick.mode!=prefs.touchpadMode()){dispose();return}
        if(joystick.mode==TouchpadJoystick.Mode.FOLLOW&&!prefs.flag("touchpadEdgeRepeat",false)){joystick.repeatEnabled=false;return}
        joystick.speedPercent=prefs.touchpadJoystickSpeed()
        dispatch(joystick.tick());scheduleCursor()
    }}
    private fun scheduleCursor(){
        if(joystick.displaced&&!cursorScheduled){cursorScheduled=true;handler.postDelayed(cursorRepeat,joystick.repeatDelayMillis)}
        else if(!joystick.displaced){handler.removeCallbacks(cursorRepeat);cursorScheduled=false}
    }
    private val voiceHold=Runnable {
        if(pointer>=0&&!moved&&prefs.flag("spaceHoldVoice",true)){
            voice=true;feedback.tap(key,"flick");action("hold_voice_start")
        }
    }
    private val repeat=object:Runnable{override fun run(){
        if(pointer<0||moved||swiped)return
        repeated=true;action("backspace");feedback.tap(key);handler.postDelayed(this,65)
    }}
    fun onTouch(e:MotionEvent):Boolean {
        if(key.spec.action in setOf("undo","redo"))return history.touch(e)
        if(key.spec.action !in setOf("space","backspace"))return false
        val space=key.spec.action=="space"
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{
                dispose();pointer=e.getPointerId(0);startX=e.x;startY=e.y
                moved=false;voice=false;cancelVoice=false;swiped=false;repeated=false
                select=space&&prefs.flag("spaceDoubleSwipeSelect",true)&&e.eventTime-lastTap in 1..320
                joystick.reset();joystick.mode=prefs.touchpadMode();joystick.speedPercent=prefs.touchpadJoystickSpeed();joystick.repeatEnabled=prefs.flag("touchpadEdgeRepeat",false);joystick.geometry(key.width/d,key.height/d,startX/d,startY/d);key.gesturePressed(true);feedback.tap(key);key.parent?.requestDisallowInterceptTouchEvent(true)
                if(space&&prefs.flag("spaceHoldVoice",true))handler.postDelayed(voiceHold,400)
                if(!space)handler.postDelayed(repeat,360)
            }
            MotionEvent.ACTION_MOVE->{
                val index=e.findPointerIndex(pointer);if(index<0)return true
                val px=e.getX(index);val py=e.getY(index)
                if(voice){
                    val cancel=py-startY < -54*d
                    if(cancel!=cancelVoice){cancelVoice=cancel;feedback.tap(key,"flick");action(if(cancel)"hold_voice_cancel_on"else"hold_voice_cancel_off")}
                }else if(space&&prefs.spaceTouchpad()){
                    val displaced=if(joystick.mode==TouchpadJoystick.Mode.JOYSTICK)joystick.outsideDeadZone((px-startX)/d,(py-startY)/d)
                        else abs(px-startX)>12*d||abs(py-startY)>16*d
                    if(!moved&&displaced){
                        moved=true;cursorActive=true;handler.removeCallbacks(voiceHold);action(if(select)"cursor_space_select_begin:$lastTap"else"cursor_begin")
                    }
                    if(moved)moveCursor(px,py)
                }else if(space){
                    // Turning off the touchpad does not turn a drag into a stationary hold.
                    if(abs(px-startX)>12*d||abs(py-startY)>16*d){moved=true;handler.removeCallbacks(voiceHold)}
                }else if((prefs.flag("swipeDeletePreedit",true)||prefs.flag("doubleSwipeDeleteAll",false))&&!swiped&&TouchpadMotion.deleteSwipe((px-startX)/d,(py-startY)/d)){
                    swiped=true;moved=true;handler.removeCallbacks(repeat);feedback.tap(key,"flick")
                    if(prefs.flag("doubleSwipeDeleteAll",false)&&e.eventTime-lastSwipe in 1..550){action("gesture_delete_all");lastSwipe=-1000L}
                    else {if(prefs.flag("swipeDeletePreedit",true))action("gesture_clear_preedit");lastSwipe=e.eventTime}
                }
                if(!space&&(abs(px-startX)>24*d||abs(py-startY)>24*d))handler.removeCallbacks(repeat)
            }
            MotionEvent.ACTION_UP->{
                if(pointer<0)return true
                // Android can coalesce the last move into UP. Include that endpoint
                // before ending the gesture, without starting a new gesture on release.
                val index=e.findPointerIndex(pointer)
                if(cursorActive&&index>=0)moveCursor(e.getX(index),e.getY(index))
                handler.removeCallbacksAndMessages(null);pointer=-1;cursorScheduled=false;if(joystick.displaced)feedback.lightHaptic();joystick.reset();key.gestureJoystick(false);key.gesturePressed(false)
                when {
                    voice->action(if(cancelVoice)"hold_voice_cancel"else"hold_voice_end")
                    cursorActive->action("cursor_end")
                    !moved&&!swiped&&!repeated->{action(if(space)"space_tap:${e.eventTime}"else"backspace");if(space)lastTap=e.eventTime}
                };voice=false;moved=false;cursorActive=false
            }
            MotionEvent.ACTION_CANCEL->dispose()
            MotionEvent.ACTION_POINTER_DOWN->{/* Never transfer ownership to a second finger. */}
            MotionEvent.ACTION_POINTER_UP->if(e.getPointerId(e.actionIndex)==pointer)dispose()
        }
        return true
    }
    private fun moveCursor(px:Float,py:Float){
        if(!prefs.flag("touchpadEdgeRepeat",false))joystick.repeatEnabled=false
        joystick.speedPercent=prefs.touchpadJoystickSpeed()
        val outer=joystick.displaced;val step=joystick.update((px-startX)/d,(py-startY)/d)
        if(outer!=joystick.displaced)feedback.lightHaptic()
        key.gestureJoystick(joystick.mode==TouchpadJoystick.Mode.JOYSTICK,startX,startY,px,py)
        dispatch(step);scheduleCursor()
    }
    private fun dispatch(step:Pair<Int,Int>){
        repeat(kotlin.math.abs(step.first)){action(if(step.first>0)"cursor_right"else"cursor_left")}
        repeat(kotlin.math.abs(step.second)){action(if(step.second>0)"cursor_down"else"cursor_up")}
    }
    fun dispose(){
        history.dispose()
        handler.removeCallbacksAndMessages(null)
        if(pointer>=0){if(voice)action("hold_voice_cancel")else if(cursorActive)action("cursor_end")}
        pointer=-1;voice=false;moved=false;cursorActive=false;cursorScheduled=false;if(joystick.displaced)feedback.lightHaptic();joystick.reset();key.gestureJoystick(false);key.gesturePressed(false)
    }
}

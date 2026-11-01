package me.djyx.modularime.core

import kotlin.math.abs
import kotlin.math.roundToLong

/** Follow uses relative deltas; the optional joystick uses position for direction and rate. */
class TouchpadJoystick(private val outerHorizontal:Float=120f,private val outerVertical:Float=80f) {
    companion object {
        const val MIN_SPEED_PERCENT=50
        const val MAX_SPEED_PERCENT=200
        const val DEFAULT_SPEED_PERCENT=100
        /** Relative to the former joystick speed, with extra adjustment below the new default. */
        fun speedMultiplier(percent:Int):Float {
            val value=percent.coerceIn(MIN_SPEED_PERCENT,MAX_SPEED_PERCENT)
            return if(value<=DEFAULT_SPEED_PERCENT).15f+(value-MIN_SPEED_PERCENT)*.007f
                else .5f+(value-DEFAULT_SPEED_PERCENT)*.005f
        }
    }
    enum class Mode(val preference:String){FOLLOW("follow"),JOYSTICK("joystick");companion object {fun fromPreference(value:String)=entries.firstOrNull {it.preference==value}?:FOLLOW}}
    private val motion=TouchpadMotion(10f,18f)
    private var x=0f;private var y=0f
    private var left=outerHorizontal;private var right=outerHorizontal;private var up=outerVertical;private var down=outerVertical
    private var roomLeft=outerHorizontal;private var roomRight=outerHorizontal;private var roomUp=outerVertical;private var roomDown=outerVertical
    private var strength=0f
    var speedPercent=DEFAULT_SPEED_PERCENT
        set(value){field=value.coerceIn(MIN_SPEED_PERCENT,MAX_SPEED_PERCENT);if(mode==Mode.JOYSTICK)joystickDelay()}
    var repeatEnabled=false
        set(value){field=value;if(!value&&mode==Mode.FOLLOW)direction=0 to 0}
    var mode=Mode.FOLLOW
        set(value){if(field!=value){field=value;reset()}}
    var direction:Pair<Int,Int> = 0 to 0;private set
    var repeatDelayMillis=120L;private set
    val displaced:Boolean get()=direction.first!=0||direction.second!=0
    fun reset(){direction=0 to 0;strength=0f;repeatDelayMillis=120L;x=0f;y=0f;motion.reset();if(mode==Mode.JOYSTICK)joystickDelay()}
    /** Outer movement is relative to the room available in that direction, including narrow bars. */
    fun geometry(width:Float,height:Float,originX:Float,originY:Float){
        if(!width.isFinite()||!height.isFinite()||!originX.isFinite()||!originY.isFinite()||width<=0f||height<=0f)return
        fun threshold(available:Float,cap:Float)=(available.coerceAtLeast(0f)*.9f).coerceIn(8f,cap)
        left=threshold(originX,outerHorizontal);right=threshold(width-originX,outerHorizontal)
        up=threshold(originY,outerVertical);down=threshold(height-originY,outerVertical)
        // Joystick acceleration uses the entire available direction. The follow-mode outer
        // thresholds above retain their existing caps, reach and hysteresis.
        roomLeft=originX.coerceIn(0f,width);roomRight=width-roomLeft
        roomUp=originY.coerceIn(0f,height);roomDown=height-roomUp
    }
    private fun joystickStrength(value:Float,available:Float):Float {
        // A press close to the bottom edge may leave just a few dp of vertical travel.
        // Scale that direction's dead zone, while preserving a 6dp dead zone on roomy axes.
        val range=available.coerceAtLeast(2f);val dead=minOf(6f,range*.25f)
        return ((abs(value)-dead)/(range-dead)).coerceIn(0f,1f)
    }
    fun outsideDeadZone(dx:Float,dy:Float)=dx.isFinite()&&dy.isFinite()&&
        (joystickStrength(dx,if(dx<0)roomLeft else roomRight)>0f||joystickStrength(dy,if(dy<0)roomUp else roomDown)>0f)
    private fun joystickDelay(){
        // Gentle acceleration after the dead zone; only the directional endpoint reaches
        // the selected maximum. Default 100% halves the former 60ms maximum repeat rate.
        repeatDelayMillis=((240f-180f*strength*strength)/speedMultiplier(speedPercent)).roundToLong()
    }
    /** Follow repeats only at its optional outer zone; joystick repeats outside its small dead zone. */
    fun update(dx:Float,dy:Float):Pair<Int,Int>{
        if(!dx.isFinite()||!dy.isFinite()){reset();return 0 to 0}
        val horizontal=if(dx<0)left else right;val vertical=if(dy<0)up else down
        if(mode==Mode.JOYSTICK){
            val previous=direction
            val nx=joystickStrength(dx,if(dx<0)roomLeft else roomRight);val ny=joystickStrength(dy,if(dy<0)roomUp else roomDown)
            strength=maxOf(nx,ny)
            fun axis(value:Float,amount:Float)=if(amount<=0f||amount<strength*.45f)0 else if(value>0)1 else -1
            direction=axis(dx,nx) to axis(dy,ny)
            joystickDelay()
            // Position controls rate. Repeated identical MOVE events do not add extra steps.
            return if(direction!=previous)direction else 0 to 0
        }
        val step=motion.move(dx-x,dy-y);x=dx;y=dy
        val distance=maxOf(abs(dx)/horizontal,abs(dy)/vertical)
        // A small hysteresis band avoids repeated boundary buzz from finger jitter.
        val outer=repeatEnabled&&(if(displaced)distance>.85f else distance>=1f)
        fun axis(value:Float,zone:Float)=if(abs(value)<zone*.6f)0 else if(value>0)1 else -1
        direction=if(outer)axis(dx,horizontal) to axis(dy,vertical)else 0 to 0
        repeatDelayMillis=when {distance>=3f->55L;distance>=2f->75L;distance>=1.5f->95L;else->120L}
        return step
    }
    fun tick():Pair<Int,Int> = direction
}

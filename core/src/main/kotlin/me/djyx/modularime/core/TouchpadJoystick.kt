package me.djyx.modularime.core

import kotlin.math.abs
import kotlin.math.roundToLong

/** Follow uses relative deltas; the optional joystick uses position for direction and rate. */
class TouchpadJoystick(private val outerHorizontal:Float=120f,private val outerVertical:Float=80f) {
    enum class Mode(val preference:String){FOLLOW("follow"),JOYSTICK("joystick");companion object {fun fromPreference(value:String)=entries.firstOrNull {it.preference==value}?:FOLLOW}}
    private val motion=TouchpadMotion(10f,18f)
    private var x=0f;private var y=0f
    private var left=outerHorizontal;private var right=outerHorizontal;private var up=outerVertical;private var down=outerVertical
    var repeatEnabled=false
        set(value){field=value;if(!value&&mode==Mode.FOLLOW)direction=0 to 0}
    var mode=Mode.FOLLOW
        set(value){if(field!=value){field=value;reset()}}
    var direction:Pair<Int,Int> = 0 to 0;private set
    var repeatDelayMillis=120L;private set
    val displaced:Boolean get()=direction.first!=0||direction.second!=0
    fun reset(){direction=0 to 0;repeatDelayMillis=120L;x=0f;y=0f;motion.reset()}
    /** Outer movement is relative to the room available in that direction, including narrow bars. */
    fun geometry(width:Float,height:Float,originX:Float,originY:Float){
        if(!width.isFinite()||!height.isFinite()||!originX.isFinite()||!originY.isFinite()||width<=0f||height<=0f)return
        fun threshold(available:Float,cap:Float)=(available.coerceAtLeast(0f)*.9f).coerceIn(8f,cap)
        left=threshold(originX,outerHorizontal);right=threshold(width-originX,outerHorizontal)
        up=threshold(originY,outerVertical);down=threshold(height-originY,outerVertical)
    }
    /** Follow repeats only at its optional outer zone; joystick repeats outside its small dead zone. */
    fun update(dx:Float,dy:Float):Pair<Int,Int>{
        if(!dx.isFinite()||!dy.isFinite()){reset();return 0 to 0}
        val horizontal=if(dx<0)left else right;val vertical=if(dy<0)up else down
        if(mode==Mode.JOYSTICK){
            val previous=direction
            fun strength(value:Float,zone:Float)=((abs(value)-6f)/(zone-6f).coerceAtLeast(1f)).coerceIn(0f,1f)
            val nx=strength(dx,horizontal);val ny=strength(dy,vertical);val speed=maxOf(nx,ny)
            fun axis(value:Float,amount:Float)=if(amount<=0f||amount<speed*.45f)0 else if(value>0)1 else -1
            direction=axis(dx,nx) to axis(dy,ny)
            repeatDelayMillis=(240f-180f*speed).roundToLong()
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

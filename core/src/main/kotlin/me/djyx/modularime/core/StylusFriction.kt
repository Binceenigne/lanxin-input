package me.djyx.modularime.core

import kotlin.math.hypot

object StylusPreferences {
    val flags=mapOf("stylusQuickInk" to true,"stylusHaptic" to true)
    val ranges=mapOf("stylusHapticStrength" to Triple(0,100,45))
}

/** Pen motion only. No timer, stationary vibration, or relationship to typing cadence. */
class StylusFriction {
    private var x=0f;private var y=0f;private var time=0L
    private var lastPulse=0L;private var distance=0f;private var active=false
    fun begin(x:Float,y:Float,time:Long){this.x=x;this.y=y;this.time=time;lastPulse=time;distance=0f;active=x.isFinite()&&y.isFinite()}
    fun stop(){active=false;distance=0f}
    /** Coordinates are dp; return a bounded amplitude, or zero when no pulse is due. */
    fun move(x:Float,y:Float,pressure:Float,time:Long,strength:Int):Int {
        if(!active||!x.isFinite()||!y.isFinite()||time<this.time)return 0
        val travel=hypot(x-this.x,y-this.y).coerceAtMost(80f)
        val elapsed=(time-this.time).coerceAtLeast(1)
        this.x=x;this.y=y;this.time=time
        if(travel<.08f)return 0
        distance+=travel
        if(strength<=0||distance<1.2f||time-lastPulse<28)return 0
        lastPulse=time;distance=0f
        val p=if(pressure.isFinite())pressure.coerceIn(.05f,1f)else .5f
        val speed=(travel/elapsed).coerceIn(0f,2f)
        return ((18f+54f*p+18f*speed)*strength.coerceIn(0,100)/100f).toInt().coerceIn(1,128)
    }
}

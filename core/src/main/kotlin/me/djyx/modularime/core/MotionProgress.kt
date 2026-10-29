package me.djyx.modularime.core

/** Vsync clock: normal progress follows elapsed time; a stalled frame cannot skip the motion. */
class MotionProgress(private val durationNanos:Long=240_000_000L) {
    init {require(durationNanos>0)}
    private var last:Long?=null
    private var elapsed=0L
    fun advance(frameNanos:Long):Float {
        val before=last;last=frameNanos
        if(before!=null)elapsed=(elapsed+(frameNanos-before).coerceIn(0,(durationNanos/6).coerceAtLeast(1))).coerceAtMost(durationNanos)
        return elapsed.toFloat()/durationNanos
    }
}

package me.djyx.modularime.ui

import android.animation.ValueAnimator
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.os.Build
import android.view.animation.DecelerateInterpolator

/** One height transaction per display frame, with time-based progress at any refresh rate. */
internal class HeightMotion(private val owner:ViewGroup,private val running:(Boolean)->Unit) {
    private val choreographer=Choreographer.getInstance()
    private val easing=DecelerateInterpolator()
    private var frame:Choreographer.FrameCallback?=null
    private var revision=0L
    fun cancel(){revision++;frame?.let(choreographer::removeFrameCallback);frame=null;running(false)}
    fun to(targets:List<Pair<View,Int>>,animated:Boolean,done:()->Unit){
        cancel();val ticket=revision
        val starts=targets.map {it.first.layoutParams.height.coerceAtLeast(0)}
        fun apply(progress:Float){
            if(Build.VERSION.SDK_INT>=29)owner.suppressLayout(true)
            try {targets.forEachIndexed {i,(view,end)->
                val height=(starts[i]+(end-starts[i])*progress).toInt()
                if(view.layoutParams.height!=height){view.layoutParams.height=height;view.requestLayout()}
            }}finally {if(Build.VERSION.SDK_INT>=29)owner.suppressLayout(false)}
        }
        fun settled(){owner.postOnAnimation {owner.postOnAnimation {if(ticket==revision)done()}}}
        if(!animated||!owner.isLaidOut||!ValueAnimator.areAnimatorsEnabled()||targets.indices.all {starts[it]==targets[it].second}){
            apply(1f);settled();return
        }
        val clock=me.djyx.modularime.core.MotionProgress();running(true)
        val callback=object:Choreographer.FrameCallback {
            override fun doFrame(time:Long){
                if(ticket!=revision)return
                val fraction=clock.advance(time)
                apply(easing.getInterpolation(fraction))
                if(fraction<1f)choreographer.postFrameCallback(this)
                else {frame=null;running(false);settled()}
            }
        }
        frame=callback;choreographer.postFrameCallback(callback)
    }
}

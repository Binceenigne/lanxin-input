package me.djyx.modularime.ui

import android.view.Window

/** A seamless, temporary preference. System power/thermal/display policy remains authoritative. */
class MotionFrameRate(private val window:()->Window?) {
    private var previous:Pair<Window,Float>?=null
    fun request(running:Boolean){
        if(!running){previous?.let {(target,rate)->val attributes=target.attributes;attributes.preferredRefreshRate=rate;target.attributes=attributes};previous=null;return}
        val target=window()?:return;val display=target.decorView.display?:return;val mode=display.mode
        val highest=display.supportedModes.filter {it.physicalWidth==mode.physicalWidth&&it.physicalHeight==mode.physicalHeight}.maxOfOrNull {it.refreshRate}?:return
        val attributes=target.attributes
        if(previous==null)previous=target to attributes.preferredRefreshRate
        if(attributes.preferredRefreshRate!=highest){attributes.preferredRefreshRate=highest;target.attributes=attributes}
    }
}

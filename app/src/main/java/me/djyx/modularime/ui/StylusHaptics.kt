package me.djyx.modularime.ui

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.InputDevice
import me.djyx.modularime.data.AppPrefs
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Only the event's input-device actuator. Never substitute the phone/tablet vibrator. */
class StylusHaptics(context:Context,private val prefs:AppPrefs) {
    private val context=context.applicationContext
    private data class Work(val generation:Int,val device:Int,val amplitude:Int)
    private val generation=AtomicInteger()
    private val pending=AtomicReference<Work?>()
    private val scheduled=AtomicBoolean()
    private var device=-1 // UI thread
    private var resolvedGeneration=-1 // worker only
    private var actuator:Vibrator?=null // worker only
    private var permitted=false // worker only
    companion object {
        // Lazy: no new worker, Binder lookup, or device enumeration on keyboard creation/typing.
        private val worker by lazy {Executors.newSingleThreadExecutor {r->Thread(r,"ime-pen-haptic").apply {isDaemon=true}}}
        private val attributes=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build()
        private fun penDevice(device:InputDevice)=device.supportsSource(InputDevice.SOURCE_STYLUS)||device.supportsSource(InputDevice.SOURCE_BLUETOOTH_STYLUS)
        @Suppress("DEPRECATION")
        private fun actuator(device:InputDevice):Vibrator? {
            if(!penDevice(device))return null
            return if(Build.VERSION.SDK_INT>=31){
                val manager=device.vibratorManager
                if(manager.vibratorIds.isEmpty())null else manager.defaultVibrator.takeIf {it.hasVibrator()}
            }else device.vibrator.takeIf {it.hasVibrator()}
        }
        /** Explicit settings-page probe, never part of the per-key state snapshot. */
        fun devices():JSONObject {
            val rows=JSONArray()
            for(id in InputDevice.getDeviceIds()){
                val device=InputDevice.getDevice(id)?:continue
                if(!penDevice(device))continue
                rows.put(JSONObject().put("name",device.name.take(80))
                    .put("haptic",runCatching {actuator(device)!=null}.getOrDefault(false))
                    .put("pressure",device.getMotionRange(android.view.MotionEvent.AXIS_PRESSURE)!=null))
            }
            return JSONObject().put("state","checked").put("devices",rows)
        }
    }
    fun begin(deviceId:Int){device=deviceId;val token=generation.incrementAndGet();submit(Work(token,device,0))}
    fun pulse(amplitude:Int){if(amplitude>0&&device>=0)submit(Work(generation.get(),device,amplitude))}
    fun stop(){device=-1;submit(Work(generation.incrementAndGet(),-1,0))}
    private fun submit(work:Work){
        pending.set(work)
        if(scheduled.compareAndSet(false,true))worker.execute(::drain)
    }
    private fun drain(){
        try {
            while(true){
                val work=pending.getAndSet(null)?:break
                if(work.generation!=generation.get())continue
                if(work.device<0){runCatching {actuator?.cancel()};actuator=null;resolvedGeneration=-1;continue}
                if(resolvedGeneration!=work.generation){
                    runCatching {actuator?.cancel()};actuator=null;permitted=false
                    runCatching {
                        val quiet=context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter!=NotificationManager.INTERRUPTION_FILTER_ALL
                        permitted=prefs.flag("stylusHaptic",true)&&prefs.flag("haptic",true)&&
                            Settings.System.getInt(context.contentResolver,Settings.System.HAPTIC_FEEDBACK_ENABLED,1)!=0&&
                            (!quiet||prefs.text("vibrationPolicy","follow_dnd")=="always")
                        if(permitted)actuator=InputDevice.getDevice(work.device)?.let {actuator(it)}
                    }
                    resolvedGeneration=work.generation
                }
                if(!permitted||work.amplitude<=0||work.generation!=generation.get())continue
                runCatching {
                    actuator?.let {vibrator->
                        val level=if(vibrator.hasAmplitudeControl())work.amplitude.coerceIn(1,128)else VibrationEffect.DEFAULT_AMPLITUDE
                        // A finite microtexture ends even if UP is lost or the application dies.
                        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0,2,1,2),intArrayOf(0,level,0,level),-1),attributes)
                    }
                }.onFailure {actuator=null;permitted=false}
            }
        }finally{
            scheduled.set(false)
            if(pending.get()!=null&&scheduled.compareAndSet(false,true))worker.execute(::drain)
        }
    }
}

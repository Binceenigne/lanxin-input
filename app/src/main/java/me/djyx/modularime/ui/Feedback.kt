package me.djyx.modularime.ui
import android.content.Context
import android.media.AudioManager
import android.media.AudioAttributes
import android.media.SoundPool
import android.app.NotificationManager
import android.os.*
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import me.djyx.modularime.data.AppPrefs
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class Feedback(private val context:Context,private val prefs:AppPrefs) {
    private val audio=context.getSystemService(AudioManager::class.java)
    private val notifications=context.getSystemService(NotificationManager::class.java)
    private val vibrator=context.getSystemService(Vibrator::class.java)
    private var pool:SoundPool?=null
    private var soundId=0
    private var loaded=false
    private var last=0L
    companion object {
        val presets=linkedMapOf("system" to "系统", "soft" to "轻触", "crisp" to "清脆", "wood" to "木质", "glass" to "玻璃", "custom" to "自定义")
    }
    /** Original synthesized transients, no extracted/proprietary keyboard samples. */
    private fun presetFile(name:String):File {
        val file=File(context.cacheDir,"key-preset-v1-$name.wav");if(file.isFile)return file
        val rate=22050;val count=1764;val data=ByteBuffer.allocate(44+count*2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray());data.putInt(36+count*2);data.put("WAVEfmt ".toByteArray());data.putInt(16);data.putShort(1);data.putShort(1);data.putInt(rate);data.putInt(rate*2);data.putShort(2);data.putShort(16);data.put("data".toByteArray());data.putInt(count*2)
        var seed=271828
        for(i in 0 until count){
            val t=i.toDouble()/rate;seed=1664525*seed+1013904223;val noise=((seed ushr 8)/16777215.0)*2-1
            val attack=min(1.0,t/.001)
            val wave=when(name){
                "crisp"->(.65*noise+.35*sin(2*PI*2300*t))*exp(-t*160)
                "wood"->(sin(2*PI*610*t)+.35*sin(2*PI*1120*t))*exp(-t*95)
                "glass"->(sin(2*PI*1850*t)+.3*sin(2*PI*2930*t))*exp(-t*65)
                else->(.3*noise+.7*sin(2*PI*920*t))*exp(-t*150)
            }
            data.putShort((wave*attack*10500).toInt().coerceIn(-32768,32767).toShort())
        }
        file.writeBytes(data.array());return file
    }
    fun reload(){
        pool?.release();pool=null;loaded=false;soundId=0
        val custom=File(context.filesDir,"key-sound")
        val preset=prefs.text("soundPreset",if(custom.isFile)"custom"else"system")
        val file=if(preset in setOf("soft","crisp","wood","glass"))presetFile(preset)else if(preset=="custom")custom else File(context.cacheDir,"missing-system-sound")
        if(file.isFile && prefs.flag("sound")) {
            val p=SoundPool.Builder().setMaxStreams(3).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
            pool=p;p.setOnLoadCompleteListener {_,id,status->if(id==soundId)loaded=status==0};soundId=p.load(file.absolutePath,1)
        }
    }
    fun tap(view:View,kind:String="key") {
        val now=SystemClock.uptimeMillis();if(now-last<22)return;last=now
        val quiet=audio.ringerMode!=AudioManager.RINGER_MODE_NORMAL || notifications.currentInterruptionFilter!=NotificationManager.INTERRUPTION_FILTER_ALL
        vibrate(when(kind){"ai_charge_1"->.35f;"ai_charge_2"->.65f;"ai_trigger"->1.3f;else->1f})
        if(prefs.flag("sound") && !quiet) {
            val volume=prefs.number("volume",25).coerceIn(0,100)/100f
            if(loaded)pool?.play(soundId,volume,volume,1,0,1f)
            else if(Settings.System.getInt(context.contentResolver,Settings.System.SOUND_EFFECTS_ENABLED,0)!=0)audio.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD,volume)
        }
    }
    /** Gesture boundary acknowledgement never plays key audio. */
    fun lightHaptic(){vibrate(.35f,true)}
    private fun vibrate(strength:Float,light:Boolean=false){
        val always=prefs.text("vibrationPolicy","follow_dnd")=="always"
        val dnd=notifications.currentInterruptionFilter!=NotificationManager.INTERRUPTION_FILTER_ALL
        if(!prefs.flag("haptic",true)||!always&&dnd||!vibrator.hasVibrator())return
        val configured=prefs.number("vibrationMs",0).coerceIn(0,40)
        val duration=if(light)minOf(if(configured==0)6 else configured,6)else if(configured==0)8 else configured
        vibrator.vibrate(VibrationEffect.createOneShot(duration.toLong(),if(vibrator.hasAmplitudeControl())(prefs.number("amplitude",80)*strength).toInt().coerceIn(1,255)else VibrationEffect.DEFAULT_AMPLITUDE),
            AudioAttributes.Builder().setUsage(if(always)AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
    }
    fun close(){pool?.release();pool=null}
}

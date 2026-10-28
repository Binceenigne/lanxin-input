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

class Feedback(private val context:Context,private val prefs:AppPrefs) {
    private val audio=context.getSystemService(AudioManager::class.java)
    private val notifications=context.getSystemService(NotificationManager::class.java)
    private val vibrator=context.getSystemService(Vibrator::class.java)
    private var pool:SoundPool?=null
    private var soundId=0
    private var loaded=false
    private var last=0L
    fun reload(){
        pool?.release();pool=null;loaded=false;soundId=0
        val file=File(context.filesDir,"key-sound")
        if(file.isFile && prefs.flag("sound")) {
            val p=SoundPool.Builder().setMaxStreams(3).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
            pool=p;p.setOnLoadCompleteListener {_,id,status->if(id==soundId)loaded=status==0};soundId=p.load(file.absolutePath,1)
        }
    }
    fun tap(view:View,kind:String="key") {
        val now=SystemClock.uptimeMillis();if(now-last<22)return;last=now
        val quiet=audio.ringerMode!=AudioManager.RINGER_MODE_NORMAL || notifications.currentInterruptionFilter!=NotificationManager.INTERRUPTION_FILTER_ALL
        if(prefs.flag("haptic",true) && !quiet && Settings.System.getInt(context.contentResolver,Settings.System.HAPTIC_FEEDBACK_ENABLED,1)!=0) {
            val duration=prefs.number("vibrationMs",0).coerceIn(0,40)
            if(duration==0)view.performHapticFeedback(if(kind=="flick")HapticFeedbackConstants.CLOCK_TICK else HapticFeedbackConstants.KEYBOARD_TAP)
            else if(vibrator.hasVibrator())vibrator.vibrate(VibrationEffect.createOneShot(duration.toLong(),if(vibrator.hasAmplitudeControl())prefs.number("amplitude",80).coerceIn(1,255)else VibrationEffect.DEFAULT_AMPLITUDE))
        }
        if(prefs.flag("sound") && !quiet) {
            val volume=prefs.number("volume",25).coerceIn(0,100)/100f
            if(loaded)pool?.play(soundId,volume,volume,1,0,1f)
            else if(Settings.System.getInt(context.contentResolver,Settings.System.SOUND_EFFECTS_ENABLED,0)!=0)audio.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD,volume)
        }
    }
    fun close(){pool?.release();pool=null}
}

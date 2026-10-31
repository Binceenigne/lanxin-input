package me.djyx.modularime.speech

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import me.djyx.modularime.core.SpeechExpression
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sqrt

/** Optional streaming capture. Each chunk is gated on the main thread before transmission.
 * Audio/transcripts remain bounded in memory; no files, diagnostics or automatic fallback. */
class CloudSpeech(context:Context){
    private val app=context.applicationContext
    private val main=Handler(Looper.getMainLooper())
    private val capture=Executors.newSingleThreadExecutor {Thread(it,"cloud-asr-microphone")}
    private val client=QwenRealtimeClient()
    private class Run {
        val stop=AtomicBoolean();val ended=AtomicBoolean();val pending=AtomicInteger()
        @Volatile var audio:AudioRecord?=null
        var segments=emptyList<QwenRealtimeClient.Segment>()
        val expressions=SpeechExpression.Variation()
    }
    @Volatile private var current:Run?=null
    fun start(config:CloudSpeechProbe.Config,allowed:()->Boolean,result:(String,Boolean)->Unit,status:(String)->Unit,
        level:(Float)->Unit,language:String="auto",ended:()->Unit={},holdToTalk:Boolean=false){
        close();val state=Run();current=state
        fun valid()=current===state
        fun finish(message:String){
            state.stop.set(true);runCatching {state.audio?.stop()}
            if(valid()&&state.ended.compareAndSet(false,true)){level(0f);status(message);ended()}
        }
        if(!allowed()){finish("当前输入框未获云语音联网授权；可在设置切回本地语音");return}
        status("正在连接百炼实时语音…")
        client.start(config,language,true){event->if(valid())when(event){
            QwenRealtimeClient.Event.Ready->{
                if(state.stop.get()){client.finish();return@start}
                if(!allowed()){client.cancel();finish("云语音授权已变化，已停止上传");return@start}
                status(if(holdToTalk)"云端聆听 · 按住持续说话 · 松手结束"else"云端聆听 · 静默后结束")
                capture.execute {
                    val buffer=ShortArray(1600);var total=0L;var voiced=0L;var lastVoice=0L
                    fun post(block:()->Unit){main.post {if(valid())block()}}
                    try {
                        if(!valid()||state.stop.get())return@execute
                        val manager=app.getSystemService(AudioManager::class.java)
                        check(manager.mode!=AudioManager.MODE_IN_CALL&&manager.mode!=AudioManager.MODE_IN_COMMUNICATION)
                        check(app.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)
                        val min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);check(min>0)
                        val audio=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(min,6400))
                        state.audio=audio;check(audio.state==AudioRecord.STATE_INITIALIZED)
                        if(!valid()||state.stop.get())return@execute
                        audio.startRecording();check(audio.recordingState==AudioRecord.RECORDSTATE_RECORDING)
                        while(valid()&&!state.stop.get()){
                            if(Build.VERSION.SDK_INT>=29&&audio.activeRecordingConfiguration?.isClientSilenced==true)error("silenced")
                            val n=audio.read(buffer,0,buffer.size)
                            if(n<0){if(!state.stop.get())error("capture");break};if(n==0)continue
                            var energy=0.0
                            val bytes=ByteArray(n*2)
                            for(i in 0 until n){val value=buffer[i].toInt();bytes[i*2]=(value and 255).toByte();bytes[i*2+1]=(value shr 8).toByte();val sample=value/32768.0;energy+=sample*sample}
                            total+=n;val rms=sqrt(energy/n);if(rms>.009){voiced+=n;lastVoice=total}
                            if(state.pending.incrementAndGet()>8){bytes.fill(0);state.pending.decrementAndGet();error("backpressure")}
                            main.post {
                                state.pending.decrementAndGet()
                                try {if(valid()&&!state.ended.get()){
                                    if(!allowed()){client.cancel();finish("当前输入框或联网授权已变化，已停止上传")}
                                    else if(!client.appendPcm(bytes)){client.cancel();finish("云语音网络暂时跟不上，已保留已有文字；可切回本地")}
                                    else level((rms*9).toFloat().coerceIn(0f,1f))
                                }}finally{bytes.fill(0)}
                            }
                            if(!holdToTalk&&((voiced>=3200&&total-lastVoice>=28800)||(voiced<3200&&total>=128000)))break
                        }
                        post {if(!state.ended.get())status("正在完成云端识别…");client.finish()}
                    }catch(_:Throwable){post {client.cancel();finish("无法继续云端录音，请检查麦克风和网络；可切回本地语音")}}
                    finally {
                        state.audio?.let {runCatching {it.stop()};it.release()};state.audio=null;buffer.fill(0)
                    }
                }
            }
            is QwenRealtimeClient.Event.Transcript->{
                if(!allowed()){client.cancel();finish("当前输入框或联网授权已变化，已停止云语音");return@start}
                state.segments=event.segments;result(event.text,event.done)
            }
            is QwenRealtimeClient.Event.Error->finish(event.message)
            QwenRealtimeClient.Event.Ended->finish(if(state.segments.all {it.text.isBlank()})"没听清，点击开始重试"else"云端识别完成")
        }}
    }
    fun displayTranscript(raw:String,style:String):String {
        val segments=current?.segments?:return raw
        if(segments.joinToString(""){it.text}!=raw)return raw
        val variation=current?.expressions?:return raw
        return segments.mapIndexed {index,segment->if(segment.completed)variation.decorate(index,segment.text,segment.emotion,style)else segment.text}.joinToString("")
    }
    fun stop(){current?.let {it.stop.set(true);runCatching {it.audio?.stop()};if(it.audio==null)client.finish()}}
    fun close(){val previous=current;current=null;previous?.let {it.stop.set(true);runCatching {it.audio?.stop()}};client.cancel()}
    fun dispose(){close();capture.shutdown();client.close()}
}

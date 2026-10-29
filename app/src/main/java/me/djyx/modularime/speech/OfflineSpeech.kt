package me.djyx.modularime.speech

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import com.k2fsa.sherpa.onnx.*
import org.json.JSONObject
import java.io.File
import me.djyx.modularime.resources.ResourceCatalog
import me.djyx.modularime.resources.VerifiedDownloader
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

/** ONNX operations share one queue. Audio and results never touch disk/logs. */
object SpeechModel {
    val worker=Executors.newSingleThreadExecutor {Thread(it,"ime-onnx")}
    private var recognizer:OfflineRecognizer?=null
    private var activeLanguage=""
    private var verifiedDir:File?=null
    private val warming=AtomicBoolean()
    fun prewarm(context:Context,language:String="auto"){
        if(!warming.compareAndSet(false,true))return
        worker.execute {try {prepare(context.applicationContext,language)}catch(_:Throwable){/* Foreground start reports a real error. */}finally{warming.set(false)}}
    }
    @Volatile var ready=false;private set
    fun prepare(context:Context,language:String="auto"){
        val requested=language.takeIf {it in setOf("auto","zh","en")}?:"auto"
        if(ready && activeLanguage==requested)return
        val files=JSONObject(context.assets.open("speech/PACK.json").bufferedReader().use {it.readText()}).getJSONObject("files")
        val dir=File(context.filesDir,"speech").apply {mkdirs()}
        val modelSpec=ResourceCatalog(context).specs.single {it.group=="speech"}
        if(verifiedDir==null)for(name in listOf("model.int8.onnx","tokens.txt")){
            val dest=File(dir,name);val expected=files.getString(name)
            if(name=="model.int8.onnx"){
                check(ResourceCatalog.verifiedCached(dest,modelSpec)){"离线语音模型尚未下载或校验失败，请在应用引导中准备资源"}
            }else if(!dest.exists()||VerifiedDownloader.sha256(dest)!=expected){
                val staged=File(dir,"$name.new")
                context.assets.open("speech/$name").use {src->staged.outputStream().use {src.copyTo(it)}}
                check(VerifiedDownloader.sha256(staged)==expected){"Speech model checksum mismatch"}
                check(staged.renameTo(dest)){"Speech model install failed"}
            }
        }
        verifiedDir=dir
        ready=false;recognizer?.release();recognizer=null
        recognizer=OfflineRecognizer(config=OfflineRecognizerConfig(modelConfig=OfflineModelConfig(
            senseVoice=OfflineSenseVoiceModelConfig(model=File(dir,"model.int8.onnx").path,language=requested,useInverseTextNormalization=true),
            tokens=File(dir,"tokens.txt").path,numThreads=2,debug=false,provider="cpu")))
        activeLanguage=requested;ready=true
    }
    /** Real model entry point, also exercised with official audio fixtures on device. */
    fun recognize(context:Context,samples:FloatArray,language:String="auto"):String{
        prepare(context,language);val engine=checkNotNull(recognizer);val stream=engine.createStream()
        try{stream.acceptWaveform(samples,16000);engine.decode(stream)
            return engine.getResult(stream).text.replace(Regex("<\\|[^|]*\\|>"),"").trim()
        }finally{stream.release()}
    }
}

/** SenseVoice is non-streaming: re-decode bounded in-memory audio for revision previews.
 * Capture has a separate queue so inference cannot block the microphone.
 * Each run owns its recorder: a stale run can never stop a newer run.
 */
class OfflineSpeech(context:Context){
    private val app=context.applicationContext
    private val main=Handler(Looper.getMainLooper())
    private val capture=Executors.newSingleThreadExecutor {Thread(it,"ime-microphone")}
    private val generation=AtomicLong()
    private class Run(val ticket:Long){val stop=AtomicBoolean();val decoding=AtomicBoolean();val blocked=AtomicBoolean();@Volatile var audio:AudioRecord?=null}
    @Volatile private var current:Run?=null
    fun prewarm(language:String="auto"){SpeechModel.prewarm(app,language)}
    fun start(result:(String,Boolean)->Unit,status:(String)->Unit,level:(Float)->Unit,language:String="auto",ended:()->Unit={},holdToTalk:Boolean=false){
        close();val run=Run(generation.get());current=run
        fun valid()=current===run && generation.get()==run.ticket
        fun post(block:()->Unit){main.post {if(valid())block()}}
        status("正在载入离线模型…")
        capture.execute captureTask@{
            val samples=FloatArray(16000*30);val buffer=ShortArray(1600);var count=0
            var voiced=0;var lastVoice=0;var lastDecode=0
            fun decode(final:Boolean){
                if(!final && !run.decoding.compareAndSet(false,true))return
                val snapshot=samples.copyOf(count);val hasVoice=voiced>=1600
                SpeechModel.worker.execute decodeTask@{
                    try{
                        if(!valid()||run.blocked.get())return@decodeTask
                        val text=if(hasVoice)SpeechModel.recognize(app,snapshot,language)else ""
                        post {if(!run.blocked.get()){if(final)level(0f);result(text,final);if(final){status(if(text.isEmpty())"没听清，点击开始重试"else"识别完成");ended()}}}
                    }catch(_:Throwable){post {if(!run.blocked.get()){level(0f);status("离线识别失败，请重新准备模型后重试");if(final)ended()}}}
                    finally{snapshot.fill(0f);run.decoding.set(false)}
                }
            }
            try{
                SpeechModel.worker.submit {SpeechModel.prepare(app,language)}.get()
                if(!valid()||run.stop.get()){post {status("已停止，点击开始录音");ended()};return@captureTask}
                val manager=app.getSystemService(AudioManager::class.java)
                if(manager.mode==AudioManager.MODE_IN_CALL || manager.mode==AudioManager.MODE_IN_COMMUNICATION){
                    post {status("麦克风正用于通话，请结束通话后点开始录音");ended()};return@captureTask
                }
                check(app.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)
                val min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
                check(min>0)
                val audio=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(min,6400))
                run.audio=audio;check(audio.state==AudioRecord.STATE_INITIALIZED)
                audio.startRecording();check(audio.recordingState==AudioRecord.RECORDSTATE_RECORDING)
                post {status("正在聆听 · ${if(language=="en")"English"else if(language=="zh")"普通话"else"中英自动"} · 静默后自动结束")}
                while(valid()&&!run.stop.get()&&count<samples.size){
                    if(Build.VERSION.SDK_INT>=29 && audio.activeRecordingConfiguration?.isClientSilenced==true){
                        run.blocked.set(true)
                        post {level(0f);status("麦克风被其他应用占用，请结束录音后点开始录音");ended()};return@captureTask
                    }
                    val n=audio.read(buffer,0,minOf(buffer.size,samples.size-count))
                    if(n<0){if(!run.stop.get())error("Microphone read failed");break};if(n==0)continue
                    var energy=0.0
                    for(i in 0 until n){val v=buffer[i]/32768f;samples[count++]=v;energy+=v*v}
                    val rms=sqrt(energy/n)
                    if(rms>.009){voiced+=n;lastVoice=count}
                    post {level((rms*9).toFloat().coerceIn(0f,1f))}
                    if(voiced>=3200 && count-lastDecode>=24000){lastDecode=count;decode(false)}
                    if(!holdToTalk&&((voiced>=3200&&count-lastVoice>=28800)||(voiced<3200&&count>=128000)))break
                }
                if(valid()){post {status(if(holdToTalk&&count>=samples.size)"已到单次30秒上限，正在完成识别…"else"正在完成本机识别…")};decode(true)}
            }catch(_:Throwable){post {level(0f);status("无法启动离线语音，请检查麦克风权限和模型状态");ended()}}
            finally{run.audio?.let {runCatching {it.stop()};it.release()};run.audio=null;buffer.fill(0);samples.fill(0f)}
        }
    }
    fun stop(){current?.let {it.stop.set(true);runCatching {it.audio?.stop()}}}
    fun close(){generation.incrementAndGet();stop();current=null}
    fun dispose(){close();capture.shutdown()}
}


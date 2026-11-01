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
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.sqrt

/** ONNX operations share one queue. Audio and results never touch disk/logs. */
object SpeechModel {
    val worker=Executors.newSingleThreadExecutor {Thread(it,"ime-onnx")}
    private val main=Handler(Looper.getMainLooper())
    private val listeners=java.util.concurrent.CopyOnWriteArraySet<()->Unit>()
    fun listen(listener:()->Unit){listeners.add(listener)}
    fun remove(listener:()->Unit){listeners.remove(listener)}
    private fun publishReady(value:Boolean){if(ready==value)return;ready=value;main.post {listeners.forEach {it()}}}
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
        publishReady(false);recognizer?.release();recognizer=null
        recognizer=OfflineRecognizer(config=OfflineRecognizerConfig(modelConfig=OfflineModelConfig(
            senseVoice=OfflineSenseVoiceModelConfig(model=File(dir,"model.int8.onnx").path,language=requested,useInverseTextNormalization=true),
            tokens=File(dir,"tokens.txt").path,numThreads=2,debug=false,provider="cpu")))
        activeLanguage=requested;publishReady(true)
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
    private class Run(val ticket:Long){
        val stop=AtomicBoolean();val decoding=AtomicBoolean();val blocked=AtomicBoolean()
        val capturing=AtomicBoolean();val halt=AtomicBoolean()
        @Volatile var audio:AudioRecord?=null
        @Volatile var segments:HoldSpeechSegments?=null
        @Volatile var holdFailure=false
        @Volatile var holdSaturated=false
        val holdEmission=AtomicReference<HoldSpeechSegments.Emission?>()
        val holdDeliveryScheduled=AtomicBoolean()
    }
    @Volatile private var current:Run?=null
    fun prewarm(language:String="auto"){SpeechModel.prewarm(app,language)}
    /** Reuse captured cloud PCM after a failed session; never open another recorder
     * or persist audio. A conflicting decoder revision retains the prior transcript. */
    fun recover(samples:FloatArray,prior:String,language:String,allowed:()->Boolean,result:(String,Boolean)->Unit,status:(String)->Unit,ended:()->Unit){
        val ticket=generation.get()
        status("云语音不可用，正在用本地模型恢复本次录音…")
        SpeechModel.worker.execute {
            val recovered=runCatching {if(generation.get()==ticket)SpeechModel.recognize(app,samples,language)else ""}.getOrDefault("")
            samples.fill(0f)
            main.post {if(generation.get()==ticket&&allowed()){
                val kept=SpeechRecoveryBuffer.preserve(prior,recovered)
                result(kept,true)
                status(if(recovered.isNotBlank()&&kept==recovered)"本次录音已由本地识别恢复"else"本地恢复未能确认新文字，已保留此前转写")
                ended()
            }}
        }
    }
    fun start(result:(String,Boolean)->Unit,status:(String)->Unit,level:(Float)->Unit,language:String="auto",ended:()->Unit={},holdToTalk:Boolean=false){
        close();val run=Run(generation.get());current=run
        fun valid()=current===run && generation.get()==run.ticket
        fun post(block:()->Unit){main.post {if(valid())block()}}
        status("正在载入离线模型…")
        if(holdToTalk){startHeld(run,result,status,level,language,ended);return}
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
                    if((voiced>=3200&&count-lastVoice>=28800)||(voiced<3200&&count>=128000))break
                }
                if(valid()){post {status("正在完成本机识别…")};decode(true)}
            }catch(_:Throwable){post {level(0f);status("无法启动离线语音，请检查麦克风权限和模型状态");ended()}}
            finally{run.audio?.let {runCatching {it.stop()};it.release()};run.audio=null;buffer.fill(0);samples.fill(0f)}
        }
    }
    private fun startHeld(run:Run,result:(String,Boolean)->Unit,status:(String)->Unit,level:(Float)->Unit,language:String,ended:()->Unit){
        fun valid()=current===run&&generation.get()==run.ticket
        fun post(block:()->Unit){main.post {if(valid())block()}}
        fun halt(message:String){
            run.halt.set(true);runCatching {run.audio?.stop()}
            post {level(0f);status(message)}
        }
        lateinit var segments:HoldSpeechSegments
        fun deliverHeld(){
            if(!run.holdDeliveryScheduled.compareAndSet(false,true))return
            main.post {
                run.holdDeliveryScheduled.set(false)
                val emission=run.holdEmission.getAndSet(null)
                if(valid()&&emission!=null&&segments.isCurrent(emission)){
                    if(emission.final)level(0f)
                    result(emission.text,emission.final)
                    if(emission.final&&valid()&&segments.isCurrent(emission)){
                        status(when{
                            run.holdFailure->"部分片段未识别成功，已保留此前完成的结果"
                            run.holdSaturated->"已完成接收的片段；本机曾跟不上，请重新按住继续"
                            emission.text.isEmpty()->"没听清，按住空格重试"
                            else->"识别完成"
                        })
                        ended()
                    }
                }
                if(valid()&&run.holdEmission.get()!=null)deliverHeld()
            }
        }
        segments=HoldSpeechSegments(
            execute={task->SpeechModel.worker.execute {task()}},
            recognize={audio->SpeechModel.recognize(app,audio,language)},
            // Coalesce UI delivery too: a stalled main thread retains one current transcript,
            // not an ever-growing queue of complete prefix strings from past revisions.
            emit={emission->
                run.holdEmission.updateAndGet {pending->HoldSpeechSegments.latestEmission(pending,emission)}
                deliverHeld()
            },
            failure={run.holdFailure=true;halt("离线识别失败，请松手完成已识别片段后重试")},
            saturation={run.holdSaturated=true;halt("本机识别暂时跟不上，请松手完成已接收片段")}
        )
        run.segments=segments
        // Preparation never waits on the microphone queue. A released/cancelled gesture cannot
        // start recording later when a preceding native inference finally leaves this queue.
        SpeechModel.worker.execute prepareHeld@{
            try{
                if(!valid()||run.stop.get())return@prepareHeld
                SpeechModel.prepare(app,language)
                if(!valid()||run.stop.get()||run.halt.get())return@prepareHeld
                capture.execute captureHeld@{
                    val buffer=ShortArray(1600)
                    run.capturing.set(true)
                    try{
                        if(!valid()||run.stop.get()||run.halt.get())return@captureHeld
                        val manager=app.getSystemService(AudioManager::class.java)
                        if(manager.mode==AudioManager.MODE_IN_CALL||manager.mode==AudioManager.MODE_IN_COMMUNICATION){
                            halt("麦克风正用于通话，请松手后重试");return@captureHeld
                        }
                        check(app.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)
                        val min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
                        check(min>0)
                        val audio=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(min,6400))
                        run.audio=audio;check(audio.state==AudioRecord.STATE_INITIALIZED)
                        if(!valid()||run.stop.get()||run.halt.get())return@captureHeld
                        audio.startRecording();check(audio.recordingState==AudioRecord.RECORDSTATE_RECORDING)
                        post {status("正在聆听 · 按住持续说话 · 松手结束 · 上滑取消")}
                        while(valid()&&!run.stop.get()&&!run.halt.get()){
                            if(Build.VERSION.SDK_INT>=29&&audio.activeRecordingConfiguration?.isClientSilenced==true){
                                halt("麦克风被其他应用占用，请松手后重试");break
                            }
                            val n=audio.read(buffer,0,buffer.size)
                            if(n<0){if(!run.stop.get()&&!run.halt.get())error("Microphone read failed");break}
                            if(n==0)continue
                            if(!valid()||run.halt.get())break
                            var energy=0.0
                            for(i in 0 until n){val sample=buffer[i]/32768f;energy+=sample*sample}
                            val rms=sqrt(energy/n)
                            post {level((rms*9).toFloat().coerceIn(0f,1f))}
                            if(segments.append(buffer,n,rms>.009)!=HoldSpeechSegments.Append.ACCEPTED)break
                        }
                    }catch(_:Throwable){if(valid()&&!run.stop.get())halt("无法继续录音，请松手完成已接收片段后重试")}
                    finally{
                        run.audio?.let {runCatching {it.stop()};it.release()};run.audio=null
                        buffer.fill(0);run.capturing.set(false)
                        // Preserve the final read before sealing: stop() only asks a live capture
                        // to exit, and this finally flushes its short tail without blocking it.
                        if(valid()&&run.stop.get())segments.finish()
                    }
                }
            }catch(_:Throwable){if(valid())segments.fail()}
        }
    }
    fun stop(){current?.let {
        it.stop.set(true);runCatching {it.audio?.stop()}
        if(!it.capturing.get())it.segments?.finish()
    }}
    fun close(){
        generation.incrementAndGet();val run=current;current=null
        run?.let {it.stop.set(true);it.halt.set(true);it.segments?.cancel();it.holdEmission.set(null);runCatching {it.audio?.stop()}}
    }
    fun dispose(){close();capture.shutdown()}
}


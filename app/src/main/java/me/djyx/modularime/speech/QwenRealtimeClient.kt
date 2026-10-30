package me.djyx.modularime.speech

import android.os.Handler
import android.os.Looper
import okhttp3.*
import org.json.JSONObject
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** ASR-only WebSocket transport. No microphone, logs, text/audio files or provider fallback. */
class QwenRealtimeClient internal constructor(private val http:OkHttpClient,private val dispatch:((()->Unit)->Unit),
    private val readyTimeoutMs:Long=12000,private val finishTimeoutMs:Long=15000){
    constructor():this(OkHttpClient.Builder().connectTimeout(8,TimeUnit.SECONDS).readTimeout(0,TimeUnit.SECONDS)
        .pingInterval(20,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build(),
        {block->Handler(Looper.getMainLooper()).post {block()}})
    data class Segment(val id:String,val text:String,val emotion:String="",val completed:Boolean=false)
    sealed class Event {
        data object Ready:Event()
        data class Transcript(val text:String,val done:Boolean,val segments:List<Segment>):Event()
        data class Error(val message:String):Event()
        data object Ended:Event()
    }
    private class Run(val config:CloudSpeechProbe.Config,val event:(Event)->Unit){
        var socket:WebSocket?=null;var terminal=false;var created=false;var ready=false;var finishing=false;var finishRequested=false
        var sequence=0L
        val segments=linkedMapOf<String,Segment>()
    }
    private val lock=Any();private var run:Run?=null;private var closed=false
    private val timer=Executors.newSingleThreadScheduledExecutor {Thread(it,"cloud-asr-timeout").apply {isDaemon=true}}
    private fun emit(state:Run,event:Event){dispatch {synchronized(lock){if(run===state&&!closed)state.event(event)}}}
    private fun fail(state:Run,message:String){
        synchronized(lock){if(run!==state||state.terminal)return;state.terminal=true;state.socket?.cancel()}
        emit(state,Event.Error(message))
    }
    fun start(config:CloudSpeechProbe.Config,language:String="auto",vad:Boolean=true,event:(Event)->Unit){
        cancel()
        val state=synchronized(lock){if(closed)return;Run(config,event).also {run=it}}
        val url=runCatching {CloudSpeechProbe.endpoint(config)}.getOrElse {fail(state,"请使用已配置的百炼 HTTPS 地址、实时语音模型与有效 Key");return}
        if(language !in setOf("auto","zh","en")){fail(state,"不支持此语音语言");return}
        val request=Request.Builder().url(url).header("Authorization","Bearer ${config.key}").build()
        timer.schedule({synchronized(lock){if(!state.ready)fail(state,"云语音会话配置超时；可切回本地语音")}},readyTimeoutMs,TimeUnit.MILLISECONDS)
        val socket=http.newWebSocket(request,object:WebSocketListener(){
            override fun onOpen(webSocket:WebSocket,response:Response){synchronized(lock){
                if(run!==state||state.terminal){webSocket.cancel();return};state.socket=webSocket
                val session=JSONObject().put("input_audio_format","pcm").put("sample_rate",16000)
                    .put("input_audio_transcription",JSONObject().apply {if(language!="auto")put("language",language)})
                    .put("turn_detection",if(vad)JSONObject().put("type","server_vad").put("threshold",0.0).put("silence_duration_ms",800)else JSONObject.NULL)
                if(!webSocket.send(JSONObject().put("type","session.update").put("event_id","config").put("session",session).toString()))fail(state,"云语音会话配置未发送")
            }}
            override fun onMessage(webSocket:WebSocket,text:String){synchronized(lock){
                if(run!==state||state.terminal)return
                if(text.length>131072){fail(state,"云语音响应超出安全限制");return}
                try {
                    val message=JSONObject(text)
                    when(message.optString("type")){
                        "error","conversation.item.input_audio_transcription.failed"->fail(state,"云语音服务拒绝或未完成识别；请检查模型、授权与配额")
                        "session.created"->{
                            val model=message.optJSONObject("session")?.optString("model").orEmpty()
                            if(model!=config.model.trim()){fail(state,"云语音未确认指定模型，本次不可采用");return}
                            state.created=true
                        }
                        "session.updated"->{
                            if(!state.created){fail(state,"云语音会话确认顺序不兼容");return}
                            if(!state.ready){state.ready=true;emit(state,Event.Ready)}
                            if(state.finishRequested)finish()
                        }
                        "input_audio_buffer.committed","input_audio_buffer.speech_started"->register(state,message.optString("item_id"))
                        "conversation.item.created"->register(state,message.optJSONObject("item")?.optString("id").orEmpty())
                        "conversation.item.input_audio_transcription.text","conversation.item.input_audio_transcription.completed"->{
                            if(!state.ready){fail(state,"云语音在会话就绪前返回文本");return}
                            val id=message.optString("item_id");if(!register(state,id))return
                            val final=message.optString("type").endsWith(".completed")
                            val prior=state.segments.getValue(id)
                            if(prior.completed&&!final)return
                            val value=if(final)message.getString("transcript")else message.getString("text")+message.optString("stash")
                            if(value.length>20000||value.any {it.code<32&&it!='\n'&&it!='\t'}){fail(state,"云语音文本格式或长度不兼容");return}
                            state.segments[id]=Segment(id,value,message.optString("emotion").takeIf {it in emotions}.orEmpty(),final)
                            val snapshot=state.segments.values.toList();val full=snapshot.joinToString(""){it.text}
                            if(full.length>20000){fail(state,"本次语音过长，已保留此前文字；请重新录音");return}
                            emit(state,Event.Transcript(full,false,snapshot))
                        }
                        "session.finished"->{
                            if(!state.ready||!state.finishing||state.segments.values.any {!it.completed&&it.text.isNotEmpty()}){fail(state,"云语音未完整结束，已保留已有文字");return}
                            state.terminal=true
                            val segments=state.segments.values.toList();emit(state,Event.Transcript(segments.joinToString(""){it.text},true,segments));emit(state,Event.Ended)
                            webSocket.close(1000,"finished")
                        }
                    }
                }catch(_:Exception){fail(state,"云语音事件格式不兼容，本次不可采用")}
            }}
            override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){
                fail(state,if(response!=null)"云语音连接 HTTP ${response.code}；请检查当前百炼区域、Key与模型授权"else"云语音连接中断；可切回本地语音")
            }
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String){
                if(!state.terminal)fail(state,"云语音会话提前关闭，已保留已有文字")else webSocket.close(1000,"finished")
            }
            override fun onClosed(webSocket:WebSocket,code:Int,reason:String){if(!state.terminal)fail(state,"云语音会话提前关闭，已保留已有文字")}
        })
        synchronized(lock){if(run===state&&!state.terminal)state.socket=socket else socket.cancel()}
    }
    private fun register(state:Run,id:String):Boolean {
        if(id.isEmpty()||id.length>256){fail(state,"云语音结果缺少有效片段标识");return false}
        if(!state.segments.containsKey(id)){
            if(state.segments.size>=512){fail(state,"本次语音片段过多，请重新录音");return false}
            state.segments[id]=Segment(id,"")
        }
        return true
    }
    fun appendPcm(bytes:ByteArray):Boolean=synchronized(lock){
        val state=run?:return false
        if(!state.ready||state.terminal||state.finishing||state.finishRequested||bytes.isEmpty()||bytes.size>6400||bytes.size%2!=0)return false
        val socket=state.socket?:return false
        if(socket.queueSize()>65536){fail(state,"云语音网络暂时跟不上，已停止上传；可切回本地");return false}
        socket.send(JSONObject().put("type","input_audio_buffer.append").put("event_id","audio_${++state.sequence}").put("audio",Base64.getEncoder().encodeToString(bytes)).toString())
    }
    fun finish(){synchronized(lock){
        val state=run?:return
        if(state.terminal||state.finishing)return
        state.finishRequested=true;if(!state.ready)return
        state.finishing=true
        if(state.socket?.send(JSONObject().put("type","session.finish").put("event_id","finish").toString())!=true){fail(state,"云语音结束请求未发送");return}
        timer.schedule({synchronized(lock){if(state.finishing&&!state.terminal)fail(state,"云语音结束确认超时，已保留已有文字")}},finishTimeoutMs,TimeUnit.MILLISECONDS)
    }}
    fun cancel(){synchronized(lock){run?.socket?.cancel();run=null}}
    fun close(){synchronized(lock){closed=true;cancel()};timer.shutdownNow();http.dispatcher.executorService.shutdown();cleanup.execute {http.connectionPool.evictAll()}}
    companion object {
        private val emotions=setOf("surprised","neutral","happy","sad","disgusted","angry","fearful")
        private val cleanup=Executors.newSingleThreadExecutor {Thread(it,"cloud-asr-cleanup").apply {isDaemon=true}}
    }
}

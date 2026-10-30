package me.djyx.modularime.speech

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.MessageDigest

/** Explicit connection check only. Never captures or sends audio. */
class CloudSpeechProbe internal constructor(private val client:QwenRealtimeClient){
    constructor():this(QwenRealtimeClient())
    data class Config(val baseUrl:String,val key:String,val model:String=DEFAULT_MODEL)
    data class Result(val success:Boolean,val message:String)
    private var generation=0L
    fun probe(config:Config,done:(Result)->Unit){
        cancel();val ticket=generation;var ready=false;var terminal=false
        fun finish(result:Result){if(generation==ticket&&!terminal){terminal=true;done(result)}}
        client.start(config,"auto",false){event->if(generation==ticket)when(event){
            QwenRealtimeClient.Event.Ready->{ready=true;client.finish()}
            QwenRealtimeClient.Event.Ended->finish(Result(ready,"实时云语音连接与会话配置成功；未采集或发送音频"))
            is QwenRealtimeClient.Event.Error->finish(Result(false,event.message))
            is QwenRealtimeClient.Event.Transcript->Unit
        }}
    }
    fun cancel(){generation++;client.cancel()}
    fun close(){generation++;client.close()}
    companion object {
        const val DEFAULT_MODEL="qwen3-asr-flash-realtime"
        private val workspace=Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.(?:cn-beijing|ap-southeast-1)\\.maas\\.aliyuncs\\.com")
        fun validateModel(value:String):String=value.trim().also {
            require(it.length in 1..160&&Regex("qwen[0-9.]*-asr(?:-[A-Za-z0-9.]+)*-realtime(?:-[A-Za-z0-9.-]+)?").matches(it)){"请输入百炼千问 ASR Realtime 模型 ID"}
        }
        private fun base(value:String):HttpUrl?=value.trim().toHttpUrlOrNull()?.takeIf {
            it.isHttps&&it.port==443&&it.username.isEmpty()&&it.password.isEmpty()&&it.query==null&&it.fragment==null&&
                (it.host in setOf("dashscope.aliyuncs.com","dashscope-intl.aliyuncs.com")||workspace.matches(it.host))
        }
        fun isSupportedBase(value:String)=base(value)!=null
        internal fun endpoint(config:Config):HttpUrl {
            val source=base(config.baseUrl)?:throw IllegalArgumentException("仅支持当前明确配置的百炼 HTTPS 地址")
            val model=validateModel(config.model)
            require(config.key.isNotBlank()&&config.key.length<=8192&&config.key.all {it.code in 33..126}){"请配置有效的当前百炼 Key"}
            return source.newBuilder().encodedPath("/api-ws/v1/realtime").query(null).addQueryParameter("model",model).build()
        }
        fun binding(config:Config):String {
            val endpoint=endpoint(config)
            val value=endpoint.toString()+"\u0000"+config.key
            return MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}
        }
    }
}

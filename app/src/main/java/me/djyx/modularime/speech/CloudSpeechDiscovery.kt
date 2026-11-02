package me.djyx.modularime.speech

import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Same-origin, bounded catalogue discovery. Only an actual WebSocket probe can enable speech. */
class CloudSpeechDiscovery internal constructor(private val http:OkHttpClient){
    constructor():this(OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).connectTimeout(6,TimeUnit.SECONDS).readTimeout(6,TimeUnit.SECONDS).callTimeout(9,TimeUnit.SECONDS).build())
    @Volatile private var call:Call?=null
    fun cancel(){call?.cancel();call=null}
    fun close(){cancel();http.dispatcher.executorService.shutdown();http.connectionPool.evictAll()}
    /** Run on an I/O executor. Never forward credentials to guessed or third-party hosts. */
    fun models(base:String,key:String,requested:String="",allowed:()->Boolean={true}):List<String>{
        check(allowed())
        require(CloudSpeechProbe.isSupportedBase(base)){"请填写百炼 HTTPS 服务地址"}
        CloudSpeechProbe.endpoint(CloudSpeechProbe.Config(base,key)) // Validate key before building any request.
        if(requested.isNotBlank())return listOf(CloudSpeechProbe.validateModel(requested))
        val url=base.trimEnd('/').toHttpUrl().newBuilder().addPathSegment("models").build()
        val found=runCatching {
            val request=http.newCall(Request.Builder().url(url).header("Authorization","Bearer $key").get().build())
            call=request
            if(!allowed()){request.cancel();error("Cancelled discovery")}
            request.execute().use {response->
                require(response.isSuccessful)
                val source=response.body?.source()?:error("Empty catalogue")
                require(!source.request(512*1024L+1)){"Catalogue too large"}
                val data=JSONObject(source.readUtf8()).getJSONArray("data")
                require(data.length()<=2048)
                (0 until data.length()).mapNotNull {index->runCatching {CloudSpeechProbe.validateModel(data.getJSONObject(index).getString("id"))}.getOrNull()}.distinct()
            }
        }.getOrDefault(emptyList())
        call=null
        // A missing catalogue is not proof of failure or support. Test the standard model live.
        return (listOf(CloudSpeechProbe.DEFAULT_MODEL)+found.sorted()).distinct().take(3)
    }
}

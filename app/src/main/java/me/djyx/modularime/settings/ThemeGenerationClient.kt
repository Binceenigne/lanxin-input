package me.djyx.modularime.settings

import android.os.Handler
import android.os.Looper
import me.djyx.modularime.data.AppearancePreferences
import me.djyx.modularime.data.AiPreferences
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One explicit intention request. Uses existing encrypted credentials; never receives host input. */
class ThemeGenerationClient internal constructor(private val client:OkHttpClient,private val dispatch:(()->Unit)->Unit) {
    constructor():this(newClient(),mainDispatcher())
    companion object {
        private fun newClient()=OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS).readTimeout(50,TimeUnit.SECONDS).callTimeout(70,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
        private fun mainDispatcher():(()->Unit)->Unit {val handler=Handler(Looper.getMainLooper());return {handler.post(it);Unit}}
        private val socketCleanup=java.util.concurrent.Executors.newSingleThreadExecutor {action->Thread(action,"theme-socket-cleanup").apply {isDaemon=true}}
        /** Shared strict production/test boundary; malformed or incomplete output never becomes a palette. */
        fun parseEnvelope(text:String):JSONObject {
            require(text.toByteArray(Charsets.UTF_8).size<=65536){"模型响应过大，已拒绝"}
            fun objectFrom(raw:String):JSONObject {
                val parser=JSONTokener(raw);val value=parser.nextValue() as? JSONObject?:error("模型结果不是JSON对象")
                require(parser.nextClean()=='\u0000'){"模型结果包含额外文本"};return value
            }
            val envelope=objectFrom(text);val choices=envelope.getJSONArray("choices");require(choices.length()==1)
            val choice=choices.getJSONObject(0);require(choice.optString("finish_reason")=="stop"){"模型结果未完整结束，未应用"}
            val message=choice.getJSONObject("message");require(!message.has("tool_calls")&&!message.has("function_call"))
            require(message.isNull("refusal")||message.optString("refusal").isBlank())
            require(message.get("content") is String)
            val raw=message.getString("content");require(raw.length<=4096)
            val item=objectFrom(raw);require(item.keys().asSequence().toSet()==setOf("name","dark","colors"))
            require(item.get("name") is String&&item.get("dark") is Boolean&&item.get("colors") is JSONObject)
            AppearancePreferences.validateCustomThemes(JSONArray().put(JSONObject(item.toString()).put("id","custom_generated")).toString())
            return item
        }
    }
    private var call:Call?=null
    private var revision=0
    fun cancel(){revision++;call?.cancel();call=null}
    fun close(){cancel();client.dispatcher.executorService.shutdown();socketCleanup.execute {client.connectionPool.evictAll()}}
    fun generate(baseUrl:String,key:String,intention:String,backgroundSwatches:JSONObject?=null,model:String=AiPreferences.DEFAULT_MODEL,done:(Result<JSONObject>)->Unit){
        cancel();val generation=revision
        fun emit(result:Result<JSONObject>){dispatch {if(generation==revision)done(result)}}
        val modelId=runCatching {AiPreferences.validateModel(model)}.getOrElse {emit(Result.failure(it));return}
        val base=baseUrl.trim().trimEnd('/').toHttpUrlOrNull()
        if(base==null||base.scheme!="https"||base.username.isNotEmpty()||base.password.isNotEmpty()||base.query!=null||base.fragment!=null){emit(Result.failure(IllegalArgumentException("请配置无查询参数的 HTTPS 服务地址")));return}
        if(key.isBlank()||key.length>8192||key.any {it.code !in 33..126}){emit(Result.failure(IllegalArgumentException("请先配置有效 API Key")));return}
        val endpoint=if(base.encodedPath.endsWith("/chat/completions"))base else base.newBuilder().addPathSegments("chat/completions").build()
        val prompt="你是输入法配色设计师。根据用户意象生成一套可读、协调、覆盖完整键盘的配色。仅返回一个JSON对象，字段必须恰好为name(优先2到4字的简短中文名称，最长40字)、dark(布尔)、colors(对象)。colors必须恰好有canvas键盘底色、candidate候选栏、label主文字、muted副文字、accent强调色、accent2辅助色、fill键帽、border边框八个字段，每个都是#RRGGBB六位颜色。深色背景配浅字，浅色背景配深字，主文字应达到WCAG 4.5:1。不要Markdown、解释、代码围栏或其它字段。"
        val body=JSONObject().put("model",modelId).put("stream",false).put("max_tokens",1000).put("thinking",JSONObject().put("type","disabled")).put("response_format",JSONObject().put("type","json_object"))
            .put("messages",JSONArray().put(JSONObject().put("role","system").put("content",prompt)).put(JSONObject().put("role","user").put("content",if(backgroundSwatches==null)intention else JSONObject().put("intention",intention).put("backgroundSwatches",backgroundSwatches).toString())))
        val request=Request.Builder().url(endpoint).header("Authorization","Bearer $key").post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        call=client.newCall(request).also {active->active.enqueue(object:Callback {
            override fun onFailure(call:Call,error:IOException){emit(Result.failure(IOException("配色请求中断或超时，请重试")))}
            override fun onResponse(call:Call,response:Response){response.use {r->
                val result=runCatching {
                    check(r.isSuccessful){when(r.code){401,403->"服务拒绝授权，请检查密钥";429->"请求过多或额度不足，请稍后重试";else->"配色服务返回错误（${r.code}）"}}
                    val source=requireNotNull(r.body).source();source.request(65537);require(source.buffer.size<=65536){"模型响应过大，已拒绝"}
                    parseEnvelope(source.readUtf8())
                }.recoverCatching {error->throw IOException(if(error.message?.contains("服务")==true||error.message?.contains("模型")==true)error.message else "模型未返回完整、有效的八色 JSON，本次未应用")}
                emit(result)
            }}
        })}
    }
}

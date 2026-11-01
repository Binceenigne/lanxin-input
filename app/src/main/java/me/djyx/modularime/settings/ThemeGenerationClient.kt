package me.djyx.modularime.settings

import android.os.Handler
import android.os.Looper
import me.djyx.modularime.data.AppearancePreferences
import me.djyx.modularime.data.AiPreferences
import me.djyx.modularime.ai.ReasoningPolicy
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
import okio.BufferedSource
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One explicit intention request. Uses existing encrypted credentials; never receives host input. */
class ThemeGenerationClient internal constructor(private val client:OkHttpClient,private val dispatch:(()->Unit)->Unit) {
    constructor():this(newClient(),mainDispatcher())
    companion object {
        // The result remains a small eight-colour object. Hidden reasoning has a separate,
        // bounded allowance and must never become palette text or a host-editor write.
        internal const val MAX_RESPONSE_BYTES=8L*1024*1024
        internal const val GENERATION_TOKENS=32768
        private fun newClient()=OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS).readTimeout(180,TimeUnit.SECONDS).callTimeout(600,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
        private fun mainDispatcher():(()->Unit)->Unit {val handler=Handler(Looper.getMainLooper());return {handler.post(it);Unit}}
        private val socketCleanup=java.util.concurrent.Executors.newSingleThreadExecutor {action->Thread(action,"theme-socket-cleanup").apply {isDaemon=true}}
        private class ServiceFailure(message:String):IOException(message)
        internal fun paletteResponseFormat(policy:ReasoningPolicy.Policy):JSONObject? {
            val thinking=policy.themeThinking()
            if(!policy.supportsJsonSchema(thinking))return if(policy.supportsJsonObject(thinking))JSONObject().put("type","json_object")else null
            val slots=me.djyx.modularime.core.ThemeTokens.colorSlots
            val colors=JSONObject().put("type","object").put("additionalProperties",false).put("required",JSONArray(slots))
                .put("properties",JSONObject().apply {slots.forEach {put(it,JSONObject().put("type","string").put("pattern","^#[0-9a-fA-F]{6}$"))}})
            val schema=JSONObject().put("type","object").put("additionalProperties",false)
                .put("required",JSONArray(listOf("name","dark","colors")))
                .put("properties",JSONObject().put("name",JSONObject().put("type","string").put("minLength",1).put("maxLength",40))
                    .put("dark",JSONObject().put("type","boolean")).put("colors",colors))
            return JSONObject().put("type","json_schema").put("json_schema",JSONObject().put("name","keyboard_palette").put("strict",true).put("schema",schema))
        }
        /** Shared strict production/test boundary; malformed or incomplete output never becomes a palette. */
        fun parseEnvelope(text:String):JSONObject {
            require(text.toByteArray(Charsets.UTF_8).size<=MAX_RESPONSE_BYTES){"模型响应过大，已拒绝"}
            fun objectFrom(raw:String):JSONObject {
                val parser=JSONTokener(raw);val value=parser.nextValue() as? JSONObject?:error("模型结果不是JSON对象")
                require(parser.nextClean()=='\u0000'){"模型结果包含额外文本"};return value
            }
            val envelope=objectFrom(text);val choices=envelope.getJSONArray("choices");require(choices.length()==1)
            val choice=choices.getJSONObject(0);require(choice.optString("finish_reason")=="stop"){"模型结果未完整结束，未应用"}
            val message=choice.getJSONObject("message");require(!message.has("tool_calls")&&!message.has("function_call"))
            require(message.isNull("refusal")||message.optString("refusal").isBlank())
            val raw=ReasoningPolicy.visibleContent(message.opt("content"))?:error("模型结果缺少文字");require(raw.length<=4096)
            val item=objectFrom(raw);require(item.keys().asSequence().toSet()==setOf("name","dark","colors"))
            require(item.get("name") is String&&item.get("dark") is Boolean&&item.get("colors") is JSONObject)
            AppearancePreferences.validateCustomThemes(JSONArray().put(JSONObject(item.toString()).put("id","custom_generated")).toString())
            return item
        }
        /** Open-weight Qwen thinking models require SSE even for one final JSON result.
         * Accumulate only content, discard thought deltas, and retain the same strict decoder. */
        internal fun parseStream(source:BufferedSource):JSONObject {
            var bytes=0L;var stopped=false;var done=false
            val content=StringBuilder();val event=StringBuilder()
            fun receive() {
                if(event.isEmpty())return
                val raw=event.toString();event.setLength(0)
                if(raw=="[DONE]"){require(stopped&&!done);done=true;return}
                require(!done){"模型结果包含额外文本"}
                val parser=JSONTokener(raw);val packet=parser.nextValue() as? JSONObject?:error("模型流格式无效")
                require(parser.nextClean()=='\u0000')
                val choices=packet.getJSONArray("choices")
                if(choices.length()==0){require(stopped&&packet.has("usage"));return}
                require(choices.length()==1&&!stopped)
                val choice=choices.getJSONObject(0)
                require(!choice.has("index")||choice.getInt("index")==0)
                require(!choice.has("message")&&!choice.has("text"))
                val delta=choice.getJSONObject("delta")
                require(!delta.has("tool_calls")&&!delta.has("function_call"))
                require(delta.isNull("refusal")||delta.optString("refusal").isBlank())
                if(!delta.isNull("content")){
                    content.append(ReasoningPolicy.visibleContent(delta.opt("content")));require(content.length<=4096)
                }
                if(!choice.isNull("finish_reason")&&choice.optString("finish_reason").isNotEmpty()){
                    require(choice.getString("finish_reason")=="stop"){"模型结果未完整结束，未应用"};stopped=true
                }
            }
            while(!source.exhausted()){
                val line=source.readUtf8LineStrict(MAX_RESPONSE_BYTES-bytes)
                bytes+=line.toByteArray(Charsets.UTF_8).size+1L
                require(bytes<=MAX_RESPONSE_BYTES){"模型响应过大，已拒绝"}
                if(line.isEmpty())receive()
                else if(line.startsWith("data:")){
                    if(event.isNotEmpty())event.append('\n')
                    event.append(line.substring(5).removePrefix(" "))
                }else require(line.startsWith(':')||line.startsWith("event:")||line.startsWith("id:")||line.startsWith("retry:"))
            }
            receive();require(stopped&&done){"模型结果未完整结束，未应用"}
            return parseEnvelope(JSONObject().put("choices",JSONArray().put(JSONObject().put("finish_reason","stop")
                .put("message",JSONObject().put("content",content.toString())))).toString())
        }
    }
    private var call:Call?=null
    private var revision=0
    fun cancel(){revision++;call?.cancel();call=null}
    fun close(){cancel();client.dispatcher.executorService.shutdown();socketCleanup.execute {client.connectionPool.evictAll()}}
    fun generate(baseUrl:String,key:String,intention:String,backgroundSwatches:JSONObject?=null,model:String=AiPreferences.DEFAULT_MODEL,reasoningFormat:String="auto",done:(Result<JSONObject>)->Unit){
        cancel();val generation=revision
        fun emit(result:Result<JSONObject>){dispatch {if(generation==revision)done(result)}}
        val modelId=runCatching {AiPreferences.validateModel(model)}.getOrElse {emit(Result.failure(it));return}
        val base=baseUrl.trim().trimEnd('/').toHttpUrlOrNull()
        if(base==null||base.scheme!="https"||base.username.isNotEmpty()||base.password.isNotEmpty()||base.query!=null||base.fragment!=null){emit(Result.failure(IllegalArgumentException("请配置无查询参数的 HTTPS 服务地址")));return}
        if(key.isBlank()||key.length>8192||key.any {it.code !in 33..126}){emit(Result.failure(IllegalArgumentException("请先配置有效 API Key")));return}
        val endpoint=if(base.encodedPath.endsWith("/chat/completions"))base else base.newBuilder().addPathSegments("chat/completions").build()
        val prompt=me.djyx.modularime.core.ThemeDesignPrompt.system
        val policy=runCatching {ReasoningPolicy.resolve(baseUrl,modelId,reasoningFormat)}.getOrElse {emit(Result.failure(it));return}
        val thinking=runCatching {policy.themeThinking()}.getOrElse {emit(Result.failure(it));return}
        val streaming=policy.requiresStreaming
        val body=JSONObject().put("model",modelId).put("stream",streaming)
            .put("messages",JSONArray().put(JSONObject().put("role","system").put("content",prompt)).put(JSONObject().put("role","user").put("content",if(backgroundSwatches==null)intention else JSONObject().put("intention",intention).put("backgroundSwatches",backgroundSwatches).toString())))
        policy.apply(body,thinking,policy.themeLimit())
        paletteResponseFormat(policy)?.let {body.put("response_format",it)}
        val request=Request.Builder().url(endpoint).header("Authorization","Bearer $key").post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        call=client.newCall(request).also {active->active.enqueue(object:Callback {
            override fun onFailure(call:Call,error:IOException){emit(Result.failure(IOException("配色请求中断或超时，请重试")))}
            override fun onResponse(call:Call,response:Response){response.use {r->
                val result=runCatching {
                    if(!r.isSuccessful)throw ServiceFailure(when(r.code){401,403->"服务拒绝授权，请检查密钥";429->"请求过多或额度不足，请稍后重试";else->"配色服务返回错误（${r.code}）"})
                    val source=requireNotNull(r.body).source()
                    if(streaming)parseStream(source) else {
                        source.request(MAX_RESPONSE_BYTES+1);require(source.buffer.size<=MAX_RESPONSE_BYTES){"模型响应过大，已拒绝"}
                        parseEnvelope(source.readUtf8())
                    }
                }.recoverCatching {error->throw IOException(when {
                    error is ServiceFailure->error.message
                    error.message in setOf("模型响应过大，已拒绝","模型结果未完整结束，未应用")->error.message
                    else->"模型未返回完整、有效的八色 JSON，本次未应用"
                })}
                emit(result)
            }}
        })}
    }
}

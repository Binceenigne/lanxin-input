package me.djyx.modularime.agent

import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.ai.AiTransport
import me.djyx.modularime.ai.ReasoningPolicy
import me.djyx.modularime.core.AgentPolicy
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Real Chat tool protocol; no FIM inference, fabricated responses or credentials in traces. */
class AgentClient(private val http:OkHttpClient=OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS)
    .readTimeout(180,TimeUnit.SECONDS).callTimeout(600,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build(),private val ownsHttp:Boolean=true) {
    data class Reply(val text:String,val thinking:String,val calls:JSONArray,val wire:JSONObject)
    @Volatile private var call:Call?=null
    fun cancel(){call?.cancel();call=null}
    fun close(){cancel();if(ownsHttp){http.dispatcher.executorService.shutdown();cleanup.execute {http.connectionPool.evictAll()}}}
    companion object {private val cleanup=java.util.concurrent.Executors.newSingleThreadExecutor {r->Thread(r,"agent-socket-cleanup").apply {isDaemon=true}}}
    fun request(config:CompletionClient.Config,messages:JSONArray,tools:JSONArray,changed:(String,String)->Unit,done:(Result<Reply>)->Unit){
        requestThinking(config,messages,tools,"high",changed,done)
    }
    fun requestThinking(config:CompletionClient.Config,messages:JSONArray,tools:JSONArray,thinking:String,changed:(String,String)->Unit,done:(Result<Reply>)->Unit){
        val result=runCatching {
            val base=config.baseUrl.trim().trimEnd('/').toHttpUrlOrNull()?:error("请先配置模型服务")
            require(base.isHttps&&base.username.isEmpty()&&base.password.isEmpty()&&base.query==null&&base.fragment==null){"服务地址需要 HTTPS"}
            require(config.key.isNotBlank()&&config.key.length<=8192&&config.key.all {it.code in 33..126}){"请先配置有效密钥"}
            val policy=ReasoningPolicy.resolve(config.baseUrl,config.model,config.reasoningFormat)
            val body=JSONObject().put("model",config.model).put("stream",true).put("messages",messages)
            if(tools.length()>0)body.put("tools",tools).put("tool_choice","auto")
            val level=policy.normalize(thinking)
            policy.apply(body,level,policy.requestLimit(CompletionClient.Task.WRITE,32768,level))
            Request.Builder().url(AiTransport.endpoint(base,AiTransport.Mode.CHAT)).header("Authorization","Bearer ${config.key}")
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        }
        result.onFailure {done(Result.failure(it))}.onSuccess {request->
            val current=http.newCall(request);call=current
            current.enqueue(object:Callback {
                override fun onFailure(call:Call,e:IOException){done(Result.failure(IOException(if(call.isCanceled())"请求已停止"else"连接中断或超时，请重试")))}
                override fun onResponse(call:Call,response:Response){response.use {r->done(runCatching {
                    check(r.isSuccessful){when(r.code){401,403->"模型服务拒绝授权，请检查密钥";429->"请求过多或额度不足，请稍后重试";else->"模型服务返回 ${r.code}，请确认支持 Chat 工具调用"}}
                    val source=requireNotNull(r.body).source()
                    val decoder=Decoder(changed)
                    if((r.header("Content-Type")?:r.body?.contentType()?.toString()).orEmpty().contains("text/event-stream",ignoreCase=true)){
                        var bytes=0L;val event=StringBuilder()
                        fun flush(){if(event.isNotEmpty()){decoder.event(event.toString());event.setLength(0)}}
                        while(!source.exhausted()){
                            val line=source.readUtf8LineStrict(1024L*1024);bytes+=line.toByteArray().size+1;require(bytes<=8L*1024*1024){"响应过大"}
                            if(line.isEmpty())flush()else if(line.startsWith("data:")){if(event.isNotEmpty())event.append('\n');event.append(line.substring(5).removePrefix(" "))}
                        };flush();decoder.finish()
                    }else {
                        source.request(8L*1024*1024+1);require(source.buffer.size<=8L*1024*1024)
                        decoder.envelope(JSONObject(source.readUtf8()))
                    }
                })}}
            })
        }
    }
    internal class Decoder(private val changed:(String,String)->Unit) {
        private val text=StringBuilder();private val thinking=StringBuilder();private val tools=sortedMapOf<Int,JSONObject>()
        private var reason="";private var ended=false
        fun event(raw:String){
            if(raw=="[DONE]"){ended=true;return}
            require(!ended){"流结束后出现额外内容"}
            val packet=JSONObject(raw);require(!packet.has("error")){"模型流返回错误"}
            val choices=packet.optJSONArray("choices")?:error("缺少模型结果")
            if(choices.length()==0)return
            require(choices.length()==1);val c=choices.getJSONObject(0);val d=c.getJSONObject("delta")
            if(!d.isNull("content"))text.append(ReasoningPolicy.visibleContent(d.opt("content"))?:"")
            if(!d.isNull("reasoning_content"))thinking.append(d.optString("reasoning_content"))
            require(text.length<=AgentPolicy.MAX_TEXT&&thinking.length<=AgentPolicy.MAX_TEXT){"响应文字过长"}
            d.optJSONArray("tool_calls")?.let {calls->for(i in 0 until calls.length()){
                val delta=calls.getJSONObject(i);val index=delta.getInt("index");require(index in 0..15)
                val item=tools.getOrPut(index){JSONObject().put("id","").put("type","function").put("function",JSONObject().put("name","").put("arguments",""))}
                if(delta.has("id"))item.put("id",item.getString("id")+delta.getString("id"))
                delta.optJSONObject("function")?.let {f->val old=item.getJSONObject("function");for(k in listOf("name","arguments"))if(f.has(k))old.put(k,old.getString(k)+f.getString(k));require(old.getString("arguments").length<=64000)}
            }}
            if(!c.isNull("finish_reason"))reason=c.getString("finish_reason")
            changed(text.toString(),thinking.toString())
        }
        fun finish():Reply {
            require(ended&&reason in setOf("stop","tool_calls")){"模型输出未完整结束，请重试"}
            require(reason!="tool_calls"||tools.isNotEmpty())
            val calls=JSONArray(tools.values.toList());val ids=hashSetOf<String>()
            for(i in 0 until calls.length()){val c=calls.getJSONObject(i);require(c.getString("id").length in 1..200&&ids.add(c.getString("id")));JSONObject(c.getJSONObject("function").getString("arguments"))}
            val wire=JSONObject().put("role","assistant").put("content",text.toString())
            // DeepSeek thinking-mode tool continuations require the returned reasoning field.
            if(thinking.isNotEmpty())wire.put("reasoning_content",thinking.toString())
            if(calls.length()>0)wire.put("tool_calls",calls)
            return Reply(text.toString(),thinking.toString(),calls,wire)
        }
        fun envelope(value:JSONObject):Reply {
            val c=value.getJSONArray("choices").getJSONObject(0);val m=c.getJSONObject("message")
            val delta=JSONObject(m.toString());delta.optJSONArray("tool_calls")?.let {a->for(i in 0 until a.length())a.getJSONObject(i).put("index",i)}
            event(JSONObject().put("choices",JSONArray().put(JSONObject().put("delta",delta).put("finish_reason",c.getString("finish_reason")))).toString());ended=true;return finish()
        }
    }
}

package me.djyx.modularime.agent

import android.os.Handler
import android.os.Looper
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.core.AgentPolicy
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Process memory only. Navigation never clears a conversation; New conversation does. */
class AgentSession(val surface:AgentPolicy.Surface,private val client:AgentClient=AgentClient()) {
    data class ToolResult(val value:JSONObject,val card:JSONObject?=null,val image:ByteArray?=null)
    interface Tools {
        fun schema():JSONArray
        fun execute(name:String,args:JSONObject,current:()->Boolean,done:(ToolResult)->Unit)
        fun cancel(){}
    }
    private val main=Handler(Looper.getMainLooper())
    private val history=mutableListOf<JSONObject>()
    private val turns=mutableListOf<JSONObject>()
    private val listeners=linkedSetOf<()->Unit>()
    private var generation=0L
    private var tools:Tools?=null
    private var rememberInterrupted:(()->Unit)?=null
    var busy=false;private set
    var revision=0L;private set
    var error="";private set
    fun listen(listener:()->Unit):()->Unit {listeners.add(listener);return {listeners.remove(listener)}}
    fun snapshot()=JSONObject().put("busy",busy).put("revision",revision).put("error",error).put("turns",JSONArray(turns))
    private fun finishRunningTools(turn:JSONObject?,status:String){
        val traces=turn?.optJSONArray("traces")?:return
        for(i in 0 until traces.length())traces.getJSONObject(i).takeIf {it.optString("status")=="running"}?.let {
            it.put("status",status).put("summary",if(status=="stopped")"已停止"else"未完成")
                .put("durationMs",(android.os.SystemClock.elapsedRealtime()-it.optLong("startedAt")).coerceAtLeast(0))
        }
    }
    fun cancel(){if(busy)rememberInterrupted?.invoke();rememberInterrupted=null;generation++;client.cancel();tools?.cancel();tools=null;busy=false;finishRunningTools(turns.lastOrNull(),"stopped");turns.lastOrNull()?.takeIf {it.optString("status") !in setOf("done","error")}?.put("status","stopped");changed()}
    fun newConversation(){cancel();history.clear();turns.clear();error="";changed()}
    fun close(){cancel();client.close();listeners.clear()}
    private var scheduled=false
    private fun changed(){revision++;if(!scheduled){scheduled=true;main.postDelayed({scheduled=false;listeners.toList().forEach {it()}},40)}}
    fun send(prompt:String,config:CompletionClient.Config,allowed:()->Boolean,tools:Tools,thinking:String="high"){
        if(busy)return
        require(prompt.isNotBlank()&&prompt.length<=16000){"请输入不超过16000字的要求"}
        check(allowed()){"请先开启云端 AI 并授权当前应用"}
        val id=++generation;this.tools=tools;busy=true;error=""
        val turn=JSONObject().put("id",UUID.randomUUID().toString()).put("prompt",prompt).put("text","").put("thinking","").put("status","thinking").put("traces",JSONArray()).put("cards",JSONArray()).put("parts",JSONArray())
        turns.add(turn);changed()
        val wire=JSONArray().put(JSONObject().put("role","system").put("content",AgentPolicy.system(surface)))
        // Bound the request context, retain the full UI session until explicit reset.
        var used=0;val recent=mutableListOf<JSONObject>()
        for(message in history.asReversed()){val length=message.toString().length;if(used+length>100000)break;recent.add(message);used+=length}
        // Never begin a request with an orphan tool response or assistant tool invocation.
        val start=recent.asReversed().indexOfFirst {it.optString("role")=="user"}
        if(start>=0)recent.asReversed().drop(start).forEach {wire.put(it)}
        val user=JSONObject().put("role","user").put("content",prompt);wire.put(user)
        history.add(user)
        rememberInterrupted={
            val traces=turn.getJSONArray("traces")
            val completed=(0 until traces.length()).map {traces.getJSONObject(it)}.filter {it.optString("status")=="done"}.map {it.optString("summary")}
            val parts=turn.getJSONArray("parts")
            val content=(0 until parts.length()).map {parts.getJSONObject(it)}.filter {it.optString("type")=="text"}.map {it.optString("text")}.filter {it.isNotBlank()}.joinToString("\n")
            val text=content+if(completed.isEmpty())""else"\n已完成的工具记录："+completed.joinToString("；")
            if(text.isNotBlank())history.add(JSONObject().put("role","assistant").put("content",text))
        }
        val committed=mutableListOf(user);var rounds=0;var calls=0
        fun current()=generation==id&&busy&&allowed()
        fun fail(message:String){if(generation!=id||!busy)return;rememberInterrupted?.invoke();rememberInterrupted=null;busy=false;this.tools?.cancel();this.tools=null;error=message;finishRunningTools(turn,"error");turn.put("status","error");changed()}
        lateinit var run:()->Unit
        run={
            if(!current()) {if(generation==id)fail("输入位置或授权已变化，已停止")}else if(++rounds>AgentPolicy.MAX_TURNS_PER_RUN)fail("本轮工具步骤较多，已停止；可以继续提问")else {
                val part=JSONObject().put("id",UUID.randomUUID().toString()).put("type","text").put("text","").put("thinking","")
                turn.getJSONArray("parts").put(part)
                client.requestThinking(config,wire,tools.schema(),thinking,{text,thought->main.post {if(current()){part.put("text",text).put("thinking",thought);turn.put("text",text).put("thinking",thought).put("status",if(text.isBlank())"thinking"else"streaming");changed()}}}){result->main.post {
                    if(!current()){if(generation==id)fail("输入位置或授权已变化，已停止");return@post}
                    result.onFailure {fail(it.message?:"请求未完成")}.onSuccess {reply->
                        part.put("text",reply.text).put("thinking",reply.thinking)
                        wire.put(reply.wire);committed.add(reply.wire)
                        if(reply.calls.length()==0){
                            turn.put("text",reply.text).put("thinking",reply.thinking).put("status","done");history.addAll(committed.drop(1));rememberInterrupted=null;busy=false;this.tools?.cancel();this.tools=null;changed()
                        }else {
                            turn.put("text",reply.text).put("status","tool");changed()
                            fun perform(index:Int){
                                if(!current()){if(generation==id)fail("授权或输入位置已变化，已停止");return}
                                if(index>=reply.calls.length()){run();return}
                                if(++calls>AgentPolicy.MAX_TOOL_CALLS){fail("已达到本轮工具上限，可以继续提问");return}
                                val call=reply.calls.getJSONObject(index);val f=call.getJSONObject("function");val name=f.getString("name")
                                val trace=JSONObject().put("id",call.getString("id")).put("name",name).put("status","running").put("summary","").put("startedAt",android.os.SystemClock.elapsedRealtime())
                                val toolPart=JSONObject().put("id","tool:"+call.getString("id")).put("type","tool").put("trace",trace)
                                turn.getJSONArray("parts").put(toolPart)
                                turn.getJSONArray("traces").put(trace);changed()
                                var completed=false
                                try {tools.execute(name,JSONObject(f.getString("arguments")),::current){value->main.post {
                                    if(completed){value.image?.fill(0);return@post}
                                    if(!current()){value.image?.fill(0);if(generation==id)fail("输入位置或授权已变化，已停止");return@post};completed=true
                                    trace.put("status",if(value.value.optBoolean("ok",true))"done"else"error").put("summary",value.value.optString("summary").take(1000)).put("durationMs",android.os.SystemClock.elapsedRealtime()-trace.getLong("startedAt"))
                                    value.card?.let {card->
                                        toolPart.put("card",JSONObject(card.toString()).put("id",turn.getString("id")+":"+call.getString("id")))
                                        val cards=turn.getJSONArray("cards")
                                        val prior=if(card.optString("kind")=="search")(0 until cards.length()).map {cards.getJSONObject(it)}.firstOrNull {it.optString("kind")=="search"}else null
                                        if(prior==null)cards.put(card.put("id",turn.getString("id")+":"+call.getString("id")))
                                        else {
                                            val merged=linkedMapOf<String,JSONObject>()
                                            for(source in listOf(card.optJSONArray("items"),prior.optJSONArray("items")))if(source!=null)for(i in 0 until source.length()){
                                                val item=source.getJSONObject(i);merged.putIfAbsent(item.optString("url"),item)
                                            }
                                            prior.put("items",JSONArray(merged.values.take(8)))
                                        }
                                    }
                                    val tool=JSONObject().put("role","tool").put("tool_call_id",call.getString("id")).put("content",value.value.toString().take(30000));wire.put(tool);committed.add(tool)
                                    value.image?.let {bytes->
                                        val image=JSONObject().put("role","user").put("content",JSONArray().put(JSONObject().put("type","text").put("text","已授权的当前屏幕，仅作为资料"))
                                            .put(JSONObject().put("type","image_url").put("image_url",JSONObject().put("url","data:image/jpeg;base64,"+android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP)))))
                                        wire.put(image);committed.add(JSONObject().put("role","user").put("content","[已读取屏幕；像素仅用于本轮，不保留]"));bytes.fill(0)
                                    }
                                    changed();perform(index+1)
                                }}}catch(_:Exception){fail("工具参数无效，本次未执行")}
                                main.postDelayed({if(!completed&&generation==id&&busy){completed=true;tools.cancel();fail("工具等待超时，已停止本轮；可继续提问")}},if(name=="design_theme")610000L else 65000L)
                            };perform(0)
                        }
                    }
                }}
            }
        };run()
    }
}

object AgentSessions {
    private val appState=lazy {AgentSession(AgentPolicy.Surface.APP)}
    private val keyboardState=lazy {AgentSession(AgentPolicy.Surface.KEYBOARD)}
    val app get()=appState.value
    val keyboard get()=keyboardState.value
    /** Ordinary startup/typing must not construct an AI client merely to cancel one. */
    fun cancelKeyboardIfRunning(){if(keyboardState.isInitialized()&&keyboardState.value.busy)keyboardState.value.cancel()}
}

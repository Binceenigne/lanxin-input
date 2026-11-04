package me.djyx.modularime

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.agent.*
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.core.AgentPolicy
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

/** Synthetic HTTPS fixture only; production session, parser, tools and generation gates. */
@RunWith(AndroidJUnit4::class)
class AgentSessionTest {
    private fun <T> main(block:()->T):T {val r=AtomicReference<T>();InstrumentationRegistry.getInstrumentation().runOnMainSync {r.set(block())};return r.get()}
    private fun waitFor(condition:()->Boolean){val end=SystemClock.uptimeMillis()+10000;while(SystemClock.uptimeMillis()<end){if(main(condition))return;SystemClock.sleep(20)};fail("Agent did not reach the expected state")}
    private fun response(text:String,call:Boolean=false,callCount:Int=1):String {
        val delta=if(call)JSONObject().put("content",text).put("tool_calls",JSONArray().apply {repeat(callCount){index->put(JSONObject().put("index",index).put("id","lookup_$index").put("function",JSONObject().put("name","web_search").put("arguments","{\"query\":\"synthetic\"}")))}})else JSONObject().put("content",text)
        return "data: "+JSONObject().put("choices",JSONArray().put(JSONObject().put("delta",delta))).toString()+"\n\ndata: "+JSONObject().put("choices",JSONArray().put(JSONObject().put("delta",JSONObject()).put("finish_reason",if(call)"tool_calls"else"stop")))+"\n\ndata: [DONE]\n\n"
    }
    private fun client(receive:(JSONObject)->String):Pair<AgentClient,OkHttpClient>{
        val http=OkHttpClient.Builder().addInterceptor {chain->val buffer=okio.Buffer();chain.request().body!!.writeTo(buffer);val body=JSONObject(buffer.readUtf8())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(receive(body).toResponseBody("text/event-stream".toMediaType())).build()}.build()
        return AgentClient(http) to http
    }
    private val config=CompletionClient.Config("https://fixture.invalid/v1","fixture-not-secret","fixture-model")
    @Test fun toolContinuationAndNextTurnRetainOnlyInMemoryConversation(){
        val requests=CopyOnWriteArrayList<JSONObject>()
        val (client,http)=client {body->requests.add(body);if(requests.size==1)response("先搜索资料。",true,2)else response(if(requests.size==2)"真实夹具回答"else"第二轮回答")}
        val tools=object:AgentSession.Tools {override fun schema()=AgentToolSchema.forSurface(AgentPolicy.Surface.VOICE)
            override fun execute(name:String,args:JSONObject,current:()->Boolean,done:(AgentSession.ToolResult)->Unit){assertEquals("web_search",name);assertTrue(current());done(AgentSession.ToolResult(AgentTools.success("已完成夹具检索").put("url","https://example.org/source"),JSONObject().put("kind","search").put("items",JSONArray().put(JSONObject().put("url","https://example.org/source").put("title","Fixture")))))}}
        val session=main {AgentSession(AgentPolicy.Surface.APP,client)}
        try {
            main {session.send("第一轮",config,{true},tools)};waitFor {!session.busy}
            assertEquals(2,requests.size);assertTrue(requests[1].getJSONArray("messages").toString().contains("tool_call_id"))
            main {
                val turn=session.snapshot().getJSONArray("turns").getJSONObject(0)
                assertEquals(2,turn.getJSONArray("traces").length());assertEquals(1,turn.getJSONArray("cards").length());assertEquals(1,turn.getJSONArray("cards").getJSONObject(0).getJSONArray("items").length())
                val parts=turn.getJSONArray("parts");assertEquals(4,parts.length())
                assertEquals("先搜索资料。",parts.getJSONObject(0).getString("text"))
                assertEquals("lookup_0",parts.getJSONObject(1).getJSONObject("trace").getString("id"));assertEquals("lookup_1",parts.getJSONObject(2).getJSONObject("trace").getString("id"))
                assertEquals("真实夹具回答",parts.getJSONObject(3).getString("text"));assertTrue(parts.getJSONObject(1).has("card"));assertTrue(parts.getJSONObject(1).getJSONObject("trace").getLong("durationMs")>=0)
                session.send("第二轮",config,{true},tools)
            }
            waitFor {!session.busy};assertTrue(requests.last().getJSONArray("messages").toString().contains("第一轮"))
            main {assertEquals(2,session.snapshot().getJSONArray("turns").length());session.newConversation();assertEquals(0,session.snapshot().getJSONArray("turns").length())}
        }finally{main {session.cancel()};http.dispatcher.executorService.shutdown();http.connectionPool.evictAll()}
    }
    @Test fun newConversationDiscardsLateToolResultsAndPreventsAnotherRequest(){
        val count=java.util.concurrent.atomic.AtomicInteger();val (client,http)=client {count.incrementAndGet();response("",true)}
        var completion:((AgentSession.ToolResult)->Unit)?=null
        var stillCurrent:(()->Boolean)?=null
        val tools=object:AgentSession.Tools {override fun schema()=AgentToolSchema.forSurface(AgentPolicy.Surface.VOICE)
            override fun execute(name:String,args:JSONObject,current:()->Boolean,done:(AgentSession.ToolResult)->Unit){stillCurrent=current;completion=done}}
        val session=main {AgentSession(AgentPolicy.Surface.KEYBOARD,client)}
        try {
            main {session.send("等待工具",config,{true},tools)};waitFor {completion!=null}
            main {session.newConversation();assertFalse(stillCurrent!!());completion!!(AgentSession.ToolResult(AgentTools.success("迟到结果")))}
            SystemClock.sleep(150)
            main {assertFalse(session.busy);assertEquals(0,session.snapshot().getJSONArray("turns").length())};assertEquals(1,count.get())
        }finally{main {session.cancel()};http.dispatcher.executorService.shutdown();http.connectionPool.evictAll()}
    }
    @Test fun privacyGatePreventsRequestAndProducesNoConversationEntry(){
        val count=java.util.concurrent.atomic.AtomicInteger();val (client,http)=client {count.incrementAndGet();response("must not happen")}
        val session=main {AgentSession(AgentPolicy.Surface.APP,client)}
        try {main {
            assertThrows(Exception::class.java){session.send("private",config,{false},object:AgentSession.Tools {override fun schema()=JSONArray();override fun execute(name:String,args:JSONObject,current:()->Boolean,done:(AgentSession.ToolResult)->Unit){fail("must not run")}})}
            assertEquals(0,session.snapshot().getJSONArray("turns").length())
        };assertEquals(0,count.get())}finally{main {session.cancel()};http.dispatcher.executorService.shutdown();http.connectionPool.evictAll()}
    }
    @Test fun stoppedToolStaysInItsOriginalPositionAndCannotResumeTheOldRun(){
        val (client,http)=client {response("先查资料。",true)}
        var completion:((AgentSession.ToolResult)->Unit)?=null
        val tools=object:AgentSession.Tools {override fun schema()=AgentToolSchema.forSurface(AgentPolicy.Surface.VOICE)
            override fun execute(name:String,args:JSONObject,current:()->Boolean,done:(AgentSession.ToolResult)->Unit){completion=done}}
        val session=main {AgentSession(AgentPolicy.Surface.APP,client)}
        try {
            main {session.send("等待工具",config,{true},tools)};waitFor {completion!=null}
            main {
                session.cancel();val turn=session.snapshot().getJSONArray("turns").getJSONObject(0);val parts=turn.getJSONArray("parts")
                assertEquals("先查资料。",parts.getJSONObject(0).getString("text"));assertEquals("stopped",parts.getJSONObject(1).getJSONObject("trace").getString("status"))
                completion!!(AgentSession.ToolResult(AgentTools.success("迟到结果")))
            }
            SystemClock.sleep(100);main {assertFalse(session.busy);assertEquals(2,session.snapshot().getJSONArray("turns").getJSONObject(0).getJSONArray("parts").length())}
        }finally {main {session.close()};http.dispatcher.executorService.shutdown();http.connectionPool.evictAll()}
    }
}

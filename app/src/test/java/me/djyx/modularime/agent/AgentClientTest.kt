package me.djyx.modularime.agent

import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.core.AgentPolicy
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AgentClientTest {
    private fun chunk(delta:JSONObject,finish:String?=null)=JSONObject().put("choices",JSONArray().put(JSONObject().put("index",0).put("delta",delta).put("finish_reason",finish?:JSONObject.NULL))).toString()
    @Test fun splitToolArgumentsAndReasoningAreKeptSeparateFromTheAnswer(){
        val d=AgentClient.Decoder {_,_->}
        d.event(chunk(JSONObject().put("reasoning_content","checking sources")))
        fun tool(id:String?,name:String?,arg:String)=JSONObject().put("tool_calls",JSONArray().put(JSONObject().put("index",0).apply {if(id!=null)put("id",id)}.put("function",JSONObject().apply {if(name!=null)put("name",name);put("arguments",arg)})))
        d.event(chunk(tool("call_1","web_search","{\"query\":")))
        d.event(chunk(tool(null,null,"\"联想笔\"}"),"tool_calls"));d.event("[DONE]")
        val r=d.finish();assertEquals("",r.text);assertEquals("checking sources",r.thinking)
        assertEquals("联想笔",JSONObject(r.calls.getJSONObject(0).getJSONObject("function").getString("arguments")).getString("query"))
        assertTrue(r.wire.has("reasoning_content"));assertEquals("assistant",r.wire.getString("role"))
    }
    @Test fun truncatedToolCallsNeverExecute(){
        val d=AgentClient.Decoder {_,_->};d.event(chunk(JSONObject().put("content","partial"),"length"));d.event("[DONE]")
        assertThrows(Exception::class.java){d.finish()}
        val missing=AgentClient.Decoder {_,_->};missing.event(chunk(JSONObject().put("content","answer"),"stop"));assertThrows(Exception::class.java){missing.finish()}
    }
    @Test fun invalidJsonArgumentsAndDuplicateIdsAreRejected(){
        val d=AgentClient.Decoder {_,_->}
        val calls=JSONArray().put(JSONObject().put("index",0).put("id","x").put("function",JSONObject().put("name","write_input").put("arguments","not json")))
        d.event(chunk(JSONObject().put("tool_calls",calls),"tool_calls"));d.event("[DONE]");assertThrows(Exception::class.java){d.finish()}
    }
    @Test fun ordinaryJsonProvidersReturnRealTextWithoutFakeStreaming(){
        val d=AgentClient.Decoder {_,_->}
        val r=d.envelope(JSONObject().put("choices",JSONArray().put(JSONObject().put("finish_reason","stop").put("message",JSONObject().put("content","你好，今天想聊什么？")))))
        assertEquals("你好，今天想聊什么？",r.text);assertEquals(0,r.calls.length())
    }
    @Test fun realHttpToolProtocolUsesSelectedProviderAndNeverFim() {
        val server=MockWebServer();server.start()
        val http=OkHttpClient.Builder().addInterceptor {chain->val r=chain.request();assertTrue(r.url.isHttps);chain.proceed(r.newBuilder().url(server.url(r.url.encodedPath)).build())}.build()
        val client=AgentClient(http);val done=CountDownLatch(1);var result:Result<AgentClient.Reply>?=null
        try {
            server.enqueue(MockResponse().setHeader("Content-Type","text/event-stream").setBody("data: "+chunk(JSONObject().put("content","这是解释。"))+"\n\ndata: "+chunk(JSONObject(),"stop")+"\n\ndata: [DONE]\n\n"))
            client.request(CompletionClient.Config("https://provider.example/v1","synthetic-test-key","custom-model"),JSONArray().put(JSONObject().put("role","user").put("content","解释一下")),AgentToolSchema.forSurface(AgentPolicy.Surface.VOICE),{_,_->}){result=it;done.countDown()}
            assertTrue(done.await(5,TimeUnit.SECONDS));assertEquals("这是解释。",result!!.getOrThrow().text)
            val req=server.takeRequest(1,TimeUnit.SECONDS)!!;assertEquals("/v1/chat/completions",req.path)
            val body=JSONObject(req.body.readUtf8());assertEquals("custom-model",body.getString("model"));assertEquals("auto",body.getString("tool_choice"));assertEquals(1,body.getJSONArray("tools").length())
            assertFalse(body.has("prompt"));assertFalse(body.has("suffix"))
        }finally{client.cancel();server.shutdown();http.dispatcher.executorService.shutdown();http.connectionPool.evictAll()}
    }
    @Test fun surfacesHaveOnlyTheirOwnToolsAndNeverExposeSecrets(){
        fun names(s:AgentPolicy.Surface)=AgentToolSchema.forSurface(s).let {a->(0 until a.length()).map {a.getJSONObject(it).getJSONObject("function").getString("name")}.toSet()}
        assertEquals(setOf("web_search"),names(AgentPolicy.Surface.VOICE))
        assertEquals(setOf("web_search","add_words"),names(AgentPolicy.Surface.VOCABULARY))
        assertEquals(setOf("web_search","write_input","read_screen","open_settings","read_input","replace_input","move_cursor","search_settings","set_setting","configure_toolbar","open_keyboard_tool","read_form","fill_form_field"),names(AgentPolicy.Surface.KEYBOARD))
        assertFalse(names(AgentPolicy.Surface.APP).contains("fill_form_field"))
        assertFalse(names(AgentPolicy.Surface.KEYBOARD).any {it.contains("submit")||it.contains("click")})
        assertTrue(names(AgentPolicy.Surface.APP).containsAll(listOf("set_setting","configure_model","design_theme")))
        assertFalse(AgentSettingCatalog.items.any {it.key in setOf("private","aiConsent","aiApps","apiBase","model","apiKey","excludedApps")})
        assertThrows(Exception::class.java){AgentSettingCatalog.items.first {it.key=="keyWidthPercent"}.parse("1000")}
    }
    @Test fun selectedThinkingLevelIsEncodedForTheActualProvider(){
        val server=MockWebServer();server.start()
        val http=OkHttpClient.Builder().addInterceptor {chain->val r=chain.request();chain.proceed(r.newBuilder().url(server.url(r.url.encodedPath)).build())}.build()
        val client=AgentClient(http,false)
        try {
            for(level in listOf("low","high")){
                val done=CountDownLatch(1)
                server.enqueue(MockResponse().setHeader("Content-Type","text/event-stream").setBody("data: "+chunk(JSONObject().put("content","回答"))+"\n\ndata: "+chunk(JSONObject(),"stop")+"\n\ndata: [DONE]\n\n"))
                client.requestThinking(CompletionClient.Config("https://api.openai.com/v1","synthetic-test-key","gpt-6.1-sol"),JSONArray(),JSONArray(),level,{_,_->}){assertTrue(it.isSuccess);done.countDown()}
                assertTrue(done.await(5,TimeUnit.SECONDS));val req=server.takeRequest(1,TimeUnit.SECONDS)!!
                assertEquals(level,JSONObject(req.body.readUtf8()).getString("reasoning_effort"))
            }
        }finally {client.close();server.shutdown();http.dispatcher.executorService.shutdown();http.connectionPool.evictAll()}
    }
}

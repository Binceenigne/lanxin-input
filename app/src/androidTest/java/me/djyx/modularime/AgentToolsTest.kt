package me.djyx.modularime

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.agent.*
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.core.AgentPolicy
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.PersonalLexicon
import me.djyx.modularime.data.SecretStore
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class AgentToolsTest {
    private fun <T> main(block:()->T):T {val r=AtomicReference<T>();InstrumentationRegistry.getInstrumentation().runOnMainSync {r.set(block())};return r.get()}
    @Test fun directionWordsUseTheVerifiedInventoryAndRemainInThePersonalStore(){
        val context=ResourceTestFixtures.isolatedContext("agent-words");var tools:AgentTools?=null
        try {
            ResourceTestFixtures.seedDictionaries(context);val prefs=AppPrefs(context)
            tools=main {AgentTools(AgentPolicy.Surface.VOCABULARY,prefs,CompletionClient.Config(key=""))}
            fun add(text:String):AgentSession.ToolResult {
                val result=AtomicReference<AgentSession.ToolResult>();val finished=CountDownLatch(1)
                main {tools!!.execute("add_words",JSONObject().put("words",text),{true}){result.set(it);finished.countDown()}}
                assertTrue(finished.await(20,TimeUnit.SECONDS));return result.get()
            }
            val first=add("中国\nhello\n蓝心定向拓词甲\n蓝心定向拓词甲")
            assertTrue(first.value.toString(),first.value.getBoolean("ok"));assertEquals(1,first.value.getInt("added"));assertEquals(3,first.value.getInt("duplicates"))
            assertEquals("words",first.card!!.getString("kind"))
            assertTrue(PersonalLexicon(prefs).items().any {it.word=="蓝心定向拓词甲"})
            val again=add("蓝心定向拓词甲");assertEquals(0,again.value.getInt("added"));assertEquals(1,again.value.getInt("duplicates"))
        }finally{main {tools?.cancel()};ResourceTestFixtures.cleanup(context)}
    }
    @Test fun appSettingToolProducesARealRecordAndUndoNeverOverwritesANewerSetting(){
        val context=ResourceTestFixtures.isolatedContext("agent-settings");val prefs=AppPrefs(context);val secrets=SecretStore(context)
        prefs.put("aiConsent",true);prefs.put("aiApps",context.packageName);prefs.put("apiBase","https://fixture.invalid/v1");prefs.put("model","fixture-model");prefs.put("amplitude",80);secrets.put("apiKey","synthetic-test-key")
        val counter=java.util.concurrent.atomic.AtomicInteger()
        val http=OkHttpClient.Builder().addInterceptor {chain->
            val isTool=counter.incrementAndGet()==1
            val delta=if(isTool)JSONObject().put("tool_calls",JSONArray().put(JSONObject().put("index",0).put("id","change").put("function",JSONObject().put("name","set_setting").put("arguments","{\"key\":\"amplitude\",\"value\":\"40\"}"))))else JSONObject().put("content","已调整。")
            val stream="data: "+JSONObject().put("choices",JSONArray().put(JSONObject().put("delta",delta))).toString()+"\n\ndata: "+JSONObject().put("choices",JSONArray().put(JSONObject().put("delta",JSONObject()).put("finish_reason",if(isTool)"tool_calls"else"stop")))+"\n\ndata: [DONE]\n\n"
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(stream.toResponseBody("text/event-stream".toMediaType())).build()
        }.build()
        val field=AgentSession::class.java.getDeclaredField("client").apply {isAccessible=true};val session=main {AgentSessions.app};var workspace:AppAgentWorkspace?=null
        val old=main {session.newConversation();field.get(session).also {field.set(session,AgentClient(http,false))}}
        try {
            main {workspace=AppAgentWorkspace(context,prefs,secrets,{true},{},{key,value->prefs.put(key,value as Int)});workspace!!.handle(JSONObject().put("action","agentSend").put("prompt","将按键震动强度设为40"))}
            val end=SystemClock.uptimeMillis()+15000;while(main {session.busy}&&SystemClock.uptimeMillis()<end)SystemClock.sleep(20)
            main {
                assertFalse(session.busy);assertEquals(session.snapshot().toString(),40,prefs.number("amplitude",80))
                val card=session.snapshot().getJSONArray("turns").getJSONObject(0).getJSONArray("cards").getJSONObject(0)
                assertEquals("record",card.getString("kind"));assertEquals(80,card.getInt("before"));assertEquals(40,card.getInt("after"))
                prefs.put("amplitude",60)
                assertThrows(Exception::class.java){workspace!!.handle(JSONObject().put("action","agentUndoSetting").put("id",card.getString("undoId")))}
                assertEquals(60,prefs.number("amplitude",80))
                prefs.put("amplitude",40);workspace!!.handle(JSONObject().put("action","agentUndoSetting").put("id",card.getString("undoId")));assertEquals(80,prefs.number("amplitude",80))
            }
        }finally{main {workspace?.close();session.newConversation();field.set(session,old)};http.dispatcher.executorService.shutdown();http.connectionPool.evictAll();ResourceTestFixtures.cleanup(context)}
    }
}

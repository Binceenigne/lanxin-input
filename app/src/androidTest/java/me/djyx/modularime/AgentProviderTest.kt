package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.agent.*
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.core.AgentPolicy
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.settings.BetaEnrollment
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/** Explicit, fixed synthetic prompts only. No microphone, user input or screenshot is used. */
@RunWith(AndroidJUnit4::class)
class AgentProviderTest {
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {val r=AtomicReference<T>();inst.runOnMainSync {r.set(block())};return r.get()}
    @Test fun configuredProviderHandlesWritingExplanationConversationAndSearch(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("agentLive")=="true")
        val beta=BetaEnrollment.load(inst.targetContext);assumeTrue("No private local enrollment asset",beta!=null);beta!!
        val config=CompletionClient.Config(beta.base,beta.credential(beta.base,beta.model),beta.model)
        val names=mutableListOf<String>();val prefix="agent-live-${UUID.randomUUID()}-"
        val context=object:ContextWrapper(inst.targetContext){override fun getSharedPreferences(name:String,mode:Int)=baseContext.getSharedPreferences(prefix+name,mode).also {names.add(prefix+name)}}
        val prefs=AppPrefs(context);val results=JSONArray()
        val prompts=listOf("请帮我写一篇80字左右的雨天随笔，第一人称，语气轻快。","解释一下什么是幂等，三句话就好。","我感觉最近做项目没什么灵感，有点烦，只想和你聊一轮，不要写文章。","请使用网络搜索工具，查找Android官方对手写笔压力事件的说明，给出一个来源链接和一句解释。")
        try {
            prompts.forEachIndexed {index,prompt->
                val start=SystemClock.uptimeMillis();val session=main {AgentSession(AgentPolicy.Surface.VOICE)}
                try {
                    main {session.send(prompt,config,{true},AgentTools(AgentPolicy.Surface.VOICE,prefs,config))}
                    val end=start+240000
                    while(SystemClock.uptimeMillis()<end&&main {session.busy})SystemClock.sleep(50)
                    val snapshot=main {session.snapshot()};assertFalse("Provider timed out",snapshot.getBoolean("busy"));assertEquals("",snapshot.getString("error"))
                    val turn=snapshot.getJSONArray("turns").getJSONObject(0);val text=turn.getString("text")
                    assertTrue("Provider returned an empty final answer",text.isNotBlank())
                    val preface=Regex("^(?:好的[，。！!]?|以下是|当然可以|作为.{0,12}(?:助手|AI))").containsMatchIn(text.trim())
                    assertFalse("Provider included an assistant preface for synthetic case $index",preface)
                    val closing=Regex("希望.{0,25}(?:对你|帮到你)|(?:如果|若)你(?:还|需要|想).{0,40}(?:我可以|告诉我|随时)").containsMatchIn(text.takeLast(120))
                    if(index==0){assertFalse("Writing included an assistant closing",closing);assertTrue("Writing lost the first person",text.contains("我"))}
                    val traces=turn.getJSONArray("traces");val successful=(0 until traces.length()).count {traces.getJSONObject(it).optString("status")=="done"}
                    if(index==3){assertTrue("Search did not return a successful result",successful>0);assertTrue(text.contains("https://"))}
                    results.put(JSONObject().put("case",index).put("model",beta.model).put("characters",text.length).put("elapsedMs",SystemClock.uptimeMillis()-start).put("assistantPreface",preface).put("assistantClosing",closing).put("toolCalls",traces.length()).put("successfulToolCalls",successful))
                }finally{main {session.close()}}
            }
            java.io.File(inst.targetContext.cacheDir,"agent-provider-results.json").writeText(results.toString(2))
        }finally{names.forEach {inst.targetContext.deleteSharedPreferences(it)}}
    }
}

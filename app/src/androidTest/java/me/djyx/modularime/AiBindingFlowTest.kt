package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.SecretStore
import me.djyx.modularime.settings.MainActivity
import me.djyx.modularime.settings.BetaEnrollment
import me.djyx.modularime.speech.CloudSpeechProbe
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.ExecutorService

/** Real Activity binding state/listener, isolated preferences and offline HTTP fixtures only. */
@RunWith(AndroidJUnit4::class)
class AiBindingFlowTest {
    @Test fun betaBindingProvisionsAnIndependentVerifiedVoiceWithoutGrantingGlobalConsent(){
        assumeTrue("Real zero-audio voice session requires opt-in",InstrumentationRegistry.getArguments().getString("betaProviderReplay")=="true")
        val beta=BetaEnrollment.load(InstrumentationRegistry.getInstrumentation().targetContext)
        assumeTrue("No private beta configuration",beta!=null)
        fixture({200 to chat()},base=beta!!.base,model=beta.model){activity,prefs,calls,_->
            inst.runOnMainSync {
                field("pendingBeta").set(activity,beta)
                MainActivity::class.java.getDeclaredMethod("saveAndTestApi",JSONObject::class.java).apply {isAccessible=true}
                    .invoke(activity,JSONObject().put("base",beta.base).put("model",beta.model).put("key","").put("useBeta",true))
            }
            waitFor(60000){prefs.text("speechBackend")=="bailian"&&!field("cloudSpeechBusy").getBoolean(activity)}
            assertTrue(field("apiTestSuccess").getBoolean(activity));assertTrue(field("cloudSpeechSuccess").getBoolean(activity))
            assertTrue(prefs.flag("speechIndependentApi"));assertFalse(prefs.flag("aiConsent"));assertEquals(beta.model,prefs.text("model"))
            assertTrue(prefs.text("speechApiBinding").isNotBlank());assertEquals("",prefs.text("cloudSpeechBinding"))
            assertTrue("Fixed Chat probe was not requested",calls.any {it.endsWith("/chat/completions")})
            prefs.put("apiBase","https://another.invalid/v1")
            assertEquals("bailian",prefs.text("speechBackend"));assertTrue(prefs.text("speechApiBinding").isNotBlank())
        }
    }
    private val inst=InstrumentationRegistry.getInstrumentation()
    private fun field(name:String)=MainActivity::class.java.getDeclaredField(name).apply {isAccessible=true}
    private fun waitFor(timeout:Long=5000,check:()->Boolean){
        val end=SystemClock.uptimeMillis()+timeout
        while(SystemClock.uptimeMillis()<end){var ok=false;inst.runOnMainSync {ok=check()};if(ok)return;SystemClock.sleep(20)}
        fail("Binding state did not settle")
    }
    private fun fixture(reply:(String)->Pair<Int,String>,base:String="https://binding.invalid/v1",model:String="fixture-model",mode:String="chat",
                        block:(MainActivity,AppPrefs,List<String>,()->Unit)->Unit){
        val context=ResourceTestFixtures.isolatedContext("binding-flow")
        val calls=Collections.synchronizedList(mutableListOf<String>())
        val http=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .addInterceptor {chain->
                val path=chain.request().url.encodedPath;calls+=path
                val (code,body)=reply(path)
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
                    .body(body.toResponseBody((if(code==200)"text/event-stream"else"application/json").toMediaType())).build()
            }.build()
        val client=CompletionClient(http,{task->Handler(Looper.getMainLooper()).post {task()}},{SystemClock.uptimeMillis()})
        var activity:MainActivity?=null;var prefs:AppPrefs?=null;var listener:SharedPreferences.OnSharedPreferenceChangeListener?=null
        var original:CompletionClient?=null
        try {
            inst.runOnMainSync {
                val p=AppPrefs(context);p.raw.edit().putString("apiBase",base).putString("model",model)
                    .putString("aiCompletionMode","chat").putString("aiApps","").putBoolean("aiConsent",false).commit();prefs=p
                val a=MainActivity();activity=a
                ContextWrapper::class.java.getDeclaredMethod("attachBaseContext",Context::class.java).apply {isAccessible=true}.invoke(a,context)
                field("prefs").set(a,p);field("secrets").set(a,SecretStore(context))
                original=field("testClient").get(a) as CompletionClient;field("testClient").set(a,client)
                listener=field("preferenceListener").get(a) as SharedPreferences.OnSharedPreferenceChangeListener
                p.raw.registerOnSharedPreferenceChangeListener(listener)
            }
            block(activity!!,prefs!!,calls){inst.runOnMainSync {
                MainActivity::class.java.getDeclaredMethod("probeApiBinding",CompletionClient.Config::class.java).apply {isAccessible=true}
                    .invoke(activity,CompletionClient.Config(base,"offline-fixture",model,compatibility=mode=="chat",partialMode=mode=="partial"))
            }}
        }finally {
            client.close();original?.close()
            inst.runOnMainSync {
                listener?.let {prefs?.raw?.unregisterOnSharedPreferenceChangeListener(it)}
                activity?.let {a->field("destroyed").setBoolean(a,true);(field("cloudSpeechProbe").get(a) as CloudSpeechProbe).close();(field("cloudSpeechDiscovery").get(a) as me.djyx.modularime.speech.CloudSpeechDiscovery).close();(field("io").get(a) as ExecutorService).shutdownNow()}
            }
            ResourceTestFixtures.cleanup(context)
        }
    }
    private fun fim()="data: {\"choices\":[{\"index\":0,\"text\":\"1\",\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"
    private fun chat()="data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"OK\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"
    private fun settled(a:MainActivity)=!field("apiTestBusy").getBoolean(a)
    private fun checks(a:MainActivity):JSONObject {
        val value=AtomicReference<JSONObject>()
        inst.runOnMainSync {value.set(MainActivity::class.java.getDeclaredMethod("apiChecksJson").apply {isAccessible=true}.invoke(a) as JSONObject)}
        return JSONObject(value.get().toString())
    }
    private fun checkMode(a:MainActivity,mode:String,kind:String){inst.runOnMainSync {
        MainActivity::class.java.getDeclaredMethod("probeApiBinding",CompletionClient.Config::class.java,String::class.java).apply {isAccessible=true}
            .invoke(a,CompletionClient.Config("https://binding.invalid/v1","offline-fixture","fixture-model",compatibility=mode=="chat"),kind)
    }}
    @Test fun bindingAndInterfaceResultsStaySeparateAndConfigChangesMakeBothStale()=fixture({path->if(path.endsWith("/chat/completions"))200 to chat()else 404 to "{}"}){a,p,_,_->
        checkMode(a,"chat","binding");waitFor{settled(a)}
        assertEquals("success",checks(a).getJSONObject("binding").getString("phase"))
        checkMode(a,"fim","completion");waitFor{settled(a)}
        val tested=checks(a)
        assertEquals("success",tested.getJSONObject("binding").getString("phase"))
        assertEquals("failure",tested.getJSONObject("completion").getString("phase"))
        assertEquals("fim",tested.getJSONObject("completion").getString("target"))
        assertEquals("chat",p.completionMode())
        inst.runOnMainSync {p.put("model","changed-model")}
        val changed=checks(a)
        assertEquals("stale",changed.getJSONObject("binding").getString("phase"))
        assertEquals("stale",changed.getJSONObject("completion").getString("phase"))
    }
    @Test fun changingProviderReturnsToLocalWithoutDisablingTheGenericExpressionPreference()=fixture({200 to chat()}){_,p,_,_->
        inst.runOnMainSync {
            p.raw.edit().putString("apiBase","https://dashscope.aliyuncs.com/compatible-mode/v1").putString("speechBackend","bailian")
                .putString("cloudSpeechBinding","explicit-fixture-binding").putBoolean("speechLively",true).putString("speechExpressionEngine","llm").commit()
            assertEquals("bailian",p.text("speechBackend"))
            p.put("apiBase","https://another-provider.invalid/v1")
            assertEquals("local",p.text("speechBackend"));assertEquals("",p.text("cloudSpeechBinding"))
            assertTrue(p.flag("speechLively"));assertEquals("llm",p.text("speechExpressionEngine"))
        }
    }
    @Test fun cancellingTheConnectionTestCannotLeaveAnOldCloudBindingAfterANewKeyWasSaved()=fixture({200 to chat()}){a,p,calls,_->
        inst.runOnMainSync {
            p.raw.edit().putString("speechBackend","bailian").putString("apiBase","https://dashscope.aliyuncs.com/compatible-mode/v1")
                .putString("cloudSpeechBinding","explicit-old-binding").commit()
            MainActivity::class.java.getDeclaredMethod("saveAndTestApi",JSONObject::class.java).apply {isAccessible=true}.invoke(a,
                JSONObject().put("key","new-offline-fixture-key").put("base",p.text("apiBase")).put("model",p.text("model")))
            MainActivity::class.java.getDeclaredMethod("cancelApiTest",Boolean::class.javaPrimitiveType).apply {isAccessible=true}.invoke(a,false)
        }
        waitFor{p.text("speechBackend")=="local"&&p.text("cloudSpeechBinding").isEmpty()}
        assertEquals("new-offline-fixture-key",(field("secrets").get(a) as SecretStore).get("apiKey"))
        assertTrue(calls.isEmpty());assertFalse(field("apiTestSuccess").getBoolean(a))
    }
    @Test fun aNewKindOfCheckLeavesTheInterruptedResultCancelledRatherThanSpinningForever(){
        val first=CountDownLatch(1);val release=CountDownLatch(1)
        try {fixture({path->if(path.endsWith("/chat/completions")){first.countDown();check(release.await(4,TimeUnit.SECONDS));200 to chat()}else 404 to "{}"}){a,_,_,_->
            checkMode(a,"chat","binding");assertTrue(first.await(3,TimeUnit.SECONDS));checks(a)
            checkMode(a,"fim","completion");waitFor{settled(a)}
            val tested=checks(a)
            assertEquals("cancelled",tested.getJSONObject("binding").getString("phase"))
            assertFalse(tested.getJSONObject("binding").getBoolean("busy"))
            assertEquals("failure",tested.getJSONObject("completion").getString("phase"))
        }}finally {release.countDown()}
    }
    @Test fun bindingSelectsVerifiedFimWithoutEnablingGlobalNetwork()=fixture({200 to fim()},mode="fim"){a,p,calls,start->
        start();waitFor{settled(a)}
        assertTrue(field("apiTestSuccess").getBoolean(a));assertEquals("fim",field("apiTestMode").get(a))
        assertEquals("fim",p.text("aiCompletionMode"));assertFalse(p.flag("aiConsent"));assertEquals("",p.text("aiApps"))
        assertEquals("https://binding.invalid/v1/completions",p.text("fimBaseUrl"))
        assertEquals(listOf("/v1/completions"),calls.toList())
    }
    @Test fun failedFimCannotSilentlySelectChat()=fixture({path->if(path.endsWith("/chat/completions")) 200 to chat() else 404 to "{}"},mode="fim"){a,p,calls,start->
        start();waitFor{settled(a)}
        assertFalse(field("apiTestSuccess").getBoolean(a));assertEquals("chat",p.text("aiCompletionMode"))
        assertFalse(p.flag("aiConsent"));assertEquals(listOf("/v1/completions","/beta/completions","/completions"),calls.toList())
    }
    @Test fun aDiscoveredEndpointAndModeAreSavedTogetherAfterTheirOwnListeners()=fixture(
        {path->if(path=="/beta/completions")200 to fim()else 404 to "{}"},mode="fim"
    ){a,p,calls,start->
        start();waitFor{settled(a)}
        assertTrue(field("apiTestSuccess").getBoolean(a));assertEquals("fim",p.text("aiCompletionMode"))
        assertEquals("https://binding.invalid/beta/completions",p.text("fimBaseUrl"))
        assertEquals(listOf("/v1/completions","/beta/completions"),calls.toList());assertFalse(p.flag("aiConsent"))
    }
    @Test fun anExplicitChatFailureCannotBindOrChangeTheSavedMode()=fixture({401 to "{}"}){a,p,calls,start->
        start();waitFor{settled(a)}
        assertFalse(field("apiTestSuccess").getBoolean(a));assertEquals("",field("apiTestMode").get(a))
        assertEquals("chat",p.text("aiCompletionMode"));assertEquals(1,calls.size)
    }
    @Test fun aVerifiedPartialResultSurvivesItsOwnPreferenceListener()=fixture(
        {path->if(path.endsWith("/chat/completions")) 200 to chat().replace("\"OK\"","\"2\"") else 404 to "{}"},
        base="https://dashscope.aliyuncs.com/compatible-mode/v1",model="qwen3.7-flash",mode="partial"
    ){a,p,calls,start->
        start();waitFor{settled(a)}
        assertTrue(field("apiTestSuccess").getBoolean(a));assertEquals("partial",field("apiTestMode").get(a))
        assertEquals("partial",p.text("aiCompletionMode"));assertFalse(p.flag("aiConsent"))
        assertEquals(listOf("/compatible-mode/v1/chat/completions"),calls.toList())
    }
    @Test fun aConfigurationChangeInvalidatesAnInflightBinding(){
        val entered=CountDownLatch(1);val release=CountDownLatch(1)
        try {fixture({entered.countDown();check(release.await(4,TimeUnit.SECONDS));200 to fim()}){a,p,_,start->
            start();assertTrue(entered.await(3,TimeUnit.SECONDS))
            inst.runOnMainSync {p.put("model","changed-model")}
            release.countDown();SystemClock.sleep(150);waitFor{settled(a)}
            assertFalse(field("apiTestSuccess").getBoolean(a));assertEquals("chat",p.text("aiCompletionMode"))
        }}finally {release.countDown()}
    }
    private fun selectReasoning(a:MainActivity,format:String){
        inst.runOnMainSync {
            MainActivity::class.java.getDeclaredMethod("probeSavedReasoningFormat",String::class.java).apply {isAccessible=true}.invoke(a,format)
        }
    }
    @Test fun aManualReasoningProfileIsSavedOnlyAfterItsOwnProbeAndKeepsPartialTransport()=fixture(
        {200 to chat()},model="qwen3.7-flash"
    ){a,p,calls,_->
        (field("secrets").get(a) as SecretStore).put("apiKey","offline-fixture")
        inst.runOnMainSync {p.put("aiCompletionMode","partial")}
        selectReasoning(a,"dashscope");waitFor{settled(a)}
        assertTrue(field("apiTestSuccess").getBoolean(a));assertEquals("reasoning",field("apiTestMode").get(a))
        assertEquals("dashscope",p.text("aiReasoningFormat"));assertEquals("partial",p.text("aiCompletionMode"))
        assertEquals(4,calls.size);assertTrue(calls.all {it=="/v1/chat/completions"});assertFalse(p.flag("aiConsent"))
    }
    @Test fun aRejectedReasoningFormatDoesNotReplaceTheCurrentProfile()=fixture(
        {400 to "{}"},model="qwen3.7-flash"
    ){a,p,calls,_->
        (field("secrets").get(a) as SecretStore).put("apiKey","offline-fixture")
        inst.runOnMainSync {p.put("aiReasoningFormat","none")}
        selectReasoning(a,"dashscope");waitFor{settled(a)}
        assertFalse(field("apiTestSuccess").getBoolean(a));assertEquals("none",p.text("aiReasoningFormat"))
        assertEquals("chat",p.text("aiCompletionMode"));assertEquals(1,calls.size);assertFalse(p.flag("aiConsent"))
    }
    @Test fun editingTheModelCancelsAnOldReasoningProfileProbe(){
        val entered=CountDownLatch(1);val release=CountDownLatch(1)
        try {fixture({entered.countDown();check(release.await(4,TimeUnit.SECONDS));200 to chat()},model="qwen3.7-flash"){a,p,_,_->
            (field("secrets").get(a) as SecretStore).put("apiKey","offline-fixture")
            selectReasoning(a,"dashscope");assertTrue(entered.await(3,TimeUnit.SECONDS))
            inst.runOnMainSync {p.put("model","changed-model")};release.countDown();SystemClock.sleep(150);waitFor{settled(a)}
            assertFalse(field("apiTestSuccess").getBoolean(a));assertNotEquals("dashscope",p.text("aiReasoningFormat","auto"))
        }}finally {release.countDown()}
    }
    @Test fun realBetaServiceSelectsOnlyTheVerifiedProtocol(){
        assumeTrue("Real provider replay requires explicit opt-in",InstrumentationRegistry.getArguments().getString("betaProviderReplay")=="true")
        val enrollment=BetaEnrollment.load(inst.targetContext)
        assumeTrue("This build has no private beta configuration",enrollment!=null)
        val done=CountDownLatch(1);val result=AtomicReference<CompletionClient.BindingProbe>()
        val client=CompletionClient()
        try {
            val partial=InstrumentationRegistry.getArguments().getString("betaPartialReplay")=="true"
            client.probeBinding(CompletionClient.Config(enrollment!!.base,enrollment.credential(enrollment.base,enrollment.model),enrollment.model,
                compatibility=!partial,partialMode=partial)){
                result.set(it);done.countDown()
            }
            assertTrue("Fixed binding probe did not finish",done.await(45,TimeUnit.SECONDS))
            assertTrue("Real fixed binding check failed",result.get().success)
            if(InstrumentationRegistry.getArguments().getString("betaPartialReplay")=="true")
                assertEquals("The selected beta model must verify actual prefix continuation","partial",result.get().mode)
            if(result.get().compatibility)assertEquals("chat",result.get().mode)
            else assertTrue(result.get().mode in setOf("fim","partial"))
        }finally {client.close()}
    }
    @Test fun realBetaWritingCanStreamBeyondThePreviousTwoThousandCharacterBoundary(){
        assumeTrue("Synthetic long-writing live replay is opt-in",InstrumentationRegistry.getArguments().getString("betaLongWritingReplay")=="true")
        val enrollment=BetaEnrollment.load(inst.targetContext);assumeTrue("No private beta configuration",enrollment!=null)
        val done=CountDownLatch(1);val result=AtomicReference<String>();val failure=AtomicReference<String>()
        val start=SystemClock.uptimeMillis();var first=0L;var chunks=0
        val client=CompletionClient()
        try {
            client.requestWork(CompletionClient.Config(enrollment!!.base,enrollment.credential(enrollment.base,enrollment.model),enrollment.model,compatibility=true),
                CompletionClient.Work("","请写一篇约5000字的虚构校园科普社团招新文案。主题是一起用小实验探索日常生活，需要完整展开活动、日程、故事、社团文化和加入方式。分成十个具体小节，每节充分展开，只输出正文。",CompletionClient.Task.WRITE,
                    maxTokens=me.djyx.modularime.core.AiContracts.DEFAULT_WRITE_TOKENS,thinking="low",maxChars=me.djyx.modularime.core.AiContracts.MAX_WRITE_CHARS)){event->
                when(event){
                    is CompletionClient.Event.Error->{failure.set(event.message);done.countDown()}
                    is CompletionClient.Event.Text->if(!event.thinking){if(first==0L)first=SystemClock.uptimeMillis()-start;chunks++;if(event.done){result.set(event.text);done.countDown()}}
                }
            }
            assertTrue("Live writing did not finish within the bounded test window",done.await(180,TimeUnit.SECONDS))
            assertNull("Real synthetic writing failed: ${failure.get()}",failure.get())
            val text=result.get();assertNotNull(text);val points=text.codePointCount(0,text.length)
            assertTrue("The live model did not exercise the former 2000-character boundary",points>2000)
            java.io.File(inst.targetContext.filesDir,"voice-writing-live-metrics.json").writeText(JSONObject().put("syntheticInput",true).put("codePoints",points)
                .put("chunks",chunks).put("firstTextMs",first).put("completeMs",SystemClock.uptimeMillis()-start).put("complete",true).toString(2))
        }finally {client.close()}
    }
    @Test fun aDifferentProviderCannotSelectCloudSpeechOrForwardItsCredential()=fixture({error("No text request expected")}){a,p,calls,_->
        inst.runOnMainSync {
            MainActivity::class.java.getDeclaredMethod("selectSpeechBackend",JSONObject::class.java).apply {isAccessible=true}
                .invoke(a,JSONObject().put("backend","bailian").put("model",CloudSpeechProbe.DEFAULT_MODEL))
        }
        assertFalse(field("cloudSpeechBusy").getBoolean(a));assertFalse(field("cloudSpeechSuccess").getBoolean(a))
        assertEquals("local",p.text("speechBackend","local"));assertEquals("",p.text("cloudSpeechBinding"));assertTrue(calls.isEmpty())
        assertTrue((field("cloudSpeechStatus").get(a) as String).contains("未读取或转发密钥"))
    }
    @Test fun realBetaSpeechExpressionsCanDecorateSyntheticSentencesWithoutChangingTheirWords(){
        assumeTrue("Synthetic expression live replay is opt-in",InstrumentationRegistry.getArguments().getString("betaSpeechExpressionReplay")=="true")
        val enrollment=BetaEnrollment.load(inst.targetContext);assumeTrue("No private beta configuration",enrollment!=null)
        val source="今天真开心。收到这个好消息我特别激动！\n今天有点难过。想安静地待一会儿。"
        val done=CountDownLatch(1);val result=AtomicReference<String>();val failure=AtomicReference<String>()
        val client=CompletionClient();val start=SystemClock.uptimeMillis()
        try {
            client.requestWork(CompletionClient.Config(enrollment!!.base,enrollment.credential(enrollment.base,enrollment.model),enrollment.model,compatibility=true),
                CompletionClient.Work("",source,CompletionClient.Task.PROOFREAD,maxTokens=16384,thinking="disabled",maxChars=1000,
                    instruction=me.djyx.modularime.core.SpeechExpressionPolish.instruction("emoji"))){event->when(event){
                    is CompletionClient.Event.Error->{failure.set(event.message);done.countDown()}
                    is CompletionClient.Event.Text->if(event.done){result.set(event.text);done.countDown()}
                }}
            assertTrue("Expression live test timed out",done.await(60,TimeUnit.SECONDS));assertNull(failure.get())
            val decorated=me.djyx.modularime.core.SpeechExpressionPolish.decorate(source,result.get(),"emoji")
            java.io.File(inst.targetContext.filesDir,"voice-expression-live-metrics.json").writeText(JSONObject().put("syntheticInput",true)
                .put("sourcePoints",source.codePointCount(0,source.length)).put("resultPoints",result.get().codePointCount(0,result.get().length))
                .put("validated",decorated!=null).put("changed",decorated!=source).put("completeMs",SystemClock.uptimeMillis()-start).toString(2))
            assertNotNull("The actual model changed source words or inserted unsupported expressions",decorated)
            assertNotEquals("The explicit emotional sample did not exercise an expression insertion",source,decorated)
        }finally {client.close()}
    }
    @Test fun realBetaCloudSpeechSelectionRequiresItsSessionProofAndCanReturnToLocal(){
        assumeTrue("Real cloud speech replay requires explicit opt-in",InstrumentationRegistry.getArguments().getString("betaSpeechReplay")=="true")
        val enrollment=BetaEnrollment.load(inst.targetContext);assumeTrue("No private beta configuration",enrollment!=null)
        fixture({error("No text request expected")},base=enrollment!!.base,model=enrollment.model){a,p,_,_->
            (field("secrets").get(a) as SecretStore).put("apiKey",enrollment.credential(enrollment.base,enrollment.model))
            fun select(backend:String){inst.runOnMainSync {
                MainActivity::class.java.getDeclaredMethod("selectSpeechBackend",JSONObject::class.java).apply {isAccessible=true}
                    .invoke(a,JSONObject().put("backend",backend).put("model",CloudSpeechProbe.DEFAULT_MODEL))
            }}
            select("bailian");waitFor(35000){!field("cloudSpeechBusy").getBoolean(a)}
            assertTrue("Actual zero-audio session proof failed",field("cloudSpeechSuccess").getBoolean(a))
            assertEquals("bailian",p.text("speechBackend"));assertTrue(p.text("cloudSpeechBinding").isNotBlank())
            assertFalse(p.flag("aiConsent"));assertFalse(p.flag("speechLively"))
            select("local");assertEquals("local",p.text("speechBackend"));assertFalse(p.flag("aiConsent"))
        }
    }
}

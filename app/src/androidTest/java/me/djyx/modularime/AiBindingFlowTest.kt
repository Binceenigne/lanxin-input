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
                    .putString("aiCompletionMode","chat").putBoolean("aiConsent",false).commit();prefs=p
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
                activity?.let {a->field("destroyed").setBoolean(a,true);(field("cloudSpeechProbe").get(a) as CloudSpeechProbe).close();(field("io").get(a) as ExecutorService).shutdownNow()}
            }
            ResourceTestFixtures.cleanup(context)
        }
    }
    private fun fim()="data: {\"choices\":[{\"index\":0,\"text\":\"1\",\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"
    private fun chat()="data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"OK\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"
    private fun settled(a:MainActivity)=!field("apiTestBusy").getBoolean(a)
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
    @Test fun aDifferentProviderCannotSelectCloudSpeechOrForwardItsCredential()=fixture({error("No text request expected")}){a,p,calls,_->
        inst.runOnMainSync {
            MainActivity::class.java.getDeclaredMethod("selectSpeechBackend",JSONObject::class.java).apply {isAccessible=true}
                .invoke(a,JSONObject().put("backend","bailian").put("model",CloudSpeechProbe.DEFAULT_MODEL))
        }
        assertFalse(field("cloudSpeechBusy").getBoolean(a));assertFalse(field("cloudSpeechSuccess").getBoolean(a))
        assertEquals("local",p.text("speechBackend","local"));assertEquals("",p.text("cloudSpeechBinding"));assertTrue(calls.isEmpty())
        assertTrue((field("cloudSpeechStatus").get(a) as String).contains("未读取或转发密钥"))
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

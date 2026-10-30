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
import me.djyx.modularime.settings.MainActivity
import me.djyx.modularime.settings.BetaEnrollment
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Real Activity binding state/listener, isolated preferences and offline HTTP fixtures only. */
@RunWith(AndroidJUnit4::class)
class AiBindingFlowTest {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private fun field(name:String)=MainActivity::class.java.getDeclaredField(name).apply {isAccessible=true}
    private fun waitFor(check:()->Boolean){
        val end=SystemClock.uptimeMillis()+5000
        while(SystemClock.uptimeMillis()<end){var ok=false;inst.runOnMainSync {ok=check()};if(ok)return;SystemClock.sleep(20)}
        fail("Binding state did not settle")
    }
    private fun fixture(reply:(String)->Pair<Int,String>,block:(MainActivity,AppPrefs,List<String>,()->Unit)->Unit){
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
                val p=AppPrefs(context);p.raw.edit().putString("apiBase","https://binding.invalid/v1").putString("model","fixture-model")
                    .putBoolean("aiCompatibility",false).putBoolean("aiConsent",false).commit();prefs=p
                val a=MainActivity();activity=a
                ContextWrapper::class.java.getDeclaredMethod("attachBaseContext",Context::class.java).apply {isAccessible=true}.invoke(a,context)
                field("prefs").set(a,p);original=field("testClient").get(a) as CompletionClient;field("testClient").set(a,client)
                listener=field("preferenceListener").get(a) as SharedPreferences.OnSharedPreferenceChangeListener
                p.raw.registerOnSharedPreferenceChangeListener(listener)
            }
            block(activity!!,prefs!!,calls){inst.runOnMainSync {
                MainActivity::class.java.getDeclaredMethod("probeApiBinding",CompletionClient.Config::class.java).apply {isAccessible=true}
                    .invoke(activity,CompletionClient.Config("https://binding.invalid/v1","offline-fixture","fixture-model"))
            }}
        }finally {
            client.close();original?.close()
            inst.runOnMainSync {listener?.let {prefs?.raw?.unregisterOnSharedPreferenceChangeListener(it)}}
            ResourceTestFixtures.cleanup(context)
        }
    }
    private fun fim()="data: {\"choices\":[{\"index\":0,\"text\":\"1\",\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"
    private fun chat()="data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"OK\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"
    private fun settled(a:MainActivity)=!field("apiTestBusy").getBoolean(a)
    @Test fun bindingSelectsVerifiedFimWithoutEnablingGlobalNetwork()=fixture({200 to fim()}){a,p,calls,start->
        start();waitFor{settled(a)}
        assertTrue(field("apiTestSuccess").getBoolean(a));assertEquals("fim",field("apiTestMode").get(a))
        assertFalse(p.flag("aiCompatibility"));assertFalse(p.flag("aiConsent"));assertEquals("",p.text("aiApps"))
        assertEquals(listOf("/v1/completions"),calls.toList())
    }
    @Test fun fallbackResultSurvivesItsOwnPreferenceListener()=fixture({path->if(path.endsWith("/chat/completions")) 200 to chat() else 404 to "{}"}){a,p,calls,start->
        start();waitFor{settled(a)}
        assertTrue(field("apiTestSuccess").getBoolean(a));assertEquals("chat",field("apiTestMode").get(a))
        assertTrue(p.flag("aiCompatibility"));assertFalse(p.flag("aiConsent"))
        assertEquals(listOf("/v1/completions","/v1/chat/completions"),calls.toList())
    }
    @Test fun twoFailedInterfacesCannotBindOrChangeTheSavedMode()=fixture({401 to "{}"}){a,p,calls,start->
        start();waitFor{settled(a)}
        assertFalse(field("apiTestSuccess").getBoolean(a));assertEquals("",field("apiTestMode").get(a))
        assertFalse(p.flag("aiCompatibility"));assertEquals(2,calls.size)
    }
    @Test fun aConfigurationChangeInvalidatesAnInflightBinding(){
        val entered=CountDownLatch(1);val release=CountDownLatch(1)
        try {fixture({entered.countDown();check(release.await(4,TimeUnit.SECONDS));200 to fim()}){a,p,_,start->
            start();assertTrue(entered.await(3,TimeUnit.SECONDS))
            inst.runOnMainSync {p.put("model","changed-model")}
            release.countDown();SystemClock.sleep(150);waitFor{settled(a)}
            assertFalse(field("apiTestSuccess").getBoolean(a));assertFalse(p.flag("aiCompatibility"))
        }}finally {release.countDown()}
    }
    @Test fun realBetaServiceSelectsOnlyTheVerifiedProtocol(){
        assumeTrue("Real provider replay requires explicit opt-in",InstrumentationRegistry.getArguments().getString("betaProviderReplay")=="true")
        val enrollment=BetaEnrollment.load(inst.targetContext)
        assumeTrue("This build has no private beta configuration",enrollment!=null)
        val done=CountDownLatch(1);val result=AtomicReference<CompletionClient.BindingProbe>()
        val client=CompletionClient()
        try {
            client.probeBinding(CompletionClient.Config(enrollment!!.base,enrollment.credential(enrollment.base,enrollment.model),enrollment.model)){
                result.set(it);done.countDown()
            }
            assertTrue("Fixed binding probe did not finish",done.await(45,TimeUnit.SECONDS))
            assertTrue("Real fixed binding check failed",result.get().success)
            assertEquals(if(result.get().compatibility)"chat"else"fim",result.get().mode)
        }finally {client.close()}
    }
}

package me.djyx.modularime

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.settings.MainActivity
import me.djyx.modularime.settings.ResourcePreparation
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil

/** The real local settings WebView. Only aggregate publication counts/timings leave the fixture. */
@RunWith(AndroidJUnit4::class)
class SettingsPublicationTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun descendants(view:View):Sequence<View> = sequence {
        yield(view)
        if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(descendants(view.getChildAt(i)))
    }
    private fun <T> field(activity:MainActivity,name:String):T {
        @Suppress("UNCHECKED_CAST")
        return MainActivity::class.java.getDeclaredField(name).apply {isAccessible=true}.get(activity) as T
    }
    private fun put(activity:MainActivity,name:String,value:Any?)=MainActivity::class.java.getDeclaredField(name).apply {isAccessible=true}.set(activity,value)
    private fun invoke(activity:MainActivity,name:String)=MainActivity::class.java.getDeclaredMethod(name).apply {isAccessible=true}.invoke(activity)
    private fun evaluate(scenario:ActivityScenario<MainActivity>,script:String):String {
        val completed=CountDownLatch(1);val value=AtomicReference<String>()
        scenario.onActivity {activity->
            val web=descendants(activity.window.decorView).filterIsInstance<WebView>().single()
            assertEquals("https://appassets.androidplatform.net/assets/settings/index.html",web.url?.substringBefore('#'))
            web.evaluateJavascript(script){value.set(it);completed.countDown()}
        }
        assertTrue("The settings renderer did not acknowledge the bounded inspection",completed.await(10,TimeUnit.SECONDS))
        return value.get()
    }
    private fun waitFor(message:String,condition:()->Boolean){
        val deadline=SystemClock.uptimeMillis()+30000
        while(SystemClock.uptimeMillis()<deadline){if(condition())return;SystemClock.sleep(30)}
        fail(message)
    }
    private fun restore(edit:SharedPreferences.Editor,key:String,value:Any?){when(value){
        null->edit.remove(key);is String->edit.putString(key,value);is Int->edit.putInt(key,value)
        is Boolean->edit.putBoolean(key,value);is Long->edit.putLong(key,value)
        else->error("Unexpected settings fixture preference type")
    }}
    private fun fixture(block:(ActivityScenario<MainActivity>,AppPrefs)->Unit){
        val context=instrumentation.targetContext;val prefs=AppPrefs(context)
        val keys=setOf("onboardingVersion","haptic","volume","rowHeight","appTheme","phrasesRevision","clipboardSuppressedToken","settingsAppearancePreview","settingsThemePreview")
        val before=keys.associateWith {prefs.raw.all[it]}
        var scenario:ActivityScenario<MainActivity>?=null
        try {
            instrumentation.runOnMainSync {check(prefs.raw.edit().putInt("onboardingVersion",2).commit())}
            val active=ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));scenario=active
            waitFor("Local settings assets did not load"){
                var loaded=false
                active.onActivity {activity->loaded=descendants(activity.window.decorView).filterIsInstance<WebView>().singleOrNull()?.progress==100}
                loaded
            }
            waitFor("Initial settings state did not reach Vue"){evaluate(active,"Boolean(document.querySelector('.home-dashboard'))")=="true"}
            waitFor("Initial package and resource checks did not finish"){
                var idle=false
                active.onActivity {activity->
                    val checking=ResourcePreparation::class.java.getDeclaredField("checking").apply {isAccessible=true}.getBoolean(ResourcePreparation)
                    idle=!checking&&!field<Boolean>(activity,"appsLoading")
                };idle
            }
            // Resource changes are independently covered; keep this preference publication sample isolated.
            active.onActivity {activity->ResourcePreparation.remove(field<()->Unit>(activity,"resourceListener"))}
            evaluate(active,"(()=>{const original=window.onNativeState;window.__publicationCount=0;window.__lastPublishedPrefs=null;window.onNativeState=state=>{window.__publicationCount++;window.__lastPublishedPrefs=state.prefs;original(state)};return true})()")
            block(active,prefs)
        }finally {
            scenario?.close()
            instrumentation.runOnMainSync {val edit=prefs.raw.edit();before.forEach {(key,value)->restore(edit,key,value)};check(edit.commit())}
        }
    }
    @Test fun onePreferenceTransactionPublishesOnceAndInternalCountersPublishNothing()=fixture {scenario,prefs->
        scenario.onActivity {
            check(prefs.raw.edit().putBoolean("haptic",!prefs.flag("haptic",true)).putInt("volume",(prefs.number("volume",25)+1)%101)
                .putInt("rowHeight",if(prefs.number("rowHeight",62)==61)62 else 61).commit())
        }
        assertEquals("A multi-key transaction serialized settings more than once","1",evaluate(scenario,"window.__publicationCount"))
        assertEquals("The latest transaction did not reach the renderer",prefs.number("volume",25).toString(),evaluate(scenario,"window.__lastPublishedPrefs.volume"))
        scenario.onActivity {prefs.raw.edit().putLong("clipboardSuppressedToken",prefs.raw.getLong("clipboardSuppressedToken",0L)+1).apply()}
        assertEquals("An IME-only counter triggered a settings publication","1",evaluate(scenario,"window.__publicationCount"))
    }
    @Test fun snapshotReusesValidatedPhrasePreviewsAndThemesUntilTheirSourceChanges()=fixture {scenario,prefs->
        scenario.onActivity {activity->
            val first=invoke(activity,"snapshot") as JSONObject
            val second=invoke(activity,"snapshot") as JSONObject
            assertSame("Unchanged phrase data was decrypted again",first.getJSONArray("phrasePreviews"),second.getJSONArray("phrasePreviews"))
            assertSame("Unchanged theme definitions were regenerated",first.getJSONArray("themes"),second.getJSONArray("themes"))
            prefs.put("phrasesRevision",prefs.number("phrasesRevision",0)+1)
            val revised=invoke(activity,"snapshot") as JSONObject
            assertNotSame("Phrase invalidation did not reload previews",second.getJSONArray("phrasePreviews"),revised.getJSONArray("phrasePreviews"))
            assertSame(first.getJSONArray("themes"),revised.getJSONArray("themes"))
            assertEquals(prefs.number("phrasesRevision",0),revised.getInt("phraseRevision"))
        }
    }
    @Test fun pausedActivityRetainsNoQueuedPublicationAndResumePublishesCurrentState()=fixture {scenario,prefs->
        val original=AtomicReference<MainActivity>()
        val originalWeb=AtomicReference<WebView>()
        scenario.onActivity {activity->original.set(activity);originalWeb.set(descendants(activity.window.decorView).filterIsInstance<WebView>().single())}
        scenario.moveToState(Lifecycle.State.CREATED)
        assertEquals("The settings Activity did not actually stop",Lifecycle.State.CREATED,scenario.state)
        scenario.onActivity {activity->
            prefs.put("volume",(prefs.number("volume",25)+7)%101)
            invoke(activity,"publish")
            assertNull("A hidden settings Activity retained publication work",field<Runnable?>(activity,"publicationTask"))
        }
        // androidx.test:core 1.6.1 resumes by finishing its EmptyActivity. In a multi-task
        // suite that can expose a different task, so explicitly foreground this existing one.
        instrumentation.runOnMainSync {
            instrumentation.targetContext.startActivity(Intent(instrumentation.targetContext,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        scenario.moveToState(Lifecycle.State.RESUMED)
        scenario.onActivity {activity->
            assertSame("Resume replaced the stopped Activity instead of exercising its lifecycle",original.get(),activity)
            assertSame("Resume replaced the renderer instead of publishing its current state",originalWeb.get(),descendants(activity.window.decorView).filterIsInstance<WebView>().single())
            assertTrue("The resumed Activity still suppresses settings publications",field<Boolean>(activity,"publicationResumed"))
        }
        assertEquals(prefs.number("volume",25).toString(),evaluate(scenario,"window.__lastPublishedPrefs.volume"))
    }
    @Test fun aggregateSnapshotCacheDiagnostic(){
        assumeTrue("Enable with -e benchmarkSettingsPublication true",InstrumentationRegistry.getArguments().getString("benchmarkSettingsPublication")=="true")
        fixture {scenario,_->
            val cached=mutableListOf<Double>();val uncached=mutableListOf<Double>()
            scenario.onActivity {activity->
                repeat(4){invoke(activity,"snapshot")}
                // Balanced same-process samples. No phrase, preference value or editor content is emitted.
                repeat(8){for(reset in listOf(false,true,true,false)){
                    if(reset){put(activity,"phrasePreviewRevision",null);put(activity,"themeDefinitionsRaw",null)}
                    val start=SystemClock.elapsedRealtimeNanos();invoke(activity,"snapshot")
                    (if(reset)uncached else cached).add((SystemClock.elapsedRealtimeNanos()-start)/1_000_000.0)
                }}
            }
            fun metrics(values:List<Double>)=JSONObject().put("count",values.size).put("p50_ms",values.sorted()[values.size/2])
                .put("p95_ms",values.sorted()[(ceil(values.size*.95).toInt()-1).coerceAtLeast(0)]).put("mean_ms",values.average())
            val report=JSONObject().put("schema",1).put("cached",metrics(cached)).put("forced_uncached",metrics(uncached))
                .put("scope","same-process settings snapshot; excludes touch, native decoding and renderer presentation")
            instrumentation.sendStatus(2,Bundle().apply {putString("stream","SETTINGS_PUBLICATION_PERF_JSON $report\n")})
        }
    }
}

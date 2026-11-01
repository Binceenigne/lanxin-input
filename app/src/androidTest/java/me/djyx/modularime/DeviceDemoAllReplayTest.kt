package me.djyx.modularime

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.graphics.Bitmap
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.settings.MainActivity
import me.djyx.modularime.settings.ResourcePreparation
import me.djyx.modularime.ui.NativeDemoStepCaption
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Explicit full teaching replay in the actual Activity. Uses only the isolated teaching
 * editor and preset examples; no cloud transport, capture, recording or preference learning. */
@RunWith(AndroidJUnit4::class)
class DeviceDemoAllReplayTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun descendants(view:View):Sequence<View> = sequence {
        yield(view)
        if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(descendants(view.getChildAt(i)))
    }
    private fun evaluate(scenario:ActivityScenario<MainActivity>,expression:String):String {
        val done=CountDownLatch(1);val value=AtomicReference<String>()
        scenario.onActivity {activity->
            val web=descendants(activity.window.decorView).filterIsInstance<WebView>().single()
            assertEquals("https://appassets.androidplatform.net/assets/settings/index.html",web.url?.substringBefore('#'))
            assertFalse(activity.isFinishing)
            web.evaluateJavascript(expression){value.set(it);done.countDown()}
        }
        assertTrue("Settings renderer stopped responding",done.await(10,TimeUnit.SECONDS))
        return value.get()?:"null"
    }
    private fun waitFor(label:String,timeoutMs:Long=25_000,condition:()->Boolean){
        val end=SystemClock.uptimeMillis()+timeoutMs
        while(SystemClock.uptimeMillis()<end){if(condition())return;SystemClock.sleep(150)}
        fail("Timed out: $label")
    }
    private fun boolean(scenario:ActivityScenario<MainActivity>,expression:String)=evaluate(scenario,"Boolean(($expression))")=="true"
    private val visibleCaption="""(c)=>{if(!c)return false;const top=[...document.querySelectorAll('dialog[open]')].at(-1);if(top&&c.closest('dialog')!==top)return false;const r=c.getBoundingClientRect();if(!r.width||r.top<0||r.bottom>innerHeight)return false;for(let p=c.parentElement;p;p=p.parentElement){if(/auto|scroll|hidden|clip/.test(getComputedStyle(p).overflowY)){const b=p.getBoundingClientRect();if(r.top<b.top-1||r.bottom>b.bottom+1)return false}}return true}"""
    private fun paintedSteps(scenario:ActivityScenario<MainActivity>,kind:String):Set<Int>{
        val raw=evaluate(scenario,"JSON.stringify(Object.keys(window.__demoPainted?.[${JSONObject.quote(kind)}]??{}).map(Number))")
        val array=org.json.JSONArray(org.json.JSONTokener(raw).nextValue() as String)
        return (0 until array.length()).map {array.getInt(it)}.toSet()
    }
    private fun click(scenario:ActivityScenario<MainActivity>,selector:String){
        val quoted=JSONObject.quote(selector)
        waitFor("visible control $selector"){boolean(scenario,"(()=>{const t=document.querySelector($quoted);return !!t&&!t.disabled&&t.getClientRects().length>0&&!document.querySelector('.page-forward-leave-active,.page-back-leave-active')})()")}
        assertEquals("true",evaluate(scenario,"(()=>{document.querySelector($quoted).click();return true})()"))
    }
    private fun nativeTour(scenario:ActivityScenario<MainActivity>):JSONObject {
        var result=JSONObject()
        scenario.onActivity {activity->
            fun field(key:String)=MainActivity::class.java.getDeclaredField(key).apply{isAccessible=true}.get(activity)
            result=JSONObject().put("active",field("tourActive")).put("feature",field("tourFeature"))
                .put("completed",field("tourCompleted")).put("status",field("tourStatus"))
                .put("stepIndex",field("tourStep")).put("stepCount",field("tourCount"))
                .put("stepMessage",field("tourStepMessage")).put("stepPhase",field("tourStepPhase"))
                .put("stepStartedAt",field("tourStepStartedAt")).put("stepDurationMs",field("tourStepDurationMs"))
        }
        return result
    }
    private fun put(edit:SharedPreferences.Editor,key:String,value:Any?){when(value){
        null->edit.remove(key);is String->edit.putString(key,value);is Int->edit.putInt(key,value)
        is Boolean->edit.putBoolean(key,value);is Long->edit.putLong(key,value);is Float->edit.putFloat(key,value)
        is Set<*>->edit.putStringSet(key,value.filterIsInstance<String>().toSet());else->error("Unexpected preference type")
    }}
    @Test fun allNativeAndAppDemosCompleteFromDirectoryWithoutChangingUserSettings(){
        assumeTrue("Enable with -e deviceDemoAll true",InstrumentationRegistry.getArguments().getString("deviceDemoAll")=="true")
        val feature=InstrumentationRegistry.getArguments().getString("deviceDemoFeature")?:"all"
        val appOnly=feature in setOf("domain_keywords","theme_generate")
        require(appOnly||feature in me.djyx.modularime.core.NativeDemoScope.features)
        val context=instrumentation.targetContext
        assertTrue("Select the real IME first",Settings.Secure.getString(context.contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("${context.packageName}/")==true)
        assertFalse(ResourcePreparation.running)
        val prefs=AppPrefs(context)
        val fixture=mapOf<String,Any>("onboardingVersion" to 2,"animations" to false,"aiConsent" to false,"aiInputMode" to false,"aiInline" to false,"aiProofread" to false,"aiWake" to false,"settingsAppearancePreview" to false,"settingsThemePreview" to "")
        val saved=fixture.keys.associateWith {prefs.raw.all[it]}
        val preserved=listOf("aiKeywords","customThemes","theme","texture","touchpadMode","touchpadLocation","touchpadEdgeRepeat","bottomActions","bottomMode","toolbar").associateWith {prefs.raw.all[it]}
        var scenario:ActivityScenario<MainActivity>?=null
        val evidence=JSONObject().put("complete",false).put("remoteRequests",0)
        val directory=File(context.filesDir,"device-demo-all").apply{mkdirs()}
        try {
            instrumentation.runOnMainSync {val edit=prefs.raw.edit();fixture.forEach{(key,value)->put(edit,key,value)};check(edit.commit())}
            val active=ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));scenario=active
            active.onActivity{it.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)}
            waitFor("real settings assets"){var ready=false;active.onActivity{ready=descendants(it.window.decorView).filterIsInstance<WebView>().singleOrNull()?.url?.substringBefore('#')=="https://appassets.androidplatform.net/assets/settings/index.html"};ready}
            waitFor("native startup and Vue home settle"){boolean(active,"!!document.querySelector('.home-dashboard')")}
            evaluate(active,"location.hash='#/settings/root'")
            waitFor("settings directory"){boolean(active,"!!document.querySelector('[data-settings-page=root]')")}
            assertEquals("true",evaluate(active,"(()=>{const entry=[...document.querySelectorAll('button.setting-row')].find(x=>x.querySelector('.row-label')?.textContent.trim()==='功能演示');if(!entry)return false;entry.click();return true})()"))
            click(active,"[data-demo-entry=$feature]")
            if(appOnly&&InstrumentationRegistry.getArguments().getString("appDemoKeyboard")=="true"){
                evaluate(active,"window.Jiayu.postMessage(JSON.stringify({action:'appearancePreview',enabled:true}))")
                waitFor("native keyboard compresses App preset window"){boolean(active,"!!document.querySelector('.app-root.is-ime-visible')")}
            }
            // Sample after an actual browser animation frame rather than racing two
            // asynchronous native snapshots across a step boundary.
            evaluate(active,"(()=>{const visible=$visibleCaption;window.__demoPainted={};function tick(){for(const c of document.querySelectorAll('[data-demo-caption]')){if(c.dataset.demoPhase==='observe'&&visible(c)){const k=c.dataset.demoKind,n=c.dataset.demoStep;if(k&&Number(n)>0)(window.__demoPainted[k]??={})[n]=true}}requestAnimationFrame(tick)}requestAnimationFrame(tick);return true})()")
            click(active,"dialog[open] [data-demo-play]")
            if(appOnly){
                val expected=if(feature=="domain_keywords")4 else 8
                val samples=JSONObject()
                waitFor("App preset $feature finishes",60_000){
                    val raw=evaluate(active,"JSON.stringify((()=>{const c=[...document.querySelectorAll('[data-demo-caption]')].at(-1);return {index:c?.dataset.demoStep??'',caption:c?.textContent??'',ancestors:c?[c,...(function*(p){while(p){yield p;p=p.parentElement}})(c.parentElement)].map(p=>({tag:p.tagName,cls:p.className,scroll:p.scrollTop,overflow:getComputedStyle(p).overflowY,top:p.getBoundingClientRect().top,bottom:p.getBoundingClientRect().bottom})):[]}})())")
                    val sample=JSONObject(org.json.JSONTokener(raw).nextValue() as String)
                    if(sample.optString("index").isNotBlank())samples.put(sample.getString("index"),sample)
                    boolean(active,"document.querySelector('dialog[open] [data-demo-play]')?.textContent.trim()==='再看一遍'")
                }
                File(directory,"app-$feature.json").writeText(samples.toString(2))
                assertEquals("App caption visibility: $samples",(1..expected).toSet(),paintedSteps(active,feature))
                evidence.put("complete",true).put("app",feature).put("explainedSteps",expected)
                return
            }
            waitFor("native aggregate starts"){val tour=nativeTour(active);tour.optString("feature")==feature&&tour.optBoolean("active")}
            val explained=mutableSetOf<Int>();val nativeCaptions=mutableSetOf<Int>();var animatedProgress=false
            waitFor("every native aggregate step completes",480_000){
                val tour=nativeTour(active)
                val snapshots=mutableListOf<File>()
                if(tour.optBoolean("active")&&tour.optString("stepPhase")=="observe"){
                    assertEquals(1800L,tour.optLong("stepDurationMs"))
                    val message=JSONObject.quote(tour.optString("stepMessage"))
                    var visible=boolean(active,"(()=>{const c=document.querySelector('dialog[open] [data-demo-caption]');return c?.querySelector('p')?.textContent===$message&&($visibleCaption)(c)})()")
                    if(!visible)active.onActivity {
                        val caption=WindowInspector.getGlobalWindowViews().asSequence().flatMap {root->descendants(root)}.filterIsInstance<NativeDemoStepCaption>().firstOrNull {v->v.isShown&&v.stepPhase=="observe"}
                        val bounds=android.graphics.Rect()
                        if(caption!=null&&caption.width>0&&caption.getGlobalVisibleRect(bounds)&&bounds.height()>=caption.height){
                            visible=true;nativeCaptions.add(caption.stepNumber-1)
                            val image=File(directory,"native-caption-$feature.png");if(!image.exists())snapshots.add(image)
                            if(descendants(caption).filterIsInstance<android.widget.ProgressBar>().any {p->!p.isIndeterminate&&p.progress in 1..999})animatedProgress=true
                        }
                    }
                    if(!visible&&System.currentTimeMillis()-tour.optLong("stepStartedAt")>600&&InstrumentationRegistry.getArguments().getString("demoFailFast")=="true"){
                        val detail=evaluate(active,"JSON.stringify((()=>{const c=document.querySelector('dialog[open] [data-demo-caption]');return {height:innerHeight,text:c?.querySelector('p')?.textContent,ancestors:c?[c,...(function*(p){while(p){yield p;p=p.parentElement}})(c.parentElement)].map(p=>({tag:p.tagName,cls:p.className,overflow:getComputedStyle(p).overflowY,top:p.getBoundingClientRect().top,bottom:p.getBoundingClientRect().bottom})):[]}})())")
                        File(directory,"visibility-failure.json").writeText(JSONObject().put("native",tour).put("dom",org.json.JSONTokener(detail).nextValue()).toString(2))
                        instrumentation.uiAutomation.takeScreenshot()?.let {bitmap->File(directory,"visibility-failure.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
                        fail("Step explanation clipped at ${tour.optInt("stepIndex")+1}: ${tour.optString("stepMessage")}; $detail")
                    }
                    if(visible){
                        explained.add(tour.optInt("stepIndex"))
                        val p=evaluate(active,"Number(document.querySelector('dialog[open] [data-demo-caption] [role=progressbar]')?.getAttribute('aria-valuenow'))").toIntOrNull()?:0
                        if(p in 1..99)animatedProgress=true
                    }
                }
                active.onActivity {
                    val roots=WindowInspector.getGlobalWindowViews()
                    for((tag,name) in listOf("assistant_prompt_bar" to "guided-prompt.png","ai_option_natural" to "guided-scenes.png","ai_tab_reply" to "guided-tabs.png")){
                        val target=File(directory,name)
                        if(!target.exists()&&roots.any {root->descendants(root).any {v->v.tag==tag&&v.isShown&&v.width>0&&v.height>0}}){
                            snapshots.add(target)
                        }
                    }
                }
                snapshots.forEach {target->instrumentation.uiAutomation.takeScreenshot()?.let {bitmap->target.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}}
                if(!tour.optBoolean("active")&&!tour.optBoolean("completed"))fail("Native aggregate stopped: ${tour.optString("status")}")
                tour.optBoolean("completed")&&!tour.optBoolean("active")&&tour.optInt("stepCount")>0&&tour.optInt("stepIndex")==tour.optInt("stepCount")
            }
            evidence.put("native",nativeTour(active))
            explained.addAll(paintedSteps(active,feature).map {it-1});explained.addAll(nativeCaptions)
            evidence.put("missingNativeSteps",org.json.JSONArray((0 until nativeTour(active).optInt("stepCount")).filter {it !in explained}.map {it+1}))
            assertEquals("Some native steps never showed a visible explanation",nativeTour(active).optInt("stepCount"),explained.size)
            assertTrue("The step duration bar never advanced",animatedProgress)
            evidence.put("explainedNativeSteps",explained.size).put("nativeCaptionFallbackSteps",nativeCaptions.size).put("durationBarAdvanced",animatedProgress)
            if(feature!="all"){
                for((key,value)in preserved)assertEquals("The demo modified saved $key",value,prefs.raw.all[key])
                evidence.put("preferencesUnchanged",true).put("complete",true)
                File(directory,"summary-$feature.json").writeText(evidence.toString(2))
                instrumentation.sendStatus(2,Bundle().apply {putString("stream","DEVICE_DEMO_FEATURE_JSON $evidence\n")})
                return
            }
            val appExplained=mutableMapOf<String,MutableSet<Int>>();val appObserved=mutableMapOf<String,MutableSet<Int>>()
            waitFor("both App presets automatically complete after native aggregate",90_000){
                val sample=JSONObject(evaluate(active,"JSON.stringify((()=>{const host=document.querySelector('dialog[open] [data-app-demo]'),c=[...document.querySelectorAll('dialog[open] [data-demo-caption]')].at(-1);return {kind:host?.getAttribute('data-app-demo')??'',index:Number(c?.querySelector('.demo-caption-heading')?.textContent.match(/步骤 (\\d+)/)?.[1]??0),visible:($visibleCaption)(c),phase:c?.dataset.demoPhase??'',message:c?.querySelector('p')?.textContent??''}})())").let {org.json.JSONTokener(it).nextValue() as String})
                if(sample.optBoolean("visible")&&sample.optString("message").isNotBlank())appExplained.getOrPut(sample.optString("kind")){mutableSetOf()}.add(sample.optInt("index"))
                if(sample.optBoolean("visible")&&sample.optString("phase")=="observe")appObserved.getOrPut(sample.optString("kind")){mutableSetOf()}.add(sample.optInt("index"))
                boolean(active,"(()=>{const host=document.querySelector('dialog[open] [data-app-demo=theme_generate]');const play=document.querySelector('dialog[open] [data-demo-play]');return !!host&&host.getAttribute('aria-busy')==='false'&&!!host.querySelector('.app-demo-palette.is-applied')&&play?.textContent.trim()==='再看一遍'})()")
            }
            assertEquals(setOf(1,2,3,4),appExplained["domain_keywords"])
            assertEquals((1..8).toSet(),appExplained["theme_generate"])
            assertEquals(setOf(1,2,3,4),paintedSteps(active,"domain_keywords"))
            assertEquals((1..8).toSet(),paintedSteps(active,"theme_generate"))
            assertTrue(boolean(active,"!document.querySelector('dialog[open] [data-demo-caption]')"))
            evidence.put("explainedAppSteps",appExplained.values.sumOf {it.size})
            click(active,"dialog[open] [data-demo-play]")
            waitFor("completed demo can replay with a fresh explanation"){boolean(active,"!!document.querySelector('dialog[open] [data-demo-caption]')")}
            click(active,"dialog[open] [data-demo-play]")
            waitFor("stop removes the explanation and its old timer"){boolean(active,"!document.querySelector('dialog[open] [data-demo-caption]')&&document.querySelector('dialog[open] [data-demo-play]')?.textContent.trim()==='再看一遍'")}
            evidence.put("replayAndStop",true)
            assertEquals("25",evaluate(active,"document.querySelectorAll('[data-demo-entry]').length"))
            assertFalse(prefs.flag("aiConsent"))
            for((key,value)in preserved)assertEquals("The demo modified saved $key",value,prefs.raw.all[key])
            evidence.put("appPresetsComplete",true).put("preferencesUnchanged",true).put("complete",true)
            File(directory,"summary.json").writeText(evidence.toString(2))
            instrumentation.sendStatus(2,Bundle().apply{putString("stream","DEVICE_DEMO_ALL_JSON $evidence\n")})
        }finally{
            scenario?.close()
            instrumentation.runOnMainSync{val edit=prefs.raw.edit();saved.forEach{(key,value)->put(edit,key,value)};check(edit.commit())}
            File(directory,"summary.json").writeText(evidence.toString(2))
        }
    }
}

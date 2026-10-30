package me.djyx.modularime

import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Point
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.view.inspector.WindowInspector
import android.webkit.WebView
import android.widget.EditText
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.settings.MainActivity
import me.djyx.modularime.settings.ResourcePreparation
import me.djyx.modularime.ui.KeyboardRoot
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Opt-in small-screen replay of actual Vue assets, native preferences and the selected native IME.
 * Never starts a download, requests remote AI, substitutes engine state, or records input events. */
@RunWith(AndroidJUnit4::class)
class DeviceUiFlowReplayTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private val evidence=JSONObject().put("complete",false).put("downloadsRequested",0).put("remoteAiRequested",0)
    private val captures=mutableListOf<String>()
    private lateinit var directory:File
    private var visualId=0L
    private fun descendants(view:View):Sequence<View> = sequence {
        yield(view)
        if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(descendants(view.getChildAt(i)))
    }
    private fun web(activity:MainActivity)=descendants(activity.window.decorView).filterIsInstance<WebView>().single()
    private fun evaluate(scenario:ActivityScenario<MainActivity>,script:String):String {
        val done=CountDownLatch(1);val value=AtomicReference<String>()
        scenario.onActivity {activity->
            val view=web(activity)
            assertEquals("https://appassets.androidplatform.net/assets/settings/index.html",view.url?.substringBefore('#'))
            assertFalse("The real settings Activity finished during replay",activity.isFinishing)
            view.evaluateJavascript(script){value.set(it);done.countDown()}
        }
        assertTrue("The actual settings renderer stopped responding",done.await(10,TimeUnit.SECONDS))
        return value.get()?:"null"
    }
    private fun boolean(scenario:ActivityScenario<MainActivity>,expression:String)=evaluate(scenario,"Boolean(($expression))")=="true"
    private fun inspect(scenario:ActivityScenario<MainActivity>,expression:String):JSONObject {
        val encoded=evaluate(scenario,"JSON.stringify(($expression))")
        return JSONObject(JSONTokener(encoded).nextValue() as? String?:error("The bounded UI inspection did not return JSON"))
    }
    private fun run(scenario:ActivityScenario<MainActivity>,body:String){
        assertEquals("The DOM action did not complete","true",evaluate(scenario,"(()=>{$body;return true})()"))
    }
    private fun waitFor(label:String,timeoutMs:Long=25000,condition:()->Boolean){
        val deadline=SystemClock.uptimeMillis()+timeoutMs
        while(SystemClock.uptimeMillis()<deadline){if(condition())return;SystemClock.sleep(40)}
        fail("Timed out: $label")
    }
    private fun dom(scenario:ActivityScenario<MainActivity>,selector:String)=waitFor("real DOM $selector"){
        boolean(scenario,"(()=>{const target=document.querySelector(${JSONObject.quote(selector)});return !!target&&target.getClientRects().length>0&&!document.querySelector('.page-forward-leave-active,.page-back-leave-active,.setup-next-leave-active,.setup-back-leave-active')})()")
    }
    private fun click(scenario:ActivityScenario<MainActivity>,selector:String){
        dom(scenario,selector)
        run(scenario,"const button=document.querySelector(${JSONObject.quote(selector)});if(!button||button.disabled)throw Error('required control unavailable');button.click()")
    }
    private fun row(scenario:ActivityScenario<MainActivity>,label:String){
        run(scenario,"const button=[...document.querySelectorAll('button.setting-row')].find(b=>b.querySelector('.row-label')?.textContent.trim()===${JSONObject.quote(label)});if(!button||button.disabled)throw Error('required settings entry unavailable');button.click()")
    }
    private fun page(scenario:ActivityScenario<MainActivity>,name:String){
        dom(scenario,".setup-flow[data-setup-page='$name']")
        waitFor("only the active setup page remains after transition"){
            boolean(scenario,"document.querySelector(\".setup-flow[data-setup-page='$name']\")?.querySelectorAll('.setup-stage>.setup-page').length===1")
        }
        assertTrue("The setup page overflowed horizontally",boolean(scenario,"document.documentElement.scrollWidth<=innerWidth+1"))
    }
    private fun next(scenario:ActivityScenario<MainActivity>,name:String){click(scenario,".setup-footer>.button.primary");page(scenario,name)}
    private fun writeEvidence(){File(directory,"summary.json").writeText(evidence.put("screenshots",JSONArray(captures)).toString(2))}
    private fun stableNativePreview(scenario:ActivityScenario<MainActivity>):JSONObject {
        if(Build.VERSION.SDK_INT<29)return JSONObject().put("supported",false)
        var previous:String?=null;var stableSince=0L;var latest=JSONObject()
        try {
            waitFor("native IME, editor and WebView geometry continuously stable"){
                var geometry:JSONObject?=null;var valid=false
                scenario.onActivity {activity->
                    val native=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::descendants)
                        .filterIsInstance<KeyboardRoot>().singleOrNull {it.isAttachedToWindow&&it.isShown&&it.width>0&&it.height>0}
                    val editor=descendants(activity.window.decorView).filterIsInstance<EditText>().singleOrNull {it.visibility==View.VISIBLE&&it.isShown}
                    val insets=ViewCompat.getRootWindowInsets(activity.window.decorView)
                    if(native!=null&&editor!=null&&insets?.isVisible(WindowInsetsCompat.Type.ime())==true){
                        val view=web(activity);val slot=native.getChildAt(1)
                        val keyboardAt=IntArray(2);val slotAt=IntArray(2);val editorAt=IntArray(2);val webAt=IntArray(2)
                        native.getLocationOnScreen(keyboardAt);slot.getLocationOnScreen(slotAt);editor.getLocationOnScreen(editorAt);view.getLocationOnScreen(webAt)
                        val screen=Point();native.display?.getRealSize(screen)
                        val editorBottom=editorAt[1]+editor.height;val keyboardBottom=keyboardAt[1]+native.height
                        val pendingLayout=native.isLayoutRequested||native.rootView.isLayoutRequested||editor.isLayoutRequested||view.isLayoutRequested
                        val tolerance=(activity.resources.displayMetrics.density*4+.5f).toInt()
                        geometry=JSONObject().put("supported",true).put("screenBottom",screen.y)
                            .put("keyboardTop",keyboardAt[1]).put("keyboardBottom",keyboardBottom).put("keyboardHeight",native.height)
                            .put("slotTop",slotAt[1]).put("editorTop",editorAt[1]).put("editorBottom",editorBottom)
                            .put("webTop",webAt[1]).put("webHeight",view.height).put("imeInset",insets.getInsets(WindowInsetsCompat.Type.ime()).bottom)
                            .put("pendingLayout",pendingLayout)
                        // A stable screenshot must retain the complete native keyboard and
                        // join its fixed slot to the host editor. Never crop a bad frame away.
                        valid=!pendingLayout&&screen.y>0&&keyboardBottom<=screen.y+tolerance&&
                            kotlin.math.abs(slotAt[1]-editorBottom)<=tolerance&&view.height>0
                    }
                }
                geometry?.let {latest=it}
                val signature=geometry?.toString();val now=SystemClock.uptimeMillis()
                if(!valid||signature!=previous){previous=if(valid)signature else null;stableSince=now;false}
                else now-stableSince>=400
            }
        }catch(failure:AssertionError){evidence.put("unstableNativePreviewGeometry",latest);writeEvidence();throw failure}
        return latest
    }
    private fun screenshot(scenario:ActivityScenario<MainActivity>,name:String,preview:Boolean=false){
        if(InstrumentationRegistry.getArguments().getString("deviceUiScreenshots")!="true")return
        if(preview){
            val geometries=evidence.optJSONObject("stableNativePreviewGeometry")?:JSONObject().also {evidence.put("stableNativePreviewGeometry",it)}
            geometries.put(name,stableNativePreview(scenario))
        }
        val ready=CountDownLatch(1)
        scenario.onActivity {activity->
            val view=web(activity)
            assertTrue("The settings window is not foreground",activity.hasWindowFocus())
            view.postVisualStateCallback(++visualId,object:WebView.VisualStateCallback(){
                override fun onComplete(requestId:Long){view.postOnAnimation {view.postOnAnimation {ready.countDown()}}}
            });view.invalidate()
        }
        assertTrue("The real WebView did not submit a frame",ready.await(10,TimeUnit.SECONDS))
        val bitmap=instrumentation.uiAutomation.takeScreenshot()?:error("No compositor screenshot")
        File(directory,"$name.png").outputStream().use {assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))};bitmap.recycle()
        captures+="$name.png";writeEvidence()
    }
    private fun nativePreview(scenario:ActivityScenario<MainActivity>,prefs:AppPrefs){
        waitFor("real native preview editor and IME insets"){
            var shown=false
            scenario.onActivity {activity->
                val editor=descendants(activity.window.decorView).filterIsInstance<EditText>().singleOrNull {it.visibility==View.VISIBLE}
                shown=prefs.flag("settingsAppearancePreview")&&editor!=null&&editor.isShown&&editor.width>0&&editor.height>0&&
                    ViewCompat.getRootWindowInsets(activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime())==true
            };shown
        }
        assertFalse("A browser keyboard substituted for the selected native IME",boolean(scenario,"document.querySelector('.keyboard-demo,.keyboard-preview,[data-html-keyboard]')!==null"))
        assertTrue("The real native IME left no usable form viewport",boolean(scenario,"innerHeight>=140"))
    }
    private fun touch(scenario:ActivityScenario<MainActivity>,selector:String){
        run(scenario,"document.querySelector(${JSONObject.quote(selector)})?.scrollIntoView({block:'center'})")
        val rect=inspect(scenario,"(()=>{const r=document.querySelector(${JSONObject.quote(selector)}).getBoundingClientRect();return {x:r.left+r.width/2,y:r.top+r.height/2,width:innerWidth}})()")
        var x=0f;var y=0f
        scenario.onActivity {activity->val view=web(activity);val location=IntArray(2);view.getLocationOnScreen(location);val scale=view.width/rect.getDouble("width");x=(location[0]+rect.getDouble("x")*scale).toFloat();y=(location[1]+rect.getDouble("y")*scale).toFloat()}
        val started=SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
            val event=MotionEvent.obtain(started,SystemClock.uptimeMillis(),action,x,y,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
            try{instrumentation.sendPointerSync(event)}finally{event.recycle()}
        }
    }
    private fun put(edit:SharedPreferences.Editor,key:String,value:Any?){when(value){
        null->edit.remove(key);is String->edit.putString(key,value);is Int->edit.putInt(key,value);is Boolean->edit.putBoolean(key,value)
        is Long->edit.putLong(key,value);is Float->edit.putFloat(key,value);is Set<*>->edit.putStringSet(key,value.filterIsInstance<String>().toSet())
        else->error("Unsupported fixture preference")
    }}
    @Test fun smallScreenOnboardingAndSettingsUseRealNativeState(){
        assumeTrue("Enable with -e deviceUiReplay true",InstrumentationRegistry.getArguments().getString("deviceUiReplay")=="true")
        val context=instrumentation.targetContext
        assumeTrue("This replay targets a phone-sized configuration",context.resources.configuration.smallestScreenWidthDp<600)
        assertTrue("Enable the actual native IME before replay",context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.any {it.packageName==context.packageName})
        assertTrue("Select the actual native IME before replay",Settings.Secure.getString(context.contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("${context.packageName}/")==true)
        assertFalse("Pause an existing resource transfer before this no-download replay",ResourcePreparation.running)
        val prefs=AppPrefs(context)
        val fixture=linkedMapOf<String,Any>(
            "onboardingVersion" to 0,"animations" to false,"aiConsent" to false,"aiInputMode" to false,"aiInline" to false,"aiProofread" to false,"aiWake" to false,"aiKeywordReview" to false,
            "private" to false,"learning" to false,"clipboardHistory" to false,"haptic" to false,"sound" to false,"mode" to "ZH26","appTheme" to "light","colorMode" to "custom","theme" to "porcelain",
            "backgroundEnabled" to false,"texture" to "jelly","layout" to "full","fontScale" to 100,"rowHeight" to 52,"keyboardWidth" to 100,"keyboardOffset" to 50,
            "spaceTouchpad" to true,"touchpadLocation" to "space","bottomMode" to "system","bottomActions" to "ime,hide",
        )
        val owned=fixture.keys+setOf("settingsAppearancePreview","settingsThemePreview","settingsPreviewWidthPx","settingsPreviewHeightPx","settingsPreviewTour","settingsTourGeneration")
        val before=owned.associateWith {prefs.raw.all[it]}
        directory=File(context.filesDir,"device-ui-replay").apply {check(isDirectory||mkdirs())};writeEvidence()
        var scenario:ActivityScenario<MainActivity>?=null
        try {
            instrumentation.runOnMainSync {val edit=prefs.raw.edit();fixture.forEach {(key,value)->put(edit,key,value)};check(edit.commit())}
            val active=ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));scenario=active
            waitFor("local settings origin"){
                var loaded=false;active.onActivity {activity->loaded=descendants(activity.window.decorView).filterIsInstance<WebView>().singleOrNull()?.url?.substringBefore('#')=="https://appassets.androidplatform.net/assets/settings/index.html"};loaded
            }
            page(active,"welcome")
            assertTrue("Hero navigation is missing",boolean(active,"!!document.querySelector('.setup-hero-cta')&&!document.querySelector('.setup-footer')"))
            click(active,".setup-hero-cta");dom(active,"dialog[open] .privacy-consent input")
            assertTrue("Privacy acceptance must require the checkbox",boolean(active,"document.querySelector('dialog[open] .modal-footer>.button.primary').disabled"))
            click(active,"dialog[open] .privacy-consent input");click(active,"dialog[open] .modal-footer>.button.primary");page(active,"resources")
            // The closed download dialog remains mounted via Teleport; inspect the active
            // chapter rather than counting that hidden copy as another visible resource UI.
            val resources=inspect(active,"(()=>{const flow=document.querySelector('.setup-flow[data-setup-page=resources]');const bundles=[...flow.querySelectorAll('.resource-bundle')];return {bundles:bundles.length,visibleBundles:bundles.filter(b=>b.getClientRects().length>0).length,total:flow.querySelectorAll('.resource-bundle [role=progressbar]').length,actions:flow.querySelectorAll('.resource-bundle .inline-actions button').length,ready:!!flow.querySelector('.resource-ready'),individual:flow.querySelectorAll('.resource-task,.resource-ink-row').length,globalBars:document.querySelectorAll('.global-download [role=progressbar]').length}})()")
            assertEquals(1,resources.getInt("bundles"));assertEquals(1,resources.getInt("visibleBundles"));assertEquals(1,resources.getInt("total"));assertEquals(0,resources.getInt("individual"))
            assertEquals(if(resources.getBoolean("ready"))0 else 1,resources.getInt("actions"));assertEquals(0,resources.getInt("globalBars"))
            evidence.put("resourceUi",resources);screenshot(active,"01-resources")
            // Resource readiness stays genuine. Re-enter the already-enabled flow from Home if
            // this device has not granted download consent; no model state or consent is forged.
            val blocked=boolean(active,"document.querySelector('.setup-footer>.button.primary').disabled")
            evidence.put("resourceNextBlockedWithoutDownload",blocked)
            if(blocked){
                instrumentation.runOnMainSync {prefs.put("onboardingVersion",2)};dom(active,".home-dashboard")
                click(active,".home-state-list>button:first-child");page(active,"activate")
            }else next(active,"activate")
            click(active,".setup-hero-cta");page(active,"enable");next(active,"select");next(active,"ai-intro")
            click(active,".setup-hero-cta");page(active,"api-question")
            click(active,".setup-api-question>.setup-choice:nth-child(2)");page(active,"appearance-intro")
            assertFalse("Skipping API enabled cloud access",prefs.flag("aiConsent"))
            click(active,".setup-hero-cta");page(active,"size");nativePreview(active,prefs)
            run(active,"const range=document.querySelector('#pref-fontScale');range.value='101';range.dispatchEvent(new Event('input',{bubbles:true}))")
            waitFor("the real native preference acknowledgement"){prefs.number("fontScale",100)==101}
            screenshot(active,"02-size-native-preview",preview=true);next(active,"bottom");nativePreview(active,prefs)
            next(active,"keys");nativePreview(active,prefs);dom(active,".touchpad-settings")
            next(active,"feedback");assertFalse("A phone entered the large-screen-only layout page",boolean(active,"!!document.querySelector('.setup-flow[data-setup-page=layout]')"))
            nativePreview(active,prefs);next(active,"textures");click(active,".texture-choice-glass")
            waitFor("real native texture preference"){prefs.text("texture")=="glass"}
            next(active,"colors");nativePreview(active,prefs)
            assertEquals("Small-screen palette groups are missing","2",evaluate(active,"document.querySelectorAll('.theme-group').length"))
            screenshot(active,"03-colors-native-preview",preview=true)
            // Do not mark unavailable resources as installed or call finishOnboarding.
            if(prefs.number("onboardingVersion",0)>=2)click(active,".setup-header button[aria-label='关闭引导']")
            else instrumentation.runOnMainSync {prefs.put("onboardingVersion",2)}
            dom(active,".home-dashboard");evidence.put("finishOnboardingAttempted",false)
            waitFor("the onboarding preview to release"){!prefs.flag("settingsAppearancePreview")}
            dom(active,".bottom-nav>button:nth-child(3)")
            click(active,".bottom-nav>button:nth-child(3)");dom(active,"[data-settings-page=root]")
            run(active,"const pane=document.querySelector('.settings-scroll');pane.scrollTop=Math.min(300,pane.scrollHeight-pane.clientHeight)")
            val saved=inspect(active,"({top:document.querySelector('.settings-scroll').scrollTop,max:document.querySelector('.settings-scroll').scrollHeight-document.querySelector('.settings-scroll').clientHeight})")
            assertTrue("The phone settings index cannot scroll",saved.getDouble("top")>40)
            row(active,"关于蓝心");dom(active,"[data-settings-page=about]")
            run(active,"window.onNativeBack?.()")
            waitFor("native Back to restore the settings index scroll"){
                boolean(active,"!!document.querySelector('[data-settings-page=root]')&&Math.abs(document.querySelector('.settings-scroll').scrollTop-${saved.getDouble("top")})<=2")
            }
            evidence.put("restoredSettingsScroll",true)
            row(active,"AI 能力");dom(active,"[data-settings-page=ai]");row(active,"输入补全");dom(active,"[data-settings-page=completion]")
            run(active,"window.dispatchEvent(new PointerEvent('pointermove',{pointerType:'mouse',bubbles:true}))")
            assertTrue(boolean(active,"document.documentElement.dataset.hover==='true'"))
            touch(active,".settings-back");dom(active,"[data-settings-page=ai]")
            assertTrue("Touch retained mouse hover feedback",boolean(active,"document.documentElement.dataset.hover==='false'"))
            assertFalse("A pressed state latched after finger release",boolean(active,"document.querySelector('button:active')!==null"))
            screenshot(active,"04-settings-ai")
            evidence.put("touchClearedHover",true).put("nativePreviewPages",JSONArray(listOf("size","bottom","keys","feedback","textures","colors")))
                .put("complete",true).put("scope","phone Vue/navigation/native-preview replay; no transport, model recognition, IME typing/crash or frame-rate claim")
            writeEvidence()
            instrumentation.sendStatus(2,Bundle().apply {putString("stream","DEVICE_UI_REPLAY_JSON ${evidence.toString()}\n")})
        }finally {
            scenario?.close()
            instrumentation.runOnMainSync {val edit=prefs.raw.edit();before.forEach {(key,value)->put(edit,key,value)};check(edit.commit())}
        }
    }
}

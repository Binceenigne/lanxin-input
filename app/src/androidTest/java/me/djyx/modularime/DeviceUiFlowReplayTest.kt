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
import me.djyx.modularime.core.HardwareCandidates
import me.djyx.modularime.core.NativeDemoScope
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
    private fun horizontalFit(scenario:ActivityScenario<MainActivity>,label:String){
        assertTrue("$label overflowed horizontally",boolean(scenario,"document.documentElement.scrollWidth<=innerWidth+1"))
    }
    private fun range(scenario:ActivityScenario<MainActivity>,id:String,value:Int){
        dom(scenario,"#$id")
        run(scenario,"const control=document.getElementById(${JSONObject.quote(id)});control.value='$value';control.dispatchEvent(new Event('input',{bubbles:true}))")
    }
    private fun choice(scenario:ActivityScenario<MainActivity>,key:String,index:Int){
        dom(scenario,"#pref-$key-label")
        run(scenario,"document.getElementById('pref-$key-label').closest('.setting-field').querySelectorAll('.choice-group>button')[$index].click()")
    }
    private fun nativeTour(scenario:ActivityScenario<MainActivity>):JSONObject {
        var result=JSONObject()
        scenario.onActivity {activity->
            fun field(key:String)=MainActivity::class.java.getDeclaredField(key).apply {isAccessible=true}.get(activity)
            result=JSONObject().put("active",field("tourActive")).put("feature",field("tourFeature"))
                .put("status",field("tourStatus")).put("stepIndex",field("tourStep"))
                .put("stepCount",field("tourCount")).put("completed",field("tourCompleted"))
        }
        return result
    }
    private fun nativeSnapshot(scenario:ActivityScenario<MainActivity>):JSONObject {
        var result=JSONObject()
        scenario.onActivity {activity->result=MainActivity::class.java.getDeclaredMethod("snapshot").apply {isAccessible=true}.invoke(activity) as JSONObject}
        return result
    }
    private fun nativeToolbarShown(scenario:ActivityScenario<MainActivity>):Boolean {
        if(Build.VERSION.SDK_INT<29)return false
        var shown=false
        scenario.onActivity {
            shown=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::descendants)
                .filterIsInstance<KeyboardRoot>().any {it.isAttachedToWindow&&it.isShown&&it.panel=="toolbar"}
        }
        return shown
    }
    private fun activeDemoGeometry(scenario:ActivityScenario<MainActivity>,normalKeyboardHeight:Int):JSONObject {
        if(Build.VERSION.SDK_INT<29)return JSONObject().put("supported",false)
        var geometry=JSONObject()
        waitFor("the active demo's real keyboard and wrapper have completed layout",10000){
            var ready=false
            scenario.onActivity {activity->
                val keyboard=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::descendants)
                    .filterIsInstance<KeyboardRoot>().singleOrNull {it.isAttachedToWindow&&it.isShown&&it.width>0&&it.height>0}
                val frame=keyboard?.parent as? View
                val nav=ViewCompat.getRootWindowInsets(activity.window.decorView)?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom?:0
                if(keyboard!=null&&frame!=null){
                    geometry=JSONObject().put("supported",true).put("keyboardHeight",keyboard.height).put("frameHeight",frame.height)
                        .put("normalKeyboardHeight",normalKeyboardHeight).put("navigationInset",nav)
                        .put("rowHeightDp",keyboard.rowHeight()).put("bodyTargetHeight",keyboard.getChildAt(2).layoutParams.height)
                        .put("ghostHeight",keyboard.getChildAt(0).height).put("slotHeight",keyboard.getChildAt(1).height)
                        .put("bodyHeight",keyboard.getChildAt(2).height).put("accessoryHeight",keyboard.getChildAt(3).height)
                        .put("bottomMode",keyboard.prefs.text("bottomMode","system")).put("bottomHeightDp",keyboard.prefs.number("bottomHeight",54))
                        .put("keyboardNavigationInset",ViewCompat.getRootWindowInsets(keyboard)?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom?:0)
                    ready=!keyboard.isLayoutRequested&&!frame.isLayoutRequested&&frame.height>0
                }
            };ready
        }
        evidence.put("nativeTourActiveGeometry",geometry);writeEvidence()
        assertTrue("Geometry was measured after playback had already ended",nativeTour(scenario).optBoolean("active"))
        assertEquals("The pointer wrapper added height beyond its real keyboard: $geometry",geometry.getInt("keyboardHeight"),geometry.getInt("frameHeight"))
        assertTrue("Active playback exceeded the normal keyboard plus real navigation inset: $geometry",geometry.getInt("frameHeight")<=normalKeyboardHeight+geometry.getInt("navigationInset")+1)
        return geometry
    }
    private fun page(scenario:ActivityScenario<MainActivity>,name:String){
        dom(scenario,".setup-flow[data-setup-page='$name']")
        waitFor("only the active setup page remains after transition"){
            boolean(scenario,"document.querySelector(\".setup-flow[data-setup-page='$name']\")?.querySelectorAll('.setup-stage>.setup-page').length===1")
        }
        assertTrue("The setup page overflowed horizontally",boolean(scenario,"document.documentElement.scrollWidth<=innerWidth+1"))
        if(name!="welcome")assertFalse("The guide repeated its first-page logo",boolean(scenario,"!!document.querySelector('.setup-flow .setup-header .brand img,.setup-flow .setup-hero-art img')"))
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
    private fun screenshot(scenario:ActivityScenario<MainActivity>,name:String,preview:Boolean=false,demoActive:Boolean=false){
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
        if(demoActive){val tour=nativeTour(scenario);assertTrue("The active playback screenshot was captured after completion",tour.optBoolean("active"));evidence.put("nativeTourAtActiveCapture",tour)}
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
        waitFor("appearance keeps only a transparent one-pixel native focus anchor"){
            var hidden=false
            scenario.onActivity {activity->
                val editor=descendants(activity.window.decorView).filterIsInstance<EditText>().singleOrNull {it.visibility==View.VISIBLE}
                hidden=editor!=null&&editor.alpha==0f&&editor.height in 1..1
            };hidden
        }
        assertFalse("A browser keyboard substituted for the selected native IME",boolean(scenario,"document.querySelector('.keyboard-demo,.keyboard-preview,[data-html-keyboard]')!==null"))
        var viewport=JSONObject()
        try {
            // A tall native tool panel may leave its previous IME inset in place
            // briefly while the normal keyboard returns. The final minimum stays 140.
            waitFor("the returned native keyboard leaves at least 140 CSS pixels for the form"){
                viewport=inspect(scenario,"({innerHeight,innerWidth,clientHeight:document.documentElement.clientHeight,visualHeight:visualViewport?.height??innerHeight,devicePixelRatio})")
                viewport.getDouble("innerHeight")>=140
            }
        }catch(failure:AssertionError){
            runCatching {
                scenario.onActivity {activity->
                    val view=web(activity);val webAt=IntArray(2);view.getLocationOnScreen(webAt)
                    val insets=ViewCompat.getRootWindowInsets(activity.window.decorView)
                    viewport.put("webTop",webAt[1]).put("webHeight",view.height).put("webPendingLayout",view.isLayoutRequested)
                        .put("imeVisible",insets?.isVisible(WindowInsetsCompat.Type.ime())==true)
                        .put("imeInset",insets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom?:0)
                    if(Build.VERSION.SDK_INT>=29){
                        val keyboard=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::descendants)
                            .filterIsInstance<KeyboardRoot>().singleOrNull {it.isAttachedToWindow&&it.isShown}
                        if(keyboard!=null){val at=IntArray(2);keyboard.getLocationOnScreen(at)
                            viewport.put("keyboardPanel",keyboard.panel).put("keyboardTop",at[1])
                                .put("keyboardHeight",keyboard.height).put("keyboardBottom",at[1]+keyboard.height)
                                .put("keyboardPendingLayout",keyboard.isLayoutRequested||keyboard.rootView.isLayoutRequested)
                        }
                    }
                }
            }
            evidence.put("unusableNativePreviewViewport",viewport);writeEvidence()
            // Preserve the uncropped compositor frame without requiring valid geometry.
            runCatching {screenshot(scenario,"failure-native-preview-viewport")}
            throw failure
        }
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
            "touchpadMode" to "follow","touchpadEdgeRepeat" to false,"aiApps" to "","excludedApps" to "","aiScenarios" to "{}","model" to "","apiBase" to "",
        ).apply {putAll(HardwareCandidates.strings);HardwareCandidates.ranges.forEach {(key,value)->put(key,value.third)}}
        val owned=fixture.keys+setOf("settingsAppearancePreview","settingsThemePreview","settingsPreviewWidthPx","settingsPreviewHeightPx","settingsPreviewTour","settingsTourGeneration","settingsTourFeature")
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
            assertTrue("Privacy acceptance must require the checkbox",boolean(active,"document.querySelector('dialog[open] .modal-footer .button.primary').disabled"))
            click(active,"dialog[open] .privacy-consent input");click(active,"dialog[open] .modal-footer .button.primary");page(active,"resources")
            // A known real percentage has exactly one bar. Local checks and preparation
            // have no invented percentage or synthetic 99% completion to assert against.
            var resources=JSONObject()
            waitFor("resource publication matches genuine checking or known progress"){
                var status=JSONObject();active.onActivity {status=ResourcePreparation.json()};val percent=status.optInt("percent",-1)
                val checking=status.optBoolean("checking")||status.optString("phase")=="checking"
                val unknown=checking||status.optBoolean("indeterminate")||status.optString("progressStage") in setOf("checking","preparing","unknown")
                val expected=when {
                    unknown->null
                    status.optBoolean("allReady")->100
                    (status.optBoolean("consented")||status.optBoolean("running"))&&percent in 0..99&&status.optString("phase")!="ink"->percent
                    else->null
                }
                val current=inspect(active,"(()=>{const flow=document.querySelector('.setup-flow[data-setup-page=resources]');const bundles=[...flow.querySelectorAll('.resource-bundle')],number=flow.querySelector('.resource-total strong');return {bundles:bundles.length,visibleBundles:bundles.filter(b=>b.getClientRects().length>0).length,total:flow.querySelectorAll('.resource-bundle [role=progressbar]').length,known:!!number,percent:number?parseInt(number.textContent,10):-1,label:flow.querySelector('.resource-total').textContent,actions:flow.querySelectorAll('.resource-bundle .inline-actions button').length,ready:!!flow.querySelector('.resource-ready'),individual:flow.querySelectorAll('.resource-task,.resource-ink-row').length,globalBars:document.querySelectorAll('.global-download [role=progressbar]').length}})()")
                val matched=current.getBoolean("known")==(expected!=null)&&current.getInt("total")==(if(expected==null)0 else 1)
                val valueMatches=expected==null||current.getInt("percent")==expected
                val checkingMatches=!checking||current.getString("label").contains("正在检查本机资源")
                if(matched&&valueMatches&&checkingMatches){resources=current.put("nativeStage",status.optString("progressStage")).put("nativeChecking",checking);true}else false
            }
            assertEquals(1,resources.getInt("bundles"));assertEquals(1,resources.getInt("visibleBundles"));assertEquals(if(resources.getBoolean("known"))1 else 0,resources.getInt("total"));assertEquals(0,resources.getInt("individual"))
            assertFalse("Unknown resource state exposed a fabricated percentage",!resources.getBoolean("known")&&resources.getString("label").contains("%"))
            assertEquals(if(resources.getBoolean("ready"))0 else 1,resources.getInt("actions"));assertEquals(0,resources.getInt("globalBars"))
            evidence.put("resourceUi",resources);screenshot(active,"01-resources")
            // Resource readiness stays genuine. Re-enter the already-enabled flow from Home if
            // this device has not granted download consent; no model state or consent is forged.
            val blocked=boolean(active,"document.querySelector('.setup-footer>.button.primary').disabled")
            evidence.put("resourceNextBlockedWithoutDownload",blocked)
            if(blocked){
                instrumentation.runOnMainSync {prefs.put("onboardingVersion",2)};dom(active,".home-dashboard")
                // Replaying an optional guide is an explicit settings action. The Home
                // input-method status entry must no longer restart the guide.
                click(active,".bottom-nav>button:nth-child(3)");dom(active,"[data-settings-page=root]")
                row(active,"隐私与通用");dom(active,"[data-settings-page=privacy]");row(active,"重新查看引导");page(active,"welcome")
                click(active,".setup-hero-cta");click(active,"dialog[open] .privacy-consent input");click(active,"dialog[open] .modal-footer .button.primary");page(active,"resources")
                next(active,"enable")
            }else next(active,"enable")
            next(active,"select");next(active,"api-question")
            if(context.assets.list("")?.contains("beta-enrollment.json")==true){
                click(active,".setup-api-question>.setup-choice:first-child");page(active,"api-config")
                run(active,"const key=document.getElementById('setup-api-key');key.value='ddjjyyxx';key.dispatchEvent(new Event('input',{bubbles:true}))")
                waitFor("The beta code fills only public provider fields and a masked native credential"){
                    boolean(active,"document.getElementById('setup-api-base').value==='https://work.easyclin.cn/v1'&&document.getElementById('setup-api-model').value==='deepseek-flash'&&document.getElementById('setup-api-key').value===''&&document.querySelector('.setup-api-form .key-status').textContent==='内测密钥已填入'")
                }
                assertFalse("Enrollment alone started a network test",nativeSnapshot(active).getJSONObject("apiTest").getBoolean("busy"))
                assertFalse("Enrollment granted cloud consent",prefs.flag("aiConsent"))
                evidence.put("betaCodeDoesNotExposeKeyOrGrantConsent",true)
                click(active,".setup-content>.text-button");page(active,"textures")
            }else {click(active,".setup-api-question>.setup-choice:nth-child(2)");page(active,"textures")}
            assertFalse("Skipping API enabled cloud access",prefs.flag("aiConsent"))
            nativePreview(active,prefs)
            val textureBounds="(()=>[...document.querySelectorAll('.setup-flow .texture-choice')].every(card=>{const mini=card.querySelector('.texture-mini-viewport').getBoundingClientRect(),inside=card.getBoundingClientRect();return [...card.querySelectorAll('.texture-choice-title,.texture-choice-copy>small')].every(label=>{const r=label.getBoundingClientRect();return r.bottom<=mini.top||r.top>=mini.bottom||r.right<=mini.left||r.left>=mini.right})&&mini.right<=inside.right&&mini.top>=inside.top&&mini.bottom<=inside.bottom}))()"
            assertTrue("Texture labels and miniatures overlap",boolean(active,textureBounds))
            click(active,".texture-choice-material");waitFor("real Material selection"){prefs.text("texture")=="material"}
            assertTrue("Changing texture moved its label into the miniature",boolean(active,textureBounds))
            click(active,".texture-choice-glass");waitFor("real native texture preference"){prefs.text("texture")=="glass"}
            screenshot(active,"02a-textures-native-preview",preview=true)
            next(active,"colors");nativePreview(active,prefs)
            assertEquals("Small-screen palette groups are missing","2",evaluate(active,"document.querySelectorAll('.theme-group').length"))
            val normalKeyboardGeometry=stableNativePreview(active)
            screenshot(active,"03-colors-native-preview",preview=true)
            next(active,"size");click(active,".setup-back-button");page(active,"colors");next(active,"size");nativePreview(active,prefs)
            run(active,"const range=document.querySelector('#pref-fontScale');range.value='101';range.dispatchEvent(new Event('input',{bubbles:true}))")
            waitFor("the real native preference acknowledgement"){prefs.number("fontScale",100)==101}
            screenshot(active,"02-size-native-preview",preview=true);next(active,"bottom");nativePreview(active,prefs)
            next(active,"keys");nativePreview(active,prefs);dom(active,".touchpad-settings")
            assertTrue("Follow mode omitted its optional outer-zone switch",boolean(active,"!!document.getElementById('pref-touchpadEdgeRepeat')"))
            choice(active,"touchpadMode",1)
            waitFor("joystick mode hides the follow-only outer-zone setting"){
                prefs.text("touchpadMode")=="joystick"&&boolean(active,"!document.getElementById('pref-touchpadEdgeRepeat')")
            }
            choice(active,"touchpadMode",0)
            waitFor("follow mode restores its own outer-zone setting"){
                prefs.text("touchpadMode")=="follow"&&boolean(active,"!!document.getElementById('pref-touchpadEdgeRepeat')")
            }
            next(active,"feedback");assertFalse("A phone entered the large-screen-only layout page",boolean(active,"!!document.querySelector('.setup-flow[data-setup-page=layout]')"))
            nativePreview(active,prefs);next(active,"complete")
            // Do not mark unavailable resources as installed or call finishOnboarding.
            if(prefs.number("onboardingVersion",0)>=2)click(active,".setup-header button[aria-label='关闭引导']")
            else instrumentation.runOnMainSync {prefs.put("onboardingVersion",2)}
            if(blocked){
                // Optional replays return to the settings page which opened them.
                // The no-download emulator branch entered from privacy above.
                dom(active,"[data-settings-page=privacy]")
                click(active,".bottom-nav>button:first-child")
            }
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
            assertTrue("The help control must precede the navigation chevron",boolean(active,"(()=>{const entry=document.querySelector('.settings-feature-link'),help=entry.querySelector('.help-tip-trigger').getBoundingClientRect(),arrow=entry.querySelector('.settings-entry-arrow').getBoundingClientRect();return help.right<=arrow.left+1})()"))
            assertTrue("Touch retained mouse hover feedback",boolean(active,"document.documentElement.dataset.hover==='false'"))
            assertFalse("A pressed state latched after finger release",boolean(active,"document.querySelector('button:active')!==null"))
            screenshot(active,"04-settings-ai")
            row(active,"输入补全");dom(active,"[data-settings-page=completion]")
            click(active,"#ai-feature-ghost .feature-help-trigger");dom(active,"dialog[open] .modal-footer [data-demo-play]")
            assertTrue("The automated example lost its explicit scope label",boolean(active,"document.querySelector('dialog[open] .tour-scope').textContent.includes('预设演示')&&document.querySelector('dialog[open] .tour-scope').textContent.includes('不联网')"))
            assertTrue("The help modal lost its compact steps or fixed footer controls",boolean(active,"document.querySelectorAll('dialog[open] .tour-steps>li').length===3&&!!document.querySelector('dialog[open] .tour-intro')&&!document.querySelector('dialog[open] .modal-body [data-demo-play]')&&document.querySelectorAll('dialog[open] .demo-modal-actions>.button').length===2"))
            assertFalse("Every completion parameter gained its own repeated question mark",boolean(active,"!!document.querySelector('#ai-feature-ghost .setting-field .feature-help')"))
            click(active,"dialog[open] .modal-footer [data-demo-play]")
            waitFor("the actual native completion playback starts"){
                val tour=nativeTour(active);tour.optString("feature")=="completion"&&tour.optBoolean("active")&&tour.optInt("stepCount")>0
            }
            active.onActivity {activity->
                val editor=descendants(activity.window.decorView).filterIsInstance<EditText>().single {it.visibility==View.VISIBLE}
                assertEquals("Playback escaped the dedicated editor",NativeDemoScope.EDITOR_OPTIONS,editor.privateImeOptions)
            }
            evidence.put("activeNativePlaybackGeometry",activeDemoGeometry(active,if(Build.VERSION.SDK_INT>=29)normalKeyboardGeometry.getInt("keyboardHeight")else 0))
            screenshot(active,"05a-native-auto-tour-active",preview=true,demoActive=true)
            var completedTour=JSONObject()
            waitFor("one-click native playback completes without manual step buttons",45000){
                val tour=nativeTour(active)
                if(tour.optString("feature")=="completion"&&tour.optBoolean("completed")&&!tour.optBoolean("active")&&tour.optInt("stepCount")>0&&tour.optInt("stepIndex")==tour.optInt("stepCount")){completedTour=tour;true}else false
            }
            waitFor("the browser shows the native completed step count"){
                boolean(active,"(()=>{const p=document.querySelector('dialog[open] .tour-step-progress [role=progressbar]');return !!p&&Number(p.getAttribute('aria-valuenow'))===${completedTour.getInt("stepCount")}&&Number(p.getAttribute('aria-valuemax'))===${completedTour.getInt("stepCount")}})()")
            }
            assertFalse("Preset playback enabled persistent cloud access",prefs.flag("aiConsent"))
            horizontalFit(active,"The automated tour")
            evidence.put("nativeAutomaticCompletionTour",completedTour)
            run(active,"const pane=document.querySelector('dialog[open] .modal-body');pane.scrollTop=pane.scrollHeight")
            screenshot(active,"05-native-auto-tour",preview=true)
            assertFalse("Completed teaching kept the appearance preview lock",prefs.flag("settingsAppearancePreview"))
            active.onActivity {activity->
                val editor=descendants(activity.window.decorView).filterIsInstance<EditText>().single {it.visibility==View.VISIBLE}
                assertEquals("Completed presets lost their private editor scope",NativeDemoScope.EDITOR_OPTIONS,editor.privateImeOptions)
                if(Build.VERSION.SDK_INT>=29)WindowInspector.getGlobalWindowViews().asSequence().flatMap(::descendants)
                    .filterIsInstance<KeyboardRoot>().single {it.isAttachedToWindow&&it.isShown}.action("hide")
            }
            if(Build.VERSION.SDK_INT>=29)waitFor("completed teaching keyboard can stay collapsed"){
                var hidden=false;active.onActivity {hidden=ViewCompat.getRootWindowInsets(it.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime())==false};hidden
            }
            val previousGeneration=prefs.number("settingsTourGeneration",0)
            click(active,"dialog[open] .modal-footer [data-demo-play]")
            waitFor("the same help dialog restarts native playback"){
                val tour=nativeTour(active);prefs.number("settingsTourGeneration",0)>previousGeneration&&tour.optBoolean("active")&&tour.optInt("stepCount")>0
            }
            waitFor("replayed teaching completes without leaving its help dialog",45000){val tour=nativeTour(active);tour.optBoolean("completed")&&!tour.optBoolean("active")}
            assertFalse(prefs.flag("settingsAppearancePreview"));assertFalse(prefs.flag("aiConsent"))
            evidence.put("completedTourCanHideAndReplay",true)
            click(active,"dialog[open] .modal-footer .button.primary")
            waitFor("closing playback releases its native editor"){!prefs.flag("settingsAppearancePreview")}
            click(active,".settings-back");dom(active,"[data-settings-page=ai]");click(active,".settings-back");dom(active,"[data-settings-page=root]")

            row(active,"外设键盘");dom(active,".hardware-settings")
            assertEquals("External settings must expose each selected profile's seven dimensions","7",evaluate(active,"document.querySelectorAll('.hardware-settings input[type=range]').length"))
            click(active,".hardware-layouts>button:nth-child(2)");range(active,"pref-hardwareCardCandidates",3)
            choice(active,"hardwareCardPreeditLocation",0)
            waitFor("card profile writes acknowledge independently"){
                prefs.number("hardwareCardCandidates",5)==3&&prefs.text("hardwareCardPreeditLocation","menu")=="host"
            }
            assertEquals(7,prefs.number("hardwareStripCandidates",7));assertEquals("menu",prefs.text("screenPreeditLocation","menu"))
            click(active,".hardware-layouts>button:first-child");choice(active,"hardwareStripPreeditLocation",1)
            range(active,"pref-hardwareStripMaxLength",48)
            waitFor("strip display options preserve card and screen settings"){
                prefs.text("hardwareStripPreeditLocation","host")=="menu"&&prefs.number("hardwareStripMaxLength",60)==48
            }
            assertEquals("host",prefs.text("hardwareCardPreeditLocation","menu"));assertEquals(40,prefs.number("hardwareCardMaxLength",40))
            assertEquals("menu",prefs.text("screenPreeditLocation","menu"));horizontalFit(active,"External keyboard settings")
            evidence.put("externalProfilesIndependent",true);screenshot(active,"06-hardware-settings")
            click(active,".settings-back");dom(active,"[data-settings-page=root]")

            val toolbarBefore=prefs.toolbarItems()
            row(active,"工具栏")
            waitFor("the settings entry directly opens the real native toolbar editor"){
                prefs.flag("settingsAppearancePreview")&&nativeToolbarShown(active)
            }
            assertTrue("A separate HTML toolbar editor replaced the native panel",boolean(active,"!!document.querySelector('[data-settings-page=root]')&&!document.querySelector('.order-list')&&!document.querySelector('[data-settings-page=toolbar]')"))
            horizontalFit(active,"Settings above the native toolbar editor");screenshot(active,"07-native-toolbar",preview=true)
            assertFalse("The toolbar editor acquired the appearance-only pin",prefs.flag("settingsAppearancePinned"))
            if(Build.VERSION.SDK_INT>=29)instrumentation.runOnMainSync {
                val ui=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::descendants).filterIsInstance<KeyboardRoot>().single {it.isShown&&it.panel=="toolbar"}
                ui.action("hide")
            }
            waitFor("A tool preview should stay folded after tapping hide"){
                var hidden=false;active.onActivity {hidden=ViewCompat.getRootWindowInsets(it.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime())==false};hidden
            }
            SystemClock.sleep(1200)
            active.onActivity {assertFalse("The layout listener reopened the folded toolbar preview",ViewCompat.getRootWindowInsets(it.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime())==true)}
            active.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            active.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            SystemClock.sleep(1200)
            active.onActivity {assertFalse("Returning to the App reopened a non-appearance tool preview",ViewCompat.getRootWindowInsets(it.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime())==true)}
            evidence.put("toolPreviewCanHide",true)
            evidence.put("toolPreviewStaysHiddenAfterResume",true)
            click(active,".topbar-back")
            waitFor("top Back closes only the native toolbar preview"){!prefs.flag("settingsAppearancePreview")}
            dom(active,".bottom-nav>button:nth-child(2)");assertEquals(toolbarBefore,prefs.toolbarItems())
            evidence.put("toolbarEntryUsesNativeEditor",true)

            click(active,".bottom-nav>button:nth-child(2)");dom(active,".appearance-studio");nativePreview(active,prefs)
            assertFalse("The texture picker restored redundant current-state prose",boolean(active,"document.querySelector('.texture-current')!==null"))
            click(active,".studio-tabs>button:nth-child(2)")
            assertTrue("The system color switch is misaligned",boolean(active,"(()=>{const button=document.querySelector('.studio-theme-system .toggle-row-main'),copy=button.querySelector('.row-text').getBoundingClientRect(),switcher=button.querySelector('.square-switch').getBoundingClientRect(),bounds=button.getBoundingClientRect();return copy.right<=switcher.left&&Math.abs((switcher.top+switcher.bottom-bounds.top-bounds.bottom)/2)<=2})()"))
            assertTrue("The two theme creation entries are not distinct aligned actions",boolean(active,"(()=>{const buttons=[...document.querySelectorAll('.create-theme-actions>.button')],r=buttons.map(b=>b.getBoundingClientRect());return buttons.length===2&&Math.abs(r[0].top-r[1].top)<=1&&r[0].right<=r[1].left})()"))
            click(active,".create-theme-actions>.button:first-child");dom(active,".theme-refine-fields")
            assertEquals("The custom editor must use eight self-drawn color controls","8",evaluate(active,"document.querySelectorAll('.eight-colors [data-color-control]').length"))
            click(active,".eight-colors [data-color-control]");dom(active,"dialog[open] [data-color-dialog]")
            run(active,"window.onNativeBack?.()")
            waitFor("Back closes the top color picker while retaining the theme editor"){
                boolean(active,"!!document.querySelector('.theme-refine-fields')&&![...document.querySelectorAll('dialog[open]')].some(d=>d.querySelector('[data-color-dialog]'))")
            }
            click(active,".theme-studio .settings-back");dom(active,".studio-tabs")
            click(active,".create-theme-actions>.button:nth-child(2)");dom(active,".theme-idea-stage")
            assertEquals("The theme journey must expose intention, generation and preview","3",evaluate(active,"document.querySelectorAll('.theme-journey>li').length"))
            assertTrue("The theme journey skipped its intention stage",boolean(active,"document.querySelector('.theme-journey>li:first-child').getAttribute('aria-current')==='step'&&!document.querySelector('.theme-refine-fields')&&!document.querySelector('.theme-generating-stage')"))
            run(active,"const text=document.getElementById('theme-intention');text.value='雨后森林';text.dispatchEvent(new Event('input',{bubbles:true}))")
            assertTrue("Entering an intention bypassed the cloud permission gate",boolean(active,"document.querySelector('.theme-editor-actions>.button.primary').disabled"))
            horizontalFit(active,"The compact theme intention form")
            assertTrue("The fixed theme action left the visible viewport",boolean(active,"(()=>{const r=document.querySelector('.theme-editor-actions>.button.primary').getBoundingClientRect();return r.top>=0&&r.bottom<=innerHeight+1})()"))
            active.onActivity {activity->assertFalse("The offline replay started model generation",MainActivity::class.java.getDeclaredField("themeBusy").apply {isAccessible=true}.getBoolean(activity))}
            evidence.put("themeJourneyAndOfflineGate",true);screenshot(active,"08-theme-intention",preview=true)
            click(active,".theme-studio .settings-back");dom(active,".studio-tabs");click(active,".topbar-back");dom(active,".home-dashboard")

            click(active,".home-state-list>button:first-child");dom(active,"[data-settings-page=input-method]")
            assertFalse("Input-method status unexpectedly restarted onboarding",boolean(active,"!!document.querySelector('.setup-flow')"))
            assertTrue("The status page omitted its real system actions",boolean(active,"document.querySelectorAll('[data-settings-page=input-method] .setting-field>.button').length===2"))
            assertTrue("Input-method status actions stacked instead of sitting side by side",boolean(active,"(()=>{const r=[...document.querySelectorAll('[data-settings-page=input-method] .setting-field>.button')].map(b=>b.getBoundingClientRect());return r.length===2&&Math.abs(r[0].top-r[1].top)<=1&&r[0].right<=r[1].left&&r[1].right<=innerWidth})()"))
            horizontalFit(active,"Input-method status");screenshot(active,"09-input-method-status")
            click(active,".settings-back");dom(active,"[data-settings-page=root]")
            row(active,"应用授权");dom(active,"[data-app-preference=aiApps]")
            waitFor("installed application rows are ready"){boolean(active,"document.querySelectorAll('[data-app-preference=aiApps] .app-picker-row').length>0")}
            val internalScroll=inspect(active,"(()=>{const list=document.querySelector('[data-app-preference=aiApps] .app-picker-list'),outer=document.querySelector('.settings-scroll'),before=outer.scrollTop;list.scrollTop=200;return {height:list.clientHeight,maxHeight:innerHeight*.55,overflow:getComputedStyle(list).overflowY,scroll:list.scrollTop,outerBefore:before,outerAfter:outer.scrollTop,contentHeight:list.scrollHeight}})()")
            assertEquals("auto",internalScroll.getString("overflow"))
            assertTrue("Application list is not bounded inside its component",internalScroll.getDouble("height")<=internalScroll.getDouble("maxHeight")+1)
            assertEquals(internalScroll.getDouble("outerBefore"),internalScroll.getDouble("outerAfter"),1.0)
            if(internalScroll.getDouble("contentHeight")>internalScroll.getDouble("height"))assertTrue("Long application list did not scroll internally",internalScroll.getDouble("scroll")>0)
            evidence.put("applicationListInternalScroll",internalScroll)
            val ownPackage=context.packageName
            run(active,"const query=document.querySelector('[data-app-preference=aiApps] .app-picker-search input');query.value=${JSONObject.quote(ownPackage)};query.dispatchEvent(new Event('input',{bubbles:true}))")
            val ownAuth="[data-app-preference=aiApps] .app-picker-choice input[type=checkbox][id$='-$ownPackage']"
            dom(active,ownAuth)
            run(active,"document.querySelector(${JSONObject.quote(ownAuth)}).closest('.app-picker-row').scrollIntoView({block:'center'})")
            waitFor("the real installed application name and local icon are rendered"){
                val apps=nativeSnapshot(active).getJSONArray("installedApps")
                val app=(0 until apps.length()).map {apps.getJSONObject(it)}.firstOrNull {it.optString("packageName")==ownPackage}
                if(app==null||app.optString("icon").isBlank())false else {
                    val name=JSONObject.quote(app.getString("label"));val icon=JSONObject.quote(app.getString("icon"))
                    boolean(active,"(()=>{const row=document.querySelector(${JSONObject.quote(ownAuth)}).closest('.app-picker-row'),image=row.querySelector('img');return row.querySelector('strong').textContent===$name&&!!image&&image.src===$icon&&image.complete&&image.naturalWidth>0&&image.src.startsWith('https://appassets.androidplatform.net/app-icons/')})()")
                }
            }
            assertFalse("Application grants restored a package-name textarea",boolean(active,"!!document.querySelector('[data-app-preference=aiApps] textarea')"))
            click(active,ownAuth)
            waitFor("only this application's explicit AI grant is saved"){prefs.text("aiApps").lineSequence().filter {it.isNotBlank()}.toList()==listOf(ownPackage)}
            val pickerPosition=inspect(active,"(()=>{const row=document.querySelector(${JSONObject.quote(ownAuth)}).closest('.app-picker-row'),choice=row.querySelector('.app-picker-choice'),scene=row.querySelector('.app-picker-scenario');return {top:document.querySelector('.settings-scroll').scrollTop,left:scene.getBoundingClientRect().left,expected:choice.getBoundingClientRect().left+parseFloat(getComputedStyle(choice).paddingLeft)}})()")
            assertTrue("The selected application's scene footer remains indented",kotlin.math.abs(pickerPosition.getDouble("left")-pickerPosition.getDouble("expected"))<=1)
            val pickerScrollTop=pickerPosition.getDouble("top")
            click(active,"[data-app-preference=aiApps] .app-picker-scenario [data-inline-select]");dom(active,"dialog[open] [role=option][data-option=proofread]")
            assertFalse("The custom scene picker contains a browser select",boolean(active,"!!document.querySelector('select')"))
            click(active,"dialog[open] [role=option][data-option=proofread]")
            waitFor("the selected application's independent scene is acknowledged"){JSONObject(prefs.text("aiScenarios","{}")).optString(ownPackage)=="proofread"}
            waitFor("closing the custom scene picker preserves the application-list scroll"){
                boolean(active,"![...document.querySelectorAll('dialog[open]')].some(d=>d.querySelector('[data-inline-select-dialog]'))&&Math.abs(document.querySelector('.settings-scroll').scrollTop-$pickerScrollTop)<=2")
            }
            horizontalFit(active,"Installed application authorization");screenshot(active,"10-app-authorization")
            click(active,".settings-back");dom(active,"[data-settings-page=root]");row(active,"隐私与通用");dom(active,"[data-app-preference=excludedApps]")
            run(active,"const query=document.querySelector('[data-app-preference=excludedApps] .app-picker-search input');query.value=${JSONObject.quote(ownPackage)};query.dispatchEvent(new Event('input',{bubbles:true}))")
            val ownExcluded="[data-app-preference=excludedApps] .app-picker-choice input[type=checkbox][id$='-$ownPackage']"
            dom(active,ownExcluded);click(active,ownExcluded)
            waitFor("the same real application picker saves this application's privacy exclusion"){prefs.text("excludedApps").lineSequence().filter {it.isNotBlank()}.toList()==listOf(ownPackage)}
            assertTrue("Privacy uses a different package-entry form",boolean(active,"!!document.querySelector('[data-app-preference=excludedApps] .app-picker-search')&&!document.querySelector('#pref-excludedApps')"))
            run(active,"document.querySelector(${JSONObject.quote(ownExcluded)}).closest('.app-picker-row').scrollIntoView({block:'center'})")
            horizontalFit(active,"Application privacy picker");screenshot(active,"11-app-privacy")
            click(active,".settings-back");dom(active,"[data-settings-page=root]");row(active,"应用授权");dom(active,ownAuth)
            waitFor("privacy exclusion remains visible beside the independently granted application"){
                boolean(active,"document.querySelector(${JSONObject.quote(ownAuth)}).closest('.app-picker-row').textContent.includes('已被隐私设置排除')")
            }
            click(active,".settings-back");dom(active,"[data-settings-page=root]");row(active,"个人词库与常用语");dom(active,".dictionary-manager")
            assertEquals("The personal dictionary action row lost import, export or add","3",evaluate(active,"document.querySelectorAll('.dictionary-tools>.button').length"))
            assertTrue("Dictionary actions overlap or wrap into stacked rows",boolean(active,"(()=>{const box=document.querySelector('.dictionary-tools').getBoundingClientRect(),buttons=[...document.querySelectorAll('.dictionary-tools>.button')];return buttons.every((el,i)=>{const r=el.getBoundingClientRect();return Math.abs(r.top-buttons[0].getBoundingClientRect().top)<1&&r.left>=box.left&&r.right<=box.right+1&&el.scrollWidth<=el.clientWidth+1&&(!i||r.left>=buttons[i-1].getBoundingClientRect().right+4)})})()"))
            run(active,"document.querySelector('.settings-scroll').scrollTop=0")
            assertTrue("The compact dictionary first screen clips its tools or search",boolean(active,"(()=>{const limit=document.querySelector('.bottom-nav')?.getBoundingClientRect().top??innerHeight;return [...document.querySelectorAll('.dictionary-tools>.button,.dictionary-search')].every(el=>{const r=el.getBoundingClientRect();return r.top>=0&&r.bottom<=limit+1})})()"))
            assertTrue("The dictionary restored browser validation bubbles",boolean(active,"document.getElementById('native-word-form').noValidate"))
            horizontalFit(active,"Personal dictionary management");screenshot(active,"12-personal-dictionary")
            click(active,"[data-settings-page=vocabulary]>.inline-actions>.button");dom(active,".bundle-actions")
            assertTrue("Local dictionary backup and restore actions should stay side by side",boolean(active,"(()=>{const buttons=[...document.querySelectorAll('.bundle-actions>.button')],a=buttons[0].getBoundingClientRect(),b=buttons[1].getBoundingClientRect();return Math.abs(a.top-b.top)<1&&a.right+4<=b.left&&buttons.every(el=>el.scrollWidth<=el.clientWidth+1)})()"))
            run(active,"document.querySelector('.bundle-actions').scrollIntoView({block:'center',behavior:'instant'})")
            assertTrue("Both backup actions must be visible above the navigation",boolean(active,"(()=>{const bottom=document.querySelector('.bottom-nav').getBoundingClientRect().top;return [...document.querySelectorAll('.bundle-actions>.button')].every(el=>{const r=el.getBoundingClientRect();return r.top>=0&&r.bottom<=bottom+1})})()"))
            horizontalFit(active,"Local dictionary backup actions");screenshot(active,"12a-local-dictionary-backup")
            click(active,".settings-back");dom(active,"[data-settings-page=root]");row(active,"大模型服务");dom(active,"#pref-model")
            assertTrue("Fresh model and service fields were prefilled",boolean(active,"document.getElementById('pref-model').value===''&&document.getElementById('pref-apiBase').value===''"))
            run(active,"const model=document.getElementById('pref-model');if(model.readOnly)throw Error('model remains read-only');model.value='vendor/demo-model:fast';model.dispatchEvent(new Event('input',{bubbles:true}));model.dispatchEvent(new Event('change',{bubbles:true}))")
            waitFor("a custom provider model ID persists through the real native preference bridge"){
                prefs.text("model")=="vendor/demo-model:fast"&&nativeSnapshot(active).getJSONObject("prefs").getString("model")=="vendor/demo-model:fast"
            }
            click(active,".settings-back");dom(active,"[data-settings-page=root]");row(active,"大模型服务");dom(active,"#pref-model")
            assertTrue("Leaving settings lost the custom model ID",boolean(active,"document.getElementById('pref-model').value==='vendor/demo-model:fast'"))
            assertFalse("Custom model configuration started a connection request",nativeSnapshot(active).getJSONObject("apiTest").getBoolean("busy"))
            assertFalse("Custom model configuration enabled cloud AI",prefs.flag("aiConsent"))
            horizontalFit(active,"Custom model configuration");screenshot(active,"13-custom-model-settings")
            click(active,".settings-back");dom(active,"[data-settings-page=root]");row(active,"功能演示");dom(active,".demo-catalog")
            assertEquals("The demo directory lost an agreed native or local preset entry","25",evaluate(active,"document.querySelectorAll('.demo-catalog [data-demo-entry]').length"))
            val keywordsBefore=prefs.text("aiKeywords");val customThemesBefore=prefs.text("customThemes","[]");val themeBefore=prefs.text("theme")
            click(active,"[data-demo-entry=domain_keywords]")
            click(active,"dialog[open] .modal-footer [data-demo-play]")
            dom(active,"dialog[open] [data-app-demo=domain_keywords]")
            waitFor("the local preset actually adopts and edits its isolated keyword field"){
                boolean(active,"document.querySelector('dialog[open] [data-app-demo-control=keywords]')?.value==='产品设计，Rime 输入方案，离线语音，专业术语'&&document.querySelector('dialog[open] [data-app-demo=domain_keywords]').getAttribute('aria-busy')==='false'")
            }
            assertEquals("The local keyword example changed the real saved keywords",keywordsBefore,prefs.text("aiKeywords"))
            horizontalFit(active,"Local keyword preset flow");screenshot(active,"14-keyword-local-preset")
            click(active,"dialog[open] .modal-footer .button.primary");click(active,"[data-demo-entry=theme_generate]")
            click(active,"dialog[open] .modal-footer [data-demo-play]")
            dom(active,"dialog[open] [data-app-demo=theme_generate]")
            waitFor("the local theme preset actually refines and applies only its own preview"){
                boolean(active,"!!document.querySelector('dialog[open] .app-demo-palette.is-applied')&&getComputedStyle(document.querySelector('dialog[open] .app-demo-palette')).getPropertyValue('--demo-accent').trim().toLowerCase()==='#426b88'&&document.querySelector('dialog[open] [data-app-demo=theme_generate]').getAttribute('aria-busy')==='false'")
            }
            assertEquals(customThemesBefore,prefs.text("customThemes","[]"));assertEquals(themeBefore,prefs.text("theme"))
            assertFalse("Local preset teaching enabled cloud AI",prefs.flag("aiConsent"))
            horizontalFit(active,"Local theme preset flow");screenshot(active,"15-theme-local-preset")
            click(active,"dialog[open] .modal-footer .button.primary")
            evidence.put("inputMethodStatusIsIndependent",true).put("installedAppNameAndLocalIcon",true).put("appPickersPreserveIndependentConsent",true).put("personalDictionaryLayoutOnly",true).put("customModelPersistsViaNativeSnapshot",true)
                .put("localPresetTeachingPreservesRealKeywordsAndThemes",true)
            evidence.put("touchClearedHover",true).put("nativePreviewPages",JSONArray(listOf("size","bottom","keys","feedback","textures","colors")))
                .put("complete",true).put("scope","phone Vue/navigation/native-preview, native preset playback and independent external-profile settings; no transport, real AI generation, model recognition, external hardware or frame-rate claim")
            writeEvidence()
            instrumentation.sendStatus(2,Bundle().apply {putString("stream","DEVICE_UI_REPLAY_JSON ${evidence.toString()}\n")})
        }finally {
            scenario?.close()
            instrumentation.runOnMainSync {val edit=prefs.raw.edit();before.forEach {(key,value)->put(edit,key,value)};check(edit.commit())}
        }
    }
}

package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import android.webkit.WebView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.SecretStore
import me.djyx.modularime.settings.MainActivity
import me.djyx.modularime.settings.ThemeGenerationClient
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Actual local Vue, bridge, settings Activity and selected native IME. The one theme response
 * is an explicit HTTPS fixture, never an external model result or a production fallback. */
@RunWith(AndroidJUnit4::class)
class AssistantWorkspaceReplayTest {
    private val i get()=InstrumentationRegistry.getInstrumentation()
    private fun views(view:View):Sequence<View> = sequence {yield(view);if(view is ViewGroup)for(n in 0 until view.childCount)yieldAll(views(view.getChildAt(n)))}
    private fun js(s:ActivityScenario<MainActivity>,expression:String):String {
        val value=AtomicReference<String>();val ready=CountDownLatch(1)
        s.onActivity {a->val web=views(a.window.decorView).filterIsInstance<WebView>().single();assertEquals("https://appassets.androidplatform.net/assets/settings/index.html",web.url?.substringBefore('#'));web.evaluateJavascript(expression){value.set(it);ready.countDown()}}
        assertTrue("Actual settings renderer stopped",ready.await(10,TimeUnit.SECONDS));return value.get()
    }
    private fun yes(s:ActivityScenario<MainActivity>,expression:String)=js(s,"Boolean(($expression))")=="true"
    private fun waitFor(label:String,condition:()->Boolean){val end=SystemClock.uptimeMillis()+20000;while(SystemClock.uptimeMillis()<end){if(condition())return;SystemClock.sleep(80)};fail("Timed out: $label")}
    private fun click(s:ActivityScenario<MainActivity>,selector:String){assertEquals("true",js(s,"(()=>{const el=document.querySelector(${JSONObject.quote(selector)});if(!el||el.disabled)return false;el.click();return true})()"))}
    private fun tap(s:ActivityScenario<MainActivity>,selector:String){
        js(s,"document.querySelector(${JSONObject.quote(selector)}).scrollIntoView({block:'center'})");SystemClock.sleep(200)
        val rect=JSONObject(JSONTokener(js(s,"JSON.stringify((()=>{const r=document.querySelector(${JSONObject.quote(selector)}).getBoundingClientRect();return {x:r.left+r.width/2,y:r.top+r.height/2,w:innerWidth}})())")).nextValue() as String)
        var x=0f;var y=0f;s.onActivity {a->val web=views(a.window.decorView).filterIsInstance<WebView>().single();val at=IntArray(2);web.getLocationOnScreen(at);val scale=web.width/rect.getDouble("w");x=(at[0]+rect.getDouble("x")*scale).toFloat();y=(at[1]+rect.getDouble("y")*scale).toFloat()}
        val start=SystemClock.uptimeMillis();for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){val event=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,x,y,0);try{i.sendPointerSync(event)}finally{event.recycle()}}
    }
    private fun route(s:ActivityScenario<MainActivity>,page:String){js(s,"location.hash=${JSONObject.quote("#/settings/$page")}");waitFor("settings $page"){yes(s,"!!document.querySelector('[data-settings-page=$page]')&&!document.querySelector('.page-forward-leave-active,.page-back-leave-active')")}}
    private fun ime(s:ActivityScenario<MainActivity>):Boolean {var value=false;s.onActivity {value=ViewCompat.getRootWindowInsets(it.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime())==true};return value}
    private fun sheetAboveActualKeyboard(s:ActivityScenario<MainActivity>):Boolean {
        if(android.os.Build.VERSION.SDK_INT<29)return false
        val metrics=JSONObject(JSONTokener(js(s,"JSON.stringify((()=>{const d=document.querySelector('dialog[open].modal-sheet');if(!d)return {};const r=d.getBoundingClientRect(),t=d.querySelector('textarea').getBoundingClientRect(),f=d.querySelector('.modal-footer').getBoundingClientRect();return {width:innerWidth,innerHeight,visualHeight:visualViewport?.height,visualTop:visualViewport?.offsetTop??0,bottom:r.bottom,textareaTop:t.top,textareaBottom:t.bottom,footerBottom:f.bottom}})())")).nextValue() as String)
        if(!metrics.has("bottom"))return false
        var okay=false
        s.onActivity {a->
            val web=views(a.window.decorView).filterIsInstance<WebView>().single();val at=IntArray(2);web.getLocationOnScreen(at)
            val keyboard=android.view.inspector.WindowInspector.getGlobalWindowViews().asSequence().flatMap {views(it)}
                .filterIsInstance<me.djyx.modularime.ui.KeyboardRoot>().firstOrNull {it.isShown&&it.isAttachedToWindow}
            val keyAt=IntArray(2);keyboard?.getLocationOnScreen(keyAt)
            // The root starts at the transparent preedit overlay. The solid boundary
            // is also what InputMethodService exposes to Android's content insets.
            val solidTop=if(keyboard==null)-1 else keyAt[1]+keyboard.solidTop
            metrics.put("webTopPx",at[1]).put("webHeightPx",web.height).put("keyboardSolidTopPx",solidTop)
            val scale=web.width/metrics.getDouble("width")
            okay=keyboard!=null&&at[1]+(metrics.getDouble("bottom")-metrics.getDouble("visualTop"))*scale<=solidTop+2
            File(a.filesDir,"assistant-workspace").mkdirs()
            File(a.filesDir,"assistant-workspace/landscape-viewport.json").writeText(metrics.toString(2))
        }
        return okay
    }
    private fun snap(s:ActivityScenario<MainActivity>,name:String){
        val ready=CountDownLatch(1);s.onActivity {a->val web=views(a.window.decorView).filterIsInstance<WebView>().single();web.postVisualStateCallback(SystemClock.uptimeMillis(),object:WebView.VisualStateCallback(){override fun onComplete(id:Long){web.postOnAnimation {web.postOnAnimation {ready.countDown()}}}})}
        assertTrue(ready.await(10,TimeUnit.SECONDS));i.waitForIdleSync();SystemClock.sleep(200)
        val image=i.uiAutomation.takeScreenshot()?:error("No screenshot")
        val folder=File(i.targetContext.filesDir,"assistant-workspace").apply{mkdirs()};File(folder,"$name.png").outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle()
    }
    private fun restore(edit:SharedPreferences.Editor,key:String,value:Any?){when(value){null->edit.remove(key);is String->edit.putString(key,value);is Boolean->edit.putBoolean(key,value);is Int->edit.putInt(key,value);is Long->edit.putLong(key,value);is Float->edit.putFloat(key,value);is Set<*>->edit.putStringSet(key,value.filterIsInstance<String>().toSet());else->error("Unexpected preference")}}
    @androidx.test.filters.SdkSuppress(minSdkVersion=29)
    @Test fun settingsSheetsBackChainAndThemeGenerationKeepTheRealKeyboard(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("assistantReplay")=="true")
        val context=i.targetContext;val prefs=AppPrefs(context)
        assertTrue(Settings.Secure.getString(context.contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("${context.packageName}/")==true)
        val fixture=mapOf<String,Any>("onboardingVersion" to 2,"animations" to false,"theme" to "porcelain","colorMode" to "light","texture" to "material","backgroundEnabled" to false,"private" to false,"excludedApps" to "","aiConsent" to true,"speechBackend" to "local","cloudSpeechBinding" to "","aiApps" to context.packageName,"apiBase" to "https://theme.example.test/v1","model" to "offline-fixture","aiInputMode" to false,"aiInline" to false,"aiProofread" to false,"aiWake" to false,"aiPolishScenes" to me.djyx.modularime.data.AssistantPreferences.texts.getValue("aiPolishScenes"),"aiReplyProfiles" to me.djyx.modularime.data.AssistantPreferences.texts.getValue("aiReplyProfiles"))
        val keys=fixture.keys+setOf("settingsAppearancePreview","settingsAppearancePinned","settingsHardwarePreview","settingsThemePreview","settingsPreviewWidthPx","settingsPreviewHeightPx","keyWidthPercent","keyHeightPercent")
        val old=keys.associateWith {prefs.raw.all[it]};val release=CountDownLatch(1);val request=AtomicReference<JSONObject>()
        val secretPrefs="assistant-replay-${UUID.randomUUID()}"
        val isolated=object:ContextWrapper(context){override fun getSharedPreferences(name:String,mode:Int)=super.getSharedPreferences("$secretPrefs-$name",mode)}
        val secret=SecretStore(isolated);secret.put("apiKey","offline-fixture-nonusable")
        val http=OkHttpClient.Builder().addInterceptor {chain->
            assertEquals("theme.example.test",chain.request().url.host);val body=okio.Buffer();chain.request().body!!.writeTo(body);request.set(JSONObject(body.readUtf8()))
            check(release.await(20,TimeUnit.SECONDS))
            val palette=JSONObject().put("name","晴空").put("dark",false).put("colors",JSONObject("{\"canvas\":\"#EFF1F5\",\"candidate\":\"#E8EAF0\",\"label\":\"#243247\",\"muted\":\"#5D6C80\",\"accent\":\"#315B92\",\"accent2\":\"#5379AA\",\"fill\":\"#FFFFFF\",\"border\":\"#CDD4DF\"}"))
            val response=JSONObject().put("choices",org.json.JSONArray().put(JSONObject().put("finish_reason","stop").put("message",JSONObject().put("content",palette.toString()))))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("Fixture").body(response.toString().toResponseBody()).build()
        }.build()
        var scenario:ActivityScenario<MainActivity>?=null
        try {
            i.runOnMainSync {val edit=prefs.raw.edit();fixture.forEach {(key,value)->restore(edit,key,value)};check(edit.commit())}
            val s=ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));scenario=s
            s.onActivity {a->a.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)}
            waitFor("actual settings assets"){var ready=false;s.onActivity {a->ready=views(a.window.decorView).filterIsInstance<WebView>().singleOrNull()?.url?.substringBefore('#')=="https://appassets.androidplatform.net/assets/settings/index.html"};ready}
            waitFor("initial native Vue route is mounted"){yes(s,"!!document.querySelector('.home-dashboard')&&!document.querySelector('.prototype-label,.native-connect,.is-onboarding')")}
            route(s,"spelling");s.onActivity {it.onBackPressedDispatcher.onBackPressed()};waitFor("system back to AI directory"){yes(s,"!!document.querySelector('[data-settings-page=ai]')")}
            route(s,"write");assertFalse(yes(s,"document.querySelector('[name=aiWriteVariants]')!==null"));s.onActivity {it.onBackPressedDispatcher.onBackPressed()};waitFor("system back to assistant directory"){yes(s,"!!document.querySelector('[data-settings-page=assistant]')")}
            route(s,"reply");tap(s,"button[aria-label='编辑回复要求']");waitFor("accent editing sheet and actual keyboard"){yes(s,"!!document.querySelector('dialog[open].modal-sheet textarea')")&&ime(s)}
            assertTrue(yes(s,"(()=>{const d=document.querySelector('dialog[open]'),t=d.querySelector('textarea'),r=d.getBoundingClientRect();return r.top>=-1&&r.bottom<=innerHeight+1&&t.getBoundingClientRect().height<=parseFloat(getComputedStyle(t).lineHeight)*5+26})()"))
            snap(s,"01-reply-edit-sheet")
            js(s,"(()=>{const el=document.querySelector('dialog[open] textarea');el.value='高情商、有礼貌且简洁';el.dispatchEvent(new Event('input',{bubbles:true}));document.querySelector('dialog[open] .modal-footer .primary').click()})()")
            waitFor("reply setting saved"){prefs.text("aiReplyProfiles").contains("高情商、有礼貌且简洁")}
            route(s,"proofread");snap(s,"02-polish-scenes")
            val scenesBefore=prefs.text("aiPolishScenes")
            tap(s,".assistant-section-title button")
            waitFor("new scene starts at the name step"){yes(s,"!!document.querySelector('[data-polish-wizard][data-step=name] input')")&&ime(s)}
            assertEquals(scenesBefore,prefs.text("aiPolishScenes"))
            js(s,"(()=>{const e=document.querySelector('[data-polish-wizard] input');e.value='礼貌邀请';e.dispatchEvent(new Event('input',{bubbles:true}))})()")
            waitFor("valid name rendered with an enabled next action"){yes(s,"document.querySelector('[data-polish-wizard] input').value==='礼貌邀请'&&!document.querySelector('dialog[open] .modal-footer .primary').disabled")}
            snap(s,"06-scene-name")
            click(s,"dialog[open] .modal-footer .primary")
            waitFor("next step asks for a prompt without prematurely saving"){yes(s,"!!document.querySelector('[data-polish-wizard][data-step=instruction] textarea')")}
            assertEquals(scenesBefore,prefs.text("aiPolishScenes"))
            js(s,"(()=>{const e=document.querySelector('[data-polish-wizard] textarea');e.value='保留原意，表达自然、礼貌、有分寸';e.dispatchEvent(new Event('input',{bubbles:true}))})()")
            waitFor("prompt rendered with an enabled save action"){yes(s,"document.querySelector('[data-polish-wizard] textarea').value==='保留原意，表达自然、礼貌、有分寸'&&!document.querySelector('dialog[open] .modal-footer .primary').disabled&&document.querySelector('[data-polish-wizard] .assistant-editor-count').textContent.trim().startsWith('16')")}
            snap(s,"07-scene-prompt")
            click(s,"dialog[open] .modal-footer .primary")
            waitFor("complete new scene persisted exactly once"){prefs.text("aiPolishScenes").contains("礼貌邀请")&&yes(s,"!document.querySelector('[data-polish-wizard]')||!document.querySelector('[data-polish-wizard]').closest('dialog').open")}
            assertEquals(4,org.json.JSONArray(prefs.text("aiPolishScenes")).length())
            assertEquals("保留原意，表达自然、礼貌、有分寸",org.json.JSONArray(prefs.text("aiPolishScenes")).getJSONObject(3).getString("instruction"))
            js(s,"location.hash='#/appearance'");waitFor("appearance IME"){yes(s,"!!document.querySelector('.native-appearance')")&&ime(s)}
            s.onActivity {a->MainActivity::class.java.getDeclaredField("themeClient").apply{isAccessible=true}.let {field->(field.get(a) as ThemeGenerationClient).close();field.set(a,ThemeGenerationClient(http){Handler(Looper.getMainLooper()).post(it)})};MainActivity::class.java.getDeclaredField("secrets").apply{isAccessible=true}.set(a,secret)}
            click(s,".studio-tabs button:nth-child(2)");waitFor("color controls"){yes(s,"!!document.querySelector('.create-theme-actions')")};click(s,".create-theme-actions button:nth-child(2)");waitFor("theme idea"){yes(s,"!!document.querySelector('#theme-intention')")}
            js(s,"(()=>{const el=document.querySelector('#theme-intention');el.focus();el.value='晴空与白云';el.dispatchEvent(new Event('input',{bubbles:true}))})()")
            waitFor("theme idea keyboard"){ime(s)};click(s,".theme-stage-actions .primary")
            waitFor("real intercepted theme request"){request.get()!=null&&yes(s,"!!document.querySelector('.theme-generating-stage')")};SystemClock.sleep(600)
            assertTrue("IME disappeared when idea field was removed",ime(s));snap(s,"03-theme-generating")
            val prompt=request.get().getJSONArray("messages").getJSONObject(0).getString("content");for(role in listOf("canvas","candidate","fill","label","muted","accent","accent2","border"))assertTrue(prompt.contains(role))
            assertTrue(prompt.contains("四排")&&prompt.contains("键帽"));release.countDown()
            waitFor("theme result and native preview"){yes(s,"!!document.querySelector('.theme-result-card')")&&prefs.text("settingsThemePreview").isNotEmpty()&&ime(s)}
            snap(s,"04-theme-result")
            click(s,".studio-subpage-heading .settings-back");click(s,".studio-tabs button:nth-child(4)")
            waitFor("extended size controls"){yes(s,"[...document.querySelectorAll('input[type=range]')].filter(el=>el.min==='50'&&el.max==='200').length===2")}
            s.onActivity {it.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE}
            waitFor("landscape Activity"){var wide=false;s.onActivity {wide=it.resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE};wide}
            route(s,"reply");tap(s,"button[aria-label='编辑回复要求']");waitFor("landscape editor sheet"){yes(s,"!!document.querySelector('dialog[open].modal-sheet textarea')")&&ime(s)}
            waitFor("landscape sheet above the actual native keyboard"){sheetAboveActualKeyboard(s)}
            assertTrue("Landscape sheet or its controls were clipped",yes(s,"(()=>{const d=document.querySelector('dialog[open]'),r=d.getBoundingClientRect(),h=d.querySelector('.modal-header').getBoundingClientRect(),f=d.querySelector('.modal-footer').getBoundingClientRect(),t=d.querySelector('textarea').getBoundingClientRect();return r.top>=-1&&r.bottom<=innerHeight+1&&h.top>=r.top&&f.bottom<=r.bottom&&t.top>=h.bottom-1&&t.bottom<=f.top+1&&t.height>=28})()"));snap(s,"05-landscape-edit-sheet")
            File(context.filesDir,"assistant-workspace/summary.json").writeText(JSONObject().put("complete",true).put("themeTransport","explicit-offline-HTTPS-fixture").put("realNativeIme",true).put("systemBack",true).put("portraitLandscapeSheets",true).toString(2))
        }catch(error:Throwable){scenario?.let {runCatching {snap(it,"failed-step")}};throw error}finally {
            release.countDown();scenario?.onActivity {it.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT};scenario?.close()
            http.dispatcher.executorService.shutdown();http.connectionPool.evictAll();secret.remove("apiKey");context.deleteSharedPreferences("$secretPrefs-encrypted")
            i.runOnMainSync {val edit=prefs.raw.edit();old.forEach {(key,value)->restore(edit,key,value)};check(edit.commit())}
        }
    }
}

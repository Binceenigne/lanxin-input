package me.djyx.modularime

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.SecretStore
import me.djyx.modularime.settings.BetaEnrollment
import me.djyx.modularime.settings.MainActivity
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Real compiled settings and native bridge. No replacement UI or microphone input. */
@RunWith(AndroidJUnit4::class)
class SpeechApiUiTest {
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private fun views(view:View):List<View> = listOf(view)+(if(view is ViewGroup)(0 until view.childCount).flatMap {views(view.getChildAt(it))}else emptyList())
    private fun js(scenario:ActivityScenario<MainActivity>,expression:String):String {
        val done=CountDownLatch(1);val value=AtomicReference<String>()
        scenario.onActivity {activity->views(activity.window.decorView).filterIsInstance<WebView>().single().evaluateJavascript(expression){value.set(it);done.countDown()}}
        assertTrue("Real settings renderer did not respond",done.await(8,TimeUnit.SECONDS));return value.get()
    }
    private fun waitFor(label:String,timeout:Long=10000,condition:()->Boolean){val until=SystemClock.uptimeMillis()+timeout;while(SystemClock.uptimeMillis()<until){if(condition())return;SystemClock.sleep(50)};fail(label)}
    private fun dom(s:ActivityScenario<MainActivity>,selector:String)=waitFor("Missing actual settings control: $selector"){js(s,"!!document.querySelector(${org.json.JSONObject.quote(selector)})")=="true"}
    private fun click(s:ActivityScenario<MainActivity>,selector:String){dom(s,selector);js(s,"document.querySelector(${org.json.JSONObject.quote(selector)}).click();true")}
    private fun route(s:ActivityScenario<MainActivity>,page:String){js(s,"location.hash='#/settings/$page';true");dom(s,"[data-settings-page='$page']")}
    @Test fun bothEntrancesReachOneIndependentFormAndBetaCodeCanBindFromTheServiceKey(){
        val live=InstrumentationRegistry.getArguments().getString("betaProviderReplay")=="true"
        val context=inst.targetContext;val prefs=AppPrefs(context);val secrets=SecretStore(context)
        val before=prefs.raw.all.toMap();val originalMain=secrets.get("apiKey");val originalVoice=secrets.get("speechApiKey")
        try{
            inst.runOnMainSync {prefs.raw.edit().putInt("onboardingVersion",2).putBoolean("animations",false).putBoolean("aiConsent",false)
                .putBoolean("speechIndependentApi",false).putString("speechApiBase","").putString("speechApiModel","").putString("speechApiBinding","")
                .putString("apiBase","").putString("model","").putBoolean("private",false).putString("excludedApps","").apply()}
            ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).use {s->
                route(s,"speech");dom(s,"#pref-speechIndependentApi")
                assertEquals("false",js(s,"[...document.querySelectorAll('button')].some(b=>b.textContent.includes('配置语音独立 API'))"))
                click(s,"#pref-speechIndependentApi")
                waitFor("Independent switch was not saved"){prefs.flag("speechIndependentApi")}
                js(s,"[...document.querySelectorAll('button.setting-row')].find(b=>b.textContent.includes('配置语音独立 API')).click();true")
                dom(s,"#speech-api-base");assertEquals("true",js(s,"document.getElementById('speech-api-base').value===''&&document.getElementById('speech-api-key').value===''&&document.getElementById('speech-api-model').value===''"))
                assertEquals("true",js(s,"document.documentElement.scrollWidth<=innerWidth+1"))
                click(s,"[data-settings-page='speech-api'] .settings-back");dom(s,"[data-settings-page='speech']")
                route(s,"service");dom(s,"#api-key")
                js(s,"[...document.querySelectorAll('button.setting-row')].find(b=>b.textContent.includes('配置语音独立 API')).click();true")
                dom(s,"#speech-api-base");click(s,"[data-settings-page='speech-api'] .settings-back");dom(s,"#api-key")
                val beta=BetaEnrollment.load(context);assumeTrue("Private enrollment asset is optional",beta!=null)
                js(s,"(()=>{const input=document.getElementById('api-key');input.value='ddjjyyxx';input.dispatchEvent(new Event('input',{bubbles:true}));return true})()")
                waitFor("Service Key beta enrollment did not fill safe metadata"){
                    js(s,"document.getElementById('api-key').value===''&&document.getElementById('main-api-model').value===${org.json.JSONObject.quote(beta!!.model)}")=="true"
                }
                assertFalse("Entering a beta code granted global network consent",prefs.flag("aiConsent"))
                if(live){
                    js(s,"[...document.querySelectorAll('button')].find(b=>b.textContent.includes('保存并测试连接')).click();true")
                    waitFor("Private Chat and zero-audio voice binding did not complete",60000){prefs.text("speechBackend")=="bailian"&&prefs.text("speechApiBinding").isNotBlank()&&prefs.text("model")==beta!!.model}
                    assertTrue(prefs.flag("speechIndependentApi"));assertTrue(secrets.get("speechApiKey").isNotBlank())
                    assertTrue("The two enrolled credentials differ",secrets.get("apiKey")==secrets.get("speechApiKey"));assertFalse(prefs.flag("aiConsent"))
                    assertEquals("true",js(s,"document.getElementById('api-key').value===''"))
                }
                val folder=java.io.File(context.filesDir,"appearance-voice").apply {mkdirs()}
                inst.uiAutomation.takeScreenshot()?.let {bitmap->java.io.File(folder,"service.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            }
        }finally{
            secrets.put("apiKey",originalMain);secrets.put("speechApiKey",originalVoice)
            inst.runOnMainSync {val edit=prefs.raw.edit().clear();before.forEach {(key,value)->when(value){is String->edit.putString(key,value);is Boolean->edit.putBoolean(key,value);is Int->edit.putInt(key,value);is Long->edit.putLong(key,value);is Float->edit.putFloat(key,value)}};edit.commit()}
        }
    }
}

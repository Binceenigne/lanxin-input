package me.djyx.modularime

import android.content.Intent
import android.text.InputType
import android.view.inputmethod.InputMethodManager
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.settings.MainActivity
import me.djyx.modularime.settings.ResourcePreparation
import me.djyx.modularime.speech.SpeechModel
import me.djyx.modularime.ui.KeyboardRoot
import me.djyx.modularime.ui.KeyView
import me.djyx.modularime.core.EngineFrame
import me.djyx.modularime.core.CandidateSnapshot
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Real framework InputConnection, not the direct connection used by the tutorial fixture. */
@RunWith(AndroidJUnit4::class)
class AppEditorConnectionTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun descendants(view:View):Sequence<View> = sequence {
        yield(view)
        if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(descendants(view.getChildAt(i)))
    }
    private fun keyboard():KeyboardRoot?=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::descendants)
        .filterIsInstance<KeyboardRoot>().singleOrNull {it.isShown&&it.isAttachedToWindow&&it.context is ModularImeService}
    private fun evaluate(scenario:ActivityScenario<MainActivity>,script:String):String {
        val done=CountDownLatch(1);val value=AtomicReference<String>()
        scenario.onActivity {activity->descendants(activity.window.decorView).filterIsInstance<WebView>().single().evaluateJavascript(script){value.set(it);done.countDown()}}
        assertTrue("The real WebView stopped responding",done.await(8,TimeUnit.SECONDS));return value.get()
    }
    private fun <T> field(ime:ModularImeService,name:String):T {
        @Suppress("UNCHECKED_CAST")
        return ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.get(ime) as T
    }
    private fun waitFor(label:String,test:()->Boolean){val end=SystemClock.uptimeMillis()+30000;while(SystemClock.uptimeMillis()<end){var ready=false;instrumentation.runOnMainSync {ready=test()};if(ready)return;SystemClock.sleep(20)};fail(label)}
    private val dispatchTimes=mutableListOf<Double>()
    private fun key(id:String){
        instrumentation.runOnMainSync {
            val root=keyboard()!!;val target=descendants(root).filterIsInstance<KeyView>().first {it.spec.action==id&&it.isShown}
            val start=SystemClock.elapsedRealtimeNanos();val down=SystemClock.uptimeMillis()
            for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,target.width/2f,target.height/2f,0)
                try{target.dispatchTouchEvent(event)}finally{event.recycle()}
            }
            dispatchTimes.add((SystemClock.elapsedRealtimeNanos()-start)/1_000_000.0)
        }
        SystemClock.sleep(12)
    }
    private fun settled(){waitFor("Actual Rime did not drain its ordered input queue"){val ime=keyboard()!!.context as ModularImeService;field<Int>(ime,"nativePending")==0&&field<Boolean>(ime,"engineAvailable")}}
    private fun appearanceControlsKeepTheTextEditor(scenario:ActivityScenario<MainActivity>){
        val deadline=SystemClock.uptimeMillis()+10000
        while(SystemClock.uptimeMillis()<deadline&&evaluate(scenario,"!!document.querySelector('.texture-choice')")!="true")SystemClock.sleep(30)
        for(index in listOf(1,0)){
            val bounds=JSONObject(evaluate(scenario,"(()=>{const r=document.querySelectorAll('.texture-choice')[$index].getBoundingClientRect();return {x:r.left+r.width/2,y:r.top+r.height/2,width:innerWidth}})()"))
            var x=0f;var y=0f
            scenario.onActivity {activity->val web=descendants(activity.window.decorView).filterIsInstance<WebView>().single();val at=IntArray(2);web.getLocationOnScreen(at);val scale=web.width/bounds.getDouble("width");x=(at[0]+bounds.getDouble("x")*scale).toFloat();y=(at[1]+bounds.getDouble("y")*scale).toFloat()}
            val down=SystemClock.uptimeMillis()
            for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0)
                try{instrumentation.sendPointerSync(event)}finally{event.recycle()}
            }
            // Exercise the exact non-editing WebView handoff seen on vivo, also on AOSP
            // versions which do not themselves restart input after a texture-button tap.
            scenario.onActivity {activity->val web=descendants(activity.window.decorView).filterIsInstance<WebView>().single();web.requestFocus();activity.getSystemService(InputMethodManager::class.java).restartInput(web)}
            waitFor("An appearance control left the IME attached to TYPE_NULL"){
                val root=keyboard()?:return@waitFor false;val ime=root.context as ModularImeService
                val info=ime.currentInputEditorInfo
                info?.privateImeOptions=="lanxin.settings.preview"&&info.inputType and InputType.TYPE_MASK_CLASS==InputType.TYPE_CLASS_TEXT
            }
            waitFor("A ready voice button stayed gray after non-editing WebView focus"){
                val root=keyboard()?:return@waitFor false
                if(!ResourcePreparation.speech&&!SpeechModel.ready)return@waitFor true
                descendants(root).filterIsInstance<KeyView>().any {it.spec.action=="voice"&&it.isShown&&it.isEnabled}
            }
        }
        instrumentation.sendStatus(2,Bundle().apply {putString("stream","APPEARANCE_TYPE_NULL_HANDOFF restored=2\n")})
    }
    private fun typeChooseAndDelete(){
        settled()
        val spelling="jintiantianqihenhaowoxianghepengyouyiqiqugongyuansanburanhouzaichiyidunwancan"
        for(letter in spelling)key(letter.toString())
        settled()
        var chosen=0
        while(chosen<32){
            var remaining=false
            instrumentation.runOnMainSync {
                val root=keyboard()!!;val ime=root.context as ModularImeService;val frame=field<EngineFrame>(ime,"frame")
                remaining=frame.raw.isNotEmpty()
                if(remaining){
                    assertTrue("Real Rime supplied no selectable candidate",frame.candidates.isNotEmpty())
                    val snapshot=field<CandidateSnapshot?>(ime,"candidateSnapshot")!!
                    root.action("candidate:${snapshot.version}:${frame.candidates.first().index}")
                    assertNull("A committed candidate retained its old touch binding",field<CandidateSnapshot?>(ime,"candidateSnapshot"))
                }
            }
            if(!remaining)break
            chosen++;settled()
        }
        assertTrue("Rime did not finish the synthetic long spelling",chosen in 1..31)
        repeat(12){key("backspace")}
        settled()
    }
    private fun scrollLoadsRealAdditionalCandidates(){
        settled();for(letter in "shi")key(letter.toString());settled()
        var before=0
        waitFor("The short pinyin did not provide a real next candidate page"){
            val ime=keyboard()!!.context as ModularImeService;val frame=field<EngineFrame>(ime,"frame")
            before=frame.candidates.count {it.source==me.djyx.modularime.core.CandidateSource.NATIVE}
            frame.hasNext&&before>0
        }
        waitFor("The actual horizontal candidate row was not laid out"){
            descendants(keyboard()!!).filterIsInstance<android.widget.HorizontalScrollView>().any {it.isShown&&it.childCount>0&&it.getChildAt(0).width>it.width}
        }
        instrumentation.runOnMainSync {
            val scroll=descendants(keyboard()!!).filterIsInstance<android.widget.HorizontalScrollView>().single {it.isShown}
            scroll.scrollTo(scroll.getChildAt(0).width,0)
        }
        var after=0
        waitFor("Horizontal scrolling stopped at the original Rime page"){
            val ime=keyboard()!!.context as ModularImeService;val candidates=field<EngineFrame>(ime,"frame").candidates.filter {it.source==me.djyx.modularime.core.CandidateSource.NATIVE}
            after=candidates.size;assertEquals(candidates.size,candidates.map {it.index}.distinct().size)
            after>before
        }
        instrumentation.runOnMainSync {
            val scroll=descendants(keyboard()!!).filterIsInstance<android.widget.HorizontalScrollView>().single {it.isShown}
            assertTrue("Appending candidates reset the horizontal scroll",scroll.scrollX>0)
        }
        instrumentation.sendStatus(2,Bundle().apply {putString("stream","HORIZONTAL_CANDIDATES before=$before after=$after\n")})
        key("enter");settled();repeat(3){key("backspace")};settled()
    }

    @Test fun toolbarCustomizationUpdatesActualBottomBarWithoutClosingEditor(){
        assumeTrue("Run the own-app editor replay explicitly",InstrumentationRegistry.getArguments().getString("appEditorReplay")=="true")
        val context=instrumentation.targetContext;val prefs=AppPrefs(context)
        val keys=setOf("onboardingVersion","aiConsent","learning","mode","bottomMode","bottomActions","spaceTouchpad","toolbar")
        val saved=prefs.raw.all.filterKeys {it in keys};val missing=keys-saved.keys
        var scenario:ActivityScenario<MainActivity>?=null
        try {
            instrumentation.runOnMainSync {prefs.raw.edit().putInt("onboardingVersion",2).putBoolean("aiConsent",false).putBoolean("learning",false)
                .putBoolean("spaceTouchpad",false).putString("mode","ZH26").putString("bottomMode","system").putString("bottomActions","ime,hide")
                .putString("toolbar","menu,clipboard,emoji,edit,voice,hide").commit()}
            scenario=ActivityScenario.launch(Intent(context,MainActivity::class.java).putExtra("page","appearance").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitFor("Appearance keyboard ready"){keyboard()!=null}
            instrumentation.runOnMainSync {keyboard()!!.action("toolbar")}
            waitFor("Toolbar editor ready"){keyboard()?.panel=="toolbar"}
            fun click(prefix:String){instrumentation.runOnMainSync {descendants(keyboard()!!).first {it.contentDescription?.startsWith(prefix)==true}.performClick()}}
            click("底部工具栏");SystemClock.sleep(250)
            waitFor("Bottom tab survived preference publication"){keyboard()?.panel=="toolbar"&&prefs.text("bottomMode")=="accessory"}
            click("剪贴板，长按");SystemClock.sleep(250)
            waitFor("Added bottom tool survived preference publication"){keyboard()?.panel=="toolbar"&&prefs.text("bottomActions")=="ime,hide,clipboard"}
            click("剪贴板，已添加");SystemClock.sleep(250)
            instrumentation.runOnMainSync {
                val root=keyboard()!!;assertEquals("toolbar",root.panel)
                assertEquals(2,descendants(root.getChildAt(3)).filterIsInstance<KeyView>().count {it.spec.action=="clipboard"})
                assertTrue("clipboard" in prefs.toolbarItems())
            }
            val bitmap=instrumentation.uiAutomation.takeScreenshot()
            java.io.File(context.filesDir,"toolbar-bottom-proof.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        }finally {
            scenario?.close()
            instrumentation.runOnMainSync {val edit=prefs.raw.edit();missing.forEach(edit::remove);saved.forEach{(key,value)->when(value){is String->edit.putString(key,value);is Boolean->edit.putBoolean(key,value);is Int->edit.putInt(key,value)}};edit.commit()}
        }
    }
    @Test fun appearancePreviewReadsNeverWaitForTheSameUiLooper(){
        assumeTrue("Run the real own-app editor replay explicitly",InstrumentationRegistry.getArguments().getString("appEditorReplay")=="true")
        val context=instrumentation.targetContext;val prefs=AppPrefs(context)
        val saved=prefs.raw.all.filterKeys {it in setOf("onboardingVersion","aiConsent","learning","mode","texture")}
        val missing=setOf("onboardingVersion","aiConsent","learning","mode","texture")-saved.keys
        var scenario:ActivityScenario<MainActivity>?=null
        try {
            instrumentation.runOnMainSync {prefs.raw.edit().putInt("onboardingVersion",2).putBoolean("aiConsent",false).putBoolean("learning",false).putString("mode","ZH26").commit()}
            scenario=ActivityScenario.launch(Intent(context,MainActivity::class.java).putExtra("page","appearance").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val service=AtomicReference<ModularImeService>()
            val deadline=SystemClock.uptimeMillis()+25000
            while(SystemClock.uptimeMillis()<deadline&&service.get()==null){
                instrumentation.runOnMainSync {keyboard()?.let {root->
                    val ime=root.context as ModularImeService
                    if(ime.currentInputEditorInfo?.privateImeOptions=="lanxin.settings.preview"&&ime.currentInputConnection!=null)service.set(ime)
                }}
                SystemClock.sleep(30)
            }
            assertNotNull("The keyboard appearance route did not focus its actual preview editor",service.get())
            var elapsed=0L
            instrumentation.runOnMainSync {
                val start=SystemClock.elapsedRealtimeNanos()
                val connection=service.get().currentInputConnection!!
                connection.getTextBeforeCursor(24,0)
                elapsed=(SystemClock.elapsedRealtimeNanos()-start)/1_000_000
            }
            instrumentation.sendStatus(2,Bundle().apply {putString("stream","OWN_EDITOR_READ_MS $elapsed\n")})
            assertTrue("The App and IME shared main thread waited ${elapsed}ms for its own editor",elapsed<300)
            appearanceControlsKeepTheTextEditor(scenario)
            scrollLoadsRealAdditionalCandidates();typeChooseAndDelete()
            val active=scenario
            evaluate(active,"location.hash='#/settings/service'")
            SystemClock.sleep(500)
            val bounds=JSONObject(evaluate(active,"(()=>{const el=document.createElement('textarea');el.id='own-editor-fixture';el.value='固定测试文字';el.style='position:fixed;top:160px;left:15px;width:240px;height:64px;z-index:99999;background:white;color:black';document.body.append(el);const r=el.getBoundingClientRect();return {x:r.left+30,y:r.top+25,width:innerWidth}})()"))
            var x=0f;var y=0f
            active.onActivity {activity->val web=descendants(activity.window.decorView).filterIsInstance<WebView>().single();val at=IntArray(2);web.getLocationOnScreen(at);val scale=web.width/bounds.getDouble("width");x=(at[0]+bounds.getDouble("x")*scale).toFloat();y=(at[1]+bounds.getDouble("y")*scale).toFloat()}
            val startTouch=SystemClock.uptimeMillis()
            for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                val event=MotionEvent.obtain(startTouch,SystemClock.uptimeMillis(),action,x,y,0)
                try{instrumentation.sendPointerSync(event)}finally{event.recycle()}
            }
            assertEquals("true",evaluate(active,"document.activeElement?.id==='own-editor-fixture'"))
            SystemClock.sleep(300)
            var readable=false
            instrumentation.runOnMainSync {
                val ime=keyboard()!!.context as ModularImeService
                assertNotEquals("lanxin.settings.preview",ime.currentInputEditorInfo?.privateImeOptions)
                val start=SystemClock.elapsedRealtimeNanos()
                val text=ime.currentInputConnection!!.getTextBeforeCursor(24,0)
                elapsed=(SystemClock.elapsedRealtimeNanos()-start)/1_000_000
                readable=text!=null
                if(readable)assertNotNull("The WebView's complete extraction is unavailable",ime.currentInputConnection!!.getExtractedText(android.view.inputmethod.ExtractedTextRequest(),0))
            }
            instrumentation.sendStatus(2,Bundle().apply {putString("stream","OWN_WEB_EDITOR_READ_MS $elapsed\n")})
            assertTrue("The active real WebView did not supply readback",readable)
            assertTrue("The App and IME shared main thread waited ${elapsed}ms for its own WebView editor",elapsed<300)
            typeChooseAndDelete()
            assertTrue("The real keyboard did not change the WebView field",evaluate(active,"document.getElementById('own-editor-fixture').value.length>0")=="true")
            evaluate(active,"document.getElementById('own-editor-fixture').remove()")
            // Use the actual IME tool action, including startActivity/onNewIntent, rather
            // than substituting a hash change for the user's reported entry route.
            instrumentation.runOnMainSync {keyboard()!!.action("theme")}
            waitFor("Opening appearance from the IME did not restore the native preview editor"){
                (keyboard()?.context as? ModularImeService)?.currentInputEditorInfo?.privateImeOptions=="lanxin.settings.preview"
            }
            appearanceControlsKeepTheTextEditor(active)
            typeChooseAndDelete()
            val sorted=dispatchTimes.sorted();val max=sorted.last();val p95=sorted[((sorted.size-1)*.95).toInt()]
            instrumentation.sendStatus(2,Bundle().apply {putString("stream","APP_EDITOR_DISPATCH count=${sorted.size} p95_ms=$p95 max_ms=$max\n")})
            assertTrue("Input dispatch blocked the App main thread for ${max}ms",max<500)
        }finally {
            scenario?.close()
            instrumentation.runOnMainSync {val edit=prefs.raw.edit();missing.forEach(edit::remove);saved.forEach{(key,value)->when(value){is String->edit.putString(key,value);is Boolean->edit.putBoolean(key,value);is Int->edit.putInt(key,value)}};edit.commit()}
        }
    }
}

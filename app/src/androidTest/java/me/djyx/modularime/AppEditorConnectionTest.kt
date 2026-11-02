package me.djyx.modularime

import android.content.Intent
import android.content.Context
import android.content.ContextWrapper
import android.text.InputType
import android.view.inputmethod.InputMethodManager
import android.os.Bundle
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.KeyEvent
import android.view.InputDevice
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.SecretStore
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.settings.MainActivity
import me.djyx.modularime.settings.BetaEnrollment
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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okio.Buffer
import java.util.UUID
import java.io.IOException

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
    private fun putField(ime:ModularImeService,name:String,value:Any){ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.set(ime,value)}
    private fun scheduleCompletion(ime:ModularImeService){ModularImeService::class.java.getDeclaredMethod("scheduleAi",Boolean::class.javaPrimitiveType!!).apply {isAccessible=true}.invoke(ime,false)}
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
    private fun settled(){waitFor("Actual Rime did not drain its ordered input queue"){val ime=keyboard()?.context as? ModularImeService?:return@waitFor false;field<Int>(ime,"nativePending")==0&&field<Boolean>(ime,"engineAvailable")}}
    private fun waitDocument(scenario:ActivityScenario<MainActivity>,label:String,script:String){
        val deadline=SystemClock.uptimeMillis()+10000
        while(SystemClock.uptimeMillis()<deadline){if(evaluate(scenario,script)=="true")return;SystemClock.sleep(30)}
        fail(label)
    }
    private fun touchDocument(scenario:ActivityScenario<MainActivity>,selector:String){
        val bounds=JSONObject(evaluate(scenario,"(()=>{const el=document.querySelector(${JSONObject.quote(selector)});el.scrollIntoView({block:'center'});const r=el.getBoundingClientRect();return {x:r.left+Math.min(30,r.width/2),y:r.top+r.height/2,width:innerWidth}})()"))
        var x=0f;var y=0f
        scenario.onActivity {activity->val web=descendants(activity.window.decorView).filterIsInstance<WebView>().single();val at=IntArray(2);web.getLocationOnScreen(at);val scale=web.width/bounds.getDouble("width");x=(at[0]+bounds.getDouble("x")*scale).toFloat();y=(at[1]+bounds.getDouble("y")*scale).toFloat()}
        val down=SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
            val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0)
            try{instrumentation.sendPointerSync(event)}finally{event.recycle()}
        }
    }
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

    @Test fun phrasesAreComposedSavedAndEditedInsideTheActualKeyboardWithoutHostWrites(){
        assumeTrue("Run the own-app editor replay explicitly",InstrumentationRegistry.getArguments().getString("appEditorReplay")=="true")
        val context=instrumentation.targetContext;val prefs=AppPrefs(context)
        val keys=setOf("onboardingVersion","aiConsent","learning","mode","englishWordMode")
        val saved=prefs.raw.all.filterKeys {it in keys};val missing=keys-saved.keys
        val store=me.djyx.modularime.data.PhraseStore(context)
        val suffix=java.util.UUID.randomUUID().toString().take(8)
        val created=mutableListOf<String>()
        var scenario:ActivityScenario<MainActivity>?=null
        fun clickTag(tag:String){instrumentation.runOnMainSync {keyboard()!!.findViewWithTag<View>(tag).performClick()}}
        fun draft()=field<me.djyx.modularime.ui.PhraseDraftEditor?>(keyboard()!!.context as ModularImeService,"phraseDraft")
        fun action(id:String){instrumentation.runOnMainSync {keyboard()!!.action(id)}}
        fun waitDraft(){waitFor("The in-keyboard phrase editor did not open"){draft()!=null&&draft()!!.isShown}}
        try {
            instrumentation.runOnMainSync {prefs.raw.edit().putInt("onboardingVersion",2).putBoolean("aiConsent",false).putBoolean("learning",false).putBoolean("englishWordMode",false).putString("mode","ZH26").commit()}
            scenario=ActivityScenario.launch(Intent(context,MainActivity::class.java).putExtra("page","appearance").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitDocument(scenario,"Appearance route mounted","!!document.querySelector('.native-appearance')")
            waitFor("Appearance keyboard ready"){(keyboard()?.context as? ModularImeService)?.currentInputEditorInfo?.privateImeOptions=="lanxin.settings.preview"&&prefs.flag("settingsAppearancePreview")};settled()
            var host=""
            instrumentation.runOnMainSync {host=(keyboard()!!.context as ModularImeService).currentInputConnection!!.getExtractedText(android.view.inputmethod.ExtractedTextRequest(),0)!!.text.toString()}
            action("phrases")
            waitFor("Phrase add target ready"){descendants(keyboard()!!).any {it.contentDescription=="添加常用语"}}
            instrumentation.runOnMainSync {descendants(keyboard()!!).first {it.contentDescription=="添加常用语"}.performClick()}
            waitDraft();settled()
            for(c in "nihao")key(c.toString());settled()
            var selected=""
            instrumentation.runOnMainSync {
                val root=keyboard()!!;val ime=root.context as ModularImeService;val frame=field<EngineFrame>(ime,"frame")
                val first=frame.candidates.first {it.source==me.djyx.modularime.core.CandidateSource.NATIVE}
                selected=first.text;val snapshot=field<CandidateSnapshot>(ime,"candidateSnapshot")
                root.action("candidate:${snapshot.version}:${first.index}")
            };settled()
            waitFor("Real Chinese candidate did not reach the local draft"){draft()?.value==selected}
            action("mode:EN26")
            waitFor("English keyboard ready"){field<me.djyx.modularime.core.InputMode>(keyboard()!!.context as ModularImeService,"mode")==me.djyx.modularime.core.InputMode.EN26}
            for(c in "hello")key(c.toString());key("enter")
            // Exercise the real local editor caret and textarea hit region, not just controller injection.
            instrumentation.runOnMainSync {
                val root=keyboard()!!;val editor=draft()!!.editor;val rect=android.graphics.Rect(0,0,editor.width,editor.height);root.offsetDescendantRectToMyCoords(editor,rect)
                assertTrue("Phrase field is outside the IME touchable region",root.touchRegion().contains(rect.centerX(),rect.centerY()))
                assertTrue("Phrase field overlaps the keyboard",draft()!!.bottom<=root.getChildAt(2).top)
                val at=IntArray(2);draft()!!.getLocationOnScreen(at);assertTrue(at[1]>=0)
                val writer=field<me.djyx.modularime.ime.CommitController>(root.context as ModularImeService,"writer")
                writer.commit(suffix)
            }
            // Saving an unfinished English word must finalize it once, never duplicate it.
            action("english_word");for(c in "hello")key(c.toString())
            val expected=selected+"hello\n"+suffix+"hello";created+=expected
            waitFor("Local draft text mismatch"){draft()?.value==expected}
            var keyboardBounds=android.graphics.Rect()
            instrumentation.runOnMainSync {val root=keyboard()!!;val at=IntArray(2);root.getLocationOnScreen(at);keyboardBounds=android.graphics.Rect(at[0],at[1]+root.solidTop,at[0]+root.width,at[1]+root.height)}
            val screen=instrumentation.uiAutomation.takeScreenshot()
            keyboardBounds.intersect(0,0,screen.width,screen.height)
            val bitmap=android.graphics.Bitmap.createBitmap(screen,keyboardBounds.left,keyboardBounds.top,keyboardBounds.width(),keyboardBounds.height())
            java.io.File(context.filesDir,"phrase-editor-proof.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle();screen.recycle()
            clickTag("phrase_draft_save")
            waitFor("Phrase save did not return to its list"){draft()==null&&keyboard()?.panel=="clipboard"}
            assertTrue("New multiline phrase was not saved once",store.all().contains(expected));store.setPinned(listOf(expected),true)
            action("phrases")
            waitFor("Saved phrase card missing"){descendants(keyboard()!!).any {it.isClickable&&it.contentDescription?.startsWith(expected)==true}}
            instrumentation.runOnMainSync {descendants(keyboard()!!).first {it.isClickable&&it.contentDescription?.startsWith(expected)==true}.performLongClick()}
            waitFor("Selection editor footer missing"){descendants(keyboard()!!).filterIsInstance<android.widget.TextView>().any {it.text=="编辑"&&it.isEnabled}}
            instrumentation.runOnMainSync {descendants(keyboard()!!).filterIsInstance<android.widget.TextView>().first {it.text=="编辑"}.performClick()}
            waitDraft();key("backspace")
            val edited=expected.dropLast(1);created+=edited
            clickTag("phrase_draft_save");waitFor("Edited phrase did not return"){draft()==null&&keyboard()?.panel=="clipboard"}
            assertTrue(store.isPinned(edited));assertFalse(store.all().contains(expected))
            instrumentation.runOnMainSync {descendants(keyboard()!!).first {it.contentDescription=="添加常用语"}.performClick()}
            waitDraft();key("x");clickTag("phrase_draft_cancel")
            waitFor("Discard confirmation missing"){keyboard()?.findViewWithTag<View>("gesture_confirmation")!=null}
            instrumentation.runOnMainSync {descendants(keyboard()!!).filterIsInstance<android.widget.TextView>().first {it.text=="放弃"}.performClick()}
            waitFor("Cancel did not return to list"){draft()==null&&keyboard()?.panel=="clipboard"}
            instrumentation.runOnMainSync {
                val ime=keyboard()!!.context as ModularImeService
                assertEquals("Phrase editing wrote into the host app",host,ime.currentInputConnection!!.getExtractedText(android.view.inputmethod.ExtractedTextRequest(),0)!!.text.toString())
                assertEquals("lanxin.settings.preview",ime.currentInputEditorInfo?.privateImeOptions)
            }
        }finally {
            scenario?.close();store.removeAll(created)
            instrumentation.runOnMainSync {val edit=prefs.raw.edit();missing.forEach(edit::remove);saved.forEach{(key,value)->when(value){is String->edit.putString(key,value);is Boolean->edit.putBoolean(key,value);is Int->edit.putInt(key,value)}};edit.commit()}
        }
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
            waitDocument(scenario,"Appearance route mounted","!!document.querySelector('.native-appearance')")
            waitFor("Appearance keyboard ready"){
                val ime=keyboard()?.context as? ModularImeService
                ime?.currentInputEditorInfo?.privateImeOptions=="lanxin.settings.preview"&&prefs.flag("settingsAppearancePreview")
            }
            settled()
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
    @Test fun appearanceThemeIntentionKeepsItsFirstTouchScreenAndPhysicalInput(){
        assumeTrue("Run the real own-app editor replay explicitly",InstrumentationRegistry.getArguments().getString("appEditorReplay")=="true")
        val context=instrumentation.targetContext;val prefs=AppPrefs(context)
        val keys=setOf("onboardingVersion","aiConsent","learning","mode","englishWordMode")
        val saved=prefs.raw.all.filterKeys {it in keys};val missing=keys-saved.keys
        var scenario:ActivityScenario<MainActivity>?=null
        try {
            instrumentation.runOnMainSync {prefs.raw.edit().putInt("onboardingVersion",2).putBoolean("aiConsent",false).putBoolean("learning",false).putBoolean("englishWordMode",false).putString("mode","EN26").commit()}
            val active=ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).putExtra("page","appearance").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));scenario=active
            waitFor("Appearance preview did not connect"){(keyboard()?.context as? ModularImeService)?.currentInputEditorInfo?.privateImeOptions=="lanxin.settings.preview"}
            waitDocument(active,"Appearance tabs did not mount","!!document.querySelector('.studio-tabs button:nth-child(2)')")
            evaluate(active,"document.querySelector('.studio-tabs button:nth-child(2)').click()")
            SystemClock.sleep(250)
            evaluate(active,"[...document.querySelectorAll('.create-theme-actions button')].find(e=>e.textContent.includes('万象生成')).click()")
            waitDocument(active,"The real theme intention textarea did not mount","!!document.querySelector('#theme-intention')")
            touchDocument(active,"#theme-intention")
            assertEquals("The first touch did not focus the actual theme intention", "true",evaluate(active,"document.activeElement?.id==='theme-intention'"))
            waitFor("The transparent preview stole the text InputConnection"){
                val info=(keyboard()?.context as? ModularImeService)?.currentInputEditorInfo
                info!=null&&info.privateImeOptions!="lanxin.settings.preview"&&info.inputType and InputType.TYPE_MASK_CLASS==InputType.TYPE_CLASS_TEXT
            }
            instrumentation.runOnMainSync {keyboard()!!.action("mode:EN26")}
            key("a")
            waitDocument(active,"The screen key did not write into the real theme intention","document.getElementById('theme-intention').value==='a'")
            // A normal native layout/publication and window-focus callback may not switch editors.
            active.onActivity {activity->activity.onWindowFocusChanged(true);activity.window.decorView.requestLayout()}
            SystemClock.sleep(300)
            assertEquals("true",evaluate(active,"document.activeElement?.id==='theme-intention'"))
            val down=SystemClock.uptimeMillis()
            for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))instrumentation.sendKeySync(KeyEvent(down,down,action,KeyEvent.KEYCODE_B,0,0,0,0,0,InputDevice.SOURCE_KEYBOARD))
            waitDocument(active,"Physical input did not reach the theme intention","document.getElementById('theme-intention').value==='ab'")
            instrumentation.runOnMainSync {assertFalse("Physical input removed the screen appearance preview",keyboard()!!.hardwareMode);assertEquals(View.VISIBLE,keyboard()!!.keyboardContentView.visibility)}
            val delete=SystemClock.uptimeMillis()
            for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))instrumentation.sendKeySync(KeyEvent(delete,delete,action,KeyEvent.KEYCODE_DEL,0,0,0,0,0,InputDevice.SOURCE_KEYBOARD))
            waitDocument(active,"Physical deletion lost the same editor","document.getElementById('theme-intention').value==='a'&&document.activeElement?.id==='theme-intention'")
            assertTrue("Appearance pin was released instead of preserving editing",prefs.flag("settingsAppearancePinned"))
            val activity=AtomicReference<MainActivity>();active.onActivity(activity::set)
            val versionField=MainActivity::class.java.getDeclaredField("navigationVersion").apply {isAccessible=true}
            val pendingField=MainActivity::class.java.getDeclaredField("appearanceNavigationPending").apply {isAccessible=true}
            var previousNavigation=0
            instrumentation.runOnMainSync {previousNavigation=versionField.getInt(activity.get());keyboard()!!.action("theme")}
            waitFor("Explicit appearance navigation was not acknowledged after rendering"){
                versionField.getInt(activity.get())>previousNavigation&&pendingField.get(activity.get())==null&&keyboard()!=null
            }
            waitDocument(active,"Explicit appearance reopening stole the current theme textarea","document.getElementById('theme-intention')?.value==='a'&&document.activeElement?.id==='theme-intention'")
            instrumentation.runOnMainSync {assertNotEquals("An explicit reopen replaced the active theme field with its anchor", "lanxin.settings.preview",(keyboard()!!.context as ModularImeService).currentInputEditorInfo?.privateImeOptions)}
        }finally {
            scenario?.close()
            instrumentation.runOnMainSync {val edit=prefs.raw.edit();missing.forEach(edit::remove);saved.forEach{(key,value)->when(value){is String->edit.putString(key,value);is Boolean->edit.putBoolean(key,value);is Int->edit.putInt(key,value)}};edit.commit()}
        }
    }

    @Test fun automaticCompletionStaysOwnedAndStableInTheActualThemeWebEditor()=checkThemeWebCompletion(false)

    @Test fun realBetaCompletionStaysOwnedAndStableInTheActualThemeWebEditor(){
        assumeTrue("Real provider replay requires explicit opt-in",InstrumentationRegistry.getArguments().getString("betaProviderReplay")=="true")
        checkThemeWebCompletion(true)
    }

    private fun checkThemeWebCompletion(liveProvider:Boolean){
        assumeTrue("Run the real own-app editor replay explicitly",InstrumentationRegistry.getArguments().getString("appEditorReplay")=="true")
        val context=instrumentation.targetContext;val prefs=AppPrefs(context)
        val enrollment=if(liveProvider)BetaEnrollment.load(context)else null
        if(liveProvider)assumeTrue("This build has no locally supplied beta configuration",enrollment!=null)
        val apiBase=enrollment?.base?:"https://fixture.invalid/v1";val model=enrollment?.model?:"fixture-model"
        val partialReplay=liveProvider&&InstrumentationRegistry.getArguments().getString("betaPartialReplay")=="true"
        val keys=setOf("onboardingVersion","aiConsent","learning","mode","englishWordMode","aiUndoBadge")
        val saved=prefs.raw.all.filterKeys {it in keys};val missing=keys-saved.keys
        val fixturePrefix="completion-web-${UUID.randomUUID()}-";val fixtureNames=mutableSetOf<String>()
        val isolated=object:ContextWrapper(context){override fun getSharedPreferences(name:String,mode:Int)=super.getSharedPreferences(fixturePrefix+name,mode).also {fixtureNames+=fixturePrefix+name}}
        val requests=AtomicInteger();val lastHttpStatus=AtomicInteger(-1);val suffix="，这是固定测试后缀。";val seed="今天傍晚天气凉爽"
        val rejectedProviderShape=AtomicBoolean(false)
        val http=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(8,TimeUnit.SECONDS).readTimeout(35,TimeUnit.SECONDS).callTimeout(60,TimeUnit.SECONDS).addInterceptor {chain->
            if(requests.incrementAndGet()>2)throw IOException("Synthetic completion replay request limit reached")
            if(liveProvider)return@addInterceptor chain.proceed(chain.request()).also {response->
                lastHttpStatus.set(response.code)
                // Inspect only this fixed synthetic replay, without changing the real
                // response. Model output is not deterministic: a rejected multiline,
                // overlong or echoed result must leave the editor unchanged and must
                // not start another automatic request. No response text is persisted.
                if(response.code==200){
                    val full=StringBuilder()
                    response.peekBody(65536).string().lineSequence().filter {it.startsWith("data:")}.forEach {line->
                        val data=line.removePrefix("data:").trim()
                        if(data!="[DONE]")runCatching {
                            val choice=JSONObject(data).optJSONArray("choices")?.optJSONObject(0)
                            val delta=choice?.optJSONObject("delta")?.opt("content")
                            if(delta is String)full.append(delta)
                        }
                    }
                    rejectedProviderShape.set(me.djyx.modularime.core.AiSuggestionRules.completion(full.toString(),60,seed)==null)
                }
            }
            val payload=JSONObject().put("choices",org.json.JSONArray().put(JSONObject().put("delta",JSONObject().put("content",suffix)))).toString()
            val body="data: $payload\n\ndata: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"
            lastHttpStatus.set(200)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(object:ResponseBody(){val source=Buffer().writeUtf8(body);override fun contentType()="text/event-stream".toMediaType();override fun contentLength()=source.size;override fun source()=source}).build()
        }.build()
        val client=CompletionClient(http,{task->Handler(Looper.getMainLooper()).post {task()}},{SystemClock.uptimeMillis()})
        var scenario:ActivityScenario<MainActivity>?=null;var ime:ModularImeService?=null
        var requestConnection:android.view.inputmethod.InputConnection?=null
        var previousPrefs:AppPrefs?=null;var previousSecret:SecretStore?=null;var previousClient:CompletionClient?=null
        try {
            instrumentation.runOnMainSync {prefs.raw.edit().putInt("onboardingVersion",2).putBoolean("aiConsent",false).putBoolean("aiUndoBadge",true).putBoolean("learning",false).putBoolean("englishWordMode",false).putString("mode","EN26").commit()}
            val active=ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).putExtra("page","appearance").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));scenario=active
            waitFor("Appearance preview did not connect"){(keyboard()?.context as? ModularImeService)?.currentInputEditorInfo?.privateImeOptions=="lanxin.settings.preview"}
            waitDocument(active,"Appearance tabs did not mount","!!document.querySelector('.studio-tabs button:nth-child(2)')")
            evaluate(active,"document.querySelector('.studio-tabs button:nth-child(2)').click()")
            waitDocument(active,"Theme creation choices did not mount","!!document.querySelector('.create-theme-actions button')")
            evaluate(active,"[...document.querySelectorAll('.create-theme-actions button')].find(e=>e.textContent.includes('万象生成')).click()")
            waitDocument(active,"The real theme intention textarea did not mount","!!document.querySelector('#theme-intention')")
            touchDocument(active,"#theme-intention")
            waitFor("The real WebView input connection did not attach"){
                val info=(keyboard()?.context as? ModularImeService)?.currentInputEditorInfo
                info!=null&&info.privateImeOptions!="lanxin.settings.preview"&&info.inputType and InputType.TYPE_MASK_CLASS==InputType.TYPE_CLASS_TEXT
            }
            instrumentation.runOnMainSync {keyboard()!!.action("literal:"+seed)}
            waitDocument(active,"Synthetic input did not reach the actual textarea","document.getElementById('theme-intention').value==="+JSONObject.quote(seed))
            instrumentation.runOnMainSync {
                val service=keyboard()!!.context as ModularImeService;ime=service
                previousPrefs=field(service,"prefs");previousSecret=field(service,"secrets");previousClient=field(service,"completion")
                val fixturePrefs=AppPrefs(isolated)
                check(fixturePrefs.raw.edit().putBoolean("aiConsent",true).putString("aiApps",context.packageName)
                    .putBoolean("aiInputMode",true).putInt("aiDelay",200).putString("apiBase",apiBase)
                    .putString("model",model).putBoolean("aiCompatibility",!partialReplay)
                    .putBoolean("aiPartialMode",partialReplay).putString("aiCompletionMode",if(partialReplay)"partial"else"chat").commit())
                val fixtureSecrets=SecretStore(isolated).apply {put("apiKey",enrollment?.credential(apiBase,model)?:"local-test-fixture")}
                putField(service,"prefs",fixturePrefs);putField(service,"secrets",fixtureSecrets);putField(service,"completion",client)
                requestConnection=service.currentInputConnection
                scheduleCompletion(service)
            }
            waitFor("The actual framework ghost write lost its pending ownership"){
                if(liveProvider&&rejectedProviderShape.get())true
                else field<Boolean>(ime!!,"aiGhostShown")&&field<CommitController>(ime!!,"writer").hasHostGhost
            }
            var expected=""
            instrumentation.runOnMainSync {expected=if(rejectedProviderShape.get())seed else seed+field<String>(ime!!,"aiText")}
            waitDocument(active,"The actual textarea did not display exactly one suffix","document.getElementById('theme-intention').value==="+JSONObject.quote(expected))
            instrumentation.runOnMainSync {repeat(6){scheduleCompletion(ime!!)}}
            SystemClock.sleep(1200)
            assertEquals("Stopped input recursively dispatched another completion",1,requests.get())
            assertEquals("The completion changed without any new input","true",evaluate(active,"document.getElementById('theme-intention').value==="+JSONObject.quote(expected)))
            if(rejectedProviderShape.get()){
                assertEquals("The real provider request did not succeed",200,lastHttpStatus.get())
                instrumentation.runOnMainSync {assertFalse(field<Boolean>(ime!!,"aiReady"));assertFalse(field<CommitController>(ime!!,"writer").hasGhost)}
                instrumentation.sendStatus(2,Bundle().apply {putString("stream","COMPLETION_WEB_SAFE_REJECTION http=200 requests=1 editorUnchanged=true\n")})
            }
            if(!liveProvider){
                instrumentation.runOnMainSync {keyboard()!!.action("accept_ai")}
                waitFor("Accepted completion did not expose its independent undo badge"){
                    WindowInspector.getGlobalWindowViews().asSequence().flatMap(::descendants).any {it.tag=="ai_edit_undo"&&it.isShown}
                }
                val point=IntArray(2)
                instrumentation.runOnMainSync {
                    val action=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::descendants).single {it.tag=="ai_edit_undo"&&it.isShown}
                    action.getLocationOnScreen(point);point[0]+=action.width/2;point[1]+=action.height/2
                }
                val down=SystemClock.uptimeMillis()
                for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                    val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,point[0].toFloat(),point[1].toFloat(),0)
                    try{instrumentation.sendPointerSync(event)}finally{event.recycle()}
                }
                waitDocument(active,"Completion badge did not restore the original real editor text","document.getElementById('theme-intention').value==="+JSONObject.quote(seed))
                instrumentation.runOnMainSync {assertFalse(field<CommitController>(ime!!,"writer").hasGhost)}
                instrumentation.sendStatus(2,Bundle().apply {putString("stream","COMPLETION_BADGE_UNDO localFixture=true realInputConnection=true originalRestored=true\n")})
            }
        }catch(error:Throwable){
            // Failure evidence is metadata only; neither provider text, editor text nor
            // credentials may enter instrumentation output, even when this test fails.
            var aiState="aiChars=-1 aiReady=false aiGhostShown=false hasHostGhost=false hasGhost=false"
            runCatching {instrumentation.runOnMainSync {ime?.let {service->
                val writer=field<CommitController>(service,"writer")
                val info=service.currentInputEditorInfo;val connection=service.currentInputConnection
                val preview=info?.privateImeOptions=="lanxin.settings.preview"
                val extracted=connection?.getExtractedText(android.view.inputmethod.ExtractedTextRequest(),0)
                aiState="aiChars=${field<String>(service,"aiText").length} aiReady=${field<Boolean>(service,"aiReady")} "+
                    "aiGhostShown=${field<Boolean>(service,"aiGhostShown")} hasHostGhost=${writer.hasHostGhost} hasGhost=${writer.hasGhost} "+
                    "writerComposingChars=${writer.composing.length} hostGhostCheck=${writer.hostGhostCheck} "+
                    "iePreview=$preview ieText=${info!=null&&info.inputType and InputType.TYPE_MASK_CLASS==InputType.TYPE_CLASS_TEXT} "+
                    "connectionStable=${connection!=null&&connection===requestConnection&&connection===service.currentInputConnection} "+
                    "extractedChars=${extracted?.text?.length?:-1} extractedStart=${extracted?.selectionStart?:-1} extractedEnd=${extracted?.selectionEnd?:-1} extractedOffset=${extracted?.startOffset?:-1}"
            }}}
            val domChars=runCatching {scenario?.let {evaluate(it,"document.getElementById('theme-intention')?.value.length ?? -1").toIntOrNull()}?:-1}.getOrDefault(-1)
            val domFocused=runCatching {scenario?.let {evaluate(it,"document.activeElement?.id==='theme-intention'")}?:"false"}.getOrDefault("false")
            instrumentation.sendStatus(2,Bundle().apply {putString("stream",
                "COMPLETION_WEB_FAILURE live=$liveProvider requests=${requests.get()} http=${lastHttpStatus.get()} $aiState domChars=$domChars domThemeFocused=$domFocused\n")})
            throw error
        }finally {
            instrumentation.runOnMainSync {
                ime?.let {service->
                    ModularImeService::class.java.getDeclaredMethod("cancelAi",Boolean::class.javaPrimitiveType!!).apply {isAccessible=true}.invoke(service,true)
                    previousPrefs?.let {putField(service,"prefs",it)};previousSecret?.let {putField(service,"secrets",it)};previousClient?.let {putField(service,"completion",it)}
                }
            }
            client.close();scenario?.close();fixtureNames.forEach {context.deleteSharedPreferences(it)}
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
            // Use the actual IME tool action, including startActivity/onNewIntent, rather
            // than substituting a hash change for the user's reported entry route.
            // Keep the field alive until the visible keyboard button is used. Removing it
            // first races onFinishInputView and can invoke a detached/hidden keyboard action.
            instrumentation.runOnMainSync {keyboard()!!.action("theme")}
            try {
                waitFor("Opening appearance from the IME did not restore the native preview editor"){
                    (keyboard()?.context as? ModularImeService)?.currentInputEditorInfo?.privateImeOptions=="lanxin.settings.preview"
                }
            }catch(error:AssertionError){
                // State-only failure evidence: no input values, key events or host text.
                val diagnostics=JSONObject(evaluate(active,"(()=>{const e=document.activeElement;return {appearanceMounted:!!document.querySelector('.native-appearance'),editing:!!e&&(e.isContentEditable||e.tagName==='TEXTAREA'||e.tagName==='INPUT'),connected:!!e?.isConnected,visible:document.visibilityState==='visible'}})()"))
                active.onActivity {activity->
                    for(name in listOf("previewRequested","previewPinned","previewShowPending","previewAppearanceOnly","previewFocusGeneration","appearanceNavigationPending"))
                        diagnostics.put(name,MainActivity::class.java.getDeclaredField(name).apply {isAccessible=true}.get(activity)?:0)
                    diagnostics.put("windowFocus",activity.hasWindowFocus())
                }
                instrumentation.sendStatus(2,Bundle().apply {putString("stream","APPEARANCE_REOPEN_STATE $diagnostics\n")})
                throw error
            }
            evaluate(active,"document.getElementById('own-editor-fixture')?.remove()")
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

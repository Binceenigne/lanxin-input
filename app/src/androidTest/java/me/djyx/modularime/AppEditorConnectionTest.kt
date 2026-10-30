package me.djyx.modularime

import android.content.Intent
import android.text.InputType
import android.view.inputmethod.InputMethodManager
import android.os.Bundle
import android.os.SystemClock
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
            waitFor("Appearance keyboard ready"){keyboard()!=null};settled()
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

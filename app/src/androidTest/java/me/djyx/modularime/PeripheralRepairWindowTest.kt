package me.djyx.modularime

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.text.InputType
import android.view.*
import android.view.inputmethod.*
import android.view.inspector.WindowInspector
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.settings.MainActivity
import me.djyx.modularime.settings.PhraseEditorActivity
import me.djyx.modularime.ui.KeyboardRoot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Real Android windows, real Rime preview and system key dispatch. No remote
 * session/account or fabricated production candidates are used. */
@RunWith(AndroidJUnit4::class)
class PeripheralRepairWindowTest {
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {val value=AtomicReference<T>();inst.runOnMainSync {value.set(block())};return value.get()}
    private fun views(v:View):Sequence<View> = sequence {yield(v);if(v is ViewGroup)for(i in 0 until v.childCount)yieldAll(views(v.getChildAt(i)))}
    private fun root()=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).filterIsInstance<KeyboardRoot>().firstOrNull {it.context is ModularImeService}
    private fun waitFor(label:String,block:()->Boolean){val until=SystemClock.uptimeMillis()+30000;while(SystemClock.uptimeMillis()<until){if(main(block))return;SystemClock.sleep(30)};fail(label+main {root()?.let {" hw=${it.hardwareMode} count=${it.prefs.number("hardwareCardCandidates",5)} cells=${views(it).count {v->v.tag?.toString()?.matches(Regex("hardware_candidate_[0-9]+"))==true}}"}.orEmpty()})}
    private fun js(scenario:ActivityScenario<MainActivity>,script:String):String {
        val latch=CountDownLatch(1);val value=AtomicReference<String>()
        scenario.onActivity {views(it.window.decorView).filterIsInstance<WebView>().single().evaluateJavascript(script){value.set(it);latch.countDown()}}
        assertTrue(latch.await(8,TimeUnit.SECONDS));return value.get()
    }
    private fun capture(name:String){
        val d=File(inst.targetContext.cacheDir,"peripheral-repair").apply {mkdirs()}
        inst.uiAutomation.takeScreenshot()?.let {b->try {File(d,name).outputStream().use {b.compress(Bitmap.CompressFormat.PNG,100,it)}}finally {b.recycle()}}
    }
    @Test fun settingsAutomaticallyOpenRealPeripheralPreviewAndApplyBothProfiles(){
        val prefs=AppPrefs(inst.targetContext)
        val keys=setOf("onboardingVersion","aiConsent","learning","private","hardwareLayout","hardwareStripCandidates","hardwareCardCandidates")
        val saved=prefs.raw.all.filterKeys {it in keys}
        try {
            main {prefs.raw.edit().putInt("onboardingVersion",2).putBoolean("aiConsent",false).putBoolean("learning",false).putBoolean("private",false).putString("hardwareLayout","strip").commit()}
            ActivityScenario.launch(MainActivity::class.java).use {scenario->
                waitFor("WebView did not start"){WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).filterIsInstance<WebView>().any {it.progress==100}}
                js(scenario,"location.hash='#/settings/hardware'")
                waitFor("Automatic peripheral preview missing"){root()?.let {r->r.hardwareMode&&r.isShown&&r.findViewWithTag<View>("hardware_candidate_0")?.isShown==true}==true}
                val ime=main {root()!!.context as ModularImeService}
                main {
                    assertEquals(HardwareCandidates.PREVIEW_EDITOR_OPTIONS,ime.currentInputEditorInfo?.privateImeOptions)
                    val privacy=ModularImeService::class.java.getDeclaredMethod("privacy").apply {isAccessible=true}.invoke(ime) as PrivacyDecision
                    assertFalse(privacy.network);assertFalse(privacy.learn)
                }
                capture("preview-strip.png")
                main {val v=views(root()!!).single {it.contentDescription=="切换中英文；长按打开屏幕键盘"};assertTrue(v.performLongClick())}
                waitFor("Strip long press did not restore screen keys"){root()?.let {!it.hardwareMode&&it.keyboardContentView.visibility==View.VISIBLE}==true}
                js(scenario,"document.querySelector('.hardware-settings .section-heading button').click()")
                waitFor("Strip preview cannot reopen"){root()?.let {it.hardwareMode&&it.findViewWithTag<View>("hardware_candidate_0")?.isShown==true}==true}
                js(scenario,"document.querySelectorAll('.hardware-layouts button')[1].click()")
                waitFor("Card profile did not update") {root()?.let {r->r.hardwareMode&&r.prefs.text("hardwareLayout")=="card"&&r.findViewWithTag<View>("hardware_candidate_menu")?.height==r.dp(89)}==true}
                capture("preview-card.png")
                val until=SystemClock.uptimeMillis()+8000
                while(js(scenario,"!!document.getElementById('pref-hardwareCardCandidates')")!="true"&&SystemClock.uptimeMillis()<until)SystemClock.sleep(30)
                js(scenario,"(()=>{const e=document.getElementById('pref-hardwareCardCandidates');e.value=3;e.dispatchEvent(new Event('input',{bubbles:true}))})()")
                waitFor("Range did not update the actual native menu") {root()?.let {r->r.prefs.number("hardwareCardCandidates",5)==3&&views(r).count {it.tag?.toString()?.matches(Regex("hardware_candidate_[0-9]+"))==true}==3}==true}
                capture("preview-card-tuned.png")
                main {root()!!.findViewWithTag<View>("hardware_candidate_menu").let {v->views(v).single {it.contentDescription=="屏幕键盘"}.performClick()}}
                waitFor("Screen-keyboard control did not restore native keys"){root()?.let {!it.hardwareMode&&it.keyboardContentView.visibility==View.VISIBLE}==true}
                js(scenario,"document.querySelector('.hardware-settings .section-heading button').click()")
                waitFor("Reopening the peripheral preview failed"){root()?.let {it.hardwareMode&&it.findViewWithTag<View>("hardware_candidate_0")?.isShown==true}==true}
                js(scenario,"location.hash='#/settings'")
                waitFor("Leaving the settings retained the peripheral preview"){!prefs.flag("settingsHardwarePreview")&&!prefs.flag("settingsAppearancePreview")}
                // A later ordinary tool request must still get the normal screen keyboard.
                js(scenario,"window.Jiayu.postMessage(JSON.stringify({action:'appearanceAction',tool:'toolbar'}))")
                waitFor("Peripheral preview trapped the next normal tool"){root()?.let {!it.hardwareMode&&it.panel=="toolbar"}==true}
            }
        }finally {main {prefs.raw.edit().apply {keys.forEach(::remove);saved.forEach {(k,v)->when(v){is String->putString(k,v);is Boolean->putBoolean(k,v);is Int->putInt(k,v)}}}.commit()}}
    }
    @Test fun focusedTextEditorReceivesPhysicalEnglishThroughItsInputConnection(){
        val prefs=AppPrefs(inst.targetContext)
        val keys=setOf("mode","englishWordMode","aiConsent","private","learning")
        val saved=prefs.raw.all.filterKeys {it in keys}
        class Editor(context:android.content.Context):me.djyx.modularime.ui.OwnEditorEditText(context){
            var rawTextKeys=0
            var virtualSource=false;var softSource=false;var keyboardSource=false
            init {id=android.R.id.edit;isFocusableInTouchMode=true;inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE;imeOptions=EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI}
            override fun onCreateInputConnection(info:EditorInfo)=super.onCreateInputConnection(info).also {info.privateImeOptions="lanxin.editable.fixture"}
            // Model a text host that supports InputConnection but cannot edit raw key events.
            override fun onKeyDown(code:Int,event:KeyEvent):Boolean {
                if(event.unicodeChar>=32||code in listOf(KeyEvent.KEYCODE_DEL,KeyEvent.KEYCODE_ENTER)){
                    rawTextKeys++;virtualSource=event.deviceId==KeyCharacterMap.VIRTUAL_KEYBOARD
                    softSource=event.flags and KeyEvent.FLAG_SOFT_KEYBOARD!=0
                    keyboardSource=event.source and InputDevice.SOURCE_KEYBOARD==InputDevice.SOURCE_KEYBOARD
                    return true
                }
                return super.onKeyDown(code,event)
            }
        }
        try {
            main {prefs.raw.edit().putString("mode","EN26").putBoolean("englishWordMode",false).putBoolean("aiConsent",false).putBoolean("private",false).putBoolean("learning",false).commit()}
            ActivityScenario.launch(PhraseEditorActivity::class.java).use {scenario->
                lateinit var editor:Editor
                scenario.onActivity {a->
                    editor=Editor(a)
                    a.setContentView(FrameLayout(a).apply {addView(editor,FrameLayout.LayoutParams(-1,(120*a.resources.displayMetrics.density).toInt()).apply {gravity=Gravity.CENTER})})
                    a.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
                    editor.requestFocus();editor.post {a.getSystemService(InputMethodManager::class.java).showSoftInput(editor,0)}
                }
                waitFor("Editable window has no focus"){editor.hasWindowFocus()&&editor.hasFocus()&&editor.width>0}
                scenario.onActivity {a->editor.requestFocus();a.getSystemService(InputMethodManager::class.java).restartInput(editor);a.getSystemService(InputMethodManager::class.java).showSoftInput(editor,0)}
                waitFor("Text editor was not attached to the real IME") {val ime=root()?.context as? ModularImeService;ime?.currentInputEditorInfo?.privateImeOptions=="lanxin.editable.fixture"&&ime.isInputViewShown}
                fun press(code:Int,meta:Int=0){
                    val time=SystemClock.uptimeMillis()
                    inst.sendKeySync(KeyEvent(time,time,KeyEvent.ACTION_DOWN,code,0,meta,0,0,0,InputDevice.SOURCE_KEYBOARD))
                    inst.sendKeySync(KeyEvent(time,time+1,KeyEvent.ACTION_UP,code,0,meta,0,0,0,InputDevice.SOURCE_KEYBOARD))
                }
                press(KeyEvent.KEYCODE_A);press(KeyEvent.KEYCODE_B);press(KeyEvent.KEYCODE_1)
                val routing=main {val ime=root()!!.context as ModularImeService;" virtual=${editor.virtualSource} soft=${editor.softSource} keyboard=${editor.keyboardSource} type=${ime.currentInputEditorInfo?.inputType}"}
                try {waitFor("Physical text bypassed the InputConnection"+routing){editor.text.toString()=="ab1"}}
                catch(error:AssertionError){throw AssertionError("Synthetic editor result: "+main {editor.text.toString()},error)}
                press(KeyEvent.KEYCODE_DEL)
                waitFor("Physical delete bypassed the InputConnection"){editor.text.toString()=="ab"}
                press(KeyEvent.KEYCODE_ENTER)
                waitFor("Physical enter bypassed the InputConnection"){editor.text.toString()=="ab\n"}
                main {assertEquals(0,editor.rawTextKeys)}
            }
        }finally {main {prefs.raw.edit().apply {keys.forEach(::remove);saved.forEach {(k,v)->when(v){is String->putString(k,v);is Boolean->putBoolean(k,v);is Int->putInt(k,v)}}}.commit()}}
    }
    @Test fun keyOnlyRemoteStyleViewGetsOriginalSystemDownUpPairs(){
        class Terminal(context:android.content.Context):View(context){
            var value="";var downs=0;var ups=0;var converted=0
            init {isFocusableInTouchMode=true;setBackgroundColor(0xfff4f5fa.toInt())}
            override fun onCheckIsTextEditor()=true
            override fun onCreateInputConnection(info:EditorInfo):InputConnection {
                info.inputType=InputType.TYPE_NULL;info.privateImeOptions="lanxin.remote.fixture"
                return object:BaseInputConnection(this,false){
                    override fun commitText(text:CharSequence?,position:Int):Boolean {converted++;return false}
                    override fun deleteSurroundingText(before:Int,after:Int):Boolean {converted++;return false}
                }
            }
            override fun onKeyDown(code:Int,e:KeyEvent):Boolean {downs++;if(code==KeyEvent.KEYCODE_DEL)value=value.dropLast(1)else if(e.unicodeChar>=32)value+=e.unicodeChar.toChar();return true}
            override fun onKeyUp(code:Int,e:KeyEvent):Boolean {ups++;return true}
        }
        ActivityScenario.launch(PhraseEditorActivity::class.java).use {scenario->
            lateinit var terminal:Terminal
            scenario.onActivity {a->terminal=Terminal(a);a.setContentView(FrameLayout(a).apply {addView(terminal,FrameLayout.LayoutParams(-1,-1))});terminal.requestFocus()}
            waitFor("Terminal window has no focus"){terminal.hasWindowFocus()}
            scenario.onActivity {a->terminal.requestFocus();a.getSystemService(InputMethodManager::class.java).restartInput(terminal)}
            waitFor("Actual framework did not attach the key-only target"){(root()?.context as? ModularImeService)?.currentInputEditorInfo?.privateImeOptions=="lanxin.remote.fixture"}
            for(code in listOf(KeyEvent.KEYCODE_A,KeyEvent.KEYCODE_B,KeyEvent.KEYCODE_DEL)){
                val t=SystemClock.uptimeMillis()
                inst.sendKeySync(KeyEvent(t,t,KeyEvent.ACTION_DOWN,code,0,0,0,0,0,InputDevice.SOURCE_KEYBOARD))
                inst.sendKeySync(KeyEvent(t,t+1,KeyEvent.ACTION_UP,code,0,0,0,0,0,InputDevice.SOURCE_KEYBOARD))
            }
            waitFor("System-dispatched remote keys were swallowed"){terminal.value=="a"&&terminal.downs==3&&terminal.ups==3}
            main {assertEquals(0,terminal.converted);assertFalse(root()!!.hardwareMode)}
            // Android can bypass IME callbacks altogether for TYPE_NULL. Validate
            // host-directed hide/show, rather than requiring a callback to hide it.
            scenario.onActivity {a->a.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(terminal.windowToken,0)}
            waitFor("The raw-key target cannot hide the screen keyboard"){(root()?.context as? ModularImeService)?.isInputViewShown!=true}
            scenario.onActivity {a->a.getSystemService(InputMethodManager::class.java).showSoftInput(terminal,0)}
            waitFor("The screen keyboard cannot reopen on this target"){(root()?.context as? ModularImeService)?.isInputViewShown==true}
            for(code in listOf(KeyEvent.KEYCODE_C,KeyEvent.KEYCODE_DEL)){
                val t=SystemClock.uptimeMillis()
                inst.sendKeySync(KeyEvent(t,t,KeyEvent.ACTION_DOWN,code,0,0,0,0,0,InputDevice.SOURCE_KEYBOARD))
                inst.sendKeySync(KeyEvent(t,t+1,KeyEvent.ACTION_UP,code,0,0,0,0,0,InputDevice.SOURCE_KEYBOARD))
            }
            waitFor("Reopened key-only input lost its second key pair"){terminal.value=="a"&&terminal.downs==5&&terminal.ups==5}
            main {assertEquals(0,terminal.converted)}
            scenario.onActivity {a->a.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(terminal.windowToken,0)}
            waitFor("The reopened raw-key target cannot hide the screen keyboard"){(root()?.context as? ModularImeService)?.isInputViewShown!=true}
        }
    }
}

package me.djyx.modularime

import android.graphics.Rect
import android.os.SystemClock
import android.text.InputType
import android.view.*
import android.view.inspector.WindowInspector
import android.view.inputmethod.*
import android.widget.EditText
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.EngineFrame
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.settings.PhraseEditorActivity
import me.djyx.modularime.ui.KeyboardRoot
import me.djyx.modularime.ui.OwnEditorEditText
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

/** Framework focus/show/hide and raw terminal connection, using fixed local input. */
@RunWith(AndroidJUnit4::class)
class PeripheralLifecycleWindowTest {
    private var observedService:ModularImeService?=null
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {val result=AtomicReference<T>();instrumentation.runOnMainSync {result.set(block())};return result.get()}
    private fun views(v:View):Sequence<View> = sequence {yield(v);if(v is ViewGroup)for(i in 0 until v.childCount)yieldAll(views(v.getChildAt(i)))}
    private fun keyboard()=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).filterIsInstance<KeyboardRoot>().firstOrNull {it.isShown&&it.context is ModularImeService}
    private fun describe()=main {observedService?.let {service->
        listOf("active","viewVisible","hardwareActive","hardwareScreenRequested","hardwareDismissed","nativePending","engineAvailable","nativeStartDisposition").joinToString {key->"$key=${field<Any?>(service,key)}"}+
            ", systemShown=${service.isInputViewShown}, rootHardware=${keyboard()?.hardwareMode}, raw=${field<EngineFrame>(service,"frame").raw}, editor=${service.currentInputEditorInfo?.privateImeOptions}"
    }.orEmpty()}
    private fun frameworkState():String=instrumentation.uiAutomation.executeShellCommand("dumpsys input_method").use {descriptor->
        android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use {reader->
            reader.lineSequence().filter {it.contains("mInputStarted=")||it.contains("mIsInputViewShown=")||it.contains("mCurId=")||it.contains("mShowInputRequested=")}.joinToString("; ")
        }
    }
    private fun waitFor(label:String,ready:()->Boolean){val deadline=SystemClock.uptimeMillis()+18000;while(SystemClock.uptimeMillis()<deadline){if(main(ready))return;SystemClock.sleep(30)};fail("$label; ${describe()}; ${frameworkState()}")}
    private fun <T> field(service:ModularImeService,name:String):T {
        @Suppress("UNCHECKED_CAST") return ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.get(service) as T
    }
    private fun shell(command:String)=instrumentation.uiAutomation.executeShellCommand(command).use {descriptor->
        android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use {it.readText().trim()}
    }
    private fun press(service:ModularImeService,code:Int):Boolean=main {
        val now=SystemClock.uptimeMillis();val down=KeyEvent(now,now,KeyEvent.ACTION_DOWN,code,0,0,0,0,0,InputDevice.SOURCE_KEYBOARD)
        val handled=service.onKeyDown(code,down);val up=service.onKeyUp(code,KeyEvent.changeAction(down,KeyEvent.ACTION_UP));assertEquals(handled,up);handled
    }
    private fun exercise(raw:Boolean,block:(ModularImeService,View,View,()->String,()->Unit)->Unit){
        // Instrumentation force-stops its target (also the selected IME). Retire
        // the framework's stale binding before starting a new real host window.
        val method="me.djyx.modularime/.ime.ModularImeService"
        val original=shell("settings get secure default_input_method")
        shell("settings get secure enabled_input_methods").split(':').map {it.substringBefore(';')}
            .firstOrNull {it!=method&&it.contains('/')&&!it.any(Char::isWhitespace)}?.let {shell("ime set $it")}
        shell("ime set $method")
        val prefs=AppPrefs(instrumentation.targetContext)
        val keys=setOf("mode","hardwareIdleIndicator","hardwareEnglishWordMode","hardwareLocalApps","hardwarePassthroughApps","settingsAppearancePinned","settingsAppearancePreview","settingsHardwarePreview","aiConsent","layout","floatWidth","floatHeight","floatX","floatY","floatXFine","floatYFine")
        val saved=prefs.raw.all.filterKeys {it in keys}
        try {
            main {prefs.raw.edit().putString("mode","ZH26").putString("hardwareIdleIndicator","always")
                .putString("hardwareLocalApps",if(raw)instrumentation.targetContext.packageName else "")
                .putString("hardwarePassthroughApps","").putBoolean("aiConsent",false).putBoolean("settingsAppearancePinned",false).putBoolean("settingsAppearancePreview",false).putBoolean("settingsHardwarePreview",false).commit()}
            ActivityScenario.launch(PhraseEditorActivity::class.java).use {scenario->
                lateinit var first:View;lateinit var second:EditText;lateinit var host:FrameLayout
                lateinit var result:()->String;lateinit var focus:()->Unit
                scenario.onActivity {activity->
                    host=FrameLayout(activity)
                    first=if(raw)object:View(activity){
                        var committed=""
                        init {isFocusableInTouchMode=true;isFocusable=true}
                        override fun onCheckIsTextEditor()=true
                        override fun onCreateInputConnection(attrs:EditorInfo):InputConnection {
                            attrs.inputType=InputType.TYPE_NULL;attrs.privateImeOptions="lanxin.terminal.fixture"
                            return object:BaseInputConnection(this,true){
                                override fun commitText(text:CharSequence?,position:Int):Boolean {committed+=text.toString();return super.commitText(text,position)}
                            }
                        }
                    }.also {terminal->result={terminal.committed}}
                    else OwnEditorEditText(activity).apply {id=android.R.id.edit;inputType=InputType.TYPE_CLASS_TEXT;privateImeOptions="lanxin.peripheral.fixture";setSingleLine();isFocusableInTouchMode=true}.also {editor->result={editor.text.toString()}}
                    second=OwnEditorEditText(activity).apply {id=android.R.id.button1;inputType=InputType.TYPE_CLASS_TEXT;privateImeOptions="lanxin.peripheral.second";setSingleLine();isFocusableInTouchMode=true}
                    host.addView(first,FrameLayout.LayoutParams(-1,100).apply {topMargin=120});host.addView(second,FrameLayout.LayoutParams(-1,100).apply {topMargin=300})
                    activity.setContentView(host);activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
                    focus={first.requestFocus();activity.getSystemService(InputMethodManager::class.java).restartInput(first);activity.getSystemService(InputMethodManager::class.java).showSoftInput(first,InputMethodManager.SHOW_IMPLICIT)}
                    first.post {focus()}
                }
                waitFor("Fixture editor was not served after window focus"){first.hasWindowFocus()&&first.hasFocus()&&first.context.getSystemService(InputMethodManager::class.java).isActive(first)}
                main {first.context.getSystemService(InputMethodManager::class.java).showSoftInput(first,InputMethodManager.SHOW_IMPLICIT)}
                waitFor("Focused peripheral editor has no visible IME window"){keyboard()!=null&&keyboard()!!.context.let {(it as ModularImeService).currentInputEditorInfo?.privateImeOptions==if(raw)"lanxin.terminal.fixture"else"lanxin.peripheral.fixture"}}
                val service=main {keyboard()!!.context as ModularImeService}
                observedService=service
                waitFor("Actual native engine did not become ready"){field<Boolean>(service,"engineAvailable")&&field<Int>(service,"nativePending")==0}
                block(service,first,second,result,{main(focus)})
            }
        }finally {
            main {prefs.raw.edit().apply {keys.forEach(::remove);saved.forEach {(k,v)->when(v){is String->putString(k,v);is Boolean->putBoolean(k,v);is Int->putInt(k,v)}}}.commit()}
            if(original!=method&&original.contains('/')&&!original.any(Char::isWhitespace))shell("ime set $original")
        }
    }
    @Test fun focusHideTypeAndExplicitScreenShowHaveIndependentLifetimes()=exercise(false){service,first,second,result,focus->
        // The emulator supplies a QWERTY configuration; real physical events use this same route.
        assertTrue(press(service,KeyEvent.KEYCODE_N));assertTrue(press(service,KeyEvent.KEYCODE_I))
        waitFor("Physical spelling has no visible candidate surface"){keyboard()?.hardwareMode==true&&views(keyboard()!!).any {it.tag=="hardware_candidate_0"&&it.isShown}}
        assertTrue(press(service,KeyEvent.KEYCODE_ENTER));waitFor("Raw Enter did not reach the host"){result()=="ni"}
        main {service.requestHideSelf(0)}
        waitFor("The dismissed IME did not hide"){!service.isInputViewShown}
        println("SYNTHETIC lifecycle before H: ${describe()}")
        assertTrue(press(service,KeyEvent.KEYCODE_H))
        println("SYNTHETIC lifecycle after H: ${describe()}")
        waitFor("Typing after dismissal lost the candidate window"){keyboard()?.hardwareMode==true&&field<EngineFrame>(service,"frame").raw=="h"}
        main {
            val button=views(keyboard()!!).first {it.contentDescription=="屏幕键盘"}
            assertTrue("Screen control is not clickable",button.performClick())
            assertTrue("Screen action was ignored; viewVisible=${field<Boolean>(service,"viewVisible")}, active=${field<Boolean>(service,"active")}",field<Boolean>(service,"hardwareScreenRequested"))
            assertFalse("Screen action retained the compact root",keyboard()!!.hardwareMode)
        }
        waitFor("Explicit screen keyboard failed to open"){keyboard()?.let {!it.hardwareMode&&it.keyboardContentView.isShown}==true}
        assertTrue(press(service,KeyEvent.KEYCODE_A))
        assertFalse(main {keyboard()!!.hardwareMode})
        main {service.requestHideSelf(0)};waitFor("Explicit screen keyboard did not hide"){!service.isInputViewShown}
        assertTrue(press(service,KeyEvent.KEYCODE_B))
        waitFor("Physical typing reopened the dismissed screen keyboard"){keyboard()?.hardwareMode==true}
        main {second.requestFocus();second.context.getSystemService(InputMethodManager::class.java).showSoftInput(second,InputMethodManager.SHOW_IMPLICIT)}
        waitFor("New focused editor was not bound"){service.currentInputEditorInfo?.privateImeOptions=="lanxin.peripheral.second"}
        focus();waitFor("Refocused editor failed to restore a compact status window"){keyboard()?.hardwareMode==true&&service.currentInputEditorInfo?.privateImeOptions=="lanxin.peripheral.fixture"}
    }
    @Test fun rawTerminalWithoutCursorAnchorsStillShowsCandidatesAndCommitsChinese()=exercise(true){service,_,_,result,_->
        assertTrue(press(service,KeyEvent.KEYCODE_N));assertTrue(press(service,KeyEvent.KEYCODE_I))
        waitFor("Raw terminal spelling has no candidate window"){keyboard()?.hardwareMode==true&&field<Int>(service,"nativePending")==0&&field<EngineFrame>(service,"frame").raw=="ni"&&views(keyboard()!!).any {it.tag=="hardware_candidate_0"&&it.isShown}}
        main {
            val root=keyboard()!!;val menu=views(root).first {it.tag=="hardware_candidate_menu"}
            val origin=IntArray(2);menu.getLocationOnScreen(origin)
            assertTrue(origin[0]>=0&&origin[1]>=0);assertTrue(menu.width>0&&menu.height>0)
        }
        assertTrue(press(service,KeyEvent.KEYCODE_SPACE));waitFor("Raw terminal did not accept an actual Chinese commit"){result().isNotEmpty()&&result().any {it.code>127}}
    }
    @Test fun changingWordModeInSettingsUpdatesTheIdleControlAndFinalizesOnlyOnce()=exercise(false){service,_,_,result,_->
        val prefs=AppPrefs(instrumentation.targetContext)
        main {keyboard()!!.action("hardware_language");prefs.put("hardwareEnglishWordMode",true)}
        waitFor("Settings word switch did not update the real menu"){views(keyboard()!!).any {it.tag=="hardware_word"&&it.isSelected}}
        assertTrue(press(service,KeyEvent.KEYCODE_H));assertTrue(press(service,KeyEvent.KEYCODE_E))
        waitFor("English word spelling did not appear"){field<EngineFrame>(service,"frame").raw=="he"}
        main {prefs.put("hardwareEnglishWordMode",false)}
        waitFor("Disabling word mode failed to finalize its owned composition"){field<EngineFrame>(service,"frame").raw.isEmpty()&&result()=="he"}
        assertTrue(press(service,KeyEvent.KEYCODE_A));assertEquals("hea",main(result))
    }
    @Test fun floatingHandleAndResizeGripReceiveRealWindowTouches()=exercise(false){_,_,_,_,_->
        val prefs=AppPrefs(instrumentation.targetContext)
        main {
            prefs.raw.edit().putString("layout","floating").putInt("floatWidth",70).putInt("floatHeight",100).putInt("floatX",50).putInt("floatY",0).remove("floatXFine").remove("floatYFine").commit()
            keyboard()!!.action("hardware_screen")
        }
        waitFor("Floating software surface did not open"){keyboard()?.let {it.floatingMode&&it.keyboardContentView.isShown&&it.keyboardContentView.width>300&&views(it).any {v->v.contentDescription?.toString()?.startsWith("浮动键盘把手")==true&&v.width>0&&v.height>0}}==true}
        fun bounds(v:View)=Rect().also {r->val p=IntArray(2);v.getLocationOnScreen(p);r.set(p[0],p[1],p[0]+v.width,p[1]+v.height)}
        fun control(label:String)=main {views(keyboard()!!).first {it.contentDescription?.toString()?.startsWith(label)==true}}
        fun drag(view:View,dx:Int,dy:Int){
            val origin=main {bounds(view)};val down=SystemClock.uptimeMillis()
            for(n in 0..6){
                val action=when(n){0->MotionEvent.ACTION_DOWN;6->MotionEvent.ACTION_UP;else->MotionEvent.ACTION_MOVE}
                val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,origin.exactCenterX()+dx*n/6,origin.exactCenterY()+dy*n/6,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
                try {assertTrue(instrumentation.uiAutomation.injectInputEvent(event,true))}finally{event.recycle()}
                SystemClock.sleep(25)
            }
        }
        val handle=control("浮动键盘把手");val start=main {bounds(handle)}
        drag(handle,80,-100)
        waitFor("Actual window drag did not move the keyboard"){bounds(handle).top<start.top-40&&bounds(handle).left>start.left+30}
        val resize=control("拖动调整浮动键盘");val width=main {keyboard()!!.keyboardContentView.width}
        drag(resize,100,45)
        waitFor("Actual resize grip did not resize the keyboard"){keyboard()!!.keyboardContentView.width>width+30}
        main {
            val root=keyboard()!!;val grip=Rect();root.offsetDescendantRectToMyCoords(resize,grip.apply {set(0,0,resize.width,resize.height)})
            assertTrue("Resize grip left the IME touch region",root.touchRegion().contains(grip.centerX(),grip.centerY()))
        }
        instrumentation.uiAutomation.takeScreenshot()?.let {bitmap->try {
            val folder=java.io.File(instrumentation.targetContext.cacheDir,"hardware-window").apply {mkdirs()}
            java.io.File(folder,"${bitmap.width}x${bitmap.height}-floating-window.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
        }finally{bitmap.recycle()}}
    }
}

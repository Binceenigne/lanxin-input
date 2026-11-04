package me.djyx.modularime

import android.os.SystemClock
import android.view.*
import android.view.inspector.WindowInspector
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.EngineFrame
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.ui.KeyboardRoot
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

/** Opt-in, fresh emulator Termux only. Prepare cat > $TMPDIR/lanxin-ime-external.txt
 * before running; never reads terminal scrollback or arbitrary files. */
@RunWith(AndroidJUnit4::class)
class TermuxCompatibilityTest {
    private val i get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {val r=AtomicReference<T>();i.runOnMainSync {r.set(block())};return r.get()}
    private fun views(v:View):Sequence<View> = sequence {yield(v);if(v is ViewGroup)for(n in 0 until v.childCount)yieldAll(views(v.getChildAt(n)))}
    private fun service()=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).filterIsInstance<KeyboardRoot>().mapNotNull {it.context as? ModularImeService}.firstOrNull {it.currentInputEditorInfo?.packageName=="com.termux"}
    private fun frame(s:ModularImeService)=ModularImeService::class.java.getDeclaredField("frame").apply {isAccessible=true}.get(s) as EngineFrame
    private fun shell(command:String)=i.uiAutomation.executeShellCommand(command).use {android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()}
    private fun press(s:ModularImeService,code:Int) {
        assertTrue("External editor ownership changed",main {service()===s})
        val now=SystemClock.uptimeMillis();val down=KeyEvent(now,now,KeyEvent.ACTION_DOWN,code,0,0,0,0,0,InputDevice.SOURCE_KEYBOARD)
        assertTrue(i.uiAutomation.injectInputEvent(down,true));assertTrue(i.uiAutomation.injectInputEvent(KeyEvent.changeAction(down,KeyEvent.ACTION_UP),true))
    }
    @Test fun actualTermuxReceivesTheChosenChineseWord(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("externalTerminal")=="true")
        val prefs=me.djyx.modularime.data.AppPrefs(i.targetContext)
        val keys=setOf("mode","hardwareLocalApps","hardwarePassthroughApps","hardwareIdleIndicator")
        val saved=prefs.raw.all.filterKeys {it in keys}
        try {
        main {prefs.raw.edit().putString("mode","ZH26").putString("hardwareLocalApps","com.termux\ncom.termux.x11").putString("hardwarePassthroughApps","").putString("hardwareIdleIndicator","always").commit()}
        // Starting instrumentation force-stops its target IME process. Rebind it
        // explicitly while leaving the already prepared external terminal alive.
        shell("ime set com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME")
        shell("ime set me.djyx.modularime/.ime.ModularImeService")
        shell("am start -W -n com.termux/.app.TermuxActivity")
        shell("input tap 250 400")
        val started=SystemClock.uptimeMillis();val deadline=started+18000
        var current:ModularImeService?=null
        var requestedKeyboard=false
        while(current==null&&SystemClock.uptimeMillis()<deadline){
            current=main {service()}
            // Termux can deliberately disable Android's input connection with a
            // physical keyboard attached. Use its own documented keyboard entry.
            if(current==null&&!requestedKeyboard&&SystemClock.uptimeMillis()-started>1500){shell("input keycombination 113 57 39");requestedKeyboard=true}
            SystemClock.sleep(30)
        }
        val s=current?:error("No bound Termux input surface")
        fun summary()=main {"type=${s.currentInputEditorInfo?.inputType}, frame=${frame(s).raw}, candidates=${frame(s).candidates.take(2).map {it.text}}, shown=${s.isInputViewShown}"}
        val engine=ModularImeService::class.java.getDeclaredField("engineAvailable").apply {isAccessible=true}
        while(!main {engine.getBoolean(s)}&&SystemClock.uptimeMillis()<deadline)SystemClock.sleep(40)
        assertTrue("Actual terminal did not start its native engine",main {engine.getBoolean(s)})
        for(code in listOf(KeyEvent.KEYCODE_N,KeyEvent.KEYCODE_I,KeyEvent.KEYCODE_H,KeyEvent.KEYCODE_A,KeyEvent.KEYCODE_O))press(s,code)
        var ready=false
        while(SystemClock.uptimeMillis()<deadline){if(main {frame(s).raw=="nihao"&&frame(s).candidates.firstOrNull()?.text=="你好"}){ready=true;break};SystemClock.sleep(40)}
        assertTrue("Real terminal did not decode: ${summary()}",ready)
        println("SYNTHETIC Termux before confirmation: ${summary()}")
        press(s,KeyEvent.KEYCODE_SPACE)
        val confirmedDeadline=SystemClock.uptimeMillis()+5000
        while(main {frame(s).raw.isNotEmpty()}&&SystemClock.uptimeMillis()<confirmedDeadline)SystemClock.sleep(30)
        println("SYNTHETIC Termux after confirmation: ${summary()}")
        press(s,KeyEvent.KEYCODE_ENTER)
        var bytes=byteArrayOf();val writeDeadline=SystemClock.uptimeMillis()+5000
        while(SystemClock.uptimeMillis()<writeDeadline){bytes=shell("run-as com.termux cat files/usr/tmp/lanxin-ime-external.txt");if(bytes.isNotEmpty())break;SystemClock.sleep(100)}
        assertEquals("Actual terminal byte stream differs; ${summary()}","你好\n",bytes.toString(Charsets.UTF_8))
        }finally {main {prefs.raw.edit().apply {keys.forEach(::remove);saved.forEach {(k,v)->if(v is String)putString(k,v)}}.commit()}}
    }
}

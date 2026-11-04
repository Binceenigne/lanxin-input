package me.djyx.modularime

import android.graphics.Rect
import android.os.SystemClock
import android.view.*
import android.view.inspector.WindowInspector
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.settings.PhraseEditorActivity
import me.djyx.modularime.ui.KeyboardRoot
import me.djyx.modularime.ui.OwnEditorEditText
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/** Actual Activity + IME windows and framework CursorAnchorInfo. Synthetic input only;
 * key events enter the same service route as physical keys, without an external keyboard. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion=33)
class HardwareAnchorWindowTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {val result=AtomicReference<T>();instrumentation.runOnMainSync {result.set(block())};return result.get()}
    private fun views(v:View):Sequence<View> = sequence {yield(v);if(v is ViewGroup)for(i in 0 until v.childCount)yieldAll(views(v.getChildAt(i)))}
    private fun keyboard()=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).filterIsInstance<KeyboardRoot>().firstOrNull {it.isShown&&it.context is ModularImeService}
    private fun waitFor(label:String,ready:()->Boolean){val deadline=SystemClock.uptimeMillis()+15000;while(SystemClock.uptimeMillis()<deadline){if(main(ready))return;SystemClock.sleep(40)};fail(label)}
    private fun physical(code:Int){main {val service=keyboard()!!.context as ModularImeService;val t=SystemClock.uptimeMillis();for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP)){val event=KeyEvent(t,t,action,code,0,0,0,0,0,InputDevice.SOURCE_KEYBOARD);if(action==KeyEvent.ACTION_DOWN)assertTrue(service.onKeyDown(code,event))else service.onKeyUp(code,event)}}}
    private fun rect(v:View):Rect {val p=IntArray(2);v.getLocationOnScreen(p);return Rect(p[0],p[1],p[0]+v.width,p[1]+v.height)}
    private fun rectJson(r:Rect)=JSONArray(listOf(r.left,r.top,r.right,r.bottom))

    @Test fun stripFollowsFrameworkCaretAndWindowChanges()=exercise("strip")
    @Test fun cardFollowsFrameworkCaretAndWindowChanges()=exercise("card")
    private fun exercise(style:String){
        val prefs=AppPrefs(instrumentation.targetContext)
        val keys=setOf("mode","aiConsent","learning","hardwareIdleIndicator","hardwareLayout","hardwareStripMaxWidth","hardwareCardMaxWidth")
        val saved=prefs.raw.all.filterKeys {it in keys}
        val evidence=JSONArray()
        val directory=File(instrumentation.targetContext.cacheDir,"hardware-window").apply {mkdirs()}
        try {
            main {prefs.raw.edit().putString("mode","ZH26").putBoolean("aiConsent",false).putBoolean("learning",false)
                .putString("hardwareIdleIndicator","always").putString("hardwareLayout",style).putInt("hardwareCardMaxWidth",240).putInt("hardwareStripMaxWidth",240).commit()}
            ActivityScenario.launch(PhraseEditorActivity::class.java).use {scenario->
                lateinit var editor:OwnEditorEditText
                lateinit var host:FrameLayout
                scenario.onActivity {activity->
                    host=FrameLayout(activity).apply {setBackgroundColor(0xfff4f5fa.toInt())}
                    editor=OwnEditorEditText(activity).apply {id=android.R.id.edit;inputType=android.text.InputType.TYPE_CLASS_TEXT;privateImeOptions="lanxin.hardware.fixture";isFocusableInTouchMode=true;setSingleLine();gravity=Gravity.CENTER_VERTICAL;setPadding(12,0,12,0);textSize=18f;setBackgroundColor(0xffffffff.toInt());hint="Synthetic peripheral test"}
                    host.addView(editor,FrameLayout.LayoutParams(-1,(64*activity.resources.displayMetrics.density).toInt()).apply {gravity=Gravity.BOTTOM;bottomMargin=(24*activity.resources.displayMetrics.density).toInt()})
                    activity.setContentView(host);activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
                    editor.requestFocus();editor.post {activity.getSystemService(InputMethodManager::class.java).showSoftInput(editor,InputMethodManager.SHOW_IMPLICIT)}
                }
                waitFor("Fixture window not focused and served"){editor.hasWindowFocus()&&editor.context.getSystemService(InputMethodManager::class.java).isActive(editor)}
                scenario.onActivity {editor.requestFocus();it.getSystemService(InputMethodManager::class.java).showSoftInput(editor,InputMethodManager.SHOW_IMPLICIT)}
                waitFor("IME window not visible"){keyboard()!=null}
                waitFor("The replacement host editor and real Rime engine are not ready") {
                    val ime=keyboard()!!.context as ModularImeService
                    ime.currentInputEditorInfo?.privateImeOptions=="lanxin.hardware.fixture"&&
                        ModularImeService::class.java.getDeclaredField("engineAvailable").apply {isAccessible=true}.getBoolean(ime)&&
                        ModularImeService::class.java.getDeclaredField("nativePending").apply {isAccessible=true}.getInt(ime)==0
                }
                main {prefs.raw.edit().putString("hardwareIdleIndicator","hidden").commit()}
                fun menu()=views(keyboard()!!).first {it.tag=="hardware_candidate_menu"}
                fun settle(){waitFor("No actual hardware candidate window"){keyboard()?.let {views(it).any {v->v.tag=="hardware_candidate_0"&&v.isShown}}==true};SystemClock.sleep(400)}
                fun geometry(label:String)=main {
                    val root=keyboard()!!;val menu=views(root).first {it.tag=="hardware_candidate_menu"};val box=rect(editor)
                    val caret=Rect(box.left+editor.totalPaddingLeft+editor.layout.getPrimaryHorizontal(editor.selectionEnd).toInt()-editor.scrollX,
                        box.top+editor.totalPaddingTop+editor.layout.getLineTop(0)-editor.scrollY,0,
                        box.top+editor.totalPaddingTop+editor.layout.getLineBottom(0)-editor.scrollY)
                    caret.right=caret.left+1
                    val window=root.rootView;val origin=rect(window);val bars=window.rootWindowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    val safe=Rect(origin.left+bars.left,origin.top+bars.top,origin.right-bars.right,origin.bottom-bars.bottom)
                    JSONObject().put("case",label).put("style",style).put("root",rectJson(rect(root))).put("safe",rectJson(safe))
                        .put("menu",rectJson(rect(menu))).put("editor",rectJson(box)).put("caret",rectJson(caret))
                }
                val screen=main {"${host.width}x${host.height}"}
                fun capture(label:String,above:Boolean?=null){
                    val sample=geometry(label);evidence.put(sample);File(directory,"$screen-$style.json").writeText(evidence.toString(2))
                    val m=sample.getJSONArray("menu");val c=sample.getJSONArray("caret");val safe=sample.getJSONArray("safe")
                    val e=sample.getJSONArray("editor")
                    assertTrue("Menu left safe bounds: $sample",m.getInt(0)>=safe.getInt(0)&&m.getInt(1)>=safe.getInt(1)&&m.getInt(2)<=safe.getInt(2)&&m.getInt(3)<=safe.getInt(3))
                    assertTrue("Menu covers caret: $sample",m.getInt(3)<=c.getInt(1)||m.getInt(1)>=c.getInt(3))
                    assertTrue("Menu covers the compact editor: $sample",m.getInt(3)<=e.getInt(1)||m.getInt(1)>=e.getInt(3))
                    if(above==true)assertTrue("Bottom menu must appear above: $sample",m.getInt(3)<=c.getInt(1))
                    if(above==false)assertTrue("Top/middle menu must appear below: $sample",m.getInt(1)>=c.getInt(3))
                    instrumentation.uiAutomation.takeScreenshot()?.let {bitmap->try {File(directory,"$screen-$style-$label.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}}finally {bitmap.recycle()}}
                }
                fun position(where:String){scenario.onActivity {
                    val d=it.resources.displayMetrics.density
                    val safe=host.rootWindowInsets.getInsets(WindowInsets.Type.systemBars())
                    editor.layoutParams=FrameLayout.LayoutParams(-1,(48*d).toInt()).apply {
                        topMargin=when(where){"top"->safe.top+(12*d).toInt();"middle"->host.height/2;else->host.height-safe.bottom-(60*d).toInt()}
                    }
                };SystemClock.sleep(400)}
                position("bottom");physical(KeyEvent.KEYCODE_N);physical(KeyEvent.KEYCODE_I);settle();capture("bottom-left",true)
                position("top");settle();capture("top-left",false)
                position("middle");settle();capture("middle-left")
                // Same framework anchor, but an IME ancestor/window origin moves with no new
                // host cursor event. Cached IME-local coordinates are wrong by exactly this shift.
                val before=main {rect(menu())}
                main {keyboard()!!.translationY=48f}
                SystemClock.sleep(300)
                val shifted=main {rect(menu())}
                assertEquals("A moved IME origin moved the menu away from its screen caret",before,shifted)
                capture("ime-origin-moved")
                main {keyboard()!!.translationY=0f};SystemClock.sleep(300)
                // Move the actual host cursor to the right edge and start a fresh composition.
                physical(KeyEvent.KEYCODE_ESCAPE)
                scenario.onActivity {editor.setText("abcdefghij ".repeat(16));editor.setSelection(editor.length())}
                SystemClock.sleep(300);physical(KeyEvent.KEYCODE_N);physical(KeyEvent.KEYCODE_I);settle();capture("middle-right")
                position("bottom");settle();capture("bottom-right",true)
                // Resize/reposition the real host window without replacing the IME or injecting anchors.
                scenario.onActivity {it.window.setGravity(Gravity.CENTER);it.window.setLayout((host.width*.8f).toInt(),(host.height*.65f).toInt())}
                SystemClock.sleep(600);position("bottom");settle();capture("host-window-resized")
                physical(KeyEvent.KEYCODE_ENTER)
                waitFor("Confirmed candidates remained touchable"){keyboard()?.let {!(it.context as ModularImeService).isInputViewShown||it.touchRegion().isEmpty}?:true}
            }
        }finally {
            main {prefs.raw.edit().apply {keys.forEach(::remove);saved.forEach {(k,v)->when(v){is String->putString(k,v);is Boolean->putBoolean(k,v);is Int->putInt(k,v)}}}.commit()}
        }
    }
}

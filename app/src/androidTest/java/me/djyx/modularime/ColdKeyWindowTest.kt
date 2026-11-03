package me.djyx.modularime

import android.content.Intent
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.EngineFrame
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.ui.KeyboardRoot
import me.djyx.modularime.ui.KeyView
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

/** Fresh instrumentation process; actual IME window, live key bounds, synthetic host only. */
@RunWith(AndroidJUnit4::class)
class ColdKeyWindowTest {
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {val result=AtomicReference<T>();inst.runOnMainSync {result.set(block())};return result.get()}
    private fun views(view:View):Sequence<View> = sequence {yield(view);if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(views(view.getChildAt(i)))}
    private fun root()=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).filterIsInstance<KeyboardRoot>().firstOrNull {it.isShown&&it.context is ModularImeService}
    @Suppress("UNCHECKED_CAST") private fun <T> field(service:ModularImeService,name:String)=ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.get(service) as T
    private fun waitFor(label:String,check:()->Boolean){val end=SystemClock.uptimeMillis()+30000;while(SystemClock.uptimeMillis()<end){if(main(check))return;SystemClock.sleep(5)};fail(label)}
    private fun tap(action:String){
        val point=main {
            val root=checkNotNull(root());check((root.context as ModularImeService).currentInputEditorInfo?.packageName==inst.context.packageName)
            val key=views(root).filterIsInstance<KeyView>().first {it.spec.action==action&&it.isShown&&it.width>0}
            IntArray(2).also(key::getLocationOnScreen).let {it[0]+key.width/2f to it[1]+key.height/2f}
        }
        val injection=android.app.UiAutomation::class.java.getDeclaredMethod("injectInputEvent",InputEvent::class.java,Boolean::class.javaPrimitiveType,Boolean::class.javaPrimitiveType)
        val down=SystemClock.uptimeMillis()
        for(kind in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
            val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),kind,point.first,point.second,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
            try {assertEquals(true,injection.invoke(inst.uiAutomation,event,true,false))}finally{event.recycle()}
            if(kind==MotionEvent.ACTION_DOWN)SystemClock.sleep(12)
        }
    }
    @Test fun actualColdWindowKeepsFirstKeyWithoutEngineWarmup(){
        assumeTrue("Explicit isolated synthetic-host window replay",InstrumentationRegistry.getArguments().getString("coldWindow")=="true")
        val prefs=AppPrefs(inst.targetContext)
        val settings=mapOf<String,Any>("mode" to "ZH26","animations" to false,"haptic" to false,"sound" to false,"aiConsent" to false,"settingsAppearancePinned" to false,"settingsPreviewTour" to false)
        val saved=prefs.raw.all.filterKeys {it in settings}
        try {
            prefs.raw.edit().apply {settings.forEach {(key,value)->when(value){is Boolean->putBoolean(key,value);is String->putString(key,value)}}}.commit()
            inst.context.startActivity(Intent().setClassName(inst.context.packageName,"me.djyx.modularime.ImeHostActivity")
                .putExtra("syntheticCorrectionAudit",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            // Layout readiness only. There is deliberately no sleep for dictionary/engine readiness.
            waitFor("Native synthetic-editor keyboard not shown"){
                root()?.let {r->(r.context as ModularImeService).currentInputEditorInfo?.packageName==inst.context.packageName&&views(r).filterIsInstance<KeyView>().any {it.spec.action=="w"&&it.width>0}}==true
            }
            "woaini".forEach {tap(it.toString())}
            waitFor("Native commands did not drain"){root()?.let {field<Int>(it.context as ModularImeService,"nativePending")==0}==true}
            main {assertEquals("woaini",field<EngineFrame>(root()!!.context as ModularImeService,"frame").raw)}
            tap("enter")
            waitFor("Raw Enter did not reach the synthetic host"){
                root()?.let {field<CommitController>(it.context as ModularImeService,"writer").context(40)=="woaini"}==true
            }
        }finally{
            prefs.raw.edit().apply {settings.keys.forEach(::remove);saved.forEach {(key,value)->when(value){is Boolean->putBoolean(key,value);is String->putString(key,value)}}}.commit()
        }
    }
}

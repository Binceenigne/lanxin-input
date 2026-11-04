package me.djyx.modularime

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.settings.MainActivity
import me.djyx.modularime.settings.ResourcePreparation
import me.djyx.modularime.ui.GlobalInkArea
import me.djyx.modularime.ui.InkCanvas
import me.djyx.modularime.ui.KeyboardRoot
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

/** Opt-in real downloaded recognizer, actual native IME and framework editor. No model
 * output is injected. The synthetic pen path checks lifecycle, not human accuracy. */
@RunWith(AndroidJUnit4::class)
class ActualHandwritingFlowTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {val value=AtomicReference<T>();instrumentation.runOnMainSync {value.set(block())};return value.get()}
    private fun views(view:View):Sequence<View> = sequence {yield(view);if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(views(view.getChildAt(i)))}
    private fun root():KeyboardRoot?=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).filterIsInstance<KeyboardRoot>().singleOrNull {it.isShown&&it.context is ModularImeService}
    private fun ime()=root()!!.context as ModularImeService
    private fun <T> field(name:String):T {
        @Suppress("UNCHECKED_CAST")
        return ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.get(ime()) as T
    }
    private fun waitFor(message:String,timeout:Long=15000,check:()->Boolean){
        val deadline=SystemClock.uptimeMillis()+timeout
        while(SystemClock.uptimeMillis()<deadline){if(main(check))return;SystemClock.sleep(15)}
        fail(message)
    }
    private fun stroke(target:View,x1:Float,y1:Float,x2:Float,y2:Float){
        val down=SystemClock.uptimeMillis()
        for(i in 0..9){
            main {
                val action=when(i){0->MotionEvent.ACTION_DOWN;9->MotionEvent.ACTION_UP;else->MotionEvent.ACTION_MOVE}
                val x=x1+(x2-x1)*i/9;val y=y1+(y2-y1)*i/9
                val event=if(InstrumentationRegistry.getArguments().getString("stylusReplay")=="true")
                    MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,1,
                        arrayOf(MotionEvent.PointerProperties().apply {id=9;toolType=MotionEvent.TOOL_TYPE_STYLUS}),
                        arrayOf(MotionEvent.PointerCoords().apply {this.x=x;this.y=y;pressure=.6f;size=.1f}),
                        0,0,1f,1f,-1,0,android.view.InputDevice.SOURCE_STYLUS,0)
                    else MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0)
                try{assertTrue(target.dispatchTouchEvent(event))}finally{event.recycle()}
            }
            SystemClock.sleep(20)
        }
    }
    private fun ten(target:View){
        val size=main {target.width.toFloat() to target.height.toFloat()}
        val split=InstrumentationRegistry.getArguments().getString("splitReplay")=="true"
        stroke(target,size.first*(if(split).08f else .18f),size.second*.30f,size.first*(if(split).38f else .78f),size.second*.30f)
        stroke(target,size.first*(if(split).23f else .48f),size.second*.10f,size.first*(if(split).23f else .48f),size.second*.56f)
    }
    @Test fun downloadedInkAutoPreviewReplacesByTouchAndQuickGestureCompletes(){
        assumeTrue("Run the downloaded real handwriting replay explicitly",InstrumentationRegistry.getArguments().getString("actualInkReplay")=="true")
        val context=instrumentation.targetContext;val prefs=AppPrefs(context)
        val keys=setOf("onboardingVersion","aiConsent","learning","mode","globalHandwriting","stylusQuickInk","keyGapHorizontalDp","keyGapVerticalDp","layout")
        val saved=prefs.raw.all.filterKeys {it in keys}
        val stylus=InstrumentationRegistry.getArguments().getString("stylusReplay")=="true"
        var scenario:ActivityScenario<*>?=null
        try {
            main {prefs.raw.edit().putInt("onboardingVersion",2).putBoolean("aiConsent",false).putBoolean("learning",false).putString("mode","ZH26").putBoolean("globalHandwriting",true).putBoolean("stylusQuickInk",true).commit()}
            if(InstrumentationRegistry.getArguments().getString("spacingReplay")=="true")main {prefs.raw.edit().putInt("keyGapHorizontalDp",6).putInt("keyGapVerticalDp",5).commit()}
            if(InstrumentationRegistry.getArguments().getString("splitReplay")=="true")main {prefs.put("layout","split")}
            if(stylus)instrumentation.context.startActivity(Intent().setClassName(instrumentation.context.packageName,"me.djyx.modularime.ImeHostActivity")
                .putExtra("syntheticCorrectionAudit",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            else scenario=ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).putExtra("page","appearance").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitFor("The real preview editor did not connect"){root()!=null&&
                (if(stylus)ime().currentInputEditorInfo?.packageName==instrumentation.context.packageName else ime().currentInputEditorInfo?.privateImeOptions=="lanxin.settings.preview")&&
                field<Boolean>("engineAvailable")&&field<Int>("nativePending")==0}
            main {if(root()!!.hardwareMode)root()!!.action("hardware_screen")}
            waitFor("Explicit software keyboard did not open"){root()?.hardwareMode==false&&root()?.keyboardContentView?.isShown==true}
            waitFor("Chinese handwriting model is not installed; no fabricated fallback is allowed"){ResourcePreparation.inkJson().optBoolean("zh-Hans")}
            val before=main {field<CommitController>("writer").context(400)}
            main {root()!!.action("ink_half")}
            waitFor("The handwriting tool did not open"){root()?.panel=="ink"&&field<InkCanvas?>("inkCanvas")?.isShown==true}
            val canvas=main {field<InkCanvas>("inkCanvas")};ten(canvas)
            waitFor("The actual recognizer did not auto-preview its first candidate"){
                val words=field<List<String>>("inkSpelling")
                words.size>=2&&canvas.hasPreview&&field<CommitController>("writer").composing==words.first()
            }
            if(stylus)main {assertTrue("The fixed two-stroke pen cross did not recall 十",field<List<String>>("inkSpelling").contains("十"))}
            val alternative=main {field<List<String>>("inkSpelling")[1]}
            val candidate=main {views(root()!!).filterIsInstance<TextView>().first {it.isShown&&it.text.toString()==alternative}}
            val down=SystemClock.uptimeMillis()
            main {for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,candidate.width/2f,candidate.height/2f,0)
                try{candidate.dispatchTouchEvent(event)}finally{event.recycle()}
            }}
            waitFor("The actual candidate touch did not replace the auto-preview"){
                field<CommitController>("writer").composing.isEmpty()&&field<CommitController>("writer").context(400)==before+alternative
            }
            main {root()!!.action("backspace");root()!!.action("back_panel")}
            waitFor("Returning from handwriting did not restore the keyboard"){root()?.panel==""&&views(root()!!).filterIsInstance<GlobalInkArea>().any()&&field<Int>("nativePending")==0}
            if(stylus){
                main {root()!!.action("ink_full")}
                waitFor("Full-screen stylus canvas did not open"){root()?.panel=="ink"&&field<InkCanvas?>("inkCanvas")?.isShown==true}
                val full=main {field<InkCanvas>("inkCanvas")};ten(full)
                waitFor("Full-screen pen strokes did not reach the downloaded recognizer"){full.hasPreview&&field<List<String>>("inkSpelling").isNotEmpty()}
                val text=main {field<CommitController>("writer").composing}
                main {root()!!.action("back_panel")}
                waitFor("Full-screen handwriting did not finish"){root()?.panel==""&&field<CommitController>("writer").composing.isEmpty()}
                main {assertTrue(field<CommitController>("writer").context(400).endsWith(text))}
            }
            val area=main {views(root()!!).filterIsInstance<GlobalInkArea>().single()}
            ten(area)
            waitFor("Quick handwriting disappeared before real recognition completed"){
                field<InkCanvas?>("globalInk")?.hasPreview==true&&field<CommitController>("writer").composing.isNotEmpty()
            }
            waitFor("Quick handwriting did not automatically close and finalize",5000){field<InkCanvas?>("globalInk")==null&&field<CommitController>("writer").composing.isEmpty()}
            main {
                assertTrue("The quick gesture leaked alphabet key taps",field<CommitController>("writer").context(400).removePrefix(before).none {it in 'a'..'z'})
                root()!!.action("backspace")
            }
            instrumentation.sendStatus(2,Bundle().apply {putString("stream","ACTUAL_INK_FLOW autoPreview=true alternativeTouch=true quickFinalized=true\n")})
        }finally {
            scenario?.close()
            main {val edit=prefs.raw.edit();(keys-saved.keys).forEach(edit::remove);saved.forEach {(key,value)->when(value){is Boolean->edit.putBoolean(key,value);is Int->edit.putInt(key,value);is String->edit.putString(key,value)}};edit.commit()}
        }
    }
}

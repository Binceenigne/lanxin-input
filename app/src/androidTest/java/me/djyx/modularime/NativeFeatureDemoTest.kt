package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.text.Editable
import android.text.Selection
import android.text.SpannableStringBuilder
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.NativeDemoScope
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.NativeFeatureDemo
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/** Scripted text is explicitly demonstration data, never a model/recognizer accuracy fixture. */
@RunWith(AndroidJUnit4::class)
class NativeFeatureDemoTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private class Editor(context:Context,initial:String):BaseInputConnection(View(context),true){
        val text=SpannableStringBuilder(initial).apply {Selection.setSelection(this,length)}
        var mutations=0
        override fun getEditable():Editable=text
        override fun commitText(value:CharSequence?,newCursorPosition:Int):Boolean {mutations++;return super.commitText(value,newCursorPosition)}
        override fun setComposingText(value:CharSequence?,newCursorPosition:Int):Boolean {mutations++;return super.setComposingText(value,newCursorPosition)}
        override fun finishComposingText():Boolean {mutations++;return super.finishComposingText()}
        override fun setSelection(start:Int,end:Int):Boolean {mutations++;return super.setSelection(start,end)}
        override fun deleteSurroundingText(beforeLength:Int,afterLength:Int):Boolean {mutations++;return super.deleteSurroundingText(beforeLength,afterLength)}
        override fun getExtractedText(request:ExtractedTextRequest?,flags:Int)=ExtractedText().apply {
            text=this@Editor.text.toString();startOffset=0;partialStartOffset=-1;partialEndOffset=-1
            selectionStart=Selection.getSelectionStart(this@Editor.text);selectionEnd=Selection.getSelectionEnd(this@Editor.text)
        }
    }
    private fun main(block:()->Unit)=instrumentation.runOnMainSync(block)
    private fun writer(demo:NativeFeatureDemo)=NativeFeatureDemo::class.java.getDeclaredField("writer").apply {isAccessible=true}.get(demo) as CommitController
    private fun layout(demo:NativeFeatureDemo){val root=demo.view;repeat(2){root.measure(View.MeasureSpec.makeMeasureSpec(demo.keyboard.dp(360),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(demo.keyboard.dp(900),View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}}
    @Test fun completionAutomaticallyRefreshesAdoptsAndDiscardsWithoutChangingSavedSettings(){
        val base=instrumentation.targetContext;val name="native-demo-${UUID.randomUUID()}"
        val context=object:ContextWrapper(base){override fun getSharedPreferences(ignored:String,mode:Int)=base.getSharedPreferences(name,mode)}
        lateinit var demo:NativeFeatureDemo;lateinit var editor:Editor;lateinit var prefs:AppPrefs;lateinit var feedback:Feedback;var saved:Map<String,*> = emptyMap<String,Any?>();val latest=AtomicReference<NativeFeatureDemo.State>()
        main {
            editor=Editor(context,"");prefs=AppPrefs(context).apply {put("animations",false);put("haptic",false);put("sound",false);put("aiConsent",true);put("learning",true)};saved=prefs.raw.all.toMap();feedback=Feedback(context,prefs)
            val info=EditorInfo().apply {packageName=base.packageName;privateImeOptions=NativeDemoScope.EDITOR_OPTIONS;inputType=1}
            demo=NativeFeatureDemo(context,prefs,feedback,1,{info},{editor},{true},{latest.set(it);layout(demo)},{})
            layout(demo);assertTrue(demo.play("completion"))
        }
        try {
            val deadline=SystemClock.uptimeMillis()+15000
            while(SystemClock.uptimeMillis()<deadline&&latest.get()?.completed!=true)SystemClock.sleep(40)
            main {
                assertEquals(true,latest.get()?.completed);assertFalse(demo.active)
                assertEquals("今天想去公园散步，晒晒太阳。",editor.text.toString())
                assertEquals(saved,prefs.raw.all);assertEquals(latest.get().stepCount,latest.get().stepIndex)
                assertTrue(latest.get().status.contains("预设演示"));assertTrue(latest.get().status.contains("不联网"))
            }
        }finally {main {demo.dispose();feedback.close();base.deleteSharedPreferences(name)}}
    }
    @Test fun editorReplacementStopsPlaybackBeforeItCanWriteToTheNewConnection(){
        val base=instrumentation.targetContext;val name="native-demo-scope-${UUID.randomUUID()}"
        val context=object:ContextWrapper(base){override fun getSharedPreferences(ignored:String,mode:Int)=base.getSharedPreferences(name,mode)}
        lateinit var demo:NativeFeatureDemo;lateinit var feedback:Feedback;lateinit var foreign:Editor;var current:InputConnection?=null;val latest=AtomicReference<NativeFeatureDemo.State>()
        main {
            val own=Editor(context,"");foreign=Editor(context,"外部用户文字");current=own
            val prefs=AppPrefs(context).apply {put("animations",false);put("haptic",false);put("sound",false)};feedback=Feedback(context,prefs)
            val info=EditorInfo().apply {packageName=base.packageName;privateImeOptions=NativeDemoScope.EDITOR_OPTIONS;inputType=1}
            demo=NativeFeatureDemo(context,prefs,feedback,2,{info},{current},{true},{
                latest.set(it);layout(demo);if(it.stepIndex==2)current=foreign
            },{})
            layout(demo);assertTrue(demo.play("completion"))
        }
        try {
            val deadline=SystemClock.uptimeMillis()+6000
            while(SystemClock.uptimeMillis()<deadline&&latest.get()?.active!=false)SystemClock.sleep(40)
            main {assertFalse(demo.active);assertEquals("外部用户文字",foreign.text.toString());assertFalse(latest.get().completed)}
        }finally {main {demo.dispose();feedback.close();base.deleteSharedPreferences(name)}}
    }
    @Test fun revokedPlaybackGenerationStillDiscardsOnlyItsUnacceptedOwnedComposition(){
        val base=instrumentation.targetContext;val name="native-demo-cleanup-${UUID.randomUUID()}"
        val context=object:ContextWrapper(base){override fun getSharedPreferences(ignored:String,mode:Int)=base.getSharedPreferences(name,mode)}
        lateinit var demo:NativeFeatureDemo;lateinit var feedback:Feedback;lateinit var own:Editor;var allowed=true
        main {
            own=Editor(context,"");val prefs=AppPrefs(context);feedback=Feedback(context,prefs)
            val info=EditorInfo().apply {packageName=base.packageName;fieldId=7;privateImeOptions=NativeDemoScope.EDITOR_OPTIONS;inputType=1}
            demo=NativeFeatureDemo(context,prefs,feedback,3,{info},{own},{allowed},{},{})
            assertTrue(demo.play("completion"))
            val writer=writer(demo);assertTrue(writer.commitChecked("已正式上屏"));assertTrue(writer.ghost("未接受的预览",hostComposition=true))
            assertEquals("已正式上屏未接受的预览",own.text.toString());assertTrue(BaseInputConnection.getComposingSpanStart(own.text)>=0)
            // MainActivity revokes its generation before the stop broadcast reaches the IME.
            allowed=false;demo.stop()
            assertFalse(demo.active);assertEquals("已正式上屏",own.text.toString());assertEquals(-1,BaseInputConnection.getComposingSpanStart(own.text))
        }
        try {SystemClock.sleep(350);main {assertEquals("已正式上屏",own.text.toString())}}
        finally {main {demo.dispose();feedback.close();base.deleteSharedPreferences(name)}}
    }
    @Test fun stoppingAfterAcceptanceNeverRemovesFormallyCommittedDemoText()=main {
        val base=instrumentation.targetContext;val name="native-demo-accepted-${UUID.randomUUID()}"
        val context=object:ContextWrapper(base){override fun getSharedPreferences(ignored:String,mode:Int)=base.getSharedPreferences(name,mode)}
        val own=Editor(context,"");val prefs=AppPrefs(context);val feedback=Feedback(context,prefs)
        val info=EditorInfo().apply {packageName=base.packageName;fieldId=8;privateImeOptions=NativeDemoScope.EDITOR_OPTIONS;inputType=1}
        val demo=NativeFeatureDemo(context,prefs,feedback,4,{info},{own},{true},{},{})
        try {
            assertTrue(demo.play("completion"));val writer=writer(demo)
            assertTrue(writer.commitChecked("前文"));assertTrue(writer.ghost("已采用",hostComposition=true));assertTrue(writer.acceptGhost())
            val before=own.mutations;demo.stop()
            assertEquals("前文已采用",own.text.toString());assertEquals(-1,BaseInputConnection.getComposingSpanStart(own.text));assertEquals(before,own.mutations)
        }finally {demo.dispose();feedback.close();base.deleteSharedPreferences(name)}
    }
    @Test fun cleanupNeverWritesAfterTheConnectionOrDedicatedEditorIdentityChanges()=main {
        val base=instrumentation.targetContext
        for(change in listOf("connection","marker","field")){
            val name="native-demo-owner-$change-${UUID.randomUUID()}"
            val context=object:ContextWrapper(base){override fun getSharedPreferences(ignored:String,mode:Int)=base.getSharedPreferences(name,mode)}
            val own=Editor(context,"");val foreign=Editor(context,"外部用户文字");var current:InputConnection=own
            val prefs=AppPrefs(context);val feedback=Feedback(context,prefs)
            val info=EditorInfo().apply {packageName=base.packageName;fieldId=9;privateImeOptions=NativeDemoScope.EDITOR_OPTIONS;inputType=1}
            val demo=NativeFeatureDemo(context,prefs,feedback,5,{info},{current},{true},{},{})
            try {
                assertTrue(demo.play("completion"));val writer=writer(demo);writer.commitChecked("前文");assertTrue(writer.ghost("未接受",hostComposition=true))
                val before=own.mutations;val foreignBefore=foreign.mutations
                when(change){"connection"->current=foreign;"marker"->info.privateImeOptions="lanxin.settings.preview";else->info.fieldId=10}
                demo.stop()
                assertEquals("外部用户文字",foreign.text.toString());assertEquals(foreignBefore,foreign.mutations)
                assertEquals("前文未接受",own.text.toString());assertEquals(before,own.mutations)
            }finally {demo.dispose();feedback.close();base.deleteSharedPreferences(name)}
        }
    }
}

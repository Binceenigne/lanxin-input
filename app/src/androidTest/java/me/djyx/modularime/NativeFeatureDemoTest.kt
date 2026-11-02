package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.text.Editable
import android.text.Selection
import android.text.SpannableStringBuilder
import android.view.View
import android.view.Gravity
import android.view.WindowManager
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.NativeDemoScope
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.settings.PhraseEditorActivity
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
    @Test fun playbackPointerNeverAddsHeightBeyondTheKeyboardAndShrinksAfterPanels(){
        val base=instrumentation.targetContext;val name="native-demo-height-${UUID.randomUUID()}"
        lateinit var demo:NativeFeatureDemo;var feedback:Feedback?=null;var created=false
        ActivityScenario.launch(PhraseEditorActivity::class.java).use {scenario->
            scenario.onActivity {activity->
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                // The host Activity normally focuses an EditText and requests the real IME.
                // Remove that target before constructing this independently rendered keyboard.
                activity.setContentView(FrameLayout(activity).apply {isFocusableInTouchMode=true;requestFocus()})
            }
            fun settle(){
                val frames=java.util.concurrent.CountDownLatch(1)
                scenario.onActivity {activity->activity.window.decorView.postOnAnimation {activity.window.decorView.postOnAnimation {frames.countDown()}}}
                assertTrue("The window did not finish its layout frames",frames.await(5,java.util.concurrent.TimeUnit.SECONDS))
                instrumentation.waitForIdleSync()
            }
            try {
                var hidden=false;val deadline=SystemClock.uptimeMillis()+8000
                while(!hidden&&SystemClock.uptimeMillis()<deadline){
                    scenario.onActivity {activity->
                        activity.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(activity.window.decorView.windowToken,0)
                        if(android.os.Build.VERSION.SDK_INT>=30)activity.window.insetsController?.hide(android.view.WindowInsets.Type.ime())
                        hidden=androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==false
                    }
                    if(!hidden)SystemClock.sleep(40)
                }
                assertTrue("The host's production IME still constrains the height fixture",hidden);settle()
                scenario.onActivity {activity->
                    val context=object:ContextWrapper(activity){override fun getSharedPreferences(ignored:String,mode:Int)=base.getSharedPreferences(name,mode)}
                    val prefs=AppPrefs(context).apply {put("animations",false);put("haptic",false);put("sound",false)};feedback=Feedback(context,prefs)
                    val info=EditorInfo().apply {packageName=base.packageName;privateImeOptions=NativeDemoScope.EDITOR_OPTIONS;inputType=1};val editor=Editor(context,"")
                    demo=NativeFeatureDemo(context,prefs,feedback!!,19,{info},{editor},{true},{},{});created=true
                    activity.setContentView(FrameLayout(activity).apply {addView(demo.view,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))})
                    demo.keyboard.keyboard(me.djyx.modularime.core.InputMode.EN26)
                }
                settle();var normal=0
                scenario.onActivity {
                    assertTrue(demo.view.isAttachedToWindow);normal=demo.keyboard.height
                    assertEquals(normal,demo.view.height);assertTrue(normal>0);assertTrue(normal<demo.keyboard.dp(900))
                    val body=demo.keyboard.getChildAt(2);val initialBody=body.layoutParams.height
                    demo.keyboard.panel("演示工具","menu",500)
                    assertTrue("Panel target did not grow: ${body.layoutParams.height} <= $initialBody; display=${demo.keyboard.resources.displayMetrics.heightPixels}px density=${demo.keyboard.d}",body.layoutParams.height>initialBody)
                }
                settle()
                scenario.onActivity {
                    assertEquals(demo.keyboard.height,demo.view.height)
                    assertTrue("The attached panel did not grow: ${demo.view.height} <= $normal",demo.view.height>normal)
                    demo.keyboard.keyboard(me.djyx.modularime.core.InputMode.EN26)
                }
                settle();scenario.onActivity {assertEquals(normal,demo.view.height);assertEquals(demo.keyboard.height,demo.view.height)}
            }finally {main {if(created)demo.dispose();feedback?.close();base.deleteSharedPreferences(name)}}
        }
    }
    @Test fun activeStateAlreadyHasRealRowsInsteadOfTheConstructorHeight()=main {
        val base=instrumentation.targetContext;val name="native-demo-initial-${UUID.randomUUID()}"
        val context=object:ContextWrapper(base){override fun getSharedPreferences(ignored:String,mode:Int)=base.getSharedPreferences(name,mode)}
        val prefs=AppPrefs(context).apply {put("rowHeight",52);put("animations",false);put("haptic",false);put("sound",false)};val feedback=Feedback(context,prefs)
        val info=EditorInfo().apply {packageName=base.packageName;privateImeOptions=NativeDemoScope.EDITOR_OPTIONS;inputType=1};val editor=Editor(context,"")
        lateinit var demo:NativeFeatureDemo;var published=false
        demo=NativeFeatureDemo(context,prefs,feedback,18,{info},{editor},{true},{state->if(state.active){published=true;assertEquals(demo.keyboard.dp(demo.keyboard.keyboardHeight()),demo.keyboard.getChildAt(2).layoutParams.height)}},{})
        try {
            assertEquals("Teaching must inherit the user's actual row height",52,demo.keyboard.rowHeight())
            assertFalse("Teaching lost the source animation preference",demo.keyboard.prefs.flag("animations",true))
            assertTrue(demo.play("completion"));assertTrue(published)
            demo.keyboard.panel("较高教学面板","menu",540);layout(demo)
            assertEquals("The live caption must overlay rather than enlarge the IME",demo.keyboard.measuredHeight,demo.view.measuredHeight)
        }finally {demo.dispose();feedback.close();base.deleteSharedPreferences(name)}
    }
    private fun replay(feature:String,verify:(String,List<NativeFeatureDemo.State>)->Unit={_,_->}){
        val base=instrumentation.targetContext;val name="native-demo-$feature-${UUID.randomUUID()}"
        lateinit var demo:NativeFeatureDemo;lateinit var editor:Editor;lateinit var prefs:AppPrefs;lateinit var feedback:Feedback
        var saved:Map<String,*> = emptyMap<String,Any?>();val latest=AtomicReference<NativeFeatureDemo.State>();val history=mutableListOf<NativeFeatureDemo.State>()
        ActivityScenario.launch(PhraseEditorActivity::class.java).use {scenario->
            scenario.onActivity {activity->
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                activity.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(activity.window.decorView.windowToken,0)
                val context=object:ContextWrapper(activity){override fun getSharedPreferences(ignored:String,mode:Int)=base.getSharedPreferences(name,mode)}
                editor=Editor(context,"");prefs=AppPrefs(context).apply {put("animations",false);put("haptic",false);put("sound",false);put("aiConsent",false);put("learning",true)}
                saved=prefs.raw.all.toMap();feedback=Feedback(context,prefs)
                val info=EditorInfo().apply {packageName=base.packageName;fieldId=42;privateImeOptions=NativeDemoScope.EDITOR_OPTIONS;inputType=1}
                demo=NativeFeatureDemo(context,prefs,feedback,20,{info},{editor},{true},{latest.set(it);history.add(it)},{})
                // Stock TextView/LinearLayout clicks enqueue PerformClick on the attached
                // View handler. A detached-only fixture can never exercise those controls.
                activity.setContentView(FrameLayout(activity).apply {addView(demo.view,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))})
            }
            try {
                instrumentation.waitForIdleSync()
                main {assertTrue("$feature requires a real window",demo.view.isAttachedToWindow);assertTrue(feature,demo.play(feature))}
                val timeout=(latest.get().stepCount*3000L+30000L).coerceIn(45000L,480000L)
                val deadline=SystemClock.uptimeMillis()+timeout
                while(SystemClock.uptimeMillis()<deadline&&latest.get()?.active!=false)SystemClock.sleep(40)
                main {
                    val final=latest.get();val lastStep=history.lastOrNull {it.active}?.status
                    assertEquals("$feature at $lastStep: ${final?.status}",true,final?.completed);assertFalse(feature,demo.active)
                    assertTrue(feature,final!!.stepCount>0);assertEquals(feature,final.stepCount,final.stepIndex)
                    assertEquals("$feature changed persisted settings",saved,prefs.raw.all)
                    assertTrue(feature,history.all {it.status.contains("预设演示")&&it.status.contains("不联网")})
                    val actions=history.filter {it.active&&it.stepPhase=="action"}
                    val observations=history.filter {it.active&&it.stepPhase=="observe"}
                    assertEquals("Every action needs a live explanation",final.stepCount,actions.map {it.stepIndex}.distinct().size)
                    assertEquals("Every completed action needs a real timed dwell",final.stepCount,observations.map {it.stepIndex}.distinct().size)
                    assertTrue(actions.all {it.stepMessage.isNotBlank()&&it.stepStartedAt>0&&it.stepDurationMs==0L})
                    assertTrue(observations.all {it.stepMessage.isNotBlank()&&it.stepStartedAt>0&&it.stepDurationMs==1800L})
                    verify(editor.text.toString(),history)
                }
            }finally {main {demo.dispose();feedback.close();base.deleteSharedPreferences(name)}}
        }
    }
    @Test fun eachAiSceneActuallyUsesItsNativeControlsAndOnlyAcceptsIntoThePracticeEditor(){
        replay("reply"){text,history->assertEquals("这是用于说明回复采用操作的固定演示文字。",text);assertTrue(history.any {it.status.contains("重试")})}
        replay("write"){text,history->assertEquals("原文：这是直接写入测试框的固定演示文字。",text);assertTrue(history.any {it.stepMessage.contains("空框右侧叉号")});assertTrue(history.any {it.stepMessage.contains("思考深度")});assertFalse(text.contains("hello"))}
        replay("proofread"){text,_->assertEquals("这句话表达得更清楚。",text)}
        replay("translate"){text,history->assertEquals("译文：Hello, world.",text);assertTrue(history.any {it.stepMessage.contains("快捷翻译")})}
    }
    @Test fun menusDefaultsStopAndAiInputHaveActualCompletionConditions(){
        replay("panel"){text,history->assertEquals("",text);assertTrue(history.any {it.status.contains("长按更多键")})}
        replay("default_action"){text,_->assertEquals("",text)}
        replay("ai_stop"){text,_->assertEquals("停止只保留已正式上屏的文字。",text)}
        replay("ai_input"){text,_->assertEquals("今天想去公园散步。",text)}
        replay("inline"){text,_->assertEquals("今天想去公园散步",text)}
    }
    @Test fun everyLocalTouchLeafRunsRealGestureDispatchIncludingOwnedSpaceUndo(){
        for(feature in listOf("space_voice","space_select","bottom_select","edge_repeat","flick","delete_all"))replay(feature){text,_->
            when(feature){"space_voice"->assertEquals("按住语音不会插入空格。",text);"flick"->assertEquals("1",text);"delete_all"->assertEquals("",text);else->assertTrue(text.isNotEmpty())}
        }
    }
    @Test fun realRimeSpellingAndWakeEntriesRemainPrivateWhileVoiceUsesExplicitPresetRouting(){
        replay("spell"){text,_->assertEquals("生气",text)}
        replay("text_keyword"){text,_->assertEquals("",text)}
        replay("delete_preedit"){text,_->assertEquals("这段正文应保留。",text)}
        replay("voice_wake"){text,history->assertEquals("",text);assertTrue(history.any {it.status.contains("不伪造识别")})}
    }
    @Test fun handwritingUsesRealStrokesAndAvailableModelsWithoutInventingMissingResults(){
        replay("handwriting"){text,history->
            assertTrue(history.any {it.status.contains("真实跨键")});assertTrue(history.any {it.status.contains("全屏手写")})
            assertTrue(text.contains("a"))
            // A missing/failed model is a stated boundary, never a hard-coded recognition word.
            if(history.any {it.status.contains("模型未下载")||it.status.contains("没有放入")})assertTrue(history.any {it.status.contains("没有")||it.status.contains("缺模型")})
        }
    }
    @Test fun aggregateGesturesCompleteEveryRealTouchWorkflowWhenExplicitlyRequested(){
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("nativeDemoAggregates")=="true")
        replay("gestures"){text,history->
            assertTrue(text.isNotEmpty());assertTrue(history.any {it.status.contains("摇杆")});assertTrue(history.any {it.status.contains("文字编辑圆盘")})
        }
    }
    @Test fun aggregateAllCompletesEveryAiAndGestureWorkflowWhenExplicitlyRequested(){
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("nativeDemoAggregates")=="true")
        replay("all"){text,history->
            assertTrue(text.isNotEmpty());assertTrue(history.any {it.status.contains("真实拼音")});assertTrue(history.any {it.status.contains("默认动作")})
            assertTrue(history.any {it.status.contains("摇杆")});assertTrue(history.any {it.status.contains("不伪造识别")});assertTrue(history.any {it.status.contains("全屏手写")})
        }
    }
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

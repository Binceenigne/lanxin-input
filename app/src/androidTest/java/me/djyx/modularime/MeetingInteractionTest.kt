package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.core.*
import me.djyx.modularime.data.*
import me.djyx.modularime.engine.AssociationEngine
import me.djyx.modularime.engine.AuxiliaryLookup
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.handwriting.InkProvider
import me.djyx.modularime.ime.AssistantDraft
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.speech.OfflineSpeech
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.HoldVoiceOverlay
import me.djyx.modularime.ui.KeyboardRoot
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Production service routing with real EditText InputConnections. All content is synthetic.
 * No service.onCreate, system IME selection, download, network request, recorder, or ASR invocation.
 * Buffered voice text below is an explicit routing fixture, not recognition accuracy evidence. */
@RunWith(AndroidJUnit4::class)
class MeetingInteractionTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {val result=AtomicReference<T>();instrumentation.runOnMainSync {result.set(block())};return result.get()}
    private fun <T> field(service:ModularImeService,name:String):T {
        @Suppress("UNCHECKED_CAST")
        return ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.get(service) as T
    }
    private fun put(service:ModularImeService,name:String,value:Any?){ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.set(service,value)}
    private fun invoke(service:ModularImeService,name:String,types:Array<Class<*>> = emptyArray(),vararg args:Any?)=
        ModularImeService::class.java.getDeclaredMethod(name,*types).apply {isAccessible=true}.invoke(service,*args)
    private fun waitFor(message:String,condition:()->Boolean){
        val deadline=SystemClock.uptimeMillis()+25000
        while(SystemClock.uptimeMillis()<deadline){if(main(condition))return;SystemClock.sleep(10)}
        fail(message)
    }
    private fun layout(root:KeyboardRoot){repeat(2){root.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}}
    private inner class Fixture(mode:InputMode) {
        val context=ResourceTestFixtures.isolatedContext("meeting")
        val editor=EditText(context).apply {inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE;setText("");setSelection(0)}
        val ordinary=editor.onCreateInputConnection(EditorInfo())!!
        var connection:InputConnection=ordinary
        var editorOptions=0
        val service=object:ModularImeService(){
            override fun getCurrentInputConnection()=connection
            override fun getCurrentInputEditorInfo()=EditorInfo().apply {inputType=InputType.TYPE_CLASS_TEXT;imeOptions=editorOptions;packageName=context.packageName}
        }
        val prefs=AppPrefs(context).apply {
            raw.edit().putBoolean("animations",false).putBoolean("haptic",false).putBoolean("sound",false).putBoolean("clipboardHistory",false)
                .putBoolean("aiConsent",false).putBoolean("aiWake",false).putBoolean("aiInline",false).putBoolean("aiInputMode",false).putBoolean("aiProofread",false)
                .putBoolean("backgroundEnabled",false).putBoolean("learning",false).putBoolean("englishWordMode",false).commit()
        }
        val feedback=Feedback(context,prefs)
        val engine=RimeEngine(context)
        val local=LocalStore(context)
        val associations=AssociationEngine(context)
        val writer=CommitController {field<AssistantDraft?>(service,"assistantDraft")?.connection?:connection}
        val root=KeyboardRoot(context,prefs,feedback){action(it)}
        val gate:SessionGate get()=field(service,"gate")
        val frame:EngineFrame get()=field(service,"frame")
        var rimeUsed=false
        init {
            ContextWrapper::class.java.getDeclaredMethod("attachBaseContext",Context::class.java).apply {isAccessible=true}.invoke(service,context)
            put(service,"prefs",prefs);put(service,"feedback",feedback);put(service,"engine",engine);put(service,"local",local);put(service,"associationEngine",associations)
            put(service,"aiWords",AiWordMemory(context));put(service,"secrets",SecretStore(context));put(service,"speech",OfflineSpeech(context));put(service,"writer",writer);put(service,"root",root)
            put(service,"mode",mode);put(service,"active",true);put(service,"viewVisible",true)
            gate.newSession();root.keyboard(mode);layout(root)
        }
        fun action(id:String){invoke(service,"act",arrayOf(String::class.java),id)}
        fun gesture(id:String){assertEquals(true,invoke(service,"handleGestureAction",arrayOf(String::class.java),id))}
        fun publish(value:EngineFrame){invoke(service,"publishFrame",arrayOf(EngineFrame::class.java,SessionStamp::class.java,Boolean::class.javaPrimitiveType!!),value,gate.stamp(),false)}
        fun press(code:Int,meta:Int=0){
            val now=SystemClock.uptimeMillis()
            fun event(action:Int)=KeyEvent(now,now,action,code,0,meta,0,0,0,InputDevice.SOURCE_KEYBOARD)
            assertTrue("Physical down was not consumed",service.onKeyDown(code,event(KeyEvent.ACTION_DOWN)))
            assertTrue("Consumed physical key leaked its up",service.onKeyUp(code,event(KeyEvent.ACTION_UP)))
        }
        fun seedEntry(id:String,word:String,code:String,language:String,frequency:Int){PersonalLexicon(prefs).upsert(JSONObject().put("id",id).put("word",word).put("code",code).put("language",language).put("frequency",frequency))}
        fun choose(word:String){val candidate=frame.candidates.single {it.text==word&&it.comment=="个人词库"};action("candidate:${frame.candidateVersion}:${candidate.index}")}
        fun clearHost(){writer.finish();editor.setText("");editor.setSelection(0);put(service,"en","");publish(EngineFrame())}
        fun close(){
            invoke(service,"cancelAsync",arrayOf(Boolean::class.javaPrimitiveType!!),false)
            put(service,"active",false);put(service,"viewVisible",false);field<Handler>(service,"main").removeCallbacksAndMessages(null)
            field<AuxiliaryLookup>(service,"auxiliary").close();associations.close();local.close();engine.close()
            field<OfflineSpeech>(service,"speech").dispose();field<InkProvider>(service,"ink").close()
            field<CompletionClient>(service,"completion").close();field<CompletionClient>(service,"inlineCompletion").close()
            field<List<CompletionClient>>(service,"workClients").forEach {it.close()};field<ExecutorService>(service,"localWorker").shutdown()
            root.dispose();feedback.close()
        }
    }
    private fun fixture(mode:InputMode=InputMode.EN26,block:(Fixture)->Unit){
        val f=main {Fixture(mode)};var failure:Throwable?=null
        try {block(f)}catch(error:Throwable){failure=error;throw error}
        finally {
            var cleanupFailure:Throwable?=null
            fun cleanup(action:()->Unit){try {action()}catch(error:Throwable){val previous=cleanupFailure;if(previous==null)cleanupFailure=error else previous.addSuppressed(error)}}
            cleanup {main {f.close()}}
            if(f.rimeUsed)cleanup {resetRime(f.context)}
            cleanup {ResourceTestFixtures.cleanup(f.context)}
            val originalFailure=failure
            cleanupFailure?.let {if(originalFailure!=null)originalFailure.addSuppressed(it)else throw it}
        }
    }
    private fun resetRime(context:Context){
        val done=CountDownLatch(1);val outcome=AtomicReference<Result<Unit>>()
        RimeEngine.withIsolatedRuntimeForTest(context,{Unit}){outcome.set(it);done.countDown()}
        assertTrue("Isolated native cleanup timed out",done.await(180,TimeUnit.SECONDS));outcome.get().getOrThrow()
    }
    private fun startRime(f:Fixture){
        ResourceTestFixtures.seedDictionaries(f.context)
        f.rimeUsed=true;resetRime(f.context)
        val done=CountDownLatch(1);val result=AtomicReference<Result<EngineFrame>>();val stamp=main {f.gate.stamp()}
        f.engine.start(stamp,InputMode.ZH26,false){result.set(it);done.countDown()}
        assertTrue("Real isolated Rime did not start",done.await(180,TimeUnit.SECONDS))
        main {put(f.service,"engineAvailable",true);invoke(f.service,"applyFrame",arrayOf(EngineFrame::class.java,SessionStamp::class.java),result.get().getOrThrow(),stamp)}
    }
    @Test fun physicalEnglishKeepsEventCaseHidesScreenKeysAndTabAcceptsOnlyTheOwnedGhost()=fixture {f->main {
        f.press(KeyEvent.KEYCODE_A,KeyEvent.META_SHIFT_ON);f.press(KeyEvent.KEYCODE_B)
        assertEquals("Ab",f.editor.text.toString());assertTrue(f.root.hardwareMode)
        layout(f.root);assertEquals(View.GONE,f.root.getChildAt(2).visibility);assertEquals(View.GONE,f.root.getChildAt(3).visibility)
        assertSame(f.ordinary,f.service.currentInputConnection)
        assertTrue(f.writer.ghost(" complete",false));put(f.service,"aiGhostShown",true);f.root.setGhostAvailable(true)
        assertEquals("Ab",f.editor.text.toString());f.press(KeyEvent.KEYCODE_TAB)
        assertEquals("Ab complete",f.editor.text.toString());assertFalse(f.writer.hasGhost);assertFalse(field<Boolean>(f.service,"aiGhostShown"))
    }}
    @Test fun cursorSelectionUsesTheRealGraphemeRangeAndRejectsAnOwnerChange()=fixture {f->main {
        f.editor.setText("abcd🙂ef");f.editor.setSelection(6)
        f.gesture("cursor_select_begin");val state=field<Any>(f.service,"cursorGesture")
        assertSame(f.ordinary,state.javaClass.getDeclaredField("owner").apply {isAccessible=true}.get(state))
        f.gesture("cursor_left");assertEquals("🙂",f.connection.getSelectedText(0).toString());assertEquals(6 to 4,f.writer.cursorRange())
        f.gesture("cursor_left");assertEquals("d🙂",f.connection.getSelectedText(0).toString());f.gesture("cursor_end")
        assertEquals(6,f.editor.selectionStart);assertEquals(3,f.editor.selectionEnd);assertNull(field<Any?>(f.service,"cursorGesture"))
        f.gesture("cursor_begin")
        val other=EditText(f.context).apply {setText("other");setSelection(5)};val replacement=other.onCreateInputConnection(EditorInfo())!!
        f.connection=replacement;f.gesture("cursor_left")
        assertEquals("other",other.text.toString());assertEquals(5,other.selectionStart);assertEquals(5,other.selectionEnd)
        assertNull(field<Any?>(f.service,"cursorGesture"));assertEquals("abcd🙂ef",f.editor.text.toString())
    }}
    @Test fun clearEditorRefusesPartialExtractedTextButClearsACompleteRealEditor()=fixture {f->main {
        f.editor.setText("ABCDE");f.editor.setSelection(5);f.prefs.put("doubleSwipeDeleteAll",true)
        var selections=0;var commits=0
        f.connection=object:InputConnectionWrapper(f.ordinary,false){
            override fun getExtractedText(request:ExtractedTextRequest?,flags:Int)=ExtractedText().apply {text="CDE";startOffset=2;selectionStart=3;selectionEnd=3;partialStartOffset=0;partialEndOffset=3}
            override fun setSelection(start:Int,end:Int):Boolean {selections++;return super.setSelection(start,end)}
            override fun commitText(text:CharSequence?,newCursorPosition:Int):Boolean {commits++;return super.commitText(text,newCursorPosition)}
        }
        f.gesture("gesture_delete_all");assertEquals("ABCDE",f.editor.text.toString());assertEquals(0,selections);assertEquals(0,commits)
        f.connection=f.ordinary;f.gesture("gesture_delete_all");assertEquals("",f.editor.text.toString())
    }}
    @Test fun explicitEnglishCodeCandidateLearnsOnlyAfterRealCommitAndIsAbsentFromProtectedFields()=fixture {f->
        main {f.prefs.put("learning",true);f.prefs.put("englishWordMode",true);f.seedEntry("meeting_en","quartzite","qzx","en",7);"qzx".forEach {f.action(it.toString())}}
        waitFor("Personal English code was not offered"){f.frame.raw=="qzx"&&f.frame.candidates.any {it.text=="quartzite"&&it.comment=="个人词库"}}
        main {
            assertEquals("qzx",f.editor.text.toString());assertEquals(7,PersonalLexicon(f.prefs).items().single().frequency)
            f.choose("quartzite");assertEquals("quartzite",f.editor.text.toString());assertEquals(8,PersonalLexicon(f.prefs).items().single().frequency)
            f.clearHost();f.prefs.put("private",true);"qzx".forEach {f.action(it.toString())}
            assertTrue(f.frame.candidates.none {it.comment=="个人词库"});assertEquals("qzx",f.editor.text.toString());assertEquals(8,PersonalLexicon(f.prefs).items().single().frequency)
            f.clearHost();f.prefs.put("private",false);f.editorOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;"qzx".forEach {f.action(it.toString())}
            assertTrue(f.frame.candidates.none {it.comment=="个人词库"});assertEquals("qzx",f.editor.text.toString());assertEquals(8,PersonalLexicon(f.prefs).items().single().frequency)
        }
    }
    @Test fun physicalPinyinUsesRealRimeAndAnExplicitChineseCodeCommitsAndLearns()=fixture(InputMode.ZH26){f->
        startRime(f)
        main {"nihao".forEach {f.press(KeyEvent.KEYCODE_A+(it-'a'))}}
        waitFor("Real physical pinyin did not decode"){f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.firstOrNull()?.text=="你好"}
        main {assertTrue(f.root.hardwareMode);f.press(KeyEvent.KEYCODE_1)}
        waitFor("Physical candidate 1 did not reach the real editor"){f.editor.text.toString()=="你好"&&f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
        main {f.clearHost();f.prefs.put("learning",true);f.seedEntry("meeting_zh","会议专词","nihao","zh",23);"nihao".forEach {f.press(KeyEvent.KEYCODE_A+(it-'a'))}}
        waitFor("Explicit Chinese code candidate did not join real Rime results"){f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.any {it.text=="会议专词"&&it.comment=="个人词库"}}
        main {assertEquals("",f.editor.text.toString());assertEquals(23,PersonalLexicon(f.prefs).items().single().frequency);f.choose("会议专词")}
        waitFor("Chinese code candidate was not committed"){f.editor.text.toString()=="会议专词"&&f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
        main {assertEquals(24,PersonalLexicon(f.prefs).items().single().frequency);assertSame(f.ordinary,f.service.currentInputConnection)}
    }
    @Test fun aRejectedHostCommitDoesNotIncreaseTheExplicitWordFrequency()=fixture {f->
        main {
            f.prefs.put("learning",true);f.prefs.put("englishWordMode",true);f.seedEntry("meeting_rejected","quartzite","qzx","en",7)
            f.connection=object:InputConnectionWrapper(f.ordinary,false){override fun commitText(text:CharSequence?,newCursorPosition:Int)=false}
            "qzx".forEach {f.action(it.toString())}
        }
        waitFor("Personal candidate was not supplied to the rejecting editor"){f.frame.raw=="qzx"&&f.frame.candidates.any {it.text=="quartzite"&&it.comment=="个人词库"}}
        main {f.choose("quartzite");assertEquals("qzx",f.editor.text.toString());assertEquals(7,PersonalLexicon(f.prefs).items().single().frequency)}
    }
    private fun heldRun(f:Fixture,text:String):Any {
        val type=ModularImeService::class.java.declaredClasses.single {it.simpleName=="HoldVoice"}
        val constructor=type.declaredConstructors.single {it.parameterTypes.size==9}.apply {isAccessible=true}
        val run=constructor.newInstance(f.connection,f.gate.stamp(),f.writer.context(160),f.writer.cursorRange(),HoldVoiceOverlay(f.root),WakeTriggers.VoiceSession(emptyList()),text,true,true)
        put(f.service,"holdVoice",run);return run
    }
    private fun holdValid(f:Fixture,run:Any)=invoke(f.service,"holdValid",arrayOf(run.javaClass),run) as Boolean
    @Test fun heldVoiceRejectsSamePrefixAtAnotherCursorAndCancelLeaksNoBufferedText()=fixture {f->main {
        val source="a".repeat(400);f.editor.setText(source);f.editor.setSelection(240)
        val run=heldRun(f,"synthetic buffered transcript");val before=f.writer.context(160);assertTrue(holdValid(f,run))
        f.editor.setSelection(220);assertEquals(before,f.writer.context(160));assertEquals(220 to 220,f.writer.cursorRange());assertFalse(holdValid(f,run))
        invoke(f.service,"finishHoldVoice",arrayOf(run.javaClass),run)
        assertNull(field<Any?>(f.service,"holdVoice"));assertEquals(source,f.editor.text.toString());assertEquals(220,f.editor.selectionStart)
        val cancelled=heldRun(f,"must never be inserted");assertTrue(holdValid(f,cancelled));f.gesture("hold_voice_cancel")
        assertNull(field<Any?>(f.service,"holdVoice"));assertEquals(source,f.editor.text.toString())
    }}
    @Test fun validBufferedTranscriptionReplacesTheRealSelectionAndAnOldEpochCannotCommit()=fixture {f->main {
        f.editor.setText("abcdef");f.editor.setSelection(2,4)
        val valid=heldRun(f,"语音");assertTrue(holdValid(f,valid));invoke(f.service,"finishHoldVoice",arrayOf(valid.javaClass),valid)
        assertEquals("ab语音ef",f.editor.text.toString());assertNull(field<Any?>(f.service,"holdVoice"))
        val stale=heldRun(f,"old session");f.gate.newSession();assertFalse(holdValid(f,stale));invoke(f.service,"finishHoldVoice",arrayOf(stale.javaClass),stale)
        assertEquals("ab语音ef",f.editor.text.toString())
    }}
}

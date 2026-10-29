package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.core.*
import me.djyx.modularime.data.*
import me.djyx.modularime.engine.AuxiliaryLookup
import me.djyx.modularime.engine.AssociationEngine
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.engine.RimeNative
import me.djyx.modularime.handwriting.InkProvider
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.speech.OfflineSpeech
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.KeyboardRoot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Production service callbacks and real Rime commands; only Context/InputConnection are injected.
 * No system IME selection, network, audio, input log, or Android hidden field is used. */
@RunWith(AndroidJUnit4::class)
class ImeCandidateLifecycleTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {
        val result=AtomicReference<T>();instrumentation.runOnMainSync {result.set(block())};return result.get()
    }
    private fun waitFor(message:String,condition:()->Boolean){
        val deadline=SystemClock.uptimeMillis()+20000
        while(SystemClock.uptimeMillis()<deadline){if(main(condition))return;SystemClock.sleep(10)}
        fail(message)
    }
    private fun <T> field(service:ModularImeService,name:String):T {
        @Suppress("UNCHECKED_CAST")
        return ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.get(service) as T
    }
    private fun put(service:ModularImeService,name:String,value:Any){ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.set(service,value)}
    private fun invoke(service:ModularImeService,name:String,types:Array<Class<*>>,vararg args:Any?)=
        ModularImeService::class.java.getDeclaredMethod(name,*types).apply {isAccessible=true}.invoke(service,*args)
    private fun views(view:View):List<View> = if(view.visibility!=View.VISIBLE)emptyList()else listOf(view)+
        if(view is ViewGroup)(0 until view.childCount).flatMap {views(view.getChildAt(it))}else emptyList()
    private fun layout(root:KeyboardRoot){
        root.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.AT_MOST))
        root.layout(0,0,root.measuredWidth,root.measuredHeight)
    }
    private inner class Fixture(val mode:InputMode,ordinaryEditor:Boolean=false){
        val base=instrumentation.targetContext
        val prefix="ime-lifecycle-${UUID.randomUUID()}-";val names=mutableSetOf<String>()
        val context=object:ContextWrapper(base){override fun getSharedPreferences(name:String,mode:Int)=base.getSharedPreferences(prefix+name,mode).also {names+=prefix+name}}
        val service=if(ordinaryEditor)object:ModularImeService(){
            override fun getCurrentInputConnection()=connection
            override fun getCurrentInputEditorInfo()=EditorInfo().apply {
                inputType=android.text.InputType.TYPE_CLASS_TEXT;packageName=base.packageName
            }
        }else ModularImeService()
        val prefs=AppPrefs(context)
        val feedback=Feedback(context,prefs)
        val engine=RimeEngine(context)
        val associations=AssociationEngine(base)
        val local=LocalStore(context)
        val editor=EditText(context)
        val connection=editor.onCreateInputConnection(EditorInfo())!!
        val writer=CommitController {connection}
        val root=KeyboardRoot(context,prefs,feedback){invoke(service,"act",arrayOf(String::class.java),it)}
        val gate:SessionGate get()=field(service,"gate")
        val frame:EngineFrame get()=field(service,"frame")
        init {
            ContextWrapper::class.java.getDeclaredMethod("attachBaseContext",Context::class.java).apply {isAccessible=true}.invoke(service,context)
            check(prefs.raw.edit().putBoolean("animations",false).putBoolean("haptic",false).putBoolean("sound",false).putBoolean("aiConsent",false).putBoolean("learning",false).commit())
            put(service,"prefs",prefs);put(service,"feedback",feedback);put(service,"engine",engine);put(service,"local",local)
            put(service,"associationEngine",associations)
            put(service,"aiWords",AiWordMemory(context));put(service,"secrets",SecretStore(context));put(service,"speech",OfflineSpeech(context))
            put(service,"writer",writer);put(service,"root",root);put(service,"mode",mode)
            gate.newSession();root.keyboard(mode);layout(root)
        }
        fun publish(value:EngineFrame)=invoke(service,"publishFrame",arrayOf(EngineFrame::class.java,SessionStamp::class.java,Boolean::class.javaPrimitiveType!!),value,gate.stamp(),false)
        fun auxiliary(value:EngineFrame,stamp:SessionStamp)=invoke(service,"publishAuxiliaryResult",arrayOf(EngineFrame::class.java,SessionStamp::class.java),value,stamp)
        fun action(id:String){root.action(id)}
        fun pending():Int=field(service,"nativePending")
        fun seedEnglish(){
            service.onStartInputView(null,false);put(service,"en","hel");writer.compose("hel")
            publish(EngineFrame(raw="hel",preview="hel",candidates=listOf(Candidate("hel",source=CandidateSource.RAW))))
        }
        fun close(){
            service.onFinishInputView(true);field<Handler>(service,"main").removeCallbacksAndMessages(null)
            field<AuxiliaryLookup>(service,"auxiliary").close();associations.close();local.close();engine.close()
            field<OfflineSpeech>(service,"speech").dispose();field<InkProvider>(service,"ink").close()
            field<CompletionClient>(service,"completion").close();field<CompletionClient>(service,"inlineCompletion").close()
            field<List<CompletionClient>>(service,"workClients").forEach {it.close()}
            field<ExecutorService>(service,"localWorker").shutdown();root.dispose();feedback.close()
            names.forEach {base.deleteSharedPreferences(it)}
        }
    }
    private fun fixture(mode:InputMode,ordinaryEditor:Boolean=false,block:(Fixture)->Unit){
        val fixture=main {Fixture(mode,ordinaryEditor)}
        try{block(fixture)}finally{main {fixture.close()}}
    }
    private fun startRime(fixture:Fixture){
        val stamp=main {fixture.gate.stamp()};val latch=CountDownLatch(1);val result=AtomicReference<Result<EngineFrame>>()
        fixture.engine.start(stamp,InputMode.ZH26,false){result.set(it);latch.countDown()}
        assertTrue("Real Rime start timed out",latch.await(180,TimeUnit.SECONDS))
        val initial=result.get().getOrThrow()
        main {
            put(fixture.service,"engineAvailable",true)
            invoke(fixture.service,"applyFrame",arrayOf(EngineFrame::class.java,SessionStamp::class.java),initial,stamp)
            fixture.service.onStartInputView(null,false)
            "nihao".forEach {fixture.action(it.toString())}
        }
        waitFor("Real Rime did not retain the synthetic spelling"){fixture.frame.raw=="nihao"&&fixture.pending()==0}
    }
    @Test fun hideShowRetainsRealRimeSessionAndAcceptsCandidateBeforeTheNextQueuedKey()=fixture(InputMode.ZH26){fixture->
        startRime(fixture)
        val before=main {fixture.frame};val stamp=main {fixture.gate.stamp()}
        val handleField=RimeEngine::class.java.getDeclaredField("handle").apply {isAccessible=true};val handle=handleField.getLong(fixture.engine)
        main {
            assertTrue(before.candidates.any {it.text=="你好"});fixture.service.onFinishInputView(false)
            assertEquals("nihao",fixture.frame.raw);assertEquals("",fixture.editor.text.toString());assertFalse(fixture.engine.needsRestart())
            fixture.service.onStartInputView(null,false);layout(fixture.root)
            assertEquals(stamp,fixture.gate.stamp());assertEquals("nihao",fixture.frame.raw);assertTrue(fixture.frame.candidateVersion>before.candidateVersion)
            fixture.action("candidate:${before.candidateVersion}:${before.candidates.first {it.text=="你好"}.index}")
            assertEquals("",fixture.editor.text.toString())
            views(fixture.root).filterIsInstance<TextView>().single {it.text.toString()=="你好"}.performClick()
            fixture.action("n")
        }
        waitFor("Resumed native selection or the next ordered key was lost"){fixture.editor.text.toString()=="你好"&&fixture.frame.raw=="n"&&fixture.pending()==0}
        assertEquals(handle,handleField.getLong(fixture.engine))
    }
    @Test fun confirmedWordLeavesNoOldCandidateWhileAssociationsAreStillLoading()=fixture(InputMode.ZH26,true){fixture->
        // Avoid unrelated speech/ink prewarming, then exercise a normal text field.
        main {fixture.prefs.put("private",true)}
        startRime(fixture)
        main {fixture.prefs.put("private",false)}
        val release=CountDownLatch(1)
        val worker=AssociationEngine::class.java.getDeclaredField("worker").apply {isAccessible=true}.get(fixture.associations) as ExecutorService
        worker.execute {release.await(20,TimeUnit.SECONDS)}
        val slot=main {fixture.root.getChildAt(1)}
        val layer=main {(slot as ViewGroup).getChildAt(0)}
        try {
            main {views(slot).filterIsInstance<TextView>().single {it.text.toString()=="你好"}.performClick()}
            waitFor("Real native selection was not committed"){fixture.editor.text.toString()=="你好"&&fixture.frame.raw.isEmpty()&&fixture.pending()==0}
            main {
                layout(fixture.root)
                assertSame(layer,(slot as ViewGroup).getChildAt(0));assertEquals(fixture.root.dp(42),slot.height)
                assertTrue("Committed candidates remain visible while dictionary IO is blocked",views(slot).filterIsInstance<TextView>().isEmpty())
            }
        }finally {release.countDown()}
    }
    @Test fun lateHiddenRevisionReadsCurrentNativeStateAndPreservesRawEnter()=fixture(InputMode.ZH26){fixture->
        startRime(fixture)
        val before=main {fixture.gate.stamp()}
        main {
            fixture.service.onFinishInputView(false);fixture.gate.edit();fixture.service.onStartInputView(null,false)
            assertFalse(fixture.gate.accepts(before))
        }
        waitFor("Current native display was not rebound after a hidden acknowledgement"){
            val snapshot=field<CandidateSnapshot?>(fixture.service,"candidateSnapshot")
            fixture.pending()==0&&fixture.frame.raw=="nihao"&&snapshot?.stamp==fixture.gate.stamp()
        }
        main {fixture.action("enter")}
        waitFor("View restore changed the original spelling instead of committing it"){fixture.editor.text.toString()=="nihao"&&fixture.frame.raw.isEmpty()&&fixture.pending()==0}
    }
    @Test fun finalizedEnglishLettersAreNotReofferedForDuplicateCommitAfterShow()=fixture(InputMode.EN26){fixture->
        main {
            fixture.seedEnglish();fixture.service.onFinishInputView(false);assertEquals("hel",fixture.editor.text.toString())
            fixture.service.onStartInputView(null,false)
            assertEquals("",fixture.frame.raw);assertTrue(fixture.frame.candidates.isEmpty());assertEquals("",field<String>(fixture.service,"en"))
            fixture.action("x");assertEquals("helx",fixture.editor.text.toString())
        }
    }
    @Test fun lateRealEnglishSuggestionsRefreshAnOpenBoardWithUsableSnapshot()=fixture(InputMode.EN26){fixture->
        val english=EnglishEngine(fixture.base.assets.open("english.txt").bufferedReader().use {it.readLines()})
        val candidates=english.suggest("hel").take(6).mapIndexed {index,text->Candidate(text,index=index,source=if(text=="hel")CandidateSource.RAW else CandidateSource.ENGLISH)}
        val chosen=candidates.first {it.text!="hel"}
        main {
            fixture.seedEnglish();fixture.action("candidates");layout(fixture.root)
            val old=field<CandidateSnapshot>(fixture.service,"expandedSnapshot");assertEquals("candidates",fixture.root.panel)
            fixture.auxiliary(fixture.frame.copy(candidates=candidates),fixture.gate.stamp());layout(fixture.root)
            val current=field<CandidateSnapshot>(fixture.service,"expandedSnapshot");assertTrue(current.version>old.version)
            assertEquals(chosen,current.select("candidate:${current.version}:${chosen.index}",fixture.gate.stamp(),InputMode.EN26,"hel"))
            views(fixture.root).filterIsInstance<TextView>().single {it.text.toString()==chosen.text}.performClick()
            assertEquals(chosen.text,fixture.editor.text.toString())
        }
    }
    @Test fun acceptedAuxiliaryResultLeavesChineseNativeExpandedPageUntouched()=fixture(InputMode.ZH26){fixture->
        startRime(fixture);main {fixture.action("candidates")}
        waitFor("Native expanded page did not load"){field<CandidateSnapshot?>(fixture.service,"expandedSnapshot")!=null&&field<EngineFrame?>(fixture.service,"expandedFrame")?.candidates?.isNotEmpty()==true}
        main {
            val snapshot=field<CandidateSnapshot>(fixture.service,"expandedSnapshot");val board=field<EngineFrame>(fixture.service,"expandedFrame")
            fixture.auxiliary(fixture.frame.copy(candidates=fixture.frame.candidates+Candidate("test auxiliary",index=-1,source=CandidateSource.ENGLISH)),fixture.gate.stamp())
            assertSame(snapshot,field<CandidateSnapshot>(fixture.service,"expandedSnapshot"));assertEquals(board,field<EngineFrame>(fixture.service,"expandedFrame"));assertEquals("candidates",fixture.root.panel)
        }
    }
    @Test fun onlyVerifiedAcceptedRealCorrectionsLearnAndReachTheRunningNativeSession()=fixture(InputMode.ZH26,true){f->
        val memory=CorrectionMemory(f.context)
        main {f.prefs.put("learning",true);put(f.service,"active",true);put(f.service,"viewVisible",true)}
        val ready=CountDownLatch(1);val started=AtomicReference<Result<EngineFrame>>()
        f.engine.start(main {f.gate.stamp()},InputMode.ZH26,true){started.set(it);ready.countDown()}
        assertTrue(ready.await(180,TimeUnit.SECONDS))
        main {put(f.service,"engineAvailable",true);invoke(f.service,"applyFrame",arrayOf(EngineFrame::class.java,SessionStamp::class.java),started.get().getOrThrow(),f.gate.stamp())}
        fun spelling(raw:String){
            main {raw.forEach {f.action(it.toString())}}
            waitFor("Real correction did not finish decoding"){f.frame.raw==raw&&f.pending()==0}
        }
        fun choose(){
            main {
                val word=f.frame.candidates.first {it.text=="生气"&&it.source==CandidateSource.NATIVE}
                val intent=CorrectionEvidence.intent(f.frame,word)
                assertEquals(listOf("sbn"),intent?.rules)
                f.action("candidate:${f.frame.candidateVersion}:${word.index}")
            }
            waitFor("Accepted correction was not committed"){f.frame.raw.isEmpty()&&f.pending()==0}
        }
        spelling("shebgqi");assertEquals("",memory.snapshot());choose()
        assertEquals("生气",main {f.editor.text.toString()});val first=memory.nativeWeights(true).substringAfter('\t').toDouble()
        assertTrue(first>0)
        spelling("shebgqi");choose()
        assertEquals("生气生气",main {f.editor.text.toString()});assertTrue(memory.nativeWeights(true).substringAfter('\t').toDouble()>first)
        val saved=memory.snapshot()
        spelling("shebgqi");main {f.action("enter")}
        waitFor("Raw enter did not finish"){f.frame.raw.isEmpty()&&f.pending()==0}
        assertEquals(saved,memory.snapshot())
        spelling("shebgqi");main {f.prefs.put("learning",false)};choose();assertEquals(saved,memory.snapshot())
        val barrier=CountDownLatch(1)
        f.engine.command(main {f.gate.stamp()},0){it.getOrThrow();barrier.countDown()};assertTrue(barrier.await(20,TimeUnit.SECONDS))
        val handle=RimeEngine::class.java.getDeclaredField("handle").apply {isAccessible=true}.getLong(f.engine)
        assertTrue(RimeNative.correctionBoost(handle,"sbn")>first)
    }
    @Test fun realPinyinWakeShowsAFirstEntryWithoutAutomaticallyOpeningTheAssistant()=fixture(InputMode.ZH26,true){f->
        main {
            f.prefs.put("private",true);f.prefs.put("aiConsent",true);f.prefs.put("aiApps",f.base.packageName);f.prefs.put("aiWake",true)
            SecretStore(f.context).put("apiKey","test-fixture-only")
        }
        startRime(f)
        main {f.prefs.put("private",false);"xiaolan".forEach {f.action(it.toString())}}
        waitFor("Real pinyin wake entry did not become available"){f.frame.raw=="nihaoxiaolan"&&f.pending()==0&&views(f.root).filterIsInstance<TextView>().any {it.text.toString().endsWith(" · AI")}}
        main {
            layout(f.root);assertNull(field<Any?>(f.service,"assistantDraft"))
            assertEquals("",f.editor.text.toString())
            val entries=views(f.root.getChildAt(1)).filterIsInstance<TextView>().filter {it.text.isNotBlank()}
            assertTrue("Keyword must be the first visible candidate",entries.first().text.toString().endsWith(" · AI"))
            entries.first().performClick()
        }
        waitFor("Tapping the real wake entry did not open its configured AI panel"){f.root.panel=="assistant"}
        main {assertNull(field<Any?>(f.service,"assistantDraft"));assertEquals("",f.editor.text.toString());assertEquals(InputMode.ZH26,field<InputMode>(f.service,"mode"))}
    }
}

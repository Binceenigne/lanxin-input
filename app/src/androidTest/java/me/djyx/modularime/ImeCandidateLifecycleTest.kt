package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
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
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Production service callbacks and real Rime commands; only Context/InputConnection are injected.
 * No system IME selection, network, audio, input log, or Android hidden field is used. */
@RunWith(AndroidJUnit4::class)
class ImeCandidateLifecycleTest {
    @Test fun stripExpandedAndReturnedStripShareOneAppendOnlyPool()=fixture(InputMode.ZH26){f->
        startRime(f,"nihao")
        val initial=main {f.frame.candidates}
        main {f.action("candidates")}
        waitFor("Shared native continuation did not complete"){!field<Boolean>(f.service,"candidateLoading")&&field<EngineFrame?>(f.service,"expandedFrame")?.candidates?.size?.let {it>initial.size}==true}
        main {
            val board=field<EngineFrame>(f.service,"expandedFrame")
            assertEquals(initial,board.candidates.take(initial.size))
            assertEquals(f.frame.candidates,board.candidates)
            assertTrue(board.candidates.filter {it.source==CandidateSource.NATIVE}.all {it.nativeAbsolute})
            f.action("back_panel")
            assertEquals(board.candidates,f.frame.candidates)
            val snapshot=field<CandidateSnapshot>(f.service,"candidateSnapshot")
            board.candidates.forEach {c->assertEquals(c,snapshot.select("candidate:${snapshot.version}:${c.index}",f.gate.stamp(),InputMode.ZH26,f.frame.raw))}
        }
    }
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
        // This unattached service fixture represents a phone, not the headless AVD's
        // virtual QWERTY peripheral. Real peripheral/window tests use their own surface.
        val phone=base.createConfigurationContext(android.content.res.Configuration(base.resources.configuration).apply {
            keyboard=android.content.res.Configuration.KEYBOARD_NOKEYS
            hardKeyboardHidden=android.content.res.Configuration.HARDKEYBOARDHIDDEN_YES
        })
        val context=object:ContextWrapper(phone){override fun getSharedPreferences(name:String,mode:Int)=base.getSharedPreferences(prefix+name,mode).also {names+=prefix+name}}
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
        val ordinary=editor.onCreateInputConnection(EditorInfo())!!
        var connection:InputConnection=ordinary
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
            writer.selectionChanged(editor.selectionStart,editor.selectionEnd)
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
    private fun startRime(fixture:Fixture,raw:String="nihao"){
        val stamp=main {fixture.gate.stamp()};val latch=CountDownLatch(1);val result=AtomicReference<Result<EngineFrame>>()
        fixture.engine.start(stamp,InputMode.ZH26,false){result.set(it);latch.countDown()}
        assertTrue("Real Rime start timed out",latch.await(180,TimeUnit.SECONDS))
        val initial=result.get().getOrThrow()
        main {
            put(fixture.service,"engineAvailable",true)
            invoke(fixture.service,"applyFrame",arrayOf(EngineFrame::class.java,SessionStamp::class.java),initial,stamp)
            fixture.service.onStartInputView(null,false)
            raw.forEach {fixture.action(it.toString())}
        }
        waitFor("Real Rime did not retain the synthetic spelling"){fixture.frame.raw==raw&&fixture.pending()==0}
    }
    private fun choosePrefix(f:Fixture,word:String){
        main {f.action("candidates")}
        repeat(16){
            waitFor("The real candidate iterator did not finish"){!field<Boolean>(f.service,"candidateLoading")}
            val chosen=main {field<EngineFrame?>(f.service,"expandedFrame")?.let {value->value.candidates.firstOrNull {it.text==word}?.let {value.candidateVersion to it}}}
            if(chosen!=null){main {f.action("candidate:${chosen.first}:${chosen.second.index}")};return}
            main {assertTrue("The real dictionary has no requested prefix",field<EngineFrame>(f.service,"expandedFrame").hasNext);f.action("candidate_load")}
        }
        fail("The requested prefix was not present within the real iterator bound")
    }
    private fun nativeProofState(f:Fixture):String {
        val writer=f.writer
        fun get(name:String)=CommitController::class.java.getDeclaredField(name).apply {isAccessible=true}.get(writer)
        fun call(name:String,vararg args:Any?):Any? = CommitController::class.java.declaredMethods.single {it.name==name}.apply {isAccessible=true}.invoke(writer,*args)
        val proof=call("nativeCompositionProof",f.connection)
        val current=call("nativeSnapshot",f.connection,f.editor.selectionStart to f.editor.selectionEnd)
        val stripped=if(current!=null)call("beforeNativeComposition",f.connection,current)else null
        val last=get("lastNativeCommit")
        return JSONObject().put("compositionLength",writer.composing.length).put("commitOwner",get("commitOwner")===f.connection)
            .put("acks",(get("commitAcks") as java.util.ArrayDeque<*>).size).put("nativeComposition",get("nativeComposition")!=null)
            .put("currentProof",current!=null&&proof!=null&&call("matchesCommit",current,proof)==true)
            .put("priorCommitProof",stripped!=null&&last!=null&&call("matchesCommit",stripped,last)==true)
            .put("restartProof",writer.prepareNativeRestart(f.editor.selectionStart,f.editor.selectionEnd)!=null).toString()
    }
    private fun personal(f:Fixture,block:(PersonalLexicon)->Unit){
        val folder=File(f.base.cacheDir,"candidate-personal-${UUID.randomUUID()}")
        val context=object:ContextWrapper(f.context){override fun getFilesDir()=folder;override fun getApplicationContext():Context=this}
        val lexicon=PersonalLexicon(AppPrefs(context));lexicon.warmUp()
        main {put(f.service,"personalLexicon\$delegate",lazy {lexicon});f.prefs.put("learning",true)}
        try {block(lexicon)}finally {
            val drained=CountDownLatch(1);field<ExecutorService>(f.service,"localWorker").execute {drained.countDown()};assertTrue(drained.await(20,TimeUnit.SECONDS));folder.deleteRecursively()
        }
    }
    private fun wordUses(f:Fixture,word:String):Long = field<AiWordMemory>(f.service,"aiWords").snapshot().getString("words")
        .lineSequence().firstOrNull {it.substringAfterLast('\t')==word}?.substringBefore('\t')?.toLong()?:0
    private fun capturePersonalRanking(f:Fixture){
        val folder=File(instrumentation.targetContext.filesDir,"personal-ranking").apply {mkdirs()}
        repeat(8){f.publish(f.frame)}
        val times=(0 until 96).map {val start=SystemClock.elapsedRealtimeNanos();f.publish(f.frame);(SystemClock.elapsedRealtimeNanos()-start)/1e6}.sorted()
        File(folder,"performance.json").writeText(JSONObject().put("samples",times.size).put("p50Ms",times[47]).put("p95Ms",times[91]).put("maxMs",times.last())
            .put("scope","Warm production publishFrame including personal recall, ranking and native view binding; excludes decoding and physical screen presentation").toString(2))
        layout(f.root)
        val image=android.graphics.Bitmap.createBitmap(f.root.width,f.root.height,android.graphics.Bitmap.Config.ARGB_8888)
        image.eraseColor(f.root.theme.canvas.toInt());f.root.draw(android.graphics.Canvas(image))
        File(folder,"ai-word-first.png").outputStream().use {image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};image.recycle()
    }
    @Test fun savedAiWordLeadsImmediatelyAndSurvivesSpaceExpandedSelectionAndReentry()=fixture(InputMode.ZH26,true){f->personal(f){lexicon->
        val word="蓝心词舟";val raw="lanxincizhou"
        startRime(f,raw)
        main {assertTrue(f.frame.candidates.none {it.source==CandidateSource.NATIVE&&it.text==word})}
        assertEquals(1,lexicon.addWords(listOf(word),"ai").added)
        main {f.publish(f.frame);layout(f.root);assertEquals(word,f.frame.candidates.first().text);assertEquals(CandidateSource.MEMORY,f.frame.candidates.first().source)
            capturePersonalRanking(f)
            val label=views(f.root).filterIsInstance<TextView>().single {it.text.toString()==word};assertEquals(f.root.theme.accent.toInt(),label.currentTextColor)
            assertEquals(0L,wordUses(f,word));f.action("space")}
        waitFor("Saved AI first choice was not committed by Space"){f.frame.raw.isEmpty()&&f.pending()==0&&f.editor.text.toString()==word}
        waitFor("Personal usage was not persisted"){lexicon.items().single().frequency==2}
        assertEquals(1L,main {wordUses(f,word)})
        main {raw.forEach {f.action(it.toString())}}
        waitFor("Saved word did not return as first choice"){f.frame.raw==raw&&f.pending()==0&&f.frame.candidates.firstOrNull()?.text==word}
        main {f.action("candidates")}
        waitFor("Expanded native menu lost the personal word"){field<EngineFrame?>(f.service,"expandedFrame")?.candidates?.firstOrNull()?.text==word&&field<Boolean>(f.service,"candidateLoading")==false}
        main {layout(f.root);views(f.root).filterIsInstance<TextView>().single {it.text.toString()==word}.performClick()}
        waitFor("Expanded personal choice did not commit"){f.frame.raw.isEmpty()&&f.pending()==0&&f.editor.text.toString()==word+word}
        waitFor("Second personal usage was not persisted"){lexicon.items().single().frequency==3}
        assertEquals(2L,main {wordUses(f,word)})
    }}
    @Test fun aSavedNativeDuplicateKeepsItsAddressAndVisualHighlightAndLearnsEachChoiceOnce()=fixture(InputMode.ZH26,true){f->personal(f){lexicon->
        startRime(f)
        val original=main {f.frame};val target=original.candidates.first {it.source==CandidateSource.NATIVE&&it.index>0&&it.text.length==2&&it.corrections.isEmpty()&&it.comment=="ni'hao"&&it.text.codePoints().allMatch {c->Character.UnicodeScript.of(c)==Character.UnicodeScript.HAN}}
        lexicon.upsertBatch(listOf(JSONObject().put("id","saved_duplicate").put("word",target.text).put("code","ni hao").put("language","zh").put("frequency",1)),"ai")
        repeat(2){round->
            main {
                f.publish(f.frame);layout(f.root)
                assertEquals(target.text,f.frame.candidates.first().text);assertEquals(target.index,f.frame.candidates.first().index);assertEquals(CandidateSource.NATIVE,f.frame.candidates.first().source)
                assertEquals(1,f.frame.candidates.count {it.text==target.text})
                val labels=views(f.root).filterIsInstance<TextView>()
                assertEquals(f.root.theme.accent.toInt(),labels.single {it.text.toString()==target.text}.currentTextColor)
                assertEquals(f.root.theme.label.toInt(),labels.single {it.text.toString()==original.candidates.first().text}.currentTextColor)
                labels.single {it.text.toString()==target.text}.performClick()
            }
            waitFor("Promoted native address selected a different word"){f.pending()==0&&f.frame.raw.isEmpty()&&f.editor.text.toString()==target.text.repeat(round+1)}
            waitFor("Native duplicate did not update its personal frequency"){lexicon.items().single().frequency==round+2}
            assertEquals((round+1).toLong(),main {wordUses(f,target.text)})
            if(round==0){main {"nihao".forEach {f.action(it.toString())}};waitFor("Native duplicate did not decode again"){f.frame.raw=="nihao"&&f.pending()==0}}
        }
    }}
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
                val residue=views(slot).filterIsInstance<TextView>()
                assertFalse("The committed word must disappear during dictionary IO",residue.any {it.text.toString()=="你好"})
                assertTrue("Unchosen pixels may remain, but their old targets must be revoked",residue.none {it.isEnabled&&it.isClickable})
            }
        }finally {release.countDown()}
    }
    @Test fun acceptedCandidateClearsBeforeABusyNativeQueueCanCommitIt()=fixture(InputMode.ZH26,true){fixture->
        main {fixture.prefs.put("private",true)}
        startRime(fixture)
        main {fixture.prefs.put("private",false)}
        val entered=CountDownLatch(1);val release=CountDownLatch(1)
        val worker=RimeEngine::class.java.getDeclaredField("worker").apply {isAccessible=true}.get(null) as ExecutorService
        worker.execute {entered.countDown();release.await(20,TimeUnit.SECONDS)}
        assertTrue("The deliberate native barrier did not start",entered.await(5,TimeUnit.SECONDS))
        val slot=main {fixture.root.getChildAt(1)}
        val layer=main {(slot as ViewGroup).getChildAt(0)}
        try {
            main {
                val chosen=fixture.frame.candidates.first {it.text=="你好"}
                val oldAction="candidate:${fixture.frame.candidateVersion}:${chosen.index}"
                fixture.action(oldAction)
                layout(fixture.root)
                assertEquals("The native barrier must still defer the host write","",fixture.editor.text.toString())
                assertEquals(1,fixture.pending())
                assertSame(layer,(slot as ViewGroup).getChildAt(0));assertEquals(fixture.root.dp(42),slot.height)
                val residue=views(slot).filterIsInstance<TextView>()
                assertFalse("An accepted candidate remained visible before the native callback",residue.any {it.text.toString()=="你好"})
                assertTrue("Unchosen pixels must not retain a stale click binding",residue.none {it.isEnabled&&it.isClickable})
                assertNull(field<CandidateSnapshot?>(fixture.service,"candidateSnapshot"))
                fixture.action(oldAction)
                assertEquals("A stale second touch queued the same selection again",1,fixture.pending())
                // The later revision must not cancel the already accepted ordered commit.
                fixture.action("n")
            }
        }finally {release.countDown()}
        waitFor("The ordered selection or subsequent letter was lost"){
            fixture.editor.text.toString()=="你好"&&fixture.frame.raw=="n"&&fixture.pending()==0
        }
    }
    @Test fun acceptedExpandedCandidateClearsWhileItsNativeSelectionIsStillQueued()=fixture(InputMode.ZH26,true){fixture->
        main {fixture.prefs.put("private",true)}
        startRime(fixture)
        main {fixture.prefs.put("private",false);fixture.action("candidates")}
        waitFor("The real expanded native page was not loaded"){
            fixture.root.panel=="candidates"&&!field<Boolean>(fixture.service,"candidateLoading")&&
                field<EngineFrame?>(fixture.service,"expandedFrame")?.candidates?.any {it.text=="你好"}==true
        }
        val entered=CountDownLatch(1);val release=CountDownLatch(1)
        val worker=RimeEngine::class.java.getDeclaredField("worker").apply {isAccessible=true}.get(null) as ExecutorService
        worker.execute {entered.countDown();release.await(20,TimeUnit.SECONDS)}
        assertTrue(entered.await(5,TimeUnit.SECONDS))
        try {
            main {
                val snapshot=field<CandidateSnapshot>(fixture.service,"expandedSnapshot")
                val displayed=field<EngineFrame>(fixture.service,"expandedFrame")
                val chosen=displayed.candidates.first {it.text=="你好"}
                val action="candidate:${snapshot.version}:${chosen.index}"
                fixture.action(action);layout(fixture.root)
                assertEquals("",fixture.editor.text.toString());assertEquals(1,fixture.pending())
                assertEquals("candidates",fixture.root.panel)
                assertTrue("The expanded list retained the accepted word",views(fixture.root).filterIsInstance<TextView>().none {it.text.toString()=="你好"})
                assertNull(field<CandidateSnapshot?>(fixture.service,"expandedSnapshot"))
                assertSame("Selection evidence must survive the visual clear",displayed,field<EngineFrame>(fixture.service,"expandedFrame"))
                fixture.action(action);assertEquals(1,fixture.pending())
            }
        }finally {release.countDown()}
        waitFor("The queued expanded native choice did not commit exactly once"){
            fixture.editor.text.toString()=="你好"&&fixture.frame.raw.isEmpty()&&fixture.pending()==0
        }
    }
    @Test fun privacyRestartInvalidatesAnAcceptedChoiceBeforeItsDelayedNativeCallback()=fixture(InputMode.ZH26,true){fixture->
        main {fixture.prefs.put("private",true)}
        startRime(fixture)
        main {fixture.prefs.put("private",false)}
        val entered=CountDownLatch(1);val release=CountDownLatch(1)
        val worker=RimeEngine::class.java.getDeclaredField("worker").apply {isAccessible=true}.get(null) as ExecutorService
        worker.execute {entered.countDown();release.await(20,TimeUnit.SECONDS)}
        assertTrue(entered.await(5,TimeUnit.SECONDS))
        try {
            main {
                val chosen=fixture.frame.candidates.first {it.text=="你好"}
                fixture.action("candidate:${fixture.frame.candidateVersion}:${chosen.index}")
                fixture.prefs.put("private",true)
                invoke(fixture.service,"restartInputState",emptyArray())
            }
        }finally {release.countDown()}
        waitFor("The privacy restart did not finish its new native session"){
            field<Boolean>(fixture.service,"engineAvailable")&&fixture.pending()==0&&fixture.frame.raw.isEmpty()
        }
        main {assertEquals("An invalidated callback wrote across the privacy boundary","",fixture.editor.text.toString())}
    }
    @Test fun delayedOwnCandidateCommitAcknowledgementPreservesTheNextRealPinyin()=fixture(InputMode.ZH26,true){fixture->
        main {fixture.prefs.put("private",true)}
        startRime(fixture)
        main {
            fixture.prefs.put("private",false)
            val chosen=fixture.frame.candidates.first {it.text=="你好"}
            fixture.action("candidate:${fixture.frame.candidateVersion}:${chosen.index}")
            fixture.action("n")
        }
        waitFor("The real ordered choice and following key did not complete"){
            fixture.editor.text.toString()=="你好"&&fixture.frame.raw=="n"&&fixture.pending()==0
        }
        main {
            val epoch=fixture.gate.epoch
            // Editors, particularly threaded browser editors, acknowledge commitText later.
            // This is the exact selection acknowledgement of the preceding real native commit.
            fixture.service.onUpdateSelection(0,0,2,2,-1,-1)
            assertEquals("An acknowledgement erased the next real native composition","n",fixture.frame.raw)
            assertEquals("An own commit acknowledgement restarted the native session",epoch,fixture.gate.epoch)
            assertNotNull("The retained spelling lost its current display binding",field<CandidateSnapshot?>(fixture.service,"candidateSnapshot"))
            assertEquals(fixture.gate.stamp(),field<CandidateSnapshot>(fixture.service,"candidateSnapshot").stamp)
            fixture.action("enter")
        }
        waitFor("The following spelling could not be committed as its original letters"){
            fixture.editor.text.toString()=="你好n"&&fixture.frame.raw.isEmpty()&&fixture.pending()==0
        }
    }
    @Test fun windowedBrowserAcknowledgementKeepsUnselectedSyllables()=browserPrefix(0)
    @Test fun surroundingOnlyBrowserAcknowledgementKeepsUnselectedSyllables()=browserPrefix(1)
    @Test fun legacyCursorWindowAcknowledgementKeepsUnselectedSyllables()=browserPrefix(2)
    @Test fun windowedBrowserForeignReplacementStillInvalidatesUnselectedSyllables()=browserPrefix(0,true)
    @Test fun windowedHostPreeditKeepsPartialChoiceAndItsDelayedCommitAck()=browserPrefix(0,host=true)
    @Test fun surroundingOnlyHostPreeditKeepsPartialChoiceAndItsDelayedCommitAck()=browserPrefix(1,host=true)
    @Test fun legacyCursorHostPreeditKeepsPartialChoiceAndItsDelayedCommitAck()=browserPrefix(2,host=true)
    private fun browserPrefix(readMode:Int,foreign:Boolean=false,host:Boolean=false)=fixture(InputMode.ZH26,true){f->
        val prefix="原有网页内容".repeat(32)
        main {
            f.prefs.put("private",true)
            f.editor.setText(prefix+"末尾");f.editor.setSelection(prefix.length)
            f.connection=object:InputConnectionWrapper(f.ordinary,false){
                override fun getExtractedText(request:ExtractedTextRequest?,flags:Int):android.view.inputmethod.ExtractedText? {
                    if(readMode!=0)return null
                    val value=super.getExtractedText(request,flags)?:return null
                    val offset=(minOf(value.selectionStart,value.selectionEnd)-128).coerceAtLeast(0)
                    return android.view.inputmethod.ExtractedText().apply {
                        text=value.text.subSequence(offset,value.text.length);startOffset=offset
                        selectionStart=value.selectionStart-offset;selectionEnd=value.selectionEnd-offset
                        partialStartOffset=-1;partialEndOffset=-1
                    }
                }
                override fun getSurroundingText(beforeLength:Int,afterLength:Int,flags:Int):android.view.inputmethod.SurroundingText? =
                    if(readMode==2)null else super.getSurroundingText(beforeLength,afterLength,flags)
            }
            f.writer.forget();f.writer.selectionChanged(prefix.length,prefix.length)
        }
        startRime(f,"woaini")
        main {f.prefs.put("private",false);if(host){f.prefs.put("screenPreeditLocation","host");f.publish(f.frame)}}
        choosePrefix(f,"我")
        waitFor("The real partial choice did not leave its suffix"){f.pending()==0&&f.frame.raw=="aini"}
        main {
            assertEquals(prefix+"我"+(if(host)f.frame.preedit.ifEmpty {f.frame.raw}else"")+"末尾",f.editor.text.toString())
            val compositionEnd=prefix.length+1+f.writer.composing.length
            val stamp=f.gate.stamp()
            if(foreign){f.editor.setText(prefix+"你末尾");f.editor.setSelection(prefix.length+1)}
            val proofBefore=nativeProofState(f)
            f.service.onUpdateSelection(prefix.length,prefix.length,prefix.length+1,prefix.length+1,-1,-1)
            if(foreign){
                assertTrue("A foreign same-length replacement retained the native epoch",f.gate.epoch>stamp.epoch)
                assertEquals("",f.frame.raw);assertEquals(prefix+"你末尾",f.editor.text.toString());return@main
            }
            assertEquals("Windowed browser extraction erased unselected syllables; before="+proofBefore+" after="+nativeProofState(f),"aini",f.frame.raw)
            assertEquals(stamp.epoch,f.gate.epoch)
            assertFalse("Native acknowledgement retained an AI revision",f.gate.accepts(stamp))
            if(host){f.service.onUpdateSelection(prefix.length+1,prefix.length+1,compositionEnd,compositionEnd,prefix.length+1,compositionEnd);assertEquals("aini",f.frame.raw)}
            f.action("enter")
        }
        if(foreign){waitFor("The foreign browser edit did not retire its old queue"){f.pending()==0};return@fixture}
        waitFor("The remaining original spelling was lost or duplicated"){f.pending()==0&&f.frame.raw.isEmpty()&&f.editor.text.toString()==prefix+"我aini末尾"}
    }
    @Test fun sameEditorRestartAfterFirstLetterKeepsTheColdSpelling()=fixture(InputMode.ZH26,true){f->
        fun info()=EditorInfo().apply {packageName=f.base.packageName;inputType=android.text.InputType.TYPE_CLASS_TEXT;initialSelStart=0;initialSelEnd=0}
        main {f.service.onStartInput(info(),false)}
        startRime(f,"w")
        main {
            val epoch=f.gate.epoch;f.connection=InputConnectionWrapper(f.ordinary,false)
            f.service.onStartInput(info(),true);f.service.onStartInputView(info(),true)
            assertEquals(epoch,f.gate.epoch);assertEquals("w",f.frame.raw);f.action("o")
        }
        waitFor("The first spelling did not survive the same-field reconnect"){f.pending()==0&&f.frame.raw=="wo"}
    }
    @Test fun lateInitialSelectionAcknowledgementDoesNotEraseTheFirstSpelling()=fixture(InputMode.ZH26,true){f->
        main {f.writer.forget();f.writer.selectionChanged(-1,-1)}
        startRime(f,"w")
        main {
            val stamp=f.gate.stamp();f.service.onUpdateSelection(-1,-1,0,0,-1,-1)
            assertEquals("An initializing caret erased the first key","w",f.frame.raw)
            assertEquals(stamp.epoch,f.gate.epoch);assertFalse(f.gate.accepts(stamp))
            assertEquals(f.gate.stamp(),field<CandidateSnapshot>(f.service,"candidateSnapshot").stamp)
            f.action("o")
        }
        waitFor("The initialized caret did not retain ordered spelling"){f.pending()==0&&f.frame.raw=="wo"}
    }
    @Test fun changedFieldOrForeignTextCannotReuseAFirstLetterSession() {
        for(kind in 0..2)fixture(InputMode.ZH26,true){f->
            fun info()=EditorInfo().apply {packageName=f.base.packageName;inputType=android.text.InputType.TYPE_CLASS_TEXT;initialSelStart=0;initialSelEnd=0}
            main {f.service.onStartInput(info(),false)};startRime(f,"w")
            main {
                val epoch=f.gate.epoch
                val next=info();if(kind==0)next.fieldId=1 else if(kind==1)f.editor.setText("外部变化")
                f.service.onStartInput(next,kind!=2)
                assertTrue("A changed input target retained an obsolete native session",f.gate.epoch>epoch)
                assertEquals("",f.frame.raw)
            }
            waitFor("The replacement native session did not start"){f.pending()==0}
        }
    }
    @Test fun sameEditorBrowserRestartKeepsPartialChoiceAndNextKey()=restartPrefix(false)
    @Test fun sameEditorBrowserRestartKeepsHostPreeditAndNextKey()=restartPrefix(true)
    @Test fun reconnectRetainsAConsumedCommitForTheNewConnectionInitialization()=restartPrefix(true,true)
    @Test fun hiddenHostPreeditSurvivesReconnectAndSeparateCommitAndClearReceipts()=restartPrefix(true,hideBefore=true)
    private fun restartPrefix(host:Boolean,ackBefore:Boolean=false,hideBefore:Boolean=false)=fixture(InputMode.ZH26,true){f->
        fun info()=EditorInfo().apply {packageName=f.base.packageName;inputType=android.text.InputType.TYPE_CLASS_TEXT;initialSelStart=f.editor.selectionStart;initialSelEnd=f.editor.selectionEnd}
        main {f.service.onStartInput(info(),false)}
        startRime(f,"woaini")
        if(host)main {f.prefs.put("screenPreeditLocation","host");f.publish(f.frame)}
        choosePrefix(f,"我")
        waitFor("The selected prefix did not reach the synthetic browser"){f.pending()==0&&f.frame.raw=="aini"}
        main {
            assertEquals("我"+(if(host)f.frame.preedit.ifEmpty {f.frame.raw}else""),f.editor.text.toString())
            if(ackBefore){f.service.onUpdateSelection(0,0,1,1,-1,-1);assertEquals("aini",f.frame.raw)}
            val stamp=f.gate.stamp()
            val proof=nativeProofState(f)
            val oldPreeditEnd=f.editor.selectionEnd
            if(hideBefore)f.service.onFinishInputView(false)
            f.connection=InputConnectionWrapper(f.ordinary,false)
            f.service.onStartInput(info(),true)
            f.service.onStartInputView(info(),true)
            assertEquals("Restarting the same browser editor erased its tail; before="+proof+" after="+nativeProofState(f),"aini",f.frame.raw)
            assertEquals(stamp.epoch,f.gate.epoch)
            assertFalse("Restart retained a strict AI revision",f.gate.accepts(stamp))
            f.service.onUpdateSelection(0,0,1,1,-1,-1)
            assertEquals("A native receipt arriving after reconnect erased its tail","aini",f.frame.raw)
            if(hideBefore){f.service.onUpdateSelection(oldPreeditEnd,oldPreeditEnd,1,1,-1,-1);assertEquals("A distinct composing-clear receipt reused the commit receipt","aini",f.frame.raw)}
            f.action("n")
        }
        waitFor("The rebound browser did not accept the next real key"){f.pending()==0&&f.frame.raw=="ainin"}
        if(host)main {assertEquals("我"+f.frame.preedit.ifEmpty {f.frame.raw},f.editor.text.toString())}
    }
    @Test fun provenLateHostPreeditAckPreservesRealPinyinButStillInvalidatesAiRevision()=fixture(InputMode.ZH26,true){fixture->
        main {fixture.prefs.put("private",true);fixture.prefs.put("screenPreeditLocation","host")}
        startRime(fixture,"")
        main {fixture.prefs.put("private",false);fixture.action("n")}
        waitFor("The first real host preedit did not arrive"){fixture.frame.raw=="n"&&fixture.editor.text.toString()=="n"&&fixture.pending()==0}
        main {fixture.action("i")}
        waitFor("The newer host preedit did not arrive"){fixture.frame.raw=="ni"&&fixture.editor.text.toString()=="ni"&&fixture.pending()==0}
        main {
            val before=fixture.gate.stamp()
            fixture.service.onUpdateSelection(0,0,1,1,0,1)
            assertEquals("The delayed n acknowledgement erased ni","ni",fixture.frame.raw)
            assertEquals(before.epoch,fixture.gate.epoch)
            assertFalse("A proven native ACK relaxed strict AI revision checks",fixture.gate.accepts(before))
            assertEquals(fixture.gate.stamp(),field<CandidateSnapshot>(fixture.service,"candidateSnapshot").stamp)
            fixture.action("enter")
        }
        waitFor("The preserved original spelling was duplicated or lost"){fixture.editor.text.toString()=="ni"&&fixture.frame.raw.isEmpty()&&fixture.pending()==0}
    }
    @Test fun sameLengthHostReplacementInvalidatesRealPinyinDespiteAnOldComposingRange()=fixture(InputMode.ZH26,true){fixture->
        main {fixture.prefs.put("private",true);fixture.prefs.put("screenPreeditLocation","host")}
        startRime(fixture,"")
        main {fixture.prefs.put("private",false);fixture.action("n");fixture.action("i")}
        waitFor("The real host composition did not arrive"){fixture.frame.raw=="ni"&&fixture.editor.text.toString()=="ni"&&fixture.pending()==0}
        main {
            val before=fixture.gate.stamp()
            fixture.connection.setComposingText("xy",1)
            fixture.service.onUpdateSelection(0,0,1,1,0,1)
            assertTrue("An old range hid the host's replacement",fixture.gate.epoch>before.epoch)
            assertFalse(fixture.gate.accepts(before))
            assertEquals("",fixture.frame.raw)
            assertEquals("A rejected proof changed foreign editor text","xy",fixture.editor.text.toString())
        }
        waitFor("The replaced editor's native session did not restart"){fixture.pending()==0}
        main {assertEquals("xy",fixture.editor.text.toString())}
    }
    @Test fun ownCommitAcknowledgementRebindsARealKeyStillWaitingOnTheNativeQueue()=fixture(InputMode.ZH26,true){fixture->
        main {fixture.prefs.put("private",true)}
        startRime(fixture)
        main {
            fixture.prefs.put("private",false)
            val chosen=fixture.frame.candidates.first {it.text=="你好"}
            fixture.action("candidate:${fixture.frame.candidateVersion}:${chosen.index}")
        }
        waitFor("The real candidate did not commit"){fixture.editor.text.toString()=="你好"&&fixture.frame.raw.isEmpty()&&fixture.pending()==0}
        val entered=CountDownLatch(1);val release=CountDownLatch(1)
        val worker=RimeEngine::class.java.getDeclaredField("worker").apply {isAccessible=true}.get(null) as ExecutorService
        worker.execute {entered.countDown();release.await(20,TimeUnit.SECONDS)}
        assertTrue(entered.await(5,TimeUnit.SECONDS))
        try {
            main {
                fixture.action("n");assertEquals(1,fixture.pending())
                val before=fixture.gate.stamp()
                fixture.service.onUpdateSelection(0,0,2,2,-1,-1)
                assertEquals("An own acknowledgement replaced the editor epoch",before.epoch,fixture.gate.epoch)
                assertFalse("AI still accepted the older input revision",fixture.gate.accepts(before))
            }
        }finally {release.countDown()}
        waitFor("The acknowledged native queue did not deliver the following key"){fixture.frame.raw=="n"&&fixture.pending()==0}
        main {
            assertEquals("The completed key retained a stale candidate revision",fixture.gate.stamp(),field<CandidateSnapshot>(fixture.service,"candidateSnapshot").stamp)
            fixture.action("enter")
        }
        waitFor("The queued original letter did not commit exactly once"){fixture.editor.text.toString()=="你好n"&&fixture.frame.raw.isEmpty()&&fixture.pending()==0}
    }
    @Test fun aRealCursorMoveAfterACommitStillInvalidatesTheFollowingPinyin()=fixture(InputMode.ZH26,true){fixture->
        main {fixture.prefs.put("private",true)}
        startRime(fixture)
        main {
            fixture.prefs.put("private",false)
            val chosen=fixture.frame.candidates.first {it.text=="你好"}
            fixture.action("candidate:${fixture.frame.candidateVersion}:${chosen.index}");fixture.action("n")
        }
        waitFor("The real candidate and next spelling did not complete"){fixture.editor.text.toString()=="你好"&&fixture.frame.raw=="n"&&fixture.pending()==0}
        main {
            val epoch=fixture.gate.epoch
            fixture.editor.setSelection(1)
            fixture.service.onUpdateSelection(0,0,1,1,-1,-1)
            assertTrue("A foreign caret location retained the old native session",fixture.gate.epoch>epoch)
            assertEquals("A real cursor move retained its obsolete spelling","",fixture.frame.raw)
        }
        waitFor("The relocated editor's new session did not initialize"){fixture.pending()==0}
        main {assertEquals("你好",fixture.editor.text.toString());assertEquals(1,fixture.editor.selectionStart)}
    }
    @Test fun lengthFilteredNativeDispatchCannotHideARealMoveToItsPredictedCaret()=fixture(InputMode.ZH26,true){fixture->
        main {fixture.prefs.put("private",true)}
        startRime(fixture)
        main {
            fixture.prefs.put("private",false)
            fixture.editor.setText("你好原文");fixture.editor.setSelection(0)
            fixture.writer.selectionChanged(0,0)
            fixture.editor.filters=arrayOf(android.text.InputFilter.LengthFilter(4))
            val chosen=fixture.frame.candidates.first {it.text=="你好"}
            fixture.action("candidate:${fixture.frame.candidateVersion}:${chosen.index}");fixture.action("n")
        }
        waitFor("The real filtered selection and following key did not finish"){
            fixture.editor.text.toString()=="你好原文"&&fixture.frame.raw=="n"&&fixture.pending()==0
        }
        main {
            assertEquals("The full editor must have filtered the native insertion",0,fixture.editor.selectionStart)
            val epoch=fixture.gate.epoch
            fixture.editor.setSelection(2)
            // The old text deliberately equals the proposed insertion at this position.
            fixture.service.onUpdateSelection(0,0,2,2,-1,-1)
            assertTrue("A filtered dispatch hid the user's actual caret relocation",fixture.gate.epoch>epoch)
            assertEquals("A real relocation retained obsolete native spelling","",fixture.frame.raw)
        }
        waitFor("The relocated filtered editor did not finish restarting"){fixture.pending()==0}
        main {assertEquals("你好原文",fixture.editor.text.toString());assertEquals(2,fixture.editor.selectionStart)}
    }
    @Test fun delayedOwnCommitRebindsAnOpenChineseCandidateBoard()=fixture(InputMode.ZH26,true){fixture->
        main {fixture.prefs.put("private",true)}
        startRime(fixture)
        main {
            fixture.prefs.put("private",false)
            val chosen=fixture.frame.candidates.first {it.text=="你好"}
            fixture.action("candidate:${fixture.frame.candidateVersion}:${chosen.index}");fixture.action("n")
        }
        waitFor("The real native prefix and following key did not finish"){
            fixture.editor.text.toString()=="你好"&&fixture.frame.raw=="n"&&fixture.pending()==0
        }
        main {fixture.action("candidates")}
        waitFor("The real Chinese candidate board did not load"){
            fixture.root.panel=="candidates"&&!field<Boolean>(fixture.service,"candidateLoading")&&
                field<EngineFrame?>(fixture.service,"expandedFrame")?.candidates?.isNotEmpty()==true
        }
        val committed=AtomicReference<String>()
        main {
            val before=field<CandidateSnapshot>(fixture.service,"expandedSnapshot")
            val displayed=field<EngineFrame>(fixture.service,"expandedFrame")
            val chosen=displayed.candidates.first {it.source==CandidateSource.NATIVE}
            fixture.service.onUpdateSelection(0,0,2,2,-1,-1)
            val current=field<CandidateSnapshot>(fixture.service,"expandedSnapshot")
            assertEquals("The open Chinese board retained an obsolete revision",fixture.gate.stamp(),current.stamp)
            assertTrue("The acknowledged board did not get a new touch binding",current.version>before.version)
            assertEquals("candidates",fixture.root.panel);assertEquals("n",fixture.frame.raw)
            fixture.action("candidate:${before.version}:${chosen.index}")
            assertEquals("The obsolete board touch still selected a word",0,fixture.pending())
            committed.set("你好"+chosen.text)
            fixture.action("candidate:${current.version}:${chosen.index}")
        }
        waitFor("The rebound real Chinese candidate was not selectable"){
            fixture.editor.text.toString()==committed.get()&&fixture.frame.raw.isEmpty()&&fixture.pending()==0
        }
    }
    private class CountingConnection(target:InputConnection):InputConnectionWrapper(target,false){
        var reads=0
        override fun getSelectedText(flags:Int):CharSequence?{reads++;return super.getSelectedText(flags)}
        override fun getTextBeforeCursor(length:Int,flags:Int):CharSequence?{reads++;return super.getTextBeforeCursor(length,flags)}
        override fun getExtractedText(request:ExtractedTextRequest?,flags:Int):android.view.inputmethod.ExtractedText?{reads++;return super.getExtractedText(request,flags)}
    }
    @Test fun disabledAiFeaturesNeverReadTheHostOnLocalPinyinCallbacksEvenWithCloudConsent()=fixture(InputMode.ZH26,true){fixture->
        main {fixture.prefs.put("private",true)}
        startRime(fixture)
        val counted=main {
            fixture.prefs.raw.edit().putBoolean("private",false).putBoolean("aiConsent",true).putString("aiApps",fixture.base.packageName)
                .putBoolean("aiInputMode",false).putBoolean("aiInline",false).putBoolean("aiProofread",false).putBoolean("aiWake",false).apply()
            CountingConnection(fixture.connection).also {put(fixture.service,"writer",CommitController {it})}
        }
        main {fixture.action("n")}
        waitFor("The real local key was not decoded"){fixture.frame.raw=="nihaon"&&fixture.pending()==0}
        main {assertEquals("Disabled cloud features queried editor content during local decoding",0,counted.reads)}
    }
    @Test fun commitEligibilityReadsOneConsistentHostContext()=fixture(InputMode.ZH26,true){fixture->
        main {
            put(fixture.service,"active",true);put(fixture.service,"viewVisible",true)
            fixture.prefs.raw.edit().putBoolean("aiConsent",true).putString("aiApps",fixture.base.packageName)
                .putBoolean("aiInputMode",false).putBoolean("aiInline",false).putBoolean("aiProofread",false).apply()
            fixture.editor.setText("固定测试正文");fixture.editor.setSelection(fixture.editor.length())
            val counted=CountingConnection(fixture.connection)
            put(fixture.service,"writer",CommitController {counted})
            invoke(fixture.service,"markCommitted",arrayOf(CommitOrigin::class.java),CommitOrigin.KEYBOARD)
            assertEquals("One eligibility decision repeated synchronous host context reads",1,counted.reads)
        }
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
    @Test fun nativeToolShortcutsOpenTheirPromptDirectlyWithoutChangingTheKeyboard()=fixture(InputMode.EN26,true){f->
        main {
            f.prefs.put("aiConsent",true);f.prefs.put("aiApps",f.base.packageName);f.prefs.put("apiBase","https://fixture.invalid/v1");f.prefs.put("model","fixture-model");f.prefs.put("aiReasoningFormat","effort")
            SecretStore(f.context).put("apiKey","synthetic-test-key");f.service.onStartInputView(null,false)
            for((tool,kind) in listOf("agent" to "agent","quick_translate" to "translate","quick_write" to "write")){
                f.action(tool);layout(f.root);assertNotNull(field<Any?>(f.service,"assistantDraft"));assertEquals(kind,field<String>(f.service,"draftKind"));assertTrue(field<Boolean>(f.service,"assistantDraftFocused"))
                assertEquals(InputMode.EN26,field<InputMode>(f.service,"mode"));assertEquals("",f.root.panel);assertEquals("",f.editor.text.toString())
                if(tool=="agent"){
                    assertNotNull(f.root.findViewWithTag<View>("agent_transcript_scroll"));f.action("ai_prompt_option");layout(f.root)
                    f.root.findViewWithTag<View>("assistant_choice_low").performClick();assertEquals("low",field<String>(f.service,"agentThinking"));assertEquals("",f.root.panel)
                }
            }
        }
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

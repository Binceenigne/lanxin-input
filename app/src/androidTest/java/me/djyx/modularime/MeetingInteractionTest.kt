package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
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
import me.djyx.modularime.engine.AssociationEngine
import me.djyx.modularime.engine.AuxiliaryLookup
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.handwriting.InkProvider
import me.djyx.modularime.ime.AssistantDraft
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.speech.OfflineSpeech
import me.djyx.modularime.speech.CloudSpeechProbe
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
    private fun waitFor(message:String,details:(()->String)?=null,condition:()->Boolean){
        val deadline=SystemClock.uptimeMillis()+25000
        while(SystemClock.uptimeMillis()<deadline){if(main(condition))return;SystemClock.sleep(10)}
        fail(message+(details?.let {"; "+main(it)}?:""))
    }
    private fun layout(root:KeyboardRoot){repeat(2){root.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}}
    private fun views(view:View):Sequence<View> = sequence {yield(view);if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(views(view.getChildAt(i)))}
    private inner class Fixture(mode:InputMode) {
        val context=ResourceTestFixtures.isolatedContext("meeting")
        val editor=EditText(context).apply {inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE;setText("");setSelection(0)}
        val ordinary=editor.onCreateInputConnection(EditorInfo())!!
        var connection:InputConnection=ordinary
        var editorOptions=0
        var editorType=InputType.TYPE_CLASS_TEXT
        var hasConnection=true
        val service=object:ModularImeService(){
            override fun getCurrentInputConnection()=if(hasConnection)connection else null
            override fun getCurrentInputEditorInfo()=EditorInfo().apply {inputType=editorType;imeOptions=editorOptions;packageName=context.packageName}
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
        val writer=CommitController {(if(field<Boolean>(service,"assistantDraftFocused"))field<AssistantDraft?>(service,"assistantDraft")?.connection else null)?:connection}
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
        fun press(code:Int,meta:Int=0,device:Int=0){
            val now=SystemClock.uptimeMillis()
            fun event(action:Int)=KeyEvent(now,now,action,code,0,meta,device,0,0,InputDevice.SOURCE_KEYBOARD)
            val down=event(KeyEvent.ACTION_DOWN);val up=event(KeyEvent.ACTION_UP)
            val handled=service.onKeyDown(code,down)
            if(!handled)editor.dispatchKeyEvent(down)
            assertEquals("Down/up routing diverged",handled,service.onKeyUp(code,up))
            if(!handled)editor.dispatchKeyEvent(up)
        }
        fun seedEntry(id:String,word:String,code:String,language:String,frequency:Int){PersonalLexicon(prefs).upsert(JSONObject().put("id",id).put("word",word).put("code",code).put("language",language).put("frequency",frequency))}
        fun choose(word:String){val displayed=if(root.hardwareMode)field<EngineFrame>(service,"hardwareFrame")else frame;val candidate=displayed.candidates.single {it.text==word&&it.comment=="个人词库"};action("candidate:${displayed.candidateVersion}:${candidate.index}")}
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
            // Confirmed-word persistence is deliberately asynchronous. Drain this
            // fixture's writer before deleting its isolated directory.
            cleanup {
                val auxiliary=field<Any>(f.service,"auxiliary")
                val auxiliaryWorker=auxiliary.javaClass.getDeclaredField("worker").apply {isAccessible=true}.get(auxiliary) as ExecutorService
                val associationWorker=AssociationEngine::class.java.getDeclaredField("worker").apply {isAccessible=true}.get(field<AssociationEngine>(f.service,"associationEngine")) as ExecutorService
                for(worker in listOf(field<ExecutorService>(f.service,"localWorker"),auxiliaryWorker,associationWorker))
                    assertTrue(worker.awaitTermination(20,TimeUnit.SECONDS))
            }
            if(f.rimeUsed)cleanup {resetRime(f.context)}
            cleanup {ResourceTestFixtures.cleanup(f.context)}
            val originalFailure=failure
            cleanupFailure?.let {if(originalFailure!=null)originalFailure.addSuppressed(it)else throw it}
        }
    }

    private fun assertCloudCaptureBlocked(globalAllowed:Boolean,password:Boolean)=fixture {f->main {
        val key="offline-cloud-fixture"
        val config=CloudSpeechProbe.Config("https://dashscope.aliyuncs.com/compatible-mode/v1",key)
        SecretStore(f.context).put("apiKey",key)
        f.prefs.raw.edit().putString("apiBase",config.baseUrl).putString("cloudSpeechModel",config.model)
            .putString("speechBackend","bailian").putString("cloudSpeechBinding",CloudSpeechProbe.binding(config))
            .putBoolean("aiConsent",globalAllowed).putString("aiApps",f.context.packageName).commit()
        if(password)f.editorType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        f.editor.setText("原文保留");f.editor.setSelection(f.editor.length())
        var callbacks=0;var ended=0;var message=""
        val result:(String,Boolean)->Unit={_,_->callbacks++}
        val status:(String)->Unit={message=it};val level:(Float)->Unit={};val finish:()->Unit={ended++}
        ModularImeService::class.java.declaredMethods.single {it.name=="startSpeech"}.apply {isAccessible=true}
            .invoke(f.service,result,status,level,"auto",finish,false)
        if(password){assertEquals(1,ended);assertTrue(message.contains("不允许"))}
        assertEquals(0,callbacks)
        assertNull("A blocked field must not create a socket/recorder",field<Any?>(f.service,"cloudSpeech"))
        assertEquals("bailian",f.prefs.text("speechBackend"))
        assertEquals(CloudSpeechProbe.binding(config),f.prefs.text("cloudSpeechBinding"))
        assertEquals("原文保留",f.editor.text.toString())
    }}
    @Test fun cloudVoiceCannotCreateARecorderWhenGlobalNetworkConsentIsOff()=assertCloudCaptureBlocked(false,false)
    @Test fun cloudVoiceCannotCreateARecorderInAPasswordFieldEvenWithConsent()=assertCloudCaptureBlocked(true,true)
    private fun resetRime(context:Context){
        val done=CountDownLatch(1);val outcome=AtomicReference<Result<Unit>>()
        RimeEngine.withIsolatedRuntimeForTest(context,{Unit}){outcome.set(it);done.countDown()}
        assertTrue("Isolated native cleanup timed out",done.await(180,TimeUnit.SECONDS));outcome.get().getOrThrow()
    }
    private fun startRime(f:Fixture,includeGrammar:Boolean=false){
        ResourceTestFixtures.seedDictionaries(f.context)
        if(includeGrammar){
            val source=me.djyx.modularime.resources.ResourceCatalog(instrumentation.targetContext)
            val target=me.djyx.modularime.resources.ResourceCatalog(f.context)
            source.specs.filter {it.group=="grammar"}.forEach {spec->
                val from=checkNotNull(source.installed(spec)){"Verified real grammar fixture missing"}
                if(target.installed(spec)==null){
                    val to=target.destination(spec);to.parentFile!!.mkdirs()
                    runCatching {android.system.Os.link(from.absolutePath,to.absolutePath)}.getOrElse {from.copyTo(to)}
                }
                check(target.installed(spec)!=null){"Isolated grammar fixture must pass its pinned checksum"}
            }
        }
        f.rimeUsed=true;resetRime(f.context)
        val done=CountDownLatch(1);val result=AtomicReference<Result<EngineFrame>>();val stamp=main {f.gate.stamp()}
        f.engine.start(stamp,InputMode.ZH26,false){result.set(it);done.countDown()}
        assertTrue("Real isolated Rime did not start",done.await(180,TimeUnit.SECONDS))
        main {put(f.service,"engineAvailable",true);invoke(f.service,"applyFrame",arrayOf(EngineFrame::class.java,SessionStamp::class.java),result.get().getOrThrow(),stamp)}
    }
    @Test fun firstScreenKeySurvivesRedundantKeyboardBindingDuringPress()=fixture(InputMode.EN26){f->main {
        val key=views(f.root).filterIsInstance<me.djyx.modularime.ui.KeyView>().first {it.spec.action=="w"}
        val bounds=android.graphics.Rect(0,0,key.width,key.height);f.root.offsetDescendantRectToMyCoords(key,bounds)
        val now=SystemClock.uptimeMillis()
        fun event(action:Int)=android.view.MotionEvent.obtain(now,now+if(action==android.view.MotionEvent.ACTION_UP)20 else 0,action,bounds.exactCenterX(),bounds.exactCenterY(),0)
        val down=event(android.view.MotionEvent.ACTION_DOWN);try {assertTrue(f.root.dispatchTouchEvent(down))}finally{down.recycle()}
        f.root.keyboard(InputMode.EN26);layout(f.root)
        val up=event(android.view.MotionEvent.ACTION_UP);try {f.root.dispatchTouchEvent(up)}finally{up.recycle()}
        assertEquals("An identical lifecycle rebind cancelled the first touch","w",f.editor.text.toString())
    }}
    @Test fun reusedKeyboardStillReflectsAnEnglishWordModeChange()=fixture(InputMode.EN26){f->main {
        f.prefs.put("englishWordMode",false);f.root.keyboard(InputMode.EN26)
        assertFalse(views(f.root).filterIsInstance<me.djyx.modularime.ui.KeyView>().single {it.spec.action=="english_word"}.isSelected)
        f.prefs.put("englishWordMode",true);f.root.keyboard(InputMode.EN26)
        assertTrue(views(f.root).filterIsInstance<me.djyx.modularime.ui.KeyView>().single {it.spec.action=="english_word"}.isSelected)
    }}
    @Test fun replacingTheEditorStillCancelsAnOldPressedKey()=fixture(InputMode.EN26){f->main {
        val key=views(f.root).filterIsInstance<me.djyx.modularime.ui.KeyView>().first {it.spec.action=="w"}
        val bounds=android.graphics.Rect(0,0,key.width,key.height);f.root.offsetDescendantRectToMyCoords(key,bounds)
        val now=SystemClock.uptimeMillis()
        for(action in listOf(android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP)){
            if(action==android.view.MotionEvent.ACTION_UP){f.root.keyboardForNewEditor(InputMode.EN26);layout(f.root)}
            val event=android.view.MotionEvent.obtain(now,now+20,action,bounds.exactCenterX(),bounds.exactCenterY(),0)
            try {f.root.dispatchTouchEvent(event)}finally{event.recycle()}
        }
        assertEquals("A retired key wrote into the replacement editor","",f.editor.text.toString())
    }}
    @Test fun firstScreenKeySurvivesNativeStartBeforeMainReadyCallback()=fixture(InputMode.ZH26){f->
        startRime(f)
        main {
            invoke(f.service,"beginEngine")
            val until=SystemClock.uptimeMillis()+15000
            // Deliberately hold the UI callback, not the real JNI worker. A queued input
            // message can run in this exact interval on a newly shown keyboard.
            while(f.engine.busy && SystemClock.uptimeMillis()<until)SystemClock.sleep(1)
            assertFalse("Native startup did not finish",f.engine.busy)
            assertFalse("The main ready callback ran while its looper was held",field<Boolean>(f.service,"engineAvailable"))
            val key=views(f.root).filterIsInstance<me.djyx.modularime.ui.KeyView>().first {it.spec.action=="w"}
            val now=SystemClock.uptimeMillis()
            for(action in listOf(android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP)){
                val event=android.view.MotionEvent.obtain(now,now+if(action==android.view.MotionEvent.ACTION_UP)16 else 0,action,key.width/2f,key.height/2f,0)
                try {assertTrue(key.onTouchEvent(event))}finally{event.recycle()}
            }
              assertEquals("The first key must echo before the native ready callback", "w", f.root.preedit.text.toString())
        }
        waitFor("Startup acknowledgement did not drain"){field<Boolean>(f.service,"engineAvailable")&&field<Int>(f.service,"nativePending")==0}
        main {"oaini".forEach {f.action(it.toString())}}
        waitFor("Typing did not drain"){field<Int>(f.service,"nativePending")==0}
        main {assertEquals("The first visible-key press must not disappear at startup","woaini",f.frame.raw)}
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
    @Test fun retiredServiceDoesNotSubmitItsDelayedVocabularyReminder()=fixture {f->main {
        f.prefs.put("learning",true);f.prefs.put("vocabularyReviewReminder",true)
        val worker=field<java.util.concurrent.ExecutorService>(f.service,"localWorker")
        worker.shutdown()
        put(f.service,"serviceDestroyed",true)
        invoke(f.service,"offerVocabularyReview")
        put(f.service,"serviceDestroyed",false);put(f.service,"viewVisible",false)
        invoke(f.service,"offerVocabularyReview")
        assertTrue(worker.isShutdown)
    }}
    @Test fun explicitlyOpenedScreenKeyboardSurvivesFurtherPhysicalTyping()=fixture {f->main {
        f.press(KeyEvent.KEYCODE_A);assertTrue(f.root.hardwareMode)
        f.action("hardware_screen");assertFalse(f.root.hardwareMode)
        f.press(KeyEvent.KEYCODE_B);f.press(KeyEvent.KEYCODE_DEL)
        assertEquals("a",f.editor.text.toString());assertFalse(f.root.hardwareMode)
        assertTrue(field<Boolean>(f.service,"hardwareScreenRequested"))
    }}
    @Test fun perAppPassthroughDoesNotConsumeLettersDeleteOrShift()=fixture {f->main {
        f.prefs.put("hardwarePassthroughApps",f.context.packageName)
        val now=SystemClock.uptimeMillis()
        for(code in listOf(KeyEvent.KEYCODE_A,KeyEvent.KEYCODE_DEL,KeyEvent.KEYCODE_SHIFT_LEFT)){
            val down=KeyEvent(now,now,KeyEvent.ACTION_DOWN,code,0,0,0,0,0,InputDevice.SOURCE_KEYBOARD)
            assertFalse(f.service.onKeyDown(code,down))
            assertFalse(f.service.onKeyUp(code,KeyEvent.changeAction(down,KeyEvent.ACTION_UP)))
        }
        assertFalse(f.root.hardwareMode);assertEquals("",f.editor.text.toString())
    }}
    @Test fun peripheralWordSwitchIsIndependentAndProducesEditableEnglishComposition()=fixture {f->main {
        f.press(KeyEvent.KEYCODE_A);f.action("hardware_word")
        assertTrue(f.prefs.flag("hardwareEnglishWordMode"));assertFalse(f.prefs.flag("englishWordMode"))
        f.press(KeyEvent.KEYCODE_H);f.press(KeyEvent.KEYCODE_E)
        assertEquals("he",f.frame.raw);assertEquals("ahe",f.editor.text.toString())
        f.action("hardware_word");assertFalse(f.prefs.flag("hardwareEnglishWordMode"))
        assertEquals("",f.frame.raw);assertEquals("ahe",f.editor.text.toString())
    }}
    @Test fun editableEnglishUsesTextConnectionAndNeverRequestsDirectKeyHiding()=fixture {f->main {
        var commits=0;var deletes=0
        f.connection=object:InputConnectionWrapper(f.ordinary,false){
            override fun commitText(text:CharSequence?,position:Int):Boolean {commits++;return super.commitText(text,position)}
            override fun deleteSurroundingText(before:Int,after:Int):Boolean {deletes++;return super.deleteSurroundingText(before,after)}
        }
        f.press(KeyEvent.KEYCODE_A,KeyEvent.META_SHIFT_ON);f.press(KeyEvent.KEYCODE_B)
        f.press(KeyEvent.KEYCODE_1);f.press(KeyEvent.KEYCODE_PERIOD)
        assertEquals("Ab1.",f.editor.text.toString());assertEquals(4,commits)
        f.press(KeyEvent.KEYCODE_DEL)
        assertEquals("Ab1",f.editor.text.toString());assertEquals(1,deletes)
        assertFalse("A focused text editor was treated as raw key-only input",field<Boolean>(f.service,"directKeysHidden"))
        assertTrue(f.root.hardwareMode)
    }}
    @Test fun physicalTypingKeepsThePinnedOwnAppearanceKeyboardSurface()=fixture {f->main {
        f.prefs.put("settingsAppearancePinned",true)
        f.press(KeyEvent.KEYCODE_A);f.press(KeyEvent.KEYCODE_B);f.press(KeyEvent.KEYCODE_DEL)
        assertEquals("a",f.editor.text.toString());assertFalse(f.root.hardwareMode)
        layout(f.root);assertEquals(View.VISIBLE,f.root.keyboardContentView.visibility)
    }}
    @Test fun missingInputConnectionPassesPhysicalKeysWithoutEnteringTheIme()=fixture(InputMode.ZH26){f->main {
        f.hasConnection=false
        val time=SystemClock.uptimeMillis()
        for(code in listOf(KeyEvent.KEYCODE_N,KeyEvent.KEYCODE_DEL,KeyEvent.KEYCODE_SHIFT_LEFT)){
            fun key(action:Int)=KeyEvent(time,time,action,code,0,0,0,0,0,InputDevice.SOURCE_KEYBOARD)
            assertFalse("No editor must not consume physical input",f.service.onKeyDown(code,key(KeyEvent.ACTION_DOWN)))
            assertFalse(f.service.onKeyUp(code,key(KeyEvent.ACTION_UP)))
        }
        assertFalse(f.root.hardwareMode);assertEquals("",f.frame.raw)
        assertEquals("",f.editor.text.toString())
    }}
    @Test fun virtualDeviceKeyboardSourceStillUsesTheFocusedTextEditor()=fixture {f->main {
        var commits=0
        f.connection=object:InputConnectionWrapper(f.ordinary,false){
            override fun commitText(text:CharSequence?,position:Int):Boolean {commits++;return super.commitText(text,position)}
        }
        f.press(KeyEvent.KEYCODE_A,device=android.view.KeyCharacterMap.VIRTUAL_KEYBOARD)
        assertEquals("a",f.editor.text.toString());assertEquals(1,commits);assertTrue(f.root.hardwareMode)
    }}
    @Test fun softImeKeyboardEventsDoNotReenterThePhysicalRoute()=fixture {f->main {
        val time=SystemClock.uptimeMillis();val code=KeyEvent.KEYCODE_A
        fun key(action:Int)=KeyEvent(time,time,action,code,0,0,android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,0,KeyEvent.FLAG_SOFT_KEYBOARD,InputDevice.SOURCE_KEYBOARD)
        assertFalse(f.service.onKeyDown(code,key(KeyEvent.ACTION_DOWN)))
        assertFalse(f.service.onKeyUp(code,key(KeyEvent.ACTION_UP)))
        assertEquals("",f.editor.text.toString());assertFalse(f.root.hardwareMode)
    }}
    @Test fun keyOnlyRemoteTargetReceivesOriginalKeysWithoutTextConversion()=fixture(InputMode.ZH26){f->main {
        f.editorType=InputType.TYPE_NULL
        var converted=0
        f.connection=object:InputConnectionWrapper(f.ordinary,false){
            override fun commitText(text:CharSequence?,position:Int):Boolean {converted++;return false}
            override fun deleteSurroundingText(before:Int,after:Int):Boolean {converted++;return false}
        }
        f.press(KeyEvent.KEYCODE_A);f.press(KeyEvent.KEYCODE_B);f.press(KeyEvent.KEYCODE_DEL)
        assertEquals("a",f.editor.text.toString());assertEquals(0,converted)
        assertFalse(f.root.hardwareMode);assertEquals("",f.frame.raw);assertEquals(0,field<Int>(f.service,"nativePending"))
    }}
    @Test fun touchedPrefixCandidateReachesTheHostBeforeTheRemainingSyllables()=fixture(InputMode.ZH26){f->
        startRime(f)
        main {"woaini".forEach {f.action(it.toString())}}
        waitFor("Real spelling did not settle"){f.frame.raw=="woaini"&&field<Int>(f.service,"nativePending")==0}
        main {f.action("candidates")}
        waitFor("Real expanded list has no prefix option") {field<EngineFrame?>(f.service,"expandedFrame")?.candidates?.any {it.text=="我"}==true}
        main {val page=field<EngineFrame>(f.service,"expandedFrame");val choice=page.candidates.first {it.text=="我"};f.action("candidate:${page.candidateVersion}:${choice.index}")}
        waitFor("Partial choice did not immediately commit only 我") {f.editor.text.toString()=="我"&&f.frame.raw=="aini"&&field<Int>(f.service,"nativePending")==0}
    }
    private fun chooseNativePart(f:Fixture,word:String,remainder:String,host:String){
        main {f.action("candidates")}
        waitFor("Real expanded iterator lacks the required fixed prefix"){
            field<EngineFrame?>(f.service,"expandedFrame")?.candidates?.any {it.source==CandidateSource.NATIVE&&it.text==word}==true
        }
        main {val page=field<EngineFrame>(f.service,"expandedFrame");val choice=page.candidates.first {it.source==CandidateSource.NATIVE&&it.text==word};f.action("candidate:${page.candidateVersion}:${choice.index}")}
        waitFor("Real partial choice failed to commit its prefix or preserve its suffix"){
            f.editor.text.toString()==host&&f.frame.raw.trimStart('\'')==remainder&&field<Int>(f.service,"nativePending")==0
        }
    }
    @Test fun nativeSingleSyllableChoicesLearnTheCompletePhraseEvenWithANewerQueuedKey()=fixture(InputMode.ZH26){f->
        main {f.prefs.put("learning",true);f.editor.setText("前文");f.editor.setSelection(f.editor.length())}
        startRime(f);main {"woaini".forEach {f.action(it.toString())}}
        waitFor("Spelling for a multi-part phrase"){f.frame.raw=="woaini"&&field<Int>(f.service,"nativePending")==0}
        val memory=field<AiWordMemory>(f.service,"aiWords")
        chooseNativePart(f,"我","aini","前文我");assertFalse(memory.contains("我爱你"))
        chooseNativePart(f,"爱","ni","前文我爱");assertFalse(memory.contains("我爱你"));assertFalse(memory.contains("我爱"))
        main {f.action("candidates")}
        waitFor("Final genuine native fragment"){field<EngineFrame?>(f.service,"expandedFrame")?.candidates?.any {it.text=="你"}==true}
        pauseNativeQueue {main {
            val page=field<EngineFrame>(f.service,"expandedFrame");val choice=page.candidates.first {it.text=="你"}
            f.action("candidate:${page.candidateVersion}:${choice.index}");f.action("k")
        }}
        waitFor("Complete learned phrase and the following source key"){
            f.editor.text.toString()=="前文我爱你"&&f.frame.raw=="k"&&field<Int>(f.service,"nativePending")==0
        }
        main {
            assertTrue("Single-syllable selections never entered the complete phrase into memory",memory.contains("我爱你"))
            assertFalse(memory.contains("前文我爱你"));assertFalse(memory.contains("我爱你k"))
            val readings=PinyinReadingValidator(mapOf("我" to listOf("wo3"),"爱" to listOf("ai4"),"你" to listOf("ni3")))
            assertEquals(listOf("我爱你"),memory.pinyin("woaini",readings,true))
            assertEquals(AiWordHistory.Counter(),memory.counter(AiWordHistory.Kind.SPELL))
        }
    }
    @Test fun clearingARemainingSourceDoesNotMergeItsConfirmedPrefixIntoTheNextWord()=fixture(InputMode.ZH26){f->
        main {f.prefs.put("learning",true)};startRime(f);main {"woaini".forEach {f.action(it.toString())}}
        waitFor("Initial native source"){f.frame.raw=="woaini"&&field<Int>(f.service,"nativePending")==0}
        chooseNativePart(f,"我","aini","我")
        main {f.action("clear")};waitFor("Cancelled native suffix"){f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
        main {"nihao".forEach {f.action(it.toString())}}
        waitFor("Independent next composition"){f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0}
        chooseNativePart(f,"你好","","我你好")
        assertFalse(field<AiWordMemory>(f.service,"aiWords").contains("我你好"))
    }
    @Test fun aForeignHostEditOrNoLearningCannotTrainAnAssembledPhrase()=fixture(InputMode.ZH26){f->
        main {f.prefs.put("learning",true)};startRime(f);main {"woaini".forEach {f.action(it.toString())}}
        waitFor("Initial fragment source"){f.frame.raw=="woaini"&&field<Int>(f.service,"nativePending")==0}
        chooseNativePart(f,"我","aini","我")
        main {f.editor.setText("他");f.editor.setSelection(f.editor.length())} // Deliberately no ACK: readback must still protect learning.
        chooseNativePart(f,"爱","ni","他爱");chooseNativePart(f,"你","","他爱你")
        val memory=field<AiWordMemory>(f.service,"aiWords")
        assertFalse(memory.contains("我爱你"));assertFalse(memory.contains("他爱你"))
        main {f.clearHost();f.editorOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;"woaini".forEach {f.action(it.toString())}}
        waitFor("Private fragment source"){f.frame.raw=="woaini"&&field<Int>(f.service,"nativePending")==0}
        chooseNativePart(f,"我","aini","我");chooseNativePart(f,"爱","ni","我爱");chooseNativePart(f,"你","","我爱你")
        assertFalse(memory.contains("我爱你"))
    }
    @Test fun repeatedApostropheSeparatedCustomWordReachesFirstAndSoftSpaceCommitsThatWord()=fixture(InputMode.ZH26){f->
        val word="我矮泥";val raw="wo'ai'ni"
        val pinyin=f.context.assets.open("rime/han_readings.tsv").bufferedReader().useLines {lines->
            PinyinReadingValidator(lines.mapNotNull {line->val parts=line.split('\t');if(parts.size==2&&parts[0] in word.map {it.toString()})parts[0] to parts[1].split(',')else null}.toMap())
        }
        assertTrue("The fixed custom spelling must match genuine dictionary readings",pinyin.matches(raw,word))
        main {f.prefs.put("learning",true);put(f.service,"readings",pinyin)};startRime(f)
        val catalog=me.djyx.modularime.resources.ResourceCatalog(f.context)
        assertTrue("The regression term unexpectedly exists in the fixed vocabulary",catalog.specs.filter {it.group=="dictionary"}.none {spec->
            catalog.destination(spec).bufferedReader().useLines {lines->lines.any {it.substringBefore('\t')==word}}
        })
        val memory=field<AiWordMemory>(f.service,"aiWords")
        fun type(){main {f.clearHost();raw.forEach {f.action(if(it=='\'')"apostrophe"else it.toString())}}}
        fun count():Int=memory.snapshot().getString("words").lineSequence().single {it.substringAfterLast('\t')==word}.substringBefore('\t').toInt()
        type();waitFor("The explicitly segmented native spelling did not settle"){f.frame.raw==raw&&field<Int>(f.service,"nativePending")==0}
        main {assertTrue("The custom term must start outside the native menu",f.frame.candidates.none {it.text==word})}
        chooseNativePart(f,"我","ai'ni","我");chooseNativePart(f,"矮","ni","我矮");chooseNativePart(f,"泥","",word)
        main {assertTrue(memory.contains(word));assertEquals("An assembled phrase was learned more than once",1,count())}
        waitFor("The confirmed assembled word was not added to the managed personal vocabulary"){
            val stored=PersonalLexicon(f.prefs);stored.contains(word,"zh")&&stored.items().single {it.word==word}.code.isNotEmpty()
        }
        for(priorUses in 1..2){
            type();waitFor("The confirmed custom word was not recalled from segmented spelling"){
                f.frame.raw==raw&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.any {it.source==CandidateSource.MEMORY&&it.text==word}
            }
            main {
                if(priorUses==1)assertEquals("One confirmed custom word should lead the default decoder choices",0,f.frame.candidates.indexOfFirst {it.text==word})
                val candidate=f.frame.candidates.single {it.source==CandidateSource.MEMORY&&it.text==word}
                f.action("candidate:${f.frame.candidateVersion}:${candidate.index}")
            }
            waitFor("The learned custom choice did not commit exactly once"){f.editor.text.toString()==word&&f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
            main {assertEquals(priorUses+1,count())}
        }
        type();waitFor("Repeated custom word remained behind the fixed native slots"){
            f.frame.raw==raw&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.firstOrNull()?.let {it.text==word&&it.source==CandidateSource.MEMORY}==true
        }
        main {f.action("space")}
        waitFor("Soft space committed a decoder word instead of the displayed learned first choice"){
            f.editor.text.toString()==word&&f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0
        }
        main {
            assertEquals(4,count());assertEquals(AiWordHistory.Counter(),memory.counter(AiWordHistory.Kind.SPELL))
            assertEquals(AiWordHistory.Counter(),memory.counter(AiWordHistory.Kind.INLINE))
            f.editorOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
        val before=main {memory.snapshot().toString()}
        type();waitFor("The no-learning composition did not settle"){f.frame.raw==raw&&field<Int>(f.service,"nativePending")==0}
        main {assertTrue(f.frame.candidates.none {it.source==CandidateSource.MEMORY&&it.text==word});assertEquals(before,memory.snapshot().toString())}
    }
    @Test fun emptyPhysicalDeleteUsesTextConnectionAndHidingKeepsPeripheralOwnership()=fixture(InputMode.ZH26){f->main {
        f.editor.setText("ab");f.editor.setSelection(2)
        f.press(KeyEvent.KEYCODE_DEL);assertEquals("a",f.editor.text.toString())
        put(f.service,"hardwareActive",true);f.root.hardwareMode=true
        f.service.onFinishInputView(false);layout(f.root)
        assertTrue(f.root.hardwareMode);assertEquals(View.GONE,f.root.keyboardContentView.visibility)
    }}
    @Test fun physicalCandidateArrowsCrossPagesAndNumberingRestartsWithoutDroppingSpelling()=fixture(InputMode.ZH26){f->
        startRime(f)
        main {f.prefs.put("hardwareStripCandidates",3);f.press(KeyEvent.KEYCODE_N);f.press(KeyEvent.KEYCODE_I)}
        waitFor("First hardware page"){field<EngineFrame?>(f.service,"hardwareFrame")?.candidates?.size==3&&!field<Boolean>(f.service,"hardwareLoading")&&field<Int>(f.service,"nativePending")==0}
        main {assertTrue(f.editor.text.isNotEmpty());repeat(3){f.press(KeyEvent.KEYCODE_DPAD_RIGHT)}}
        waitFor("Next page"){field<Int>(f.service,"hardwareOffset")==3&&!field<Boolean>(f.service,"hardwareLoading")}
        val expected=main {assertEquals(0,field<Int>(f.service,"hardwareSelected"));assertEquals("ni",f.frame.raw);field<EngineFrame>(f.service,"hardwareFrame").candidates.first().text}
        main {f.press(KeyEvent.KEYCODE_1)}
        waitFor("Number 1 must choose this page"){f.editor.text.toString()==expected&&f.frame.raw.isEmpty()}
    }
    @Test fun menuPreeditDoesNotWriteHostAndEnterAlwaysCommitsOriginalCode()=fixture(InputMode.ZH26){f->
        startRime(f)
        main {f.prefs.put("hardwareLayout","card");"nihao".forEach {f.press(KeyEvent.KEYCODE_A+(it-'a'))}}
        waitFor("Menu preedit"){f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0}
        main {assertEquals("",f.editor.text.toString());f.press(KeyEvent.KEYCODE_ENTER)}
        waitFor("Raw enter"){f.editor.text.toString()=="nihao"&&f.frame.raw.isEmpty()}
    }
    @Test fun firstPhysicalArrowAfterScreenTypingBuildsAnActionableCandidatePage()=fixture(InputMode.ZH26){f->
        startRime(f);main {f.action("n");f.action("i")}
        waitFor("Screen spelling"){f.frame.raw=="ni"&&field<Int>(f.service,"nativePending")==0}
        main {assertFalse(f.root.hardwareMode);f.press(KeyEvent.KEYCODE_DPAD_RIGHT)}
        waitFor("Initial arrow survives asynchronous page loading"){field<Int>(f.service,"hardwareSelected")==1&&field<EngineFrame?>(f.service,"hardwareFrame")!=null&&!field<Boolean>(f.service,"hardwareLoading")}
        val chosen=main {field<EngineFrame>(f.service,"hardwareFrame").candidates[1].text}
        main {f.press(KeyEvent.KEYCODE_SPACE)}
        waitFor("Arrow-selected candidate commits"){f.editor.text.toString()==chosen&&f.frame.raw.isEmpty()}
    }
    @Test fun physicalMenuAfterAnotherScreenPageUsesAbsoluteNativeIndices()=fixture(InputMode.ZH26){f->
        startRime(f);main {f.action("n");f.action("i")}
        waitFor("Screen first page"){f.frame.raw=="ni"&&field<Int>(f.service,"nativePending")==0}
        main {f.action("page_next")}
        waitFor("Screen later page"){f.frame.page>0&&field<Int>(f.service,"nativePending")==0}
        main {f.press(KeyEvent.KEYCODE_DPAD_RIGHT)}
        waitFor("Physical absolute page"){field<Int>(f.service,"hardwareSelected")==1&&!field<Boolean>(f.service,"hardwareLoading")}
        val displayed=main {field<EngineFrame>(f.service,"hardwareFrame").candidates[1]}
        main {f.press(KeyEvent.KEYCODE_2)}
        waitFor("Correct absolute candidate reached editor"){f.editor.text.toString()==displayed.text&&f.frame.raw.isEmpty()}
    }
    @Test fun horizontallyAppendedCandidateBeyondTheFirstBatchCommitsItsDisplayedWord()=fixture(InputMode.ZH26){f->
        startRime(f);main {"shi".forEach {f.action(it.toString())}}
        waitFor("Screen spelling before iterator loading"){f.frame.raw=="shi"&&field<Int>(f.service,"nativePending")==0&&field<Any?>(f.service,"candidateSnapshot")!=null}
        val existing=main {f.frame.candidates.toList().also {invoke(f.service,"loadHorizontalCandidates")}}
        waitFor("Real horizontal iterator did not append beyond index 64"){
            !field<Boolean>(f.service,"horizontalLoading")&&f.frame.candidates.any {it.source==CandidateSource.NATIVE&&it.index>=64}
        }
        val expected=main {
            assertEquals("Loading more reordered already visible candidates",existing,f.frame.candidates.take(existing.size))
            assertFalse(f.root.hardwareMode);assertEquals("",f.root.panel)
            val displayed=f.frame.candidates.first {it.source==CandidateSource.NATIVE&&it.index>=64}
            assertTrue(displayed.nativeAbsolute);layout(f.root)
            val label=views(f.root.getChildAt(1)).filterIsInstance<TextView>().first {it.visibility==View.VISIBLE&&it.text.toString()==displayed.text}
            assertTrue("The real horizontal label did not dispatch its bound selection",label.performClick())
            displayed.text
        }
        waitFor("The real later horizontal candidate was rejected or selected a different word"){
            f.editor.text.toString()==expected&&f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0
        }
    }
    @Test fun peripheralPageBeyondTheFirstIteratorBatchCommitsItsDisplayedAbsoluteWord()=fixture(InputMode.ZH26){f->
        startRime(f);main {f.prefs.put("hardwareStripCandidates",3);"shi".forEach {f.press(KeyEvent.KEYCODE_A+(it-'a'))}}
        waitFor("Initial peripheral candidates before late-page loading"){
            f.frame.raw=="shi"&&field<Int>(f.service,"nativePending")==0&&!field<Boolean>(f.service,"hardwareLoading")
        }
        main {invoke(f.service,"loadHardwarePage",arrayOf(Int::class.javaPrimitiveType!!,Int::class.javaPrimitiveType!!),66,1)}
        waitFor("Real peripheral iterator did not reach its requested late page",details={
            "offset=${field<Int>(f.service,"hardwareOffset")} hardwareLoading=${field<Boolean>(f.service,"hardwareLoading")} horizontal=${field<Boolean>(f.service,"horizontalLoading")} active=${field<Boolean>(f.service,"hardwareActive")} pending=${field<Int>(f.service,"nativePending")} size=${f.frame.candidates.size} hasNext=${f.frame.hasNext} max=${f.frame.candidates.maxOfOrNull {it.index}}"
        }){
            field<Int>(f.service,"hardwareOffset")==66&&!field<Boolean>(f.service,"hardwareLoading")
        }
        val displayed=main {
            val page=field<EngineFrame>(f.service,"hardwareFrame")
            assertEquals(66,field<Int>(f.service,"hardwareOffset"))
            assertEquals(3,page.candidates.size);assertEquals(1,field<Int>(f.service,"hardwareSelected"))
            val choice=page.candidates[1].also {assertTrue(it.index>=64);assertTrue(it.nativeAbsolute)}
            val snapshot=field<CandidateSnapshot>(f.service,"hardwareSnapshot")
            assertEquals(choice,snapshot.select("candidate:${snapshot.version}:${choice.index}",f.gate.stamp(),InputMode.ZH26,f.frame.raw))
            f.press(KeyEvent.KEYCODE_SPACE)
            choice
        }
        waitFor("The late peripheral confirmation did not drain"){field<Int>(f.service,"nativePending")==0}
        main {
            assertEquals("The selected late candidate was not committed",displayed.text,f.editor.text.toString())
            assertEquals("The selected single-syllable candidate left spelling","",f.frame.raw)
        }
    }
    @Test fun twoPeripheralRequestsShareAnInFlightContinuationAndHonorTheLatestSelection()=fixture(InputMode.ZH26){f->
        startRime(f);main {f.prefs.put("hardwareStripCandidates",3);"shi".forEach {f.press(KeyEvent.KEYCODE_A+(it-'a'))}}
        waitFor("Initial peripheral menu"){f.frame.raw=="shi"&&field<Int>(f.service,"nativePending")==0&&!field<Boolean>(f.service,"hardwareLoading")}
        pauseNativeQueue {
            main {
                invoke(f.service,"loadHardwarePage",arrayOf(Int::class.javaPrimitiveType!!,Int::class.javaPrimitiveType!!),66,0)
                assertTrue(field<Boolean>(f.service,"horizontalLoading"))
                invoke(f.service,"loadHardwarePage",arrayOf(Int::class.javaPrimitiveType!!,Int::class.javaPrimitiveType!!),66,2)
                // Reproduce a late, same-spelling supplemental publication while
                // the requested continuation is queued on the real native worker.
                f.publish(f.frame)
            }
        }
        waitFor("Latest peripheral request was discarded by the shared continuation"){
            field<Int>(f.service,"hardwareOffset")==66&&field<Int>(f.service,"hardwareSelected")==2&&!field<Boolean>(f.service,"hardwareLoading")
        }
        val choice=main {field<EngineFrame>(f.service,"hardwareFrame").candidates[2].also {f.press(KeyEvent.KEYCODE_SPACE)}}
        waitFor("The latest shared-page address did not commit"){field<Int>(f.service,"nativePending")==0&&f.editor.text.toString()==choice.text&&f.frame.raw.isEmpty()}
    }
    @Test fun arrowImmediatelyAfterQueuedLettersIsNotLostOrSentToHost()=fixture(InputMode.ZH26){f->
        startRime(f);main {f.press(KeyEvent.KEYCODE_N);f.press(KeyEvent.KEYCODE_I);f.press(KeyEvent.KEYCODE_DPAD_RIGHT)}
        waitFor("Queued arrow after spelling"){f.frame.raw=="ni"&&field<Int>(f.service,"hardwareSelected")==1&&!field<Boolean>(f.service,"hardwareLoading")}
        main {assertEquals(f.frame.preedit,f.editor.text.toString());assertEquals(f.editor.length(),f.editor.selectionEnd)}
    }
    @Test fun hostCompositionAcknowledgementsDoNotClearTheNextSpelling()=fixture(InputMode.ZH26){f->
        startRime(f)
        main {f.press(KeyEvent.KEYCODE_N)}
        waitFor("First preedit"){f.writer.composing.isNotEmpty()&&field<Int>(f.service,"nativePending")==0}
        val n=main {f.writer.composing.length}
        main {f.press(KeyEvent.KEYCODE_I)}
        waitFor("Second preedit"){f.frame.raw=="ni"&&field<Int>(f.service,"nativePending")==0}
        main {f.service.onUpdateSelection(0,0,n,n,0,n)}
        waitFor("ACK preserved next spelling"){f.frame.raw=="ni"&&!field<Boolean>(f.service,"hardwareLoading")}
        main {assertEquals(f.frame.preedit,f.editor.text.toString());f.press(KeyEvent.KEYCODE_ENTER)}
        waitFor("No duplicate composing text"){f.editor.text.toString()=="ni"&&f.frame.raw.isEmpty()}
    }
    @Test fun committedWordLateAckIsProvenAcrossTheNextOwnedHostComposition()=fixture(InputMode.ZH26){f->
        startRime(f)
        main {"nihao".forEach {f.press(KeyEvent.KEYCODE_A+(it-'a'))}}
        waitFor("Ready to commit"){f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0&&!field<Boolean>(f.service,"hardwareLoading")}
        main {f.press(KeyEvent.KEYCODE_1)}
        waitFor("Committed first word"){f.editor.text.toString()=="你好"&&f.frame.raw.isEmpty()}
        main {f.press(KeyEvent.KEYCODE_N)}
        waitFor("Next owned preedit"){f.frame.raw=="n"&&f.editor.text.toString()=="你好n"&&field<Int>(f.service,"nativePending")==0}
        main {f.service.onUpdateSelection(0,0,2,2,-1,-1);assertEquals("n",f.frame.raw);assertEquals("你好n",f.editor.text.toString());f.press(KeyEvent.KEYCODE_ENTER)}
        waitFor("Late ACK must not duplicate or erase"){f.editor.text.toString()=="你好n"&&f.frame.raw.isEmpty()}
    }
    @Test fun rapidPhysicalSpellingSpaceAndNextLettersKeepOrderedNativeCommits()=fixture(InputMode.ZH26){f->
        startRime(f)
        main {"nihao".forEach {f.press(KeyEvent.KEYCODE_A+(it-'a'))};f.press(KeyEvent.KEYCODE_SPACE);f.press(KeyEvent.KEYCODE_N)}
        waitFor("Queued confirmation was not swallowed"){f.editor.text.toString()=="你好n"&&f.frame.raw=="n"&&field<Int>(f.service,"nativePending")==0}
    }
    private fun pauseNativeQueue(block:()->Unit){
        val entered=CountDownLatch(1);val release=CountDownLatch(1)
        val worker=RimeEngine::class.java.getDeclaredField("worker").apply {isAccessible=true}.get(null) as ExecutorService
        worker.execute {entered.countDown();release.await(20,TimeUnit.SECONDS)}
        assertTrue("Native queue did not reach the test barrier",entered.await(5,TimeUnit.SECONDS))
        try {block()}finally {release.countDown()}
    }
    @Test fun selectedEmojiLearnsAndReordersItsCachedPinyinAliases()=fixture(InputMode.ZH26){f->
        val icons=EmojiLexicon(f.context.assets.open("emoji.tsv").bufferedReader().use {it.readLines()})
        main {f.prefs.put("learning",true);put(f.service,"emojis",icons);put(f.service,"expressionValues",icons.all().toSet());put(f.service,"emojiItems",icons.all());put(f.service,"lexicalReady",true)}
        startRime(f);main {"xiaolian".forEach {f.action(it.toString())}}
        waitFor("Bundled Emoji alias did not appear"){f.frame.raw=="xiaolian"&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.count {it.source==CandidateSource.EMOJI}==1}
        val before=main {f.frame.candidates.single {it.source==CandidateSource.EMOJI}.text}
        val chosen=icons.search("xiaolian",4).first {it!=before}
        main {f.action("clear")}
        waitFor("Prior spelling did not clear"){f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
        main {
            f.action("emoji");put(f.service,"emojiCategory","黄脸");invoke(f.service,"showEmoji");layout(f.root)
            views(f.root).filterIsInstance<TextView>().single {it.text.toString()==chosen}.performClick()
        }
        waitFor("Real Emoji panel selection was not committed"){f.editor.text.toString()==chosen&&field<Int>(f.service,"nativePending")==0}
        main {f.action("back_panel");f.clearHost();"xiaolian".forEach {f.action(it.toString())}}
        waitFor("Emoji aliases did not reload"){f.frame.raw=="xiaolian"&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.any {it.source==CandidateSource.EMOJI}}
        main {
            assertEquals("The selected Emoji did not win the one-slot cached alias budget",chosen,f.frame.candidates.single {it.source==CandidateSource.EMOJI}.text)
            val memory=field<AiWordMemory>(f.service,"aiWords")
            assertTrue(memory.weights(true).getValue(chosen)>0)
            assertTrue(f.prefs.text("expressionUsage").contains(chosen))
            assertEquals(AiWordHistory.Counter(),memory.counter(AiWordHistory.Kind.INLINE))
            assertEquals(AiWordHistory.Counter(),memory.counter(AiWordHistory.Kind.SPELL))
        }
    }
    @Test fun ordinaryAssociationAcceptanceChangesItsNextRealDictionaryOrder()=fixture {f->
        main {f.prefs.put("learning",true)}
        fun show(){main {
            invoke(f.service,"clearAssociations");f.clearHost();f.editor.setText("今天");f.editor.setSelection(f.editor.length())
            f.writer.selectionChanged(f.editor.selectionStart,f.editor.selectionEnd);f.gate.edit()
            invoke(f.service,"markCommitted",arrayOf(CommitOrigin::class.java),CommitOrigin.KEYBOARD)
            invoke(f.service,"showAssociations")
        }}
        show();waitFor("Initial real associations"){field<List<String>>(f.service,"associationItems").size>=2}
        val choices=main {field<List<String>>(f.service,"associationItems").toList()}
        val target=choices.last()
        main {views(candidateSlot(f.root)).filterIsInstance<android.widget.TextView>().single {it.text.toString()==target&&it.visibility==View.VISIBLE}.performClick()}
        waitFor("Association did not reach the editor"){f.editor.text.toString()=="今天"+target}
        show();waitFor("Repeated real associations"){field<List<String>>(f.service,"associationItems").isNotEmpty()}
        main {
            assertEquals("An ordinary learned association kept its old dictionary rank",target,field<List<String>>(f.service,"associationItems").first())
            val memory=field<AiWordMemory>(f.service,"aiWords")
            assertTrue(memory.contains(target));assertEquals(AiWordHistory.Counter(),memory.counter(AiWordHistory.Kind.INLINE))
        }
    }
    @Test fun associationTapKeepsUnchosenPixelsAndRejectsLateIdleFrames()=fixture {f->
        main {
            f.editor.setText("今天");f.editor.setSelection(f.editor.length())
            f.writer.selectionChanged(f.editor.selectionStart,f.editor.selectionEnd);f.gate.edit()
            invoke(f.service,"markCommitted",arrayOf(CommitOrigin::class.java),CommitOrigin.KEYBOARD)
            invoke(f.service,"showAssociations")
        }
        waitFor("Real dictionary associations did not arrive"){field<List<String>>(f.service,"associationItems").size>=2}
        val choices=main {field<List<String>>(f.service,"associationItems").toList()}
        val mounted=main {layout(f.root);candidateSlot(f.root).getChildAt(0)}
        main {
            f.publish(EngineFrame())
            assertSame("A late idle ACK exposed the toolbar",mounted,candidateSlot(f.root).getChildAt(0))
            assertTrue(views(candidateSlot(f.root)).filterIsInstance<TextView>().single {it.text.toString()==choices.first()&&it.visibility==View.VISIBLE}.isEnabled)
            renderProof(f.root,"associations-before")
        }
        val entered=CountDownLatch(1);val release=CountDownLatch(1)
        val worker=AssociationEngine::class.java.getDeclaredField("worker").apply {isAccessible=true}.get(f.associations) as ExecutorService
        worker.execute {entered.countDown();release.await(20,TimeUnit.SECONDS)}
        assertTrue("Association worker did not reach its test barrier",entered.await(5,TimeUnit.SECONDS))
        try {main {
            val chosen=views(candidateSlot(f.root)).filterIsInstance<TextView>().single {it.text.toString()==choices.first()&&it.visibility==View.VISIBLE}
            chosen.performClick();assertEquals("今天"+choices.first(),f.editor.text.toString())
            assertTrue("A committed word remained visible",chosen.visibility!=View.VISIBLE)
            assertSame(mounted,candidateSlot(f.root).getChildAt(0))
            val unchosen=views(candidateSlot(f.root)).filterIsInstance<TextView>().single {it.text.toString()==choices[1]&&it.visibility==View.VISIBLE}
            assertFalse(unchosen.isEnabled);unchosen.performClick();assertEquals("今天"+choices.first(),f.editor.text.toString())
            assertFalse(views(candidateSlot(f.root)).any {it is me.djyx.modularime.ui.KeyView&&it.spec.action=="menu"})
            assertTrue(field<Boolean>(f.service,"associationPending"));renderProof(f.root,"associations-pending")
        }}finally {release.countDown()}
        waitFor("Replacement associations did not finish"){!field<Boolean>(f.service,"associationPending")}
        println("RENDER_STABILITY "+JSONObject().put("case","association-tap").put("lateIdleIgnored",true).put("chosenRetired",true).put("unchosenRetained",true).put("staleTapRejected",true))
    }
    @Test fun olderOrderedCommitStillWritesButRetiresItsObsoleteAssociations()=fixture {f->
        main {
            f.editor.setText("今天");f.editor.setSelection(f.editor.length())
            f.writer.selectionChanged(f.editor.selectionStart,f.editor.selectionEnd);f.gate.edit()
            invoke(f.service,"markCommitted",arrayOf(CommitOrigin::class.java),CommitOrigin.KEYBOARD)
            invoke(f.service,"showAssociations")
        }
        waitFor("Real dictionary associations did not arrive"){field<List<String>>(f.service,"associationItems").size>=2}
        main {
            val older=f.gate.stamp();f.gate.edit()
            invoke(f.service,"applyFrame",arrayOf(EngineFrame::class.java,SessionStamp::class.java),EngineFrame(commit="你好"),older)
            assertEquals("An ordered native commit was discarded as a stale display", "今天你好",f.editor.text.toString())
            assertTrue(field<List<String>>(f.service,"associationItems").isEmpty());assertFalse(field<Boolean>(f.service,"associationPending"))
            assertTrue(views(candidateSlot(f.root)).any {it is me.djyx.modularime.ui.KeyView&&it.spec.action=="menu"})
        }
    }
    @Test fun typingAfterAssociationsReplacesTheSameSurfaceWithoutAToolbarFrame()=fixture(InputMode.ZH26){f->
        startRime(f)
        main {
            f.editor.setText("今天");f.editor.setSelection(f.editor.length())
            f.writer.selectionChanged(f.editor.selectionStart,f.editor.selectionEnd);f.gate.edit()
            invoke(f.service,"markCommitted",arrayOf(CommitOrigin::class.java),CommitOrigin.KEYBOARD)
            invoke(f.service,"showAssociations")
        }
        waitFor("Real dictionary associations did not arrive"){field<List<String>>(f.service,"associationItems").size>=2}
        val word=main {field<List<String>>(f.service,"associationItems").first()}
        val mounted=main {layout(f.root);candidateSlot(f.root).getChildAt(0)}
        pauseNativeQueue {main {
            f.action("n")
            assertSame("Typing after associations remounted the toolbar",mounted,candidateSlot(f.root).getChildAt(0))
            val old=views(candidateSlot(f.root)).filterIsInstance<TextView>().single {it.text.toString()==word&&it.visibility==View.VISIBLE}
            assertFalse(old.isEnabled);old.performClick();assertEquals("今天",f.editor.text.toString())
            assertFalse(views(candidateSlot(f.root)).any {it is me.djyx.modularime.ui.KeyView&&it.spec.action=="menu"})
            renderProof(f.root,"association-to-spelling")
        }}
        waitFor("Fresh real native candidates did not replace associations"){f.frame.raw=="n"&&f.frame.candidates.isNotEmpty()&&field<Int>(f.service,"nativePending")==0}
        main {
            assertSame(mounted,candidateSlot(f.root).getChildAt(0))
            val fresh=views(candidateSlot(f.root)).filterIsInstance<TextView>().first {it.text.toString()==f.frame.candidates.first().text&&it.visibility==View.VISIBLE}
            assertTrue(fresh.isEnabled);renderProof(f.root,"association-to-spelling-ready")
        }
        println("RENDER_STABILITY "+JSONObject().put("case","association-to-spelling").put("surfaceRetained",true).put("staleTapRejected",true).put("freshChoicesEnabled",true))
    }
    private fun fixturePinyinReadings(f:Fixture)=f.context.assets.open("rime/han_readings.tsv").bufferedReader().useLines {lines->
            PinyinReadingValidator(lines.mapNotNull {line->val parts=line.split('\t');if(parts.size==2)parts[0] to parts[1].split(',')else null}.toMap())
    }
    private fun genuineNonLeadingNativeChoice(f:Fixture,raw:String):Candidate {
        val readings=fixturePinyinReadings(f)
        val native=main {f.frame.candidates.filter {it.source==CandidateSource.NATIVE}}
        // Decoder updates may insert spelling repairs before a genuine homophone. A fixed
        // ordinal would then test promotion of a different spelling (nihao -> 你还).
        val selected=native.firstOrNull {it.index>0&&it.corrections.isEmpty()&&readings.matches(raw,it.text)}
        assertNotNull("Real native menu lacks a non-leading complete homophone for the learning fixture",selected)
        return selected!!
    }
    private fun mixedWithMemory(f:Fixture,native:EngineFrame,readings:PinyinReadingValidator,learn:Boolean=true):List<Candidate> {
        @Suppress("UNCHECKED_CAST")
        return ModularImeService::class.java.declaredMethods.single {it.name=="mixedCandidates"}.apply {isAccessible=true}
            .invoke(f.service,native,InputMode.ZH26,learn,EnglishEngine(emptyList()),EmojiLexicon(emptyList()),readings,
                field<AiWordMemory>(f.service,"aiWords").weights(learn),{false}) as List<Candidate>
    }
    private fun pauseSupplementalQueue(f:Fixture,block:(()->Unit)->Unit){
        val entered=CountDownLatch(1);val release=CountDownLatch(1)
        val auxiliary=field<Any>(f.service,"auxiliary")
        val worker=auxiliary.javaClass.getDeclaredField("worker").apply {isAccessible=true}.get(auxiliary) as java.util.concurrent.Executor
        worker.execute {entered.countDown();release.await(20,TimeUnit.SECONDS)}
        assertTrue("Supplemental queue did not reach the test barrier",entered.await(5,TimeUnit.SECONDS))
        try {block {release.countDown()}}finally {release.countDown()}
    }
    private fun supplement(f:Fixture)=field<Any?>(f.service,"supplementalMenu")
    private fun supplementField(menu:Any,name:String)=menu.javaClass.getDeclaredField(name).apply {isAccessible=true}.get(menu)
    private fun seedSupplementFixture(f:Fixture){
        put(f.service,"english",EnglishEngine(listOf("shi","ship","shirt")))
        put(f.service,"emojis",EmojiLexicon(listOf("🙂\tshi")))
    }
    @Test fun nativeMenuIsActionableWhileTheSupplementalWorkerIsBlocked()=fixture(InputMode.ZH26){f->
        startRime(f)
        pauseSupplementalQueue(f){_->
            main {"shi".forEach {f.action(it.toString())}}
            waitFor("Native acknowledgement"){f.frame.raw=="shi"&&field<Int>(f.service,"nativePending")==0}
            val chosen=main {
                assertNotNull("Native candidates waited for a supplemental result",field<Any?>(f.service,"candidateSnapshot"))
                assertEquals(f.frame,f.root.lastFrame)
                val first=f.frame.candidates.first()
                val cell=views(candidateSlot(f.root)).filterIsInstance<TextView>().first {it.visibility==View.VISIBLE&&it.text.toString()==first.text}
                assertTrue(cell.isEnabled);assertTrue(cell.performClick());first.text
            }
            waitFor("Immediate native choice did not commit"){f.editor.text.toString()==chosen&&f.frame.raw.isEmpty()}
        }
    }
    @Test fun prefetchedSupplementJoinsTheFirstNativeMenuWithoutASecondPublication()=fixture(InputMode.ZH26){f->
        startRime(f);main {seedSupplementFixture(f)}
        pauseNativeQueue {
            main {"shi".forEach {f.action(it.toString())}}
            waitFor("Prefetch did not run in parallel with native decoding"){supplement(f)?.let {supplementField(it,"items")!=null}==true}
            main {assertTrue(f.frame.raw.isEmpty())}
        }
        waitFor("Native menu not published"){f.frame.raw=="shi"&&field<Int>(f.service,"nativePending")==0}
        main {
            assertNotNull(field<Any?>(f.service,"candidateSnapshot"))
            assertEquals(CandidateSource.ENGLISH,f.root.lastFrame.candidates[2].source)
            assertTrue(f.root.lastFrame.candidates.any {it.source==CandidateSource.EMOJI})
            val menu=supplement(f)!!;assertEquals(true,supplementField(menu,"delivered"))
            val version=f.frame.candidateVersion
            invoke(f.service,"deliverSupplementalMenuWhenIdle",arrayOf(menu.javaClass),menu)
            assertEquals("Prefetched results republished the menu",version,f.frame.candidateVersion)
        }
    }
    @Test fun lateSupplementWaitsForQuietAndNewSpellingDiscardsItsPendingReorder()=fixture(InputMode.ZH26){f->
        startRime(f);main {seedSupplementFixture(f)}
        pauseSupplementalQueue(f){release->
            main {"shi".forEach {f.action(it.toString())}}
            waitFor("Native menu not published"){f.frame.raw=="shi"&&field<Int>(f.service,"nativePending")==0}
            val before=main {put(f.service,"lastSpellingInputAt",SystemClock.uptimeMillis()+5000);f.frame}
            release()
            waitFor("Supplement not loaded"){supplement(f)?.let {supplementField(it,"items")!=null}==true}
            val old=main {
                assertEquals("Supplement reordered during active typing",before,f.frame)
                assertNotNull(field<Any?>(f.service,"candidateSnapshot"))
                supplement(f)!!.also {f.action("n")}
            }
            waitFor("Next native menu not published"){f.frame.raw=="shin"&&field<Int>(f.service,"nativePending")==0}
            main {
                val latest=f.frame
                invoke(f.service,"deliverSupplementalMenuWhenIdle",arrayOf(old.javaClass),old)
                assertEquals("Old completion changed the new spelling",latest,f.frame)
                assertNotSame(old,supplement(f))
            }
        }
    }
    @Test fun aLateSupplementMergesOnceAfterQuietWithoutPinningWordsToTheTail()=fixture(InputMode.ZH26){f->
        startRime(f);main {seedSupplementFixture(f)}
        pauseSupplementalQueue(f){release->
            main {"shi".forEach {f.action(it.toString())}}
            waitFor("Native menu not published"){f.frame.raw=="shi"&&field<Int>(f.service,"nativePending")==0}
            val before=main {put(f.service,"lastSpellingInputAt",SystemClock.uptimeMillis()+5000);f.frame}
            release()
            waitFor("Supplement not loaded"){supplement(f)?.let {supplementField(it,"items")!=null}==true}
            main {
                assertEquals(before,f.frame)
                val menu=supplement(f)!!
                put(f.service,"lastSpellingInputAt",SystemClock.uptimeMillis()-500)
                invoke(f.service,"deliverSupplementalMenuWhenIdle",arrayOf(menu.javaClass),menu)
                assertEquals(before.candidateVersion+1,f.frame.candidateVersion)
                assertEquals(CandidateSource.ENGLISH,f.frame.candidates[2].source)
                val complete=f.frame
                invoke(f.service,"deliverSupplementalMenuWhenIdle",arrayOf(menu.javaClass),menu)
                assertEquals(complete,f.frame)
            }
        }
    }
    @Test fun anUnchangedLateSupplementKeepsTheActionableCandidateBinding()=fixture(InputMode.ZH26){f->
        startRime(f)
        main {"nihao".forEach {f.action(it.toString())}}
        waitFor("Initial merged menu not published"){
            f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0&&supplement(f)?.let {supplementField(it,"delivered")==true}==true
        }
        pauseSupplementalQueue(f){release->
            val before=main {
                // A refreshed lookup returning the same real menu must not revoke
                // its current binding, including when no supplemental words match.
                invoke(f.service,"cancelSupplementalMenu")
                put(f.service,"lastSpellingInputAt",SystemClock.uptimeMillis()+5000)
                invoke(f.service,"requestAuxiliary",arrayOf(EngineFrame::class.java,SessionStamp::class.java),f.frame,f.gate.stamp())
                f.frame
            }
            release()
            waitFor("Repeated supplement did not finish"){supplement(f)?.let {supplementField(it,"items")!=null}==true}
            main {
                val menu=supplement(f)!!
                put(f.service,"lastSpellingInputAt",SystemClock.uptimeMillis()-500)
                invoke(f.service,"deliverSupplementalMenuWhenIdle",arrayOf(menu.javaClass),menu)
                assertEquals(before,f.frame);assertEquals(before,f.root.lastFrame)
                assertNotNull(field<Any?>(f.service,"candidateSnapshot"))
            }
        }
    }
    @Test fun touchingTheMenuPreventsALateSupplementFromMovingTheTarget()=fixture(InputMode.ZH26){f->
        startRime(f);main {seedSupplementFixture(f)}
        pauseSupplementalQueue(f){release->
            main {"shi".forEach {f.action(it.toString())}}
            waitFor("Native menu not published"){f.frame.raw=="shi"&&field<Int>(f.service,"nativePending")==0}
            val before=main {
                layout(f.root)
                val scroll=views(candidateSlot(f.root)).filterIsInstance<android.widget.HorizontalScrollView>().single()
                val now=SystemClock.uptimeMillis()
                for(action in listOf(android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_CANCEL)){
                    val event=android.view.MotionEvent.obtain(now,now,action,40f,20f,0)
                    try {scroll.dispatchTouchEvent(event)}finally {event.recycle()}
                }
                val menu=supplement(f)!!
                assertEquals(true,supplementField(menu,"touched"))
                seedSupplementFixture(f)
                invoke(f.service,"requestAuxiliary",arrayOf(EngineFrame::class.java,SessionStamp::class.java),f.frame,f.gate.stamp())
                assertSame("Late resource readiness reset the touched menu",menu,supplement(f));f.frame
            }
            release()
            waitFor("Supplement not loaded"){supplement(f)?.let {supplementField(it,"items")!=null}==true}
            main {
                put(f.service,"lastSpellingInputAt",SystemClock.uptimeMillis()-500)
                val menu=supplement(f)!!
                invoke(f.service,"deliverSupplementalMenuWhenIdle",arrayOf(menu.javaClass),menu)
                assertEquals(before,f.frame);assertEquals(before,f.root.lastFrame)
                assertNotNull(field<Any?>(f.service,"candidateSnapshot"))
            }
        }
    }
    /** Opt-in comparison runnable against both the prior and current production APK.
     * Fixed synthetic spelling only; measures native acknowledgement AND actionable
     * candidate widgets, not physical display latency. */
    @Test fun fixedCandidateAvailabilityLatency(){
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("benchmarkCandidate")=="true")
        fixture(InputMode.ZH26){f->
            startRime(f,includeGrammar=true)
            val samples=org.json.JSONArray()
            for(round in 0..3)for(stall in listOf(0L,300L))for(raw in listOf("shi","nihao","xiaoxizhuang")){
                main {f.action("clear")}
                waitFor("Prior sample did not clear"){f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
                pauseSupplementalQueue(f){release->
                    var lastKey=0L
                    main {
                        if(stall==0L)release()else field<Handler>(f.service,"main").postDelayed({release()},stall)
                        raw.forEach {lastKey=SystemClock.elapsedRealtimeNanos();f.action(it.toString())}
                    }
                    waitFor("No native acknowledgement"){f.frame.raw==raw&&field<Int>(f.service,"nativePending")==0}
                    val nativeAt=SystemClock.elapsedRealtimeNanos()
                    waitFor("No actionable current candidate menu"){
                        f.root.lastFrame.raw==raw&&field<Any?>(f.service,"candidateSnapshot")!=null&&
                            views(candidateSlot(f.root)).filterIsInstance<TextView>().any {it.visibility==View.VISIBLE&&it.isEnabled}
                    }
                    val availableAt=SystemClock.elapsedRealtimeNanos()
                    samples.put(JSONObject().put("round",round).put("length",raw.length).put("auxiliary_stall_ms",stall)
                        .put("native_ack_ms",(nativeAt-lastKey)/1e6).put("candidate_available_ms",(availableAt-lastKey)/1e6)
                        .put("post_native_wait_ms",(availableAt-nativeAt)/1e6))
                }
            }
            instrumentation.sendStatus(2,android.os.Bundle().apply {putString("stream","CANDIDATE_AVAILABILITY_JSON $samples\n")})
        }
    }
    @Test fun mergedEnglishAndEmojiKeepTheirNormalPlacement()=fixture(InputMode.ZH26){f->
        startRime(f);main {"shi".forEach {f.action(it.toString())}}
        waitFor("Real spelling candidates"){f.frame.raw=="shi"&&field<Int>(f.service,"nativePending")==0&&field<Any?>(f.service,"candidateSnapshot")!=null}
        val native=main {f.frame.copy(candidates=f.frame.candidates.filter {it.source==CandidateSource.NATIVE})}
        assertTrue(native.candidates.size>3)
        @Suppress("UNCHECKED_CAST")
        val mixed=ModularImeService::class.java.declaredMethods.single {it.name=="mixedCandidates"}.apply {isAccessible=true}
            .invoke(f.service,native,InputMode.ZH26,false,EnglishEngine(listOf("shi","ship","shirt")),EmojiLexicon(listOf("🙂\tshi")),null,emptyMap<String,Double>(),{false}) as List<Candidate>
        assertTrue("Fixture has no delayed English results",mixed.any {it.source==CandidateSource.ENGLISH})
        assertEquals(native.candidates.take(2),mixed.take(2))
        assertEquals(CandidateSource.ENGLISH,mixed[2].source)
        assertEquals("shi",mixed[2].text)
        assertEquals("Chinese spelling must not recall unrelated English prefixes",listOf("shi"),mixed.filter {it.source==CandidateSource.ENGLISH}.map {it.text})
        assertEquals(1,mixed.count {it.source==CandidateSource.EMOJI})
    }
    @Test fun chineseMenusDoNotFillASlotWithUnmatchedPinyinRaw()=fixture(InputMode.ZH26){f->
        val words=EnglishEngine(f.context.assets.open("english.txt").bufferedReader().use {it.readLines()})
        main {put(f.service,"english",words)};startRime(f)
        for(raw in listOf("nihao","ni'hao","woaini","xiaoxizhuang","wsmdx","sjsjksj")){
            typeScopedSpellingFixture(f,raw)
            waitFor("Supplement lookup did not finish"){supplement(f)?.let {supplementField(it,"delivered")==true}==true}
            main {
                val original=raw.replace("'","")
                assertTrue("The real Chinese menu disappeared",f.frame.candidates.any {it.source==CandidateSource.NATIVE})
                assertFalse("Unmatched raw pinyin occupied a candidate: $raw",f.frame.candidates.any {it.source==CandidateSource.ENGLISH&&it.text==original})
                assertEquals(f.frame,f.root.lastFrame)
            }
        }
    }
    @Test fun aRealExactEnglishWordRemainsSelectableInsideChineseInput()=fixture(InputMode.ZH26){f->
        val words=EnglishEngine(f.context.assets.open("english.txt").bufferedReader().use {it.readLines()})
        main {put(f.service,"english",words)};startRime(f)
        typeScopedSpellingFixture(f,"hello")
        waitFor("Actual English exact match missing"){f.frame.candidates.any {it.source==CandidateSource.ENGLISH&&it.text=="hello"}}
        main {
            val candidate=f.frame.candidates.first {it.source==CandidateSource.ENGLISH&&it.text=="hello"}
            f.action("candidate:${f.frame.candidateVersion}:${candidate.index}")
        }
        waitFor("Actual English match did not reach the host"){f.editor.text.toString()=="hello"&&f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
    }
    private fun typeScopedSpellingFixture(f:Fixture,raw:String){
        main {if(f.root.panel.isNotEmpty())f.action("back_panel");f.action("clear")}
        waitFor("The prior fixed spelling did not clear"){f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
        main {f.clearHost();raw.forEach {f.action(if(it=='\'')"apostrophe"else it.toString())}}
        waitFor("The fixed spelling did not settle: $raw",details={"frame=${f.frame}"}){
            f.frame.raw==raw&&field<Int>(f.service,"nativePending")==0&&field<Any?>(f.service,"candidateSnapshot")!=null&&f.frame.candidates.isNotEmpty()
        }
    }
    private fun chooseWholeScopedNativeFixture(f:Fixture,raw:String,word:String,hostAccepted:Boolean=true):Candidate {
        main {assertEquals(raw,f.frame.raw);f.action("candidates")}
        waitFor("The real whole native choice is missing: $raw -> $word",details={"frame=${field<EngineFrame?>(f.service,"expandedFrame")}"}){
            !field<Boolean>(f.service,"candidateLoading")&&field<EngineFrame?>(f.service,"expandedFrame")?.let {page->
                page.raw==raw&&page.candidates.any {it.source==CandidateSource.NATIVE&&it.text==word&&it.consumedRaw==raw.length}
            }==true
        }
        val chosen=main {
            val page=field<EngineFrame>(f.service,"expandedFrame")
            val candidate=page.candidates.first {it.source==CandidateSource.NATIVE&&it.text==word&&it.consumedRaw==raw.length}
            assertTrue(candidate.nativeAbsolute)
            f.action("candidate:${page.candidateVersion}:${candidate.index}")
            candidate
        }
        waitFor("The real whole native choice did not drain: $raw -> $word"){
            f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0&&f.editor.text.toString()==(if(hostAccepted)word else "")
        }
        return chosen
    }
    @Test fun explicitAmbiguousSpellingChoicesLearnOnlyTheirRawAndCanLearnTheLiteralBack()=fixture(InputMode.ZH26){f->
        val memory=field<AiWordMemory>(f.service,"aiWords")
        val readings=fixturePinyinReadings(f)
        main {f.prefs.put("learning",true);put(f.service,"readings",readings)}
        startRime(f,includeGrammar=true)
        repeat(2){
            typeScopedSpellingFixture(f,"niha")
            assertTrue("The actual niha -> 你好 choice must retain its native repair evidence",chooseWholeScopedNativeFixture(f,"niha","你好").corrections.isNotEmpty())
        }
        waitFor("Verified explicit choices did not teach their exact spelling scope"){(memory.spellingChoiceWeights("niha",true)["你好"]?:0.0)>=2.0}
        typeScopedSpellingFixture(f,"niha")
        waitFor("Repeatedly chosen 你好 did not lead its ambiguous niha spelling"){
            f.frame.candidates.firstOrNull()?.let {it.source==CandidateSource.NATIVE&&it.text=="你好"&&it.consumedRaw==4&&it.corrections.isNotEmpty()}==true
        }
        assertTrue("A preference for niha must not create a nihao scope",memory.spellingChoiceWeights("nihao",true).isEmpty())
        typeScopedSpellingFixture(f,"nihao")
        main {assertEquals("你好",f.frame.candidates.first().text);assertTrue(f.frame.candidates.first().corrections.isEmpty())}
        repeat(3){
            typeScopedSpellingFixture(f,"niha")
            assertTrue(chooseWholeScopedNativeFixture(f,"niha","你哈").corrections.isEmpty())
        }
        val weights=memory.spellingChoiceWeights("niha",true)
        assertTrue("Both explicit interpretations must retain their own evidence",(weights["你好"]?:0.0)>0.0&&(weights["你哈"]?:0.0)>(weights["你好"]?:0.0))
        typeScopedSpellingFixture(f,"niha")
        waitFor("The more often confirmed literal interpretation could not compete in the same spelling"){
            f.frame.candidates.firstOrNull()?.let {it.source==CandidateSource.NATIVE&&it.text=="你哈"&&it.consumedRaw==4&&it.corrections.isEmpty()}==true
        }
    }
    @Test fun scopedChoicesForTheRealPlaceNameDoNotChangeTheDifferentClothingSpelling()=fixture(InputMode.ZH26){f->
        val memory=field<AiWordMemory>(f.service,"aiWords")
        val readings=fixturePinyinReadings(f)
        main {f.prefs.put("learning",true);put(f.service,"readings",readings)}
        startRime(f,includeGrammar=true)
        repeat(3){
            typeScopedSpellingFixture(f,"xiaoxinzhuang")
            assertTrue(chooseWholeScopedNativeFixture(f,"xiaoxinzhuang","小辛庄").corrections.isEmpty())
        }
        assertTrue((memory.spellingChoiceWeights("xiaoxinzhuang",true)["小辛庄"]?:0.0)>=2.0)
        assertTrue("The spelling preference must not alias a different raw string",memory.spellingChoiceWeights("xiaoxizhuang",true).isEmpty())
        typeScopedSpellingFixture(f,"xiaoxizhuang")
        main {
            val first=f.frame.candidates.first()
            assertEquals("小西装",first.text);assertTrue(first.corrections.isEmpty());assertEquals("xiaoxizhuang".length,first.consumedRaw)
        }
    }
    @Test fun aVerifiedPrefixSelectionDoesNotTeachTheWholeRepeatedSpellingAsOneCharacter()=fixture(InputMode.ZH26){f->
        val memory=field<AiWordMemory>(f.service,"aiWords")
        main {f.prefs.put("learning",true)};startRime(f,includeGrammar=true)
        for(raw in listOf("ee","e'e")){
            typeScopedSpellingFixture(f,raw)
            chooseNativePart(f,"额","e","额")
            assertTrue("A verified prefix must not teach the full source as 额",memory.spellingChoiceWeights(raw,true).isEmpty())
            chooseNativePart(f,"额","","额额")
            assertTrue("Completing a selected prefix must not teach the remaining tail as an independent choice",memory.spellingChoiceWeights("e",true).isEmpty())
            assertTrue(memory.spellingChoiceWeights(raw,true).isEmpty())
            assertTrue("Ordinary complete constructed-word learning must remain available",memory.contains("额额"))
            waitFor("The completed real constructed word was not saved to the managed vocabulary"){PersonalLexicon(f.prefs).contains("额额","zh")}
        }
    }
    @Test fun verifiedWholeMemoryChoicesTeachTheirSpellingAndRejectedMemoryChoicesDoNot()=fixture(InputMode.ZH26){f->
        val raw="wo'ai'ni";val chosen="我矮泥";val ordinaryFavorite="我爱泥"
        val readings=fixturePinyinReadings(f)
        val memory=field<AiWordMemory>(f.service,"aiWords")
        main {
            f.prefs.put("learning",true);put(f.service,"readings",readings)
            repeat(12){assertTrue(memory.learn(ordinaryFavorite,true,true))}
            assertTrue(memory.learn(chosen,true,true))
        }
        val recalled=memory.pinyinMatches(raw,readings,true)
        assertTrue(recalled.any {it.word==chosen&&it.exact})
        assertTrue(recalled.any {it.word==ordinaryFavorite&&it.exact})
        startRime(f,includeGrammar=true)
        fun chooseMemory(word:String,accepted:Boolean){
            main {
                val value=f.frame
                val candidate=value.candidates.single {it.source==CandidateSource.MEMORY&&it.text==word&&it.exactMatch==true}
                f.action("candidate:${value.candidateVersion}:${candidate.index}")
            }
            waitFor("The real whole memory choice did not finish its host commit"){
                f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0&&f.editor.text.toString()==(if(accepted)word else "")
            }
        }
        typeScopedSpellingFixture(f,raw)
        waitFor("The real pinyin memory recall did not offer both fixed words"){
            f.frame.candidates.firstOrNull()?.text==ordinaryFavorite&&f.frame.candidates.any {it.source==CandidateSource.MEMORY&&it.text==chosen&&it.exactMatch==true}
        }
        chooseMemory(chosen,true)
        assertTrue((memory.spellingChoiceWeights(raw,true)[chosen]?:0.0)>=2.0)
        assertTrue("The scope test must not rely on general word heat changing its winner",memory.weights(true).getValue(ordinaryFavorite)>memory.weights(true).getValue(chosen))
        typeScopedSpellingFixture(f,raw)
        waitFor("The verified memory choice did not lead its exact spelling scope"){
            f.frame.candidates.firstOrNull()?.let {it.source==CandidateSource.MEMORY&&it.text==chosen&&it.exactMatch==true}==true&&
                f.frame.candidates.any {it.source==CandidateSource.MEMORY&&it.text==ordinaryFavorite&&it.exactMatch==true}
        }
        val before=memory.spellingChoiceWeights(raw,true)
        main {f.connection=object:InputConnectionWrapper(f.ordinary,false){override fun commitText(text:CharSequence?,newCursorPosition:Int)=false}}
        chooseMemory(ordinaryFavorite,false)
        assertEquals("A rejected memory commit wrote a spelling preference",before,memory.spellingChoiceWeights(raw,true))
    }
    @Test fun privateNoLearningPasswordAndDisabledLearningCannotTeachScopedSpellingChoices(){
        for(guard in listOf("private","no-learning","password","learning-off"))fixture(InputMode.ZH26){f->
            val memory=field<AiWordMemory>(f.service,"aiWords")
            main {
                f.prefs.put("learning",guard!="learning-off")
                when(guard){
                    "private"->f.prefs.put("private",true)
                    "no-learning"->f.editorOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                    "password"->f.editorType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    else->Unit
                }
            }
            startRime(f,includeGrammar=true)
            val before=memory.spellingChoiceWeights("niha",true)
            typeScopedSpellingFixture(f,"niha");chooseWholeScopedNativeFixture(f,"niha","你好")
            assertEquals("Protected selection wrote a spelling preference: $guard",before,memory.spellingChoiceWeights("niha",true))
        }
    }
    @Test fun aRejectedHostCommitCannotTeachAScopedSpellingChoice()=fixture(InputMode.ZH26){f->
        val memory=field<AiWordMemory>(f.service,"aiWords")
        main {
            f.prefs.put("learning",true)
            f.connection=object:InputConnectionWrapper(f.ordinary,false){override fun commitText(text:CharSequence?,newCursorPosition:Int)=false}
        }
        startRime(f,includeGrammar=true)
        typeScopedSpellingFixture(f,"niha")
        val before=memory.spellingChoiceWeights("niha",true)
        chooseWholeScopedNativeFixture(f,"niha","你好",hostAccepted=false)
        assertEquals(before,memory.spellingChoiceWeights("niha",true))
    }
    @Test fun learnedSingleSyllablePrefixCannotOvertakeACompleteRepeatedSyllableChoice()=fixture(InputMode.ZH26){f->
        val readings=fixturePinyinReadings(f)
        val memory=field<AiWordMemory>(f.service,"aiWords")
        main {
            f.prefs.put("learning",true);put(f.service,"readings",readings)
            repeat(12){assertTrue(memory.learn("额",true,true))}
            assertTrue(memory.learn("嗯嗯",true,true))
        }
        startRime(f,includeGrammar=true)
        for(raw in listOf("ee","e'e")){
            main {raw.forEach {f.action(if(it=='\'')"apostrophe"else it.toString())}}
            waitFor("The fixed repeated-syllable spelling and real memory recall did not settle"){
                f.frame.raw==raw&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.any {it.source==CandidateSource.MEMORY&&it.text=="嗯嗯"}
            }
            main {
                val first=f.frame.candidates.first()
                assertTrue("Frequency alone promoted an incomplete prefix above a complete literal spelling",readings.matches(raw,first.text))
                assertTrue(first.corrections.isEmpty())
                val prefix=f.frame.candidates.single {it.source==CandidateSource.NATIVE&&it.text=="额"&&it.corrections.isEmpty()}
                assertTrue("The real one-syllable candidate must remain selectable after the complete choices",f.frame.candidates.indexOf(prefix)>0)
                f.action("candidate:${f.frame.candidateVersion}:${prefix.index}")
            }
            waitFor("Selecting the retained prefix must commit only 额 and preserve the second e"){
                f.editor.text.toString()=="额"&&f.frame.raw.trimStart('\'')=="e"&&field<Int>(f.service,"nativePending")==0
            }
            main {f.action("clear")}
            waitFor("The fixed prefix remainder did not clear"){f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
            main {f.clearHost()}
        }
    }
    @Test fun learnedSpellingChangesStayBehindExactWordsWhileRealTyposStillRepair()=fixture(InputMode.ZH26){f->
        val readings=fixturePinyinReadings(f)
        val memory=field<AiWordMemory>(f.service,"aiWords")
        main {
            f.prefs.put("learning",true);put(f.service,"readings",readings)
            for(word in listOf("你还","写一点","协议族","小辛庄","生气"))repeat(12){assertTrue(memory.learn(word,true,true))}
        }
        startRime(f,includeGrammar=true)
        for((raw,expected) in listOf("nihao" to "你好","shenqi" to "神奇","xieyiduan" to "写一段",
            "xie'yi'duan" to "写一段","xieyiduanh" to "写一段话","xie'yi'duan'h" to "写一段话",
            "xiaoxizhuang" to "小西装","xiao'xi'zhuang" to "小西装")){
            main {raw.forEach {f.action(if(it=='\'')"apostrophe"else it.toString())}}
            waitFor("The real exact candidate was suppressed before local memory ranking: fixed=$raw expected=$expected",details={
                "actualRaw=${f.frame.raw} preedit=${f.frame.preedit} pending=${field<Int>(f.service,"nativePending")} candidates=${f.frame.candidates.take(8)}"
            }){
                f.frame.raw==raw&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.any {it.source==CandidateSource.NATIVE&&it.text==expected&&it.corrections.isEmpty()}
            }
            val native=main {f.frame.copy(candidates=f.frame.candidates.filter {it.source==CandidateSource.NATIVE})}
            // Exercise the actual worker-side merge deterministically, including recalled
            // words, rather than relying on a sleep after the asynchronous native ACK.
            val mixed=mixedWithMemory(f,native,readings)
            main {
                invoke(f.service,"publishAuxiliaryResult",arrayOf(EngineFrame::class.java,SessionStamp::class.java),native.copy(candidates=mixed),f.gate.stamp())
                val first=f.frame.candidates.first()
                assertTrue("Learned spelling changes outranked a complete literal choice",readings.matches(raw,first.text))
                assertTrue(first.corrections.isEmpty())
                assertEquals(expected,first.text)
                f.action("clear")
            }
            waitFor("The fixed literal spelling did not clear"){f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
            main {f.clearHost()}
        }
        main {"shebgqi".forEach {f.action(it.toString())}}
        waitFor("Protecting exact spellings disabled a genuine neighboring-key repair"){
            f.frame.raw=="shebgqi"&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.firstOrNull()?.let {it.text=="生气"&&it.corrections.any {edit->edit.kind==CorrectionKind.REPLACE}}==true
        }
    }
    @Test fun repairedMemoryRecallStaysSecondaryWhileAnExactRememberedPhraseCanLead()=fixture(InputMode.ZH26){f->
        val raw="xieyiduan";val readings=fixturePinyinReadings(f)
        val memory=field<AiWordMemory>(f.service,"aiWords")
        main {
            f.prefs.put("learning",true);put(f.service,"readings",readings)
            repeat(12){assertTrue(memory.learn("写一点",true,true))}
        }
        startRime(f,includeGrammar=true);main {raw.forEach {f.action(it.toString())}}
        waitFor("The complete literal native fixture did not arrive"){
            f.frame.raw==raw&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.any {it.source==CandidateSource.NATIVE&&it.text=="写一段"&&it.corrections.isEmpty()}
        }
        // Keep a real one-item native page so recall supplies the repaired word instead
        // of native de-duplication hiding this worker-side classification boundary.
        val native=main {f.frame.copy(candidates=listOf(f.frame.candidates.first {it.source==CandidateSource.NATIVE&&it.text=="写一段"}))}
        val repaired=mixedWithMemory(f,native,readings)
        val recalled=repaired.single {it.source==CandidateSource.MEMORY&&it.text=="写一点"}
        assertEquals("A recalled repair may not masquerade as an exact remembered spelling",false,recalled.exactMatch)
        assertTrue("Memory lookup must not fabricate native edit positions",recalled.corrections.isEmpty())
        assertEquals("写一段",repaired.first().text)
        assertTrue(readings.matches(raw,"协议端"))
        main {assertTrue(memory.learn("协议端",true,true))}
        val exact=mixedWithMemory(f,native,readings)
        val remembered=exact.single {it.source==CandidateSource.MEMORY&&it.text=="协议端"}
        assertEquals(true,remembered.exactMatch)
        assertEquals("An exact confirmed phrase must still be able to lead the native default","协议端",exact.first().text)
        val before=memory.snapshot().toString()
        val noLearning=mixedWithMemory(f,native,readings,learn=false)
        assertTrue(noLearning.none {it.source==CandidateSource.MEMORY})
        assertEquals(before,memory.snapshot().toString())
    }
    @Test fun verifiedAiChoicesTeachWordsNativeDuplicatesAndAggregateCorrectionRules()=fixture(InputMode.ZH26){f->
        main {f.prefs.put("learning",true)};startRime(f)
        val memory=field<AiWordMemory>(f.service,"aiWords")
        fun adopt(text:String,kind:AiWordHistory.Kind,raw:String?=null){main {
            val exposure=memory.exposure(kind);assertTrue(memory.shown(exposure,true))
            assertTrue(f.writer.commitObserved(text).verified)
            invoke(f.service,"rememberAiWord",arrayOf(AiWordHistory.Exposure::class.java,String::class.java,String::class.java),exposure,text,raw)
        }}
        main {"nihao".forEach {f.action(it.toString())}}
        waitFor("Real native candidates for memory reuse"){f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.size>=4}
        val wanted=genuineNonLeadingNativeChoice(f,"nihao");adopt(wanted.text,AiWordHistory.Kind.SPELL)
        main {f.action("clear")};waitFor("Native composition did not clear"){f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
        main {f.clearHost();"nihao".forEach {f.action(it.toString())}}
        waitFor("Native duplicate did not receive its learned weight"){f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.firstOrNull()?.text==wanted.text}
        val weight=main {memory.weights(true).getValue(wanted.text)}
        main {val candidate=f.frame.candidates.single {it.text==wanted.text};assertEquals(wanted.index,candidate.index);assertEquals(CandidateSource.NATIVE,candidate.source);f.action("candidate:${f.frame.candidateVersion}:${candidate.index}")}
        waitFor("Weighted real candidate could not commit"){f.editor.text.toString()==wanted.text&&field<Int>(f.service,"nativePending")==0}
        main {assertTrue(memory.weights(true).getValue(wanted.text)>weight);assertEquals(1L,memory.counter(AiWordHistory.Kind.SPELL).accepted)}
        main {put(f.service,"readings",PinyinReadingValidator(mapOf("生" to listOf("sheng1"),"气" to listOf("qi4"))))}
        adopt("生气",AiWordHistory.Kind.SPELL,"shebgqi")
        adopt("去公园散步。",AiWordHistory.Kind.INLINE)
        main {
            assertTrue(memory.contains("去公园散步"));assertEquals(1L,memory.counter(AiWordHistory.Kind.INLINE).accepted)
            assertTrue(CorrectionMemory(f.context).snapshot().contains("sbn"))
            val before=memory.snapshot().toString();f.editorOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            invoke(f.service,"rememberChoice",arrayOf(String::class.java,String::class.java),"🎉",null)
            assertEquals(before,memory.snapshot().toString())
        }
    }

    /** Fixed decoded-commit boundary, with the actual editor/CommitController readback. */
    @Test fun confirmedNativeRepairLearnsItsWordButARejectedCommitDoesNot()=fixture(InputMode.ZH26){f->main {
        f.prefs.put("learning",true)
        val memory=field<AiWordMemory>(f.service,"aiWords")
        val intents=field<MutableMap<SessionStamp,CorrectionEvidence.Intent>>(f.service,"correctionIntents")
        val stamp=f.gate.stamp();intents[stamp]=CorrectionEvidence.Intent("生气",listOf("sbn"))
        invoke(f.service,"applyFrame",arrayOf(EngineFrame::class.java,SessionStamp::class.java),EngineFrame(commit="生气"),stamp)
        assertEquals("生气",f.editor.text.toString());assertTrue(memory.contains("生气"))
        assertEquals(AiWordHistory.Counter(),memory.counter(AiWordHistory.Kind.SPELL))
        val before=memory.snapshot().toString();val habits=CorrectionMemory(f.context).snapshot()
        f.connection=object:InputConnectionWrapper(f.ordinary,false){override fun commitText(text:CharSequence?,newCursorPosition:Int)=false}
        val rejected=f.gate.stamp();intents[rejected]=CorrectionEvidence.Intent("怎么了",listOf("tne"))
        invoke(f.service,"applyFrame",arrayOf(EngineFrame::class.java,SessionStamp::class.java),EngineFrame(commit="怎么了"),rejected)
        assertEquals(before,memory.snapshot().toString());assertEquals(habits,CorrectionMemory(f.context).snapshot())
    }}

    @Test fun learnedNativeChoicesKeepTheirWeightAndAbsoluteIndexInExpandedAndPeripheralPages()=fixture(InputMode.ZH26){f->
        main {f.prefs.put("learning",true)};startRime(f)
        main {"nihao".forEach {f.action(it.toString())}}
        waitFor("Initial local choices"){f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.count {it.source==CandidateSource.NATIVE}>=4}
        val wanted=genuineNonLeadingNativeChoice(f,"nihao")
        main {
            assertTrue(f.writer.commitObserved(wanted.text).verified)
            invoke(f.service,"rememberChoice",arrayOf(String::class.java,String::class.java),wanted.text,null)
            f.action("clear")
        }
        waitFor("Prior local composition cleared"){f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
        main {f.clearHost();"nihao".forEach {f.action(it.toString())}}
        waitFor("Recalled local choice"){f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.firstOrNull()?.text==wanted.text}
        main {f.action("candidates")}
        waitFor("Weighted real expanded page"){field<EngineFrame?>(f.service,"expandedFrame")?.candidates?.firstOrNull()?.text==wanted.text}
        main {
            val displayed=field<EngineFrame>(f.service,"expandedFrame").candidates.first()
            assertEquals(wanted.index,displayed.index);assertTrue(displayed.nativeAbsolute)
            f.action("back_panel");f.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        waitFor("Weighted peripheral slice"){!field<Boolean>(f.service,"hardwareLoading")&&field<EngineFrame?>(f.service,"hardwareFrame")?.candidates?.firstOrNull()?.text==wanted.text}
        main {f.press(KeyEvent.KEYCODE_1)}
        waitFor("Weighted peripheral candidate commits its real native word"){f.editor.text.toString()==wanted.text&&f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
    }
    @Test fun repeatedlyConfirmedNativeChoiceCanLeadExpandedAndPeripheralPagesWithItsRealIndex()=fixture(InputMode.ZH26){f->
        main {f.prefs.put("learning",true)};startRime(f)
        main {"nihao".forEach {f.action(it.toString())}}
        waitFor("Real native choices for repeated confirmation"){f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.count {it.source==CandidateSource.NATIVE}>=4}
        val wanted=genuineNonLeadingNativeChoice(f,"nihao")
        main {
            repeat(3){assertTrue(f.writer.commitObserved(wanted.text).verified);invoke(f.service,"rememberChoice",arrayOf(String::class.java,String::class.java),wanted.text,null)}
            f.action("clear")
        }
        waitFor("The initial native source did not clear"){f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
        main {f.clearHost();"nihao".forEach {f.action(it.toString())}}
        waitFor("Repeated native word did not become the first displayed choice"){
            f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.firstOrNull()?.text==wanted.text
        }
        main {assertEquals(wanted.index,f.frame.candidates.first().index);assertEquals(CandidateSource.NATIVE,f.frame.candidates.first().source);f.action("candidates")}
        waitFor("Repeated native word did not lead the expanded iterator"){
            field<EngineFrame?>(f.service,"expandedFrame")?.candidates?.firstOrNull()?.text==wanted.text
        }
        main {
            val displayed=field<EngineFrame>(f.service,"expandedFrame").candidates.first()
            assertEquals(wanted.index,displayed.index);assertTrue(displayed.nativeAbsolute)
            f.action("back_panel");f.press(KeyEvent.KEYCODE_DPAD_LEFT)
        }
        waitFor("Repeated native word did not lead the physical candidate page"){
            !field<Boolean>(f.service,"hardwareLoading")&&field<EngineFrame?>(f.service,"hardwareFrame")?.candidates?.firstOrNull()?.text==wanted.text
        }
        main {val first=field<EngineFrame>(f.service,"hardwareFrame").candidates.first();assertEquals(wanted.index,first.index);assertTrue(first.nativeAbsolute);f.press(KeyEvent.KEYCODE_SPACE)}
        waitFor("Physical space did not select the promoted word by its real native index"){
            f.editor.text.toString()==wanted.text&&f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0
        }
    }

    private fun candidateSlot(root:KeyboardRoot)=KeyboardRoot::class.java.getDeclaredField("slot").apply {isAccessible=true}.get(root) as ViewGroup
    private fun renderProof(root:KeyboardRoot,name:String){
        layout(root);val slot=candidateSlot(root)
        val bitmap=android.graphics.Bitmap.createBitmap(slot.width,slot.height,android.graphics.Bitmap.Config.ARGB_8888)
        slot.draw(android.graphics.Canvas(bitmap))
        val directory=java.io.File(instrumentation.targetContext.filesDir,"render-stability").apply {check(isDirectory||mkdirs())}
        java.io.File(directory,"$name.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }
    @Test fun emptyDeleteNeverUnmountsOrClearsTheIdleToolbar()=fixture(InputMode.ZH26){f->
        startRime(f)
        val mounted=main {layout(f.root);candidateSlot(f.root).getChildAt(0)}
        pauseNativeQueue {main {
            renderProof(f.root,"idle-before")
            repeat(32){
                f.action("backspace")
                assertSame("An empty Delete replaced the toolbar with a blank candidate surface",mounted,candidateSlot(f.root).getChildAt(0))
            }
            renderProof(f.root,"idle-pending")
        }}
        waitFor("Empty deletes never completed"){field<Int>(f.service,"nativePending")==0}
        main {assertSame(mounted,candidateSlot(f.root).getChildAt(0));assertEquals("",f.editor.text.toString())}
        println("RENDER_STABILITY "+JSONObject().put("case","idle-delete").put("checks",32).put("toolbarRetained",true))
    }
    @Test fun pendingSpellingRetainsRealCandidatePixelsButCannotCommitTheirOldBinding()=fixture(InputMode.ZH26){f->
        startRime(f);main {"nihao".forEach {f.action(it.toString())}}
        waitFor("Initial real candidates"){f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0}
        val word=main {f.frame.candidates.first().text}
        val mounted=main {layout(f.root);candidateSlot(f.root).getChildAt(0)}
        pauseNativeQueue {main {
            renderProof(f.root,"candidates-before")
            for(key in listOf("m","a")){
                f.action(key)
                assertSame(mounted,candidateSlot(f.root).getChildAt(0))
                val label=views(candidateSlot(f.root)).filterIsInstance<android.widget.TextView>().singleOrNull {it.visibility==View.VISIBLE&&it.text.toString()==word}
                assertNotNull("An input event erased the last real candidates before their replacement",label)
                assertFalse("A previous native candidate was still selectable",label!!.isEnabled)
                label.performClick();assertEquals("",f.editor.text.toString())
            }
            renderProof(f.root,"candidates-pending")
        }}
        waitFor("Current candidates did not replace the retained snapshot"){f.frame.raw=="nihaoma"&&field<Int>(f.service,"nativePending")==0}
        val current=main {
            val candidate=f.frame.candidates.first();val label=views(candidateSlot(f.root)).filterIsInstance<android.widget.TextView>().first {it.text.toString()==candidate.text&&it.visibility==View.VISIBLE}
            assertTrue(label.isEnabled);label.performClick();candidate.text
        }
        waitFor("The fresh candidate could not be committed"){f.editor.text.toString()==current&&field<Int>(f.service,"nativePending")==0}
        main {
            var accepted=0
            f.root.pendingNativeInput(f.frame)
            f.root.candidateOnly(listOf(current),true){accepted++}
            val independent=views(candidateSlot(f.root)).filterIsInstance<android.widget.TextView>().single {it.visibility==View.VISIBLE&&it.text.toString()==current}
            assertTrue("A new handwriting/association result inherited an earlier decoder wait",independent.isEnabled)
            independent.performClick();assertEquals(1,accepted);assertEquals(current,f.editor.text.toString())
        }
        println("RENDER_STABILITY "+JSONObject().put("case","candidate-replacement").put("retained",true).put("staleTapRejected",true).put("freshTapCommitted",true).put("independentChoicesEnabled",true))
    }
    @Test fun pendingAppendAndDeleteKeepTheAlreadyDecodedSyllablePresentation()=fixture(InputMode.ZH26){f->
        startRime(f);main {"nihaomama".forEach {f.action(it.toString())}}
        waitFor("Initial segmented real preedit"){f.frame.raw=="nihaomama"&&field<Int>(f.service,"nativePending")==0}
        val decoded=main {layout(f.root);f.frame.preedit}
        val initialWidth=main {(f.root.preedit.parent as View).layoutParams.width}
        assertTrue("The actual engine fixture has no syllable boundaries",decoded.any {it=='\''||it==' '})
        pauseNativeQueue {main {
            f.action("m");assertEquals("Pending input stripped decoded separators",decoded+"m",f.root.preedit.text.toString())
            layout(f.root);assertTrue("Appending source unexpectedly shrank the syllable strip",(f.root.preedit.parent as View).layoutParams.width>=initialWidth)
            f.action("backspace");assertEquals("Pending Delete stripped decoded separators",decoded,f.root.preedit.text.toString())
            layout(f.root);assertEquals(initialWidth,(f.root.preedit.parent as View).layoutParams.width)
            f.action("m");f.action("a");assertEquals(decoded+"ma",f.root.preedit.text.toString())
        }}
        waitFor("Segment projection changed actual source order"){f.frame.raw=="nihaomamama"&&field<Int>(f.service,"nativePending")==0}
        main {assertEquals(f.frame.preedit,f.root.preedit.text.toString());assertEquals("",f.editor.text.toString())}
        println("RENDER_STABILITY "+JSONObject().put("case","syllable-projection").put("pendingEdits",4).put("sourceExact",true).put("separatorsRetained",true))
    }
    @Test fun screenSourceShowsEveryLetterBeforeTheNativeQueueCanAcknowledgeIt()=fixture(InputMode.ZH26){f->
        startRime(f)
        val raw="sj".repeat(24)+"k"+"sj".repeat(24)
        pauseNativeQueue {main {
            raw.forEach {f.action(it.toString())}
            assertEquals("The visible source still waited for native decoding",raw,f.root.preedit.text.toString())
            assertEquals("Source feedback must not fabricate a native result","",f.frame.raw)
            assertEquals("Unconfirmed spelling leaked into the host","",f.editor.text.toString())
            assertEquals(raw.length,field<Int>(f.service,"nativePending"))
        }}
        waitFor("Merged decoding lost or reordered a source letter"){f.frame.raw==raw&&field<Int>(f.service,"nativePending")==0}
        main {f.action("enter")}
        waitFor("Raw Enter did not commit the entire burst once"){f.editor.text.toString()==raw&&f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
    }
    @Test fun screenBatchesCannotCrossAConfirmationOrSwallowTheFollowingSpelling()=fixture(InputMode.ZH26){f->
        startRime(f)
        pauseNativeQueue {main {"nihao".forEach {f.action(it.toString())};f.action("space");f.action("n")}}
        waitFor("Screen confirmation or subsequent spelling was lost"){f.editor.text.toString()=="你好"&&f.frame.raw=="n"&&field<Int>(f.service,"nativePending")==0}
        main {f.action("enter")}
        waitFor("The next spelling was not committed exactly once"){f.editor.text.toString()=="你好n"&&f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
    }
    @Test fun screenBatchesKeepDeletionCaretClearAndRawEnterInOrder()=fixture(InputMode.ZH26){f->
        startRime(f)
        pauseNativeQueue {main {
            "woaini".forEach {f.action(it.toString())};f.action("backspace");f.action("preedit_caret:2");f.action("k");f.action("enter")
            "hao".forEach {f.action(it.toString())};f.action("clear");"ni".forEach {f.action(it.toString())};f.action("enter")
        }}
        waitFor("A control barrier moved across a batched source edit"){f.editor.text.toString()=="wokainni"&&f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
    }
    @Test fun restartedScreenSessionDoesNotReplayItsOldPendingSource()=fixture(InputMode.ZH26){f->
        startRime(f)
        pauseNativeQueue {main {
            "nihao".forEach {f.action(it.toString())}
            invoke(f.service,"restartInputState")
            f.action("h")
        }}
        waitFor("The new editor session retained stale spelling"){f.frame.raw=="h"&&field<Int>(f.service,"nativePending")==0}
        main {assertEquals("",f.editor.text.toString());f.action("enter")}
        waitFor("The restarted session committed the old source"){f.editor.text.toString()=="h"&&f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
    }
    @Test fun bareShiftTogglesButShiftLettersAndControlShortcutsKeepHostSemantics()=fixture {f->main {
        fun e(action:Int,code:Int,meta:Int=0)=KeyEvent(1,2,action,code,0,meta,0,0,0,InputDevice.SOURCE_KEYBOARD)
        f.service.onKeyDown(KeyEvent.KEYCODE_SHIFT_LEFT,e(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_SHIFT_LEFT))
        f.press(KeyEvent.KEYCODE_A,KeyEvent.META_SHIFT_ON)
        f.service.onKeyUp(KeyEvent.KEYCODE_SHIFT_LEFT,e(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_SHIFT_LEFT))
        assertEquals(InputMode.EN26,field<InputMode>(f.service,"mode"));assertEquals("A",f.editor.text.toString())
        for(code in listOf(KeyEvent.KEYCODE_A,KeyEvent.KEYCODE_C,KeyEvent.KEYCODE_V,KeyEvent.KEYCODE_X))assertFalse(f.service.onKeyDown(code,e(KeyEvent.ACTION_DOWN,code,KeyEvent.META_CTRL_ON)))
        // Native history shortcuts use the shared host-history controller since the toolbar
        // change; actual TextView undo/redo readback is exercised by AiWakeFlowTest.
        assertTrue(f.service.onKeyDown(KeyEvent.KEYCODE_Z,e(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_Z,KeyEvent.META_CTRL_ON)))
        assertTrue(f.service.onKeyUp(KeyEvent.KEYCODE_Z,e(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_Z,KeyEvent.META_CTRL_ON)))
        assertFalse(f.service.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT,e(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.META_SHIFT_ON)))
        f.service.onKeyDown(KeyEvent.KEYCODE_SHIFT_LEFT,e(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_SHIFT_LEFT))
        f.service.onKeyUp(KeyEvent.KEYCODE_SHIFT_LEFT,e(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_SHIFT_LEFT))
        // Switching starts the real Chinese engine asynchronously; mode itself changes immediately.
        assertEquals(InputMode.ZH26,field<InputMode>(f.service,"mode"))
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
    @Test fun doubleSpaceSelectionKeepsPreSpaceOriginAcrossLateDuplicateAndLongDragAcks()=fixture {f->main {
        val text="abcdefghij".repeat(12);f.editor.setText(text);f.editor.setSelection(60)
        f.action("space_tap:900");assertEquals(61,f.editor.selectionEnd)
        f.gesture("cursor_space_select_begin:900");assertEquals(text,f.editor.text.toString())
        repeat(40){f.gesture("cursor_left")}
        assertEquals(60 to 20,f.writer.cursorRange())
        // A late first-tap ACK, duplicate/coalesced movement and deletion ACKs may
        // arrive after dozens of newer moves. They must not replace the drag origin.
        for(range in listOf(61 to 61,60 to 59,60 to 59,60 to 35,60 to 60)){
            f.service.onUpdateSelection(0,0,range.first,range.second,-1,-1)
            f.gesture("cursor_right")
        }
        assertEquals(60 to 25,f.writer.cursorRange())
        repeat(40){f.gesture("cursor_right")};assertEquals(60 to 65,f.writer.cursorRange())
        repeat(7){f.gesture("cursor_left")};f.gesture("cursor_end")
        assertEquals(60 to 58,f.writer.cursorRange());assertEquals(text,f.editor.text.toString())
        assertNull(field<Any?>(f.service,"cursorGesture"))
    }}
    @Test fun deferredSpaceRemovalEstablishesOriginBeforeQueuedMovesAndRelease()=fixture {f->
        main {
            f.editor.setText("abcdefghij");f.editor.setSelection(6)
            f.connection=object:InputConnectionWrapper(f.ordinary,false){
                override fun deleteSurroundingText(beforeLength:Int,afterLength:Int):Boolean {
                    Handler(android.os.Looper.getMainLooper()).postDelayed({f.ordinary.deleteSurroundingText(beforeLength,afterLength)},48)
                    return true
                }
            }
            f.action("space_tap:901");f.gesture("cursor_space_select_begin:901")
            f.gesture("cursor_left");f.gesture("cursor_left");f.gesture("cursor_end")
            assertNotNull(field<Any?>(f.service,"cursorGesture"))
        }
        waitFor("Deferred space deletion and drag completed"){field<Any?>(f.service,"cursorGesture")==null}
        main {assertEquals("abcdefghij",f.editor.text.toString());assertEquals(6 to 4,f.writer.cursorRange())}
    }
    @Test fun verticalDragWaitsForHostBeforeHorizontalReversalAndLift()=fixture {f->
        var origin=0;var upper=0
        main {
            f.editor.setText("abcdefghij ".repeat(40));f.editor.textSize=20f
            f.editor.layoutParams=android.widget.FrameLayout.LayoutParams(480,1000)
            f.editor.measure(View.MeasureSpec.makeMeasureSpec(480,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY));f.editor.layout(0,0,480,1000)
            origin=f.editor.layout.getLineStart(3)+4;f.editor.setSelection(origin)
            f.editor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_UP));f.editor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_UP))
            upper=f.editor.selectionEnd;assertTrue(upper<origin);f.editor.setSelection(origin)
            f.connection=object:InputConnectionWrapper(f.ordinary,false){
                override fun sendKeyEvent(event:KeyEvent):Boolean {
                    Handler(android.os.Looper.getMainLooper()).postDelayed({f.editor.dispatchKeyEvent(event)},48)
                    return true
                }
            }
            f.gesture("cursor_select_begin");f.gesture("cursor_up")
            f.gesture("cursor_right");f.gesture("cursor_right");f.gesture("cursor_left");f.gesture("cursor_end")
            assertNotNull(field<Any?>(f.service,"cursorGesture"))
        }
        waitFor("Vertical endpoint reconciled before later moves"){field<Any?>(f.service,"cursorGesture")==null}
        main {assertEquals(origin to upper+1,f.writer.cursorRange())}
    }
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
            f.choose("quartzite");assertEquals("quartzite",f.editor.text.toString())
        }
        waitFor("Confirmed English word frequency was not persisted on the learning worker"){PersonalLexicon(f.prefs).items().single().frequency==8}
        main {
            f.clearHost();f.prefs.put("private",true);"qzx".forEach {f.action(it.toString())}
            assertTrue(f.frame.candidates.none {it.comment=="个人词库"});assertEquals("qzx",f.editor.text.toString());assertEquals(8,PersonalLexicon(f.prefs).items().single().frequency)
            f.clearHost();f.prefs.put("private",false);f.editorOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;"qzx".forEach {f.action(it.toString())}
            assertTrue(f.frame.candidates.none {it.comment=="个人词库"});assertEquals("qzx",f.editor.text.toString());assertEquals(8,PersonalLexicon(f.prefs).items().single().frequency)
        }
    }
    @Test fun physicalPinyinUsesRealRimeAndAnExplicitChineseCodeCommitsAndLearns()=fixture(InputMode.ZH26){f->
        startRime(f)
        main {"nihao".forEach {f.press(KeyEvent.KEYCODE_A+(it-'a'))}}
        waitFor("Real physical pinyin did not decode"){f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0&&f.frame.candidates.firstOrNull()?.text=="你好"&&!field<Boolean>(f.service,"hardwareLoading")}
        main {assertTrue(f.root.hardwareMode);f.press(KeyEvent.KEYCODE_1)}
        waitFor("Physical candidate 1 did not reach the real editor"){f.editor.text.toString()=="你好"&&f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
        main {f.clearHost();f.prefs.put("learning",true);f.seedEntry("meeting_zh","会议专词","nihao","zh",23);"nihao".forEach {f.press(KeyEvent.KEYCODE_A+(it-'a'))}}
        waitFor("Explicit Chinese code candidate did not join real Rime results"){f.frame.raw=="nihao"&&field<Int>(f.service,"nativePending")==0&&field<EngineFrame?>(f.service,"hardwareFrame")?.candidates?.any {it.text=="会议专词"&&it.comment=="个人词库"}==true&&!field<Boolean>(f.service,"hardwareLoading")}
        main {assertEquals(f.frame.preedit,f.editor.text.toString());assertEquals(23,PersonalLexicon(f.prefs).items().single().frequency);f.choose("会议专词")}
        waitFor("Chinese code candidate was not committed"){f.editor.text.toString()=="会议专词"&&f.frame.raw.isEmpty()&&field<Int>(f.service,"nativePending")==0}
        waitFor("Confirmed Chinese word frequency was not persisted on the learning worker"){PersonalLexicon(f.prefs).items().single().frequency==24}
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

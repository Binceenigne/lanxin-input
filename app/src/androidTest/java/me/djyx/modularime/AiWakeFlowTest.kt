package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputConnection
import android.widget.EditText
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.core.*
import me.djyx.modularime.data.*
import me.djyx.modularime.engine.*
import me.djyx.modularime.handwriting.InkProvider
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.ime.EditorContextReader
import me.djyx.modularime.speech.OfflineSpeech
import me.djyx.modularime.ui.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okio.Buffer
import okio.Pipe
import okio.buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicInteger

/** Native production routing + real CompletionClient SSE parser; no recorder/model output is faked
 * in production. HTTPS responses are intercepted inside this fixture; nothing leaves the device. */
@RunWith(AndroidJUnit4::class)
class AiWakeFlowTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {val result=AtomicReference<T>();instrumentation.runOnMainSync {result.set(block())};return result.get()}
    private fun <T> field(service:ModularImeService,name:String):T {
        @Suppress("UNCHECKED_CAST")
        return ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.get(service) as T
    }
    private fun put(service:ModularImeService,name:String,value:Any){ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.set(service,value)}
    private fun invoke(service:ModularImeService,name:String,types:Array<Class<*>> = emptyArray(),vararg values:Any?)=
        ModularImeService::class.java.getDeclaredMethod(name,*types).apply {isAccessible=true}.invoke(service,*values)
    private fun waitFor(message:String,timeoutMs:Long=15000,check:()->Boolean){
        val until=SystemClock.uptimeMillis()+timeoutMs
        while(SystemClock.uptimeMillis()<until){if(main(check))return;SystemClock.sleep(10)}
        fail(message)
    }
    private fun views(view:View):List<View> = if(view.visibility!=View.VISIBLE)emptyList()else listOf(view)+
        if(view is ViewGroup)(0 until view.childCount).flatMap {views(view.getChildAt(it))}else emptyList()
    private inner class Fixture {
        val base=instrumentation.targetContext
        val prefix="wake-flow-${UUID.randomUUID()}-";val names=mutableSetOf<String>()
        val context=object:ContextWrapper(base){override fun getSharedPreferences(name:String,mode:Int)=base.getSharedPreferences(prefix+name,mode).also {names+=prefix+name}}
        val editor=EditText(context).apply {setText("原文：");setSelection(text.length)}
        var composingWrites=0;var finishWrites=0;var commitWrites=0;var partialReadback=false
        val hostReads=AtomicInteger()
        private val ordinary=editor.onCreateInputConnection(EditorInfo())!!
        val connection=object:InputConnectionWrapper(ordinary,false){
            override fun getTextBeforeCursor(length:Int,flags:Int):CharSequence? {hostReads.incrementAndGet();return super.getTextBeforeCursor(length,flags)}
            override fun getTextAfterCursor(length:Int,flags:Int):CharSequence? {hostReads.incrementAndGet();return super.getTextAfterCursor(length,flags)}
            override fun getSelectedText(flags:Int):CharSequence? {hostReads.incrementAndGet();return super.getSelectedText(flags)}
            override fun getSurroundingText(beforeLength:Int,afterLength:Int,flags:Int):android.view.inputmethod.SurroundingText? {
                hostReads.incrementAndGet()
                return if(android.os.Build.VERSION.SDK_INT>=31)super.getSurroundingText(beforeLength,afterLength,flags)else null
            }
            override fun getExtractedText(request:android.view.inputmethod.ExtractedTextRequest?,flags:Int):android.view.inputmethod.ExtractedText? {
                hostReads.incrementAndGet()
                return super.getExtractedText(request,flags)?.apply {
                    // A real coherent cursor window, not a meaning invented for the
                    // unused partialEndOffset when partialStartOffset is negative.
                    if(partialReadback){startOffset=1;text=text.drop(1);selectionStart--;selectionEnd--}
                }
            }
            override fun setComposingText(text:CharSequence?,newCursorPosition:Int):Boolean {composingWrites++;return super.setComposingText(text,newCursorPosition)}
            override fun finishComposingText():Boolean {finishWrites++;return super.finishComposingText()}
            override fun commitText(text:CharSequence?,newCursorPosition:Int):Boolean {commitWrites++;return super.commitText(text,newCursorPosition)}
        }
        var asynchronousConnection:InputConnection?=null
        var inputType=InputType.TYPE_CLASS_TEXT
        val service=object:ModularImeService(){
            override fun getCurrentInputConnection()=asynchronousConnection?:connection
            override fun getCurrentInputEditorInfo()=EditorInfo().apply {inputType=this@Fixture.inputType;packageName=base.packageName}
        }
        val prefs=AppPrefs(context);val feedback=Feedback(context,prefs);val engine=RimeEngine(context)
        val local=LocalStore(context);val associations=AssociationEngine(base);val secret=SecretStore(context)
        val writer=CommitController {(if(field<Boolean>(service,"assistantDraftFocused"))field<me.djyx.modularime.ime.AssistantDraft?>(service,"assistantDraft")?.connection else null)?:asynchronousConnection?:connection}
        val root=KeyboardRoot(context,prefs,feedback){invoke(service,"act",arrayOf(String::class.java),it)}
        val request=AtomicReference<JSONObject>();val requests=AtomicInteger();val deliveries=AtomicInteger();val release=CountDownLatch(1);val pipe=Pipe(16384)
        @Volatile var immediateCompletion:String?=null
        @Volatile var agentWrite:String?=null
        @Volatile var thinkingFirst=false
        @Volatile var firstChunk="周三下午"
        @Volatile var lastChunk="一起吃炸鸡吧！"
        val firstTokenRelease=CountDownLatch(1)
        val recordedRequests=java.util.concurrent.CopyOnWriteArrayList<JSONObject>()
        private val http=OkHttpClient.Builder().addInterceptor {chain->
            requests.incrementAndGet();val buffer=Buffer();chain.request().body!!.writeTo(buffer);val body=JSONObject(buffer.readUtf8());request.set(body);recordedRequests.add(body)
            agentWrite?.takeIf {recordedRequests.size==1}?.let {text->
                val call=JSONObject().put("index",0).put("id","write_one").put("function",JSONObject().put("name","write_input").put("arguments",JSONObject().put("text",text).toString()))
                val delta=JSONObject().put("tool_calls",org.json.JSONArray().put(call))
                val stream="data: "+JSONObject().put("choices",org.json.JSONArray().put(JSONObject().put("delta",delta))).toString()+"\n\ndata: {\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}\n\ndata: [DONE]\n\n"
                return@addInterceptor Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(object:ResponseBody(){val source=Buffer().writeUtf8(stream);override fun contentType()="text/event-stream".toMediaType();override fun contentLength()=source.size;override fun source()=source}).build()
            }
            immediateCompletion?.let { text->
                val body="data: "+JSONObject().put("choices",org.json.JSONArray().put(JSONObject().put("delta",JSONObject().put("content",text)))).toString()+
                    "\n\ndata: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"
                return@addInterceptor Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(object:ResponseBody(){val source=Buffer().writeUtf8(body);override fun contentType()="text/event-stream".toMediaType();override fun contentLength()=source.size;override fun source()=source}).build()
            }
            Thread {
                runCatching {pipe.sink.buffer().use {sink->
                    if(thinkingFirst){sink.writeUtf8("data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"fixed hidden thinking\"}}]}\n\n");sink.flush();check(firstTokenRelease.await(20,TimeUnit.SECONDS))}
                    fun emit(text:String){sink.writeUtf8("data: "+JSONObject().put("choices",org.json.JSONArray().put(JSONObject().put("delta",JSONObject().put("content",text)))).toString()+"\n\n");sink.flush()}
                    emit(firstChunk)
                    check(release.await(20,TimeUnit.SECONDS))
                    emit(lastChunk)
                    sink.writeUtf8("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n");sink.flush()
                }}
            }.apply {isDaemon=true;start()}
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(object:ResponseBody(){val source=pipe.source.buffer();override fun contentType()="text/event-stream".toMediaType();override fun contentLength()=-1L;override fun source()=source}).build()
        }.build()
        val client=CompletionClient(http,{task->Handler(Looper.getMainLooper()).post {task();deliveries.incrementAndGet()}},{SystemClock.uptimeMillis()})
        val voice=VoicePanel(root,{"auto"},{},{},{},stopAssistant={invoke(service,"stopVoiceAssistant")})
        var pending:WakeTriggers.Rule?=null
        fun enableReplyClients(){put(service,"workClients",listOf(client,CompletionClient(http,{task->Handler(Looper.getMainLooper()).post(task)},{SystemClock.uptimeMillis()}),CompletionClient(http,{task->Handler(Looper.getMainLooper()).post(task)},{SystemClock.uptimeMillis()})))}
        fun agentClient()=me.djyx.modularime.agent.AgentClient(http,false)
        fun enableInlineClient(){
            field<CompletionClient>(service,"inlineCompletion").close()
            put(service,"inlineCompletion",CompletionClient(http,{task->Handler(Looper.getMainLooper()).post(task)},{SystemClock.uptimeMillis()}))
        }
        init {
            ContextWrapper::class.java.getDeclaredMethod("attachBaseContext",Context::class.java).apply {isAccessible=true}.invoke(service,context)
            check(prefs.raw.edit().putBoolean("animations",false).putBoolean("haptic",false).putBoolean("sound",false).putBoolean("learning",false)
                .putBoolean("aiConsent",true).putString("aiApps",base.packageName).putBoolean("aiWake",true).putString("apiBase","https://fixture.invalid/v1").putString("model","gpt-5.1").putString("aiReasoningFormat","openai").commit())
            secret.put("apiKey","test-fixture-only")
            put(service,"prefs",prefs);put(service,"feedback",feedback);put(service,"engine",engine);put(service,"local",local);put(service,"associationEngine",associations)
            put(service,"aiWords",AiWordMemory(context));put(service,"secrets",secret);put(service,"speech",OfflineSpeech(context));put(service,"writer",writer);put(service,"root",root)
            put(service,"mode",InputMode.EN26);put(service,"active",true);put(service,"viewVisible",true)
            put(service,"workClients",listOf(client,CompletionClient(),CompletionClient()))
            put(service,"voiceAgentFactory",{me.djyx.modularime.agent.AgentSession(AgentPolicy.Surface.VOICE,me.djyx.modularime.agent.AgentClient(http,false))})
            field<SessionGate>(service,"gate").newSession()
        }
        fun route(value:WakeTriggers.Route,done:Boolean){
            val onPending:(WakeTriggers.Rule?)->Unit={pending=it}
            invoke(service,"consumeVoiceRoute",arrayOf(WakeTriggers.Route::class.java,Boolean::class.javaPrimitiveType!!,VoicePanel::class.java,kotlin.jvm.functions.Function1::class.java),value,done,voice,onPending)
        }
        fun stop(){invoke(service,"act",arrayOf(String::class.java),"ai_stop")}
        fun close(){
            field<(() -> Unit)?>(service,"agentRemove")?.invoke()
            firstTokenRelease.countDown();release.countDown();invoke(service,"cancelAsync",arrayOf(Boolean::class.javaPrimitiveType!!),false);field<Handler>(service,"main").removeCallbacksAndMessages(null)
            field<AuxiliaryLookup>(service,"auxiliary").close();associations.close();local.close();engine.close()
            field<OfflineSpeech>(service,"speech").dispose();field<InkProvider>(service,"ink").close()
            field<CompletionClient>(service,"completion").close();field<CompletionClient>(service,"inlineCompletion").close()
            field<EditorContextReader>(service,"aiContextReader").close();field<EditorContextReader>(service,"inlineContextReader").close()
            field<CompletionClient>(service,"speechExpressionClient").close();field<EditorContextReader>(service,"speechExpressionReader").close()
            field<List<CompletionClient>>(service,"workClients").forEach {it.close()};field<ExecutorService>(service,"localWorker").shutdown()
            root.dispose();feedback.close();http.dispatcher.executorService.shutdown();http.connectionPool.evictAll()
            names.forEach {base.deleteSharedPreferences(it)}
        }
    }
    private fun fixture(block:(Fixture)->Unit){
        val f=main {Fixture()};var failure:Throwable?=null
        try{block(f)}catch(error:Throwable){failure=error;throw error}
        finally{try{main {f.close()}}catch(error:Throwable){if(failure!=null)failure.addSuppressed(error)else throw error}}
    }
    private fun router()=WakeTriggers.VoiceSession(WakeTriggers.voiceRules(listOf(WakeTriggers.Rule("小蓝","reply"),WakeTriggers.Rule("小兰","translate"))))

    @Test fun enteringAgentRetiresTheOldWritingPromptWithoutWritingItToTheHost()=fixture {f->main {
        invoke(f.service,"beginDraft",arrayOf(String::class.java),"write")
        field<me.djyx.modularime.ime.AssistantDraft>(f.service,"assistantDraft").text.append("旧写作指令")
        invoke(f.service,"showAgentConversation")
        assertEquals("agent",f.root.panel);assertNull(field<Any?>(f.service,"assistantDraft"));assertEquals("原文：",f.editor.text.toString())
        assertFalse(views(f.root).any {it.tag=="assistant_prompt_bar"})
        invoke(f.service,"beginAgentPrompt");assertEquals("agent",field<String>(f.service,"draftKind"));assertTrue(field<me.djyx.modularime.ime.AssistantDraft>(f.service,"assistantDraft").text.isEmpty())
        assertEquals(0,f.requests.get());assertEquals("原文：",f.editor.text.toString())
    }}

    @Test fun keyboardAgentKeepsItsPromptLocalAndWritesOnlyTheExplicitToolText()=fixture {f->
        val session=me.djyx.modularime.agent.AgentSessions.keyboard
        val clientField=me.djyx.modularime.agent.AgentSession::class.java.getDeclaredField("client").apply {isAccessible=true}
        val previous=main {session.newConversation();clientField.get(session).also {clientField.set(session,f.agentClient())}}
        try {
            main {
                f.agentWrite="工具正文";f.immediateCompletion="已写入。"
                invoke(f.service,"act",arrayOf(String::class.java),"menu")
                views(f.root).single {it.tag=="agent"}.performClick()
                assertEquals("",f.root.panel)
                assertEquals("agent",field<String>(f.service,"draftKind"))
                assertTrue(views(f.root).any {it.tag=="assistant_prompt_bar"})
                field<me.djyx.modularime.ime.AssistantDraft>(f.service,"assistantDraft").text.append("请把工具正文写进原输入框")
                assertEquals("原文：",f.editor.text.toString());invoke(f.service,"submitDraft")
            }
            waitFor("Agent did not complete its write tool"){!session.busy&&session.snapshot().getJSONArray("turns").length()==1}
            main {
                assertEquals(session.snapshot().toString(),"",session.snapshot().getString("error"))
                assertEquals("原文：工具正文",f.editor.text.toString());assertEquals(1,f.commitWrites);assertEquals(2,f.requests.get())
                assertEquals("",f.root.panel);assertTrue(views(f.root).any {it.tag=="assistant_prompt_bar"});assertFalse(field<Boolean>(f.service,"assistantDraftFocused"))
                invoke(f.service,"backPanel");assertEquals(1,session.snapshot().getJSONArray("turns").length())
                invoke(f.service,"showAgentConversation");assertEquals("agent",f.root.panel)
                assertTrue(views(f.root).filterIsInstance<TextView>().any {it.text.toString()=="已写入。"})
            }
        }finally{main {session.newConversation();clientField.set(session,previous)}}
    }

    /** A real keyboard-space commit grants eligibility, followed by separate parsed
     * PHRASE and COMPLETE fixture responses through the own-editor async path. */
    private fun phraseAndGhost(f:Fixture):AsyncCompletionConnection {
        val connection=main {
            f.editor.setText("today later");f.editor.setSelection(5);f.immediateCompletion="great plan"
            f.prefs.put("aiInline",true);f.prefs.put("aiInlineDelay",200);f.prefs.put("aiInputMode",false);f.prefs.put("englishWordMode",false)
            f.enableInlineClient();f.root.keyboard(InputMode.EN26);f.root.action("space")
            AsyncCompletionConnection(f.connection).also {reader->
                f.asynchronousConnection=reader
                reader.selectionChanged={a,b,c,d,e,g->f.service.onUpdateSelection(a,b,c,d,e,g)}
            }
        }
        waitFor("A keyboard commit did not produce the parsed inline phrase"){field<String>(f.service,"inlineText")=="great plan"}
        main {
            f.immediateCompletion="with friends";f.prefs.put("aiInputMode",true);f.prefs.put("aiDelay",200)
            put(f.service,"completion",f.client);invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)
        }
        waitFor("Distinct phrase and gray completion did not coexist"){field<String>(f.service,"inlineText")=="great plan"&&field<Boolean>(f.service,"aiGhostShown")&&f.writer.hasHostGhost&&!f.writer.hasPendingCompletion}
        return connection
    }

    @Test fun anInlinePhraseCanReplaceAnAsyncHostGhostExactlyOnce()=fixture {f->
        phraseAndGhost(f)
        main {assertEquals("today with friends later",f.editor.text.toString());f.root.action("accept_phrase");f.root.action("accept_phrase")}
        waitFor("The chosen phrase was lost during asynchronous ghost cancellation"){f.editor.text.toString()=="today great plan later"&&!f.writer.hasGhost}
        main {
            assertEquals("today great plan later",f.editor.text.toString())
            assertTrue(field<PredictionEligibility>(f.service,"predictionEligibility").matches("today great plan"))
            assertEquals(3,f.commitWrites) // Keyboard space, verified ghost removal, explicit phrase.
        }
    }
    @Test fun typingWhileAnInlineChoiceWaitsForGhostRemovalCancelsThatChoice()=fixture {f->
        val connection=phraseAndGhost(f)
        main {
            connection.afterSelection={connection.afterSelection=null;f.root.action("x")}
            f.root.action("accept_phrase")
        }
        waitFor("The real key was lost or the canceled phrase overwrote it"){f.editor.text.toString()=="today x later"&&!f.writer.hasGhost&&!f.writer.hasPendingCompletion}
        main {assertFalse(f.editor.text.toString().contains("great plan"));assertNull(field<Long?>(f.service,"inlineCancellationGeneration"))}
    }
    @Test fun aRightSideEditDuringGhostRemovalRejectsThePendingInlineChoice()=fixture {f->
        val connection=phraseAndGhost(f)
        val stamp=main {field<CompletionClient.Query>(f.service,"inlineQuery").stamp}
        main {
            connection.afterSelection={
                connection.afterSelection=null
                val start=f.editor.selectionStart;val end=f.editor.selectionEnd
                f.editor.text.replace(f.editor.length()-6,f.editor.length()," after");f.editor.setSelection(start,end)
            }
            f.root.action("accept_phrase")
        }
        waitFor("The stale inline choice was retained after a right-side edit"){field<CompletionClient.Query?>(f.service,"inlineQuery")==null&&!f.writer.hasPendingCompletion}
        main {
            assertTrue(f.editor.text.toString().endsWith(" after"));assertFalse(f.editor.text.toString().contains("great plan"))
            assertEquals(1,f.commitWrites);assertFalse(field<SessionGate>(f.service,"gate").accepts(stamp))
        }
    }

    @Test fun replyCountInstructionsAndThinkingAreIndependentForEachRequestedResult()=fixture {f->
        main {
            f.immediateCompletion="周三见！";f.enableReplyClients();f.prefs.put("aiVariants",2)
            f.prefs.put("aiReplyProfiles",AssistantPreferences.encodeReplies(listOf(AssistantPreferences.Reply("高情商、简单得体","disabled"),AssistantPreferences.Reply("认真思考、有深度","high"))))
            invoke(f.service,"showAi",arrayOf(String::class.java),"reply")
            invoke(f.service,"startWork",arrayOf(CompletionClient.Task::class.java,String::class.java,ByteArray::class.java,Boolean::class.javaPrimitiveType!!,String::class.java,Boolean::class.javaPrimitiveType!!,Boolean::class.javaPrimitiveType!!),CompletionClient.Task.REPLY,"礼貌回复",null,false,"",false,false)
        }
        waitFor("Independent reply requests did not complete"){field<List<Boolean>>(f.service,"workReady").let {it.size==2&&it.all {ready->ready}}}
        assertEquals(2,f.requests.get())
        val fast=f.recordedRequests.single {it.getJSONArray("messages").getJSONObject(0).getString("content").contains("高情商、简单得体")}
        val deep=f.recordedRequests.single {it.getJSONArray("messages").getJSONObject(0).getString("content").contains("认真思考、有深度")}
        assertEquals("none",fast.getString("reasoning_effort"));assertFalse(fast.has("thinking"));assertEquals("high",deep.getString("reasoning_effort"))
        main {assertEquals("原文：",f.editor.text.toString())}
    }

    @Test fun manualWritingStreamsBeforeEofWithoutFirstRenderingASecondBody()=fixture {f->
        main {
            f.prefs.put("aiWriteOutput","host");f.prefs.put("aiWriteThinking","high");f.thinkingFirst=true
            invoke(f.service,"beginDraft",arrayOf(String::class.java),"write")
            field<me.djyx.modularime.ime.AssistantDraft>(f.service,"assistantDraft").text.append("写一份简短的周三邀约")
            invoke(f.service,"submitDraft")
        }
        waitFor("Actual reasoning presence did not reach the prompt status"){views(f.root).filterIsInstance<TextView>().any {it.tag=="assistant_prompt_status"&&it.text.contains("思考中")}}
        main {assertEquals("原文：",f.editor.text.toString());assertEquals(0,f.composingWrites);assertNull(field<AiPanel?>(f.service,"aiPanel"))}
        f.firstTokenRelease.countDown()
        waitFor("First server token was buffered until EOF"){f.editor.text.toString()=="原文：周三下午"}
        main {assertTrue(field<Boolean>(f.service,"workStreaming"));assertEquals(0,f.commitWrites)}
        f.release.countDown();waitFor("Manual writing failed to finish its actual stream"){!field<Boolean>(f.service,"workStreaming")}
        main {assertEquals("原文：周三下午一起吃炸鸡吧！",f.editor.text.toString());assertEquals(1,f.requests.get());assertFalse(f.writer.hasGhost)}
    }
    @Test fun previewWritingNeverTouchesTheHostUntilItsSingleResultIsAccepted()=fixture {f->
        main {
            f.prefs.put("aiWriteOutput","preview")
            invoke(f.service,"beginDraft",arrayOf(String::class.java),"write")
            field<me.djyx.modularime.ime.AssistantDraft>(f.service,"assistantDraft").text.append("写一份邀约")
            invoke(f.service,"submitDraft")
        }
        waitFor("Preview did not receive the first actual chunk"){field<List<String>>(f.service,"workResults").firstOrNull()=="周三下午"}
        main {assertEquals("原文：",f.editor.text.toString());assertEquals(0,f.composingWrites)}
        f.release.countDown();waitFor("Preview did not complete"){field<List<Boolean>>(f.service,"workReady").firstOrNull()==true}
        main {
            assertEquals("原文：",f.editor.text.toString());assertEquals(0,f.commitWrites)
            views(f.root).filterIsInstance<TextView>().single {it.text.toString()=="周三下午一起吃炸鸡吧！"}.performClick()
            assertEquals("原文：周三下午一起吃炸鸡吧！",f.editor.text.toString());assertEquals(1,f.commitWrites)
        }
    }
    @Test fun promptFocusCanReturnToTheHostThenResumeWithoutMovingItsOriginalCaret()=fixture {f->main {
        invoke(f.service,"beginDraft",arrayOf(String::class.java),"write")
        val draft=field<me.djyx.modularime.ime.AssistantDraft>(f.service,"assistantDraft")
        draft.text.append("独立要求");assertEquals("原文：",f.editor.text.toString())
        f.editor.setSelection(1);f.service.onUpdateSelection(3,3,1,1,-1,-1)
        assertFalse(field<Boolean>(f.service,"assistantDraftFocused"));assertEquals("独立要求",draft.text.toString())
        invoke(f.service,"act",arrayOf(String::class.java),"literal:X");assertEquals("原X文：",f.editor.text.toString())
        field<AssistantPromptEditor>(f.service,"promptEditor").editor.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,null)
        assertTrue(field<Boolean>(f.service,"assistantDraftFocused"))
        assertEquals(2,f.editor.selectionStart);assertEquals("独立要求",draft.text.toString())
        invoke(f.service,"act",arrayOf(String::class.java),"literal:Y")
        assertEquals("独立要求Y",draft.text.toString());assertEquals("原X文：",f.editor.text.toString())
    }}
    @Test fun quickTranslationUsesItsSelectedLanguageAndStreamsAtTheOriginalCaret()=fixture {f->
        main {
            f.immediateCompletion="友乎，子安。";f.prefs.put("aiTranslateLanguage","lzh")
            invoke(f.service,"beginDraft",arrayOf(String::class.java),"translate")
            field<me.djyx.modularime.ime.AssistantDraft>(f.service,"assistantDraft").text.append("你好，我的朋友")
            invoke(f.service,"submitDraft")
        }
        waitFor("Quick translation did not reach the host"){f.editor.text.toString()=="原文：友乎，子安。"&&!field<Boolean>(f.service,"workStreaming")}
        assertTrue(f.request.get().getJSONArray("messages").getJSONObject(0).getString("content").contains("文言文"))
        assertEquals(1,f.requests.get())
    }
    @Test fun polishingFromAMiddleCaretPreviewsTheWholeEditorAndReplacesOnlyOnAcceptance()=fixture {f->
        val source="开头需要润色。末尾也要保留。"
        main {
            f.immediateCompletion="开头已经润色，末尾仍然保留。";f.editor.setText(source);f.editor.setSelection(3)
            invoke(f.service,"showAi",arrayOf(String::class.java),"proofread")
            invoke(f.service,"processText",arrayOf(String::class.java),"kind")
        }
        waitFor("Polish preview did not complete"){field<List<Boolean>>(f.service,"workReady").firstOrNull()==true}
        main {
            assertEquals(source,f.editor.text.toString())
            val messages=f.request.get().getJSONArray("messages").toString();assertTrue(messages.contains(source));assertTrue(messages.contains("不令人尴尬"))
            invoke(f.service,"adoptWork",arrayOf(Int::class.javaPrimitiveType!!),0)
            assertEquals("开头已经润色，末尾仍然保留。",f.editor.text.toString())
        }
    }
    @Test fun directPolishStreamsOnlyInsideTheSelectedTextAndPreservesItsNeighbors()=fixture {f->
        main {
            f.prefs.put("aiPolishOutput","host");f.editor.setText("前：旧句：后");f.editor.setSelection(2,4)
            invoke(f.service,"showAi",arrayOf(String::class.java),"proofread")
            invoke(f.service,"processText",arrayOf(String::class.java),"natural")
        }
        waitFor("Direct polish waited for EOF rather than replacing the selected range"){f.editor.text.toString()=="前：周三下午：后"}
        f.release.countDown();waitFor("Selected polish did not finish"){!field<Boolean>(f.service,"workStreaming")}
        main {assertEquals("前：周三下午一起吃炸鸡吧！：后",f.editor.text.toString());assertFalse(f.writer.hasGhost)}
    }
    @Test fun draftEnterAddsANewlineAndOnlyTheTrailingPencilStartsGeneration()=fixture {f->
        main {
            f.immediateCompletion="固定正文";invoke(f.service,"beginDraft",arrayOf(String::class.java),"write")
            val draft=field<me.djyx.modularime.ime.AssistantDraft>(f.service,"assistantDraft");draft.text.append("第一行要求")
            f.root.action("enter");assertEquals("第一行要求\n",draft.text.toString());assertEquals(0,f.requests.get());assertEquals("原文：",f.editor.text.toString())
            invoke(f.service,"pauseDraft",arrayOf(Boolean::class.javaPrimitiveType!!),true);assertFalse(field<Boolean>(f.service,"assistantDraftFocused"))
            views(f.root).single {it.tag=="assistant_prompt_send"}.performClick()
        }
        waitFor("Pencil send did not stream to the saved host"){f.editor.text.toString()=="原文：固定正文"&&!field<Boolean>(f.service,"workStreaming")}
        assertEquals(1,f.requests.get())
    }
    @Test fun manualLanguageChoiceStreamsDirectlyAndLocksAllChoicesWhileThinking()=fixture {f->
        main {
            f.prefs.put("aiTranslateOutput","preview");f.prefs.put("aiTranslateLanguages","[\"ja\",\"en\"]");f.thinkingFirst=true
            f.editor.setText("待翻译的原文");f.editor.setSelection(f.editor.length());invoke(f.service,"showAi",arrayOf(String::class.java),"translate")
            views(f.root).single {it.tag=="ai_option_ja"}.performClick()
        }
        waitFor("Thinking did not appear in the language grid"){views(f.root).filterIsInstance<TextView>().any {it.text.contains("思考中")}}
        main {
            val choices=views(f.root).filter {it.tag?.toString()?.startsWith("ai_option_")==true};assertTrue(choices.isNotEmpty());assertTrue(choices.all {!it.isEnabled})
            choices.last().performClick();assertEquals(1,f.requests.get());assertEquals("ja",AssistantPreferences.defaultLanguage(f.prefs));assertTrue(f.request.get().toString().contains("日语"))
        }
        f.firstTokenRelease.countDown();waitFor("Translation was held for a preview instead of replacing the original"){f.editor.text.toString()=="周三下午"}
        f.release.countDown();waitFor("Direct translation did not complete"){!field<Boolean>(f.service,"workStreaming")}
        main {assertEquals("周三下午一起吃炸鸡吧！",f.editor.text.toString());assertEquals(1,f.requests.get());assertTrue(views(f.root).filter {it.tag?.toString()?.startsWith("ai_option_")==true}.all {it.isEnabled})}
    }
    @Test fun physicalCtrlZAndToolbarRedoShareTheActualNativeEditorHistory()=fixture {f->
        androidx.test.core.app.ActivityScenario.launch(me.djyx.modularime.settings.PhraseEditorActivity::class.java).use {scenario->
            scenario.onActivity {a->
                a.window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                val outer=android.widget.FrameLayout(a);f.editor.showSoftInputOnFocus=false;outer.addView(f.editor,android.widget.FrameLayout.LayoutParams(-1,f.root.dp(60)))
                outer.addView(f.root,android.widget.FrameLayout.LayoutParams(-1,-2,android.view.Gravity.BOTTOM));a.setContentView(outer);f.editor.requestFocus()
                f.prefs.put("toolbar","menu,undo,redo,hide");f.root.featureAvailability={id->invoke(f.service,"featureAvailable",arrayOf(String::class.java),id) as Boolean}
                f.writer.onEditHistoryChanged={f.root.refreshAvailability()};f.root.keyboard(InputMode.EN26)
            }
            instrumentation.waitForIdleSync()
            waitFor("The native editor window did not receive focus"){f.editor.hasWindowFocus()&&f.editor.hasFocus()}
            fun shortcut(redo:Boolean){main {
                val time=SystemClock.uptimeMillis();val meta=KeyEvent.META_CTRL_ON or if(redo)KeyEvent.META_SHIFT_ON else 0
                val down=KeyEvent(time,time,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_Z,0,meta,android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,android.view.InputDevice.SOURCE_KEYBOARD)
                assertTrue(f.service.onKeyDown(KeyEvent.KEYCODE_Z,down));assertTrue(f.service.onKeyUp(KeyEvent.KEYCODE_Z,KeyEvent.changeAction(down,KeyEvent.ACTION_UP)))
            }}
            main {f.writer.commitChecked("增加");assertEquals("原文：增加",f.editor.text.toString());assertFalse(f.writer.editHistoryState.redo)}
            shortcut(false);waitFor("Physical Ctrl+Z did not finish observing its host"){!f.writer.editHistoryState.busy}
            main {assertEquals("Native Ctrl+Z restored an unexpected fixture range","原文：",f.editor.text.toString());assertTrue("Observed native undo did not enable redo",f.writer.editHistoryState.redo)}
            main {val redo=views(f.root).filterIsInstance<KeyView>().single {it.spec.action=="redo"};assertTrue(redo.actionAvailable);redo.performClick()}
            waitFor("Toolbar redo did not share the Ctrl+Z history"){f.editor.text.toString()=="原文：增加"&&!f.writer.editHistoryState.busy}
            main {assertFalse(f.writer.editHistoryState.redo)}
            shortcut(false);waitFor("Second native undo did not enable redo"){f.writer.editHistoryState.redo}
            shortcut(true);waitFor("Physical Ctrl+Shift+Z did not share toolbar history"){f.editor.text.toString()=="原文：增加"&&!f.writer.editHistoryState.busy}
            shortcut(false);waitFor("Final undo did not complete"){f.writer.editHistoryState.redo}
            main {f.root.action("literal:新字");assertFalse(f.writer.editHistoryState.redo);assertFalse(views(f.root).filterIsInstance<KeyView>().single {it.spec.action=="redo"}.actionAvailable)}
        }
    }

    /** Recognizer callback/lifecycle fixture only; no recognition accuracy claim. */
    @Test fun handwritingFirstCandidateSurvivesItsHostAckAndContinuousCharactersDeleteOnce()=fixture {f->main {
        f.prefs.put("aiConsent",false);put(f.service,"mode",InputMode.ZH26)
        f.root.panel("手写","ink");f.root.inkToolbar()
        lateinit var session:me.djyx.modularime.ime.HandwritingSession
        val canvas=InkCanvas(f.context,0xff224488.toInt(),{session.finishCurrent()},false){}
        session=me.djyx.modularime.ime.HandwritingSession(f.writer,canvas){}
        put(f.service,"inkInput",session);put(f.service,"inkCanvas",canvas)
        val initial=f.editor.length()
        session.preview("甲")
        f.service.onUpdateSelection(initial,initial,initial+1,initial+1,initial,initial+1)
        assertEquals("原文：甲",f.editor.text.toString());assertEquals("甲",f.writer.composing)
        assertFalse("A handwriting ACK was rebound as a Rime display",field<Boolean>(f.service,"nativeCommitAcknowledged"))
        session.finishCurrent();session.preview("鱼")
        f.service.onUpdateSelection(initial+1,initial+1,initial+2,initial+2,initial+1,initial+2)
        assertEquals("原文：甲鱼",f.editor.text.toString());assertEquals("鱼",f.writer.composing)
        session.finishCurrent();session.preview("好")
        f.service.onUpdateSelection(initial+2,initial+2,initial+3,initial+3,initial+2,initial+3)
        assertEquals("原文：甲鱼好",f.editor.text.toString())
        repeat(3){index->session.backspace();assertEquals(initial+2-index,f.editor.length())}
    }}
    @Test fun latePreviousHandwritingAckKeepsTheCurrentPreviewAndQuickHandwritingSurface()=fixture {f->main {
        f.prefs.put("aiConsent",false);put(f.service,"mode",InputMode.ZH26)
        val canvas=InkCanvas(f.context,0xff224488.toInt(),{},false){}
        val session=me.djyx.modularime.ime.HandwritingSession(f.writer,canvas){}
        put(f.service,"globalInk",canvas);put(f.service,"inkInput",session)
        val start=f.editor.length()
        session.preview("甲");session.finishCurrent();session.preview("鱼")
        f.service.onUpdateSelection(start,start,start+1,start+1,start,start+1)
        assertSame("A previous-character ACK closed quick handwriting",canvas,field<InkCanvas?>(f.service,"globalInk"))
        assertEquals("原文：甲鱼",f.editor.text.toString());assertEquals("鱼",f.writer.composing)
        f.service.onUpdateSelection(start+1,start+1,start+2,start+2,start+1,start+2)
        assertEquals("原文：甲鱼",f.editor.text.toString());assertEquals("鱼",f.writer.composing)
    }}

    @Test fun boundedHostHandwritingAckKeepsCandidateReplacementClickableWithoutProvingAiOwnership()=fixture {f->main {
        f.partialReadback=true;f.prefs.put("aiConsent",false);put(f.service,"mode",InputMode.ZH26)
        f.root.panel("手写","ink");f.root.inkToolbar()
        val canvas=InkCanvas(f.context,0xff224488.toInt(),{},false){}
        val session=me.djyx.modularime.ime.HandwritingSession(f.writer,canvas){invoke(f.service,"cancelInkRequest")}
        put(f.service,"inkInput",session);put(f.service,"inkCanvas",canvas)
        val start=f.editor.length();val request=field<Long>(f.service,"inkRequest")
        session.preview("甲")
        f.root.candidateOnly(listOf("甲","申")){word->if(request==field<Long>(f.service,"inkRequest"))session.choose(word)}
        assertTrue("The bounded window lost its verified native composition",f.writer.consumeCompositionAck(start+1,start+1,start,start+1))
        assertNull("A native composition ACK granted whole-editor AI replacement",f.writer.textTarget())
        f.service.onUpdateSelection(start,start,start+1,start+1,start,start+1)
        assertEquals("The handwriting callback invalidated its own candidate",request,field<Long>(f.service,"inkRequest"))
        assertEquals("甲",f.writer.composing)
        val second=views(f.root).filterIsInstance<TextView>().single {it.text.toString()=="申"}
        assertTrue(second.performClick())
        assertEquals("The tapped alternative must replace the preview once","原文：申",f.editor.text.toString())
        assertEquals("",f.writer.composing)
        f.service.onUpdateSelection(start+1,start+1,start+1,start+1,-1,-1)
        session.preview("鱼");f.service.onUpdateSelection(start+1,start+1,start+2,start+2,start+1,start+2)
        session.backspace();session.backspace();assertEquals("原文：",f.editor.text.toString())
    }}

    @Test fun partialHostLateAndFinalInkAcksCannotDismissTheNextQuickCharacter()=fixture {f->main {
        f.partialReadback=true;f.prefs.put("aiConsent",false);put(f.service,"mode",InputMode.ZH26)
        val canvas=InkCanvas(f.context,0xff224488.toInt(),{},false){}
        val session=me.djyx.modularime.ime.HandwritingSession(f.writer,canvas){invoke(f.service,"cancelInkRequest")}
        put(f.service,"globalInk",canvas);put(f.service,"inkInput",session)
        val start=f.editor.length();session.preview("甲");session.finishCurrent();session.preview("鱼")
        val request=field<Long>(f.service,"inkRequest")
        f.service.onUpdateSelection(start,start,start+1,start+1,start,start+1)
        f.service.onUpdateSelection(start+1,start+1,start+1,start+1,-1,-1)
        f.service.onUpdateSelection(start+1,start+1,start+2,start+2,start+1,start+2)
        assertEquals(request,field<Long>(f.service,"inkRequest"))
        assertSame(canvas,field<InkCanvas?>(f.service,"globalInk"));assertEquals("鱼",f.writer.composing)
        assertEquals("原文：甲鱼",f.editor.text.toString())
        // A real cursor move still ends ownership; metadata never grants a general bypass.
        f.editor.setSelection(0);f.service.onUpdateSelection(start+2,start+2,0,0,-1,-1)
        assertNull(field<InkCanvas?>(f.service,"globalInk"));assertEquals("",f.writer.composing)
    }}

    /** Synthetic recognizer callbacks, routed unchanged through production service + real editor.
     * This verifies transcription ownership and IPC, not acoustic model accuracy. */
    @Test fun ordinaryTranscriptionSurvivesRealAndDelayedHostAcksWithoutRimeOrAiRewritingIt(){
        for(mode in listOf(InputMode.ZH26,InputMode.ZH9,InputMode.EN26))for(location in listOf("menu","host"))fixture {f->main {
            put(f.service,"mode",mode);f.prefs.put("screenPreeditLocation",location)
            for(key in listOf("aiInputMode","aiProofread","aiInline"))f.prefs.put(key,true)
            val gate=field<SessionGate>(f.service,"gate")
            val first="今天识别原样";val revised="今天识别原样，保留错字和标点。"
            val start=f.editor.selectionEnd
            f.route(WakeTriggers.Route.Transcribe(first),false)
            val firstEnd=f.editor.selectionEnd
            val from=BaseInputConnection.getComposingSpanStart(f.editor.text)
            val firstTo=BaseInputConnection.getComposingSpanEnd(f.editor.text)
            assertEquals(start,from);assertEquals(start+first.length,firstTo)
            val beforeAck=gate.stamp();val version=field<EngineFrame>(f.service,"frame").candidateVersion
            f.service.onUpdateSelection(start,start,firstEnd,firstEnd,from,firstTo)
            assertFalse("A voice ACK weakened strict AI revision invalidation",gate.accepts(beforeAck))
            assertTrue(gate.sameEditor(beforeAck))
            assertEquals("Rime ACK rebinding cleared a voice partial in $mode/$location","原文："+first,f.editor.text.toString())
            assertEquals(first,f.writer.composing);assertEquals(version,field<EngineFrame>(f.service,"frame").candidateVersion)
            f.route(WakeTriggers.Route.Transcribe(first),false)
            assertEquals("Identical recognizer partial rewrote the editor",1,f.composingWrites)
            val middle="今天识别原样，保留错字"
            f.route(WakeTriggers.Route.Transcribe(middle),false)
            val middleEnd=f.editor.selectionEnd
            f.route(WakeTriggers.Route.Transcribe(revised),false)
            val revisedEnd=f.editor.selectionEnd
            // This not-yet-delivered ACK describes the intermediate shorter composition.
            f.service.onUpdateSelection(firstEnd,firstEnd,middleEnd,middleEnd,from,start+middle.length)
            assertEquals("A late partial ACK erased the newer recognizer result","原文："+revised,f.editor.text.toString())
            f.service.onUpdateSelection(middleEnd,middleEnd,revisedEnd,revisedEnd,from,start+revised.length)
            assertEquals(revised,f.writer.composing);assertEquals(3,f.composingWrites);assertEquals(0,f.finishWrites)
            // Exercise both the direct preedit sync and a late local lookup publication.
            invoke(f.service,"syncPreeditLocation")
            val lateLocal=EngineFrame(raw="ni",preedit="你",candidates=listOf(Candidate("你")))
            invoke(f.service,"publishAuxiliaryResult",arrayOf(EngineFrame::class.java,SessionStamp::class.java),lateLocal,gate.stamp())
            assertEquals("A late local lookup took over a recognizer-owned span",revised,f.writer.composing)
            assertEquals("原文："+revised,f.editor.text.toString());assertEquals(version,field<EngineFrame>(f.service,"frame").candidateVersion)
            invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),true)
            invoke(f.service,"showAssociations")
            assertNull(f.request.get());assertNull(field<Any?>(f.service,"aiTask"));assertNull(field<Any?>(f.service,"inlineTask"))
            assertFalse(f.writer.hasGhost);assertTrue(field<List<String>>(f.service,"associationItems").isEmpty())
            f.route(WakeTriggers.Route.Transcribe(revised),true)
            invoke(f.service,"finishVoiceRecognition",arrayOf(VoicePanel::class.java),f.voice)
            invoke(f.service,"finishVoiceRecognition",arrayOf(VoicePanel::class.java),f.voice)
            assertEquals("Final/ended must finish once, without clearing and reinserting the transcript",1,f.finishWrites)
            assertEquals(3,f.composingWrites);assertEquals(0,f.commitWrites)
            assertEquals("原文："+revised,f.editor.text.toString());assertEquals("",f.writer.composing)
            assertEquals(-1,BaseInputConnection.getComposingSpanStart(f.editor.text));assertNull(f.request.get())
        }}
    }

    @Test fun delayedAiCompletionCannotReplaceATranscriptionAfterVoiceTakesOwnership()=fixture {f->
        main {
            f.root.keyboard(InputMode.EN26)
            for(key in listOf("aiInputMode","aiProofread","aiInline"))f.prefs.put(key,true)
            field<CompletionClient>(f.service,"completion").close();put(f.service,"completion",f.client)
            invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),true)
        }
        waitFor("The pre-voice completion request did not reach the local interceptor"){f.request.get()!=null&&f.deliveries.get()>=1}
        val recognized="识别所得，保持原句。"
        main {
            // A real voice panel transition closes the AI surface even before cancellation.
            VoicePanel(f.root,{"auto"},{},{},{})
            f.route(WakeTriggers.Route.Transcribe(recognized),false)
            invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),true)
            invoke(f.service,"showAssociations")
        }
        f.release.countDown()
        waitFor("The delayed completion terminal callback was not delivered"){f.deliveries.get()>=2}
        main {
            assertEquals("原文："+recognized,f.editor.text.toString());assertEquals(recognized,f.writer.composing)
            assertFalse(f.writer.hasGhost);assertNull(field<Any?>(f.service,"aiTask"));assertNull(field<Any?>(f.service,"inlineTask"))
            assertEquals("Voice scheduled an extra AI request",1,f.requests.get())
            f.route(WakeTriggers.Route.Transcribe(recognized),true)
            assertEquals("原文："+recognized,f.editor.text.toString());assertEquals(1,f.finishWrites)
        }
    }

    @Test fun recorderEndWithoutAFinalResultKeepsThePartialAndFinalizesOnlyOnce()=fixture {f->main {
        val partial="录音中断前的原句。"
        f.route(WakeTriggers.Route.Transcribe(partial),false)
        invoke(f.service,"finishVoiceRecognition",arrayOf(VoicePanel::class.java),f.voice)
        invoke(f.service,"finishVoiceRecognition",arrayOf(VoicePanel::class.java),f.voice)
        assertEquals("原文："+partial,f.editor.text.toString());assertEquals("",f.writer.composing)
        assertEquals(1,f.composingWrites);assertEquals(1,f.finishWrites);assertEquals(0,f.commitWrites)
        assertNull(f.request.get())
    }}

    @Test fun emptyFinalWithdrawsOnlyTheOwnedPartialAndFinishesOnce()=fixture {f->main {
        f.route(WakeTriggers.Route.Transcribe("待修订的片段"),false)
        f.route(WakeTriggers.Route.Transcribe(""),true)
        invoke(f.service,"finishVoiceRecognition",arrayOf(VoicePanel::class.java),f.voice)
        assertEquals("原文：",f.editor.text.toString());assertEquals("",f.writer.composing)
        assertEquals(2,f.composingWrites);assertEquals(1,f.finishWrites);assertEquals(0,f.commitWrites)
    }}

    @Test fun heldTranscriptionHasNoPartialHostWritesAndRepeatedReleaseCannotCommitTwice()=fixture {f->main {
        for(key in listOf("aiInputMode","aiProofread","aiInline"))f.prefs.put(key,true)
        val type=ModularImeService::class.java.declaredClasses.single {it.simpleName=="HoldVoice"}
        val constructor=type.declaredConstructors.single {it.parameterTypes.size==9}.apply {isAccessible=true}
        val recognized="长按语音原样，未经自动改写。"
        val run=constructor.newInstance(f.connection,field<SessionGate>(f.service,"gate").stamp(),f.writer.context(160),f.writer.cursorRange(),HoldVoiceOverlay(f.root),WakeTriggers.VoiceSession(emptyList()),recognized,true,true)
        put(f.service,"holdVoice",run)
        invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),true)
        assertEquals("原文：",f.editor.text.toString());assertEquals(0,f.composingWrites);assertEquals(0,f.commitWrites);assertNull(f.request.get())
        invoke(f.service,"finishHoldVoice",arrayOf(type),run)
        invoke(f.service,"finishHoldVoice",arrayOf(type),run)
        invoke(f.service,"handleGestureAction",arrayOf(String::class.java),"hold_voice_end")
        assertEquals("原文："+recognized,f.editor.text.toString());assertEquals(1,f.commitWrites);assertEquals(0,f.composingWrites)
        assertNull(field<Any?>(f.service,"holdVoice"));assertNull(f.request.get())
    }}

    @Test fun localFinalDictationGetsOneModelExpressionPassForMultipleSentencesAndDuplicateDoneCannotDuplicateWords()=fixture {f->
        val raw="今天开心。谢谢你！"
        main {
            f.prefs.put("speechLively",true);f.prefs.put("speechExpressionEngine","llm");f.prefs.put("speechBackend","local")
            f.firstChunk="今天开心。";f.lastChunk="😊谢谢你！🙏"
            field<CompletionClient>(f.service,"speechExpressionClient").close();put(f.service,"speechExpressionClient",f.client)
            f.route(WakeTriggers.Route.Transcribe("今天"),false);f.route(WakeTriggers.Route.Transcribe(raw),false)
            assertEquals(0,f.requests.get());f.route(WakeTriggers.Route.Transcribe(raw),true);f.route(WakeTriggers.Route.Transcribe(raw),true)
            assertEquals("原文：$raw",f.editor.text.toString())
        }
        waitFor("Final local dictation did not dispatch its expression request"){f.requests.get()==1}
        main {assertEquals("原文：$raw",f.editor.text.toString());assertTrue(f.voice.working)}
        f.release.countDown()
        waitFor("The two finalized sentences did not receive their verified expressions"){f.editor.text.toString()=="原文：今天开心。😊谢谢你！🙏"&&!f.voice.working}
        val messages=f.request.get().getJSONArray("messages");val payload=JSONObject(messages.getJSONObject(messages.length()-1).getString("content"))
        assertEquals(raw,payload.getString("input"));assertTrue(messages.getJSONObject(0).getString("content").contains("逐字保留"))
        main {assertEquals(1,f.requests.get());assertEquals("voice",f.root.panel)}
    }
    @Test fun duplicateFinalAfterModelExpressionsCannotReplaceTheDecoratedTextOrStartAnotherRequest()=fixture {f->
        val raw="今天开心。谢谢你！"
        main {
            f.prefs.put("speechLively",true);f.prefs.put("speechExpressionEngine","llm");f.immediateCompletion="今天开心。😊谢谢你！🙏"
            field<CompletionClient>(f.service,"speechExpressionClient").close();put(f.service,"speechExpressionClient",f.client)
            f.route(WakeTriggers.Route.Transcribe(raw),true)
        }
        waitFor("Expressions were not adopted"){f.editor.text.toString()=="原文：今天开心。😊谢谢你！🙏"&&!f.voice.working}
        main {repeat(3){f.route(WakeTriggers.Route.Transcribe(raw),true)};assertEquals("原文：今天开心。😊谢谢你！🙏",f.editor.text.toString());assertEquals(1,f.requests.get())}
    }
    @Test fun malformedExpressionOutputKeepsTheOriginalDictation()=fixture {f->
        val raw="今天开心。谢谢你！"
        main {
            f.prefs.put("speechLively",true);f.prefs.put("speechExpressionEngine","llm");f.immediateCompletion="今天非常开心。😊谢谢你！🙏"
            field<CompletionClient>(f.service,"speechExpressionClient").close();put(f.service,"speechExpressionClient",f.client)
            f.route(WakeTriggers.Route.Transcribe(raw),true)
        }
        waitFor("Changed words were not rejected"){f.requests.get()==1&&!f.voice.working}
        main {assertEquals("原文：$raw",f.editor.text.toString())}
    }
    @Test fun disablingExpressionsCancelsAnInFlightModelAndReturnsTheVoicePanelToIdleImmediately()=fixture {f->
        val raw="今天开心。谢谢你！"
        main {
            f.prefs.put("speechLively",true);f.prefs.put("speechExpressionEngine","llm")
            field<CompletionClient>(f.service,"speechExpressionClient").close();put(f.service,"speechExpressionClient",f.client)
            f.route(WakeTriggers.Route.Transcribe(raw),true)
        }
        waitFor("Expression request was not dispatched"){f.requests.get()==1&&f.voice.working}
        main {
            f.prefs.put("speechLively",false)
            field<android.content.SharedPreferences.OnSharedPreferenceChangeListener>(f.service,"preferenceListener").onSharedPreferenceChanged(f.prefs.raw,"speechLively")
            assertFalse(f.voice.working);assertEquals("原文：$raw",f.editor.text.toString())
        }
        f.release.countDown();SystemClock.sleep(120)
        main {assertEquals("原文：$raw",f.editor.text.toString());assertEquals("voice",f.root.panel)}
    }
    @Test fun nativeExpressionChoiceAndMissingNetworkNeverSilentlyUseTheGenericModel()=fixture {f->main {
        f.prefs.put("speechLively",true);f.prefs.put("speechExpressionEngine","bailian");f.prefs.put("speechBackend","local")
        field<CompletionClient>(f.service,"speechExpressionClient").close();put(f.service,"speechExpressionClient",f.client)
        f.route(WakeTriggers.Route.Transcribe("今天开心。"),true)
        assertEquals(0,f.requests.get());assertEquals("原文：今天开心。",f.editor.text.toString())
        f.prefs.put("speechExpressionEngine","llm");f.prefs.put("aiConsent",false)
        f.route(WakeTriggers.Route.Transcribe("谢谢你！"),true)
        assertEquals(0,f.requests.get());assertEquals("原文：今天开心。谢谢你！",f.editor.text.toString());assertFalse(f.voice.working)
    }}
    @Test fun aStaleCloudBindingFallsBackToLocalWithoutLeavingTheVoiceButtonDisabled()=fixture {f->main {
        f.prefs.put("apiBase","https://another-provider.invalid/v1")
        f.prefs.put("speechBackend","bailian");f.prefs.put("cloudSpeechBinding","stale-fixture-binding")
        val before=f.prefs.text("speechExpressionEngine","llm")
        val ready=invoke(f.service,"voiceReady") as Boolean
        assertEquals("local",f.prefs.text("speechBackend"));assertEquals("",f.prefs.text("cloudSpeechBinding"))
        assertEquals(me.djyx.modularime.settings.ResourcePreparation.speech||me.djyx.modularime.speech.SpeechModel.ready,ready)
        assertEquals(before,f.prefs.text("speechExpressionEngine","llm"));assertEquals(0,f.requests.get())
    }}
    @Test fun passwordAndAnUnapprovedAppUseOnlyLocalReadinessWithoutErasingAValidCloudBinding()=fixture {f->main {
        val aggregate=me.djyx.modularime.settings.ResourcePreparation::class.java.getDeclaredField("speech").apply {isAccessible=true}
        val prior=aggregate.getBoolean(null)
        try {
            // Availability fixture only: no microphone/model output or network is invoked.
            aggregate.setBoolean(null,true)
            val base="https://dashscope.aliyuncs.com/compatible-mode/v1"
            val model=me.djyx.modularime.speech.CloudSpeechProbe.DEFAULT_MODEL
            f.prefs.put("apiBase",base);f.prefs.put("cloudSpeechModel",model)
            val binding=me.djyx.modularime.speech.CloudSpeechProbe.binding(me.djyx.modularime.speech.CloudSpeechProbe.Config(base,f.secret.get("apiKey"),model))
            f.prefs.raw.edit().putString("cloudSpeechBinding",binding).putString("speechBackend","bailian").commit()
            for(password in listOf(true,false)){
                f.inputType=if(password)InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT
                f.prefs.put("aiApps",if(password)f.base.packageName else "")
                assertFalse((invoke(f.service,"privacy") as PrivacyDecision).network)
                assertTrue(invoke(f.service,"voiceReady") as Boolean)
                assertEquals("bailian",f.prefs.text("speechBackend"));assertEquals(binding,f.prefs.text("cloudSpeechBinding"))
                assertEquals(!password,invoke(f.service,"featureAvailable",arrayOf(String::class.java),"voice"))
                assertFalse(field<Boolean>(f.service,"speechUsesCloud"));assertNull(field<Any?>(f.service,"cloudSpeech"));assertEquals(0,f.requests.get())
            }
        }finally {aggregate.setBoolean(null,prior)}
    }}
    @Test fun voicePrefixBuffersThenSendsOnlyTheInstructionAndStreamsBeforeDone()=fixture {f->
        val router=router()
        main {
            f.prefs.put("aiWriteVariants",3);f.prefs.put("aiThinking","low")
            f.route(router.update("小",false,true),false);assertEquals("原文：",f.editor.text.toString())
            f.route(router.update("小蓝，我要约朋友周三下午吃炸鸡，帮我写一段邀请。",false,true),false)
            assertEquals("原文：",f.editor.text.toString());assertNull(f.request.get());assertEquals("voice",f.root.panel)
            assertTrue(views(f.root).filterIsInstance<TextView>().any {it.text.toString().contains("助手已唤醒")})
            f.route(router.update("小蓝，我要约朋友周三下午吃炸鸡，帮我写一段邀请。",true,true),true)
        }
        waitFor("First SSE chunk was not streamed to the host"){f.editor.text.toString()=="原文：周三下午"}
        val request=f.request.get();assertEquals("gpt-5.1",request.getString("model"));assertEquals("high",request.getString("reasoning_effort"));assertEquals(65536,request.getInt("max_completion_tokens"));assertFalse(request.has("max_tokens"))
        val payload=request.getJSONArray("messages").getJSONObject(1).getString("content")
        assertEquals("我要约朋友周三下午吃炸鸡，帮我写一段邀请。",payload)
        val system=request.getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue(system.contains("通用助手"));assertFalse(system.contains("问句也当主题"))
        assertEquals("web_search",request.getJSONArray("tools").getJSONObject(0).getJSONObject("function").getString("name"))
        main {
            assertTrue(f.writer.hasHostGhost);assertEquals("voice",f.root.panel);assertEquals(InputMode.EN26,field<InputMode>(f.service,"mode"));assertTrue(f.voice.working)
            f.root.action("literal:误触");f.root.action("back_panel");assertEquals("原文：周三下午",f.editor.text.toString());assertEquals("voice",f.root.panel)
            assertNull(field<Any?>(f.service,"assistantDraft"));assertNull(field<Any?>(f.service,"aiPanel"));assertTrue(field<me.djyx.modularime.agent.AgentSession>(f.service,"voiceAgent").busy)
            val generation=field<Long>(f.service,"workGeneration")
            f.service.onUpdateSelection(3,3,7,7,3,7)
            assertEquals(generation,field<Long>(f.service,"workGeneration"));assertTrue(field<Boolean>(f.service,"workLive"))
        }
        f.release.countDown()
        waitFor("Final chunk was not finalized"){f.editor.text.toString()=="原文：周三下午一起吃炸鸡吧！"&&!field<Boolean>(f.service,"workLive")}
        main {assertFalse(f.writer.hasGhost);assertEquals("",f.writer.composing);assertEquals("voice",f.root.panel);assertFalse(f.voice.working);assertTrue(views(f.root).filterIsInstance<TextView>().any {it.text.toString()=="开始录音"})}
    }
    @Test fun stopRetainsPartialWritingAndRejectsTheLateFinalChunk()=fixture {f->
        val r=router();main {f.route(r.update("小兰，写一段邀请",true,true),true)}
        waitFor("No first streamed chunk"){f.editor.text.toString()=="原文：周三下午"}
        main {f.stop();assertFalse(f.writer.hasGhost);assertEquals("",f.writer.composing)}
        f.release.countDown();SystemClock.sleep(200)
        main {assertEquals("原文：周三下午",f.editor.text.toString())}
    }
    @Test fun realCaretMovementStopsTheStreamWithoutDeletingOrReplacingExistingText()=fixture {f->
        val r=router();main {f.route(r.update("小蓝，写一段邀请",true,true),true)}
        waitFor("No first streamed chunk"){f.editor.text.toString()=="原文：周三下午"}
        main {
            f.editor.setSelection(1);f.service.onUpdateSelection(7,7,1,1,3,7)
            assertFalse(field<Boolean>(f.service,"workLive"));assertFalse(f.writer.hasGhost);assertEquals(1,f.editor.selectionStart)
        }
        f.release.countDown();SystemClock.sleep(200)
        main {assertEquals("原文：周三下午",f.editor.text.toString());assertEquals(1,f.editor.selectionStart)}
    }
    @Test fun revokedConsentStopsTheStreamAndRetainsAlreadyWrittenText()=fixture {f->
        val r=router();main {f.route(r.update("小蓝，写一段邀请",true,true),true)}
        waitFor("No first streamed chunk"){f.editor.text.toString()=="原文：周三下午"}
        main {f.prefs.put("aiConsent",false)};f.release.countDown()
        waitFor("Revoking consent did not stop active writing"){!field<Boolean>(f.service,"workLive")}
        main {assertEquals("原文：周三下午",f.editor.text.toString());assertFalse(f.writer.hasGhost)}
    }
    @Test fun emptyWakeStaysIdleAndOrdinaryOrDisabledSpeechStillTranscribes()=fixture {f->
        val r=router();main {
            f.route(r.update("小蓝",true,true),true);assertEquals("小蓝",f.pending?.word);assertFalse(f.voice.recording)
            assertEquals("原文：",f.editor.text.toString());assertNull(f.request.get())
            assertTrue(views(f.root).filterIsInstance<TextView>().any {it.text.toString()=="继续说要求"})
            f.route(router().update("今天测试语音输入",true,true),true);assertEquals("原文：今天测试语音输入",f.editor.text.toString())
            f.route(router().update("小蓝，不启用助手",true,false),true);assertEquals("原文：今天测试语音输入小蓝，不启用助手",f.editor.text.toString());assertNull(f.request.get())
        }
    }
    @Test fun textPanelOpensTheDraftAndVoiceStaysLocalUntilExplicitGeneration()=fixture {f->
        main {
            invoke(f.service,"invokeWake",arrayOf(String::class.java,String::class.java),"panel","")
            assertEquals("assistant",f.root.panel);assertNull(field<Any?>(f.service,"assistantDraft"));assertNull(f.request.get())
            invoke(f.service,"invokeWake",arrayOf(String::class.java,String::class.java),"write","")
            assertNotNull(field<Any?>(f.service,"assistantDraft"));assertEquals(InputMode.EN26,field<InputMode>(f.service,"mode"))
            assertEquals("原文：",f.editor.text.toString())
            f.route(WakeTriggers.Route.Transcribe("帮我写一段周三吃炸鸡的邀请"),true)
            assertEquals("原文：",f.editor.text.toString());assertNull(f.request.get())
            assertEquals("帮我写一段周三吃炸鸡的邀请",field<me.djyx.modularime.ime.AssistantDraft>(f.service,"assistantDraft").text.toString())
            invoke(f.service,"submitDraft")
        }
        waitFor("Explicitly submitted text draft did not generate"){f.request.get()!=null&&field<List<String>>(f.service,"workResults").firstOrNull()=="周三下午"}
        waitFor("First real draft chunk was not written before EOF"){f.editor.text.toString()=="原文：周三下午"}
        main {assertTrue(field<Boolean>(f.service,"workLive"))}
        val payload=JSONObject(f.request.get().getJSONArray("messages").getJSONObject(1).getString("content"))
        assertEquals("帮我写一段周三吃炸鸡的邀请",payload.getString("input"));assertEquals("low",f.request.get().getString("reasoning_effort"));assertEquals(40960,f.request.get().getInt("max_completion_tokens"));f.release.countDown()
        waitFor("Draft writing was not finalized"){f.editor.text.toString()=="原文：周三下午一起吃炸鸡吧！"&&!field<Boolean>(f.service,"workLive")}
    }
    @Test fun disabledNetworkAndPasswordGateCannotDispatchAWakeRequest()=fixture {f->
        main {
            f.prefs.put("aiConsent",false)
            invoke(f.service,"startVoiceWriting",arrayOf(String::class.java),"写一段邀请")
            assertEquals("ai_consent",f.root.panel);assertNull(f.request.get());assertEquals("原文：",f.editor.text.toString())
            f.prefs.put("aiConsent",true);f.inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            invoke(f.service,"startVoiceWriting",arrayOf(String::class.java),"写一段邀请")
            assertNull(f.request.get());assertEquals("原文：",f.editor.text.toString())
        }
    }
    @Test fun automaticCompletionIncludesEditorTextOnBothSidesAndTheBoundedFieldOverview()=fixture {f->
        val before="风电技术讨论："+"前文".repeat(90)
        val after="；请沿用会议文档中的技术术语。"
        main {
            f.editor.setText(before+after);f.editor.setSelection(before.length)
            f.immediateCompletion="建议周五复核";f.prefs.put("aiInputMode",true);f.prefs.put("aiDelay",200)
            put(f.service,"completion",f.client);f.root.keyboard(InputMode.EN26)
            invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)
        }
        waitFor("Contextual completion was not dispatched"){f.request.get()!=null&&field<Boolean>(f.service,"aiGhostShown")}
        val messages=f.request.get().getJSONArray("messages")
        val payload=JSONObject(messages.getJSONObject(messages.length()-1).getString("content"))
        assertEquals(before,payload.getString("context"));assertEquals(after,payload.getString("afterContext"))
        assertEquals(before+after,payload.getString("documentContext"))
    }
    @Test fun sameLengthRightSideEditDuringGenerationRejectsTheCompletionBeforeAnyPreviewWrite()=fixture {f->
        main {
            f.editor.setText("前文：旧后文");f.editor.setSelection(3)
            f.prefs.put("aiInputMode",true);f.prefs.put("aiDelay",200);put(f.service,"completion",f.client)
            f.root.keyboard(InputMode.EN26);invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)
        }
        waitFor("Contextual request was not dispatched"){f.requests.get()==1}
        main {f.editor.text.replace(3,6,"新后文");f.editor.setSelection(3)}
        f.release.countDown()
        waitFor("A stale right-side result was retained"){field<CompletionClient.Query?>(f.service,"aiQuery")==null}
        main {assertEquals("前文：新后文",f.editor.text.toString());assertFalse(f.writer.hasGhost);assertEquals(0,f.composingWrites);assertEquals(0,f.commitWrites)}
    }
    @Test fun completionAtAMiddleCaretPreservesAnExistingSuffixExactlyOnceOnAcceptance()=fixture {f->
        main {
            f.editor.setText("今天。");f.editor.setSelection(2);f.immediateCompletion="天气很好。"
            f.prefs.put("aiInputMode",true);f.prefs.put("aiDelay",200);put(f.service,"completion",f.client)
            f.root.keyboard(InputMode.EN26);invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)
        }
        waitFor("Middle-caret preview was not shown"){field<Boolean>(f.service,"aiGhostShown")}
        main {assertEquals("今天天气很好。",f.editor.text.toString());assertEquals("天气很好",field<String>(f.service,"aiText"));f.root.action("enter")}
        waitFor("Middle-caret completion was not accepted"){!f.writer.hasGhost}
        main {assertEquals("今天天气很好。",f.editor.text.toString())}
    }
    @Test fun aiInputDefaultsToHostComposition()=fixture {f->
        main {
            assertFalse(f.prefs.raw.contains("aiPreviewMode"));f.prefs.put("aiInputMode",true);f.prefs.put("aiDelay",200)
            put(f.service,"completion",f.client);f.root.keyboard(InputMode.EN26)
            invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)
        }
        f.release.countDown()
        waitFor("Default AI input did not use the host composition"){field<Boolean>(f.service,"aiReady")&&f.editor.text.toString()=="原文：周三下午一起吃炸鸡吧！"&&f.writer.hasHostGhost}
        main {assertEquals("原文：周三下午一起吃炸鸡吧！",f.editor.text.toString());assertTrue(f.writer.hasHostGhost)}
    }
    @Test fun automaticCompletionRunsOnceForTheSameAnchorAndKeepsMetadataFreeHostAcks()=fixture {f->
        main {
            f.immediateCompletion="，一起散步吧。";f.prefs.put("aiInputMode",true);f.prefs.put("aiDelay",200)
            put(f.service,"completion",f.client);f.root.keyboard(InputMode.EN26)
            invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)
        }
        waitFor("Automatic host completion did not finish"){field<Boolean>(f.service,"aiGhostShown")&&f.writer.hasHostGhost}
        val original=main {f.editor.text.toString()}
        main {
            val query=field<CompletionClient.Query>(f.service,"aiQuery");val end=f.editor.selectionEnd
            repeat(12){
                f.service.onUpdateSelection(0,0,end,end,-1,-1)
                invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)
            }
            assertTrue(field<SessionGate>(f.service,"gate").accepts(query.stamp))
            assertTrue(f.writer.hasHostGhost);assertEquals(original,f.editor.text.toString())
        }
        SystemClock.sleep(700)
        main {assertEquals(1,f.requests.get());assertEquals(1,f.composingWrites);assertEquals(original,f.editor.text.toString())}
    }
    @Test fun rapidAiRevisionsDoNotReadTheHostBeforeDebounceAndRequestOnlyTheLatestRevision()=fixture {f->
        val latest=main {
            f.immediateCompletion="，一起散步吧。";f.prefs.put("aiInputMode",true);f.prefs.put("aiInline",false);f.prefs.put("aiDelay",500)
            put(f.service,"completion",f.client);f.root.keyboard(InputMode.EN26);f.hostReads.set(0)
            val gate=field<SessionGate>(f.service,"gate")
            repeat(100){gate.edit();invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)}
            assertEquals("Rapid scheduling synchronously read editor context or selection",0,f.hostReads.get())
            assertEquals("A request escaped the typing debounce",0,f.requests.get())
            gate.stamp()
        }
        waitFor("The final paused revision did not produce its single completion"){f.requests.get()==1&&field<Boolean>(f.service,"aiGhostShown")&&f.writer.hasHostGhost}
        main {
            assertEquals(latest,field<CompletionClient.Query>(f.service,"aiQuery").stamp);assertTrue(f.hostReads.get()>0)
            repeat(100){invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)}
        }
        SystemClock.sleep(600)
        main {assertEquals("An unaccepted ghost started another request",1,f.requests.get());assertTrue(f.writer.hasHostGhost)}
    }
    @Test fun repeatedSchedulesCannotRestartAnAutomaticCompletionAlreadyInFlight()=fixture {f->
        main {
            f.prefs.put("aiInputMode",true);f.prefs.put("aiDelay",200);put(f.service,"completion",f.client)
            f.root.keyboard(InputMode.EN26)
            invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)
        }
        waitFor("Initial automatic request was not dispatched"){f.requests.get()==1}
        main {repeat(12){invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)}}
        SystemClock.sleep(700)
        main {assertEquals(1,f.requests.get());assertFalse(f.writer.hasGhost)}
        f.release.countDown()
        waitFor("The original automatic request was lost"){field<Boolean>(f.service,"aiGhostShown")}
    }
    @Test fun aForeignChangeOutsideTheNetworkContextStillInvalidatesHostCompletion()=fixture {f->
        main {
            f.editor.setText("前".repeat(180)+"原文：");f.editor.setSelection(f.editor.length())
            f.immediateCompletion="，一起散步吧。";f.prefs.put("aiInputMode",true);f.prefs.put("aiDelay",200)
            put(f.service,"completion",f.client);f.root.keyboard(InputMode.EN26);invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)
        }
        waitFor("Automatic completion did not finish"){field<Boolean>(f.service,"aiGhostShown")&&f.writer.hasHostGhost}
        main {
            val query=field<CompletionClient.Query>(f.service,"aiQuery");val end=f.editor.selectionEnd
            f.editor.text.replace(0,1,"改");f.editor.setSelection(end)
            f.service.onUpdateSelection(0,0,end,end,-1,-1)
            assertFalse(field<SessionGate>(f.service,"gate").accepts(query.stamp))
            assertFalse(f.writer.hasGhost);assertEquals("改"+"前".repeat(179)+"原文：",f.editor.text.toString())
        }
    }
    @Test fun explicitRefreshRealInputAndCursorMovementCanRequestANewCompletion()=fixture {f->
        main {
            f.immediateCompletion="，一起散步吧。";f.prefs.put("aiInputMode",true);f.prefs.put("aiDelay",200)
            put(f.service,"completion",f.client);f.root.keyboard(InputMode.EN26)
            invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)
        }
        waitFor("Initial completion did not finish"){f.requests.get()==1&&field<Boolean>(f.service,"aiGhostShown")}
        main {f.root.action("ai_refresh")}
        waitFor("Explicit refresh was incorrectly deduplicated"){f.requests.get()==2&&field<Boolean>(f.service,"aiGhostShown")}
        main {f.root.action("literal:新")}
        waitFor("Real input did not request the new anchor"){f.requests.get()==3&&field<Boolean>(f.service,"aiGhostShown")}
        main {
            val previous=f.editor.selectionEnd;f.editor.setSelection(1)
            f.service.onUpdateSelection(previous,previous,1,1,-1,-1)
        }
        waitFor("A real cursor move did not request its different prefix"){f.requests.get()==4&&field<Boolean>(f.service,"aiGhostShown")}
    }
    @Test fun ordinaryInputDuringPendingHostInsertionIsReplayedOnceAfterSafeCancellation()=fixture {f->
        main {
            val connection=AsyncCompletionConnection(f.connection);f.asynchronousConnection=connection
            connection.selectionChanged={a,b,c,d,e,g->f.service.onUpdateSelection(a,b,c,d,e,g)}
            connection.afterComposition={connection.afterComposition=null;f.root.action("x")}
            f.immediateCompletion="，一起散步吧。";f.prefs.put("aiInputMode",true);f.prefs.put("aiDelay",200);f.prefs.put("englishWordMode",false)
            f.root.keyboard(InputMode.EN26);put(f.service,"completion",f.client)
            invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)
        }
        waitFor("Pending input was lost or recursively regenerated"){f.requests.get()==2&&f.writer.hasHostGhost&&!f.writer.hasPendingCompletion}
        main {assertEquals("原文：x，一起散步吧。",f.editor.text.toString());assertTrue(field<Boolean>(f.service,"aiGhostShown"))}
    }
    @Test fun explicitRefreshDuringPendingHostInsertionWaitsForTheOwnedRangeToBeRemoved()=fixture {f->
        main {
            val connection=AsyncCompletionConnection(f.connection);f.asynchronousConnection=connection
            connection.selectionChanged={a,b,c,d,e,g->f.service.onUpdateSelection(a,b,c,d,e,g)}
            connection.afterComposition={connection.afterComposition=null;f.root.action("ai_refresh")}
            f.immediateCompletion="，一起散步吧。";f.prefs.put("aiInputMode",true);f.prefs.put("aiDelay",200)
            f.root.keyboard(InputMode.EN26);put(f.service,"completion",f.client)
            invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)
        }
        waitFor("Explicit pending refresh was lost or appended twice"){f.requests.get()==2&&f.writer.hasHostGhost&&!f.writer.hasPendingCompletion}
        main {assertEquals("原文：，一起散步吧。",f.editor.text.toString())}
    }
    @Test fun explicitIndependentGhostRemainsAnOptionAndDoesNotWriteTheHost()=fixture {f->
        main {
            f.prefs.put("aiPreviewMode","visual");f.prefs.put("aiInputMode",true);f.prefs.put("aiDelay",200)
            put(f.service,"completion",f.client);f.root.keyboard(InputMode.EN26)
            invoke(f.service,"scheduleAi",arrayOf(Boolean::class.javaPrimitiveType!!),false)
        }
        f.release.countDown()
        waitFor("Independent completion did not finish"){field<Boolean>(f.service,"aiReady")&&field<String>(f.service,"aiText")=="周三下午一起吃炸鸡吧！"}
        main {assertEquals("原文：",f.editor.text.toString());assertEquals("visual",f.prefs.text("aiPreviewMode"));assertTrue(f.writer.hasGhost);assertFalse(f.writer.hasHostGhost)}
    }
    /** Explicit opt-in, one synthetic instruction; use the existing encrypted key, never persist output. */
    @Test fun configuredFlashCanWriteDirectlyWithoutOpeningAnAiPanel(){
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("voiceDirectProvider")=="true")
        val base=instrumentation.targetContext
        val key=SecretStore(base).get("apiKey");assertTrue("Private provider credential missing",key.isNotBlank())
        fixture {f->
            main {
                field<List<CompletionClient>>(f.service,"workClients").forEach {it.close()}
                put(f.service,"workClients",listOf(CompletionClient()))
                f.secret.put("apiKey",key);f.prefs.put("apiBase",AppPrefs(base).text("apiBase"));f.prefs.put("model",AppPrefs(base).text("model"));f.prefs.put("aiReasoningFormat","auto")
                put(f.service,"mode",InputMode.ZH26)
                f.route(router().update("小蓝，帮我写一句简短邀请朋友周三下午出来吃炸鸡的话，只写一句中文邀请。",true,true),true)
                assertEquals("voice",f.root.panel);assertNull(field<Any?>(f.service,"aiPanel"));assertNull(field<Any?>(f.service,"assistantDraft"))
            }
            waitFor("Provider did not finish direct writing",175000){
                !field<Boolean>(f.service,"workLive")&&field<List<String>>(f.service,"workResults").firstOrNull()?.isNotBlank()==true
            }
            main {
                val output=f.editor.text.toString().removePrefix("原文：")
                assertTrue(output.isNotBlank());assertFalse(output.contains("小蓝"));assertFalse(output.contains("帮我写一句"))
                assertEquals("voice",f.root.panel);assertFalse(f.writer.hasGhost)
                instrumentation.sendStatus(2,android.os.Bundle().apply {putString("stream","Synthetic voice-direct provider finalized: chars=${output.codePointCount(0,output.length)}; no AI panel\n")})
            }
        }
    }
}

package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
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
import me.djyx.modularime.engine.*
import me.djyx.modularime.handwriting.InkProvider
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ime.ModularImeService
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
        val connection=editor.onCreateInputConnection(EditorInfo())!!
        var inputType=InputType.TYPE_CLASS_TEXT
        val service=object:ModularImeService(){
            override fun getCurrentInputConnection()=connection
            override fun getCurrentInputEditorInfo()=EditorInfo().apply {inputType=this@Fixture.inputType;packageName=base.packageName}
        }
        val prefs=AppPrefs(context);val feedback=Feedback(context,prefs);val engine=RimeEngine(context)
        val local=LocalStore(context);val associations=AssociationEngine(base);val secret=SecretStore(context)
        val writer=CommitController {field<me.djyx.modularime.ime.AssistantDraft?>(service,"assistantDraft")?.connection?:connection}
        val root=KeyboardRoot(context,prefs,feedback){invoke(service,"act",arrayOf(String::class.java),it)}
        val request=AtomicReference<JSONObject>();val release=CountDownLatch(1);val pipe=Pipe(16384)
        private val http=OkHttpClient.Builder().addInterceptor {chain->
            val buffer=Buffer();chain.request().body!!.writeTo(buffer);request.set(JSONObject(buffer.readUtf8()))
            Thread {
                runCatching {pipe.sink.buffer().use {sink->
                    fun emit(text:String){sink.writeUtf8("data: "+JSONObject().put("choices",org.json.JSONArray().put(JSONObject().put("delta",JSONObject().put("content",text)))).toString()+"\n\n");sink.flush()}
                    emit("周三下午")
                    check(release.await(20,TimeUnit.SECONDS))
                    emit("一起吃炸鸡吧！")
                    sink.writeUtf8("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n");sink.flush()
                }}
            }.apply {isDaemon=true;start()}
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(object:ResponseBody(){val source=pipe.source.buffer();override fun contentType()="text/event-stream".toMediaType();override fun contentLength()=-1L;override fun source()=source}).build()
        }.build()
        val client=CompletionClient(http,{Handler(Looper.getMainLooper()).post(it)},{SystemClock.uptimeMillis()})
        val voice=VoicePanel(root,{"auto"},{},{},{})
        var pending:WakeTriggers.Rule?=null
        init {
            ContextWrapper::class.java.getDeclaredMethod("attachBaseContext",Context::class.java).apply {isAccessible=true}.invoke(service,context)
            check(prefs.raw.edit().putBoolean("animations",false).putBoolean("haptic",false).putBoolean("sound",false).putBoolean("learning",false)
                .putBoolean("aiConsent",true).putString("aiApps",base.packageName).putBoolean("aiWake",true).putString("apiBase","https://fixture.invalid/v1").putString("model","vendor/fixture-model:fast").commit())
            secret.put("apiKey","test-fixture-only")
            put(service,"prefs",prefs);put(service,"feedback",feedback);put(service,"engine",engine);put(service,"local",local);put(service,"associationEngine",associations)
            put(service,"aiWords",AiWordMemory(context));put(service,"secrets",secret);put(service,"speech",OfflineSpeech(context));put(service,"writer",writer);put(service,"root",root)
            put(service,"mode",InputMode.EN26);put(service,"active",true);put(service,"viewVisible",true)
            put(service,"workClients",listOf(client,CompletionClient(),CompletionClient()))
            field<SessionGate>(service,"gate").newSession()
        }
        fun route(value:WakeTriggers.Route,done:Boolean){
            val onPending:(WakeTriggers.Rule?)->Unit={pending=it}
            invoke(service,"consumeVoiceRoute",arrayOf(WakeTriggers.Route::class.java,Boolean::class.javaPrimitiveType!!,VoicePanel::class.java,kotlin.jvm.functions.Function1::class.java),value,done,voice,onPending)
        }
        fun stop(){invoke(service,"act",arrayOf(String::class.java),"ai_stop")}
        fun close(){
            release.countDown();invoke(service,"cancelAsync",arrayOf(Boolean::class.javaPrimitiveType!!),false);field<Handler>(service,"main").removeCallbacksAndMessages(null)
            field<AuxiliaryLookup>(service,"auxiliary").close();associations.close();local.close();engine.close()
            field<OfflineSpeech>(service,"speech").dispose();field<InkProvider>(service,"ink").close()
            field<CompletionClient>(service,"completion").close();field<CompletionClient>(service,"inlineCompletion").close()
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
        val request=f.request.get();assertEquals("vendor/fixture-model:fast",request.getString("model"));assertEquals("high",request.getString("reasoning_effort"));assertEquals(8192,request.getInt("max_tokens"))
        val payload=JSONObject(request.getJSONArray("messages").getJSONObject(1).getString("content"))
        assertEquals("我要约朋友周三下午吃炸鸡，帮我写一段邀请。",payload.getString("input"))
        main {
            assertTrue(f.writer.hasHostGhost);assertEquals("",f.root.panel);assertEquals(InputMode.EN26,field<InputMode>(f.service,"mode"))
            assertNull(field<Any?>(f.service,"assistantDraft"));assertNull(field<Any?>(f.service,"aiPanel"));assertEquals(1,field<List<String>>(f.service,"workResults").size)
            val generation=field<Long>(f.service,"workGeneration")
            f.service.onUpdateSelection(3,3,7,7,3,7)
            assertEquals(generation,field<Long>(f.service,"workGeneration"));assertTrue(field<Boolean>(f.service,"workLive"))
        }
        f.release.countDown()
        waitFor("Final chunk was not finalized"){f.editor.text.toString()=="原文：周三下午一起吃炸鸡吧！"&&!field<Boolean>(f.service,"workLive")}
        main {assertFalse(f.writer.hasGhost);assertEquals("",f.writer.composing)}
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
    @Test fun textPanelAndWritingKeepTheirPreviousActionsAndVoiceOnlyFillsTheDraft()=fixture {f->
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
        main {assertEquals("原文：",f.editor.text.toString());assertFalse(field<Boolean>(f.service,"workLive"))}
        val payload=JSONObject(f.request.get().getJSONArray("messages").getJSONObject(1).getString("content"))
        assertEquals("帮我写一段周三吃炸鸡的邀请",payload.getString("input"));assertEquals("low",f.request.get().getString("reasoning_effort"));assertEquals(1800,f.request.get().getInt("max_tokens"));f.release.countDown()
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
                f.secret.put("apiKey",key);f.prefs.put("apiBase",AppPrefs(base).text("apiBase"));f.prefs.put("model",AppPrefs(base).text("model"))
                put(f.service,"mode",InputMode.ZH26)
                f.route(router().update("小蓝，帮我写一句简短邀请朋友周三下午出来吃炸鸡的话，只写一句中文邀请。",true,true),true)
                assertEquals("",f.root.panel);assertNull(field<Any?>(f.service,"aiPanel"));assertNull(field<Any?>(f.service,"assistantDraft"))
            }
            waitFor("Provider did not finish direct writing",175000){
                !field<Boolean>(f.service,"workLive")&&field<List<String>>(f.service,"workResults").firstOrNull()?.isNotBlank()==true
            }
            main {
                val output=f.editor.text.toString().removePrefix("原文：")
                assertTrue(output.isNotBlank());assertFalse(output.contains("小蓝"));assertFalse(output.contains("帮我写一句"))
                assertEquals("",f.root.panel);assertFalse(f.writer.hasGhost)
                instrumentation.sendStatus(2,android.os.Bundle().apply {putString("stream","Synthetic voice-direct provider finalized: chars=${output.codePointCount(0,output.length)}; no AI panel\n")})
            }
        }
    }
}

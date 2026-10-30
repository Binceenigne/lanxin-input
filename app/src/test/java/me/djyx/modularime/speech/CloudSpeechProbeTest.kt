package me.djyx.modularime.speech

import okhttp3.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class CloudSpeechProbeTest {
    private lateinit var server:MockWebServer
    private val clients=mutableListOf<QwenRealtimeClient>()
    private val config=CloudSpeechProbe.Config("https://dashscope.aliyuncs.com/compatible-mode/v1","local-ws-fixture")
    private val socket=AtomicReference<WebSocket>()
    private val sent=LinkedBlockingQueue<JSONObject>()
    private var autoUpdated=true;private var autoFinished=true
    private var sessionModel:String?=config.model
    @Before fun setup(){
        server=MockWebServer();server.start()
        server.enqueue(MockResponse().withWebSocketUpgrade(object:WebSocketListener(){
            override fun onOpen(webSocket:WebSocket,response:Response){socket.set(webSocket);send("session.created",JSONObject().put("session",JSONObject().apply {sessionModel?.let {put("model",it)}}))}
            override fun onMessage(webSocket:WebSocket,text:String){
                val message=JSONObject(text);sent.put(message)
                when(message.optString("type")){
                    "session.update"->if(autoUpdated)send("session.updated")
                    "session.finish"->if(autoFinished)send("session.finished")
                }
            }
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String){webSocket.close(code,reason)}
        }))
    }
    @After fun cleanup(){clients.forEach {it.close()};server.shutdown()}
    private fun send(type:String,extra:JSONObject=JSONObject()){
        extra.put("type",type);assertTrue(socket.get().send(extra.toString()))
    }
    private fun client(ready:Long=3000,finish:Long=3000,dispatch:((()->Unit)->Unit)={it()}):QwenRealtimeClient {
        val transport=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .addInterceptor {chain->chain.proceed(chain.request().newBuilder().url(server.url(chain.request().url.encodedPath+"?"+chain.request().url.encodedQuery)).build())}.build()
        return QwenRealtimeClient(transport,dispatch,ready,finish).also {clients+=it}
    }
    private class Recorder {
        val events=Collections.synchronizedList(mutableListOf<QwenRealtimeClient.Event>())
        val ready=CountDownLatch(1);val end=CountDownLatch(1)
        fun emit(event:QwenRealtimeClient.Event){events+=event;when(event){QwenRealtimeClient.Event.Ready->ready.countDown();QwenRealtimeClient.Event.Ended,is QwenRealtimeClient.Event.Error->end.countDown();else->Unit}}
        fun awaitReady(){assertTrue(ready.await(3,TimeUnit.SECONDS))}
        fun awaitEnd(){assertTrue(end.await(3,TimeUnit.SECONDS))}
    }
    @Test fun endpointNeverSendsAKeyToAnotherProviderOrAnAliyunLookalike(){
        for(base in listOf("https://api.volcengine.com/v1","https://dashscope.aliyuncs.com.evil.invalid/v1","http://dashscope.aliyuncs.com","https://user:pass@dashscope.aliyuncs.com","https://dashscope.aliyuncs.com:444/v1","https://dashscope.aliyuncs.com/v1?key=fixture")){
            assertFalse(CloudSpeechProbe.isSupportedBase(base));assertTrue(runCatching {CloudSpeechProbe.binding(config.copy(baseUrl=base))}.isFailure)
        }
        val workspace=config.copy(baseUrl="https://workspace-123.cn-beijing.maas.aliyuncs.com/compatible-mode/v1")
        assertEquals("workspace-123.cn-beijing.maas.aliyuncs.com",CloudSpeechProbe.endpoint(workspace).host)
        assertEquals("/api-ws/v1/realtime",CloudSpeechProbe.endpoint(workspace).encodedPath)
        assertNotEquals(CloudSpeechProbe.binding(config),CloudSpeechProbe.binding(config.copy(key="another-fixture")))
        assertTrue(runCatching {CloudSpeechProbe.validateModel("qwen3.6-flash")}.isFailure)
    }
    @Test fun microphoneBytesAreRefusedUntilSessionUpdated(){
        autoUpdated=false;val events=Recorder();val engine=client();engine.start(config,event=events::emit)
        val update=sent.poll(3,TimeUnit.SECONDS)!!
        assertEquals("session.update",update.getString("type"));assertEquals("pcm",update.getJSONObject("session").getString("input_audio_format"))
        assertFalse(engine.appendPcm(ByteArray(3200)));assertTrue(events.events.none {it==QwenRealtimeClient.Event.Ready})
        send("session.updated");events.awaitReady();assertTrue(engine.appendPcm(ByteArray(3200)))
        assertEquals("input_audio_buffer.append",sent.poll(3,TimeUnit.SECONDS)!!.getString("type"))
        engine.finish();events.awaitEnd()
    }
    @Test fun probeOnlyConfiguresAndFinishesWithoutSendingAnyAudio(){
        val probe=CloudSpeechProbe(client());val result=AtomicReference<CloudSpeechProbe.Result>();val done=CountDownLatch(1)
        probe.probe(config){result.set(it);done.countDown()}
        assertTrue(done.await(3,TimeUnit.SECONDS));assertTrue(result.get().success)
        assertEquals(listOf("session.update","session.finish"),List(2){sent.poll(3,TimeUnit.SECONDS)!!.getString("type")})
        assertTrue(sent.isEmpty())
        val request=server.takeRequest(1,TimeUnit.SECONDS)!!
        assertEquals("/api-ws/v1/realtime?model=qwen3-asr-flash-realtime",request.path)
    }
    @Test fun partialRevisionsAndFinalEmotionsBelongToTheirRealItemUntilSessionEnds(){
        val events=Recorder();val engine=client();engine.start(config,event=events::emit);events.awaitReady()
        send("conversation.item.input_audio_transcription.text",JSONObject().put("item_id","one").put("text","今").put("stash","天"))
        send("conversation.item.input_audio_transcription.text",JSONObject().put("item_id","one").put("text","今天").put("stash","晴"))
        send("conversation.item.input_audio_transcription.completed",JSONObject().put("item_id","one").put("transcript","今天晴。").put("emotion","happy"))
        send("conversation.item.input_audio_transcription.completed",JSONObject().put("item_id","one").put("transcript","今天晴。").put("emotion","happy"))
        send("conversation.item.input_audio_transcription.text",JSONObject().put("item_id","two").put("text","").put("stash","明天"))
        send("conversation.item.input_audio_transcription.completed",JSONObject().put("item_id","two").put("transcript","明天也晴。").put("emotion","neutral"))
        engine.finish();events.awaitEnd()
        val revisions=events.events.filterIsInstance<QwenRealtimeClient.Event.Transcript>()
        assertTrue(revisions.dropLast(1).all {!it.done});assertEquals("今天晴。明天也晴。",revisions.last().text)
        assertEquals(listOf("one","two"),revisions.last().segments.map {it.id});assertEquals(listOf("happy","neutral"),revisions.last().segments.map {it.emotion})
        assertTrue(revisions.last().done)
    }
    @Test fun aReadySessionSurvivesTheInitialHandshakeDeadline(){
        val events=Recorder();val engine=client(ready=300);engine.start(config,event=events::emit);events.awaitReady()
        Thread.sleep(450);assertTrue(events.events.none {it is QwenRealtimeClient.Event.Error});assertTrue(engine.appendPcm(ByteArray(320)))
        engine.finish();events.awaitEnd()
    }
    @Test fun successfulFinishCannotPublishALateTimeout(){
        val events=Recorder();val engine=client(finish=100);engine.start(config,event=events::emit);events.awaitReady();engine.finish();events.awaitEnd()
        Thread.sleep(180);assertTrue(events.events.none {it is QwenRealtimeClient.Event.Error})
    }
    @Test fun incompleteFinalAndMissingFinishConfirmationProduceHonestErrors(){
        autoFinished=false;val events=Recorder();val engine=client(finish=100);engine.start(config,event=events::emit);events.awaitReady()
        send("conversation.item.input_audio_transcription.text",JSONObject().put("item_id","one").put("text","").put("stash","未完成"))
        engine.finish();send("session.finished");events.awaitEnd()
        assertTrue(events.events.any {it is QwenRealtimeClient.Event.Error})
        assertFalse(events.events.any {it is QwenRealtimeClient.Event.Transcript&&it.done})
    }
    @Test fun cancellationSuppressesCallbacksAlreadyQueuedForTheUi(){
        val queued=ConcurrentLinkedQueue<()->Unit>();val pending=CountDownLatch(1);val events=Recorder()
        val engine=client(dispatch={queued.add(it);pending.countDown()});engine.start(config,event=events::emit)
        assertTrue(pending.await(3,TimeUnit.SECONDS));engine.cancel();while(true)(queued.poll()?:break).invoke()
        assertTrue(events.events.isEmpty())
    }
    @Test fun missingModelConfirmationCannotMakeTheCloudBackendReady(){
        sessionModel=null;val events=Recorder();val engine=client();engine.start(config,event=events::emit);events.awaitEnd()
        assertTrue(events.events.any {it is QwenRealtimeClient.Event.Error});assertTrue(events.events.none {it==QwenRealtimeClient.Event.Ready})
    }
}

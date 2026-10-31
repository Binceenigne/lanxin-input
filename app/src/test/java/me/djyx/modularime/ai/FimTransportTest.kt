package me.djyx.modularime.ai

import me.djyx.modularime.core.SessionStamp
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Loopback HTTP fixtures only. Production URL validation and cancellation still run. */
class FimTransportTest {
    private lateinit var server:MockWebServer
    private val clients=mutableListOf<CompletionClient>()
    private val transports=mutableListOf<OkHttpClient>()
    private val calls=Collections.synchronizedList(mutableListOf<Call>())
    private val origins=Collections.synchronizedList(mutableListOf<String>())
    private val config=CompletionClient.Config("https://chat.fixture.example/v1","local-fim-fixture","fixture-model",compatibility=false)
    private val complete=CompletionClient.Work("hello","",CompletionClient.Task.COMPLETE,"en",maxChars=100)
    private val partialConfig get()=config.copy(baseUrl="https://workspace.cn-beijing.maas.aliyuncs.com/compatible-mode/v1",
        model="qwen3.7-flash",partialMode=true)
    @Before fun start(){server=MockWebServer();server.start()}
    @After fun close(){clients.forEach {it.close()};server.shutdown()}
    private fun client(dispatch:(()->Unit)->Unit={it()}):CompletionClient {
        // Intentionally leave OkHttp's defaults on here: production must explicitly
        // disable redirects/retries even for an injected transport.
        val http=OkHttpClient.Builder().callTimeout(3,TimeUnit.SECONDS).addInterceptor {chain->
            val request=chain.request();check(request.url.isHttps)
            calls.add(chain.call())
            origins.add(request.url.host)
            chain.proceed(request.newBuilder().url(server.url(request.url.encodedPath)).build())
        }.build()
        transports.add(http)
        return CompletionClient(http,dispatch,{System.nanoTime()/1_000_000}).also {clients.add(it)}
    }
    private fun frame(text:String?=null,finish:String?=null,chat:Boolean=false):String {
        val choice=JSONObject().put("index",0).put("finish_reason",finish?:JSONObject.NULL)
        if(chat)choice.put("delta",JSONObject().apply {if(text!=null)put("content",text)})
        else if(text!=null)choice.put("text",text)
        return "data: "+JSONObject().put("choices",JSONArray().put(choice))+"\n\n"
    }
    private fun stream(body:String)=MockResponse().setHeader("Content-Type","text/event-stream; charset=utf-8").setBody(body)
    private fun success(text:String,chat:Boolean=false)=stream(frame(text,chat=chat)+frame(finish="stop",chat=chat)+"data: [DONE]\n\n")
    private class Recorder {
        val events=Collections.synchronizedList(mutableListOf<CompletionClient.Event>())
        private val ended=CountDownLatch(1)
        fun emit(event:CompletionClient.Event){events.add(event);if(event is CompletionClient.Event.Error||event is CompletionClient.Event.Text&&event.done)ended.countDown()}
        fun terminal():CompletionClient.Event {assertTrue("No terminal HTTP event",ended.await(5,TimeUnit.SECONDS));return events.last()}
    }
    private fun probe(engine:CompletionClient=client(),value:CompletionClient.Config=config,mode:String?=null):CompletionClient.BindingProbe {
        val result=AtomicReference<CompletionClient.BindingProbe>();val done=CountDownLatch(1)
        val receive:(CompletionClient.BindingProbe)->Unit={result.set(it);done.countDown()}
        if(mode==null)engine.probeBinding(value,receive)else engine.probeMode(value,mode,receive)
        assertTrue("No binding result",done.await(5,TimeUnit.SECONDS));return result.get()
    }

    private fun discover(engine:CompletionClient=client(),value:CompletionClient.Config=config):CompletionClient.BindingProbe {
        val done=CountDownLatch(1);val result=AtomicReference<CompletionClient.BindingProbe>()
        engine.probeFimEndpoints(value){result.set(it);done.countDown()}
        assertTrue("No discovery result",done.await(6,TimeUnit.SECONDS));return result.get()
    }

    @Test fun discoveryCandidatesStayOnTheConfiguredOriginAndRetainGatewayPrefix(){
        val value=config.copy(baseUrl="https://proxy.example:9443/gateway/v1/chat/completions/")
        assertEquals(listOf("https://proxy.example:9443/gateway/v1/completions",
            "https://proxy.example:9443/gateway/beta/completions","https://proxy.example:9443/gateway/completions"),FimEndpoints.candidates(value))
        assertEquals(listOf("https://api.deepseek.com/completions","https://api.deepseek.com/v1/completions",
            "https://api.deepseek.com/beta/completions"),FimEndpoints.candidates(config.copy(baseUrl="https://api.deepseek.com")))
        val explicit=FimEndpoints.candidates(value.copy(fimBaseUrl="https://explicit.example/edge"))
        assertEquals("https://explicit.example/edge/completions",explicit.first());assertEquals(4,explicit.size)
        for(url in listOf("http://proxy.example/v1","https://user:pass@proxy.example/v1","https://proxy.example/v1?key=value"))
            assertTrue(runCatching {FimEndpoints.candidates(config.copy(baseUrl=url))}.isFailure)
    }

    @Test fun discoveryFindsBetaOnlyAfterItsRealPromptSuffixProofAndReturnsTheSavedEndpoint(){
        server.enqueue(MockResponse().setResponseCode(404));server.enqueue(success("1"))
        val result=discover();assertTrue(result.success);assertEquals("fim",result.mode)
        assertEquals("https://chat.fixture.example/beta/completions",result.fimBaseUrl)
        assertEquals(listOf("/v1/completions","/beta/completions"),List(2){
            val request=server.takeRequest(1,TimeUnit.SECONDS)!!;val body=JSONObject(request.body.readUtf8())
            assertEquals(AiBindingProbe.FIM_PROMPT,body.getString("prompt"));assertEquals(AiBindingProbe.FIM_SUFFIX,body.getString("suffix"))
            assertFalse(body.has("messages"));request.path
        })
        server.enqueue(success(" there"));val output=Recorder()
        client().requestWork(config.copy(fimBaseUrl=result.fimBaseUrl),complete,output::emit)
        assertEquals(CompletionClient.Event.Text(" there",true),output.terminal())
        assertEquals("/beta/completions",server.takeRequest(1,TimeUnit.SECONDS)!!.path)
        assertEquals("",config.fimBaseUrl)
    }

    @Test fun discoveryRejectsChatShapedAndWrongSemanticResponsesBeforeAcceptingFim(){
        server.enqueue(success("1",chat=true));server.enqueue(success("2"));server.enqueue(success("1"))
        val result=discover();assertTrue(result.success);assertEquals("https://chat.fixture.example/completions",result.fimBaseUrl)
        assertEquals(3,server.requestCount);assertTrue(origins.all {it=="chat.fixture.example"})
    }

    @Test fun missingFimDoesNotFallbackToChatOrReturnAnUnverifiedEndpoint(){
        repeat(3){server.enqueue(MockResponse().setResponseCode(404))}
        val result=discover(value=config.copy(compatibility=true))
        assertFalse(result.success);assertTrue(result.compatibility);assertEquals("",result.mode);assertEquals("",result.fimBaseUrl)
        assertEquals(listOf("/v1/completions","/beta/completions","/completions"),List(3){server.takeRequest(1,TimeUnit.SECONDS)!!.path})
    }

    @Test fun discoveryStopsWhenChangingPathsCannotFixAuthenticationOrQuota(){
        for(code in listOf(401,403,429)){
            server.enqueue(MockResponse().setResponseCode(code));val before=server.requestCount
            val result=discover();assertFalse(result.success);assertTrue(result.reason.contains(code.toString()))
            assertEquals(before+1,server.requestCount)
        }
    }

    @Test fun malformedDiscoveryConfigurationCannotSendCredentialsToAnOverride(){
        val result=discover(value=config.copy(baseUrl="http://invalid.example",fimBaseUrl="https://explicit.example/v1"))
        assertFalse(result.success);assertEquals("",result.fimBaseUrl);assertEquals(0,server.requestCount)
    }

    @Test fun cancelBeforeAQueuedFailureCannotStartAnotherDiscoveryRequest(){
        val callbacks=ConcurrentLinkedQueue<()->Unit>();val queued=CountDownLatch(1)
        val engine=client {callbacks.add(it);queued.countDown()};val results=mutableListOf<CompletionClient.BindingProbe>()
        server.enqueue(MockResponse().setResponseCode(404));engine.probeFimEndpoints(config,results::add)
        assertTrue(queued.await(3,TimeUnit.SECONDS));engine.cancel();callbacks.forEach {it()}
        assertEquals(1,server.requestCount);assertTrue(results.isEmpty())
    }

    @Test fun explicitlySelectedFimUsesRealPromptSuffixWireAndTextChunks(){
        assertFalse(config.compatibility)
        server.enqueue(stream(frame(" ")+frame("there")+frame(finish="stop")+"data: [DONE]\n\n"))
        val result=Recorder();client().request(config,CompletionClient.Query(SessionStamp(1,1),"hello","","en"),result::emit)
        assertEquals(CompletionClient.Event.Text(" there",true),result.terminal())
        val request=server.takeRequest(1,TimeUnit.SECONDS)!!;assertEquals("/v1/completions",request.path)
        val body=JSONObject(request.body.readUtf8())
        assertTrue(body.getString("prompt").endsWith("原文：hello"));assertEquals("\n",body.getString("suffix"))
        assertEquals("fixture-model",body.getString("model"));assertTrue(body.getBoolean("stream"))
        assertFalse(body.has("messages"));assertFalse(body.has("prefix"));assertFalse(body.has("thinking"))
        assertTrue(result.events.filterIsInstance<CompletionClient.Event.Text>().none {"reasoning" in it.text})
    }
    @Test fun defaultConfigurationAndLegacyBindingEntryPointUseOnlyChat(){
        val value=CompletionClient.Config(config.baseUrl,config.key,config.model)
        assertTrue(value.compatibility);assertFalse(value.partialMode)
        val engine=client();server.enqueue(success(" there",chat=true));val completion=Recorder()
        engine.requestWork(value,complete,completion::emit)
        assertEquals(CompletionClient.Event.Text(" there",true),completion.terminal())
        val first=server.takeRequest(1,TimeUnit.SECONDS)!!;assertEquals("/v1/chat/completions",first.path)
        assertFalse(JSONObject(first.body.readUtf8()).has("prompt"))
        server.enqueue(success("OK",chat=true));val binding=probe(engine,value)
        assertTrue(binding.success);assertTrue(binding.compatibility);assertEquals("chat",binding.mode)
        assertEquals("/v1/chat/completions",server.takeRequest(1,TimeUnit.SECONDS)!!.path);assertEquals(2,server.requestCount)
    }
    @Test fun probeModeValidatesOnlyTheChosenWireRegardlessOfPreviouslySavedFlags(){
        val engine=client();val previous=partialConfig.copy(compatibility=true,partialMode=true,fimBaseUrl="https://fim.fixture.example/edge")
        for((index,mode) in listOf("chat","fim","partial").withIndex()){
            server.enqueue(when(mode){"chat"->success("OK",chat=true);"fim"->success("1");else->success("2",chat=true)})
            val result=probe(engine,previous,mode)
            assertTrue(result.success);assertEquals(mode,result.mode);assertEquals(mode=="chat",result.compatibility)
            val request=server.takeRequest(1,TimeUnit.SECONDS)!!;val body=JSONObject(request.body.readUtf8())
            if(mode=="fim"){
                assertEquals("/edge/completions",request.path);assertTrue(body.has("prompt"));assertTrue(body.has("suffix"))
            }else {
                assertEquals("/compatible-mode/v1/chat/completions",request.path)
                val messages=body.getJSONArray("messages");val last=messages.getJSONObject(messages.length()-1)
                assertEquals(mode=="partial",last.optBoolean("partial",false))
                assertEquals(if(mode=="partial")"assistant"else"user",last.getString("role"))
            }
            assertEquals(index+1,server.requestCount)
        }
        assertTrue(previous.compatibility);assertTrue(previous.partialMode)
    }
    @Test fun invalidProbeChoicesAreRejectedLocallyWithoutChangingThePreviousMode(){
        val engine=client();val previous=partialConfig.copy(compatibility=true,partialMode=false)
        for(mode in listOf("","auto","unknown")){
            val result=probe(engine,previous,mode)
            assertFalse(result.success);assertEquals("",result.mode);assertTrue(result.compatibility)
        }
        assertEquals(0,server.requestCount);assertTrue(previous.compatibility);assertFalse(previous.partialMode)
    }
    @Test fun spellingAndPhraseUseCompactFimPromptsAndFinalOnlySuggestions(){
        val engine=client()
        server.enqueue(success("心想事成"))
        val spelling=Recorder();engine.requestWork(config,complete.copy(context="界".repeat(300),task=CompletionClient.Task.SPELL,
            input="本地提示",rawSpelling="xin xiang shi cheng",domainKeywords="固定领域词"),spelling::emit)
        assertEquals(listOf(CompletionClient.Event.Text("心想事成",true)),spelling.run {terminal();events})
        val first=server.takeRequest(1,TimeUnit.SECONDS)!!;assertEquals("/v1/completions",first.path)
        val prompt=JSONObject(first.body.readUtf8()).getString("prompt")
        assertTrue(prompt.contains("完整音节优先"));assertTrue(prompt.contains("剩余单声母作简拼"))
        assertTrue(prompt.contains("rawSpelling为依据"));assertTrue(prompt.contains("仅允许邻键误触或相邻字母颠倒的最小修复"))
        assertTrue(prompt.contains("shebgqi→shengqi"));assertTrue(prompt.contains("znemele→zenmele"))
        assertTrue(prompt.contains("context和领域词次要"));assertTrue(prompt.contains("不锚定本地首候选"))
        assertTrue(prompt.contains("不凭候选乱改音或字数"))
        assertFalse("The native first candidate leaked into FIM's phonetic evidence",prompt.contains("本地提示"))
        assertTrue(prompt.contains("xin xiang shi cheng"));assertTrue(prompt.contains("固定领域词"))
        assertTrue(prompt.contains("界".repeat(160)));assertFalse(prompt.contains("界".repeat(161)))
        assertTrue(prompt.length<600)
        server.enqueue(success("前后端联调"))
        val phrase=Recorder();engine.requestWork(config,complete.copy(context="界".repeat(200),task=CompletionClient.Task.PHRASE,language="zh"),phrase::emit)
        assertEquals(listOf(CompletionClient.Event.Text("前后端联调",true)),phrase.run {terminal();events})
        val next=JSONObject(server.takeRequest(1,TimeUnit.SECONDS)!!.body.readUtf8()).getString("prompt")
        assertTrue(next.contains("中文仅2–8个汉字"));assertTrue(next.contains("界".repeat(80)));assertFalse(next.contains("界".repeat(81)))
    }
    @Test fun otherTasksAndImagesAlwaysUseChatEvenWhenFimIsTheDefault(){
        val engine=client()
        val image=byteArrayOf(0xff.toByte(),0xd8.toByte(),0xff.toByte(),0xd9.toByte())
        val works=CompletionClient.Task.entries.filter {it !in setOf(CompletionClient.Task.COMPLETE,CompletionClient.Task.SPELL,CompletionClient.Task.PHRASE)}
            .map {complete.copy(task=it,input="固定测试要求")}+complete.copy(imageJpeg=image)
        for(work in works){
            server.enqueue(success("固定文本",chat=true));val result=Recorder();engine.requestWork(config,work,result::emit)
            assertTrue(result.terminal() is CompletionClient.Event.Text)
            val request=server.takeRequest(1,TimeUnit.SECONDS)!!;assertEquals("/v1/chat/completions",request.path)
            val body=JSONObject(request.body.readUtf8());assertTrue(body.has("messages"));assertFalse(body.has("suffix"))
        }
    }
    @Test fun explicitFimBaseUsesOnlyItsConfiguredOriginAndNormalizesFullEndpoints(){
        server.enqueue(success(" there"));val result=Recorder()
        client().requestWork(config.copy(baseUrl="https://chat.fixture.example/v1/chat/completions",fimBaseUrl="https://fim.fixture.example/edge/completions/"),complete,result::emit)
        assertTrue(result.terminal() is CompletionClient.Event.Text)
        assertEquals("/edge/completions",server.takeRequest(1,TimeUnit.SECONDS)!!.path)
        assertEquals(listOf("fim.fixture.example"),origins)
    }
    @Test fun malformedFimResponsesNeverFallbackDuringTyping(){
        val engine=client()
        val malformed=listOf(
            frame("text",chat=true)+frame(finish="stop",chat=true),
            frame("tail")+frame(finish="length"),frame("tail"),frame(finish="stop"),
            "data: {\"choices\":[{\"index\":0,\"text\":[1],\"finish_reason\":\"stop\"}]}\n\n",
            frame("tail",finish="stop")+frame("late"),
            "data: {\"choices\":[{\"index\":0,\"text\":\"tail\",\"tool_calls\":[{}],\"finish_reason\":\"stop\"}]}\n\n",
            "data: {\"choices\":[{\"index\":0,\"text\":\"tail\",\"refusal\":\"declined\",\"finish_reason\":\"stop\"}]}\n\n",
            frame("\nnext"),frame("    flood")
        )
        for((index,body) in malformed.withIndex()){
            server.enqueue(stream(body+"data: [DONE]\n\n"));val result=Recorder();engine.requestWork(config,complete,result::emit)
            assertTrue("Malformed FIM case $index succeeded",result.terminal() is CompletionClient.Event.Error)
            assertFalse(result.events.any {it is CompletionClient.Event.Text&&it.done})
        }
        assertEquals(malformed.size,server.requestCount)
    }
    @Test fun fimRetainsOutputBoundsRawPhraseValidationAndSecretGate(){
        val engine=client()
        for(text in listOf("一二三四五六七八九","联调\n测试","联调\u0000测试")){
            server.enqueue(success(text));val result=Recorder()
            engine.requestWork(config,complete.copy(task=CompletionClient.Task.PHRASE,language="zh"),result::emit)
            assertTrue(result.terminal() is CompletionClient.Event.Error);assertTrue(result.events.none {it is CompletionClient.Event.Text})
        }
        val before=server.requestCount
        for(value in listOf("http://fixture.example/v1","https://user:pass@fixture.example/v1","https://fixture.example/v1?q=x","https://fixture.example/v1#x")){
            val result=Recorder();engine.requestWork(config.copy(fimBaseUrl=value),complete,result::emit)
            assertTrue(result.terminal() is CompletionClient.Event.Error)
        }
        val secret=Recorder();engine.requestWork(config,complete.copy(context="密码：fixture"+"界".repeat(1000)),secret::emit)
        assertTrue(secret.terminal() is CompletionClient.Event.Error);assertEquals(before,server.requestCount)
        server.enqueue(success("toolong"));val overflow=Recorder();engine.requestWork(config,complete.copy(maxChars=3),overflow::emit)
        assertTrue(overflow.terminal() is CompletionClient.Event.Error)
    }
    @Test fun bindingValidatesNonemptySuffixAndRecordsFimOnlyAfterExactCompleteSuccess(){
        server.enqueue(success("1"));val result=probe()
        assertTrue(result.success);assertFalse(result.compatibility);assertEquals("fim",result.mode)
        val request=server.takeRequest(1,TimeUnit.SECONDS)!!;assertEquals("/v1/completions",request.path)
        val body=JSONObject(request.body.readUtf8());assertEquals(AiBindingProbe.FIM_PROMPT,body.getString("prompt"))
        assertEquals(AiBindingProbe.FIM_SUFFIX,body.getString("suffix"));assertEquals(1,server.requestCount)
        assertFalse(result.reason.contains(config.key))
    }
    @Test fun selectedFimFailureNeverSelectsAnotherProtocolOrExposesProviderBodies(){
        server.enqueue(MockResponse().setResponseCode(404).setBody("private provider response"))
        val result=probe(value=config.copy(fimBaseUrl="https://fim.fixture.example/edge"),mode="fim")
        assertFalse(result.success);assertFalse(result.compatibility);assertEquals("",result.mode)
        assertTrue(result.reason.contains("404"));assertFalse(result.reason.contains("private provider"))
        assertFalse(result.reason.contains(config.key));assertEquals("/edge/completions",server.takeRequest(1,TimeUnit.SECONDS)!!.path)
        assertEquals(listOf("fim.fixture.example"),origins);assertEquals(1,server.requestCount)
    }
    @Test fun wrongEmptyAndIncompleteFimAnswersNeverClaimFimSupport(){
        val engine=client()
        for(response in listOf(success("wrong"),success(""),stream(frame("1")+"data: [DONE]\n\n"))){
            server.enqueue(response)
            val result=probe(engine,mode="fim");assertFalse(result.success);assertEquals("",result.mode);assertFalse(result.compatibility)
        }
        assertEquals(3,server.requestCount)
    }
    @Test fun eachSelectedProtocolFailureCannotReportSuccessOrTryAnotherInterface(){
        val engine=client()
        for((index,mode) in listOf("chat","fim","partial").withIndex()){
            val code=400+index;server.enqueue(MockResponse().setResponseCode(code).setBody("private provider detail"))
            val result=probe(engine,partialConfig,mode)
            assertFalse(result.success);assertEquals("",result.mode);assertFalse(result.compatibility)
            assertTrue(result.reason.contains(code.toString()));assertFalse(result.reason.contains("private"))
            assertEquals(index+1,server.requestCount)
        }
    }
    @Test fun explicitCompatibilityProbesOnlyChatAndAlsoValidatesItsFixedAnswer(){
        server.enqueue(success("not OK",chat=true));val result=probe(value=config.copy(compatibility=true,fimBaseUrl="http://invalid.example"))
        assertFalse(result.success);assertTrue(result.compatibility);assertEquals("",result.mode)
        assertEquals("/v1/chat/completions",server.takeRequest(1,TimeUnit.SECONDS)!!.path);assertEquals(1,server.requestCount)
    }
    @Test fun chatBindingUsesDedicatedSyntheticMessagesAndDisabledThinking(){
        server.enqueue(success("OK",chat=true));assertTrue(probe(value=config.copy(compatibility=true)).success)
        val request=server.takeRequest(1,TimeUnit.SECONDS)!!;assertEquals("/v1/chat/completions",request.path)
        val body=JSONObject(request.body.readUtf8());val messages=body.getJSONArray("messages")
        assertEquals(2,messages.length());assertEquals(AiBindingProbe.CHAT_SYSTEM,messages.getJSONObject(0).getString("content"))
        assertEquals(AiBindingProbe.CHAT_INPUT,messages.getJSONObject(1).getString("content"))
        assertEquals("system",messages.getJSONObject(0).getString("role"));assertEquals("user",messages.getJSONObject(1).getString("role"))
        assertEquals("disabled",body.getJSONObject("thinking").getString("type"));assertFalse(body.has("reasoning_effort"))
        assertFalse(body.has("prompt"));assertFalse(body.has("suffix"))
    }
    @Test fun onlyExplicitDashscopeChatHostsReceiveTheOfficialThinkingBoolean(){
        val engine=client()
        for(host in listOf("dashscope.aliyuncs.com","workspace.cn-beijing.maas.aliyuncs.com")){
            for(thinking in listOf("disabled","enabled","high")){
                server.enqueue(success(" there",chat=true));val result=Recorder()
                engine.requestWork(config.copy(baseUrl="https://$host/compatible-mode/v1",compatibility=true),complete.copy(thinking=thinking),result::emit)
                assertTrue(result.terminal() is CompletionClient.Event.Text)
                val body=JSONObject(server.takeRequest(1,TimeUnit.SECONDS)!!.body.readUtf8())
                assertEquals(thinking!="disabled",body.getBoolean("enable_thinking"))
                assertEquals(if(thinking=="disabled")"disabled"else"enabled",body.getJSONObject("thinking").getString("type"))
            }
        }
        for(host in listOf("chat.fixture.example","dashscope.aliyuncs.com.evil.example","notdashscope.aliyuncs.com")){
            server.enqueue(success(" there",chat=true));val result=Recorder()
            engine.requestWork(config.copy(baseUrl="https://$host/v1",compatibility=true),complete,result::emit)
            assertTrue(result.terminal() is CompletionClient.Event.Text)
            val body=JSONObject(server.takeRequest(1,TimeUnit.SECONDS)!!.body.readUtf8())
            assertFalse(body.has("enable_thinking"));assertEquals("disabled",body.getJSONObject("thinking").getString("type"))
        }
    }
    @Test fun dashscopeProbeDisablesChatThinkingAndNeverAddsThatFieldToFim(){
        val engine=client();val value=config.copy(baseUrl="https://workspace.cn-beijing.maas.aliyuncs.com/compatible-mode/v1")
        server.enqueue(success("wrong"));assertFalse(probe(engine,value,"fim").success)
        server.enqueue(success("OK",chat=true));val result=probe(engine,value,"chat")
        assertTrue(result.success);assertEquals("chat",result.mode)
        val fim=JSONObject(server.takeRequest(1,TimeUnit.SECONDS)!!.body.readUtf8())
        assertFalse(fim.has("enable_thinking"));assertFalse(fim.has("thinking"))
        val chat=JSONObject(server.takeRequest(1,TimeUnit.SECONDS)!!.body.readUtf8())
        assertFalse(chat.getBoolean("enable_thinking"));assertEquals("disabled",chat.getJSONObject("thinking").getString("type"))
    }
    @Test fun selectingAnotherProbeCancelsTheOldCallAndCancelStillStopsTheNewChatCall(){
        val engine=client()
        server.enqueue(success("1").setBodyDelay(2,TimeUnit.SECONDS))
        server.enqueue(success("OK",chat=true).setBodyDelay(2,TimeUnit.SECONDS))
        val oldResults=Collections.synchronizedList(mutableListOf<CompletionClient.BindingProbe>())
        val results=Collections.synchronizedList(mutableListOf<CompletionClient.BindingProbe>())
        engine.probeMode(config,"fim",oldResults::add);assertNotNull(server.takeRequest(1,TimeUnit.SECONDS))
        val old=calls.first();engine.probeMode(config,"chat",results::add)
        assertTrue("A new user selection retained the old network request",old.isCanceled())
        assertNotNull(server.takeRequest(1,TimeUnit.SECONDS));val chat=calls.last();assertNotSame(old,chat)
        assertFalse(chat.isCanceled());engine.cancel()
        assertTrue("Cancel forgot the real pending Chat transport",chat.isCanceled())
        assertTrue(results.isEmpty());assertTrue(oldResults.isEmpty())
    }
    @Test fun cancellingSelectedProbeSuppressesItsNetworkAndQueuedResult(){
        val engine=client();server.enqueue(MockResponse().setResponseCode(404).setHeadersDelay(300,TimeUnit.MILLISECONDS))
        val results=Collections.synchronizedList(mutableListOf<CompletionClient.BindingProbe>())
        engine.probeBinding(config,results::add);assertNotNull(server.takeRequest(1,TimeUnit.SECONDS));engine.cancel()
        assertNull(server.takeRequest(600,TimeUnit.MILLISECONDS));assertTrue(results.isEmpty())
        val queued=ConcurrentLinkedQueue<()->Unit>();val scheduled=CountDownLatch(1)
        val pending=client {queued.add(it);scheduled.countDown()};server.enqueue(success("1"))
        pending.probeBinding(config,results::add);assertTrue(scheduled.await(3,TimeUnit.SECONDS));pending.cancel()
        while(true)(queued.poll()?:break).invoke();assertTrue(results.isEmpty())
    }
    @Test fun redirectsAndDisconnectedRequestsAreNeitherFollowedNorRetried(){
        val engine=client()
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location","https://unconfigured.example/steal"))
        val redirect=Recorder();engine.requestWork(config,complete,redirect::emit)
        assertTrue(redirect.terminal() is CompletionClient.Event.Error);assertEquals(1,server.requestCount)
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val broken=Recorder();engine.requestWork(config,complete,broken::emit)
        assertTrue(broken.terminal() is CompletionClient.Event.Error);assertEquals(2,server.requestCount)
        assertTrue(origins.all {it=="chat.fixture.example"})
    }
    @Test fun partialCompletionUsesTheRealPrefixOnTheMainOriginAndAlwaysDisablesThinking(){
        server.enqueue(success("ld",chat=true));val result=Recorder()
        client().requestWork(partialConfig.copy(fimBaseUrl="https://fim.fixture.example/edge"),
            complete.copy(context="hello ",input="wor",thinking="high",domainKeywords="固定术语"),result::emit)
        assertEquals(CompletionClient.Event.Text("ld",true),result.terminal())
        val request=server.takeRequest(1,TimeUnit.SECONDS)!!;assertEquals("/compatible-mode/v1/chat/completions",request.path)
        val body=JSONObject(request.body.readUtf8());val messages=body.getJSONArray("messages")
        assertEquals(3,messages.length());val last=messages.getJSONObject(2)
        assertEquals("assistant",last.getString("role"));assertEquals("hello wor",last.getString("content"));assertTrue(last.getBoolean("partial"))
        assertEquals("system",messages.getJSONObject(0).getString("role"));assertEquals("user",messages.getJSONObject(1).getString("role"))
        assertTrue(messages.getJSONObject(0).getString("content").length<300)
        assertEquals("固定术语",JSONObject(messages.getJSONObject(1).getString("content")).getString("domainKeywords"))
        assertFalse(body.getBoolean("enable_thinking"));assertEquals("disabled",body.getJSONObject("thinking").getString("type"))
        assertFalse(body.has("reasoning_effort"));assertFalse(body.has("prompt"));assertFalse(body.has("suffix"))
        assertEquals(listOf("workspace.cn-beijing.maas.aliyuncs.com"),origins)
    }
    @Test fun partialSpellingAndPhraseUseCompactInstructionsDataAndFinalOnlyResultPrefixes(){
        val engine=client();server.enqueue(success("生气",chat=true));val spelling=Recorder()
        engine.requestWork(partialConfig,complete.copy(task=CompletionClient.Task.SPELL,language="zh",rawSpelling="shebgqi",
            context="固定背景",input="本地首词",domainKeywords="固定术语"),spelling::emit)
        assertEquals(listOf(CompletionClient.Event.Text("生气",true)),spelling.run {terminal();events})
        val spell=JSONObject(server.takeRequest(1,TimeUnit.SECONDS)!!.body.readUtf8()).getJSONArray("messages")
        assertEquals("词：",spell.getJSONObject(2).getString("content"));assertTrue(spell.getJSONObject(2).getBoolean("partial"))
        val data=JSONObject(spell.getJSONObject(1).getString("content"))
        assertEquals("shebgqi",data.getString("rawSpelling"));assertFalse(data.has("input"))
        assertEquals("固定背景",data.getString("context"));assertEquals("固定术语",data.getString("domainKeywords"))
        val system=spell.getJSONObject(0).getString("content")
        assertTrue(system.contains("完整音节优先"));assertTrue(system.contains("相邻字母颠倒"));assertTrue(system.length<400)
        server.enqueue(success("公园散步",chat=true));val phrase=Recorder()
        engine.requestWork(partialConfig,complete.copy(task=CompletionClient.Task.PHRASE,context="今天想去",language="zh"),phrase::emit)
        assertEquals(listOf(CompletionClient.Event.Text("公园散步",true)),phrase.run {terminal();events})
        val predicted=JSONObject(server.takeRequest(1,TimeUnit.SECONDS)!!.body.readUtf8()).getJSONArray("messages")
        assertEquals("短语：",predicted.getJSONObject(2).getString("content"));assertTrue(predicted.getJSONObject(2).getBoolean("partial"))
        assertTrue(predicted.getJSONObject(0).getString("content").contains("不写整句、不对话"))
    }
    @Test fun compatibilityOtherTasksAndImagesDoNotUsePartialEvenWhenItsFlagIsSaved(){
        val engine=client();val image=byteArrayOf(0xff.toByte(),0xd8.toByte(),0xff.toByte(),0xd9.toByte())
        val requests=listOf(partialConfig.copy(compatibility=true) to complete,
            partialConfig to complete.copy(task=CompletionClient.Task.WRITE,input="固定写作主题"),
            partialConfig to complete.copy(imageJpeg=image))
        for((value,work) in requests){
            server.enqueue(success(" there",chat=true));val result=Recorder();engine.requestWork(value,work,result::emit)
            assertTrue(result.terminal() is CompletionClient.Event.Text)
            val body=JSONObject(server.takeRequest(1,TimeUnit.SECONDS)!!.body.readUtf8());val messages=body.getJSONArray("messages")
            assertEquals("user",messages.getJSONObject(messages.length()-1).getString("role"))
            for(index in 0 until messages.length())assertFalse(messages.getJSONObject(index).has("partial"))
            assertFalse(body.has("suffix"))
        }
    }
    @Test fun unverifiedPartialTargetsEmptyPrefixesAndSecretsFailBeforeTransport(){
        val engine=client()
        for(value in listOf(partialConfig.copy(baseUrl="https://unrelated.example/v1"),partialConfig.copy(model="deepseek-v4.1-flash"))){
            val result=Recorder();engine.requestWork(value,complete,result::emit)
            assertTrue(result.terminal() is CompletionClient.Event.Error)
        }
        val empty=Recorder();engine.requestWork(partialConfig,complete.copy(context="",rawSpelling="a"),empty::emit)
        assertTrue(empty.terminal() is CompletionClient.Event.Error)
        val secret=Recorder();engine.requestWork(partialConfig,complete.copy(context="密码：fixture"+"界".repeat(200)),secret::emit)
        assertTrue(secret.terminal() is CompletionClient.Event.Error);assertEquals(0,server.requestCount)
    }
    @Test fun partialEchoesAndMalformedStreamsNeverBecomeResultsOrTriggerFallbackDuringTyping(){
        val engine=client()
        val cases=listOf(
            complete to stream(frame("he",chat=true)+frame("llo",chat=true)+frame(finish="stop",chat=true)+"data: [DONE]\n\n"),
            complete.copy(task=CompletionClient.Task.SPELL,rawSpelling="shengqi") to success("词：生气",chat=true),
            complete.copy(task=CompletionClient.Task.PHRASE,language="zh") to success("短语：公园",chat=true),
            complete to stream(frame("suffix",chat=true)+frame(finish="length",chat=true)+"data: [DONE]\n\n"),
            complete to success("\nnew line",chat=true)
        )
        for((index,pair) in cases.withIndex()){
            val (work,response)=pair
            server.enqueue(response);val result=Recorder();engine.requestWork(partialConfig,work,result::emit)
            assertTrue(result.terminal() is CompletionClient.Event.Error)
            assertFalse(result.events.any {it is CompletionClient.Event.Text&&it.done})
            if(index!=3)assertTrue("Partial echoed text escaped before rejection",result.events.none {it is CompletionClient.Event.Text})
        }
        assertEquals(cases.size,server.requestCount)
    }
    @Test fun manuallySelectedPartialUsesOnlyTheMainOriginEvenWithAFimAddressSaved(){
        server.enqueue(success("2",chat=true))
        val result=probe(value=partialConfig.copy(fimBaseUrl="https://fim.fixture.example/edge"),mode="partial")
        assertTrue(result.success);assertFalse(result.compatibility);assertEquals("partial",result.mode)
        val next=server.takeRequest(1,TimeUnit.SECONDS)!!;assertEquals("/compatible-mode/v1/chat/completions",next.path)
        val body=JSONObject(next.body.readUtf8());val messages=body.getJSONArray("messages")
        assertEquals(AiBindingProbe.PARTIAL_PREFIX,messages.getJSONObject(2).getString("content"))
        assertTrue(messages.getJSONObject(2).getBoolean("partial"));assertFalse(body.getBoolean("enable_thinking"))
        assertEquals(listOf("workspace.cn-beijing.maas.aliyuncs.com"),origins);assertEquals(1,server.requestCount)
    }
    @Test fun wrongEchoedAndIncompletePartialProbesFailWithoutTryingChat(){
        val engine=client()
        for(partial in listOf(success("wrong",chat=true),success("1 + 1 = 2",chat=true),stream(frame("2",chat=true)+"data: [DONE]\n\n"))){
            server.enqueue(partial)
            val result=probe(engine,partialConfig,"partial")
            assertFalse(result.success);assertEquals("",result.mode);assertFalse(result.compatibility);assertTrue(result.reason.contains("Partial"))
        }
        assertEquals(3,server.requestCount)
    }
    @Test fun manuallySelectedUnsupportedPartialFailsLocallyBeforeSendingAnyKey(){
        val engine=client()
        for(value in listOf(partialConfig.copy(model="deepseek-v4.1-flash"),partialConfig.copy(baseUrl="https://unrelated.example/v1"))){
            val result=probe(engine,value,"partial");assertFalse(result.success);assertEquals("",result.mode)
            assertTrue(result.reason.contains("Partial"))
        }
        assertEquals(0,server.requestCount)
    }
    @Test fun failedSelectedFimCannotAdoptAnUnchosenSuccessfulPartialOrChatResponse(){
        server.enqueue(MockResponse().setResponseCode(404).setBody("private fim detail"))
        server.enqueue(success("2",chat=true));server.enqueue(success("OK",chat=true))
        val previous=partialConfig.copy(compatibility=true,partialMode=false)
        val result=probe(value=previous,mode="fim")
        assertFalse(result.success);assertEquals("",result.mode);assertTrue(result.compatibility)
        assertTrue(previous.compatibility);assertFalse(previous.partialMode);assertEquals(1,server.requestCount)
        assertFalse(result.reason.contains("private"));assertFalse(result.reason.contains(config.key))
    }
    @Test fun cancellingSelectedPartialActivelyCancelsItsSingleNetworkCall(){
        val engine=client();server.enqueue(success("2",chat=true).setBodyDelay(2,TimeUnit.SECONDS))
        val results=Collections.synchronizedList(mutableListOf<CompletionClient.BindingProbe>())
        engine.probeMode(partialConfig,"partial",results::add)
        assertNotNull(server.takeRequest(1,TimeUnit.SECONDS));val partial=calls.last()
        engine.cancel();assertTrue(partial.isCanceled())
        assertNull(server.takeRequest(300,TimeUnit.MILLISECONDS));assertTrue(results.isEmpty())
    }
    @Test fun partialModelEligibilityFollowsDocumentedQwenFamilies(){
        for(model in listOf("qwen3.8-max","qwen3.8-max-2026-10-01","qwen3.8-flash","qwen3.8-flash-latest","qwen3.8-flash-2026-10-01","qwen3.7-flash","qwen3.7-plus","qwen3.6-35b-a3b","qwen3-30b-a3b","qwen2.5-coder-32b-instruct"))
            assertTrue(model,AiTransport.supportsPartial(partialConfig.copy(model=model)))
        for(model in listOf("deepseek-v4.1-flash","qwen3.8-flashy","qwen3-embedding-8b","qwen3-omni","qwen3-235b-a22b-thinking-2507"))
            assertFalse(model,AiTransport.supportsPartial(partialConfig.copy(model=model)))
        assertFalse(AiTransport.supportsPartial(partialConfig.copy(baseUrl="https://workspace.maas.aliyuncs.com.evil.example/v1")))
    }
}

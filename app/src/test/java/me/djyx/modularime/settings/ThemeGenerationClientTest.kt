package me.djyx.modularime.settings

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class ThemeGenerationClientTest {
    private fun localTransport(server:MockWebServer)=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .addInterceptor {chain->val request=chain.request();check(request.url.isHttps);chain.proceed(request.newBuilder().url(server.url(request.url.encodedPath)).build())}.build()
    private fun palette()=JSONObject().put("name","深海").put("dark",true).put("colors",JSONObject().apply {
        mapOf("canvas" to "#102235","candidate" to "#163047","label" to "#F0F6FA","muted" to "#A8C5D8","accent" to "#8AD1E8","accent2" to "#94B8E3","fill" to "#1E3B51","border" to "#47647B").forEach {key,value->put(key,value)}
    })
    private fun envelope(item:JSONObject=palette(),finish:String="stop")=JSONObject().put("choices",JSONArray().put(JSONObject().put("finish_reason",finish).put("message",JSONObject().put("content",item.toString())))).toString()
    private fun rejects(text:String){assertThrows(Exception::class.java){ThemeGenerationClient.parseEnvelope(text)}}
    @Test fun acceptsCompleteNamedEightColorPalette(){val parsed=ThemeGenerationClient.parseEnvelope(envelope());assertTrue(parsed.getBoolean("dark"));assertEquals(8,parsed.getJSONObject("colors").length());assertEquals("深海",parsed.getString("name"))}
    @Test fun rejectsUnknownPaletteOrColorFields(){rejects(envelope(palette().put("explanation","extra")));val item=palette();item.getJSONObject("colors").put("ninth","#123456");rejects(envelope(item))}
    @Test fun rejectsIncompleteGenerationAndMissingColors(){rejects(envelope(finish="length"));val item=palette();item.getJSONObject("colors").remove("fill");rejects(envelope(item))}
    @Test fun rejectsOversizedEnvelopeAndPaletteName(){rejects(envelope()+" ".repeat(ThemeGenerationClient.MAX_RESPONSE_BYTES.toInt()+1));rejects(envelope(palette().put("name","甲".repeat(41))))}
    @Test fun rejectsNonBooleanDarkAndNonStringContent(){rejects(envelope(palette().put("dark","true")));rejects(envelope(palette().put("dark",1)));val e=JSONObject(envelope());e.getJSONArray("choices").getJSONObject(0).getJSONObject("message").put("content",JSONObject());rejects(e.toString())}
    @Test fun rejectsInvalidHexAndNonStringColor(){for(value in listOf<Any>("red","#abc","#12345678",123456)){val item=palette();item.getJSONObject("colors").put("accent",value);rejects(envelope(item))}}
    @Test fun rejectsTrailingTextMarkdownAndToolCalls(){rejects(envelope()+" trailing");val e=JSONObject(envelope());val message=e.getJSONArray("choices").getJSONObject(0).getJSONObject("message");message.put("content","```json\n${palette()}\n```");rejects(e.toString());message.put("content",palette().toString()).put("tool_calls",JSONArray());rejects(e.toString())}
    @Test fun themeRequestsUseEachExplicitlySelectedProviderModel(){
        val server=MockWebServer();server.start()
        val client=ThemeGenerationClient(localTransport(server)){it()}
        try {
            for(model in listOf("  Provider/theme-model.v2:free  ","another/theme-model")){
                server.enqueue(MockResponse().setHeader("Content-Type","application/json").setBody(envelope()))
                val done=CountDownLatch(1);val result=AtomicReference<Result<JSONObject>>()
                fun receive(value:Result<JSONObject>){result.set(value);done.countDown()}
                client.generate("https://theme.example/v1","local-test-fixture","合成测试意象",model=model,done=::receive)
                assertTrue(done.await(5,TimeUnit.SECONDS));result.get().getOrThrow()
                val request=server.takeRequest(2,TimeUnit.SECONDS)!!
                assertEquals("/v1/chat/completions",request.path)
                val body=JSONObject(request.body.readUtf8())
                assertEquals(model.trim(),body.getString("model"))
                assertFalse(body.getBoolean("stream"));assertFalse(body.has("max_tokens"));assertFalse(body.has("max_completion_tokens"))
                assertTrue(body.getJSONArray("messages").getJSONObject(0).getString("content").contains("2到4字"))
            }
        }finally {client.close();server.shutdown()}
    }
    @Test fun themesRequestMediumOrHighUsingTheSelectedPlatformsOwnParameters(){
        val server=MockWebServer();server.start()
        val client=ThemeGenerationClient(localTransport(server)){it()}
        try {
            val cases=listOf(
                Triple("https://dashscope.aliyuncs.com/compatible-mode/v1","qwen3.7-flash","enable_thinking"),
                Triple("https://dashscope.aliyuncs.com/compatible-mode/v1","qwen3.8-flash","qwen_effort"),
                Triple("https://api.deepseek.com/v1","deepseek-flash","thinking"),
                Triple("https://api.openai.com/v1","gpt-6.1-sol","reasoning_effort"))
            for((base,model,field) in cases){
                val response=JSONObject(envelope()).apply{getJSONArray("choices").getJSONObject(0).getJSONObject("message").put("reasoning_content","private model reasoning")}
                server.enqueue(MockResponse().setHeader("Content-Type","application/json").setBody(response.toString()))
                val done=CountDownLatch(1);val result=AtomicReference<Result<JSONObject>>()
                client.generate(base,"local-test-fixture","合成测试意象",model=model){result.set(it);done.countDown()}
                assertTrue(done.await(5,TimeUnit.SECONDS));assertEquals(palette().toString(),result.get().getOrThrow().toString())
                val body=JSONObject(server.takeRequest(2,TimeUnit.SECONDS)!!.body.readUtf8())
                assertTrue(body.has(if(field=="qwen_effort")"reasoning_effort"else field))
                assertEquals(if(field=="thinking")65536 else 49152,body.getInt(if(field=="thinking")"max_tokens" else "max_completion_tokens"))
                when(field){
                    "enable_thinking"->{assertTrue(body.getBoolean(field));assertFalse(body.has("thinking"));assertFalse(body.has("reasoning_effort"));assertEquals(4096,body.getInt("thinking_budget"))}
                    "thinking"->{assertEquals("enabled",body.getJSONObject(field).getString("type"));assertEquals("high",body.getString("reasoning_effort"));assertFalse(body.has("enable_thinking"))}
                    "qwen_effort"->{assertEquals("medium",body.getString("reasoning_effort"));assertTrue(body.getBoolean("enable_thinking"));assertFalse(body.has("thinking_budget"))}
                    else->{assertEquals("medium",body.getString(field));assertFalse(body.has("thinking"));assertFalse(body.has("enable_thinking"))}
                }
                if(field=="enable_thinking"){
                    val format=body.getJSONObject("response_format");assertEquals("json_schema",format.getString("type"))
                    val schema=format.getJSONObject("json_schema");assertTrue(schema.getBoolean("strict"))
                    val colors=schema.getJSONObject("schema").getJSONObject("properties").getJSONObject("colors")
                    assertFalse(colors.getBoolean("additionalProperties"));assertEquals(8,colors.getJSONArray("required").length())
                }
            }
        }finally {client.close();server.shutdown()}
    }
    private fun stream(vararg fragments:String,finish:String="stop",done:Boolean=true)=buildString {
        append("data: ").append(JSONObject().put("choices",JSONArray().put(JSONObject().put("index",0).put("finish_reason","").put("delta",JSONObject().put("reasoning_content","not palette JSON"))))).append("\n\n")
        for(fragment in fragments)append("data: ").append(JSONObject().put("choices",JSONArray().put(JSONObject().put("index",0).put("delta",JSONObject().put("content",fragment))))).append("\n\n")
        append("data: ").append(JSONObject().put("choices",JSONArray().put(JSONObject().put("index",0).put("finish_reason",finish).put("delta",JSONObject())))).append("\n\n")
        if(done)append("data: [DONE]\n\n")
    }
    @Test fun streamedThoughtAndSplitContentKeepTheSameStrictPaletteBoundary(){
        val raw=palette().toString();val split=raw.length/2
        val parsed=ThemeGenerationClient.parseStream(okio.Buffer().writeUtf8(stream(raw.substring(0,split),raw.substring(split))))
        assertEquals(palette().toString(),parsed.toString());assertFalse(parsed.has("reasoning_content"))
        for(invalid in listOf(stream(raw,finish="length"),stream(raw,done=false),stream("```json\n$raw\n```"),stream(raw)+"data: {}\n\n"))
            assertThrows(Exception::class.java){ThemeGenerationClient.parseStream(okio.Buffer().writeUtf8(invalid))}
    }
    @Test fun typedThinkingBlocksCannotBecomePaletteFields(){
        val e=JSONObject(envelope());val message=e.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        message.put("content",JSONArray().put(JSONObject().put("type","thinking").put("thinking","not a palette"))
            .put(JSONObject().put("type","text").put("text",palette().toString())))
        assertEquals(palette().toString(),ThemeGenerationClient.parseEnvelope(e.toString()).toString())
        message.put("content",JSONArray().put(JSONObject().put("type","tool_call").put("text",palette().toString())))
        rejects(e.toString())
    }
    @Test fun streamOnlyQwenThemeUsesSseAndNeverForcesUnsupportedJsonMode(){
        val server=MockWebServer();server.start();val client=ThemeGenerationClient(localTransport(server)){it()}
        try {
            server.enqueue(MockResponse().setHeader("Content-Type","text/event-stream").setBody(stream(palette().toString())))
            val done=CountDownLatch(1);val result=AtomicReference<Result<JSONObject>>()
            client.generate("https://dashscope.aliyuncs.com/compatible-mode/v1","local-test-fixture","合成测试意象",model="qwen3-32b"){result.set(it);done.countDown()}
            assertTrue(done.await(5,TimeUnit.SECONDS));result.get().getOrThrow()
            val body=JSONObject(server.takeRequest(2,TimeUnit.SECONDS)!!.body.readUtf8())
            assertTrue(body.getBoolean("stream"));assertTrue(body.getBoolean("enable_thinking"));assertFalse(body.has("response_format"))
        }finally {client.close();server.shutdown()}
    }
    @Test fun invalidThemeModelIsRejectedBeforeAnyRequest(){
        val server=MockWebServer();server.start()
        val client=ThemeGenerationClient(localTransport(server)){it()}
        try {
            for(model in listOf("","model with space","model\u0085id","x".repeat(161))){
                val done=CountDownLatch(1);val result=AtomicReference<Result<JSONObject>>()
                client.generate("https://theme.example/v1","local-test-fixture","合成测试意象",model=model){result.set(it);done.countDown()}
                assertTrue(done.await(2,TimeUnit.SECONDS));assertTrue(result.get().isFailure)
            }
            val omitted=AtomicReference<Result<JSONObject>>()
            client.generate("https://theme.example/v1","local-test-fixture","合成测试意象"){omitted.set(it)}
            assertTrue("An omitted model silently acquired a default",omitted.get().isFailure)
            assertEquals(0,server.requestCount)
        }finally {client.close();server.shutdown()}
    }
}

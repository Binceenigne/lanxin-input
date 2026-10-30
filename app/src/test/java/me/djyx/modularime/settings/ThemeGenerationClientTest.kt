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
    @Test fun rejectsOversizedEnvelopeAndPaletteName(){rejects(envelope()+" ".repeat(65537));rejects(envelope(palette().put("name","甲".repeat(41))))}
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
                assertFalse(body.getBoolean("stream"))
                assertTrue(body.getJSONArray("messages").getJSONObject(0).getString("content").contains("2到4字"))
            }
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

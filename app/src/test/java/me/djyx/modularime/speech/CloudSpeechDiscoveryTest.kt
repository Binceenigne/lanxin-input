package me.djyx.modularime.speech

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class CloudSpeechDiscoveryTest {
    private val base="https://dashscope.aliyuncs.com/compatible-mode/v1"
    private fun discovery(server:MockWebServer)=CloudSpeechDiscovery(OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .addInterceptor {chain->chain.proceed(chain.request().newBuilder().url(server.url(chain.request().url.encodedPath)).build())}.build())
    @Test fun catalogueIsSameOriginFilteredAndBoundedBeforeActualSessionProbe(){
        MockWebServer().use {server->
            server.start();server.enqueue(MockResponse().setBody("""{"data":[{"id":"chat-only"},{"id":"qwen3-asr-flash-realtime-2025-10-27"},{"id":"qwen3-asr-flash-realtime"},{"id":"qwen3-asr-flash-realtime"}]}"""))
            val discover=discovery(server)
            try{
                assertEquals(listOf(CloudSpeechProbe.DEFAULT_MODEL,"qwen3-asr-flash-realtime-2025-10-27"),discover.models(base,"fixture-token"))
                val request=server.takeRequest();assertEquals("/compatible-mode/v1/models",request.path);assertEquals("GET",request.method)
                assertEquals(0L,request.bodySize);assertEquals("Bearer fixture-token",request.getHeader("Authorization"))
            }finally{discover.close()}
        }
    }
    @Test fun redirectsAreNeverFollowedAndDoNotPretendAConfirmedVoiceModel(){
        MockWebServer().use {server->server.start();server.enqueue(MockResponse().setResponseCode(302).setHeader("Location","https://other.invalid/models"))
            val discover=discovery(server)
            try{assertEquals(listOf(CloudSpeechProbe.DEFAULT_MODEL),discover.models(base,"fixture-token"));assertEquals(1,server.requestCount)}finally{discover.close()}
        }
    }
    @Test fun explicitModelSkipsCatalogueAndUnsupportedOriginsCannotReadOrSendCredentials(){
        MockWebServer().use {server->server.start();val discover=discovery(server)
            try{
                assertEquals(listOf(CloudSpeechProbe.DEFAULT_MODEL),discover.models(base,"fixture-token",CloudSpeechProbe.DEFAULT_MODEL))
                assertTrue(runCatching {discover.models("https://other.invalid/v1","fixture-token")}.isFailure)
                assertTrue(runCatching {discover.models(base,"fixture-token","chat-only")}.isFailure)
                assertTrue(runCatching {discover.models(base,"fixture-token",allowed={false})}.isFailure)
                assertEquals(0,server.requestCount)
            }finally{discover.close()}
        }
    }
}

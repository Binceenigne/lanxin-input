package me.djyx.modularime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.settings.BetaEnrollment
import me.djyx.modularime.ai.CompletionClient
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BetaEnrollmentTest {
    @Test fun privateBetaVoiceCompletesARealSessionWithoutMicrophoneOrAudio(){
        assumeTrue("Zero-audio live replay requires explicit opt-in",InstrumentationRegistry.getArguments().getString("betaProviderReplay")=="true")
        val config=BetaEnrollment.load(InstrumentationRegistry.getInstrumentation().targetContext)
        assumeTrue("This build has no locally supplied beta asset",config!=null)
        val done=java.util.concurrent.CountDownLatch(1)
        val result=java.util.concurrent.atomic.AtomicReference<me.djyx.modularime.speech.CloudSpeechProbe.Result>()
        val probe=me.djyx.modularime.speech.CloudSpeechProbe()
        try{
            probe.probe(config!!.speechConfig()){result.set(it);done.countDown()}
            assertTrue("Zero-audio session timed out",done.await(35,java.util.concurrent.TimeUnit.SECONDS))
            assertTrue("Real voice session configuration failed",result.get().success)
        }finally{probe.close()}
    }
    @Test fun privateBetaCanCompleteOneSyntheticRequestWhenExplicitlyRequested(){
        assumeTrue("Real network request requires explicit opt-in",InstrumentationRegistry.getArguments().getString("betaProviderReplay")=="true")
        val config=BetaEnrollment.load(InstrumentationRegistry.getInstrumentation().targetContext)
        assumeTrue("This build has no locally supplied beta asset",config!=null)
        config!!
        val done=java.util.concurrent.CountDownLatch(1);val output=java.util.concurrent.atomic.AtomicReference<String>("")
        val error=java.util.concurrent.atomic.AtomicReference<String>();val client=CompletionClient()
        val start=android.os.SystemClock.uptimeMillis()
        try {
            client.requestWork(CompletionClient.Config(config.base,config.credential(config.base,config.model),config.model),
                CompletionClient.Work("","写一句简短的周末问候。",CompletionClient.Task.WRITE,maxTokens=128,thinking="disabled")) {event->
                when(event){is CompletionClient.Event.Text->{output.set(event.text);if(event.done)done.countDown()};is CompletionClient.Event.Error->{error.set(event.message);done.countDown()}}
            }
            assertTrue("The real beta SSE request timed out",done.await(45,java.util.concurrent.TimeUnit.SECONDS))
            assertNull("The real beta provider returned an error",error.get());assertTrue(output.get().isNotBlank())
            InstrumentationRegistry.getInstrumentation().sendStatus(2,android.os.Bundle().apply {putString("stream","BETA_PROVIDER_SSE chars=${output.get().length} elapsed_ms=${android.os.SystemClock.uptimeMillis()-start}\n")})
        }finally{client.close()}
    }
    @Test fun privateEnrollmentCannotRouteItsCredentialToAnEditedEndpointOrModel(){
        val config=BetaEnrollment.load(InstrumentationRegistry.getInstrumentation().targetContext)
        assumeTrue("This build has no locally supplied beta asset",config!=null)
        config!!
        assertTrue(config.accepts("ddjjyyxx"));assertFalse(config.accepts("other"))
        assertTrue(config.credential(config.base,config.model).isNotBlank())
        assertTrue(runCatching {config.credential("https://unrelated.invalid/v1",config.model)}.isFailure)
        assertTrue(runCatching {config.credential(config.base,"another-model")}.isFailure)
    }
}

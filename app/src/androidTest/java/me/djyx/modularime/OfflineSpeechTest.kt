package me.djyx.modularime
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.speech.SpeechModel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/** Official model-package fixtures, not microphone recordings or invented transcripts. */
@RunWith(AndroidJUnit4::class)
class OfflineSpeechTest {
    @Test fun actualOnnxDecodesChineseAndEnglish(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        for(language in listOf("zh","en","zh")){
            val requested=if(language=="en")"en"else"auto"
            SpeechModel.prewarm(instrumentation.targetContext,requested)
            // Queue barrier ensures prewarming completed before the real audio decode.
            SpeechModel.worker.submit {assertTrue(SpeechModel.ready)}.get(120,TimeUnit.SECONDS)
            val wav=instrumentation.context.assets.open("speech/$language.wav").use {it.readBytes()}
            val data=ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);data.position(12)
            var samples=FloatArray(0);var sampleRate=0
            while(data.remaining()>=8){
                val name=ByteArray(4);data.get(name);val size=data.int;val start=data.position()
                when(String(name,Charsets.US_ASCII)){
                    "fmt "->{assertEquals(1,data.short.toInt());assertEquals(1,data.short.toInt());sampleRate=data.int}
                    "data"->{samples=FloatArray(size/2){data.short/32768f}}
                }
                data.position(start+size+(size%2))
            }
            assertEquals(16000,sampleRate);assertTrue(samples.isNotEmpty())
            try {
                val result=SpeechModel.worker.submit<String>{SpeechModel.recognize(instrumentation.targetContext,samples,requested)}.get(120,TimeUnit.SECONDS)
                assertTrue("No real decoded output",result.isNotBlank())
                if(language=="zh")assertTrue(result.any {it in '\u4e00'..'\u9fff'})
                else assertTrue(result.count {it in 'a'..'z' || it in 'A'..'Z'}>=12)
            }finally{samples.fill(0f);wav.fill(0)}
        }
    }
}

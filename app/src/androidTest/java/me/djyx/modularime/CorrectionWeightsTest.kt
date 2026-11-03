package me.djyx.modularime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.engine.RimeNative
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Real JNI/session isolation; supplied strings are fixed test fixtures, never captured input. */
@RunWith(AndroidJUnit4::class)
class CorrectionWeightsTest {
    private fun <T> await(run:((Result<T>)->Unit)->Unit):T {
        val ready=CountDownLatch(1);val result=AtomicReference<Result<T>>()
        run {result.set(it);ready.countDown()};assertTrue(ready.await(180,TimeUnit.SECONDS));return result.get().getOrThrow()
    }
    @Test fun boundedWeightsAffectRealAlternativesWithoutLeakingToPrivateOrOtherSessions(){
        val engine=RimeEngine(InstrumentationRegistry.getInstrumentation().targetContext)
        val handles=mutableListOf<Long>()
        try {
            await<EngineFrame> {engine.start(SessionStamp(811,0),InputMode.ZH26,false,result=it)}
            val normal=RimeNative.createSession("modular_zh").also {handles+=it}
            val other=RimeNative.createSession("modular_zh").also {handles+=it}
            val private=RimeNative.createSession("modular_zh_private").also {handles+=it}
            val nine=RimeNative.createSession("modular_t9").also {handles+=it}
            assertEquals(1,RimeNative.setCorrectionWeights(normal,"sse\t2.0"))
            assertEquals(2.0,RimeNative.correctionBoost(normal,"sse"),0.0)
            for(handle in listOf(other,private,nine))assertEquals(0.0,RimeNative.correctionBoost(handle,"sse"),0.0)
            for(handle in listOf(private,nine)){
                assertEquals(0,RimeNative.setCorrectionWeights(handle,"sse\t2.0"))
                assertEquals(0.0,RimeNative.correctionBoost(handle,"sse"),0.0)
            }
            for(payload in listOf("bad", "ssa\tNaN", "ssa\t2.1", "ssa\t1.0\nssa\t1.0", "ssa\t0.0\nssa\t0.0", "xaa\t1.0")){
                assertTrue(runCatching {RimeNative.setCorrectionWeights(normal,payload)}.isFailure)
                assertEquals(2.0,RimeNative.correctionBoost(normal,"sse"),0.0)
            }
            fun candidates(handle:Long,raw:String):List<String>{
                RimeNative.command(handle,4,0)
                raw.forEach {RimeNative.command(handle,1,it.code)}
                val result=RimeNative.command(handle,10,0)
                return (0 until result[7].toInt()).map {result[8+it*2]}
            }
            var improved=false
            for((raw,rule,wanted) in listOf(Triple("fongqi","sfr","容器"),Triple("fong","sfr","荣"),Triple("hing","shb","病"))){
                assertEquals(1,RimeNative.setCorrectionWeights(normal,"$rule\t2.0"))
                val before=candidates(other,raw);val weighted=candidates(normal,raw)
                assertTrue(before.isNotEmpty());assertTrue(weighted.isNotEmpty())
                val upper=weighted.indexOf(wanted);val original=before.indexOf(wanted)
                InstrumentationRegistry.getInstrumentation().sendStatus(2,android.os.Bundle().apply {
                    putString("stream","fixed correction fixture $raw: target ranks=$original/$upper; before=${before.take(8)}, weighted=${weighted.take(8)}\n")
                })
                if(upper>=0&&(original<0||upper<original))improved=true
            }
            assertTrue("Learned credibility must change at least one real competing correction rank",improved)
            assertEquals(0,RimeNative.setCorrectionWeights(normal,""))
            assertEquals(0.0,RimeNative.correctionBoost(normal,"sse"),0.0)
            assertEquals(3,RimeNative.setCorrectionWeights(normal,"ihe\t1.5\ndii\t2.0\nthi\t1.0"))
            assertEquals(1.5,RimeNative.correctionBoost(normal,"ihe"),0.0)
            assertEquals(2.0,RimeNative.correctionBoost(normal,"dii"),0.0)
            assertEquals(0.0,RimeNative.correctionBoost(private,"ihe"),0.0)
            assertEquals(0,RimeNative.setCorrectionWeights(private,"ihe\t1.5\ndii\t2.0"))
        }finally {handles.forEach {RimeNative.destroySession(it)};engine.close()}
    }
}

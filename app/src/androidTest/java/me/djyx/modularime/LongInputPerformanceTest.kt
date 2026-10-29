package me.djyx.modularime

import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.engine.RimeNative
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil

/** Opt-in, real-engine sustained composition diagnostic. Never reads an editor or user text. */
@RunWith(AndroidJUnit4::class)
class LongInputPerformanceTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private class Metrics {
        private val values=linkedMapOf<String,MutableList<Double>>()
        fun add(name:String,value:Double){values.getOrPut(name){mutableListOf()}.add(value)}
        fun ms(name:String,nanos:Long)=add(name,nanos/1_000_000.0)
        fun json()=JSONObject().apply {values.forEach {(name,data)->
            val sorted=data.sorted();fun p(q:Double)=sorted[(ceil(q*sorted.size).toInt()-1).coerceAtLeast(0)]
            put(name,JSONObject().put("count",data.size).put("p50",p(.5)).put("p95",p(.95)).put("max",sorted.last()).put("mean",data.average()))
        }}
    }
    private fun <T> await(action:((Result<T>)->Unit)->Unit):T {
        val done=CountDownLatch(1);val value=AtomicReference<Result<T>>()
        action {value.set(it);done.countDown()}
        assertTrue("Engine timeout",done.await(180,TimeUnit.SECONDS));return value.get().getOrThrow()
    }
    private fun stats()=listOf("art.gc.gc-count","art.gc.gc-time","art.gc.bytes-allocated","art.gc.blocking-gc-count","art.gc.blocking-gc-time")
        .associateWith {Debug.getRuntimeStat(it)?.toLongOrNull()?:0}
    private fun memory(metrics:Metrics,name:String,before:Map<String,Long>){
        stats().forEach {(key,value)->metrics.add("${name}_${key.removePrefix("art.gc.").replace('-','_')}",(value-before.getValue(key)).coerceAtLeast(0).toDouble())}
        val info=Debug.MemoryInfo();Debug.getMemoryInfo(info)
        metrics.add("${name}_pss_kib",info.totalPss.toDouble())
        metrics.add("${name}_java_heap_bytes",(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory()).toDouble())
        metrics.add("${name}_native_heap_bytes",Debug.getNativeHeapAllocatedSize().toDouble())
    }
    private fun digest(parts:List<String>)=MessageDigest.getInstance("SHA-256").digest(parts.joinToString("\u0000").toByteArray())
        .joinToString(""){"%02x".format(it)}
    private fun fixture(length:Int):String {
        val phrase="jintiantianqihenhaowoxiangqugongyuansanburanhouhuijiagongzuo"
        return phrase.repeat((length+phrase.length-1)/phrase.length).take(length)
    }
    private fun ruleFixture()=(0 until 26).flatMap {first->(1..5).map {delta->
        "${if((first+delta)%2==0)'s'else't'}${'a'+first}${'a'+(first+delta)%26}\t2.0"
    }}.take(128).joinToString("\n")
    /** Balanced, warmed, same-process A/B isolates profile lookup from process/startup variance. */
    private fun paired(maxLength:Int,rounds:Int){
        val metrics=Metrics();val fingerprints=JSONObject();val engine=RimeEngine(instrumentation.targetContext)
        try {
            await<EngineFrame> {engine.start(SessionStamp(99_800_000,0),InputMode.ZH26,true,result=it)}
            val handle=RimeEngine::class.java.getDeclaredField("handle").apply {isAccessible=true}.getLong(engine)
            val raw=fixture(maxLength);val rules=ruleFixture()
            fun profile(name:String){assertEquals(if(name=="empty")0 else 128,RimeNative.setCorrectionWeights(handle,if(name=="empty")""else rules));RimeNative.command(handle,4,0)}
            for(name in listOf("empty","full","full","empty")){
                profile(name);raw.forEach {RimeNative.command(handle,1,it.code)};assertEquals(raw,RimeNative.command(handle,7,0)[3])
            }
            repeat(rounds){for(name in listOf("empty","full","full","empty")){
                profile(name);val before=stats();val tail=mutableListOf<Double>();val tailCpu=mutableListOf<Double>()
                raw.forEachIndexed {index,key->
                    val started=SystemClock.elapsedRealtimeNanos();val cpu=Debug.threadCpuTimeNanos()
                    val result=RimeNative.command(handle,1,key.code)
                    val elapsed=(SystemClock.elapsedRealtimeNanos()-started)/1_000_000.0;val elapsedCpu=(Debug.threadCpuTimeNanos()-cpu)/1_000_000.0
                    assertEquals(raw.take(index+1),result[0])
                    if(index>=maxLength*2/3){metrics.add("${name}_tail_ms",elapsed);metrics.add("${name}_tail_cpu_ms",elapsedCpu);tail+=elapsed;tailCpu+=elapsedCpu}
                    if(index+1 in setOf(16,32,64,96,maxLength)){
                        val keyName="length_${index+1}";val hash=digest(result.toList())
                        if(fingerprints.has(keyName))assertEquals("Rule profile changed this exact synthetic fixture",fingerprints.getString(keyName),hash)else fingerprints.put(keyName,hash)
                    }
                }
                fun p95(values:List<Double>)=values.sorted()[(ceil(values.size*.95).toInt()-1).coerceAtLeast(0)]
                metrics.add("${name}_trace_p95_ms",p95(tail));metrics.add("${name}_trace_cpu_p95_ms",p95(tailCpu))
                assertEquals(raw,RimeNative.command(handle,7,0)[3]);memory(metrics,name,before)
            }}
        }finally{engine.close()}
        val report=JSONObject().put("schema",1).put("max_length",maxLength).put("rounds",rounds).put("stage","jni")
            .put("correction_weights","paired").put("same_process_balanced",true).put("debuggable",BuildConfig.DEBUG)
            .put("abi",android.os.Build.SUPPORTED_ABIS[0]).put("candidate_fingerprints",fingerprints).put("metrics",metrics.json())
        instrumentation.sendStatus(2,Bundle().apply {putString("stream","LONG_INPUT_PERF_JSON $report\n")})
    }
    @Test fun sustainedUncommittedPinyin(){
        val args=InstrumentationRegistry.getArguments()
        assumeTrue("Enable with -e benchmarkLongInput true",args.getString("benchmarkLongInput")=="true")
        val rounds=(args.getString("longInputRounds")?.toIntOrNull()?:1).coerceIn(1,3)
        val maxLength=(args.getString("longInputMax")?.toIntOrNull()?:96).coerceIn(32,192)
        val stage=args.getString("longInputStage","all");require(stage in setOf("all","jni","queue"))
        val correctionMode=args.getString("longInputCorrectionWeights","none");require(correctionMode in setOf("none","empty","full","paired"))
        if(correctionMode=="paired"){require(stage=="jni");paired(maxLength,rounds);return}
        val metrics=Metrics();val fingerprints=JSONObject();val engine=RimeEngine(instrumentation.targetContext)
        val epoch=99_700_000L;var revision=0L
        val overall=SystemClock.elapsedRealtimeNanos()
        try {
            await<EngineFrame> {engine.start(SessionStamp(epoch,revision),InputMode.ZH26,correctionMode!="none",result=it)}
            val field=RimeEngine::class.java.getDeclaredField("handle").apply {isAccessible=true}
            val handle=field.getLong(engine);assertTrue(handle!=0L)
            // Start/clear all execute on the ordered worker before direct JNI timing begins.
            await<EngineFrame> {engine.command(SessionStamp(epoch,++revision),4,result=it)}
            if(correctionMode!="none"){
                val rules=if(correctionMode=="empty")""else ruleFixture()
                assertEquals(if(correctionMode=="empty")0 else 128,RimeNative.setCorrectionWeights(handle,rules))
            }
            "nihao".forEach {RimeNative.command(handle,1,it.code)};RimeNative.command(handle,7,0)
            if(stage!="queue"){
                val before=stats();val phase=SystemClock.elapsedRealtimeNanos()
                repeat(rounds){
                    RimeNative.command(handle,4,0)
                    val raw=fixture(maxLength)
                    raw.forEachIndexed {index,key->
                        val started=SystemClock.elapsedRealtimeNanos();val cpu=Debug.threadCpuTimeNanos()
                        val result=RimeNative.command(handle,1,key.code)
                        val bucket=if(index<16)"001_016"else if(index<32)"017_032"else if(index<64)"033_064"else if(index<96)"065_096"else "097_plus"
                        metrics.ms("jni_${bucket}_ms",SystemClock.elapsedRealtimeNanos()-started)
                        metrics.ms("jni_${bucket}_cpu_ms",Debug.threadCpuTimeNanos()-cpu)
                        assertEquals("Native lost uncommitted keys",raw.take(index+1),result[0])
                        if(index+1 in setOf(16,32,64,96,maxLength))fingerprints.put("length_${index+1}",digest(result.toList()))
                    }
                    val result=RimeNative.command(handle,7,0)
                    assertEquals("Raw Enter changed source spelling",raw,result[3]);assertEquals("",result[0])
                }
                metrics.ms("jni_phase_elapsed_ms",SystemClock.elapsedRealtimeNanos()-phase);memory(metrics,"jni",before)
            }
            if(stage!="jni"){
                // Both instant stress and 25ms pacing; last-quarter latency catches queue growth.
                for(pacing in listOf(0L,25L))repeat(rounds){
                    await<EngineFrame> {engine.command(SessionStamp(epoch,++revision),4,result=it)}
                    val raw=fixture(maxLength);val done=CountDownLatch(raw.length+1)
                    val error=AtomicReference<String?>(null);var delivered=0;var commits=0
                    val before=stats();val phase=SystemClock.elapsedRealtimeNanos();val sent=LongArray(raw.length)
                    raw.forEachIndexed {index,key->
                        if(pacing>0)SystemClock.sleep(pacing)
                        sent[index]=SystemClock.elapsedRealtimeNanos()
                        engine.command(SessionStamp(epoch,++revision),1,key.code){result->
                            try {
                                if(delivered++!=index)error.compareAndSet(null,"Callback order changed")
                                result.onSuccess {frame->
                                    val bucket=if(index<16)"001_016"else if(index<32)"017_032"else if(index<64)"033_064"else if(index<96)"065_096"else "097_plus"
                                    metrics.ms("queue_${pacing}_${bucket}_latency_ms",SystemClock.elapsedRealtimeNanos()-sent[index])
                                    if(frame.commit.isNotEmpty())error.compareAndSet(null,"Unexpected early commit")
                                    // A skipped display snapshot is permitted; every final state is re-queried below.
                                }.onFailure {error.compareAndSet(null,"Native command failed")}
                            }finally{done.countDown()}
                        }
                    }
                    val submitted=SystemClock.elapsedRealtimeNanos()
                    engine.command(SessionStamp(epoch,++revision),7){result->
                        try {
                            if(delivered++!=raw.length)error.compareAndSet(null,"Commit order changed")
                            result.onSuccess {if(it.commit==raw&&it.raw.isEmpty())commits++ else error.compareAndSet(null,"Queued raw commit lost or changed keys")}
                                .onFailure {error.compareAndSet(null,"Queued commit failed")}
                        }finally{done.countDown()}
                    }
                    assertTrue("Queued native timeout",done.await(180,TimeUnit.SECONDS))
                    assertNull(error.get());assertEquals(1,commits)
                    metrics.ms("queue_${pacing}_drain_ms",SystemClock.elapsedRealtimeNanos()-submitted)
                    metrics.ms("queue_${pacing}_elapsed_ms",SystemClock.elapsedRealtimeNanos()-phase)
                    metrics.add("queue_${pacing}_delivered",delivered.toDouble());memory(metrics,"queue_$pacing",before)
                }
            }
        }finally {engine.close()}
        metrics.ms("total_ms",SystemClock.elapsedRealtimeNanos()-overall)
        val report=JSONObject().put("schema",1).put("max_length",maxLength).put("rounds",rounds).put("stage",stage).put("correction_weights",correctionMode)
            .put("debuggable",BuildConfig.DEBUG).put("abi",android.os.Build.SUPPORTED_ABIS[0])
            .put("candidate_fingerprints",fingerprints).put("metrics",metrics.json())
        instrumentation.sendStatus(2,Bundle().apply {putString("stream","LONG_INPUT_PERF_JSON $report\n")})
    }
}

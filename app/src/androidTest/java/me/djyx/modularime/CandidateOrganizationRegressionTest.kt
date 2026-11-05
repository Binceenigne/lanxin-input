package me.djyx.modularime

import android.os.Bundle
import android.system.Os
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.engine.RimeNative
import me.djyx.modularime.resources.ResourceCatalog
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Real installed/checksummed dictionaries and grammar. Fixed synthetic input only. */
@RunWith(AndroidJUnit4::class)
class CandidateOrganizationRegressionTest {
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private fun candidates(a:Array<String>):List<Candidate>{
        val count=a[7].toInt();val meta=8+count*2
        assertEquals("ce1",a[meta+4]);assertEquals("ca1",a[meta+5+count])
        return (0 until count).map {i->
            val e=CorrectionMetadata.decode(a[meta+5+i],a[0])
            Candidate(a[8+i*2],a[9+i*2],a[meta+6+count+i].toInt(),nativeAbsolute=true,corrections=e.edits,consumedRaw=e.consumedRaw)
        }
    }
    @Test fun realCoverageGroupsRetainRawInputAndSelectActualPrefixes(){
        val context=ResourceTestFixtures.isolatedContext("candidate-organization")
        ResourceTestFixtures.seedDictionaries(context)
        val live=ResourceCatalog(inst.targetContext);val spec=live.specs.single {it.group=="grammar"}
        val source=checkNotNull(live.installed(spec)){"Install the checksum-verified public grammar before this native integration test"}
        val target=ResourceCatalog(context).destination(spec);target.parentFile!!.mkdirs()
        runCatching {Os.link(source.absolutePath,target.absolutePath)}.getOrElse {source.copyTo(target)}
        val latch=CountDownLatch(1);val result=AtomicReference<Result<Unit>>()
        RimeEngine.withIsolatedRuntimeForTest(context,{
            val id=RimeNative.createSession("modular_zh");check(id!=0L)
            fun type(raw:String){RimeNative.command(id,4,0);raw.forEach {RimeNative.command(id,1,it.code)}}
            try {
                for((raw,first,prefix,bound)in listOf(
                    listOf("nihao","你好","你","16"),listOf("woaini","我爱你","我","32"),
                    listOf("maodie","耄耋","猫","24"),listOf("xiaoxizhuang","小西装","小","40"),
                    listOf("lanxuciqiao","","岚","40"),listOf("xi'an","西安","西","20"))){
                    type(raw);val initial=RimeNative.command(id,0,0);assertEquals(raw,initial[0])
                    val all=candidates(RimeNative.command(id,10,0))
                    if(first.isNotEmpty())assertEquals(raw,first,all.first().text)
                    val index=all.indexOfFirst {it.text==prefix&&it.corrections.isEmpty()&&it.consumedRaw in 1 until raw.length}
                    assertTrue("$raw real prefix $prefix absent or too late: $index",index in 0 until bound.toInt())
                    val selected=RimeNative.command(id,11,all[index].index)
                    assertEquals(prefix,selected[3]);assertTrue(raw,selected[0].isNotEmpty())
                    assertEquals(raw,raw.substring(all[index].consumedRaw).trimStart('\''),selected[0])
                    val tail=RimeNative.command(id,7,0);assertEquals(selected[0],tail[3])
                    inst.sendStatus(2,Bundle().apply {putString("stream","ORGANIZED $raw prefix=$prefix ordinal=${index+1}\n")})
                }
                // Intentional initials keep a rich whole-phrase choice set.
                type("nh");val initial=candidates(RimeNative.command(id,10,0))
                assertTrue(initial.take(16).count {it.consumedRaw==2&&it.text.length>=2}>=12)
                // The late stream still exists and every page exposes real absolute addresses.
                type("nihao");val late=candidates(RimeNative.command(id,10,64));assertTrue(late.isNotEmpty());assertEquals(64,late.first().index)
                RimeNative.command(id,5,0);val page=candidates(RimeNative.command(id,0,0));assertTrue(page.first().index>=8)
                val chosen=RimeNative.command(id,11,page.first().index);assertEquals(page.first().text,chosen[3])
            } finally {RimeNative.destroySession(id)}
        }){result.set(it.map {Unit});latch.countDown()}
        try {assertTrue(latch.await(180,TimeUnit.SECONDS));result.get().getOrThrow()}
        finally {ResourceTestFixtures.cleanup(context)}
    }
}

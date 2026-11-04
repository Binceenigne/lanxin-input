package me.djyx.modularime

import android.os.SystemClock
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

/** Real public dictionaries/grammar; isolated native sessions, no captured input. */
@RunWith(AndroidJUnit4::class)
class PinyinCorrectionRegressionTest {
    private fun frame(data:Array<String>):EngineFrame {
        val n=data[7].toInt();val offset=8+n*2;val known=data.getOrNull(offset+4)=="ce1"
        return EngineFrame(raw=data[0],preedit=data[1],preview=data[2],commit=data[3],
            page=data[4].toInt(),hasNext=data[5]=="1",
            candidates=(0 until n).map {i->val metadata=CorrectionMetadata.decode(data.getOrNull(offset+5+i).orEmpty(),data[0])
                Candidate(data[8+i*2],data[9+i*2],i,corrections=metadata.edits,fullSpelling=metadata.fullSpelling,consumedRaw=metadata.consumedRaw)},
            selectionStart=data[offset].toInt(),selectionEnd=data[offset+1].toInt(),caret=data[offset+2].toInt(),
            rawCaret=data[offset+3].toInt(),nativeCorrectionMetadata=known)
    }
    @Test fun editsLiteralGuardsRawConsumptionAndCrossJointPartialSelection(){
        val inst=InstrumentationRegistry.getInstrumentation();val context=ResourceTestFixtures.isolatedContext("correction-regression")
        try {
            val source=ResourceCatalog(inst.targetContext);val target=ResourceCatalog(context)
            source.specs.filter {it.group in setOf("dictionary","grammar")}.forEach {spec->
                val from=checkNotNull(source.installed(spec));val to=target.destination(spec);to.parentFile!!.mkdirs()
                runCatching {Os.link(from.absolutePath,to.absolutePath)}.getOrElse {from.copyTo(to)}
                check(target.installed(spec)!=null)
            }
            val done=CountDownLatch(1);val outcome=AtomicReference<Result<Unit>>()
            RimeEngine.withIsolatedRuntimeForTest(context,{
                val handle=RimeNative.createSession("modular_zh_private")
                fun command(op:Int,value:Int=0)=frame(RimeNative.command(handle,op,value))
                fun type(raw:String):EngineFrame {
                    command(4);raw.forEach {assertEquals("Typing may not auto-commit", "",command(1,it.code).commit)}
                    return command(0).also {assertEquals(raw,it.raw)}
                }
                try {
                    for((raw,wanted,kind) in listOf(
                        Triple("shebgqi","生气",CorrectionKind.REPLACE),Triple("ghuangkou","窗口",CorrectionKind.REPLACE),
                        Triple("ziajian","再见",CorrectionKind.TRANSPOSE),Triple("pengyuo","朋友",CorrectionKind.TRANSPOSE),
                        Triple("xhiuan","喜欢",CorrectionKind.TRANSPOSE),Triple("znemele","怎么了",CorrectionKind.TRANSPOSE),
                        Triple("shngqi","生气",CorrectionKind.MISSING),Triple("pengyouu","朋友",CorrectionKind.EXTRA),
                        Triple("shengqii","生气",CorrectionKind.EXTRA),Triple("shengkqi","生气",CorrectionKind.EXTRA))){
                        val value=type(raw);val first=value.candidates.first()
                        assertEquals(raw,wanted,first.text);assertEquals(raw,listOf(kind),first.corrections.map {it.kind})
                        assertTrue(raw,first.fullSpelling);assertEquals(raw,command(7).commit)
                        type(raw);val accepted=command(2,0)
                        assertEquals(raw,wanted,accepted.commit);assertEquals(raw,"",accepted.raw)
                    }
                    for(raw in listOf("shneg","sheg","shengg","shebg")){
                        type(raw);val value=command(10,0)
                        val repaired=value.candidates.firstOrNull {it.comment=="sheng"&&it.corrections.isNotEmpty()}
                        assertNotNull("A whole corrected syllable must remain available alongside legitimate shorthand: $raw",repaired)
                        val accepted=command(11,repaired!!.index);assertEquals(repaired.text,accepted.commit);assertEquals("",accepted.raw)
                        type(raw)
                        assertEquals(raw,command(7).commit)
                    }
                    for((raw,wanted) in listOf("shenqi" to "神奇","shia" to "是啊","jinjianceng" to "金渐层",
                        "hedianreshui" to "喝点热水","hedianjishu" to "核电技术","xi''an" to "西安")){
                        val value=type(raw);assertEquals(raw,wanted,value.candidates.first().text)
                        assertTrue(raw,value.candidates.first().corrections.isEmpty());assertEquals(raw,command(7).commit)
                    }
                    for(raw in listOf("n","b","nb","nh","nhao","nu","lu","nv","lv","nve","lve","jvzi","shengq","zh'ne","shng")){
                        val value=type(raw);assertTrue(raw,value.candidates.isNotEmpty())
                        assertTrue("No marker for genuine spelling/initial/umlaut: $raw",value.candidates.first().corrections.isEmpty())
                        assertEquals(raw,command(7).commit)
                    }
                    for(raw in listOf("v","va","ve","java","vscode")){
                        val value=type(raw);assertTrue(raw,value.candidates.none {PreeditMapping.allowsChineseCandidate(raw,it)})
                        assertEquals(raw,command(7).commit)
                    }
                    val typo=type("svijie");assertEquals("世界",typo.candidates.first().text)
                    assertTrue(PreeditMapping.allowsChineseCandidate(typo.raw,typo.candidates.first()))
                    type("shebgqi");command(8,4);assertEquals("shegqi",command(1,0xff08).raw)
                    val fixed=command(1,'n'.code);assertEquals("shengqi",fixed.raw)
                    val whole=command(8,fixed.raw.length);assertEquals("生气",whole.candidates.first().text)
                    assertTrue(whole.candidates.first().corrections.isEmpty())
                    for((raw,prefix,suffix,word) in listOf(
                        listOf("xhiuan","喜","huan","欢"),listOf("shngqi","生","qi","气"),listOf("woaini","我","aini","爱你"))){
                        type(raw);val menu=command(10,0);val selected=menu.candidates.firstOrNull {it.text==prefix}
                        assertNotNull("Partial candidate missing for $raw",selected)
                        val next=command(11,selected!!.index);assertEquals(prefix,next.commit);assertEquals(suffix,next.raw)
                        val ending=next.candidates.firstOrNull {it.text==word};assertNotNull("Suffix candidate missing for $raw",ending)
                        assertEquals(word,command(2,ending!!.index).commit);assertEquals("",command(0).raw)
                        type(raw);val fresh=command(10,0).candidates.first {it.text==prefix}
                        repeat(fresh.index/8){command(5)} // Rime change_page(false) advances.
                        val page=command(0)
                        assertEquals("Physical confirmation uses the current menu, never an older composition index",prefix,page.candidates[fresh.index%8].text)
                        val digit=command(12,'1'.code+fresh.index%8)
                        assertEquals("Physical digit must preserve the same prefix carry",prefix,digit.commit)
                        assertEquals(suffix,digit.raw)
                    }
                    RimeNative.setPhysicalKeyboard(handle,true)
                    assertFalse("PC geometry must not inherit mobile G/C neighbors",type("ghuangkou").candidates.any {it.text=="窗口"})
                    RimeNative.setPhysicalKeyboard(handle,false)
                    assertEquals("窗口",type("ghuangkou").candidates.first().text)
                    for(raw in listOf("sj".repeat(64)+"k","xi'an","z'ne'me'le")){
                        type(raw);assertEquals(raw,command(7).commit)
                    }
                }finally {RimeNative.destroySession(handle)}
                val nine=RimeNative.createSession("modular_t9_private")
                try {
                    "64426".forEach {RimeNative.command(nine,1,it.code)}
                    val value=frame(RimeNative.command(nine,0,0));assertTrue(value.candidates.any {it.text=="你好"})
                    assertTrue(value.candidates.all {it.corrections.isEmpty()});assertEquals("64426",RimeNative.command(nine,7,0)[3])
                }finally {RimeNative.destroySession(nine)}
            },{outcome.set(it);done.countDown()})
            assertTrue("Real correction regression timed out",done.await(5,TimeUnit.MINUTES));outcome.get().getOrThrow()
        }finally {ResourceTestFixtures.cleanup(context)}
    }
}

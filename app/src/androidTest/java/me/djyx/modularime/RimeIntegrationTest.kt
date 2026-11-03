package me.djyx.modularime
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.engine.RimeEngine
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import android.content.Intent
import me.djyx.modularime.settings.MainActivity

/** Requires fetched dictionary and compiled JNI. This test is not a fake word-table test. */
@RunWith(AndroidJUnit4::class)
class RimeIntegrationTest {
    @Test fun singleNeighborOrLetterTranspositionUsesARealWordAndExactWave(){
        val engine=RimeEngine(InstrumentationRegistry.getInstrumentation().targetContext);var revision=0L;var epoch=520L
        fun command(op:Int,value:Int=0)=await {engine.command(SessionStamp(epoch,++revision),op,value,it)}
        try {
            for(learn in listOf(false,true)){
                epoch++;revision=0
                await {engine.start(SessionStamp(epoch,0),InputMode.ZH26,learn,result=it)}
                for((raw,wanted,wave) in listOf(
                    Triple("shebgqi","生气",3..3),Triple("shebg'qi","生气",3..3),Triple("shehgqi","生气",3..3),
                    Triple("shnegqi","生气",2..3),Triple("shneg'qi","生气",2..3),
                    Triple("znemele","怎么了",1..2),Triple("zne'me'le","怎么了",1..2))){
                    command(4);raw.forEach {command(1,it.code)}
                    val frame=command(0)
                    assertEquals("Single bounded correction for $raw / learning=$learn",wanted,frame.candidates.first().text)
                    val plain=raw.replace("'","")
                    assertEquals(if(wanted=="怎么了")"zne'me'le" else plain.take(5)+"'"+plain.drop(5),frame.preedit)
                    assertEquals(listOf(wave),PreeditMapping.correctedRanges(frame))
                    assertEquals(raw,command(7).commit)
                    raw.forEach {command(1,it.code)}
                    assertEquals(wanted,command(2,0).commit)
                }
                for((raw,wanted) in listOf("shengqi" to "生气","shenqi" to "神奇","nhao" to "你好","zenmele" to "怎么了")){
                    command(4);raw.forEach {command(1,it.code)};val frame=command(0)
                    assertEquals(wanted,frame.candidates.first().text)
                    assertTrue(PreeditMapping.correctedRanges(frame).isEmpty())
                    assertEquals(raw,command(7).commit)
                }
                for(raw in listOf("b","n","nb","zhg","shengq","nv","lv","nve","lve","z'ne'me'le","zh'ne")){
                    command(4);raw.forEach {command(1,it.code)};val frame=command(0)
                    assertTrue(frame.candidates.isNotEmpty())
                    assertTrue("Legitimate shorthand/umlaut/completion must not get a wave: $raw / ${frame.preedit} / ${frame.candidates.take(2)}",PreeditMapping.correctedRanges(frame).isEmpty())
                    if(raw=="z'ne'me'le")assertFalse("Correction must not cross an explicit boundary",frame.candidates.any {it.text=="怎么了"})
                    assertEquals(raw,command(7).commit)
                }
                for((raw,display) in listOf("shia" to "shi'a","shian" to "shi'an")){
                    command(4);raw.forEach {command(1,it.code)};val frame=command(0)
                    assertEquals("An exact full-syllable path must win over a cross-joint swap",display,frame.preedit)
                    assertTrue(frame.candidates.isNotEmpty())
                    assertFalse("A legal exact path must not be replaced by 晒",frame.candidates.first().text=="晒")
                    assertTrue(PreeditMapping.correctedRanges(frame).isEmpty())
                    assertEquals(raw,command(7).commit)
                }
            }
        }finally{engine.close()}
    }
    @Test fun mixedInitialSpellingUsesRealDictionaryEvidence(){
        val engine=RimeEngine(InstrumentationRegistry.getInstrumentation().targetContext);var revision=0L
        fun command(op:Int,value:Int=0)=await {engine.command(SessionStamp(510,++revision),op,value,it)}
        try {
            await {engine.start(SessionStamp(510,0),InputMode.ZH26,false,result=it)}
            for(raw in listOf("jinjianceng","jjianceng","jjc","j'jian'ceng")){
                command(4);raw.forEach {command(1,it.code)}
                val frame=command(0)
                assertEquals(raw,frame.raw);assertTrue(frame.candidates.isNotEmpty())
                val expected=when(raw){"jinjianceng"->"jin'jian'ceng";"jjc"->"j'j'c";else->"j'jian'ceng"}
                assertTrue("Mixed spelling must retain its final source syllable: $raw / ${frame.preedit}",frame.preedit.endsWith("'"+expected.substringAfterLast('\'')))
                assertEquals("No raw letter may be clipped by a new boundary interpretation",raw.replace("'",""),frame.preedit.replace("'",""))
                if(frame.candidates.first().corrections.isEmpty())assertEquals(expected,frame.preedit)
                // Only these fixed synthetic fixtures enter diagnostic status, never user text.
                InstrumentationRegistry.getInstrumentation().sendStatus(2,android.os.Bundle().apply {putString("stream","fixture $raw: ${frame.preedit} / ${frame.candidates.take(5).map {it.text}}\n")})
                assertEquals(raw,command(7).commit)
            }
        }finally{engine.close()}
    }
    @Test fun fullSpellingAmbiguityAbbreviationsAndCorrectionRemainAvailable(){
        val engine=RimeEngine(InstrumentationRegistry.getInstrumentation().targetContext);var revision=0L
        fun command(op:Int,value:Int=0)=await {engine.command(SessionStamp(511,++revision),op,value,it)}
        try {
            await {engine.start(SessionStamp(511,0),InputMode.ZH26,false,result=it)}
            for((raw,wanted) in listOf("xian" to listOf("先","西安"),"xi'an" to listOf("西安"),
                "nh" to listOf("你好"),"zhg" to listOf("中国"),"nihso" to listOf("你好"))){
                command(4);raw.forEach {command(1,it.code)}
                val frame=command(0)
                for(text in wanted)assertTrue("Missing real candidate $text for synthetic $raw",frame.candidates.any {it.text==text})
                assertEquals(raw,command(7).commit)
            }
        }finally{engine.close()}
    }
    @Test fun offlineGrammarDisambiguatesWithoutLearningAndPreservesRawCommit(){
        val engine=RimeEngine(InstrumentationRegistry.getInstrumentation().targetContext)
        var revision=0L;var epoch=200L
        fun command(op:Int,value:Int=0)=await {engine.command(SessionStamp(epoch,++revision),op,value,it)}
        try {
            // No API/client involved: the private schema cannot use a learned phrase override.
            for(learn in listOf(false,true)) {
                epoch++;revision=0
                await {engine.start(SessionStamp(epoch,0),InputMode.ZH26,learn,result=it)}
                for((raw,wanted) in listOf("hedianreshui" to "喝点热水","hedianjishu" to "核电技术","qianhouduanliantiao" to "前后端联调","woxianghedianreshui" to "我想喝点热水")) {
                    command(4)
                    raw.forEach {command(1,it.code)}
                    assertEquals("Grammar top candidate for $raw / learning=$learn",wanted,command(0).candidates.first().text)
                    assertEquals(raw,command(7).commit)
                }
            }
            for(learn in listOf(false,true)) {
                epoch++;revision=0
                await {engine.start(SessionStamp(epoch,0),InputMode.ZH9,learn,result=it)}
                "64426".forEach {command(1,it.code)}
                val f=command(0);val hello=f.candidates.firstOrNull {it.text=="你好"}
                assertNotNull("T9 grammar must retain real 你好 candidate",hello)
                assertEquals("你好",command(2,hello!!.index).commit)
            }
        } finally {engine.close()}
    }
    private fun await(action:((Result<EngineFrame>)->Unit)->Unit):EngineFrame {
        val latch=CountDownLatch(1);val answer=AtomicReference<Result<EngineFrame>>()
        action {answer.set(it);latch.countDown()}
        assertTrue("Native deployment/command timed out",latch.await(180,TimeUnit.SECONDS))
        return answer.get().getOrThrow()
    }
    @Test fun iteratorLoadsBeyondFirstMenuAndSelectsAbsoluteIndex(){
        val engine=RimeEngine(InstrumentationRegistry.getInstrumentation().targetContext);var revision=0L
        fun command(op:Int,value:Int=0)=await {engine.command(SessionStamp(105,++revision),op,value,it)}
        try {
            await {engine.start(SessionStamp(105,0),InputMode.ZH26,false,result=it)}
            "shi".forEach {command(1,it.code)}
            val first=command(10,0)
            assertEquals(64,first.candidates.size);assertTrue(first.hasNext)
            val second=command(10,64)
            assertTrue(second.candidates.isNotEmpty());assertEquals(64,second.candidates.first().index)
            val selected=second.candidates.first()
            val committed=command(11,selected.index)
            assertEquals(selected.text,committed.commit)
        } finally {engine.close()}
    }
    @Test fun realPartialSelectionAdvancesSyllablesAndCaretEdits(){
        val engine=RimeEngine(InstrumentationRegistry.getInstrumentation().targetContext);var revision=0L
        fun command(op:Int,value:Int=0)=await {engine.command(SessionStamp(101,++revision),op,value,it)}
        try{
            await {engine.start(SessionStamp(101,0),InputMode.ZH26,false,result=it)}
            "nihaozhongguo".forEach {command(1,it.code)}
            val edited=command(8,5);assertEquals(5,edited.rawCaret)
            val index=edited.candidates.indexOfFirst {it.text=="你好"};assertTrue("No real prefix candidate",index>=0)
            val next=command(2,index)
            assertTrue("Selection did not advance to 中国",next.candidates.any {it.text=="中国"})
            assertEquals("你好",next.commit);assertEquals("zhongguo",next.raw)
            assertEquals(0,next.selectionStart);assertTrue(next.preedit.contains("zhong"))
            val evidence=me.djyx.modularime.core.AiSpelling.evidence(next)
            assertEquals("",evidence?.confirmedPrefix)
            assertEquals("zhongguo",evidence?.raw?.replace("'",""))
            val done=command(2,next.candidates.indexOfFirst {it.text=="中国"})
            assertEquals("中国",done.commit);assertEquals("你好中国",next.commit+done.commit);assertTrue(done.raw.isEmpty())
        }finally{engine.close()}
    }
    @Test fun realChineseAndT9(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        // Keep the actual application visible while deploying: OEMs may freeze a background
        // instrumented process during native dictionary maintenance.
        android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand("am start -W -n me.djyx.modularime/.settings.MainActivity")).use {it.readBytes()}
        val engine=RimeEngine(instrumentation.targetContext)
        try {
            for((epoch,mode,text) in listOf(Triple(1L,InputMode.ZH26,"nihao"),Triple(2L,InputMode.ZH9,"64426"))) {
                val stamp=SessionStamp(epoch,0)
                await {engine.start(stamp,mode,false,result=it)}
                var frame=EngineFrame()
                text.forEachIndexed {i,c->frame=await {engine.command(SessionStamp(epoch,i+1L),1,c.code,it)}}
                val hello=frame.candidates.indexOfFirst {it.text=="你好"}
                assertTrue("Real Rime did not produce 你好 for $mode",hello>=0)
                val committed=await {engine.command(SessionStamp(epoch,20),2,hello,it)}
                assertEquals("你好",committed.commit)
                if(mode==InputMode.ZH26){
                    for((input,expected) in listOf("nv" to "女","lv" to "绿","nve" to "虐","lve" to "略")){
                        await {engine.command(SessionStamp(epoch,21),4,0,it)}
                        var umlaut=EngineFrame()
                        input.forEach {char->umlaut=await {engine.command(SessionStamp(epoch,22),1,char.code,it)}}
                        assertTrue("Missing ü candidate for $input",umlaut.candidates.any {it.text==expected})
                        assertTrue("Preedit does not display ü",umlaut.preedit.contains("ü"))
                    }
                    await {engine.command(SessionStamp(epoch,23),4,0,it)}
                }
                "hello".forEachIndexed {i,c->await {engine.command(SessionStamp(epoch,30L+i),1,c.code,it)}}
                val raw=await {engine.command(SessionStamp(epoch,40),7,0,it)}
                assertEquals(if(mode==InputMode.ZH26)"hello"else"",raw.commit)
                assertTrue(raw.raw.isEmpty())
            }
        }finally{engine.close()}
    }
}

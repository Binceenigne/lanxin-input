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

/** Requires fetched dictionary and compiled JNI. This test is not a fake word-table test. */
@RunWith(AndroidJUnit4::class)
class RimeIntegrationTest {
    private fun await(action:((Result<EngineFrame>)->Unit)->Unit):EngineFrame {
        val latch=CountDownLatch(1);val answer=AtomicReference<Result<EngineFrame>>()
        action {answer.set(it);latch.countDown()}
        assertTrue("Native deployment/command timed out",latch.await(180,TimeUnit.SECONDS))
        return answer.get().getOrThrow()
    }
    @Test fun realChineseAndT9(){
        val engine=RimeEngine(InstrumentationRegistry.getInstrumentation().targetContext)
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
            }
        }finally{engine.close()}
    }
}

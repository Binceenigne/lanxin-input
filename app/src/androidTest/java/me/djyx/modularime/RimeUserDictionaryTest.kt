package me.djyx.modularime

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.EngineFrame
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.core.SessionStamp
import me.djyx.modularime.engine.RimeEngine
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Exercises the actual JNI/Levers implementation. Never clears or copies a live user database. */
@RunWith(AndroidJUnit4::class)
class RimeUserDictionaryTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext

    private fun <T> awaitResult(action:((Result<T>)->Unit)->Unit):Result<T> {
        val latch=CountDownLatch(1);val answer=AtomicReference<Result<T>>()
        action {answer.set(it);latch.countDown()}
        assertTrue("Real Rime operation timed out",latch.await(180,TimeUnit.SECONDS))
        return answer.get()
    }

    private fun <T> await(action:((Result<T>)->Unit)->Unit):T=awaitResult(action).getOrThrow()

    private fun assertNoTransferFiles() {
        val files=File(context.filesDir,"rime-transfer").listFiles().orEmpty()
        assertTrue("Private transfer files must be removed",files.none {it.name.startsWith("transfer-") && it.name.endsWith(".tsv")})
    }

    @Test fun realDictionaryRoundTripPreservesLearnedEntryAndReopensSession() {
        // This deliberately learns one clearly named fixture. It is restricted to the test
        // emulator and never resets, replaces, or deletes the user's pre-existing dictionary.
        assumeTrue("Dictionary fixture is emulator-only",Build.HARDWARE in setOf("ranchu","goldfish"))
        val engine=RimeEngine(context);var epoch=801L;var revision=0L
        fun command(op:Int,value:Int=0)=await<EngineFrame> {engine.command(SessionStamp(epoch,++revision),op,value,it)}
        val phrase="蓝心词库验收甲"
        val code="lan xin ci ku yan shou jia"
        val directory=File(context.filesDir,"rime-transfer").apply {mkdirs()}
        val sentinel=File.createTempFile("keep-test-",".dat",directory).apply {writeText("unrelated private file")}
        try {
            assertTrue(engine.needsRestart())
            await<EngineFrame> {engine.start(SessionStamp(epoch,0),InputMode.ZH26,true,result=it)}
            assertFalse(engine.needsRestart())
            "nihao".forEach {command(1,it.code)}

            assertEquals(1,await<Int> {RimeEngine.importUserDictionary(context,"$phrase\t$code\t42\n",it)})
            assertTrue("Maintenance must invalidate the original handle",engine.needsRestart())
            assertNoTransferFiles()

            val exported=await<String> {RimeEngine.exportUserDictionary(context,it)}
            RimeEngine.validateUserDictionary(exported)
            assertTrue(exported.toByteArray(Charsets.UTF_8).size<=RimeEngine.MAX_USER_DICTIONARY_BYTES)
            assertTrue("Official export must contain the merged fixture",exported.lineSequence().any {it.startsWith("$phrase\t$code\t")})
            assertNoTransferFiles()
            assertTrue(await<Int> {RimeEngine.importUserDictionary(context,exported,it)}>0)
            assertNoTransferFiles()

            epoch++;revision=0
            await<EngineFrame> {engine.start(SessionStamp(epoch,0),InputMode.ZH26,true,result=it)}
            assertFalse(engine.needsRestart())
            code.replace(" ","").forEach {command(1,it.code)}
            val page=command(10,0)
            val selected=page.candidates.firstOrNull {it.text==phrase}
            assertNotNull("Reopened native session must find the imported phrase",selected)
            assertEquals(phrase,command(11,selected!!.index).commit)
            assertTrue(command(0).raw.isEmpty())
            assertEquals("unrelated private file",sentinel.readText())
        } finally {
            engine.close()
            // Only this test's sentinel is removed. The merged fixture is intentionally retained.
            sentinel.delete()
        }
    }

    @Test fun malformedAndEmptyImportsDoNotInvalidateTheCurrentSession() {
        val engine=RimeEngine(context);var revision=0L
        fun command(op:Int,value:Int=0)=await<EngineFrame> {engine.command(SessionStamp(802,++revision),op,value,it)}
        try {
            await<EngineFrame> {engine.start(SessionStamp(802,0),InputMode.ZH26,false,result=it)}
            "nihao".forEach {command(1,it.code)}
            val before=command(0)
            val malformed="# Rime user dictionary export\n不能部分写入\tbu neng bu fen xie ru\t5\n坏行\thuai hang\tnot-a-count\n"
            val failed=awaitResult<Int> {RimeEngine.importUserDictionary(context,malformed,it)}
            assertTrue(failed.isFailure)
            assertFalse("Full validation must finish before native maintenance",engine.needsRestart())
            assertEquals(0,await<Int> {RimeEngine.importUserDictionary(context,"# empty dictionary\n",it)})
            assertFalse(engine.needsRestart())
            val after=command(0)
            assertEquals(before.raw,after.raw)
            assertEquals(before.preedit,after.preedit)
            val hello=after.candidates.firstOrNull {it.text=="你好"}
            assertNotNull("The original native session must remain usable",hello)
            assertEquals("你好",command(2,hello!!.index).commit)
            assertNoTransferFiles()
        } finally {engine.close()}
    }

    @Test fun validatorRejectsUnsafeCountsMalformedUnicodeAndOverlargeData() {
        for(text in listOf("词\tci\t-1", "词\tci\t2147483647", "词\t../ci\t1", "词\tci\t1\textra", "\uD800\tci\t1", "a".repeat(RimeEngine.MAX_USER_DICTIONARY_BYTES+1))) {
            var rejected=false
            try {RimeEngine.validateUserDictionary(text)} catch (_:Exception) {rejected=true}
            assertTrue("Malformed dictionary must be rejected before JNI",rejected)
        }
        RimeEngine.validateUserDictionary("# no comment\n# ignored metadata\n词\tci\t0\n")
    }
}

package me.djyx.modularime

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.SurroundingText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.EditorContext
import me.djyx.modularime.ime.AsyncEditorSnapshot
import me.djyx.modularime.ime.EditorContextReader
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class EditorContextReaderTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block: () -> T): T {
        val result = AtomicReference<T>()
        instrumentation.runOnMainSync { result.set(block()) }
        return result.get()
    }
    private fun value() = ExtractedText().apply {
        text = "项目：风电\n前文后文\n结论：复核"; startOffset = 0
        selectionStart = 8; selectionEnd = 8; partialStartOffset = -1; partialEndOffset = -1
    }
    private open inner class ReaderConnection : BaseInputConnection(View(instrumentation.targetContext), true) {
        val reads = AtomicInteger()
        val mainReads = AtomicInteger()
        var hint = 0
        var firstRead: (() -> Unit)? = null
        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
            val number = reads.incrementAndGet()
            if (Looper.myLooper() == Looper.getMainLooper()) mainReads.incrementAndGet()
            hint = request?.hintMaxChars ?: 0
            if (number == 1) firstRead?.invoke()
            return value()
        }
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean = error("Read-only context must never commit")
        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean = error("Read-only context must never compose")
    }

    @Test fun foreignContextReadsRunOffMainAndCarryBothSidesWithABoundedHint() {
        val ready = CountDownLatch(1); val result = AtomicReference<EditorContextReader.Capture?>()
        val reader = main { EditorContextReader() }; val connection = main { ReaderConnection() }
        try {
            main { reader.read(connection, "") { result.set(it); ready.countDown() } }
            assertTrue(ready.await(3, TimeUnit.SECONDS))
            assertEquals(0, connection.mainReads.get()); assertEquals(EditorContext.READ_HINT_UNITS, connection.hint)
            assertEquals("项目：风电\n前文", result.get()!!.context.before)
            assertEquals("后文\n结论：复核", result.get()!!.context.after)
            assertEquals(value().text.toString(), result.get()!!.context.document)
        } finally { main { reader.close() } }
    }

    @Test fun aSlowReadKeepsOnlyTheLatestPendingRequestAndNeverBuildsAKeyBacklog() {
        val started = CountDownLatch(1); val release = CountDownLatch(1); val ready = CountDownLatch(1)
        val delivered = AtomicInteger(); val reader = main { EditorContextReader() }
        val connection = main { ReaderConnection().apply { firstRead = { started.countDown(); check(release.await(3, TimeUnit.SECONDS)) } } }
        try {
            main { reader.read(connection, "") { delivered.incrementAndGet() } }
            assertTrue(started.await(3, TimeUnit.SECONDS))
            main {
                repeat(100) { reader.read(connection, "") { delivered.incrementAndGet() } }
                reader.read(connection, "") { delivered.incrementAndGet(); ready.countDown() }
            }
            release.countDown(); assertTrue(ready.await(3, TimeUnit.SECONDS))
            assertEquals(2, connection.reads.get()); assertEquals(1, delivered.get()); assertEquals(0, connection.mainReads.get())
        } finally { release.countDown(); main { reader.close() } }
    }

    @Test fun ownEditorsReuseTheAsynchronousSnapshotWithoutSynchronousIpcFallback() {
        val ready = CountDownLatch(1); val result = AtomicReference<EditorContextReader.Capture?>()
        val reader = main { EditorContextReader() }; val requestedHint = AtomicInteger()
        val connection = main {
            object : ReaderConnection(), AsyncEditorSnapshot {
                override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText = error("Own-editor synchronous IPC is forbidden")
                override fun readEditorSnapshot(done: (ExtractedText?) -> Unit) { Handler(Looper.getMainLooper()).post { done(value()) } }
                override fun readEditorSnapshot(maxChars: Int, done: (ExtractedText?) -> Unit) { requestedHint.set(maxChars); readEditorSnapshot(done) }
            }
        }
        try {
            main { reader.read(connection, "") { result.set(it); ready.countDown() } }
            assertTrue(ready.await(3, TimeUnit.SECONDS)); assertNotNull(result.get())
            assertEquals(EditorContext.READ_HINT_UNITS, requestedHint.get()); assertEquals(0, connection.reads.get())
        } finally { main { reader.close() } }
    }

    @Test fun aPartialReplacementDeltaCannotBecomeAnOwnEditorContext() {
        val ready=CountDownLatch(1);val result=AtomicReference<EditorContextReader.Capture?>()
        val reader=main {EditorContextReader()}
        val connection=main {object:ReaderConnection(),AsyncEditorSnapshot {
            override fun readEditorSnapshot(done:(ExtractedText?)->Unit){done(value().apply {partialStartOffset=0;partialEndOffset=1})}
        }}
        try {
            main {reader.read(connection,""){result.set(it);ready.countDown()}}
            assertTrue(ready.await(3,TimeUnit.SECONDS));assertNull(result.get());assertEquals(0,connection.reads.get())
        }finally {main {reader.close()}}
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion=31)
    @Test fun missingExtractedTextUsesActualSurroundingTextOffsetsWithoutInventingACompleteField() {
        for(delta in listOf(false,true)){
        val ready = CountDownLatch(1); val result = AtomicReference<EditorContextReader.Capture?>()
        val reader = main { EditorContextReader() }
        val connection = main {
            object : ReaderConnection() {
                override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? = if(delta)value().apply {partialStartOffset=0;partialEndOffset=1}else null
                override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText {
                    assertEquals(EditorContext.BEFORE_POINTS * 2, beforeLength)
                    assertEquals(EditorContext.AFTER_POINTS * 2, afterLength)
                    return SurroundingText("前文后文", 2, 2, 40)
                }
            }
        }
        try {
            main { reader.read(connection, "") { result.set(it); ready.countDown() } }
            assertTrue(ready.await(3, TimeUnit.SECONDS))
            assertEquals("前文", result.get()!!.context.before); assertEquals("后文", result.get()!!.context.after)
            assertEquals(42, result.get()!!.context.caret); assertEquals("", result.get()!!.context.document)
        } finally { main { reader.close() } }
        }
    }
}

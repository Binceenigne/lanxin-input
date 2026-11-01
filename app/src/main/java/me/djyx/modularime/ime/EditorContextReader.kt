package me.djyx.modularime.ime

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import me.djyx.modularime.core.EditorContext
import java.util.concurrent.Executors

/** Read-only AI context work: one running read plus one replaceable latest request.
 * Foreign IPC and context processing never run on the IME's key-dispatch thread. */
internal class EditorContextReader {
    data class Capture(val owner: InputConnection, val context: EditorContext)
    private data class Request(val id: Long, val owner: InputConnection, val composing: String,
                               val done: (Capture?) -> Unit)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "ime-ai-context") }
    private var serial = 0L
    private var running = false
    private var pending: Request? = null
    private var closed = false

    fun cancel() { serial++; pending = null }
    fun close() { closed = true; cancel(); worker.shutdown() }

    fun read(owner: InputConnection?, composing: String, done: (Capture?) -> Unit) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (closed) return
        val id = ++serial
        if (owner == null) { pending = null; done(null); return }
        pending = Request(id, owner, composing, done)
        pump()
    }

    private fun pump() {
        if (running || closed) return
        val request = pending ?: return
        pending = null; running = true
        fun process(value: ExtractedText?) {
            if (closed) { running = false; return }
            worker.execute {
                val result = runCatching { value?.let { capture(it, request.composing) } }.getOrNull()
                main.post {
                    running = false
                    if (!closed && serial == request.id) request.done(result?.let { Capture(request.owner, it) })
                    pump()
                }
            }
        }
        if (request.owner is AsyncEditorSnapshot) {
            // Own-app WebViews must read on their editor's input thread. Their
            // wrapper supplies the same asynchronous snapshot path used by ghosts.
            request.owner.readEditorSnapshot(EditorContext.READ_HINT_UNITS, ::process)
        } else worker.execute {
            val value = runCatching { read(request.owner) }.getOrNull()
            val result = runCatching { value?.let { capture(it, request.composing) } }.getOrNull()
            main.post {
                running = false
                if (!closed && serial == request.id) request.done(result?.let { Capture(request.owner, it) })
                pump()
            }
        }
    }

    private fun read(owner: InputConnection): ExtractedText? {
        val request = ExtractedTextRequest().apply { hintMaxChars = EditorContext.READ_HINT_UNITS; hintMaxLines = 64 }
        runCatching { owner.getExtractedText(request, 0) }.getOrNull()?.let { value ->
            if (value.text?.toString()?.let(me.djyx.modularime.core.TextSafety::looksSecret) == true) return null
            if (value.text != null && value.partialStartOffset < 0 && value.startOffset >= 0 &&
                value.selectionStart in 0..value.text.length && value.selectionEnd in 0..value.text.length) return freeze(value)
        }
        // Older APIs cannot prove absolute caret/selection from independent
        // before/after getters. An unavailable snapshot honestly skips AI.
        if (Build.VERSION.SDK_INT < 31) return null
        val value = owner.getSurroundingText(EditorContext.BEFORE_POINTS * 2, EditorContext.AFTER_POINTS * 2, 0) ?: return null
        return ExtractedText().apply {
            text = value.text.toString(); startOffset = value.offset
            selectionStart = value.selectionStart; selectionEnd = value.selectionEnd
            // A surrounding-text window never proves that the field is complete.
            partialStartOffset = -1; partialEndOffset = text.length
        }
    }

    private fun capture(value: ExtractedText, composing: String) = value.takeIf { it.partialStartOffset < 0 }?.text?.toString()?.let {
        EditorContext.capture(it, value.startOffset, value.selectionStart, value.selectionEnd,
            value.startOffset == 0 && value.partialStartOffset < 0 && value.partialEndOffset < 0, composing)
    }

    private fun freeze(value: ExtractedText) = ExtractedText().apply {
        text = value.text.toString(); startOffset = value.startOffset
        selectionStart = value.selectionStart; selectionEnd = value.selectionEnd
        partialStartOffset = value.partialStartOffset; partialEndOffset = value.partialEndOffset; flags = value.flags
    }
}

package me.djyx.modularime.speech

import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

/** One running/queued inference, bounded completed audio, one mutable capture segment.
 * The executor must serialize recognition; production supplies SpeechModel.worker.
 * Tests inject a deterministic recognizer only to exercise ordering and cancellation.
 */
internal class HoldSpeechSegments(
    private val execute: (() -> Unit) -> Unit,
    private val recognize: (FloatArray) -> String,
    private val emit: (Emission) -> Unit,
    private val failure: () -> Unit,
    private val saturation: () -> Unit,
    private val config: Config = Config()
) {
    data class Config(val segmentSamples: Int = 16_000 * 8, val minimumSegmentSamples: Int = 16_000 * 4,
        val quietSamples: Int = 6_400, val previewSamples: Int = 24_000,
        val previewVoiceSamples: Int = 3_200, val maximumPendingSegments: Int = 2,
        val maximumAppendSamples: Int = 1_600)
    data class Emission(val revision: Long, val text: String, val final: Boolean)
    data class State(val pendingSegments: Int, val retainedSampleCapacity: Int, val released: Boolean,
        val cancelled: Boolean, val saturated: Boolean, val failed: Boolean)
    enum class Append { ACCEPTED, SATURATED, CLOSED }
    private class Segment(val id: Long, val audio: FloatArray, val voiced: Boolean)
    private class Work(val id: Long, val audio: FloatArray, val voiced: Boolean, val sealed: Boolean) {
        val claimed = AtomicBoolean()
    }
    private data class Action(val work: Work? = null, val emission: Emission? = null,
        val failed: Boolean = false, val saturated: Boolean = false)
    private val lock = Any()
    private val pending = ArrayDeque<Segment>()
    private var active = FloatArray(config.segmentSamples + config.maximumAppendSamples)
    private var count = 0
    private var voiced = 0
    private var quiet = 0
    private var lastPreview = 0
    private var activeId = 0L
    private var completedId = -1L
    private var inFlight: Work? = null
    private val completed = StringBuilder()
    private var revision = 0L
    private var lastText: String? = null
    private var released = false
    private var cancelled = false
    private var saturated = false
    private var failed = false
    private var finalEmitted = false
    init {
        require(config.segmentSamples > 0 && config.minimumSegmentSamples in 1..config.segmentSamples)
        require(config.previewSamples > 0 && config.previewVoiceSamples > 0 && config.quietSamples > 0)
        require(config.maximumPendingSegments > 0)
        require(config.maximumAppendSamples in 1..config.segmentSamples)
    }

    fun append(pcm: ShortArray, length: Int, hasVoice: Boolean): Append {
        require(length in 0..minOf(pcm.size, config.maximumAppendSamples))
        var outcome = Append.ACCEPTED
        val action = synchronized(lock) {
            if (cancelled || released || saturated || failed) return Append.CLOSED
            // Leave one bounded read's headroom. Even when this read crosses a full segment
            // and inference is saturated, every sample already delivered by AudioRecord is
            // retained before capture is halted; the end of that read is never silently lost.
            for (i in 0 until length) active[count + i] = pcm[i] / 32768f
            count += length
            if (hasVoice) { voiced += length; quiet = 0 } else quiet += length
            if (count >= config.segmentSamples && !sealLocked()) {
                saturated = true; outcome = Append.SATURATED
            }
            if (!saturated && count >= config.minimumSegmentSamples && quiet >= config.quietSamples && voiced > 0)
                sealLocked()
            Action(work = nextLocked(), saturated = outcome == Append.SATURATED)
        }
        dispatch(action)
        return outcome
    }

    /** Only release ends a normal hold. An undersized tail still gets a real final decode. */
    fun finish() {
        val action = synchronized(lock) {
            if (cancelled || finalEmitted) return
            released = true
            val work = nextLocked()
            Action(work, finalizeLocked())
        }
        dispatch(action)
    }
    fun fail() {
        val action = synchronized(lock) {
            if (cancelled || failed || finalEmitted) return
            failed = true; clearWaitingLocked()
            Action(emission = finalizeLocked(), failed = true)
        }
        dispatch(action)
    }
    fun cancel() = synchronized(lock) {
        if (cancelled) return@synchronized
        cancelled = true; revision++; clearWaitingLocked(); completed.setLength(0); lastText = null
        // A decoder which already claimed the snapshot owns it until its finally block.
        inFlight?.let { if (!it.claimed.get()) { it.audio.fill(0f); inFlight = null } }
    }
    fun isCurrent(emission: Emission): Boolean = synchronized(lock) { !cancelled && emission.revision == revision }
    fun state(): State = synchronized(lock) {
        State(pending.size, active.size + pending.sumOf { it.audio.size } + (inFlight?.audio?.size ?: 0),
            released, cancelled, saturated, failed)
    }

    private fun clearWaitingLocked() {
        active.fill(0f); active = FloatArray(0); count = 0; voiced = 0; quiet = 0
        pending.forEach { it.audio.fill(0f) }; pending.clear()
    }
    private fun sealLocked(): Boolean {
        if (count == 0) return true
        if (pending.size >= config.maximumPendingSegments) return false
        val audio = if (count == active.size) active else active.copyOf(count).also { active.fill(0f) }
        pending.addLast(Segment(activeId++, audio, voiced > 0))
        active = FloatArray(config.segmentSamples + config.maximumAppendSamples); count = 0; voiced = 0; quiet = 0; lastPreview = 0
        return true
    }
    private fun nextLocked(): Work? {
        if (cancelled || failed || inFlight != null) return null
        if ((released || saturated) && count > 0) sealLocked()
        val segment = pending.pollFirst()
        val work = if (segment != null) Work(segment.id, segment.audio, segment.voiced, true)
        else if (!released && !saturated && voiced >= config.previewVoiceSamples && count - lastPreview >= config.previewSamples) {
            lastPreview = count
            Work(activeId, active.copyOf(count), true, false)
        } else null
        inFlight = work
        return work
    }
    private fun emissionLocked(text: String, final: Boolean): Emission? {
        if (!final && text == lastText) return null
        lastText = text
        return Emission(++revision, text, final)
    }
    private fun finalizeLocked(): Emission? {
        if (!released || cancelled || finalEmitted || inFlight != null || pending.isNotEmpty() || count > 0) return null
        finalEmitted = true
        return emissionLocked(completed.toString(), true)
    }
    private fun dispatch(action: Action) {
        if (action.failed) failure()
        if (action.saturated) saturation()
        action.emission?.let { if (isCurrent(it)) emit(it) }
        action.work?.let { work ->
            try { execute { run(work) } } catch (_: Exception) {
                synchronized(lock) { if (inFlight === work) { inFlight = null; work.audio.fill(0f) } }
                fail()
            }
        }
    }
    private fun run(work: Work) {
        if (!work.claimed.compareAndSet(false, true)) return
        if (!synchronized(lock) { !cancelled && !failed && inFlight === work }) { work.audio.fill(0f); return }
        var text = ""
        var error = false
        try { if (work.voiced) text = recognize(work.audio).trim() } catch (_: Throwable) { error = true }
        finally { work.audio.fill(0f) }
        val action = synchronized(lock) {
            if (inFlight !== work) return
            inFlight = null
            if (cancelled) return
            if (error || failed) {
                val notify = !failed
                failed = true; clearWaitingLocked()
                Action(emission = finalizeLocked(), failed = notify)
            } else {
                var update: String? = null
                if (work.sealed) {
                    check(work.id == completedId + 1) { "Speech segment ordering failed" }
                    completedId = work.id
                    appendText(completed, text)
                    update = completed.toString()
                } else if (work.id == completedId + 1) update = joined(completed.toString(), text)
                val next = nextLocked()
                Action(next, finalizeLocked() ?: update?.let { emissionLocked(it, false) })
            }
        }
        dispatch(action)
    }
    companion object {
        fun latestEmission(previous: Emission?, next: Emission): Emission =
            if (previous == null || next.revision > previous.revision) next else previous
        private fun asciiWord(char: Char) = char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9'
        private fun appendText(prefix: StringBuilder, text: String) {
            if (text.isEmpty()) return
            if (prefix.isNotEmpty() && asciiWord(text.first()) && (asciiWord(prefix.last()) || prefix.last() in ".!?;:,")) prefix.append(' ')
            prefix.append(text)
        }
        private fun joined(prefix: String, text: String) = StringBuilder(prefix).apply { appendText(this, text) }.toString()
    }
}

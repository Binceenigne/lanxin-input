package me.djyx.modularime.speech

import org.junit.Assert.*
import org.junit.Test
import java.util.ArrayDeque

class HoldSpeechSegmentsTest {
    private val config = HoldSpeechSegments.Config(segmentSamples = 8, minimumSegmentSamples = 4,
        quietSamples = 2, previewSamples = 3, previewVoiceSamples = 1, maximumPendingSegments = 2, maximumAppendSamples = 8)
    private class Queue {
        val tasks = ArrayDeque<() -> Unit>()
        var maximum = 0
        fun execute(task: () -> Unit) { tasks.addLast(task); maximum = maxOf(maximum, tasks.size) }
        fun next(): () -> Unit = tasks.removeFirst().also { it() }
        fun drain() { var guard = 0; while (tasks.isNotEmpty()) { check(guard++ < 1000); next() } }
    }
    private fun pcm(count: Int, value: Short = 1000) = ShortArray(count) { value }

    @Test fun manyCompletedSegmentsKeepRecordingUntilReleaseAndJoinEnglishWords() {
        val queue = Queue(); val output = mutableListOf<HoldSpeechSegments.Emission>(); var calls = 0
        val buffer = HoldSpeechSegments(queue::execute, { calls++; "word$calls" }, output::add, { fail("No model failure") }, { fail("No saturation") }, config)
        repeat(12) {
            assertEquals(HoldSpeechSegments.Append.ACCEPTED, buffer.append(pcm(8), 8, true))
            queue.drain()
            assertTrue(output.none { it.final })
            assertFalse(buffer.state().released)
        }
        buffer.finish(); queue.drain()
        assertEquals(12, calls)
        assertEquals((1..12).joinToString(" ") { "word$it" }, output.last().text)
        assertTrue(output.last().final)
        assertEquals(1, output.count { it.final })
        assertEquals(1, queue.maximum)
    }
    @Test fun chineseBoundariesDoNotAddSpacesAndEnglishPunctuationGetsAWordBoundary() {
        val queue = Queue(); val responses = ArrayDeque(listOf("你好", "世界", "hello.", "Again"))
        val output = mutableListOf<HoldSpeechSegments.Emission>()
        val buffer = HoldSpeechSegments(queue::execute, { responses.removeFirst() }, output::add, {}, {}, config)
        repeat(4) { buffer.append(pcm(8), 8, true); queue.drain() }
        buffer.finish()
        assertEquals("你好世界hello. Again", output.last().text)
        assertTrue(output.last().final)
    }
    @Test fun previewRevisesOnlyCurrentSegmentAndOldOrDuplicateCallbacksCannotAppendAgain() {
        val queue = Queue(); val responses = ArrayDeque(listOf("he", "hello", "hello", "world"))
        val output = mutableListOf<HoldSpeechSegments.Emission>(); var calls = 0
        val buffer = HoldSpeechSegments(queue::execute, { calls++; responses.removeFirst() }, output::add, {}, {}, config)
        buffer.append(pcm(3), 3, true)
        val duplicate = queue.next()
        val old = output.last()
        buffer.append(pcm(3), 3, true); queue.drain()
        assertEquals("hello", output.last().text)
        assertFalse(buffer.isCurrent(old))
        duplicate(); assertEquals(2, calls)
        buffer.append(pcm(2), 2, true); queue.drain()
        assertEquals("hello", output.last().text)
        buffer.append(pcm(8), 8, true); queue.drain(); buffer.finish()
        assertEquals("hello world", output.last().text)
        buffer.finish(); duplicate()
        assertEquals(1, output.count { it.final }); assertEquals(4, calls)
    }
    @Test fun releaseFlushesShortTailAfterAllPendingSegmentsInOrder() {
        val queue = Queue(); val decodedLengths = mutableListOf<Int>()
        val output = mutableListOf<HoldSpeechSegments.Emission>(); val answers = ArrayDeque(listOf("one", "two", "tail"))
        val buffer = HoldSpeechSegments(queue::execute, { decodedLengths.add(it.size); answers.removeFirst() }, output::add, {}, {}, config)
        buffer.append(pcm(8), 8, true)
        buffer.append(pcm(8), 8, true)
        buffer.append(pcm(2), 2, true) // Below both the preview and minimum segment thresholds.
        buffer.finish()
        assertTrue(output.none { it.final })
        queue.next(); assertTrue(output.none { it.final })
        queue.next(); assertTrue(output.none { it.final })
        queue.drain()
        assertEquals(listOf(8, 8, 2), decodedLengths)
        assertEquals("one two tail", output.last().text)
        assertTrue(output.last().final)
        assertEquals(1, queue.maximum)
    }
    @Test fun aReleaseDuringPreviewWaitsForItsRealSealedDecode() {
        val queue = Queue(); val answers = ArrayDeque(listOf("draft", "correct"))
        val output = mutableListOf<HoldSpeechSegments.Emission>()
        val buffer = HoldSpeechSegments(queue::execute, { answers.removeFirst() }, output::add, {}, {}, config)
        buffer.append(pcm(3), 3, true); buffer.finish()
        queue.next()
        assertTrue(output.none { it.final })
        queue.drain()
        assertEquals("correct", output.last().text)
        assertTrue(output.last().final)
    }
    @Test fun slowInferenceSaturatesBoundedlyWithoutDroppingAcceptedSegmentsOrFinishingEarly() {
        val queue = Queue(); val output = mutableListOf<HoldSpeechSegments.Emission>()
        var saturations = 0; var calls = 0
        val buffer = HoldSpeechSegments(queue::execute, { "part${++calls}" }, output::add, {}, { saturations++ }, config)
        repeat(3) { assertEquals(HoldSpeechSegments.Append.ACCEPTED, buffer.append(pcm(8), 8, true)) }
        assertEquals(HoldSpeechSegments.Append.SATURATED, buffer.append(pcm(8), 8, true))
        assertEquals(1, saturations)
        assertTrue(buffer.state().retainedSampleCapacity <= (8 + 8) * (2 + 2))
        assertEquals(HoldSpeechSegments.Append.CLOSED, buffer.append(pcm(8), 8, true))
        queue.drain()
        assertEquals(4, calls)
        assertEquals("part1 part2 part3 part4", output.last().text)
        assertTrue(output.none { it.final })
        buffer.finish(); assertTrue(output.last().final)
    }
    @Test fun cancellationClearsQueuedCaptureAndSuppressesEveryOldGenerationDelivery() {
        val queue = Queue(); val output = mutableListOf<HoldSpeechSegments.Emission>(); var calls = 0
        val buffer = HoldSpeechSegments(queue::execute, { calls++; "must not be delivered" }, output::add, {}, {}, config)
        buffer.append(pcm(8), 8, true); buffer.append(pcm(8), 8, true); buffer.append(pcm(2), 2, true)
        buffer.cancel()
        assertEquals(0, buffer.state().pendingSegments)
        assertEquals(0, buffer.state().retainedSampleCapacity)
        queue.drain(); buffer.finish()
        assertEquals(0, calls); assertTrue(output.isEmpty())
        assertEquals(HoldSpeechSegments.Append.CLOSED, buffer.append(pcm(1), 1, true))
    }
    @Test fun cancellationDuringNativeWorkRetainsItsSnapshotUntilFinallyThenZerosIt() {
        val queue = Queue(); val output = mutableListOf<HoldSpeechSegments.Emission>(); var snapshot: FloatArray? = null
        lateinit var buffer: HoldSpeechSegments
        buffer = HoldSpeechSegments(queue::execute, { audio ->
            snapshot = audio; buffer.cancel()
            assertTrue(audio.any { it != 0f })
            "cancelled native result"
        }, output::add, {}, {}, config)
        buffer.append(pcm(8), 8, true); queue.drain()
        assertTrue(snapshot!!.all { it == 0f }); assertTrue(output.isEmpty())
        assertEquals(0, buffer.state().retainedSampleCapacity)
    }
    @Test fun failedSegmentNeverInventsTextAndOnlyReleaseFinalizesTheEarlierRealPrefix() {
        val queue = Queue(); val output = mutableListOf<HoldSpeechSegments.Emission>(); var failures = 0; var calls = 0
        val buffer = HoldSpeechSegments(queue::execute, {
            if (++calls == 1) "kept" else throw IllegalStateException("test decoder failure")
        }, output::add, { failures++ }, {}, config)
        buffer.append(pcm(8), 8, true); queue.drain()
        buffer.append(pcm(8), 8, true); buffer.append(pcm(2), 2, true); queue.drain()
        assertEquals(1, failures); assertTrue(output.none { it.final }); assertTrue(buffer.state().failed)
        buffer.finish()
        assertEquals("kept", output.last().text); assertTrue(output.last().final)
        assertEquals(1, output.count { it.final })
    }
    @Test fun naturalQuietBoundaryAndAllSilenceRemainRealEmptyStates() {
        val queue = Queue(); val lengths = mutableListOf<Int>(); val output = mutableListOf<HoldSpeechSegments.Emission>()
        val buffer = HoldSpeechSegments(queue::execute, { lengths.add(it.size); "voice" }, output::add, {}, {}, config.copy(previewSamples = 100))
        buffer.append(pcm(4), 4, true); buffer.append(ShortArray(2), 2, false); queue.drain()
        assertEquals(listOf(6), lengths)
        buffer.append(ShortArray(8), 8, false); queue.drain(); buffer.finish()
        assertEquals(listOf(6), lengths); assertEquals("voice", output.last().text); assertTrue(output.last().final)
    }
    @Test fun latePreviewCannotOverwriteAnAlreadyQueuedFinalDelivery() {
        val queue = Queue(); val output = mutableListOf<HoldSpeechSegments.Emission>()
        val buffer = HoldSpeechSegments(queue::execute, { "real result in test ordering" }, output::add, {}, {}, config)
        buffer.append(pcm(8), 8, true); queue.drain()
        val preview = output.last()
        buffer.finish()
        val final = output.last()
        assertTrue(final.final)
        var pending: HoldSpeechSegments.Emission? = null
        pending = HoldSpeechSegments.latestEmission(pending, final)
        pending = HoldSpeechSegments.latestEmission(pending, preview)
        pending = HoldSpeechSegments.latestEmission(pending, final)
        assertEquals(final, pending)
        assertTrue(buffer.isCurrent(pending!!)); assertFalse(buffer.isCurrent(preview))
    }
    @Test fun anEarlyReleaseDoesNotStartInferenceAndIsFinalExactlyOnce() {
        val queue = Queue(); val output = mutableListOf<HoldSpeechSegments.Emission>(); var calls = 0
        val buffer = HoldSpeechSegments(queue::execute, { calls++; "unexpected" }, output::add, {}, {}, config)
        buffer.finish(); buffer.finish(); queue.drain()
        assertEquals(0, calls); assertEquals(1, output.size)
        assertTrue(output.single().final); assertEquals("", output.single().text)
        assertEquals(HoldSpeechSegments.Append.CLOSED, buffer.append(pcm(1), 1, true))
    }
    @Test fun aReadCrossingTheBoundaryIsRetainedWholeBeforeAnyCapacityHalt() {
        val queue = Queue(); val seen = mutableListOf<FloatArray>()
        val buffer = HoldSpeechSegments(queue::execute, { seen.add(it.copyOf()); "segment" }, {}, {}, {}, config.copy(previewSamples = 100))
        buffer.append(pcm(7, 1000), 7, true)
        buffer.append(pcm(4, 2000), 4, true)
        queue.drain(); buffer.finish()
        assertEquals(11, seen.single().size)
        assertTrue(seen.single().take(7).all { it == 1000 / 32768f })
        assertTrue(seen.single().drop(7).all { it == 2000 / 32768f })
    }
}

package me.djyx.modularime

import android.system.Os
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.Candidate
import me.djyx.modularime.core.CorrectionKind
import me.djyx.modularime.core.CorrectionMetadata
import me.djyx.modularime.core.EngineFrame
import me.djyx.modularime.core.PinyinReadingValidator
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.engine.RimeNative
import me.djyx.modularime.resources.ResourceCatalog
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Real dictionary and grammar regressions. Every spelling below is a fixed synthetic fixture. */
@RunWith(AndroidJUnit4::class)
class PinyinLiteralRankingRegressionTest {
    private fun decode(data: Array<String>, offset: Int = 0): EngineFrame {
        val count = data[7].toInt()
        val metadataAt = 8 + count * 2
        val known = data.getOrNull(metadataAt + 4) == "ce1"
        return EngineFrame(raw = data[0], preedit = data[1], preview = data[2], commit = data[3],
            candidates = (0 until count).map { index ->
                val metadata = CorrectionMetadata.decode(if (known) data.getOrNull(metadataAt + 5 + index).orEmpty() else "", data[0])
                Candidate(data[8 + index * 2], data[9 + index * 2], offset + index,
                    nativeAbsolute = true, corrections = metadata.edits, fullSpelling = metadata.fullSpelling, consumedRaw = metadata.consumedRaw)
            }, nativeCorrectionMetadata = known)
    }

    private class Session(val handle: Long) {
        fun command(op: Int, value: Int = 0) = RimeNative.command(handle, op, value)
        fun type(raw: String, append: Boolean) {
            val batch = if (append) RimeNative.appendSpelling(handle, raw) else null
            if (batch == null) raw.forEach { letter ->
                assertEquals("Typing a fixed spelling may not auto-commit", "", command(1, letter.code)[3])
            } else assertEquals("Appending a fixed spelling may not auto-commit", "", batch[3])
            assertEquals(raw, command(0)[0])
        }
    }

    private fun withNative(includeGrammar: Boolean = true, block: (PinyinReadingValidator) -> Unit) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = ResourceTestFixtures.isolatedContext("literal-ranking")
        try {
            val source = ResourceCatalog(inst.targetContext)
            val target = ResourceCatalog(context)
            val groups = if (includeGrammar) setOf("dictionary", "grammar") else setOf("dictionary")
            source.specs.filter { it.group in groups }.forEach { spec ->
                val from = checkNotNull(source.installed(spec)) { "Verified real dictionary/grammar fixture missing" }
                val to = target.destination(spec)
                to.parentFile!!.mkdirs()
                runCatching { Os.link(from.absolutePath, to.absolutePath) }.getOrElse { from.copyTo(to) }
                check(target.installed(spec) != null)
            }
            val readings = context.assets.open("rime/han_readings.tsv").bufferedReader().useLines { lines ->
                PinyinReadingValidator(lines.mapNotNull { line ->
                    val parts = line.split('\t')
                    if (parts.size == 2) parts[0] to parts[1].split(',') else null
                }.toMap())
            }
            val done = CountDownLatch(1)
            val outcome = AtomicReference<Result<Unit>>()
            RimeEngine.withIsolatedRuntimeForTest(context, { block(readings) }, { outcome.set(it); done.countDown() })
            assertTrue("Real literal ranking regression timed out", done.await(5, TimeUnit.MINUTES))
            outcome.get().getOrThrow()
        } finally { ResourceTestFixtures.cleanup(context) }
    }

    private fun session(schema: String, block: (Session) -> Unit) {
        val handle = RimeNative.createSession(schema)
        check(handle != 0L)
        try { block(Session(handle)) } finally { RimeNative.destroySession(handle) }
    }

    @Test fun completeLiteralSentencesPrecedeSpellingRepairsWithEitherBoundaryStyle() = withNative { readings ->
        for (schema in listOf("modular_zh_private", "modular_zh")) {
            for (append in listOf(false, true)) {
                for ((raw, expected) in listOf("ee" to "呃呃", "e'e" to "呃呃",
                    "xieyiduan" to "写一段", "xie'yi'duan" to "写一段",
                    "xieyiduanh" to "写一段话", "xie'yi'duan'h" to "写一段话",
                    "xiaoxizhuang" to "小西装", "xiao'xi'zhuang" to "小西装")) {
                    val label = "$raw / $schema / append=$append"
                    session(schema) { native ->
                        native.type(raw, append)
                        val menu = decode(native.command(10))
                        assertEquals("A complete literal phrase was suppressed by a spelling-changing phrase: $label; preedit=${menu.preedit}; candidates=${menu.candidates.take(8)}", expected, menu.candidates.firstOrNull()?.text)
                        val first = menu.candidates.first()
                        assertTrue("The complete first choice must match every typed syllable: $label", readings.matches(raw, first.text))
                        assertTrue("Exact text may not acquire a correction badge: $label", first.corrections.isEmpty())
                        assertEquals("Native evidence must identify complete source consumption: $label", raw.length, first.consumedRaw)
                        assertEquals("Original-code confirmation must remain lossless: $label", raw, native.command(7)[3])
                    }
                    session(schema) { native ->
                        native.type(raw, append)
                        val first = decode(native.command(10)).candidates.first()
                        val accepted = decode(native.command(11, first.index))
                        assertEquals(label, expected, accepted.commit)
                        assertEquals("A complete literal choice must consume the complete spelling: $label", "", accepted.raw)
                    }
                }
            }
        }
    }

    @Test fun exactSentencePreferenceRetainsSelectablePrefixesAndTheirUnconsumedSyllables() = withNative { _ ->
        for ((raw, prefix, remainder) in listOf(
            Triple("ee", "额", "e"), Triple("e'e", "额", "e"),
            Triple("xieyiduan", "写", "yiduan"), Triple("xie'yi'duan", "写", "yiduan"),
            Triple("xiaoxizhuang", "小", "xizhuang"), Triple("xiao'xi'zhuang", "小", "xizhuang"))) {
            session("modular_zh_private") { native ->
                native.type(raw, false)
                var selected: Candidate? = null
                for (offset in 0 until 256 step 64) {
                    val menu = decode(native.command(10, offset), offset)
                    selected = menu.candidates.firstOrNull { it.text == prefix && it.corrections.isEmpty() }
                    if (selected != null || menu.candidates.size < 64) break
                }
                assertNotNull("Preferring a complete phrase must not remove its literal prefix: $raw", selected)
                val prefixChoice = checkNotNull(selected)
                assertTrue("Native prefix evidence must not claim the entire source", prefixChoice.consumedRaw in 1 until raw.length)
                val accepted = decode(native.command(11, prefixChoice.index))
                assertEquals(raw, prefix, accepted.commit)
                assertEquals("Selecting only a prefix must preserve the remaining source syllables: $raw", remainder, accepted.raw.replace("'", ""))
                assertEquals("The unconsumed suffix must remain available as original code", accepted.raw, native.command(7)[3])
            }
        }
    }

    @Test fun missingGrammarFallbackStillOffersACompleteLiteralSpelling() = withNative(includeGrammar = false) { readings ->
        for (raw in listOf("xieyiduan", "xiaoxizhuang")) {
            for (append in listOf(false, true)) {
                session("modular_zh_private") { native ->
                    native.type(raw, append)
                    val menu = decode(native.command(10))
                    val label = "$raw / grammar absent / append=$append; candidates=${menu.candidates.take(8)}"
                    assertTrue("The dictionary-only fallback must retain a real candidate: $label", menu.candidates.isNotEmpty())
                    val first = menu.candidates.first()
                    // A missing model cannot justify a particular semantic word order.
                    // The real fallback may produce e.g. 消息装 rather than 小西装.
                    assertTrue("The fallback first choice must match the complete typed reading: $label", readings.matches(raw, first.text))
                    assertTrue(label, first.corrections.isEmpty())
                    assertEquals(label, raw.length, first.consumedRaw)
                    assertEquals(label, raw, native.command(7)[3])
                }
            }
        }
    }

    @Test fun learnedNativeWordDistinguishesARepeatedFinalKeyFromAnExplicitInitialContinuation() = withNative { readings ->
        repeat(2) {
            session("modular_zh") { native ->
                native.type("xihuan", false)
                val choice = decode(native.command(10)).candidates.firstOrNull { it.text == "喜欢" && it.corrections.isEmpty() }
                assertNotNull("The real native word required for repeated-key learning is unavailable", choice)
                val accepted = decode(native.command(11, checkNotNull(choice).index))
                assertEquals("喜欢", accepted.commit)
                assertEquals("", accepted.raw)
            }
        }
        for (append in listOf(false, true)) {
            session("modular_zh") { native ->
                val raw = "xihuann"
                native.type(raw, append)
                val menu = decode(native.command(10))
                val label = "$raw / learned 喜欢 twice / append=$append; candidates=${menu.candidates.take(8)}"
                assertEquals(label, "喜欢", menu.candidates.firstOrNull()?.text)
                val first = menu.candidates.first()
                assertEquals(label, listOf(CorrectionKind.EXTRA), first.corrections.map { it.kind })
                assertEquals(label, "n", raw.substring(first.corrections.single().start, first.corrections.single().end))
                assertEquals(label, raw.length, first.consumedRaw)
                assertEquals(label, raw, native.command(7)[3])
            }
            session("modular_zh") { native ->
                val raw = "xihuan'n"
                native.type(raw, append)
                val menu = decode(native.command(10))
                val label = "$raw / explicit final initial / append=$append; candidates=${menu.candidates.take(8)}"
                assertTrue(label, menu.candidates.isNotEmpty())
                val first = menu.candidates.first()
                assertTrue("The explicit final initial must remain part of the complete literal reading: $label", readings.matches(raw, first.text))
                assertTrue(label, first.corrections.isEmpty())
                assertEquals(label, raw.length, first.consumedRaw)
                assertEquals(label, raw, native.command(7)[3])
            }
        }
    }

    @Test fun repeatedNativeRepairSelectionsCannotOverrideTheOriginalCompleteSpelling() = withNative { readings ->
        for ((raw, explicit, expected, repair) in listOf(
            listOf("xieyiduan", "xie'yi'duan", "写一段", "写一点"),
            listOf("xiaoxizhuang", "xiao'xi'zhuang", "小西装", "小辛庄"))) {
            repeat(12) { priorUses ->
                session("modular_zh") { native ->
                    native.type(raw, false)
                    val menu = decode(native.command(10))
                    val selected = menu.candidates.firstOrNull { it.text == repair && it.corrections.isNotEmpty() }
                    assertNotNull("Real repaired choice disappeared during native learning: $raw / use=${priorUses + 1}; candidates=${menu.candidates.take(8)}", selected)
                    val choice = checkNotNull(selected)
                    assertFalse("The learning fixture must change the actual spelling", readings.matches(raw, choice.text))
                    assertEquals("The selected repair must consume the entire source", raw.length, choice.consumedRaw)
                    val accepted = decode(native.command(11, choice.index))
                    assertEquals("Every real native repair selection must commit its displayed word", repair, accepted.commit)
                    assertEquals("", accepted.raw)
                }
            }
            for (spelling in listOf(raw, explicit)) {
                for (append in listOf(false, true)) {
                    session("modular_zh") { native ->
                        native.type(spelling, append)
                        val menu = decode(native.command(10))
                        val label = "$spelling / 12 confirmed $repair / append=$append; candidates=${menu.candidates.take(8)}"
                        assertEquals("Native user frequency changed a genuine complete spelling: $label", expected, menu.candidates.firstOrNull()?.text)
                        val first = menu.candidates.first()
                        assertTrue(label, first.corrections.isEmpty())
                        assertEquals(label, spelling.length, first.consumedRaw)
                        assertTrue(label, readings.matches(spelling, first.text))
                        assertEquals(label, spelling, native.command(7)[3])
                    }
                }
            }
        }
    }

    @Test fun repairedAlternativesRemainLiteralCandidatesWhenTheirRealSpellingIsTyped() = withNative { readings ->
        // No native candidate is accepted in this test: both schemas begin with an
        // empty isolated user dictionary, independent of the learned-history cases.
        for (schema in listOf("modular_zh_private", "modular_zh")) {
            for (append in listOf(false, true)) {
                for ((raw, expected) in listOf("xieyidian" to "写一点", "xiaoxinzhuang" to "小辛庄")) {
                    val label = "$raw / $schema / append=$append"
                    session(schema) { native ->
                        native.type(raw, append)
                        val menu = decode(native.command(10))
                        val target = menu.candidates.firstOrNull { it.text == expected }
                        assertNotNull("The genuinely typed alternative must remain in the first real native batch: $label; candidates=${menu.candidates.take(8)}", target)
                        val literal = checkNotNull(target)
                        assertTrue("The alternative's genuine spelling must not be marked as a repair: $label", literal.corrections.isEmpty())
                        assertEquals("The alternative must consume its whole actual spelling: $label", raw.length, literal.consumedRaw)
                        assertTrue(label, readings.matches(raw, literal.text))
                        val first = menu.candidates.first()
                        assertTrue("The leading choice must also match the complete genuine spelling: $label", readings.matches(raw, first.text))
                        assertTrue(label, first.corrections.isEmpty())
                        assertEquals(label, raw.length, first.consumedRaw)
                        assertEquals(label, raw, native.command(7)[3])
                    }
                }
            }
        }
    }
}

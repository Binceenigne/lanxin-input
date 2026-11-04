package me.djyx.modularime

import android.os.Bundle
import android.system.Os
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.Candidate
import me.djyx.modularime.core.CandidateWeights
import me.djyx.modularime.core.CorrectionMetadata
import me.djyx.modularime.core.PinyinReadingValidator
import me.djyx.modularime.data.AiWordMemory
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.engine.RimeNative
import me.djyx.modularime.resources.ResourceCatalog
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Opt-in, fixed synthetic spellings only. No host/editor access or production input capture. */
@RunWith(AndroidJUnit4::class)
class PinyinRankingDiagnosticTest {
    @Test fun inspectFixedNativeRankingFixtures() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Fixed ranking diagnostics must be explicitly enabled", args.getString("rankingAudit") == "true")
        val profile = args.getString("rankingProfile", "fixed-native")
        require(profile.matches(Regex("[a-z0-9_-]{1,48}")))
        val seed = args.getString("rankingMemory", "none")
        require(seed in setOf("none", "corrected", "exact", "both"))
        val nativeHistory = args.getString("rankingNativeHistory", "none")
        require(nativeHistory in setOf("none", "confirmed-prefix"))
        val output = File(inst.targetContext.filesDir, "pinyin-ranking-audit/$profile.jsonl")
        require(!output.exists()) { "Refusing to overwrite earlier fixed ranking evidence" }
        val context = ResourceTestFixtures.isolatedContext("ranking-diagnostic")
        try {
            val source = ResourceCatalog(inst.targetContext)
            val target = ResourceCatalog(context)
            source.specs.filter { it.group in setOf("dictionary", "grammar") }.forEach { spec ->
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
            val memory = AiWordMemory(context, now = { 0L })
            val seeded = when (seed) {
                "corrected" -> listOf("额", "写一点", "协议族", "生气")
                "exact" -> listOf("呃呃", "写一段", "写一段话")
                "both" -> listOf("额", "写一点", "协议族", "生气", "呃呃", "写一段", "写一段话")
                else -> emptyList()
            }
            seeded.forEach { word -> repeat(12) { check(memory.learn(word, true, true)) } }
            val weights = memory.weights(true)
            output.parentFile!!.mkdirs()
            val done = CountDownLatch(1)
            val outcome = AtomicReference<Result<Unit>>()
            RimeEngine.withIsolatedRuntimeForTest(context, {
                if (nativeHistory == "confirmed-prefix") {
                    // Reproduce actual user-dictionary learning using real selected candidates.
                    // The isolated normal schema shares neither data nor sessions with the user.
                    for (raw in listOf("xieyiduan", "xie'yi'duan")) {
                        val handle = RimeNative.createSession("modular_zh")
                        check(handle != 0L)
                        try {
                            raw.forEach { letter -> assertEquals("", RimeNative.command(handle, 1, letter.code)[3]) }
                            val menu = RimeNative.command(handle, 10, 0)
                            val index = (0 until menu[7].toInt()).firstOrNull { menu[8 + it * 2] == "写一段" }
                                ?: error("The real confirmed-prefix fixture is unavailable")
                            val accepted = RimeNative.command(handle, 11, index)
                            assertEquals("写一段", accepted[3])
                            assertEquals("", accepted[0])
                        } finally { RimeNative.destroySession(handle) }
                    }
                }
                for (schema in listOf("modular_zh_private", "modular_zh")) {
                    for (feed in listOf("per-key", "append")) {
                        for (raw in listOf("nihao", "ee", "e'e", "xieyiduan", "xie'yi'duan", "xieyiduanh", "xie'yi'duan'h", "xiaoxizhuang", "xiao'xi'zhuang", "shenqi", "shebgqi")) {
                            val handle = RimeNative.createSession(schema)
                            check(handle != 0L)
                            try {
                                val automatic = JSONArray()
                                val appended = if (feed == "append") RimeNative.appendSpelling(handle, raw) else null
                                if (appended == null) raw.forEach { letter ->
                                    val step = RimeNative.command(handle, 1, letter.code)
                                    if (step[3].isNotEmpty()) automatic.put(step[3])
                                } else if (appended[3].isNotEmpty()) automatic.put(appended[3])
                                val data = RimeNative.command(handle, 10, 0)
                                val count = data[7].toInt()
                                val offset = 8 + count * 2
                                val known = data.getOrNull(offset + 4) == "ce1"
                                val candidates = (0 until count).map { index ->
                                    val metadata = CorrectionMetadata.decode(if (known) data.getOrNull(offset + 5 + index).orEmpty() else "", data[0])
                                    Candidate(data[8 + index * 2], data[9 + index * 2], index,
                                        nativeAbsolute = true, corrections = metadata.edits, fullSpelling = metadata.fullSpelling, consumedRaw = metadata.consumedRaw)
                                }
                                fun serialized(values: List<Candidate>) = JSONArray(values.map { candidate ->
                                    JSONObject().put("text", candidate.text).put("comment", candidate.comment)
                                        .put("index", candidate.index).put("source", candidate.source.name)
                                        .put("fullSpelling", candidate.fullSpelling).put("consumedRaw", candidate.consumedRaw)
                                        .put("exactMatch", candidate.exactMatch ?: JSONObject.NULL).put("matchesRawReadings", readings.matches(raw, candidate.text))
                                        .put("corrections", JSONArray(candidate.corrections.map { edit ->
                                            JSONObject().put("kind", edit.kind.name).put("start", edit.start).put("end", edit.end).put("replacement", edit.replacement)
                                        }))
                                })
                                val row = JSONObject().put("syntheticOnly", true).put("schema", schema).put("feed", feed)
                                    .put("usedAppend", appended != null).put("raw", data[0]).put("preedit", data[1])
                                    .put("preview", data[2]).put("nativeMetadata", known).put("candidates", serialized(candidates))
                                    .put("memorySeed", seed).put("seededWords", JSONArray(seeded))
                                    .put("nativeHistory", nativeHistory)
                                    .put("memoryRecall", JSONArray(memory.pinyin(raw, readings, true)))
                                    .put("memoryMatches", JSONArray(memory.pinyinMatches(raw, readings, true).map { match ->
                                        JSONObject().put("word", match.word).put("exact", match.exact)
                                    }))
                                    .put("weightedNativeCandidates", serialized(CandidateWeights.rankLocal(candidates, weights, rawLength = raw.length)))
                                    .put("committedDuringTyping", automatic).put("rawCommit", RimeNative.command(handle, 7, 0)[3])
                                output.appendText(row.toString() + "\n")
                                assertEquals("The fixed raw spelling must survive decoding", raw, data[0])
                                assertEquals("The fixed raw spelling must survive raw commit", raw, row.getString("rawCommit"))
                                assertEquals("Typing the fixture must not auto-commit", 0, automatic.length())
                            } finally { RimeNative.destroySession(handle) }
                        }
                    }
                }
            }, { outcome.set(it); done.countDown() })
            assertTrue("Real fixed native ranking diagnostic timed out", done.await(10, TimeUnit.MINUTES))
            outcome.get().getOrThrow()
            inst.sendStatus(2, Bundle().apply { putString("stream", "Fixed synthetic ranking evidence: ${output.name}; memory=$seed; nativeHistory=$nativeHistory\n") })
        } finally { ResourceTestFixtures.cleanup(context) }
    }
}

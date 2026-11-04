package me.djyx.modularime.ai

import me.djyx.modularime.core.AiContracts
import me.djyx.modularime.data.VocabularyReviewStore.Candidate
import me.djyx.modularime.data.VocabularyReviewStore.Checkpoint
import me.djyx.modularime.data.VocabularyReviewStore.Scene
import me.djyx.modularime.data.VocabularyReviewStore.WordCount
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class VocabularyExpansionClientTest {
    private data class Call(val work: CompletionClient.Work, val emit: (CompletionClient.Event) -> Unit) {
        fun reply(text: String) = emit(CompletionClient.Event.Text(text, true))
    }
    private class Fixture {
        var now = 1_700_000_000_000L
        val calls = LinkedBlockingQueue<Call>()
        val events = LinkedBlockingQueue<VocabularyExpansionClient.Event>()
        var cancellations = 0
        val client = VocabularyExpansionClient({ object : VocabularyExpansionClient.Transport {
            override fun request(config: CompletionClient.Config, work: CompletionClient.Work, emit: (CompletionClient.Event) -> Unit) { calls.add(Call(work, emit)) }
            override fun cancel() { cancellations++ }
            override fun close() = Unit
        } }, { now })
        val word = WordCount("蓝心", count = 8, sources = listOf("local"), isNew = true)
        val evidence = listOf(word,WordCount("接口契约",count=3,isNew=true),WordCount("联调观测",count=3,isNew=true))
        val request = VocabularyExpansionClient.Request("period_one", evidence, existingWords = listOf("已有词"), previouslyExpanded = listOf(Candidate("历史词", "zh", "old_scene")), wordsPerScene = 100, parallelism = 2)
        val checkpoint = Checkpoint("run_one", "period_one", "analysis", evidence, startedAt = now, updatedAt = now)
        val config = CompletionClient.Config("https://api.openai.com/v1", "synthetic-test-key", "gpt-6.1-sol")
        fun start(cp: Checkpoint = checkpoint) = client.start(config, request, cp) { events.add(it) }
        fun call(): Call = calls.poll(5, TimeUnit.SECONDS) ?: error("request did not arrive")
        inline fun <reified T : VocabularyExpansionClient.Event> event(): T {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (System.nanoTime() < deadline) { val event = events.poll(50, TimeUnit.MILLISECONDS); if (event is T) return event }
            error("event did not arrive: ${T::class.java.simpleName}")
        }
        fun scenes(count: Int) = JSONObject().put("scenes", JSONArray((1..count).map { JSONObject().put("title", "场景${it}").put("description", "常见交流与专业术语").put("seeds", JSONArray(evidence.map {it.word})) })).toString()
        fun words(vararg words: String) = JSONObject().put("words", JSONArray(words.map { JSONObject().put("word", it).put("language", "zh") })).toString()
    }

    @Test fun isolatedTermsNeverIssueAnalysisOrExpansionEvenWithOneVeryFrequentWord() {
        val f=Fixture()
        try {
            val words=listOf(f.word.copy(count=1000),f.evidence[1].copy(count=1))
            f.client.start(f.config,f.request.copy(words=words),f.checkpoint.copy(words=words)){f.events.add(it)}
            assertTrue(f.event<VocabularyExpansionClient.Event.Completed>().checkpoint.scenes.isEmpty())
            assertNull(f.calls.poll(100,TimeUnit.MILLISECONDS))
        }finally {f.client.close()}
    }
    @Test fun domainEvidenceGatesExpansionAfterClassificationAndAlsoOnResume() {
        val f=Fixture()
        try {
            f.start()
            val domains=JSONArray().put(JSONObject().put("title","接口联调").put("description","多个新增术语聚集").put("seeds",JSONArray(f.evidence.map {it.word})))
                .put(JSONObject().put("title","偶发话题").put("description","偶尔输入一次").put("seeds",JSONArray(listOf(f.word.word))))
            f.call().reply(JSONObject().put("scenes",domains).toString())
            val strong=f.call();assertTrue(strong.work.input.contains("接口联调"));assertNull(f.calls.poll(100,TimeUnit.MILLISECONDS))
            strong.reply(f.words("接口联调追踪"))
            val cp=f.event<VocabularyExpansionClient.Event.Completed>().checkpoint
            assertEquals(2,cp.completedSceneIds.size);assertEquals(1,cp.candidates.size)
            val weak=cp.scenes.single {it.title=="偶发话题"}
            f.start(cp.copy(stage="paused",scenes=listOf(weak),completedSceneIds=emptyList(),candidates=emptyList()))
            assertTrue(f.event<VocabularyExpansionClient.Event.Completed>().checkpoint.candidates.isEmpty())
            assertNull(f.calls.poll(100,TimeUnit.MILLISECONDS))
        }finally {f.client.close()}
    }
    @Test fun analysisPrecedesBoundedParallelExpansionAndDedupesAllKnownAndConcurrentWords() {
        val f = Fixture()
        try {
            f.start(); val analysis = f.call()
            assertEquals("max", analysis.work.thinking)
            assertEquals(AiContracts.DEFAULT_WRITE_TOKENS, analysis.work.maxTokens)
            assertTrue(analysis.work.maxChars >= 16_000)
            assertTrue(analysis.work.input.contains("先在内部分析"))
            analysis.reply(f.scenes(3))
            val first = f.call(); val second = f.call()
            assertNull(f.calls.poll(80, TimeUnit.MILLISECONDS))
            first.reply(f.words("已有词", "历史词", "蓝心", "需求评审", "需求评审"))
            val third = f.call()
            second.reply(f.words("需求评审", "协作流程")); third.reply(f.words("边界测试"))
            val completed = f.event<VocabularyExpansionClient.Event.Completed>().checkpoint
            assertEquals(3, completed.completedSceneIds.size)
            assertEquals(setOf("需求评审", "协作流程", "边界测试"), completed.candidates.map { it.word }.toSet())
            assertEquals("expansion", completed.stage)
            assertFalse(completed.toJson().toString().contains("synthetic-test-key"))
        } finally { f.client.close() }
    }

    @Test fun pausePreservesFinishedSceneAndResumeRequestsOnlyUnfinishedScenes() {
        val f = Fixture()
        try {
            f.start(); f.call().reply(f.scenes(2))
            val first = f.call(); val late = f.call()
            first.reply(f.words("已完成词"))
            while (f.event<VocabularyExpansionClient.Event.CheckpointSaved>().checkpoint.completedSceneIds.isEmpty()) { /* consume the preceding analysis checkpoints */ }
            f.client.pause()
            val paused = f.event<VocabularyExpansionClient.Event.Paused>().checkpoint
            assertEquals(1, paused.completedSceneIds.size)
            assertEquals("paused", paused.stage)
            assertTrue(f.cancellations > 0)
            late.reply(f.words("迟到结果"))
            f.start(paused)
            val remaining = f.call()
            assertFalse(remaining.work.input.contains("使用场景索引"))
            assertNull(f.calls.poll(80, TimeUnit.MILLISECONDS))
            remaining.reply(f.words("继续拓词"))
            val completed = f.event<VocabularyExpansionClient.Event.Completed>().checkpoint
            assertEquals(setOf("已完成词", "继续拓词"), completed.candidates.map { it.word }.toSet())
        } finally { f.client.close() }
    }

    @Test fun malformedSceneDoesNotStartExpansionOrInventReplacementOutput() {
        val f = Fixture()
        try {
            f.start()
            repeat(3){f.call().reply("{\"scenes\":[{\"title\":\"技术讨论\",\"description\":\"词汇\",\"seeds\":[\"模型自造的输入证据\"]}]}")}
            val failure = f.event<VocabularyExpansionClient.Event.Failed>()
            assertTrue(failure.checkpoint.scenes.isEmpty())
            assertTrue(failure.checkpoint.candidates.isEmpty())
            assertNull(f.calls.poll(80, TimeUnit.MILLISECONDS))
        } finally { f.client.close() }
    }

    @Test fun invalidCandidateFormatGetsBoundedCorrectionRetryWithoutRelaxingImportValidation() {
        val f=Fixture()
        try {
            f.start();f.call().reply(f.scenes(1));f.call().reply(f.words("CI/CD"))
            val correction=f.call();assertTrue(correction.work.input.contains("请重新生成本任务的完整JSON"))
            correction.reply(f.words("持续集成流水线"))
            val result=f.event<VocabularyExpansionClient.Event.Completed>().checkpoint
            assertEquals(listOf("持续集成流水线"),result.candidates.map {it.word});assertEquals(1,result.retryAttempt)
            assertFalse(result.candidates.any {it.word=="CI/CD"})
        }finally {f.client.close()}
    }

    @Test fun checkpointSaveFailureStopsBeforeAnyNetworkRequest() {
        val f = Fixture()
        try {
            f.client.start(f.config, f.request, f.checkpoint) { event ->
                if (event is VocabularyExpansionClient.Event.CheckpointSaved) error("disk unavailable")
                f.events.add(event)
            }
            f.event<VocabularyExpansionClient.Event.Failed>()
            assertNull(f.calls.poll(80, TimeUnit.MILLISECONDS))
        } finally { f.client.close() }
    }

    @Test fun pauseDuringCheckpointPersistenceCannotBeFollowedByANewRequest() {
        val f = Fixture()
        try {
            f.client.start(f.config, f.request, f.checkpoint) { event ->
                f.events.add(event)
                if (event is VocabularyExpansionClient.Event.CheckpointSaved && event.checkpoint.stage == "analysis") f.client.pause()
            }
            val paused = f.event<VocabularyExpansionClient.Event.Paused>()
            assertTrue(paused.checkpoint.scenes.isEmpty())
            assertNull(f.calls.poll(80, TimeUnit.MILLISECONDS))
        } finally { f.client.close() }
    }

    @Test fun strictCandidateSchemaRejectsPronunciationAndExtraTextAndFoldsEnglishDuplicates() {
        assertThrows(IllegalArgumentException::class.java) { VocabularyExpansionClient.parseCandidates("{\"words\":[{\"word\":\"词语\",\"language\":\"zh\",\"pinyin\":\"ciyu\"}]}", "scene", 100) }
        assertThrows(IllegalArgumentException::class.java) { VocabularyExpansionClient.parseCandidates("{\"words\":[]} {\"words\":[]}", "scene", 100) }
        assertThrows(IllegalArgumentException::class.java) { VocabularyExpansionClient.parseCandidates("{\"words\":[{\"word\":\"完整句子。\",\"language\":\"zh\"}]}", "scene", 100) }
        val result = VocabularyExpansionClient.parseCandidates("{\"words\":[{\"word\":\"OpenAPI\",\"language\":\"en\"},{\"word\":\"openapi\",\"language\":\"en\"}]}", "scene", 100)
        assertEquals(1, result.size)
        assertEquals("OpenAPI", result.single().word)
    }

    @Test fun mixedValidListDropsUnsafeOrUnsupportedRowsWithoutStoringTheirContents() {
        val blocked="sk-"+"x".repeat(16)
        val entries=listOf("联调观测" to "zh","CI/CD" to "en","验证码" to "zh","" to "en",blocked to "en","联调观测" to "zh")
        val raw=JSONObject().put("words",JSONArray(entries.map {(word,language)->JSONObject().put("word",word).put("language",language)})).toString()
        val batch=VocabularyExpansionClient.parseCandidateBatch(raw,"scene",100)
        assertEquals(listOf("联调观测"),batch.words.map {it.word});assertEquals(4,batch.rejected);assertEquals(1,batch.duplicates)
        assertFalse(batch.words.toString().contains(blocked))
        assertThrows(IllegalArgumentException::class.java){VocabularyExpansionClient.parseCandidates("""{"words":[{"word":"安全词","language":"zh","apiKey":"untrusted"}]}""","scene",100)}
    }

    @Test fun highestDepthKeepsUnknownFixedAndModelSpecificCapabilityBoundaries() {
        assertEquals("default", VocabularyExpansionClient.highestThinking(ReasoningPolicy.resolve("https://custom.example/v1", "unknown")))
        assertEquals("enabled", VocabularyExpansionClient.highestThinking(ReasoningPolicy.resolve("https://api.deepseek.com/v1", "deepseek-r1")))
        val existing = Scene("stable_scene", "技术交流", "技术概念", listOf("蓝心"))
        val parsed = VocabularyExpansionClient.parseScenes("{\"scenes\":[{\"title\":\"技术交流\",\"description\":\"本期技术相关概念\",\"seeds\":[\"蓝心\"]}]}", listOf(WordCount("蓝心", isNew=true)), listOf(existing), 6, 1)
        assertEquals("stable_scene", parsed.single().id)
    }

    @Test fun allKnownCandidatesCompleteHonestlyWithNoInventedFallbackOrExtraRequest() {
        val f = Fixture()
        try {
            f.start(); f.call().reply(f.scenes(1))
            f.call().reply(f.words("已有词", "历史词", "蓝心"))
            val completed = f.event<VocabularyExpansionClient.Event.Completed>().checkpoint
            assertTrue(completed.candidates.isEmpty())
            assertEquals(1, completed.completedSceneIds.size)
            assertNull(f.calls.poll(80, TimeUnit.MILLISECONDS))
        } finally { f.client.close() }
    }
}

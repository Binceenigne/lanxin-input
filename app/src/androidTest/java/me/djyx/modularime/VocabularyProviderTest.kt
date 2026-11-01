package me.djyx.modularime

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.ai.ReasoningPolicy
import me.djyx.modularime.ai.VocabularyExpansionClient
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.PersonalLexicon
import me.djyx.modularime.data.SecretStore
import me.djyx.modularime.data.VocabularyReviewStore
import me.djyx.modularime.data.VocabularyInventory
import me.djyx.modularime.core.VocabularyTerms
import me.djyx.modularime.settings.BetaEnrollment
import me.djyx.modularime.settings.ThemeGenerationClient
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.Collections

/** Explicit network opt-in. Only fixed synthetic terms/intention; never user aggregates or host text. */
@RunWith(AndroidJUnit4::class)
class VocabularyProviderTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private fun config(): CompletionClient.Config {
        assumeTrue("Enable the synthetic provider check explicitly", InstrumentationRegistry.getArguments().getString("vocabularyProvider") == "true")
        val target = inst.targetContext
        val beta = BetaEnrollment.load(target)
        if (beta != null) return CompletionClient.Config(beta.base, beta.credential(beta.base, beta.model), beta.model)
        val prefs = AppPrefs(target)
        val saved = SecretStore(target).get("apiKey")
        if (saved.isNotBlank() && prefs.text("apiBase").isNotBlank() && prefs.text("model").isNotBlank())
            return CompletionClient.Config(prefs.text("apiBase"), saved, prefs.text("model"), reasoningFormat = prefs.text("aiReasoningFormat", "auto"))
        error("No private test provider configured")
    }
    @Test fun realModelAnalyzesExpandsAndPassesTheSameStrictPersonalImport() {
        val config = config()
        val context = ResourceTestFixtures.isolatedContext("vocabulary-provider")
        val store = VocabularyReviewStore(context)
        val lexicon = PersonalLexicon(AppPrefs(context))
        val inventory = VocabularyInventory(context,AppPrefs(context))
        val shapes=Collections.synchronizedList(mutableListOf<JSONObject>())
        val client = VocabularyExpansionClient({object:VocabularyExpansionClient.Transport {
            private val transport=CompletionClient()
            override fun request(config:CompletionClient.Config,work:CompletionClient.Work,emit:(CompletionClient.Event)->Unit){
                transport.requestWork(config,work){event->
                    if(event is CompletionClient.Event.Text&&event.done){
                        // Fixed synthetic probe only: structural counters, never response text.
                        val shape=JSONObject().put("analysis",work.input.contains("个人词库使用场景索引"))
                        val value=runCatching {JSONObject(event.text)}.getOrNull();shape.put("json",value!=null)
                        value?.optJSONArray("words")?.let {words->var invalid=0;var oversized=0
                            for(i in 0 until words.length()){val row=words.optJSONObject(i);val text=row?.optString("word").orEmpty();if(!VocabularyReviewStore.validWord(text,row?.optString("language").orEmpty()))invalid++;if(text.codePointCount(0,text.length)>40)oversized++}
                            shape.put("rows",words.length()).put("invalid",invalid).put("oversized",oversized)
                        };shapes.add(shape)
                    };emit(event)
                }
            }
            override fun cancel()=transport.cancel()
            override fun close()=transport.close()
        }},System::currentTimeMillis)
        val completed = CountDownLatch(1)
        val result = AtomicReference<VocabularyReviewStore.Checkpoint>()
        val failure = AtomicReference<String>()
        val checkpoints = AtomicInteger()
        val start = System.nanoTime()
        try {
            ResourceTestFixtures.seedDictionaries(context);inventory.verifyReady()
            listOf("前后端联调", "持续集成", "接口测试", "代码审查").forEach { store.recordConfirmed(it, "manual", true,isNew=true) }
            val snapshot = store.snapshot()
            val checkpoint = store.beginReview(snapshot.current.id)
            client.start(config, VocabularyExpansionClient.Request(checkpoint.periodId, checkpoint.words,
                existingWords = listOf("软件工程"), maxScenes = 2, wordsPerScene = 40, parallelism = 2,
                keepNovel={candidates->val keys=inventory.novelKeys(candidates.map {it.word});candidates.filter {VocabularyTerms.key(it.word) in keys}}), checkpoint) { event ->
                when (event) {
                    is VocabularyExpansionClient.Event.CheckpointSaved -> { store.saveCheckpoint(event.checkpoint); checkpoints.incrementAndGet() }
                    is VocabularyExpansionClient.Event.Completed -> { result.set(event.checkpoint); completed.countDown() }
                    is VocabularyExpansionClient.Event.Failed -> { failure.set(event.message); completed.countDown() }
                    else -> Unit
                }
            }
            assertTrue("Synthetic vocabulary provider timeout", completed.await(300, TimeUnit.SECONDS))
            assertNull("Real provider did not complete the strict schema: ${failure.get()}; shape=$shapes", failure.get())
            val value = result.get() ?: error("Missing completed checkpoint")
            assertTrue(value.scenes.isNotEmpty()); assertEquals(value.scenes.size, value.completedSceneIds.size)
            assertTrue("Provider returned no terms to validate", value.candidates.size+value.duplicateCount>0)
            assertEquals(value.candidates.map {VocabularyTerms.key(it.word)}.toSet(),inventory.novelKeys(value.candidates.map {it.word}))
            assertEquals(value.candidates.size, value.candidates.map { VocabularyReviewStore.wordKey(it.word, it.language) }.distinct().size)
            assertEquals(VocabularyExpansionClient.highestThinking(ReasoningPolicy.resolve(config.baseUrl, config.model, config.reasoningFormat)), value.thinking)
            val added = lexicon.addWords(value.candidates.map { it.word }, source = "ai", learningAllowed = true)
            assertEquals(value.candidates.size, added.added + added.duplicates)
            store.finishReview(value, value.candidates.map { it.word })
            assertEquals("complete", store.snapshot().checkpoint!!.stage)
            assertTrue(lexicon.items().all { lexicon.sourceOf(it.id) == "ai" })
            inst.sendStatus(2, Bundle().apply { putString("stream", "VOCABULARY_PROVIDER scenes=${value.scenes.size} terms=${value.candidates.size} duplicates=${value.duplicateCount} checkpoints=${checkpoints.get()} thinking=${value.thinking} elapsedMs=${(System.nanoTime()-start)/1_000_000}\n") })
        } finally { client.close(); store.flush(); ResourceTestFixtures.cleanup(context) }
    }
    @Test fun realModelUsesTheSimplifiedThemePromptAndReturnsEightColors() {
        val config = config()
        val done = CountDownLatch(1)
        val result = AtomicReference<Result<JSONObject>>()
        val start = System.nanoTime()
        lateinit var client: ThemeGenerationClient
        inst.runOnMainSync {
            client = ThemeGenerationClient()
            client.generate(config.baseUrl, config.key, "晴空下的橙色汽水，清爽明亮", model = config.model, reasoningFormat = config.reasoningFormat) {
                result.set(it); done.countDown()
            }
        }
        try {
            assertTrue("Synthetic theme provider timeout", done.await(180, TimeUnit.SECONDS))
            assertTrue("Real provider rejected the simplified theme schema (${result.get().exceptionOrNull()?.javaClass?.simpleName})", result.get().isSuccess)
            assertEquals(8, result.get().getOrThrow().getJSONObject("colors").length())
            inst.sendStatus(2, Bundle().apply { putString("stream", "VOCABULARY_THEME_PROVIDER colors=8 elapsedMs=${(System.nanoTime()-start)/1_000_000}\n") })
        } finally { inst.runOnMainSync { client.close() } }
    }
}

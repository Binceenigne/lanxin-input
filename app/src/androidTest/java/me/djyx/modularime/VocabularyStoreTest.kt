package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.CandidateWeights
import me.djyx.modularime.data.AiWordMemory
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.ExternalLexiconStore
import me.djyx.modularime.data.PersonalLexicon
import me.djyx.modularime.data.PhraseStore
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class VocabularyStoreTest {
    private fun scoped(action: (Context) -> Unit) {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "vocabulary-test-${UUID.randomUUID()}-"; val names = mutableSetOf<String>(); val folder = File(base.cacheDir, prefix)
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefix + name, mode).also { names += prefix + name }
            override fun getFilesDir() = folder
            override fun getApplicationContext(): Context = this
        }
        try { action(context) } finally { names.forEach { base.deleteSharedPreferences(it) }; folder.deleteRecursively() }
    }
    private fun entry(id: String, word: String, code: String, language: String = "zh") = JSONObject().put("id", id).put("word", word).put("code", code).put("language", language).put("frequency", 1)

    @Test fun legacyWordsBeyondOldCapacityAndLongPhrasesSurviveTheCombinedPage() = scoped { context ->
        val prefs = AppPrefs(context); val lexicon = PersonalLexicon(prefs)
        val legacy = JSONArray((0 until 400).map { entry("legacy_$it", "词语$it", "ceshi$it") })
        prefs.put("personalWords", PersonalLexicon.validateJson(legacy.toString()))
        val phrase = "第一行\n" + "完整原文".repeat(2000); PhraseStore(context).add(phrase)
        lexicon.warmUp()
        assertEquals(400, lexicon.items().size)
        val page = lexicon.page(399, 2)
        assertEquals(401, page.getInt("total")); assertFalse(page.getBoolean("hasMore"))
        val phraseItem = page.getJSONArray("items").getJSONObject(1)
        assertEquals("phrase", phraseItem.getString("source")); assertEquals(phrase, lexicon.phraseText(phraseItem.getString("id")))
        assertEquals(phrase, PhraseStore(context).all().single())
        assertEquals("词语399", lexicon.suggest("ceshi399", "zh").single().word)
        assertTrue(lexicon.removeCombined(phraseItem.getString("id"))); assertTrue(PhraseStore(context).all().isEmpty())
    }
    @Test fun bulkPlainWordsDedupeAndUnresolvedReadingsStayEditable() = scoped { context ->
        val prefs = AppPrefs(context); val lexicon = PersonalLexicon(prefs); lexicon.warmUp()
        val result = lexicon.addWords("蓝心\n蓝心\nhello\n未收录🙂")
        assertEquals(3, result.added); assertEquals(1, result.duplicates); assertEquals(listOf("未收录🙂"), result.pending.map { it.word })
        assertEquals("lan xin", lexicon.items().first { it.word == "蓝心" }.code)
        assertTrue(lexicon.contains("HELLO", "en")); assertEquals("蓝心", lexicon.suggest("lx", "zh").single().word)
        val pending = lexicon.items().first { it.word == "未收录🙂" }; assertEquals("", pending.code)
        val before = lexicon.snapshot().toString()
        assertThrows(IllegalArgumentException::class.java) { lexicon.addWords(listOf("valid", "bad\u0000")) }
        assertEquals(before, lexicon.snapshot().toString())
    }
    @Test fun savedAiAndConstructedWordsHaveImmediateExactCodeWeightsWithoutFakeUsage() = scoped { context ->
        val prefs=AppPrefs(context);val lexicon=PersonalLexicon(prefs);val memory=AiWordMemory(context)
        prefs.put("learning",true);prefs.put("private",false);lexicon.warmUp()
        assertEquals(1,lexicon.addWords(listOf("蓝心词舟"),"ai").added)
        val once=lexicon.candidateWeights("lanxincizhou","zh")
        assertEquals(CandidateWeights.savedWordWeight(1),once.getValue("蓝心词舟"),1e-8)
        assertEquals(once,lexicon.candidateWeights("l'x'c'z","zh"));assertTrue(lexicon.candidateWeights("lanxin","zh").isEmpty())
        assertEquals("",memory.snapshot().getString("words"))
        val item=lexicon.items().single();lexicon.recordUse(item.id,true)
        assertTrue(lexicon.candidateWeights("lanxincizhou","zh").getValue(item.word)>once.getValue(item.word))
        assertEquals("ai",lexicon.source(item.id));assertEquals(2,PersonalLexicon(prefs).items().single().frequency)
        assertTrue(lexicon.learnConstructed("词舟", "ci zhou",true,true))
        assertEquals(CandidateWeights.savedWordWeight(1),lexicon.candidateWeights("cizhou","zh").getValue("词舟"),1e-8)
        assertTrue(lexicon.candidateWeights("cizhou","zh",false).isEmpty())
        prefs.put("private",true);assertTrue(lexicon.candidateWeights("cizhou","zh").isEmpty())
        prefs.put("private",false);prefs.put("learning",false);assertTrue(lexicon.candidateWeights("cizhou","zh").isEmpty())
    }
    @Test fun constructedWordsRequireHostConfirmationAndThePrivacyGate() = scoped { context ->
        val prefs = AppPrefs(context); val lexicon = PersonalLexicon(prefs); lexicon.warmUp()
        assertFalse(lexicon.learnConstructed("蓝心", "lx", false, true))
        assertFalse(lexicon.learnConstructed("蓝心", "lx", true, false))
        prefs.put("private", true); assertFalse(lexicon.learnConstructed("蓝心", "lx", true, true)); prefs.put("private", false)
        prefs.put("learning", false); assertFalse(lexicon.learnConstructed("蓝心", "lx", true, true)); prefs.put("learning", true)
        assertTrue(lexicon.learnConstructed("蓝心", "lx", true, true)); assertEquals("learned", lexicon.source(lexicon.items().single().id))
        assertEquals("lan xin", lexicon.items().single().code)
        assertTrue(lexicon.learnConstructed("蓝心", "lanxin", true, true)); assertEquals(1, lexicon.items().size); assertEquals(2, lexicon.items().single().frequency)
        assertTrue(lexicon.suggest("lanxin", "zh", false).isEmpty())
        assertEquals(1, lexicon.addWords("重庆").pending.size)
        assertEquals("重庆",lexicon.suggest("chongqing","zh").single().word)
        assertEquals("重庆",lexicon.suggest("zhongqing","zh").single().word)
        assertEquals("",lexicon.suggest("cq","zh").single().code)
        assertTrue(lexicon.learnConstructed("重庆", "chongqing", true, true))
        val resolved = lexicon.items().first { it.word == "重庆" }; assertEquals("chong qing", resolved.code); assertEquals("manual", lexicon.source(resolved.id))
        assertTrue(lexicon.suggest("zhongqing","zh").isEmpty())
    }
    @Test fun restoreRollbackAndLegacyPreferenceReplacementDoNotLoseSourceMetadata() = scoped { context ->
        val prefs = AppPrefs(context); val lexicon = PersonalLexicon(prefs); lexicon.addWords(listOf("hello"), "ai")
        val before = lexicon.snapshot()
        val replacement = JSONObject().put("version", 2).put("entries", JSONArray(listOf(entry("replacement", "新词", "xin ci")))).put("sources", JSONObject().put("replacement", "manual"))
        assertThrows(IllegalStateException::class.java) { lexicon.replaceForRestore(replacement) { error("another backup group failed") } }
        assertEquals(before.toString(), lexicon.snapshot().toString())
        lexicon.replaceForRestore(replacement) { prefs.put("personalWords", replacement.getJSONArray("entries").toString()) }
        assertEquals("新词", lexicon.items().single().word); assertEquals("manual", lexicon.source("replacement"))
        prefs.put("personalWords", "[]"); assertTrue(lexicon.suggest("xinci", "zh").isEmpty()); lexicon.warmUp(); assertTrue(lexicon.items().isEmpty())
    }
    @Test fun importedSourcesStaySeparateAndDeletionRemovesOnlyTheirCandidatesAndFiles() = scoped { context ->
        val store = ExternalLexiconStore(context); store.warmUp()
        val first = store.importText("first.dict.yaml", "---\nname: first\n...\n蓝心\tlan xin\t5\n")
        val second = store.importText("second.tsv", "兰心\tlan xin\t3\n重庆\tchong qing\t2\n")
        val preview = store.preview(second.id, 0, 1); assertEquals(2, preview.getInt("total")); assertTrue(preview.getBoolean("hasMore"))
        assertEquals(listOf("蓝心", "兰心"), store.suggest("lanxin").map { it.word })
        assertTrue(store.suggest("lanxin", learningAllowed = false).isEmpty())
        assertTrue(store.remove(first.id)); assertEquals(listOf("兰心"), store.suggest("lanxin").map { it.word })
        val directory = File(context.filesDir, "external-lexicons-v1")
        assertFalse(directory.listFiles().orEmpty().any { it.name.startsWith(first.id) }); assertTrue(directory.listFiles().orEmpty().any { it.name.startsWith(second.id) })
        val before = store.sourcesJson().toString()
        assertThrows(IllegalArgumentException::class.java) { store.importText("broken.tsv", "可靠\tke kao\t3\ninvalid") }
        assertEquals(before, store.sourcesJson().toString())
    }
}

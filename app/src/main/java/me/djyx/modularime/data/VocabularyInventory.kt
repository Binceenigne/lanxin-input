package me.djyx.modularime.data

import android.content.Context
import me.djyx.modularime.core.VocabularyTerms
import me.djyx.modularime.resources.ResourceCatalog
import java.io.File

/** Foreground review data worker. Stream verified dictionaries against at most one scene's
 * terms, rather than building a million-word set or touching the IME's decoding queue. */
class VocabularyInventory(private val context: Context, private val prefs: AppPrefs) {
    private val catalog = ResourceCatalog(context)
    private val personal = PersonalLexicon(prefs)
    private val external = ExternalLexiconStore(context)
    fun verifyReady() {
        val sources = catalog.specs.filter { it.group == "dictionary" }
        check(sources.isNotEmpty() && sources.all { catalog.installed(it) != null }) {
            "请先完成本地词库下载与校验，再开始整理拓词"
        }
    }
    fun novelKeys(words: Collection<String>): Set<String> {
        val remaining = words.map(VocabularyTerms::key).toMutableSet()
        personal.warmUp(); external.warmUp()
        personal.items().forEach { remaining.remove(VocabularyTerms.key(it.word)) }
        PhraseStore(context).all().forEach { remaining.remove(VocabularyTerms.key(it)) }
        remaining.removeAll(external.matchingWords(remaining))
        if (remaining.isEmpty()) return remaining
        val sources = catalog.specs.filter { it.group == "dictionary" }.map { spec ->
            catalog.installed(spec) ?: error("本地词库状态已变化，请完成下载后继续")
        }
        sources.forEach { file ->
            if (remaining.isNotEmpty()) scan(file, remaining)
        }
        if (remaining.isNotEmpty()) context.assets.open("english.txt").bufferedReader().useLines { lines ->
            for (line in lines) {
                remaining.remove(VocabularyTerms.key(line.substringBefore('\t').trim()))
                if (remaining.isEmpty()) break
            }
        }
        return remaining
    }
    private fun scan(file: File, remaining: MutableSet<String>) {
        file.bufferedReader().useLines { lines ->
            for (line in lines) {
                if ('\t' in line) remaining.remove(VocabularyTerms.key(line.substringBefore('\t')))
                if (remaining.isEmpty()) break
            }
        }
    }
}

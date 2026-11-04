package me.djyx.modularime.core

import java.util.Locale
import java.util.PriorityQueue

/** Immutable real-entry index. Prefix queries visit ranked tree nodes, never the whole dictionary. */
class LocalLexiconIndex(records: List<Record>, alternativeCodes: Map<String, List<String>> = emptyMap()) {
    data class Record(val id: String, val word: String, val code: String, val language: String, val frequency: Int)
    private data class Keyed(val key: String, val record: Record)
    private class LanguageIndex(records: List<Record>, alternativeCodes: Map<String, List<String>>) {
        val rows = records.flatMap { record -> keys(record, alternativeCodes[record.id].orEmpty()).map { Keyed(it, record) } }
            .sortedWith(compareBy<Keyed> { it.key }.thenBy { it.record.id })
        private var base = 1
        private val best: IntArray
        init {
            while (base < rows.size) base *= 2
            best = IntArray(base * 2) { -1 }
            rows.indices.forEach { best[base + it] = it }
            for (node in base - 1 downTo 1) best[node] = better(best[node * 2], best[node * 2 + 1])
        }
        private fun compare(a: Int, b: Int): Int {
            val first = rows[a].record; val second = rows[b].record
            return compareValues(second.frequency, first.frequency).takeIf { it != 0 }
                ?: compareValues(first.word, second.word).takeIf { it != 0 }
                ?: compareValues(first.id, second.id)
        }
        private fun better(a: Int, b: Int) = when { a < 0 -> b; b < 0 -> a; compare(a, b) <= 0 -> a; else -> b }
        private fun lowerBound(key: String): Int {
            var start = 0; var end = rows.size
            while (start < end) { val middle = (start + end) ushr 1; if (rows[middle].key < key) start = middle + 1 else end = middle }
            return start
        }
        fun query(query: String, prefix: Boolean, limit: Int): List<Record> {
            if (rows.isEmpty()) return emptyList()
            val start = lowerBound(query)
            val end = lowerBound(if (prefix) query + '\uffff' else query + '\u0000')
            if (start >= end) return emptyList()
            val queue = PriorityQueue<Int> { a, b -> compare(best[a], best[b]) }
            var left = start + base; var right = end + base
            while (left < right) {
                if (left and 1 == 1) { if (best[left] >= 0) queue += left; left++ }
                if (right and 1 == 1) { right--; if (best[right] >= 0) queue += right }
                left /= 2; right /= 2
            }
            val result = ArrayList<Record>(limit); val seen = HashSet<String>()
            while (queue.isNotEmpty() && result.size < limit) {
                val node = queue.remove()
                if (node >= base) {
                    val record = rows[best[node]].record
                    if (seen.add(record.id)) result += record
                } else {
                    if (best[node * 2] >= 0) queue += node * 2
                    if (best[node * 2 + 1] >= 0) queue += node * 2 + 1
                }
            }
            return result
        }
    }
    private val languages = records.filter { (it.code.isNotBlank() || it.language == "en" || !alternativeCodes[it.id].isNullOrEmpty()) && it.word.codePointCount(0, it.word.length) <= MAX_CANDIDATE_POINTS }
        .groupBy { it.language }.mapValues { LanguageIndex(it.value, alternativeCodes) }
    fun suggest(raw: String, language: String, limit: Int = 16, prefix: Boolean = language == "en"): List<Record> {
        require(limit in 1..200)
        if (raw.length > 2048) return emptyList()
        val query = normalize(raw)
        if (query.isEmpty()) return emptyList()
        return languages[language]?.query(query, prefix, limit).orEmpty()
    }
    companion object {
        const val MAX_CANDIDATE_POINTS = 100
        fun normalize(value: String): String = value.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        /** Explicit full/initial codes are authoritative, including custom mappings.
         * A longer code returned by a prefix query is still only a completion. */
        fun matchesWholeCode(raw:String,code:String,language:String="zh"):Boolean {
            val query=normalize(raw)
            return query.isNotEmpty()&&query in codeKeys(code,language)
        }
        private fun keys(record: Record, alternatives: List<String>): List<String> =
            (if (record.code.isBlank() && alternatives.isNotEmpty()) alternatives else listOf(record.code.ifBlank { if (record.language == "en") record.word else "" }))
                .flatMap { code -> codeKeys(code, record.language) }.distinct()
        private fun codeKeys(code: String, language: String): List<String> {
            val full = normalize(code)
            if (full.isEmpty()) return emptyList()
            val syllables = code.lowercase(Locale.ROOT).split(Regex("[ '\\-]+"))
            val initial = if (language == "zh" && syllables.size > 1 && syllables.all { it.isNotEmpty() && it.all { char -> char in 'a'..'z' } })
                syllables.joinToString("") { it.first().toString() } else ""
            return listOf(full, initial).filter { it.isNotEmpty() }.distinct()
        }
    }
}

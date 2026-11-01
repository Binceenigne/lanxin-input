package me.djyx.modularime.core

import java.text.Normalizer
import java.util.Locale

/** Resolves only readings evidenced by an injected, licensed local table. No invented pronunciation. */
class HanReadingTable(readings: Map<String, List<String>>) {
    data class Resolution(val code: String?, val reason: String, val unknown: List<String> = emptyList(), val ambiguous: List<String> = emptyList())
    private val forms = readings.mapNotNull { (word, values) ->
        val points = word.codePoints().toArray()
        if (points.size != 1 || !Character.isIdeographic(points[0])) return@mapNotNull null
        val normalized = values.mapNotNull(::normalizeReading).distinct().sorted()
        if (normalized.isEmpty()) null else points[0] to normalized
    }.toMap()
    /** All returned combinations are evidenced; none is selected as the word's unique reading.
     * Bound both length and Cartesian product before allocating any generated code. */
    fun indexCodes(word: String, maxCombinations: Int = 8, maxWordPoints: Int = 12): List<String> {
        require(maxCombinations in 1..32 && maxWordPoints in 1..100)
        val points = word.codePoints().toArray()
        if (points.size !in 1..maxWordPoints) return emptyList()
        var combinations = 1L
        for (point in points) {
            val values = forms[point] ?: return emptyList()
            combinations *= values.size
            if (combinations > maxCombinations) return emptyList()
        }
        var codes = listOf("")
        for (point in points) codes = codes.flatMap { prefix -> forms.getValue(point).map { if (prefix.isEmpty()) it else "$prefix $it" } }
        return codes
    }
    fun resolve(word: String, spelling: String? = null): Resolution {
        if (word.isEmpty() || word.codePointCount(0, word.length) > 100) return Resolution(null, "仅为100字以内的词语生成读音")
        val points = word.codePoints().toArray()
        val unsupported = points.filter { !Character.isIdeographic(it) || forms[it].isNullOrEmpty() }.distinct().map { String(Character.toChars(it)) }
        if (unsupported.isNotEmpty()) return Resolution(null, "本地读音表没有全部字符的可靠读音，请补充编码", unknown = unsupported)
        val ambiguous = points.filter { forms.getValue(it).size > 1 }.distinct().map { String(Character.toChars(it)) }
        if (spelling.isNullOrBlank()) {
            if (ambiguous.isNotEmpty()) return Resolution(null, "存在多音字，请补充编码", ambiguous = ambiguous)
            return Resolution(points.joinToString(" ") { forms.getValue(it).single() }, "本地读音表")
        }
        val raw = normalizeRaw(spelling) ?: return Resolution(null, "编码不是有效拼音")
        // At most two different full readings per position are enough to prove ambiguity.
        var paths = mapOf(0 to setOf(""))
        for (point in points) {
            val next = mutableMapOf<Int, MutableSet<String>>()
            for ((position, prefixes) in paths) for (reading in forms.getValue(point)) {
                for (alias in aliases(reading)) {
                    if (!raw.startsWith(alias, position)) continue
                    val stop = position + alias.length
                    val end = if (stop < raw.length && raw[stop] == '\'') stop + 1 else stop
                    val results = next.getOrPut(end) { linkedSetOf() }
                    for (prefix in prefixes) if (results.size < 2) results += if (prefix.isEmpty()) reading else "$prefix $reading"
                }
            }
            if (next.isEmpty()) return Resolution(null, "编码与本地读音表不一致，请补充完整拼音")
            paths = next
        }
        val matches = paths[raw.length].orEmpty()
        return if (matches.size == 1) Resolution(matches.single(), "已确认拼写与本地读音表一致")
        else Resolution(null, if (matches.isEmpty()) "编码与本地读音表不一致，请补充完整拼音" else "该拼写仍对应多个读音，请补充完整拼音", ambiguous = ambiguous)
    }
    companion object {
        fun parse(text: String): HanReadingTable {
            require(text.length <= 2_000_000) { "读音表过大" }
            val rows = linkedMapOf<String, List<String>>()
            text.lineSequence().filter { it.isNotBlank() }.forEach { line ->
                require(line.length <= 512) { "读音表行过长" }
                val fields = line.split('\t'); require(fields.size == 2) { "读音表格式无效" }
                require(rows.put(fields[0], fields[1].split(',')) == null) { "读音表字符重复" }
            }
            return HanReadingTable(rows)
        }
        private fun normalizeReading(value: String): String? {
            val raw = Normalizer.normalize(value.trim().lowercase(Locale.ROOT).replace("u:", "v"), Normalizer.Form.NFD)
                .replace("u\u0308", "v").replace(Regex("\\p{M}+"), "").replace(Regex("[1-5]$"), "")
                .replace(Regex("^([jqxy])v"), "$1u").replace(Regex("^([nl])ue$"), "$1ve")
            return raw.takeIf { it.isNotEmpty() && it.all { char -> char in 'a'..'z' } }
        }
        private fun normalizeRaw(value: String): String? {
            if (value.length > 2048) return null
            val raw = value.trim().lowercase(Locale.ROOT).replace("u:", "v").replace('ü', 'v')
                .replace('’', '\'').replace(Regex("[\\s\\p{Zs}]+"), "'")
            return raw.takeIf { it.isNotEmpty() && it.first() != '\'' && it.last() != '\'' && "''" !in it && it.all { char -> char in 'a'..'z' || char == '\'' } }
        }
        private fun aliases(value: String): Set<String> = buildSet {
            add(value); add(value.first().toString())
            if (value.startsWith("zh") || value.startsWith("ch") || value.startsWith("sh")) add(value.take(2))
            if (value.length >= 2 && value[0] in "jqxy" && value[1] == 'u') add(value[0] + "v" + value.drop(2))
            if (value == "nve" || value == "lve") add(value.replace("ve", "ue"))
        }
    }
}

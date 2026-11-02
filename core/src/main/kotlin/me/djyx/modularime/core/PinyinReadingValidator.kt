package me.djyx.modularime.core

import java.text.Normalizer
import java.util.Locale

/**
 * Checks a complete Han candidate against the actual keystrokes, without trusting a decoder's
 * segmentation or first choice. Callers inject their licensed reading table; unknown Han fail closed.
 */
class PinyinReadingValidator(readings: Map<String, List<String>>) {
    private val forms: Map<Int, Set<String>> = readings.mapNotNull { (han, values) ->
        val points = han.codePoints().toArray()
        if (points.size != 1 || !isHan(points[0])) return@mapNotNull null
        val accepted = values.flatMap(::readingForms).toSet()
        if (accepted.isEmpty()) null else points[0] to accepted
    }.toMap()

    /** Full syllables and initials may mix, but neither fuzzy sounds nor arbitrary prefixes match. */
    fun matches(rawSpelling: String, candidate: String): Boolean {
        if (rawSpelling.length > 2048 || candidate.length > 512) return false
        val raw = normalizeRaw(rawSpelling) ?: return false
        val han = candidate.codePoints().toArray()
        if (han.isEmpty() || han.size > 256 || han.any { !isHan(it) }) return false
        return matchesNormalized(raw,han)
    }
    /** Repaired spellings are already normalized; do not recompile regexes/reparse Han
     * for every neighboring-key substitution of the same candidate. */
    private fun matchesNormalized(raw:String,han:IntArray):Boolean {
        var positions = setOf(0)
        for (character in han) {
            val options = forms[character] ?: return false
            val next = mutableSetOf<Int>()
            for (position in positions) {
                for (option in options) {
                    if (!raw.startsWith(option, position)) continue
                    val end = position + option.length
                    // A typed separator is consumed only between candidate syllables. No reading
                    // can cross it; unseparated text remains free to use a different segmentation.
                    next += if (end < raw.length && raw[end] == '\'') end + 1 else end
                }
            }
            if (next.isEmpty()) return false
            positions = next
        }
        return raw.length in positions
    }

    /** AI may repair one physical typing error, never invent a different phonetic phrase.
     * The exact matcher remains unchanged for local-candidate/correction evidence. Bounds
     * also keep this infrequent validation off the per-key decoding hot path. */
    fun matchesWithSingleKeyRepair(rawSpelling: String, candidate: String,cancelled:()->Boolean={false}): Boolean {
        if (cancelled()||rawSpelling.length > 2048 || candidate.length > 512) return false
        val raw = normalizeRaw(rawSpelling) ?: return false
        val han=candidate.codePoints().toArray()
        if(han.isEmpty()||han.size>256||han.any {!isHan(it)})return false
        if(matchesNormalized(raw,han))return true
        if (raw.length !in 4..48 || candidate.codePointCount(0, candidate.length) !in 2..16 ||
            raw.none { it in "aeiouv" }) return false
        val letters=raw.count {it!='\''}
        var longest=0
        for(point in han){val options=forms[point]?:return false;longest+=options.maxOf {it.length}}
        if(letters<han.size||letters>longest)return false
        for (index in raw.indices) {
            if(cancelled())return false
            val typed = raw[index]
            if (typed == '\'') continue
            for (nearby in typingNeighbors[typed].orEmpty()) {
                val repaired = raw.substring(0, index) + nearby + raw.substring(index + 1)
                if (matchesNormalized(repaired,han)) return true
            }
            if (index + 1 < raw.length && raw[index + 1] != '\'' && raw[index + 1] != typed) {
                val repaired = raw.substring(0, index) + raw[index + 1] + typed + raw.substring(index + 2)
                if (matchesNormalized(repaired,han)) return true
            }
        }
        return false
    }

    /** An unambiguous adopted repair can strengthen an aggregate physical-error class. */
    fun singleKeyRepairRule(rawSpelling:String,candidate:String):String? {
        if(rawSpelling.length>2048||candidate.length>512||matches(rawSpelling,candidate))return null
        val raw=normalizeRaw(rawSpelling)?:return null
        if(raw.length !in 4..48||candidate.codePointCount(0,candidate.length) !in 2..16||raw.none {it in "aeiouv"})return null
        val rules=linkedSetOf<String>()
        for(index in raw.indices){
            val typed=raw[index];if(typed=='\'')continue
            for(nearby in typingNeighbors[typed].orEmpty()){
                if(matches(raw.substring(0,index)+nearby+raw.substring(index+1),candidate))rules+="s$typed$nearby"
                if(rules.size>1)return null
            }
            if(index+1<raw.length&&raw[index+1]!='\''&&raw[index+1]!=typed&&
                matches(raw.substring(0,index)+raw[index+1]+typed+raw.substring(index+2),candidate))rules+="t$typed${raw[index+1]}"
            if(rules.size>1)return null
        }
        return rules.singleOrNull()
    }

    companion object {
        private val typingNeighbors: Map<Char, List<Char>> = run {
            val positions = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").flatMapIndexed { row, keys ->
                val inset = listOf(0.0, .5, 1.5)[row]
                keys.mapIndexed { col, key -> key to (inset + col to row.toDouble()) }
            }.toMap()
            positions.mapValues { (key, point) -> positions.filter { (other, target) ->
                other != key && kotlin.math.abs(point.first - target.first) <= 1.0 &&
                    kotlin.math.abs(point.second - target.second) <= 1.0
            }.keys.toList() }
        }
        fun fromChars(readings: Map<Char, List<String>>): PinyinReadingValidator =
            PinyinReadingValidator(readings.mapKeys { it.key.toString() })

        private fun isHan(point: Int): Boolean = Character.isIdeographic(point) &&
            Character.UnicodeScript.of(point) == Character.UnicodeScript.HAN

        private fun normalizeLetters(text: String): String {
            val lower=text.lowercase(Locale.ROOT).replace("u:", "v")
            if(lower.all {it.code<128})return lower
            val decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD)
            return decomposed.replace("u\u0308", "v").replace(marks, "")
        }
        private val marks=Regex("\\p{M}+")
        private val toneNumber=Regex("[1-5]$")
        private val umlautInitial=Regex("^([jqxy])v")
        private val umlautFinal=Regex("^([nl])ue$")
        private val apostropheWhitespace=Regex("[\\s\\p{Zs}]*'[\\s\\p{Zs}]*")
        private val syllableWhitespace=Regex("[\\s\\p{Zs}]+")

        private fun normalizeRaw(text: String): String? {
            val normalized = normalizeLetters(text.trim()).replace('’', '\'').replace('ʼ', '\'')
                .replace(apostropheWhitespace, "'")
                .replace(syllableWhitespace, "'")
            return normalized.takeIf {
                it.isNotEmpty() && it.first() != '\'' && it.last() != '\'' && "''" !in it &&
                    it.all { character -> character in 'a'..'z' || character == '\'' }
            }
        }

        private fun readingForms(reading: String): Set<String> {
            val normalized = normalizeLetters(reading.trim()).replace(toneNumber, "")
            if (normalized.isEmpty() || normalized.any { it !in 'a'..'z' }) return emptySet()
            val full = normalized.replace(umlautInitial, "$1u").replace(umlautFinal, "$1ve")
            val result = mutableSetOf(full, full.first().toString())
            if (full.startsWith("zh") || full.startsWith("ch") || full.startsWith("sh")) result += full.take(2)
            // The same explicit aliases are enabled in the production Rime schema.
            if (full.length >= 2 && full[0] in "jqxy" && full[1] == 'u') result += full[0] + "v" + full.drop(2)
            if (full == "nve" || full == "lve") result += full.replace("ve", "ue")
            return result
        }
    }
}

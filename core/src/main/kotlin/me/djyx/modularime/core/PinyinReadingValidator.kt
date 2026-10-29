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

    companion object {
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

        private fun normalizeRaw(text: String): String? {
            val normalized = normalizeLetters(text.trim()).replace('’', '\'').replace('ʼ', '\'')
                .replace(Regex("[\\s\\p{Zs}]*'[\\s\\p{Zs}]*"), "'")
                .replace(Regex("[\\s\\p{Zs}]+"), "'")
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

package me.djyx.modularime.core

import java.text.Normalizer
import java.util.Locale

/** Final-result checks only. These helpers keep no input history or model output. */
object AiSuggestionRules {
    private val englishPhrase = Regex("[A-Za-z]+(?:['’][A-Za-z]+)?(?:-[A-Za-z]+)*(?: [A-Za-z]+(?:['’][A-Za-z]+)?(?:-[A-Za-z]+)*){0,3}")
    private val spaces = Regex("[\\s\\p{Zs}]+")

    /** A predicted phrase is a standalone item, never an inline-completion suffix or a sentence. */
    fun phrase(text: String, language: String = "zh"): String? {
        if (text.any { Character.isISOControl(it) || it in "\u0085\u2028\u2029" }) return null
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val points = clean.codePoints().toArray()
        return if (language.lowercase(Locale.ROOT).startsWith("en")) {
            clean.takeIf { points.size <= 40 && englishPhrase.matches(it) }
        } else {
            clean.takeIf { points.size in 2..8 && points.all {
                Character.isIdeographic(it) && Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN
            } }
        }
    }

    /** Preserve order/spelling while suppressing equivalent local or already visible suggestions. */
    fun distinct(texts: Iterable<String>, existing: Iterable<String> = emptyList()): List<String> {
        val seen = existing.mapTo(mutableSetOf(), ::key)
        return texts.mapNotNull { text ->
            val clean = text.trim()
            clean.takeIf { it.isNotEmpty() && seen.add(key(it)) }
        }
    }

    /** A longer phrase must survive when the ghost contains only its first part. */
    fun coveredByGhost(phrase: String, ghostSuffix: String): Boolean {
        val item = key(phrase).trimStart(::leadingSeparator)
        val ghost = key(ghostSuffix).trimStart(::leadingSeparator)
        if (item.isEmpty() || !ghost.startsWith(item)) return false
        if (ghost.length == item.length) return true
        // English coverage ends at a word boundary, never halfway through a different word.
        return item.last() !in 'a'..'z' || (ghost[item.length] !in 'a'..'z' && ghost[item.length] !in "'-")
    }

    private fun leadingSeparator(character: Char): Boolean = character.isWhitespace() ||
        Character.getType(character) in setOf(
            Character.CONNECTOR_PUNCTUATION.toInt(), Character.DASH_PUNCTUATION.toInt(),
            Character.START_PUNCTUATION.toInt(), Character.END_PUNCTUATION.toInt(),
            Character.INITIAL_QUOTE_PUNCTUATION.toInt(), Character.FINAL_QUOTE_PUNCTUATION.toInt(),
            Character.OTHER_PUNCTUATION.toInt()
        )

    private fun key(text: String): String = spaces.replace(
        Normalizer.normalize(text, Normalizer.Form.NFKC).trim().lowercase(Locale.ROOT), " "
    ).replace('’', '\'')
}

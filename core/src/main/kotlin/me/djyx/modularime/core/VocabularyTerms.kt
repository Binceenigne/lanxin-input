package me.djyx.modularime.core

import java.text.Normalizer
import java.util.Locale

/** Comparison only: keep the user's original spelling/text in every stored entry. */
object VocabularyTerms {
    private val spaces = Regex("\\s+")
    fun key(word: String): String = Normalizer.normalize(word.trim(), Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(spaces, " ")
}

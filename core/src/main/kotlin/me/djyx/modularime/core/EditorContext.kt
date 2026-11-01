package me.djyx.modularime.core

import java.security.MessageDigest

/** A bounded, memory-only view of the insertion point. This is never an input history. */
data class EditorContext private constructor(
    val before: String,
    val after: String,
    val document: String,
    val caret: Int,
    private val completeDigest: String?
) {
    /** A later exact write readback may contain a more complete field than a
     * surrounding-text read; every piece of evidence we did capture must match. */
    fun matches(current: EditorContext): Boolean = before == current.before && after == current.after &&
        caret == current.caret && (completeDigest == null || completeDigest == current.completeDigest)

    /** Drop an already present right-hand suffix rather than inserting it twice. */
    fun insertion(text: String): String {
        if (text.isEmpty() || after.isEmpty()) return text
        val limit = minOf(text.length, after.length)
        for (size in limit downTo 1) {
            val first = text.length - size
            if (first > 0 && Character.isLowSurrogate(text[first])) continue
            if (size < after.length && Character.isLowSurrogate(after[size])) continue
            if (!text.regionMatches(first, after, 0, size)) continue
            // A coincidental final Latin letter is not a repeated word. Mid-word
            // joins still work when the entire proposed insertion already exists.
            if (first > 0 && latinWord(text[first - 1]) && latinWord(text[first])) continue
            return text.substring(0, first)
        }
        return text
    }

    companion object {
        const val BEFORE_POINTS = 2048
        const val AFTER_POINTS = 1024
        const val DOCUMENT_POINTS = 2048
        const val COMPLETE_FIELD_UNITS = 8192
        const val READ_HINT_UNITS = COMPLETE_FIELD_UNITS + 1

        /** Scan the entire supplied readback before removing preedit or clipping any
         * network context. Only a small proven-complete field supplies an overview. */
        fun capture(text: String, offset: Int, start: Int, end: Int, complete: Boolean,
                    composing: String = ""): EditorContext? {
            if (offset < 0 || offset.toLong() + text.length > Int.MAX_VALUE ||
                start !in 0..text.length || end != start || TextSafety.looksSecret(text)) return null
            if (start > 0 && start < text.length && Character.isHighSurrogate(text[start - 1]) &&
                Character.isLowSurrogate(text[start])) return null
            val preedit = composing.takeIf { it.isNotEmpty() && start >= it.length &&
                text.regionMatches(start - it.length, it, 0, it.length) }.orEmpty()
            val position = start - preedit.length
            val logical = if (preedit.isEmpty()) text else text.removeRange(position, start)
            val smallComplete = complete && offset == 0 && logical.length <= COMPLETE_FIELD_UNITS
            return EditorContext(
                TextSafety.tailCodePoints(logical.substring(0, position), BEFORE_POINTS),
                TextSafety.headCodePoints(logical.substring(position), AFTER_POINTS),
                if (smallComplete) overview(logical, position) else "",
                offset + position,
                if (smallComplete) digest(logical) else null
            )
        }

        private fun digest(text: String): String {
            val bytes = text.toByteArray(Charsets.UTF_8)
            return try { MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } }
            finally { bytes.fill(0) }
        }

        private fun overview(text: String, caret: Int): String {
            if (text.codePointCount(0, text.length) <= DOCUMENT_POINTS) return text
            // Keep the field's introduction and ending plus the material around the
            // caret. Merge overlaps, so excerpts remain in document order.
            val head = TextSafety.headCodePoints(text, 448).length
            val tail = text.length - TextSafety.tailCodePoints(text, 448).length
            val nearFirst = caret - TextSafety.tailCodePoints(text.substring(0, caret), 480).length
            val nearLast = caret + TextSafety.headCodePoints(text.substring(caret), 480).length
            val ranges = listOf(0 to head, nearFirst to nearLast, tail to text.length).sortedBy { it.first }
            val merged = mutableListOf<Pair<Int, Int>>()
            for (range in ranges) {
                val previous = merged.lastOrNull()
                if (previous != null && range.first <= previous.second) merged[merged.lastIndex] = previous.first to maxOf(previous.second, range.second)
                else merged += range
            }
            return merged.joinToString("\n…\n") { text.substring(it.first, it.second) }
        }

        private fun latinWord(c: Char) = c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in "'_’"
    }
}

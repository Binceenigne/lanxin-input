package me.djyx.modularime.core

/** The source of a real host commit, never a focus event, preview, or model callback. */
enum class CommitOrigin(val allowsPrediction: Boolean) {
    KEYBOARD(true),
    INK(true),
    LOCAL_ASSOCIATION(true),
    AI_PHRASE(true),
    AI_SPELL(true),
    AI_GHOST(false),
    TOOL(false)
}

/** Ephemeral eligibility tied to a permitted user commit and its exact resulting context. */
class PredictionEligibility {
    private data class Commit(val origin: CommitOrigin, val context: String)
    private var commit: Commit? = null

    fun onCommit(origin: CommitOrigin, context: String, allowed: Boolean) {
        commit = if (allowed && origin.allowsPrediction && context.isNotBlank()) Commit(origin, context) else null
    }

    /** Call on editor/focus/session reset, even if the next editor has identical text. */
    fun clear() { commit = null }

    fun matches(context: String): Boolean = commit?.let {
        it.origin.allowsPrediction && it.context == context
    } ?: false
}

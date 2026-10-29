package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class PredictionEligibilityTest {
    @Test fun onlyTheFirstFiveCommitOriginsAllowPrediction() {
        assertEquals(setOf(CommitOrigin.KEYBOARD, CommitOrigin.INK, CommitOrigin.LOCAL_ASSOCIATION,
            CommitOrigin.AI_PHRASE, CommitOrigin.AI_SPELL), CommitOrigin.entries.filter { it.allowsPrediction }.toSet())
    }

    @Test fun focusOrGhostPreviewWithoutACommitNeverGrantsEligibility() {
        val eligibility = PredictionEligibility()
        assertFalse(eligibility.matches("已经存在的文字"))
        assertFalse(eligibility.matches("已经存在的文字和预览"))
        eligibility.onCommit(CommitOrigin.KEYBOARD, "你好", true)
        assertTrue(eligibility.matches("你好"))
        assertFalse(eligibility.matches("你好，明天见")) // A preview did not commit that context.
        eligibility.clear() // Focus/session reset also removes identical-text eligibility.
        assertFalse(eligibility.matches("你好"))
    }

    @Test fun acceptingAGhostOrUsingAToolClearsPriorEligibility() {
        val eligibility = PredictionEligibility()
        for (origin in listOf(CommitOrigin.AI_GHOST, CommitOrigin.TOOL)) {
            eligibility.onCommit(CommitOrigin.KEYBOARD, "你好", true)
            eligibility.onCommit(origin, "你好世界", true)
            assertFalse(origin.name, eligibility.matches("你好"))
            assertFalse(origin.name, eligibility.matches("你好世界"))
        }
    }

    @Test fun acceptedOrdinaryAndPhraseSuggestionsCanChainAtTheirNewContexts() {
        val eligibility = PredictionEligibility()
        var context = ""
        for (origin in listOf(CommitOrigin.KEYBOARD, CommitOrigin.INK, CommitOrigin.LOCAL_ASSOCIATION,
            CommitOrigin.AI_PHRASE, CommitOrigin.AI_SPELL)) {
            val previous = context
            context += "字"
            eligibility.onCommit(origin, context, true)
            assertTrue(origin.name, eligibility.matches(context))
            assertFalse(origin.name, eligibility.matches(previous))
        }
    }

    @Test fun disallowedCommitsEmptyContextAndExplicitResetFailClosed() {
        val eligibility = PredictionEligibility()
        eligibility.onCommit(CommitOrigin.KEYBOARD, "你好", true)
        eligibility.onCommit(CommitOrigin.AI_PHRASE, "你好世界", false)
        assertFalse(eligibility.matches("你好世界"))
        assertFalse(eligibility.matches("你好"))
        for (context in listOf("", "  ", "\n")) {
            eligibility.onCommit(CommitOrigin.KEYBOARD, context, true)
            assertFalse(eligibility.matches(context))
        }
        eligibility.onCommit(CommitOrigin.KEYBOARD, "你好", true)
        eligibility.clear()
        assertFalse(eligibility.matches("你好"))
    }

    @Test fun contextChangesNeverMatchTheCommittedContextByPrefixOrNormalization() {
        val eligibility = PredictionEligibility()
        eligibility.onCommit(CommitOrigin.KEYBOARD, "hello", true)
        for (context in listOf("hell", "hello ", "hello there", "HELLO", "ｈｅｌｌｏ")) {
            assertFalse(context, eligibility.matches(context))
        }
        assertTrue(eligibility.matches("hello"))
    }
}

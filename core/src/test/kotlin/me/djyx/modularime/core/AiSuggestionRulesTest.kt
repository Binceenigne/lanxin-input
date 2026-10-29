package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class AiSuggestionRulesTest {
    @Test fun chinesePhrasesAreTwoToEightHanWithoutSentenceOrExplanationWrappers() {
        assertEquals("联调", AiSuggestionRules.phrase(" 联调 "))
        assertEquals("前后端联调", AiSuggestionRules.phrase("前后端联调"))
        assertEquals("一二三四五六七八", AiSuggestionRules.phrase("一二三四五六七八"))
        for (text in listOf("", "好", "一二三四五六七八九", "联调。", "“联调”", "短语：联调", "联调\n测试", "联调\t", "联调\u2028测试", "AI联调", "123")) {
            assertNull(text, AiSuggestionRules.phrase(text))
        }
        // A supplementary Han is one character, not two UTF-16 units.
        assertEquals("𠮷祥", AiSuggestionRules.phrase("𠮷祥"))
    }

    @Test fun englishPhrasesAllowFewWordsButRejectSentencesAndFormatting() {
        for (text in listOf("thanks", "thank you", "thank you very much", "don't worry", "follow-up work")) {
            assertEquals(text, AiSuggestionRules.phrase(text, "en-US"))
        }
        for (text in listOf("thank you very much indeed", "hello.", "1. thank you", "thank  you", "thank\nyou", "a".repeat(41), "谢谢")) {
            assertNull(text, AiSuggestionRules.phrase(text, "en"))
        }
    }

    @Test fun duplicateSuppressionUsesOneNormalizedKeyAndPreservesFirstOriginalText() {
        assertEquals(listOf("金渐层"), AiSuggestionRules.distinct(
            listOf(" 金渐层 ", "金渐层", "ＦＲＯＮＴ　ＥＮＤ", "front end", "", "谢谢"),
            listOf("谢谢", "ｆｒｏｎｔ ｅｎｄ")
        ))
        assertEquals(listOf("金渐层", "front end"), AiSuggestionRules.distinct(listOf(" 金渐层 ", "金渐层", "front end", "FRONT  END")))
        assertEquals(listOf("Don't worry"), AiSuggestionRules.distinct(listOf("Don't worry", "don’t worry")))
        assertEquals(listOf("ab c", "a bc"), AiSuggestionRules.distinct(listOf("ab c", "a bc")))
    }

    @Test fun ghostCoverageRequiresTheWholePhraseAtItsBeginning() {
        assertTrue(AiSuggestionRules.coveredByGhost("喝点热水", " ，喝点热水吧"))
        assertTrue(AiSuggestionRules.coveredByGhost("前后端联调", "前后端联调"))
        assertTrue(AiSuggestionRules.coveredByGhost("thank you", "，ＴＨＡＮＫ　ＹＯＵ very much"))
        assertFalse(AiSuggestionRules.coveredByGhost("喝点热水吧", "喝点热水"))
        assertFalse(AiSuggestionRules.coveredByGhost("热水", "喝点热水"))
        assertFalse(AiSuggestionRules.coveredByGhost("thank", "thankful"))
        assertFalse(AiSuggestionRules.coveredByGhost("thank you", "thank your team"))
        assertFalse(AiSuggestionRules.coveredByGhost("", "hello"))
        assertFalse(AiSuggestionRules.coveredByGhost("hello", ""))
    }
}

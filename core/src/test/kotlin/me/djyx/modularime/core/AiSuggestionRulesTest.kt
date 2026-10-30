package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class AiSuggestionRulesTest {
    @Test fun completionKeepsAppendableEnglishSpacingAndRejectsRawLineControls() {
        assertEquals(" there", AiSuggestionRules.completion(" there", 20, "hello"))
        assertEquals("lo", AiSuggestionRules.completion("lo", 20, "hel"))
        assertEquals("，一起去散步吧。", AiSuggestionRules.completion("，一起去散步吧。", 20, "今天天气不错"))
        for (separator in listOf('\n', '\r', '\u000b', '\u000c', '\u0085', '\u2028', '\u2029', '\u0000', '\u001e')) {
            assertNull("U+${separator.code.toString(16)}", AiSuggestionRules.completion("后缀${separator}下一行", 30))
        }
        assertNull(AiSuggestionRules.completion("a    b", 30))
        assertNull(AiSuggestionRules.completion("    there", 30))
        assertNull(AiSuggestionRules.completion(" there", 5))
        assertNull(AiSuggestionRules.completion("\uD800", 30))
    }

    @Test fun completionRefusesEchoedSourceRatherThanGuessingAnAnswerToKeep() {
        val source = "这个表达是什么意思"
        assertNull(AiSuggestionRules.completion(source + "：这是一个常见说法。", 100, source))
        assertNull(AiSuggestionRules.completion("  " + source, 100, source))
        assertEquals("，你能举个例子吗？", AiSuggestionRules.completion("，你能举个例子吗？", 100, source))
        // Short repeated syllables can be legitimate; this guard is not a semantic classifier.
        assertEquals("好好学习", AiSuggestionRules.completion("好好学习", 100, "好"))
    }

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

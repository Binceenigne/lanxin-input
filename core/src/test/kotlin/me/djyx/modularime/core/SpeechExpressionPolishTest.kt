package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class SpeechExpressionPolishTest {
    @Test fun twoFinalSentencesCanReceiveDifferentKnownExpressionsWithoutChangingAnyWords(){
        val source="今天真开心。谢谢你！\n明天继续。"
        assertEquals("今天真开心。😊谢谢你！🙏\n明天继续。",SpeechExpressionPolish.decorate(source,"今天真开心。😊谢谢你！🙏\n明天继续。","emoji"))
        assertEquals(source,SpeechExpressionPolish.decorate(source,source,"emoji"))
    }
    @Test fun originalWordsPunctuationAndNewlinesCannotBeRewritten(){
        val source="今天真开心。\n谢谢你！"
        for(output in listOf("今天非常开心。\n谢谢你！😊","今天真开心！\n谢谢你！😊","今天真开心。谢谢你！😊","建议：$source😊"))
            assertNull(output,SpeechExpressionPolish.decorate(source,output,"emoji"))
    }
    @Test fun modelCannotInsertWordsUnknownSymbolsOrMoreThanOneGroupPerSentence(){
        assertNull(SpeechExpressionPolish.decorate("今天开心。","今天真的开心。😊","emoji"))
        assertNull(SpeechExpressionPolish.decorate("今天开心。","今天开心。😊😄","emoji"))
        assertNull(SpeechExpressionPolish.decorate("今天开心。","今天开心。[高兴]","emoji"))
        assertNull(SpeechExpressionPolish.decorate("今天开心。","今天😊开心。","emoji"))
        assertNull(SpeechExpressionPolish.decorate("看 example.com。","看 example.😊com。","emoji"))
        assertNull(SpeechExpressionPolish.decorate("值为3.14。","值为3.😊14。","emoji"))
        assertNull(SpeechExpressionPolish.decorate("Ask Dr. Smith.","Ask Dr.😊 Smith.","emoji"))
    }
    @Test fun selectedStyleAndExistingExpressionsStayExclusive(){
        assertEquals("开心。 (＾▽＾)",SpeechExpressionPolish.decorate("开心。","开心。 (＾▽＾)","kaomoji"))
        assertNull(SpeechExpressionPolish.decorate("开心。","开心。😊","kaomoji"))
        assertNull(SpeechExpressionPolish.decorate("开心😊","开心😊😄","emoji"))
    }
    @Test fun paragraphBoundariesAndOriginalTrailingWhitespaceArePreserved(){
        assertEquals("今天开心\n😊明天继续\n",SpeechExpressionPolish.decorate("今天开心\n明天继续\n","今天开心\n😊明天继续","emoji"))
        assertEquals("谢谢！🙏  ",SpeechExpressionPolish.decorate("谢谢！  ","谢谢！🙏","emoji"))
    }
    @Test fun boundedLongTextStartsAfterARealBoundaryAndDoesNotClipAnUnbrokenSentence(){
        val text="很早的原文。".repeat(100)+"开心。谢谢！"
        val bounded=SpeechExpressionPolish.boundedSource(text,32)
        assertTrue(text.endsWith(bounded));assertTrue(bounded.endsWith("开心。谢谢！"));assertTrue(bounded.codePointCount(0,bounded.length)<=32)
        assertEquals("",SpeechExpressionPolish.boundedSource("字".repeat(100),20))
    }
}

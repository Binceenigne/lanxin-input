package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class VocabularyTermsTest {
    @Test fun comparisonNormalizesWidthCaseAndWhitespaceWithoutChangingChineseWords() {
        assertEquals(VocabularyTerms.key("Open API"),VocabularyTerms.key("  Ｏｐｅｎ\t API  "))
        assertEquals("前后端联调",VocabularyTerms.key(" 前后端联调 "))
        assertNotEquals(VocabularyTerms.key("金渐层"),VocabularyTerms.key("金间层"))
    }
}

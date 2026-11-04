package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class VocabularyDomainSupportTest {
    @Test fun aggregateDomainEvidenceQualifiesWithoutExpandingEveryRareWord(){
        assertTrue(VocabularyDomainSupport.assess(listOf("前后端联调" to 3L,"接口契约" to 3L,"联调观测" to 2L)).eligible)
        assertFalse(VocabularyDomainSupport.assess(listOf("独立词" to 100L)).eligible)
        assertFalse(VocabularyDomainSupport.assess(listOf("前后端联调" to 1L,"接口契约" to 1L,"联调观测" to 1L)).eligible)
        assertTrue(VocabularyDomainSupport.assess((1..8).map {"领域术语$it" to 1L}).eligible)
    }
    @Test fun unusedImportedWordsAndDuplicateSpellingsCannotInflateDomainTotals(){
        val support=VocabularyDomainSupport.assess(listOf("OpenAPI" to 3L,"openapi" to 3L,"接口契约" to 2L,"未使用" to 0L))
        assertEquals(2,support.words);assertEquals(5L,support.uses);assertFalse(support.eligible)
        assertEquals(Long.MAX_VALUE,VocabularyDomainSupport.assess(listOf("甲" to Long.MAX_VALUE,"乙" to 9L)).uses)
    }
}

package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class CandidateOrganizationTest {
    @Test fun chineseEnglishBudgetRequiresAnActualWholeDictionaryWord(){
        val english=EnglishEngine(listOf("hello","help","ship","shirt"))
        assertNull(english.exact("hel"));assertNull(english.exact("helo"));assertNull(english.exact("shi"))
        assertEquals("hello",english.exact("hello"));assertEquals("Hello",english.exact("Hello"))
        assertTrue("The dedicated English mode still offers prefixes",english.suggest("shi").contains("ship"))
    }
    @Test fun unrelatedHeatPreservesNativeCoverageGroupsAndAddresses(){
        val whole=Candidate("你好",index=0,consumedRaw=5,nativeAbsolute=true)
        val prefix=Candidate("你",index=2,consumedRaw=2,nativeAbsolute=true)
        val repair=Candidate("你要",index=15,consumedRaw=5,nativeAbsolute=true,
            corrections=listOf(SpellingCorrection(CorrectionKind.REPLACE,2,3,"y","nihao")))
        val items=listOf(whole,prefix,repair)
        assertEquals(items,CandidateWeights.rankLocal(items,mapOf("无关词" to 50.0),rawLength=5))
        assertEquals(items,CandidateWeights.rankLocal(items,mapOf(prefix.text to 50.0),rawLength=5))
    }
    @Test fun wholeLearnedHomophonesStillRiseWithoutFlatteningTheRest(){
        val first=Candidate("西安",index=0,consumedRaw=5)
        val prefix=Candidate("西",index=3,consumedRaw=2)
        val own=Candidate("锡安",index=12,consumedRaw=5)
        val rest=Candidate("洗",index=4,consumedRaw=2)
        val ranked=CandidateWeights.rankLocal(listOf(first,prefix,own,rest),mapOf(own.text to 8.0),rawLength=5)
        assertSame(own,ranked.first());assertEquals(listOf(first,prefix,rest),ranked.drop(1))
    }
    @Test fun exactSpellingRepairCanBeChosenWithoutMakingGeneralHeatATypoRule(){
        val literal=Candidate("你哈",index=0,consumedRaw=4)
        val repair=Candidate("你好",index=7,consumedRaw=4,
            corrections=listOf(SpellingCorrection(CorrectionKind.MISSING,4,4,"o","niha")))
        val base=CandidateWeights.rankLocal(listOf(literal,repair),mapOf(repair.text to 80.0),rawLength=4)
        assertSame(literal,base.first())
        assertSame(repair,CandidateWeights.rankSpellingChoices(base,mapOf(repair.text to 3.0),4).first())
    }
}

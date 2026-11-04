package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class CandidateRecallTest {
    @Test fun wholeNativeLiteralKeepsItsAddressWhilePartialChoicesRemainSelectable(){
        val partial=Candidate("额","e",4,nativeAbsolute=true,consumedRaw=1)
        val whole=Candidate("额","custom",17,nativeAbsolute=true,consumedRaw=2)
        val recalled=Candidate("额","个人词库",-1000,CandidateSource.MEMORY,exactMatch=true)
        val items=CandidateWeights.mergeRecall(listOf(partial,recalled,whole),2)
        assertEquals(listOf(partial,whole),items)
        assertSame(partial,items[0]);assertSame(whole,items[1])
        val stamp=SessionStamp(1,2)
        val snapshot=CandidateSnapshot(3,stamp,InputMode.ZH26,"ee",items,true)
        assertSame(partial,snapshot.select("candidate:3:4",stamp,InputMode.ZH26,"ee"))
        assertSame(whole,snapshot.select("candidate:3:17",stamp,InputMode.ZH26,"ee"))
    }

    @Test fun exactRecallRetainsItsWholeCommitIdentityBesideANativePrefixOrRepair(){
        val literal=Candidate("写一段",index=0,consumedRaw=9)
        val repair=Candidate("写一点",index=8,nativeAbsolute=true,consumedRaw=9,
            corrections=CorrectionMetadata.decode("2|9|1|6,7,s,i","xieyiduan").edits)
        assertTrue(repair.corrections.isNotEmpty())
        val exact=Candidate("写一点","外部词库：自定义",-2,CandidateSource.MEMORY,exactMatch=true)
        val remembered=Candidate("写一点","记忆",-1,CandidateSource.MEMORY,exactMatch=false)
        val merged=CandidateWeights.mergeRecall(listOf(literal,remembered,exact,repair),9)
        assertEquals(listOf(literal,exact,repair),merged)
        val ranked=CandidateWeights.rankLocal(merged,mapOf(exact.text to 9.0),rawLength=9)
        assertSame(exact,ranked.first())
        val stamp=SessionStamp(1,2)
        val snapshot=CandidateSnapshot(3,stamp,InputMode.ZH26,"xieyiduan",ranked)
        assertSame(exact,snapshot.select("candidate:3:-2",stamp,InputMode.ZH26,"xieyiduan"))
        assertSame(repair,snapshot.select("candidate:3:8",stamp,InputMode.ZH26,"xieyiduan"))

        for(consumed in listOf(1,-1)){
            val prefix=Candidate("额","e",4,nativeAbsolute=true,consumedRaw=consumed)
            val custom=exact.copy(text="额",index=-1000)
            val choices=CandidateWeights.mergeRecall(listOf(prefix,custom),2)
            assertEquals(listOf(prefix,custom),choices)
            assertSame(custom,CandidateWeights.rankLocal(choices,mapOf(custom.text to 9.0),rawLength=2).first())
        }
    }

    @Test fun exactImportedCodeWinsAuxiliaryDeduplicationRegardlessOfOrder(){
        val repaired=Candidate("会议专词","记忆",-1,CandidateSource.MEMORY,exactMatch=false)
        val exact=Candidate("会议专词","外部词库：自定义",-2,CandidateSource.MEMORY,exactMatch=true)
        for(items in listOf(listOf(repaired,exact),listOf(exact,repaired),listOf(exact,exact,repaired))){
            val merged=CandidateWeights.mergeRecall(items,5)
            assertEquals(listOf(exact),merged);assertSame(exact,merged.single())
            assertEquals(merged,CandidateWeights.mergeRecall(merged,5))
        }
    }

    @Test fun unknownOrRepairedRecallCannotPretendToCompleteANativePrefix(){
        val prefix=Candidate("额",index=4,consumedRaw=1)
        for(exact in listOf<Boolean?>(false,null)){
            val remembered=Candidate("额","记忆",-1,CandidateSource.MEMORY,exactMatch=exact)
            assertEquals(listOf(prefix),CandidateWeights.mergeRecall(listOf(prefix,remembered),2))
            val standalone=CandidateWeights.mergeRecall(listOf(remembered),2).single()
            assertSame(remembered,standalone);assertEquals(exact,standalone.exactMatch)
        }
    }
}

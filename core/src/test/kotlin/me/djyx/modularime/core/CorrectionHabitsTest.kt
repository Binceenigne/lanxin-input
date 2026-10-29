package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class CorrectionHabitsTest {
    private fun frame(raw:String,preedit:String,reading:String,word:String)=EngineFrame(raw=raw,preedit=preedit,candidates=listOf(Candidate(word,reading)),selectionEnd=preedit.length,caret=preedit.length)
    @Test fun acceptedNeighborAndSwapAreRepresentedWithoutWords(){
        val neighbor=frame("shebgqi","shebg'qi","sheng qi","生气")
        assertEquals(listOf("sbn"),CorrectionEvidence.intent(neighbor,neighbor.candidates.first())!!.rules)
        val swap=frame("znemele","zne'me'le","zen me le","怎么了")
        assertEquals(listOf("tne"),CorrectionEvidence.intent(swap,swap.candidates.first())!!.rules)
        val habits=CorrectionHabits();habits.record(listOf("sbn","tne"),true)
        assertFalse(habits.serialize().contains("shebg"));assertFalse(habits.serialize().contains("生气"))
        assertEquals(habits.nativeWeights(true),CorrectionHabits(habits.serialize()).nativeWeights(true))
    }
    @Test fun exactShorthandUmlautUnchosenAndForeignCandidatesDoNotTeachMistakes(){
        for((raw,display,reading,word) in listOf(listOf("shengqi","sheng'qi","sheng qi","生气"),listOf("nhao","n'hao","ni hao","你好"),listOf("nv","nü","nv","女"))){
            val value=frame(raw,display,reading,word);assertNull(CorrectionEvidence.intent(value,value.candidates.first()))
        }
        val value=frame("shebgqi","shebg'qi","sheng qi","生气")
        assertNull(CorrectionEvidence.intent(value,value.candidates.first().copy(source=CandidateSource.MEMORY)))
        val habits=CorrectionHabits();assertFalse(habits.record(listOf("sbn"),false));assertEquals("",habits.nativeWeights(false))
    }
    @Test fun heatDecaysFrequencyIncreasesAndNativeBoostIsBounded(){
        var time=0L;val habits=CorrectionHabits(now={time});habits.record(listOf("sbn"),true);val first=habits.boost("sbn")
        habits.record(listOf("sbn"),true);assertTrue(habits.boost("sbn")>first)
        val hot=habits.boost("sbn");time+=6*60*60*1000L;assertTrue(habits.boost("sbn")<hot)
        repeat(10000){habits.record(listOf("sbn"),true)};assertEquals(2.0,habits.boost("sbn"),0.0)
        assertEquals(0.0,habits.boost("sbn",false),0.0)
    }
    @Test fun stableCorrectionsPromoteButWaitingAfterABurstDoesNot(){
        var time=0L;val day=86_400_000L;val habits=CorrectionHabits(now={time})
        repeat(15){time=it*day;habits.record(listOf("sbn"),true)}
        assertTrue(habits.permanent("sbn"));val stable=habits.boost("sbn");time+=300*day
        assertEquals(stable,habits.boost("sbn"),1e-6)
        habits.record(listOf("tne"),true);time+=100*day;assertFalse(habits.permanent("tne"))
    }
    @Test fun partialChoiceLearnsOnlyAtMatchingFinalCommitAndResetsOnCancelOrNewSession(){
        val original=frame("shebgqi","shebg'qi","sheng","生")
        val intent=CorrectionEvidence.intent(original,original.candidates.first())!!
        val partial=EngineFrame(raw="shebgqi",preedit="生qi",selectionStart=1,selectionEnd=3,caret=3)
        val tracker=CorrectionEvidence.Session()
        assertTrue(tracker.advance(1,intent,partial).isEmpty())
        assertEquals(listOf("sbn"),tracker.advance(1,null,EngineFrame(commit="生气")))
        tracker.advance(1,intent,partial);assertTrue(tracker.advance(1,null,EngineFrame()).isEmpty())
        assertTrue(tracker.advance(1,null,EngineFrame(commit="生气")).isEmpty())
        tracker.advance(1,intent,partial);assertTrue(tracker.advance(2,null,EngineFrame(commit="生气")).isEmpty())
    }
}

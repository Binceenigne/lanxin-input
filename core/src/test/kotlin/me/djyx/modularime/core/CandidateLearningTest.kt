package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class CandidateLearningTest {
    private val readings=PinyinReadingValidator(mapOf("喝" to listOf("he1"),"点" to listOf("dian3"),"热" to listOf("re4"),"水" to listOf("shui3"),
        "生" to listOf("sheng1"),"气" to listOf("qi4"),"怎" to listOf("zen3"),"么" to listOf("me5"),"了" to listOf("le5")))
    private fun adopt(history:AiWordHistory,word:String,kind:AiWordHistory.Kind=AiWordHistory.Kind.SPELL){
        val exposure=history.exposure(kind);assertTrue(history.shown(exposure,true));assertTrue(history.accept(exposure,word,true,true))
    }
    @Test fun emojiWeightsReorderCachedRealAliasesBeforeTheirTopNLimit(){
        val icons=EmojiLexicon(listOf("😊\tsmile|xiaolian","😁\tsmile|xiaolian","😂\tlaugh"))
        assertEquals(listOf("😊"),icons.search("smile",1))
        val history=AiWordHistory(now={0});assertTrue(history.learn("😁",true,true))
        for(query in listOf("smile","xiaolian"))assertEquals(listOf("😁"),icons.search(query,1,history.weights(true)))
        assertEquals(listOf("😂"),icons.search("laugh",1,history.weights(true)))
        assertEquals(listOf("😊"),icons.search("smile",1,history.weights(false)))
    }
    @Test fun aiEmojiAcceptancePersistsWithoutTreatingItAsAFailedWord(){
        val history=AiWordHistory(now={0});adopt(history,"🎉",AiWordHistory.Kind.INLINE)
        assertTrue(history.contains("🎉"));assertEquals(AiWordHistory.Counter(1,1),history.counter(AiWordHistory.Kind.INLINE))
        val restored=AiWordHistory(history.serializedWords(),now={0})
        assertTrue(restored.weights(true).getValue("🎉")>0)
        assertTrue(history.learn("1️⃣",true,true))
    }
    @Test fun ordinaryAssociationLearningNeedsAConfirmedHostButNotPriorAiAdoption(){
        val history=AiWordHistory(now={0})
        assertFalse(history.learnAssociation("今天去","散步",false,true));assertEquals("",history.serializedWords())
        assertTrue(history.learnAssociation("今天去","散步",true,true))
        assertFalse(history.serializedWords().contains("今天去"));assertTrue(history.contains("散步"))
        assertEquals(AiWordHistory.Counter(),history.counter(AiWordHistory.Kind.INLINE))
        val dictionary=AssociationLexicon(sequenceOf("去\t工作\t上课\t散步"))
        assertEquals(listOf("散步"),dictionary.suggest("今天去",1,history.weights(true)))
        assertTrue(dictionary.suggest("毫无相关",1,history.weights(true)).isEmpty())
    }
    @Test fun learnedNativeDuplicatesMoveForwardWithoutChangingProtectedLocalSlotsOrNativeIndices(){
        val history=AiWordHistory(now={0});adopt(history,"喝点热水。")
        assertEquals(listOf("喝点热水"),history.pinyin("hedianreshui",readings,true))
        val words=listOf(Candidate("核电热水",index=0),Candidate("喝点",index=1),Candidate("其他",index=2),Candidate("喝点热水",index=8,nativeAbsolute=true))
        val ranked=CandidateWeights.rank(words,history.weights(true),2)
        assertEquals(words.take(2),ranked.take(2));assertEquals(words.last(),ranked[2]);assertEquals(8,ranked[2].index);assertTrue(ranked[2].nativeAbsolute)
        val anotherReading=words.last().copy(index=12,comment="another real reading")
        val duplicateReadings=CandidateWeights.rank(words+anotherReading,history.weights(true),2)
        assertEquals(listOf(words.last(),anotherReading),duplicateReadings.subList(2,4))
        assertEquals(words+anotherReading,CandidateWeights.rank(words+anotherReading,emptyMap(),2))
        val before=history.weights(true).getValue("喝点热水");assertTrue(history.reuse("喝点热水",true))
        assertTrue(history.weights(true).getValue("喝点热水")>before);assertEquals(1,history.counter(AiWordHistory.Kind.SPELL).accepted)
    }
    @Test fun correctedAdoptedWordsCanBeRecalledForTheirPhysicalTypos(){
        val history=AiWordHistory(now={0});adopt(history,"生气");adopt(history,"怎么了")
        assertEquals(listOf("生气"),history.pinyin("shebgqi",readings,true))
        assertEquals(listOf("怎么了"),history.pinyin("zne'me'le",readings,true))
        assertEquals("sbn",readings.singleKeyRepairRule("shebgqi","生气"))
        assertEquals("tne",readings.singleKeyRepairRule("zne'me'le","怎么了"))
        assertNull(readings.singleKeyRepairRule("shengqi","生气"));assertNull(readings.singleKeyRepairRule("sq","生气"))
        assertTrue(history.pinyin("unrelated",readings,true).isEmpty())
    }
    @Test fun oldPunctuationMemoryRemainsRoundTripCompatibleAndContributesLexemeWeights(){
        val serialized="5\t1.0\t0\t喝点热水。"
        val history=AiWordHistory(serialized,now={0})
        assertEquals(serialized,history.serializedWords());assertEquals(listOf("喝点热水"),history.pinyin("hedianreshui",readings,true))
        assertEquals(history.weights(true).getValue("喝点热水。"),history.weights(true).getValue("喝点热水"),0.0)
    }
    @Test fun allNewChoiceTypesRespectLearningOffAndFailedWrites(){
        val history=AiWordHistory(now={0});assertFalse(history.learn("😁",false,true));assertFalse(history.learn("😁",true,false))
        assertFalse(history.learnAssociation("去","散步",true,false));assertEquals("",history.serializedWords())
        history.learn("😁",true,true);val before=history.serializedWords()
        assertTrue(history.weights(false).isEmpty());assertFalse(history.reuse("😁",false));assertEquals(before,history.serializedWords())
    }
    @Test fun emojiAndAssociationWeightsUseTheExistingDecayAndPermanentHabitAlgorithm(){
        var clock=0L;val history=AiWordHistory(now={clock})
        for(day in 0..14 step 2){clock=day*86_400_000L;history.learn("😁",true,true);history.learnAssociation("去","散步",true,true)}
        val stored=history.serializedWords();clock=365L*86_400_000
        val usage=PaletteUsage(stored,now={clock})
        assertTrue(usage.isPermanent("😁"));assertTrue(usage.isPermanent("散步"))
        assertTrue(history.weights(true).getValue("😁")>=2.0)
    }
    @Test fun mergedWeightsAreNotDoubleCountedAndStableTiesNeverInjectUnrelatedWords(){
        val weights=CandidateWeights.merge(mapOf("😁" to 4.0,"not-a-match" to 100.0),mapOf("😁" to 3.0,"invalid" to Double.NaN))
        assertEquals(4.0,weights.getValue("😁"),0.0)
        val matches=listOf(Candidate("原始",index=0),Candidate("😊",index=-1,source=CandidateSource.EMOJI),Candidate("😁",index=-2,source=CandidateSource.EMOJI))
        assertEquals(listOf(matches[0],matches[2],matches[1]),CandidateWeights.rank(matches,weights,1))
        assertEquals(matches,CandidateWeights.rank(matches,emptyMap(),1));assertFalse(CandidateWeights.rank(matches,weights,1).any {it.text=="not-a-match"})
    }
}

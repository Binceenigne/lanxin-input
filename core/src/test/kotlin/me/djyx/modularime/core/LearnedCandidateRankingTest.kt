package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class LearnedCandidateRankingTest {
    @Test fun spellingSpecificConfirmationCanPromoteARepairWithoutChangingItsActualMeaningOrAddress(){
        val literal=Candidate("你哈","ni'ha",0,consumedRaw=4)
        val repair=Candidate("你好","ni'hao",17,nativeAbsolute=true,consumedRaw=4,
            corrections=listOf(SpellingCorrection(CorrectionKind.MISSING,4,4,"o","niha")))
        val guarded=CandidateWeights.rankLocal(listOf(literal,repair),mapOf("你好" to 100.0),rawLength=4)
        assertSame(literal,guarded.first())
        val scoped=CandidateWeights.rankSpellingChoices(guarded,mapOf("你好" to 3.0),4)
        assertSame(repair,scoped.first());assertEquals(17,scoped.first().index)
        assertTrue(scoped.first().corrections.isNotEmpty());assertTrue(scoped.first().nativeAbsolute)
        assertEquals(guarded,CandidateWeights.rankSpellingChoices(guarded,emptyMap(),4))
        assertEquals(guarded,CandidateWeights.rankSpellingChoices(guarded,mapOf("你好" to 1.0),4))
    }
    @Test fun scopedChoicesNeverInventCandidatesOrPromotePartialLegacyNativeMatches(){
        val full=Candidate("呃呃",index=0,consumedRaw=2)
        val partial=Candidate("额",index=9,consumedRaw=1)
        val unknown=Candidate("额",index=10)
        val recalled=Candidate("额",source=CandidateSource.MEMORY,exactMatch=true)
        val choices=listOf(full,partial,unknown)
        assertEquals(choices,CandidateWeights.rankSpellingChoices(choices,mapOf("额" to 100.0,"不存在" to 200.0),2))
        assertEquals(choices,CandidateWeights.rankSpellingChoices(choices,mapOf("呃呃" to Double.NaN),2))
        assertEquals(choices,CandidateWeights.rankSpellingChoices(choices,mapOf("呃呃" to Double.POSITIVE_INFINITY),2))
        // A real memory choice has a separate, verified whole-word commit path.
        assertSame(recalled,CandidateWeights.rankSpellingChoices(choices+recalled,mapOf("额" to 3.0),2).first())
    }
    @Test fun aHotNativePrefixCannotReplaceACompleteLiteralChoiceAndKeepsItsActualAddress(){
        val full=Candidate("呃呃","e'e",0,consumedRaw=3)
        val homophone=Candidate("谔谔","e'e",1,consumedRaw=3)
        val prefix=Candidate("额","e",2,nativeAbsolute=true,consumedRaw=2)
        val ranked=CandidateWeights.rankLocal(listOf(full,homophone,prefix),mapOf(prefix.text to 100.0),rawLength=3)
        assertSame(full,ranked.first());assertSame(prefix,ranked.last())
        assertEquals(2,ranked.last().index);assertTrue(ranked.last().nativeAbsolute)
        assertEquals(ranked,CandidateWeights.rankLocal(ranked,mapOf(prefix.text to 100.0),rawLength=3))
        // With no complete candidate available, a useful confirmed prefix can still learn.
        assertSame(prefix,CandidateWeights.rankLocal(listOf(Candidate("恶",index=0,consumedRaw=2),prefix),mapOf(prefix.text to 100.0),rawLength=3).first())
    }
    @Test fun fullHomophonesAndExactMemoryStillLearnWhileRepairedMemoryStaysBehindTheWholeLiteral(){
        val literal=Candidate("写一段","xie'yi'duan",0,consumedRaw=9)
        val repaired=Candidate("写一点","记忆",-1,CandidateSource.MEMORY,exactMatch=false)
        val exact=Candidate("协议端","记忆",-2,CandidateSource.MEMORY,exactMatch=true)
        assertSame(literal,CandidateWeights.rankLocal(listOf(literal,repaired),mapOf(repaired.text to 100.0),rawLength=9).first())
        val ranked=CandidateWeights.rankLocal(listOf(literal,repaired,exact),mapOf(repaired.text to 100.0,exact.text to 3.0),rawLength=9)
        assertEquals(listOf(exact,literal,repaired),ranked)
        val homophone=literal.copy(text="写艺段",index=17,nativeAbsolute=true)
        assertSame(homophone,CandidateWeights.rankLocal(listOf(literal,homophone),mapOf(homophone.text to 3.0),rawLength=9).first())
        val legacyPrefix=Candidate("额","e",2)
        assertSame(legacyPrefix,CandidateWeights.rankLocal(listOf(Candidate("呃呃",index=0),legacyPrefix),mapOf("额" to 100.0),rawLength=3).first())
    }
    private val readings=PinyinReadingValidator(mapOf("金" to listOf("jin1"),"渐" to listOf("jian4"),"层" to listOf("ceng2")))
    private val native=listOf(Candidate("近建层",index=0),Candidate("金剑",index=1),Candidate("金",index=8,nativeAbsolute=true))
    private fun recalled(history:AiWordHistory,raw:String="jin'jian'ceng")=history.pinyin(raw,readings,true)
        .mapIndexed {index,text->Candidate(text,"记忆",-1-index,CandidateSource.MEMORY)}
    private fun choices(history:AiWordHistory)=native.take(2)+recalled(history)+native.drop(2)

    @Test fun oneConfirmedCustomWordCanBecomeFirstAndFurtherUsesStrengthenIt(){
        val history=AiWordHistory(now={0})
        assertTrue(native.none {it.text=="金渐层"});assertTrue(recalled(history).isEmpty())
        assertTrue(history.learn("金渐层",true,true))
        val once=CandidateWeights.rankLocal(choices(history),history.weights(true))
        assertEquals("金渐层",once.first().text)
        val initialWeight=history.weights(true).getValue("金渐层")
        assertTrue(history.learn("金渐层",true,true))
        assertTrue(history.weights(true).getValue("金渐层")>initialWeight)
        assertEquals("金渐层",CandidateWeights.rankLocal(choices(history),history.weights(true)).first().text)
        assertTrue(history.learn("金渐层",true,true))
        val repeated=CandidateWeights.rankLocal(choices(history),history.weights(true))
        assertEquals("金渐层",repeated.first().text);assertEquals(CandidateSource.MEMORY,repeated.first().source)
        assertEquals(native,repeated.filter {it.source==CandidateSource.NATIVE})
        for(raw in listOf("jinjianceng","jin'jian'ceng","jin’jian’ceng","jinʼjianʼceng","jin jian ceng","j'j'c"))
            assertEquals(listOf("金渐层"),history.pinyin(raw,readings,true))
        assertTrue(history.pinyin("ji'njian'ceng",readings,true).isEmpty())
        assertEquals(AiWordHistory.Counter(),history.counter(AiWordHistory.Kind.SPELL))
        assertEquals(AiWordHistory.Counter(),history.counter(AiWordHistory.Kind.INLINE))
    }

    @Test fun aLearnedNativeDuplicateCanBecomeFirstWithoutChangingItsRealSelectionIdentity(){
        val history=AiWordHistory(now={0});repeat(3){assertTrue(history.learn("金渐层",true,true))}
        val full=Candidate("金渐层",index=17,nativeAbsolute=true)
        val alternate=full.copy(index=23,comment="another reading")
        val items=native+full+alternate
        val ranked=CandidateWeights.rankLocal(items,history.weights(true))
        assertEquals(listOf(full,alternate),ranked.take(2));assertEquals(items.toSet(),ranked.toSet())
        assertEquals(ranked,CandidateWeights.rankLocal(ranked,history.weights(true)))
        val stamp=SessionStamp(4,9);val snapshot=CandidateSnapshot(31,stamp,InputMode.ZH26,"jin'jian'ceng",ranked,true)
        assertSame(full,snapshot.select("candidate:31:17",stamp,InputMode.ZH26,"jin'jian'ceng"))
        assertSame(alternate,snapshot.select("candidate:31:23",stamp,InputMode.ZH26,"jin'jian'ceng"))
        assertNull(snapshot.select("candidate:30:17",stamp,InputMode.ZH26,"jin'jian'ceng"))
        assertNull(snapshot.select("candidate:31:17",stamp.copy(revision=10),InputMode.ZH26,"jin'jian'ceng"))
    }

    @Test fun unrelatedOrUnconfirmedLearningCannotDisplaceTheDecoderOrCreateACandidate(){
        val history=AiWordHistory(now={0})
        repeat(8){assertFalse(history.learn("金渐层",false,true));assertFalse(history.learn("金渐层",true,false))}
        assertTrue(recalled(history).isEmpty());assertEquals(native,CandidateWeights.rankLocal(native,history.weights(true)))
        repeat(5){history.learn("无关词语",true,true)}
        assertEquals(native,CandidateWeights.rankLocal(native,history.weights(true)))
        history.learn("金渐层",true,true)
        assertEquals(choices(history),CandidateWeights.rankLocal(choices(history),history.weights(false)))
    }

    @Test fun hotEmojiAndEnglishRemainAfterTheDecoderWhileLocalWordEvidenceCanPassIt(){
        val history=AiWordHistory(now={0})
        repeat(15){history.learn("😊",true,true);history.learn("English",true,true)}
        val emoji=Candidate("😊",index=-4,source=CandidateSource.EMOJI)
        val english=Candidate("English",index=-5,source=CandidateSource.ENGLISH)
        val weak=Candidate("金渐层",index=-1,source=CandidateSource.MEMORY)
        history.learn(weak.text,true,true)
        val ranked=CandidateWeights.rankLocal(native.take(2)+listOf(english,emoji,weak)+native.drop(2),history.weights(true))
        assertEquals(weak,ranked.first())
        assertEquals(native.take(2),ranked.drop(1).take(2))
        repeat(2){history.learn(weak.text,true,true)}
        assertEquals(weak,CandidateWeights.rankLocal(ranked,history.weights(true)).first())
    }

    @Test fun recentPromotionDecaysAndRestorationPreservesTheExistingLongTermWeights(){
        var clock=0L;val history=AiWordHistory(now={clock});repeat(3){history.learn("金渐层",true,true)}
        assertEquals("金渐层",CandidateWeights.rankLocal(choices(history),history.weights(true)).first().text)
        val saved=history.serializedWords();clock=48L*60*60*1000
        val restored=AiWordHistory(saved,now={clock})
        assertEquals(history.weights(true),restored.weights(true))
        assertEquals(native.first(),CandidateWeights.rankLocal(choices(restored),restored.weights(true)).first())
        for(day in 0..14 step 2){clock=(day+1)*86_400_000L;history.learn("金渐层",true,true)}
        val habit=history.serializedWords();clock=365L*86_400_000
        assertTrue(PaletteUsage(habit,now={clock}).isPermanent("金渐层"))
        val permanent=AiWordHistory(habit,now={clock})
        assertTrue(permanent.weights(true).getValue("金渐层")>=2.0)
        CandidateWeights.rankLocal(choices(permanent),permanent.weights(true))
        assertEquals(habit,permanent.serializedWords())
    }

    @Test fun assembledSelectionsContributeOneWholeWordPerCompletedHostConfirmation(){
        val history=AiWordHistory(now={0});val phrase=SelectedPhrase()
        repeat(3){
            var before="jin'jian'ceng"
            for((word,remainder) in listOf("金" to "jian'ceng","渐" to "ceng","层" to "")){
                val step=phrase.advance(1,before,EngineFrame(raw=remainder,commit=word),true,true,true)
                if(step?.complete==true)assertTrue(history.learn(step.text,true,true))
                before=remainder
            }
        }
        assertFalse(phrase.pending);assertFalse(history.contains("金"));assertFalse(history.contains("金渐"))
        assertTrue(history.serializedWords().startsWith("3\t"))
        assertEquals("金渐层",CandidateWeights.rankLocal(choices(history),history.weights(true)).first().text)
    }

    @Test fun callerPinnedVocabularyAndNativePageMembershipRemainIntact(){
        val history=AiWordHistory(now={0});repeat(4){history.learn("金渐层",true,true)}
        val explicit=Candidate("显式词库",index=-1000,source=CandidateSource.MEMORY)
        val ranked=CandidateWeights.rankLocal(listOf(explicit)+choices(history),history.weights(true),1)
        assertSame(explicit,ranked.first());assertEquals("金渐层",ranked[1].text)
        val nextPage=listOf(Candidate("下一页",index=10,nativeAbsolute=true),Candidate("金渐层",index=11,nativeAbsolute=true))
        val page=CandidateWeights.rankLocal(nextPage,history.weights(true))
        assertEquals(nextPage.toSet(),page.toSet());assertEquals(11,page.first().index)
    }

    @Test fun savedAiWordStartsLikeOneChoiceWithoutInventingUsageAndStoredFrequencyMatters(){
        val history=AiWordHistory(now={0});val saved=Candidate("金渐层",index=-1000,source=CandidateSource.MEMORY)
        val base=CandidateWeights.savedWordWeight(1)
        assertEquals("",history.serializedWords())
        assertEquals(saved,CandidateWeights.rankLocal(native+saved,emptyMap(),savedWords=mapOf(saved.text to base)).first())
        history.learn(saved.text,true,true);assertEquals(history.weights(true).getValue(saved.text),base,1e-8)
        val rival=Candidate("同音词",index=-1001,source=CandidateSource.MEMORY)
        val ranked=CandidateWeights.rankLocal(native+saved+rival,emptyMap(),savedWords=mapOf(saved.text to base,rival.text to CandidateWeights.savedWordWeight(5)))
        assertEquals(listOf(rival,saved),ranked.take(2))
        assertEquals(ranked,CandidateWeights.rankLocal(ranked,emptyMap(),savedWords=mapOf(saved.text to base,rival.text to CandidateWeights.savedWordWeight(5))))
        assertEquals(0.0,CandidateWeights.savedWordWeight(0),0.0);assertEquals(0.0,CandidateWeights.savedWordWeight(10000),0.0)
    }

    @Test fun savedNativeDuplicateAndConfirmedChoicesCompeteWithoutPinnedSlotsOrNewIndices(){
        val word=Candidate("金渐层",index=19,nativeAbsolute=true);val history=AiWordHistory(now={0})
        repeat(2){history.learn(native.first().text,true,true)}
        val saved=mapOf(word.text to CandidateWeights.savedWordWeight(1))
        assertEquals(native.first(),CandidateWeights.rankLocal(native+word,history.weights(true),savedWords=saved).first())
        repeat(3){history.learn(word.text,true,true)}
        val ranked=CandidateWeights.rankLocal(native+word,history.weights(true),savedWords=saved)
        assertSame(word,ranked.first());assertEquals((native+word).toSet(),ranked.toSet())
        assertEquals(19,ranked.first().index)
        assertEquals(native,CandidateWeights.rankLocal(native,emptyMap(),savedWords=mapOf("无关词" to 999.0)))
    }
}

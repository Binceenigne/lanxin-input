package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class AiWordHistoryTest {
    @Test fun immutablePinyinMatchesRetainExactVersusRepairedEvidence(){
        val readings=PinyinReadingValidator.fromChars(mapOf('写' to listOf("xie3"),'一' to listOf("yi1"),'点' to listOf("dian3"),'段' to listOf("duan4")))
        val history=AiWordHistory(now={0});repeat(12){history.learn("写一点",true,true)};history.learn("写一段",true,true)
        val snapshot=history.lookupSnapshot()
        assertEquals(listOf(AiWordHistory.PinyinMatch("写一段",true),AiWordHistory.PinyinMatch("写一点",false)),snapshot.pinyinMatches("xieyiduan",readings))
        assertEquals(listOf(AiWordHistory.PinyinMatch("写一点",true),AiWordHistory.PinyinMatch("写一段",true)),snapshot.pinyinMatches("xyd",readings))
        assertTrue(snapshot.pinyinMatches("xieyiduan",readings,cancelled={true}).isEmpty())
    }
    @Test fun querySnapshotKeepsItsWordsAndOrderWhileLaterLearningBuildsANewView(){
        val history=AiWordHistory(now={0});adopt(history,"hello there");adopt(history,"金渐层")
        val first=history.lookupSnapshot();adopt(history,"hello world");adopt(history,"近邻层")
        assertEquals(listOf("hello there"),first.english("hel"))
        assertTrue(first.pinyin("jinlinceng",readings).isEmpty())
        assertEquals(listOf("hello there","hello world"),history.lookupSnapshot().english("hel"))
        assertEquals(listOf("近邻层"),history.lookupSnapshot().pinyin("jinlinceng",readings))
        assertEquals(listOf("渐层"),first.associations("金"))
    }
    @Test fun obsoleteSpellingQueryReturnsNoPartialRememberedChoices(){
        val history=AiWordHistory(now={0});adopt(history,"金渐层")
        assertTrue(history.lookupSnapshot().pinyin("jjc",readings,cancelled={true}).isEmpty())
        var checks=0
        assertTrue(history.lookupSnapshot().pinyin("jjc",readings,cancelled={++checks>=2}).isEmpty())
        assertEquals(listOf("金渐层"),history.lookupSnapshot().pinyin("jjc",readings))
    }
    private val readings=PinyinReadingValidator(mapOf("金" to listOf("jin1"),"渐" to listOf("jian4"),"层" to listOf("ceng2"),"近" to listOf("jin4"),"邻" to listOf("lin2")))
    private fun adopt(history:AiWordHistory,text:String,kind:AiWordHistory.Kind=AiWordHistory.Kind.SPELL){
        val exposure=history.exposure(kind);assertTrue(history.shown(exposure,true));assertTrue(history.accept(exposure,text,true,true))
    }
    @Test fun redrawsAndDuplicateTapsCountOneActualExposureAndAcceptance(){
        val history=AiWordHistory(now={0});val shown=history.exposure(AiWordHistory.Kind.SPELL)
        assertTrue(history.shown(shown,true));repeat(20){assertFalse(history.shown(shown,true))}
        assertFalse(history.accept(shown,"金渐层",false,true));assertEquals("",history.serializedWords())
        assertTrue(history.accept(shown,"金渐层",true,true));assertFalse(history.accept(shown,"金渐层",true,true))
        assertEquals(AiWordHistory.Counter(1,1),history.counter(AiWordHistory.Kind.SPELL))
        assertEquals(1.0,history.counter(AiWordHistory.Kind.SPELL).acceptanceRate,0.0)
        assertTrue(history.serializedWords().startsWith("1\t"))
    }
    @Test fun unseenFailedOrForeignExposuresNeverLearn(){
        val history=AiWordHistory();val unseen=history.exposure(AiWordHistory.Kind.SPELL)
        assertFalse(history.accept(unseen,"金渐层",true,true))
        assertFalse(history.shown(unseen,false));assertFalse(history.accept(unseen,"金渐层",true,true))
        val other=AiWordHistory();val foreign=other.exposure(AiWordHistory.Kind.INLINE);other.shown(foreign,true)
        assertFalse(history.shown(foreign,true));assertFalse(history.accept(foreign,"金渐层",true,true))
        assertEquals(AiWordHistory.Counter(),history.counter(AiWordHistory.Kind.SPELL));assertEquals("",history.serializedWords())
    }
    @Test fun onlyAcceptedWordsAreAvailableByActualFullInitialOrMixedReadings(){
        val history=AiWordHistory();adopt(history,"金渐层");adopt(history,"近邻层")
        for(raw in listOf("jinjianceng","jjc","jjianceng","jin'jian'ceng"))assertEquals(listOf("金渐层"),history.pinyin(raw,readings,true))
        for(raw in listOf("jinlianceng","jijianceng","jjcc","jinjiancengg","54"))assertTrue(history.pinyin(raw,readings,true).isEmpty())
        assertTrue(history.pinyin("jjc",null,true).isEmpty());assertTrue(history.pinyin("jjc",readings,false).isEmpty())
        assertEquals(listOf("近邻层"),history.pinyin("jinlinceng",readings,true))
    }
    @Test fun adoptionFrequencyAndRecentHeatBothAffectPersonalOrder(){
        var time=0L;val history=AiWordHistory(now={time})
        repeat(10){adopt(history,"hello world")};time+=48*60*60*1000L;adopt(history,"hello there",AiWordHistory.Kind.INLINE)
        assertEquals(listOf("hello there","hello world"),history.english("hel",true))
        time+=48*60*60*1000L;assertEquals(listOf("hello world","hello there"),history.english("hel",true))
        assertEquals(AiWordHistory.Counter(10,10),history.counter(AiWordHistory.Kind.SPELL))
        assertEquals(AiWordHistory.Counter(1,1),history.counter(AiWordHistory.Kind.INLINE))
    }
    @Test fun englishAndContinuationsRequireRealPrefixesAndRespectWordBoundaries(){
        val history=AiWordHistory();adopt(history,"hello there",AiWordHistory.Kind.INLINE);adopt(history,"金渐层")
        assertEquals(listOf("hello there"),history.english("Hel",true));assertTrue(history.english("hlo",true).isEmpty())
        assertEquals(listOf(" there"),history.associations("say hello",true))
        assertTrue(history.associations("shello",true).isEmpty());assertTrue(history.associations("hell",true).isEmpty())
        assertEquals(listOf("渐层"),history.associations("一只金",true));assertEquals(listOf("层"),history.associations("金渐",true))
        assertTrue(history.associations("金渐层",true).isEmpty());assertTrue(history.associations("其他",true).isEmpty())
        assertTrue(history.reuseAssociation("一只金","渐层",true));assertFalse(history.reuseAssociation("其他","渐层",true))
    }
    @Test fun disablingLearningPreventsBothWritesAndPersonalRanking(){
        val history=AiWordHistory();adopt(history,"金渐层");adopt(history,"hello there")
        val before=history.serializedWords();val exposure=history.exposure(AiWordHistory.Kind.SPELL)
        assertFalse(history.shown(exposure,false));assertFalse(history.accept(exposure,"近邻层",true,false))
        assertFalse(history.reuse("金渐层",false));assertFalse(history.reuseAssociation("金","渐层",false))
        assertTrue(history.pinyin("jjc",readings,false).isEmpty());assertTrue(history.english("hel",false).isEmpty());assertTrue(history.associations("金",false).isEmpty())
        assertEquals(before,history.serializedWords())
    }
    @Test fun boundedMemoryRetainsOnlyActualSafeAdoptedText(){
        val history=AiWordHistory(capacity=2,now={0})
        adopt(history,"金渐层");repeat(2){adopt(history,"近邻层")};adopt(history,"hello")
        assertTrue(history.pinyin("jjc",readings,true).isEmpty());assertEquals(listOf("近邻层"),history.pinyin("jlc",readings,true))
        val before=history.serializedWords()
        for(text in listOf("123456","验证码是123456","password=private","hello\nworld","a".repeat(129),"\uD800"))adopt(history,text)
        assertEquals(before,history.serializedWords());assertFalse(history.reuse("从未采用",true))
        assertEquals(10,history.counter(AiWordHistory.Kind.SPELL).accepted.toInt())
    }
    @Test fun coarseFrequencyRoundTripDoesNotCarryLiveExposureOwnership(){
        val first=AiWordHistory(now={0});adopt(first,"金渐层");val exposure=first.exposure(AiWordHistory.Kind.INLINE);first.shown(exposure,true)
        val restored=AiWordHistory(first.serializedWords(),AiWordHistory.Kind.values().associateWith {first.counter(it)},now={0})
        assertEquals(listOf("金渐层"),restored.pinyin("jjc",readings,true));assertFalse(restored.accept(exposure,"近邻层",true,true))
        assertEquals(AiWordHistory.Counter(1,0),restored.counter(AiWordHistory.Kind.INLINE))
    }
}

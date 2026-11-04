package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class SpellingChoiceHistoryTest {
    @Test fun confirmedChoicesAreScopedToTheExactRawSpellingIncludingSeparators(){
        val history=SpellingChoiceHistory(now={0})
        assertTrue(history.record("niha","你好",true,true))
        assertEquals(setOf("你好"),history.weights("niha").keys)
        for(raw in listOf("nihao","ni'ha","nih","nihaa","ni","NIHA"))assertTrue(raw,history.weights(raw).isEmpty())
        assertTrue(history.record("ni'ha","你哈",true,true))
        assertEquals(setOf("你好"),history.weights("niha").keys)
        assertEquals(setOf("你哈"),history.weights("ni'ha").keys)
        val saved=history.serialize()
        assertFalse(saved.contains("niha"));assertFalse(saved.contains("ni'ha"))
        assertEquals(saved,SpellingChoiceHistory(saved,now={0}).serialize())
        assertEquals(history.weights("niha"),SpellingChoiceHistory(saved,now={0}).weights("niha"))
    }

    @Test fun unverifiedDisallowedAndMalformedChoicesDoNotCreateAPreference(){
        val history=SpellingChoiceHistory(now={0})
        assertFalse(history.record("niha","你好",false,true))
        assertFalse(history.record("niha","你好",true,false))
        for(raw in listOf("","'niha","niha'","ni''ha","ni ha","ni-ha","ni2ha","NIHA","ni’ha","a".repeat(129))){
            assertFalse(raw,history.record(raw,"你好",true,true));assertTrue(raw,history.weights(raw).isEmpty())
        }
        for(text in listOf("","验证码123456","你\n好","好".repeat(64)))assertFalse(text,history.record("niha",text,true,true))
        assertEquals("",history.serialize())
        assertTrue(history.record("niha","你好",true,true))
        val before=history.serialize()
        assertTrue(history.weights("niha",false).isEmpty())
        assertFalse(history.record("niha","你哈",true,false))
        assertEquals(before,history.serialize())
    }

    @Test fun anotherExplicitChoiceCanLearnWithoutChangingOtherSpellings(){
        val history=SpellingChoiceHistory(now={0})
        history.record("niha","你好",true,true)
        val first=history.weights("niha").getValue("你好")
        repeat(3){history.record("niha","你哈",true,true)}
        assertTrue(history.weights("niha").getValue("你哈")>first)
        repeat(4){history.record("niha","你好",true,true)}
        assertTrue(history.weights("niha").getValue("你好")>history.weights("niha").getValue("你哈"))
        assertTrue(history.weights("nihao").isEmpty())
        assertTrue(history.weights("ni'ha").isEmpty())
    }

    @Test fun queryCachesObserveLearningAndDecayWithoutWritingHistory(){
        var time=0L;val history=SpellingChoiceHistory(now={time})
        history.record("niha","你好",true,true)
        val warm=history.weights("niha");val saved=history.serialize()
        repeat(100){assertEquals(warm,history.weights("niha"));assertTrue(history.weights("nihao").isEmpty())}
        assertEquals(saved,history.serialize())
        time=6*60*60*1000L
        val cold=history.weights("niha").getValue("你好")
        assertTrue(cold<warm.getValue("你好"));assertEquals(saved,history.serialize())
        history.record("niha","你好",true,true)
        assertTrue(history.weights("niha").getValue("你好")>cold)
    }

    @Test fun aggregateStorageIsBoundedAndMalformedBackupsAreRejected(){
        fun raw(index:Int):String {
            var value=index
            return buildString {append("fixture");do{append('a'+value%26);value/=26}while(value>0)}
        }
        val history=SpellingChoiceHistory(now={0})
        repeat(700){assertTrue(history.record(raw(it),"你好",true,true))}
        val saved=history.serialize()
        assertEquals(512,saved.lines().size)
        assertEquals(setOf("你好"),history.weights(raw(699)).keys)
        assertTrue(history.weights(raw(0)).isEmpty())
        assertEquals(saved,SpellingChoiceHistory(saved,now={0}).serialize())

        val single=SpellingChoiceHistory(now={0}).apply {record("niha","你好",true,true)}.serialize()
        val prefix=single.substringBeforeLast('\t')+"\t"
        for(invalid in listOf(
            prefix+"niha:你好",
            prefix+"a".repeat(63)+":你好",
            prefix+"A".repeat(64)+":你好",
            prefix+"a".repeat(64)+":验证码123456",
            single.replaceFirst("1\t","0\t"),
            single+"\n"+single,
            "x".repeat(196609),
            saved+"\n"+single
        ))assertThrows(IllegalArgumentException::class.java){SpellingChoiceHistory(invalid,now={0})}
    }
}

package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class CandidateSnapshotTest {
    @Test fun sourceAndWordBelongToTheDisplayedSnapshot(){
        val stamp=SessionStamp(3,8)
        val native=Candidate("真实本地词",index=0)
        val emoji=Candidate("😊","Emoji",-1,CandidateSource.EMOJI)
        val snapshot=CandidateSnapshot(40,stamp,InputMode.ZH26,"xiao",listOf(native,emoji))
        assertEquals(native,snapshot.select("candidate:40:0",stamp,InputMode.ZH26,"xiao"))
        assertEquals(emoji,snapshot.select("candidate:40:-1",stamp,InputMode.ZH26,"xiao"))
        assertNull(snapshot.select("candidate:39:-1",stamp,InputMode.ZH26,"xiao"))
        assertNull(snapshot.select("candidate:40:9",stamp,InputMode.ZH26,"xiao"))
        val newer=CandidateSnapshot(41,stamp,InputMode.ZH26,"xiao",listOf(Candidate("不同来源",index=-1,source=CandidateSource.MEMORY)))
        assertNull(newer.select("candidate:40:-1",stamp,InputMode.ZH26,"xiao"))
    }
    @Test fun cursorModeRawAndSessionChangesRejectOldIndex(){
        val stamp=SessionStamp(5,10);val word=Candidate("hello",index=0,source=CandidateSource.ENGLISH)
        val snapshot=CandidateSnapshot(7,stamp,InputMode.EN26,"hel",listOf(word))
        assertNull(snapshot.select("candidate:7:0",stamp.copy(revision=11),InputMode.EN26,"hel"))
        assertNull(snapshot.select("candidate:7:0",stamp.copy(epoch=6),InputMode.EN26,"hel"))
        assertNull(snapshot.select("candidate:7:0",stamp,InputMode.ZH26,"hel"))
        assertNull(snapshot.select("candidate:7:0",stamp,InputMode.EN26,"help"))
        for(action in listOf("candidate:0","candidate:7:0:extra","candidate:oops:0","candidate:7:bad"))assertNull(snapshot.select(action,stamp,InputMode.EN26,"hel"))
    }
    @Test fun expandedAbsoluteNativeIndexKeepsItsOwnVersion(){
        val stamp=SessionStamp(9,12);val word=Candidate("真实后页词",index=64)
        val snapshot=CandidateSnapshot(18,stamp,InputMode.ZH26,"shi",listOf(word),true)
        assertTrue(snapshot.expanded);assertEquals(word,snapshot.select("candidate:18:64",stamp,InputMode.ZH26,"shi"))
        assertNull(snapshot.select("candidate:17:64",stamp,InputMode.ZH26,"shi"))
    }
}

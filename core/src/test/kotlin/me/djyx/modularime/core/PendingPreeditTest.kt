package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class PendingPreeditTest {
    @Test fun markerIsAcknowledgedWithoutWaitingForDecoderAndOldFramesCannotRollItBack(){
        val source=PendingPreedit();val raw="sjsjsjksjsj"
        raw.forEachIndexed {i,c->source.enqueue(SessionStamp(1,i+1L),1,c.code,EngineFrame())}
        assertEquals(raw,source.preview()!!.preedit)
        source.acknowledge(SessionStamp(1,3),EngineFrame(raw="sjs",preedit="s'j's",rawCaret=3))
        assertEquals(raw,source.preview()!!.raw);assertEquals(raw,source.preview()!!.preedit.replace("'",""))
        assertTrue(source.preview()!!.candidates.isEmpty())
        source.acknowledge(SessionStamp(1,raw.length.toLong()),EngineFrame(raw=raw,preedit="parsed",rawCaret=raw.length))
        assertFalse(source.isPending);assertNull(source.preview())
    }
    @Test fun prefixCommitIsARealBarrierAndLaterLettersRebaseOnItsUntouchedSuffix(){
        val source=PendingPreedit();val before=EngineFrame(raw="woaini",rawCaret=6)
        source.enqueue(SessionStamp(1,1),11,0,before)
        source.enqueue(SessionStamp(1,2),1,'h'.code,before)
        assertNull(source.preview())
        source.acknowledge(SessionStamp(1,1),EngineFrame(raw="aini",rawCaret=4,commit="我"))
        assertEquals("ainih",source.preview()!!.raw);assertEquals("",source.preview()!!.commit)
    }
    @Test fun caretDeleteApostropheAndClearKeepExactSourceOrder(){
        val source=PendingPreedit();val before=EngineFrame(raw="nihao",rawCaret=5)
        source.enqueue(SessionStamp(1,1),8,2,before)
        source.enqueue(SessionStamp(1,2),1,39,before)
        source.enqueue(SessionStamp(1,3),1,'k'.code,before)
        assertEquals("ni'khao",source.preview()!!.raw)
        source.enqueue(SessionStamp(1,4),1,0xff08,before)
        assertEquals("ni'hao",source.preview()!!.raw)
        source.enqueue(SessionStamp(1,5),7,0,before);assertNull(source.preview())
        source.enqueue(SessionStamp(1,6),4,0,before)
        source.enqueue(SessionStamp(1,7),1,'a'.code,before)
        assertEquals("a",source.preview()!!.raw)
    }
    @Test fun editorChangesAndExplicitCancellationNeverReplayOldKeys(){
        val source=PendingPreedit()
        source.enqueue(SessionStamp(1,5),1,'s'.code,EngineFrame())
        source.enqueue(SessionStamp(2,1),1,'k'.code,EngineFrame())
        source.acknowledge(SessionStamp(1,5),EngineFrame(raw="old",rawCaret=3))
        assertEquals("k",source.preview()!!.raw)
        source.clear();assertNull(source.preview());assertFalse(source.isPending)
    }
    @Test fun sourceOnlyAcksNeverEraseAlreadyDecodedSyllableBoundaries(){
        val source=PendingPreedit();val before=EngineFrame(raw="nihao",preedit="ni'hao",rawCaret=5)
        source.enqueue(SessionStamp(1,1),1,'m'.code,before)
        source.enqueue(SessionStamp(1,2),1,'a'.code,before)
        assertEquals("ni'haoma",source.preview()!!.preedit)
        source.acknowledge(SessionStamp(1,1),EngineFrame(raw="nihaom",rawCaret=6,displayDeferred=true))
        assertEquals("ni'haoma",source.preview()!!.preedit)
        source.acknowledge(SessionStamp(1,2),EngineFrame(raw="nihaoma",preedit="ni'hao'ma",rawCaret=7))
        source.enqueue(SessionStamp(1,3),1,'m'.code,before)
        assertEquals("ni'hao'mam",source.preview()!!.preedit)
    }
}

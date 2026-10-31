package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class PreeditProjectionTest {
    private val previous=EngineFrame(raw="nihaomama",preedit="ni'hao'ma'ma",rawCaret=9,selectionStart=7)
    @Test fun appendKeepsDecodedBoundariesAndExactSourceWithoutFabricatingNewOnes(){
        val frame=PreeditProjection.preview(previous,"nihaomamah",10)
        assertEquals("ni'hao'ma'mah",frame.preedit);assertEquals("nihaomamah",frame.raw)
        assertEquals(frame.preedit.length,frame.caret);assertEquals(10,frame.rawCaret)
        assertTrue(frame.candidates.isEmpty());assertEquals("",frame.commit)
    }
    @Test fun repeatedTailDeletesDropOnlyBoundariesWhoseSourceHasDisappeared(){
        val expected=listOf("ni'hao'ma'm","ni'hao'ma","ni'hao'm","ni'hao","ni'ha","ni'h","ni","n","")
        for((index,text)in expected.withIndex()){
            val raw=previous.raw.dropLast(index+1)
            val frame=PreeditProjection.preview(previous,raw,raw.length)
            assertEquals(text,frame.preedit);assertEquals(raw,frame.raw)
            assertTrue(frame.selectionStart<=frame.caret)
        }
    }
    @Test fun editsInTheMiddleKeepUnchangedSuffixSeparatorsAtTheirShiftedPositions(){
        val frame=PreeditProjection.preview(previous,"nikhaomama",3)
        assertEquals("ni'khao'ma'ma",frame.preedit);assertEquals(4,frame.caret)
    }
    @Test fun literalApostrophesAreNeitherDuplicatedNorCommitted(){
        val before=EngineFrame(raw="ni'hao",preedit="ni'hao",rawCaret=6)
        assertEquals("ni'haom",PreeditProjection.preview(before,"ni'haom",7).preedit)
        assertEquals("ni'haom",PreeditProjection.preview(EngineFrame(raw="nihao",preedit="ni'hao"),"ni'haom",7).preedit)
    }
    @Test fun removingSourceBetweenTwoKnownBoundariesNeverDuplicatesASeparator(){
        val frame=PreeditProjection.preview(EngineFrame(raw="nnihao",preedit="n'n'i'hao"),"nihao",1)
        assertEquals("n'i'hao",frame.preedit);assertFalse(frame.preedit.contains("''"))
    }
    @Test fun alreadyDecodedUmlautGlyphsArePreservedWithTheirRawVSource(){
        val frame=PreeditProjection.preview(EngineFrame(raw="nvlv",preedit="nü'lü"),"nvlvm",5)
        assertEquals("nü'lüm",frame.preedit);assertEquals("nvlvm",frame.raw)
    }
    @Test fun expandedShorthandAndConvertedTextCannotBecomeInventedSourceFeedback(){
        for(before in listOf(EngineFrame(raw="nb",preedit="niu'bi"),EngineFrame(raw="nihao",preedit="你好"),EngineFrame(raw="nihao"))){
            val frame=PreeditProjection.preview(before,"nihaom",6)
            assertEquals("nihaom",frame.preedit);assertTrue(frame.candidates.isEmpty());assertEquals("",frame.commit)
        }
    }
}

package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class ExtractedTextRulesTest {
    @Test fun snapshotMarkerDefinesAWholeDocument(){
        assertTrue(ExtractedTextRules.coherent(0,-1,8,3,3))
        assertTrue(ExtractedTextRules.wholeDocument(0,-1))
    }
    @Test fun aWindowWithAnAbsoluteOffsetIsCoherentButNotAWholeDocument(){
        assertTrue(ExtractedTextRules.coherent(128,-1,32,8,9))
        assertFalse(ExtractedTextRules.wholeDocument(128,-1))
    }
    @Test fun anActualChangeDeltaNeverBecomesAReadback(){
        assertFalse(ExtractedTextRules.coherent(0,0,8,3,3))
        assertFalse(ExtractedTextRules.wholeDocument(0,0))
    }
    @Test fun invalidOffsetsSelectionsAndOverflowAreRejected(){
        assertFalse(ExtractedTextRules.coherent(-1,-1,8,0,0))
        assertFalse(ExtractedTextRules.coherent(0,-1,8,-1,0))
        assertFalse(ExtractedTextRules.coherent(0,-1,8,0,9))
        assertFalse(ExtractedTextRules.coherent(Int.MAX_VALUE,-1,1,0,0))
    }
}

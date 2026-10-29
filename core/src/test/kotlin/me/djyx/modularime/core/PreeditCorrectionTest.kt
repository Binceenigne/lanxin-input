package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class PreeditCorrectionTest {
    private fun frame(raw:String,display:String,reading:String,start:Int=0,caret:Int=display.length)=
        EngineFrame(raw=raw,preedit=display,selectionStart=start,selectionEnd=display.length,
            caret=caret,candidates=listOf(Candidate("候选",reading)))

    @Test fun adjacentMistapOnlyMarksTheActuallyReplacedLetter() {
        assertEquals(listOf(3..3),PreeditMapping.correctedRanges(frame("shebgqi","shebg'qi","sheng'qi")))
        assertEquals(listOf(3..3),PreeditMapping.correctedRanges(frame("shebg'qi","shebg'qi","sheng'qi")))
        assertEquals(listOf(4..4),PreeditMapping.correctedRanges(frame("nihso","ni'hso","ni'hao")))
        assertEquals(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame("shengqi","sheng'qi","sheng'qi")))
    }

    @Test fun shorthandCompletionAndUmlautAliasesHaveNoCorrectionWave() {
        for((raw,display,reading) in listOf(Triple("b","b","bei"),Triple("n","n","nian"),
            Triple("nb","n'b","nei'bu"),Triple("nhao","n'hao","ni'hao"),
            Triple("jjianceng","j'jian'ceng","jian'jian'ceng"),Triple("shengq","sheng'q","sheng'qi"),
            Triple("nv","nü","nü"),Triple("nve","nüe","nue"),Triple("jv","jü","ju"),
            Triple("64426","64'426","ni'hao"))) {
            assertEquals(raw,emptyList<IntRange>(),PreeditMapping.correctedRanges(frame(raw,display,reading)))
        }
    }

    @Test fun deletionAndTranspositionDoNotUnderlineAnEntireSyllable() {
        assertEquals(listOf(1..1),PreeditMapping.correctedRanges(frame("zhon","zhon","zong")))
        assertEquals(listOf(2..3),PreeditMapping.correctedRanges(frame("shneg","shneg","sheng")))
        assertEquals(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame("shng","shng","sheng")))
    }

    @Test fun confirmedTextAndCaretBoundTheMarkedDisplayOffsets() {
        assertEquals(listOf(6..6),PreeditMapping.correctedRanges(frame("nihaoshebgqi","你好'shebg'qi","sheng'qi",3)))
        assertEquals(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame("shebgqi","shebg'qi","sheng'qi",caret=3)))
        assertEquals(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame("shebgqi","shebg'qi","")))
        assertEquals(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame("shebgqi","shebg'qi","sheng'qi ★")))
    }
}

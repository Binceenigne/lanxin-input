package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class AiSpellingTest {
    @Test fun fullRawSpellingIsPrimaryEvidence(){
        assertEquals(AiSpelling.Evidence("hedianreshui",""),AiSpelling.evidence(EngineFrame(raw="hedianreshui",preedit="he dian re shui",preview="核电热水")))
    }
    @Test fun confirmedPrefixCannotBeReinterpretedAsUnchosenSyllables(){
        assertEquals(AiSpelling.Evidence("zhongguo","你好"),AiSpelling.evidence(EngineFrame(raw="nihaozhongguo",preedit="你好zhong guo",selectionStart=2,selectionEnd=11,caret=11)))
    }
    @Test fun unalignableConfirmedPrefixDoesNotGuessARawBoundary(){
        assertNull(AiSpelling.evidence(EngineFrame(raw="123",preedit="你abc",selectionStart=1)))
        assertNull(AiSpelling.evidence(EngineFrame()))
    }
}

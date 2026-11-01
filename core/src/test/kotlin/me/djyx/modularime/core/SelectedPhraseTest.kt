package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class SelectedPhraseTest {
    private fun choose(history:SelectedPhrase,before:String,word:String,remainder:String,session:Long=1,verified:Boolean=true,allowed:Boolean=true)=
        history.advance(session,before,EngineFrame(raw=remainder,commit=word),true,verified,allowed)
    @Test fun singleCharacterChoicesLearnOneWholeWordOnlyWhenItsSourceIsConsumed(){
        val history=SelectedPhrase();val memory=AiWordHistory(now={0})
        assertEquals(SelectedPhrase.Step("我",false,false),choose(history,"woaini","我","aini"))
        assertEquals(SelectedPhrase.Step("我爱",true,false),choose(history,"aini","爱","ni"))
        assertEquals("",memory.serializedWords())
        val completed=choose(history,"ni","你","")!!
        assertTrue(completed.complete);assertEquals("我爱你",completed.text)
        assertEquals("woaini",completed.spelling)
        assertTrue(memory.learn(completed.text,true,true));assertTrue(memory.contains("我爱你"));assertFalse(history.pending)
        assertNull(choose(history,"","你",""))
    }
    @Test fun wordsAndCharactersCanMixAcrossExplicitSeparators(){
        val history=SelectedPhrase()
        assertNotNull(choose(history,"wo'ai'ni","我爱","ni"))
        assertEquals(SelectedPhrase.Step("我爱你",true,true,"wo'ai'ni"),choose(history,"ni","你",""))
        assertNull(choose(history,"nihao","你好","")) // A single whole choice is already native learning.
    }
    @Test fun rejectionAndNoLearningCannotCreateOrFinishAPhrase(){
        for(rejected in listOf(false,true)){
            val history=SelectedPhrase();choose(history,"woaini","我","aini")
            assertNull(choose(history,"aini","爱你","",verified=rejected,allowed=!rejected));assertFalse(history.pending)
        }
    }
    @Test fun clearRawCommitAndSourceEditingEndThePreviousPhrase(){
        for(result in listOf(EngineFrame(),EngineFrame(commit="aini"),EngineFrame(raw="ain"))){
            val history=SelectedPhrase();choose(history,"woaini","我","aini")
            assertNull(history.advance(1,"aini",result,false,false,true));assertFalse(history.pending)
            assertNull(choose(history,"ni","你",""))
        }
    }
    @Test fun unrelatedSuffixAndChangedSessionNeverJoinTheOldText(){
        val history=SelectedPhrase();choose(history,"woaini","我","aini")
        assertNull(choose(history,"nihao","你好",""));assertFalse(history.pending)
        choose(history,"woaini","我","aini")
        assertNull(choose(history,"aini","爱你","",session=2));assertFalse(history.pending)
        assertNull(choose(history,"woaini","我","hao"));assertFalse(history.pending)
    }
    @Test fun iteratorAndCaretUpdatesWithUnchangedSourcePreserveTheConfirmedPrefix(){
        val history=SelectedPhrase();choose(history,"woaini","我","aini")
        assertNull(history.advance(1,"aini",EngineFrame(raw="aini",rawCaret=1),false,false,true));assertTrue(history.pending)
        assertNull(history.advance(1,"aini",EngineFrame(raw="aini"),true,false,true));assertTrue(history.pending)
        assertEquals(SelectedPhrase.Step("我爱你",true,true,"woaini"),choose(history,"aini","爱你",""))
    }
    @Test fun theEphemeralWordIsBoundedAndCannotCollectLiteralOrEmojiText(){
        for(word in listOf("a","😊","我。","\uD800","我".repeat(129))){
            val history=SelectedPhrase();assertNull(choose(history,"woaini",word,"aini"));assertFalse(history.pending)
        }
        val history=SelectedPhrase();choose(history,"a".repeat(130),"我".repeat(128),"a")
        assertNull(choose(history,"a","你",""));assertFalse(history.pending)
    }
    @Test fun explicitCancellationForgetsTheSourceAndCannotTrainAFutureWord(){
        val history=SelectedPhrase();choose(history,"woaini","我","aini");history.clear()
        assertNull(choose(history,"aini","爱你",""));assertFalse(history.pending)
    }
}

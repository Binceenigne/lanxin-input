package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class SpellingCorrectionTest {
    @Test fun nativeConsumptionIsIndependentOfCorrectionMarkersAndLegacyDataRemainsUnknown(){
        val literal=CorrectionMetadata.decode("2|3|0|","e'e")
        assertEquals(3,literal.consumedRaw);assertTrue(literal.edits.isEmpty());assertFalse(literal.fullSpelling)
        val prefix=CorrectionMetadata.decode("2|2|0|","e'e")
        assertEquals(2,prefix.consumedRaw);assertTrue(prefix.edits.isEmpty())
        val corrected=CorrectionMetadata.decode("2|7|1|3,4,s,n","shebgqi")
        assertEquals(7,corrected.consumedRaw);assertTrue(corrected.fullSpelling)
        assertEquals(CorrectionKind.REPLACE,corrected.edits.single().kind)
        assertEquals(corrected.edits,CorrectionMetadata.decode("1|3,4,s,n","shebgqi").edits)
        assertEquals(-1,CorrectionMetadata.decode("1|3,4,s,n","shebgqi").consumedRaw)
        for(value in listOf("","1|","2|4|0|","2|-1|0|","2|99999999999|0|","2|0|2|","2|3|0|bad","2||0|","2|3|0")){
            val unknown=CorrectionMetadata.decode(value,"e'e")
            assertEquals(value,-1,unknown.consumedRaw);assertTrue(value,unknown.edits.isEmpty())
        }
    }
    @Test fun learnedCorrectionDoesNotDisplaceAnExactLeadingWordButHomophonesStillLearn(){
        val repaired=Candidate("生气","sheng'qi",1,corrections=CorrectionMetadata.decode("1|4,4,i,g","shenqi").edits,fullSpelling=true)
        val exact=Candidate("神奇","shen'qi",0)
        assertEquals(exact,CandidateWeights.rankLocal(listOf(exact,repaired),mapOf("生气" to 100.0)).first())
        val homophone=Candidate("神器","shen'qi",2)
        assertEquals(homophone,CandidateWeights.rankLocal(listOf(exact,repaired,homophone),mapOf("生气" to 100.0,"神器" to 10.0)).first())
        assertEquals(repaired.copy(index=0),CandidateWeights.rankLocal(listOf(repaired.copy(index=0),exact.copy(index=1)),mapOf("生气" to 10.0)).first())
    }
    private fun frame(raw:String,display:String,wire:String):EngineFrame {
        val evidence=CorrectionMetadata.decode(wire,raw)
        return EngineFrame(raw=raw,preedit=display,candidates=listOf(Candidate("词","",corrections=evidence.edits,fullSpelling=evidence.fullSpelling)),
            selectionEnd=display.length,caret=display.length,rawCaret=raw.length,nativeCorrectionMetadata=true)
    }
    @Test fun nativeEditsUseTypedOffsetsAndDistinctVisualKinds(){
        assertEquals(listOf(PreeditMapping.Decoration(CorrectionKind.REPLACE,3,4)),PreeditMapping.decorations(frame("shebgqi","shebg'qi","1|3,4,s,n")))
        assertEquals(listOf(PreeditMapping.Decoration(CorrectionKind.TRANSPOSE,1,4)),PreeditMapping.decorations(frame("xhiuan","xh'iuan","1|1,3,t,ih")))
        assertEquals(listOf(PreeditMapping.Decoration(CorrectionKind.MISSING,2,2)),PreeditMapping.decorations(frame("shngqi","shng'qi","1|2,2,i,e")))
        assertEquals(listOf(PreeditMapping.Decoration(CorrectionKind.EXTRA,8,9)),PreeditMapping.decorations(frame("shengqii","sheng'qii","1|7,8,d,")))
    }
    @Test fun exactAbbreviationsAndAliasesAreNotReclassifiedFromTheirReading(){
        for((raw,reading) in listOf("n" to "nian","nb" to "nei bu","nv" to "nv","shenqi" to "sheng qi","nu" to "ni")){
            val f=EngineFrame(raw=raw,preedit=raw,candidates=listOf(Candidate("词",reading)),selectionEnd=raw.length,caret=raw.length,nativeCorrectionMetadata=true)
            assertTrue(PreeditMapping.decorations(f).isEmpty())
        }
    }
    @Test fun malformedOrStaleNativeDataCannotMarkUnrelatedText(){
        for(wire in listOf("1|999,1000,s,n","1|3,4,t,nb","1|3,4,s,b","1|3,3,d,","1|2,2,i,abc","1|0,1,s,\u001e"))
            assertTrue(CorrectionMetadata.decode(wire,"shebgqi").edits.isEmpty())
        val old=CorrectionMetadata.decode("1|3,4,s,n","shebgqi").edits.single()
        assertTrue(old.appliesTo("shebgqile"));assertFalse(old.appliesTo("shengqi"));assertFalse(old.appliesTo("xxshebgqi"))
    }
    @Test fun literalVAndEnglishRemainProtectedButRealFullSpellingMistapsCanBeUsed(){
        val f=frame("svijie","svi'jie","1|1,2,s,h")
        assertTrue(PreeditMapping.allowsChineseCandidate(f.raw,f.candidates.single()))
        assertFalse(PreeditMapping.allowsChineseCandidate("vscode",Candidate("词","",corrections=CorrectionMetadata.decode("0|0,1,s,c","vscode").edits)))
        for(raw in listOf("v","va","ve","java","vscode"))assertFalse(PreeditMapping.allowsChineseCandidate(raw,Candidate("词")))
        assertTrue(PreeditMapping.allowsChineseCandidate("nvhai",Candidate("女孩")))
    }
    @Test fun confirmedEditClassesIncludeOmissionsAndRepeatsWithoutSavingWords(){
        assertEquals("sbn",CorrectionMetadata.decode("1|3,4,s,n","shebgqi").edits.single().learningRule())
        assertEquals("ihe",CorrectionMetadata.decode("1|2,2,i,e","shngqi").edits.single().learningRule())
        assertEquals("dii",CorrectionMetadata.decode("1|7,8,d,","shengqii").edits.single().learningRule())
        assertEquals("ihs",CorrectionMetadata.decode("1|3,3,i,s","ni'hengqi").edits.single().learningRule())
        assertEquals("dss",CorrectionMetadata.decode("1|3,4,d,","ni'sshengqi").edits.single().learningRule())
        val habits=CorrectionHabits(now={1000L});assertTrue(habits.record(listOf("ihe","dii"),true))
        assertTrue(habits.boost("ihe")>0);assertEquals("",habits.nativeWeights(false))
    }
    @Test fun partialCrossJointAndRepeatChoicesLearnCanonicalSpellingOnlyAfterVerifiedCompletion(){
        val sequence=SelectedPhrase()
        val first=sequence.advance(1,"xhiuan",EngineFrame(raw="huan",commit="喜"),true,true,true,"xihuan")
        assertNotNull(first);assertFalse(first!!.complete)
        val complete=sequence.advance(1,"huan",EngineFrame(commit="欢"),true,true,true)
        assertEquals("喜欢",complete!!.text);assertEquals("xihuan",complete.spelling)
        sequence.advance(2,"shengqii",EngineFrame(raw="qii",commit="生"),true,true,true)
        val second=sequence.advance(2,"qii",EngineFrame(commit="气"),true,true,true,"qi")
        assertEquals("shengqi",second!!.spelling)
        assertNull(sequence.advance(3,"xhiuan",EngineFrame(raw="huan",commit="喜"),true,false,true,"xihuan"))
        assertFalse(sequence.pending)
    }
}

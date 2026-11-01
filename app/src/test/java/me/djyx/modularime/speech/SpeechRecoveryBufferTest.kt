package me.djyx.modularime.speech

import org.junit.Assert.*
import org.junit.Test

class SpeechRecoveryBufferTest {
    @Test fun currentRecordingTransfersOnceAndTheNextRecordingDoesNotInheritSamples(){
        val buffer=SpeechRecoveryBuffer(8)
        buffer.append(shortArrayOf(16384,-16384),2)
        assertArrayEquals(floatArrayOf(.5f,-.5f),buffer.take(),0f);assertNull(buffer.take())
        buffer.append(shortArrayOf(8192),1);assertArrayEquals(floatArrayOf(.25f),buffer.take(),0f)
    }
    @Test fun overflowAndCancellationNeverReturnAClaimedCompleteRecording(){
        val buffer=SpeechRecoveryBuffer(3);buffer.append(shortArrayOf(1,2),2);buffer.append(shortArrayOf(3,4),2)
        assertNull(buffer.take());buffer.append(shortArrayOf(5),1);buffer.clear();assertNull(buffer.take())
    }
    @Test fun recoveryOnlyExtendsAnExactPriorTranscriptAndCannotEraseConfirmedWords(){
        assertEquals("此前转写",SpeechRecoveryBuffer.preserve("此前转写",""))
        assertEquals("此前转写",SpeechRecoveryBuffer.preserve("此前转写","另外的话"))
        assertEquals("此前转写，恢复尾句",SpeechRecoveryBuffer.preserve("此前转写","此前转写，恢复尾句"))
        assertEquals("本地真实结果",SpeechRecoveryBuffer.preserve("","本地真实结果"))
    }
}

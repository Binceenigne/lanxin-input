package me.djyx.modularime

import android.text.Editable
import android.text.Selection
import android.text.SpannableStringBuilder
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ime.HandwritingSession
import me.djyx.modularime.ui.InkCanvas
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ObservedCommitTest {
    private class Editor(initial:String):BaseInputConnection(View(InstrumentationRegistry.getInstrumentation().targetContext),true){
        val content=SpannableStringBuilder(initial).apply {Selection.setSelection(this,length)}
        var reject=false;var ignore=false;var missing=false;var partial=false;var offset=0;var writes=0;var ignoreCompose=false;var snapshots=0
        var afterCommit:(()->Unit)?=null
        override fun getEditable():Editable=content
        override fun getExtractedText(request:ExtractedTextRequest?,flags:Int):ExtractedText=ExtractedText().apply {
            snapshots++
            text=if(missing)null else content.toString();startOffset=offset;partialStartOffset=if(partial)0 else -1;partialEndOffset=if(partial)0 else -1
            selectionStart=Selection.getSelectionStart(content);selectionEnd=Selection.getSelectionEnd(content)
        }
        override fun commitText(text:CharSequence?,newCursorPosition:Int):Boolean {
            writes++;if(reject)return false;if(ignore)return true
            val result=super.commitText(text,newCursorPosition);afterCommit?.invoke();return result
        }
        override fun setComposingText(text:CharSequence?,newCursorPosition:Int)=if(ignoreCompose)true else super.setComposingText(text,newCursorPosition)
        fun selection(start:Int,end:Int=start)=Selection.setSelection(content,start,end)
        fun value()=content.toString()
    }
    private fun onMain(block:()->Unit)=InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    @Test fun exactInsertionAndSelectedReplacementAreConfirmed()=onMain {
        val editor=Editor("甲乙");val writer=CommitController {editor}
        assertTrue(writer.commitObserved("金渐层").verified);assertEquals("甲乙金渐层",editor.value())
        editor.selection(0,2);assertTrue(writer.commitObserved("新").verified);assertEquals("新金渐层",editor.value())
        editor.selection(4,1);assertTrue(writer.commitObserved("词").verified);assertEquals("新词",editor.value())
    }
    @Test fun ordinaryCommitAcknowledgementsVerifyOnlyPossibleMatchesAndReuseOneBaseline()=onMain {
        val editor=Editor("");val writer=CommitController {editor}
        writer.selectionChanged(0,0)
        repeat(3){assertTrue(writer.commitChecked("a"))}
        assertEquals("Ordinary commits repeated the baseline IPC",1,editor.snapshots)
        assertTrue(writer.consumeCommitAck(1,1))
        assertTrue("The host cannot coalesce two queued acknowledgements",writer.consumeCommitAck(3,3))
        assertFalse("A consumed cursor acknowledgement was reusable",writer.consumeCommitAck(3,3))
        assertEquals("A consumed/nonmatching ACK triggered another host read",3,editor.snapshots)
        writer.forget();writer.selectionChanged(3,3)
        repeat(100){assertTrue(writer.commitChecked("a"))}
        assertFalse("Unbounded old cursor acknowledgements remained eligible",writer.consumeCommitAck(4,4))
        assertTrue("Overflow caused a host read on every commit",editor.snapshots<=5)
    }
    @Test fun ignoredOrTransformedDispatchCannotHideARealCursorMoveAtTheForecastPosition()=onMain {
        val editor=Editor("你好其他");editor.selection(0)
        val writer=CommitController {editor};writer.selectionChanged(0,0)
        editor.ignore=true;assertTrue("Unverifiable hosts must still receive ordinary writes",writer.commitChecked("你好"))
        editor.ignore=false;editor.selection(2)
        assertFalse("A true dispatch plus a coincident real caret move acquired commit ownership",writer.consumeCommitAck(2,2))
        assertEquals("你好其他",editor.value())
        writer.forget();editor.content.clear();editor.selection(0);writer.selectionChanged(0,0)
        editor.afterCommit={editor.content.replace(0,2,"您好");editor.selection(2)}
        assertTrue(writer.commitChecked("你好"))
        assertFalse("A same-length host transformation matched the claimed insertion",writer.consumeCommitAck(2,2))
    }
    @Test fun unreadableEditorsAndNonChineseFieldsKeepNormalWritesWithoutPerKeyProbes()=onMain {
        val editor=Editor("").apply {missing=true};val writer=CommitController {editor};writer.selectionChanged(0,0)
        repeat(12){assertTrue(writer.commitChecked("a"));assertFalse(writer.consumeCommitAck(it+1,it+1));writer.selectionChanged(it+1,it+1)}
        assertEquals("An unreadable editor was probed on every letter",1,editor.snapshots)
        assertEquals(12,editor.value().length)
        writer.forget();writer.trackCommitAcknowledgements(false);editor.missing=false
        val before=editor.snapshots
        repeat(12){assertTrue(writer.commitChecked("b"));writer.consumeCommitAck(it+13,it+13,verify=false);writer.selectionChanged(it+13,it+13)}
        assertEquals("Non-Chinese/private input added acknowledgement readback",before,editor.snapshots)
        assertEquals(24,editor.value().length)
    }
    @Test fun observedCommitReusesItsExistingSnapshotForAcknowledgementEvidence()=onMain {
        val editor=Editor("");val writer=CommitController {editor};writer.selectionChanged(0,0)
        assertTrue(writer.commitObserved("已选").verified)
        assertEquals("Observed commit added another baseline read",2,editor.snapshots)
        assertTrue(writer.consumeCommitAck(2,2));assertEquals(3,editor.snapshots)
    }
    @Test fun differentCursorConnectionAndPrivacyForgetCannotConsumeAnOldCommitAcknowledgement()=onMain {
        val editor=Editor("");var current:InputConnection=editor;val writer=CommitController {current}
        writer.selectionChanged(0,0);assertTrue(writer.commitChecked("字"))
        assertFalse(writer.consumeCommitAck(0,0))
        assertFalse("A real cursor move retained an old commit expectation",writer.consumeCommitAck(1,1))
        writer.forget();writer.selectionChanged(1,1);assertTrue(writer.commitChecked("字"))
        current=Editor("其他");assertFalse("An acknowledgement crossed InputConnection ownership",writer.consumeCommitAck(2,2))
        current=editor;writer.forget();writer.selectionChanged(2,2);assertTrue(writer.commitChecked("字"))
        writer.forgetCommitAcknowledgements();assertFalse("A privacy restart retained its old commit",writer.consumeCommitAck(3,3))
    }
    @Test fun rejectedWritesAndComposingReplacementsDoNotClaimOrdinaryCommitAcknowledgements()=onMain {
        val editor=Editor("");val writer=CommitController {editor};writer.selectionChanged(0,0)
        editor.reject=true;assertFalse(writer.commitChecked("字"));assertFalse(writer.consumeCommitAck(1,1))
        editor.reject=false;writer.forget();writer.selectionChanged(0,0)
        writer.compose("a");assertTrue(writer.commitChecked("字"))
        assertFalse("An English/handwriting composing replacement bypassed its separate checks",writer.consumeCommitAck(1,1))
    }
    @Test fun hostRejectionAndTrueButIgnoredWriteCannotBecomeSuccessfulAdoption()=onMain {
        val editor=Editor("原文");val writer=CommitController {editor}
        editor.reject=true;assertEquals(CommitController.ObservedCommit(false,false),writer.commitObserved("建议"));assertEquals("原文",editor.value())
        editor.reject=false;editor.ignore=true;assertEquals(CommitController.ObservedCommit(true,false),writer.commitObserved("建议"));assertEquals("原文",editor.value())
    }
    @Test fun unavailablePartialOrOffsetSnapshotsPermitInputWithoutLearning()=onMain {
        val editor=Editor("原文");val writer=CommitController {editor}
        editor.missing=true;assertEquals(CommitController.ObservedCommit(true,false),writer.commitObserved("建议"));editor.missing=false
        editor.partial=true;assertEquals(CommitController.ObservedCommit(true,false),writer.commitObserved("建议"));editor.partial=false
        editor.offset=10;assertEquals(CommitController.ObservedCommit(true,false),writer.commitObserved("建议"));assertEquals(3,editor.writes)
        assertEquals("原文建议建议建议",editor.value())
    }
    @Test fun changedConnectionUnrelatedMutationOrWrongFinalCaretFailsReadback()=onMain {
        val editor=Editor("原文");var current:InputConnection=editor;val writer=CommitController {current}
        editor.afterCommit={current=Editor("其他")};assertFalse(writer.commitObserved("建议").verified)
        current=editor;editor.afterCommit={editor.content.replace(0,2,"改文")};assertFalse(writer.commitObserved("下一句").verified)
        editor.afterCommit={editor.selection(0)};assertFalse(writer.commitObserved("再一句").verified)
    }
    @Test fun ownedComposingRangeCanBeReplacedButMovedCaretOrChangedTextCannot()=onMain {
        val editor=Editor("原文");val writer=CommitController {editor}
        writer.compose("旧字");writer.compose("旧词");assertTrue(writer.commitObserved("新词").verified);assertEquals("原文新词",editor.value())
        writer.compose("识别");editor.selection(1);assertFalse(writer.commitObserved("校对").verified)
        writer.finish();editor.selection(editor.content.length);writer.compose("识别")
        editor.selection(editor.content.length);editor.content.replace(editor.content.length-2,editor.content.length,"变更");editor.selection(editor.content.length)
        assertFalse(writer.commitObserved("校对").verified)
    }
    @Test fun ignoredComposingAndForeignCompositionCannotAcquireOwnership()=onMain {
        val first=Editor("原文");var current:InputConnection=first;val writer=CommitController {current}
        first.ignoreCompose=true;writer.compose("识别");assertFalse(writer.commitObserved("校对").verified)
        writer.forget();first.ignoreCompose=false;writer.compose("识别");current=Editor("原文识别");assertFalse(writer.commitObserved("校对").verified)
    }
    @Test fun handwritingPreservesRejectedPreviewAndCompletesSubmittedInputWithoutLearning()=onMain {
        val editor=Editor("原文");val writer=CommitController {editor};var canceled=0
        val canvas=InkCanvas(InstrumentationRegistry.getInstrumentation().targetContext,0,animateInk=false){}
        val session=HandwritingSession(writer,canvas){canceled++};session.preview("识别");assertTrue(canvas.hasPreview)
        editor.reject=true;assertEquals(CommitController.ObservedCommit(false,false),session.choose("校对"));assertTrue(canvas.hasPreview);assertEquals("原文识别",editor.value())
        editor.reject=false;editor.ignore=true;assertEquals(CommitController.ObservedCommit(true,false),session.choose("校对"));assertFalse(canvas.hasPreview)
        editor.ignore=false;writer.forget();editor.content.clear();editor.selection(0);session.preview("新字")
        assertTrue(session.choose("确认").verified);assertFalse(canvas.hasPreview);assertEquals("确认",editor.value());assertEquals(3,canceled)
    }
    @Test fun handwritingWakeConsumptionStillRemovesTheExistingPreview()=onMain {
        val editor=Editor("原文");val writer=CommitController {editor}
        val canvas=InkCanvas(InstrumentationRegistry.getInstrumentation().targetContext,0,animateInk=false){}
        val session=HandwritingSession(writer,canvas){};session.preview("小蓝")
        assertEquals(CommitController.ObservedCommit(true,false),session.choose(""));assertEquals("原文",editor.value());assertFalse(canvas.hasPreview)
    }
    @Test fun compositionKeepsOnlyOneInitialSnapshotUntilAnAdoptionNeedsVerification()=onMain {
        val editor=Editor("原文");val writer=CommitController {editor}
        writer.compose("a");assertEquals(1,editor.snapshots)
        for(text in listOf("ab","abc","abcd"))writer.compose(text)
        assertEquals(1,editor.snapshots);assertTrue(writer.commitObserved("已选").verified);assertEquals(3,editor.snapshots)
    }
    @Test fun handwritingStillSubmitsWhenEditorOffersNoExtractedText()=onMain {
        val editor=Editor("原文").apply {missing=true};val writer=CommitController {editor}
        val canvas=InkCanvas(InstrumentationRegistry.getInstrumentation().targetContext,0,animateInk=false){}
        val session=HandwritingSession(writer,canvas){};session.preview("识别")
        assertEquals(CommitController.ObservedCommit(true,false),session.choose("候选"));assertEquals("原文候选",editor.value());assertFalse(canvas.hasPreview)
    }
}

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
    @Test fun selectedAndWholeEditorTargetsReplaceOnlyWhenTheirCompleteSnapshotIsCurrent()=onMain {
        val editor=Editor("前文，原句。后文");val writer=CommitController {editor}
        editor.selection(3,6);val selected=writer.textTarget()!!;assertEquals("原句。",selected.text)
        assertTrue(writer.replaceTarget(selected,"新句。"));assertEquals("前文，新句。后文",editor.value())
        editor.selection(2);val all=writer.textTarget()!!;assertEquals(editor.value(),all.text)
        assertTrue(writer.replaceTarget(all,"整段润色"));assertEquals("整段润色",editor.value())
        val stale=writer.textTarget()!!;editor.content.append("已改");editor.selection(editor.content.length)
        assertFalse(writer.replaceTarget(stale,"不得覆盖"));assertEquals("整段润色已改",editor.value())
    }
    @Test fun directReplacementPreservesOriginalUntilTheFirstDeltaThenStreamsInsideItsRange()=onMain {
        val editor=Editor("前文：旧句子：后文");val writer=CommitController {editor}
        editor.selection(3,6);val target=writer.textTarget()!!
        assertTrue(writer.prepareStreamReplacement(target));assertEquals("前文：旧句子：后文",editor.value())
        assertTrue(writer.stream("新"));assertEquals("前文：新：后文",editor.value());assertTrue(writer.ownsStream())
        assertTrue(writer.stream("新句子"));assertEquals("前文：新句子：后文",editor.value())
        assertTrue(writer.finishStream());assertEquals("前文：新句子：后文",editor.value())
    }
    @Test fun streamingWholeEditorWorksFromAMiddleCaretAndStopsOnForeignPrefixChanges()=onMain {
        val editor=Editor("旧段落里有前后文");val writer=CommitController {editor};editor.selection(3)
        assertTrue(writer.prepareStreamReplacement(writer.textTarget()!!));assertTrue(writer.stream("新段落"))
        assertEquals("新段落",editor.value());assertTrue(writer.finishStream())
        editor.content.replace(0,editor.content.length,"前：旧：后");editor.selection(2,3)
        assertTrue(writer.prepareStreamReplacement(writer.textTarget()!!));assertTrue(writer.stream("新"))
        editor.content.replace(0,1,"外");editor.selection(3)
        assertFalse(writer.ownsStream());assertFalse(writer.stream("新的正文"));assertFalse(writer.finishStream())
        assertEquals("外：新：后",editor.value())
    }
    @Test fun unavailableAndChangedTargetsCannotAcquireStreamReplacementOwnership()=onMain {
        val editor=Editor("旧文本");val writer=CommitController {editor}
        editor.partial=true;assertNull(writer.textTarget());editor.partial=false
        val target=writer.textTarget()!!;assertTrue(writer.prepareStreamReplacement(target))
        editor.content.append("改动");editor.selection(editor.content.length)
        assertFalse(writer.stream("不得替换"));assertEquals("旧文本改动",editor.value())
        writer.cancelStreamReplacement();editor.missing=true;assertNull(writer.textTarget())
    }
    private class Editor(initial:String):BaseInputConnection(View(InstrumentationRegistry.getInstrumentation().targetContext),true){
        val content=SpannableStringBuilder(initial).apply {Selection.setSelection(this,length)}
        var reject=false;var ignore=false;var missing=false;var partial=false;var fallbackUnavailable=false;var offset=0;var writes=0;var ignoreCompose=false;var rejectCompose=false;var snapshots=0
        var afterCommit:(()->Unit)?=null
        override fun getEditable():Editable=content
        override fun getSurroundingText(beforeLength:Int,afterLength:Int,flags:Int)=if(fallbackUnavailable)null else super.getSurroundingText(beforeLength,afterLength,flags)
        override fun getTextBeforeCursor(length:Int,flags:Int)=if(fallbackUnavailable)null else super.getTextBeforeCursor(length,flags)
        override fun getTextAfterCursor(length:Int,flags:Int)=if(fallbackUnavailable)null else super.getTextAfterCursor(length,flags)
        override fun getExtractedText(request:ExtractedTextRequest?,flags:Int):ExtractedText=ExtractedText().apply {
            snapshots++
            text=if(missing)null else content.toString();startOffset=offset;partialStartOffset=if(partial)0 else -1;partialEndOffset=if(partial)0 else -1
            selectionStart=Selection.getSelectionStart(content);selectionEnd=Selection.getSelectionEnd(content)
        }
        override fun commitText(text:CharSequence?,newCursorPosition:Int):Boolean {
            writes++;if(reject)return false;if(ignore)return true
            val result=super.commitText(text,newCursorPosition);afterCommit?.invoke();return result
        }
        override fun setComposingText(text:CharSequence?,newCursorPosition:Int)=when {
            rejectCompose->false
            ignoreCompose->true
            else->super.setComposingText(text,newCursorPosition)
        }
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
    @Test fun repeatedBrowserNotificationsNeedAnAlreadyObservedInsertionAndUnchangedContent()=onMain {
        val editor=Editor("");var current:InputConnection=editor;val writer=CommitController {current}
        writer.selectionChanged(0,0);assertTrue(writer.commitChecked("我"))
        assertFalse("An unobserved dispatch acquired duplicate notification ownership",writer.acknowledgesRepeatedNativeSelection(1,1))
        assertTrue(writer.consumeCommitAck(1,1));writer.selectionChanged(1,1)
        assertFalse("The receipt itself became reusable",writer.consumeCommitAck(1,1))
        assertTrue("A verified duplicate notification erased native spelling",writer.acknowledgesRepeatedNativeSelection(1,1))
        writer.selectionChanged(0,0) // A stale initialization notification can arrive out of order.
        assertFalse(writer.acknowledgesRepeatedNativeSelection(0,0))
        assertTrue("Old selection metadata overruled current native insertion evidence",writer.acknowledgesRepeatedNativeSelection(1,1))
        editor.content.replace(0,1,"他");editor.selection(1)
        assertFalse("A same-length foreign edit borrowed duplicate notification proof",writer.acknowledgesRepeatedNativeSelection(1,1))
        writer.forget();editor.content.clear();editor.selection(0);writer.selectionChanged(0,0)
        assertTrue(writer.commitChecked("我"));assertTrue(writer.consumeCommitAck(1,1));writer.selectionChanged(1,1)
        current=Editor("我")
        assertFalse("A new editor borrowed duplicate notification proof",writer.acknowledgesRepeatedNativeSelection(1,1))
        current=editor;writer.forgetCommitAcknowledgements()
        assertFalse("Privacy reset retained duplicate notification proof",writer.acknowledgesRepeatedNativeSelection(1,1))
    }
    @Test fun asynchronousBrowserReadbackCannotReanchorTheNextPreeditBeforeItsPendingCommit()=onMain {
        val editor=Editor("");val pending=java.util.ArrayDeque<()->Unit>()
        val async=object:android.view.inputmethod.InputConnectionWrapper(editor,false){
            override fun commitText(text:CharSequence?,newCursorPosition:Int):Boolean {val frozen=text?.toString();pending.addLast {editor.commitText(frozen,newCursorPosition)};return true}
            override fun setComposingText(text:CharSequence?,newCursorPosition:Int):Boolean {val frozen=text?.toString();pending.addLast {editor.setComposingText(frozen,newCursorPosition)};return true}
            override fun finishComposingText():Boolean {pending.addLast {editor.finishComposingText()};return true}
        }
        val writer=CommitController {async};writer.selectionChanged(0,0)
        writer.compose("wo'ai'ni");while(pending.isNotEmpty())pending.removeFirst().invoke()
        assertTrue(writer.commitChecked("我"));writer.compose("ai'ni");writer.compose("ai'nin")
        assertEquals("wo'ai'ni",editor.value())
        pending.removeFirst().invoke();assertEquals("我",editor.value())
        assertTrue("A stale readback erased the preceding commit receipt",writer.consumeCommitAck(1,1));writer.selectionChanged(1,1)
        while(pending.isNotEmpty())pending.removeFirst().invoke()
        assertEquals("我ai'nin",editor.value())
        assertTrue("The next preedit was anchored in the stale old spelling",writer.consumeCompositionAck(6,6,1,6))
        assertTrue(writer.acknowledgesRepeatedNativeSelection(1,1))
        assertNotNull(writer.prepareNativeRestart(7,7))
    }
    @Test fun nativeCommitReceiptWaitsForLateReadbackWithoutClaimingVerification()=onMain {
        val editor=Editor("");var unavailable=false;var delayed:(()->Unit)?=null
        val async=object:android.view.inputmethod.InputConnectionWrapper(editor,false){
            override fun commitText(text:CharSequence?,newCursorPosition:Int):Boolean {val frozen=text?.toString();delayed={editor.commitText(frozen,newCursorPosition)};return true}
            override fun getExtractedText(request:ExtractedTextRequest?,flags:Int)=if(unavailable)null else super.getExtractedText(request,flags)
            override fun getSurroundingText(beforeLength:Int,afterLength:Int,flags:Int)=if(unavailable)null else super.getSurroundingText(beforeLength,afterLength,flags)
            override fun getTextBeforeCursor(length:Int,flags:Int)=if(unavailable)null else super.getTextBeforeCursor(length,flags)
            override fun getTextAfterCursor(length:Int,flags:Int)=if(unavailable)null else super.getTextAfterCursor(length,flags)
        }
        val writer=CommitController {async};writer.selectionChanged(0,0);assertTrue(writer.commitChecked("我"))
        assertFalse(writer.consumeCommitAck(1,1));assertTrue("Old pre-dispatch readback destroyed a pending native receipt",writer.nativeAcknowledgementPending)
        unavailable=true;assertFalse(writer.consumeCommitAck(1,1));assertTrue(writer.nativeAcknowledgementPending)
        unavailable=false;delayed!!.invoke();assertTrue(writer.consumeCommitAck(1,1));assertFalse(writer.nativeAcknowledgementPending)
    }
    @Test fun browserRestartCanRestoreOnlyTheOwnedTailDroppedAfterAProvenCommit()=onMain {
        val editor=Editor("");val pending=java.util.ArrayDeque<()->Unit>()
        val old=object:android.view.inputmethod.InputConnectionWrapper(editor,false){
            override fun setComposingText(text:CharSequence?,newCursorPosition:Int):Boolean {val frozen=text?.toString();pending.addLast {editor.setComposingText(frozen,newCursorPosition)};return true}
        }
        var current:InputConnection=old;val writer=CommitController {current};writer.selectionChanged(0,0)
        writer.compose("wo'ai'ni");pending.removeFirst().invoke();assertTrue(writer.commitChecked("我"));writer.compose("ai'ni")
        assertEquals("我",editor.value());pending.clear() // The old Chromium connection discarded that dispatch.
        current=android.view.inputmethod.InputConnectionWrapper(editor,false)
        val restart=writer.prepareNativeRestart(8,8)
        assertNotNull("The surviving committed prefix lost its pending native tail",restart)
        assertTrue(writer.resumeNativeRestart(restart!!));assertEquals("我ai'ni",editor.value())
        assertTrue(writer.consumeCommitAck(1,1))
        writer.finish();writer.forget();editor.content.clear();editor.selection(0);current=old;writer.selectionChanged(0,0)
        writer.compose("wo'ai'ni");pending.removeFirst().invoke();assertTrue(writer.commitChecked("我"));writer.compose("ai'ni");pending.clear()
        editor.content.replace(0,1,"他");editor.selection(1);current=android.view.inputmethod.InputConnectionWrapper(editor,false)
        assertNull("Foreign text licensed restoration of a dropped native tail",writer.prepareNativeRestart(1,1));assertEquals("他",editor.value())
    }
    @Test fun browserRestartCanRestoreAnUncommittedFirstPreeditOnlyAtItsUnchangedBase()=onMain {
        val editor=Editor("前文");var discard=true
        val delayed=object:android.view.inputmethod.InputConnectionWrapper(editor,false){
            override fun setComposingText(text:CharSequence?,newCursorPosition:Int)=if(discard)true else super.setComposingText(text,newCursorPosition)
        }
        val writer=CommitController {delayed};writer.selectionChanged(2,2);writer.compose("w")
        val restart=writer.prepareNativeRestart(2,2);assertNotNull(restart);discard=false
        assertTrue(writer.resumeNativeRestart(restart!!));assertEquals("前文w",editor.value())
        writer.finish();writer.forget();editor.content.replace(0,editor.content.length,"前文");editor.selection(2);discard=true
        writer.selectionChanged(2,2);writer.compose("w");editor.content.replace(0,1,"外")
        assertNull(writer.prepareNativeRestart(2,2));assertEquals("外文",editor.value())
    }
    @Test fun unreadableEditorsAndNonChineseFieldsKeepNormalWritesWithoutPerKeyProbes()=onMain {
        val editor=Editor("").apply {missing=true;fallbackUnavailable=true};val writer=CommitController {editor};writer.selectionChanged(0,0)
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
    @Test fun rejectedWritesNeverClaimAcknowledgementsButAProvenComposingCommitDoes()=onMain {
        val editor=Editor("");val writer=CommitController {editor};writer.selectionChanged(0,0)
        editor.reject=true;assertFalse(writer.commitChecked("字"));assertFalse(writer.consumeCommitAck(1,1))
        editor.reject=false;writer.forget();writer.selectionChanged(0,0)
        writer.compose("a");assertTrue(writer.commitChecked("字"))
        assertTrue("The actual owned composing replacement lost its commit evidence",writer.consumeCommitAck(1,1))
    }
    @Test fun delayedCompositionAckProvesTheLatestSpanWithNoPerLetterReadback()=onMain {
        val editor=Editor("原文");val writer=CommitController {editor}
        writer.compose("n");writer.compose("ni")
        assertEquals("Each preedit letter reread the whole editor",1,editor.snapshots)
        assertFalse(writer.consumeCompositionAck(4,4,2,4+1))
        assertFalse(writer.consumeCompositionAck(0,0,-1,-1))
        assertEquals("A nonmatching callback queried host content",1,editor.snapshots)
        assertTrue("A delayed n ACK erased the newer ni span",writer.consumeCompositionAck(3,3,2,3))
        assertEquals("原文ni",editor.value());assertEquals("ni",writer.composing)
        assertEquals(2,editor.snapshots)
        assertTrue("The coalesced latest composing ACK was not consumable",writer.consumeCompositionAck(4,4,2,4))
        assertFalse("A consumed composing ACK could be reused",writer.consumeCompositionAck(4,4,2,4))
        assertEquals(3,editor.snapshots)
    }
    @Test fun sameLengthForeignCompositionCannotAcquireAnOldRangeAcknowledgement()=onMain {
        val editor=Editor("原文");val writer=CommitController {editor}
        writer.compose("n");writer.compose("ni")
        // The host keeps exactly the claimed range and caret while replacing its contents.
        editor.setComposingText("xy",1)
        assertFalse("Range equality hid a same-length host replacement",writer.consumeCompositionAck(3,3,2,3))
        assertEquals("原文xy",editor.value());assertEquals(2,editor.snapshots)
        assertFalse("A failed proof retained another ACK for the foreign span",writer.consumeCompositionAck(4,4,2,4))
        assertEquals(2,editor.snapshots)
    }
    @Test fun ignoredAndRejectedComposingDispatchesRemainUnprovenWithoutBlockingNormalWrites()=onMain {
        for(ignored in listOf(false,true)){
            val editor=Editor("").apply {ignoreCompose=ignored;rejectCompose=!ignored}
            val writer=CommitController {editor};writer.compose("n");writer.compose("ni")
            assertFalse("Dispatch acceptance was mistaken for a composing write",writer.consumeCompositionAck(1,1,0,1))
            assertEquals("",editor.value())
            assertTrue("An unverifiable composition blocked a normal write",writer.commitChecked("字"))
            assertEquals("字",editor.value())
        }
    }
    @Test fun incompleteReadbackAndChangedConnectionCannotProveAComposingRange()=onMain {
        for(unavailable in listOf("missing","partial","offset")){
            val editor=Editor("");val writer=CommitController {editor};writer.compose("n");writer.compose("ni")
            editor.fallbackUnavailable=true
            when(unavailable){"missing"->editor.missing=true;"partial"->editor.partial=true;else->editor.offset=10}
            assertFalse("Incomplete host content proved a composing span",writer.consumeCompositionAck(1,1,0,1))
            assertEquals("ni",editor.value())
        }
        val first=Editor("");val second=Editor("ni");var current:InputConnection=first
        val writer=CommitController {current};writer.compose("n");writer.compose("ni");current=second
        assertFalse(writer.consumeCompositionAck(1,1,0,1));assertEquals(0,second.snapshots)
    }
    @Test fun menuOnlyPreeditDoesNotReadHostTextForUnrelatedSelectionCallbacks()=onMain {
        val editor=Editor("正文");val writer=CommitController {editor}
        repeat(32){writer.compose("");assertFalse(writer.consumeCompositionAck(2,2,-1,-1))}
        assertEquals("Menu-only input added host IPC",0,editor.snapshots)
        assertEquals("正文",editor.value())
    }
    @Test fun aPriorCommitAckNeedsAnIntactLatestOwnedComposition()=onMain {
        val editor=Editor("");val writer=CommitController {editor}
        writer.compose("nihao");assertTrue(writer.commitChecked("你好"));writer.compose("n");writer.compose("ni")
        assertTrue("The next owned preedit hid an earlier real commit ACK",writer.consumeCommitAck(2,2))
        assertEquals("你好ni",editor.value())
        writer.finish();writer.forget();editor.content.clear();editor.selection(0)
        writer.compose("nihao");assertTrue(writer.commitChecked("你好"));writer.compose("n");writer.compose("ni")
        editor.setComposingText("xy",1)
        assertFalse("A foreign composing replacement borrowed an earlier commit proof",writer.consumeCommitAck(2,2))
        assertFalse(writer.consumeCompositionAck(3,3,2,3));assertEquals("你好xy",editor.value())
    }
    @Test fun hostRejectionAndTrueButIgnoredWriteCannotBecomeSuccessfulAdoption()=onMain {
        val editor=Editor("原文");val writer=CommitController {editor}
        editor.reject=true;assertEquals(CommitController.ObservedCommit(false,false),writer.commitObserved("建议"));assertEquals("原文",editor.value())
        editor.reject=false;editor.ignore=true;assertEquals(CommitController.ObservedCommit(true,false),writer.commitObserved("建议"));assertEquals("原文",editor.value())
    }
    @Test fun verifiedFragmentsKeepAContiguousTailAcrossHostPreeditReplacement()=onMain {
        val editor=Editor("原文");val writer=CommitController {editor}
        assertTrue(writer.commitObserved("我").verified)
        val first=writer.confirmedWordTail("我")!!
        writer.compose("ai'ni");assertTrue(writer.commitObserved("爱").verified)
        val second=writer.confirmedWordTail("我爱",first,1)!!
        writer.compose("ni");assertTrue(writer.commitObserved("你").verified)
        assertNotNull(writer.confirmedWordTail("我爱你",second,1));assertEquals("原文我爱你",editor.value())
    }
    @Test fun fragmentTailsRejectForeignContentConnectionsGapsAndUnavailableProof()=onMain {
        val first=Editor("");var current:InputConnection=first;val writer=CommitController {current}
        assertTrue(writer.commitObserved("我").verified);val anchor=writer.confirmedWordTail("我")!!
        first.content.replace(0,1,"他");assertTrue(writer.commitObserved("爱").verified)
        assertNull(writer.confirmedWordTail("我爱",anchor,1))
        current=Editor("我");assertTrue(writer.commitObserved("爱").verified)
        assertNull(writer.confirmedWordTail("我爱",anchor,1))
        current=first;first.content.replace(0,first.content.length,"我 ");first.selection(first.content.length)
        assertTrue(writer.commitObserved("爱").verified);assertNull(writer.confirmedWordTail("我 爱",anchor,1))
        first.partial=true;assertNull(writer.confirmedWordTail("爱"));first.partial=false
        first.selection(0,1);assertNull(writer.confirmedWordTail("爱"))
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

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
import me.djyx.modularime.core.EditorContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class GhostCommitTest {
    @Test fun finalizedDictationExpressionsReplaceOnlyTheirVerifiedAsyncTail(){
        val ready=CountDownLatch(1);var accepted=false;lateinit var editor:Editor
        onMain {
            val raw="今天开心。谢谢！";editor=Editor("前：$raw：后");editor.selection(2+raw.length)
            val context=EditorContext.capture(editor.value(),0,2+raw.length,2+raw.length,true)!!
            val connection=AsyncCompletionConnection(editor);val writer=CommitController {connection}
            writer.replaceTailContextual(raw,"今天开心。😊谢谢！🙏",context,{true}){accepted=it;ready.countDown()}
        }
        assertTrue(ready.await(3,TimeUnit.SECONDS))
        onMain {assertTrue(accepted);assertEquals("前：今天开心。😊谢谢！🙏：后",editor.value());assertEquals(1,editor.commits)}
    }
    @Test fun aRightSideEditBetweenAsyncSelectionAndExpressionWritePreservesAllForeignText(){
        val ready=CountDownLatch(1);var accepted=true;lateinit var editor:Editor
        onMain {
            val raw="今天开心。";editor=Editor("前：$raw：后");editor.selection(2+raw.length)
            val context=EditorContext.capture(editor.value(),0,2+raw.length,2+raw.length,true)!!
            val connection=AsyncCompletionConnection(editor)
            connection.afterSelection={connection.afterSelection=null;editor.content.replace(editor.content.length-1,editor.content.length,"改")}
            val writer=CommitController {connection}
            writer.replaceTailContextual(raw,"今天开心。😊",context,{true}){accepted=it;ready.countDown()}
        }
        assertTrue(ready.await(3,TimeUnit.SECONDS))
        onMain {assertFalse(accepted);assertEquals("前：今天开心。：改",editor.value());assertEquals(0,editor.commits)}
    }
    @Test fun stoppingAnAsyncExpressionStepBeforeCommitRestoresItsCaretAndKeepsTheRawWords(){
        val ready=CountDownLatch(1);var accepted=true;lateinit var editor:Editor
        onMain {
            val raw="今天开心。";editor=Editor("前：$raw：后");editor.selection(2+raw.length);var allowed=true
            val context=EditorContext.capture(editor.value(),0,2+raw.length,2+raw.length,true)!!
            val connection=AsyncCompletionConnection(editor)
            connection.afterSelection={connection.afterSelection=null;allowed=false}
            val writer=CommitController {connection}
            writer.replaceTailContextual(raw,"今天开心。😊",context,{allowed}){accepted=it;ready.countDown()}
        }
        assertTrue(ready.await(3,TimeUnit.SECONDS))
        onMain {assertFalse(accepted);assertEquals("前：今天开心。：后",editor.value());assertEquals(7,Selection.getSelectionEnd(editor.content));assertEquals(0,editor.commits)}
    }
    @Test fun streamAcceptsTheWideWritingLimitAndRejectsOverflowWithoutClipping()=onMain {
        val editor=Editor("前文");val writer=CommitController {editor};val text="甲".repeat(me.djyx.modularime.core.AiContracts.MAX_WRITE_CHARS)
        assertTrue(writer.stream(text));assertEquals("前文"+text,editor.value())
        assertFalse(writer.stream(text+"乙"));assertEquals("前文"+text,editor.value());assertTrue(writer.finishStream())
    }
    @Test fun aRefusedSelectedSnapshotRestoresOnlyTheActuallyObservedOriginalSelection()=onMain {
        if(android.os.Build.VERSION.SDK_INT<31)return@onMain
        val raw="今天开心。";val editor=Editor("前：$raw：后").apply {nullSelectedSnapshot=true};editor.selection(2+raw.length)
        val expected=EditorContext.capture(editor.value(),0,2+raw.length,2+raw.length,true)!!;val writer=CommitController {editor}
        var accepted=true;writer.replaceTailContextual(raw,"今天开心。😊",expected,{true}){accepted=it}
        assertFalse(accepted);assertEquals(7,Selection.getSelectionStart(editor.content));assertEquals(7,Selection.getSelectionEnd(editor.content))
        assertEquals("前：今天开心。：后",editor.value());writer.commit("新");assertEquals("前：今天开心。新：后",editor.value())
    }
    @Test fun failedExpressionVerificationCannotRestoreACaretOverAForeignEdit()=onMain {
        val raw="今天开心。";val editor=Editor("前：$raw：后");editor.selection(2+raw.length)
        val expected=EditorContext.capture(editor.value(),0,2+raw.length,2+raw.length,true)!!;val writer=CommitController {editor}
        editor.afterSelect={editor.afterSelect=null;editor.content.replace(editor.content.length-1,editor.content.length,"改")}
        var accepted=true;writer.replaceTailContextual(raw,"今天开心。😊",expected,{true}){accepted=it}
        assertFalse(accepted);assertEquals("前：今天开心。：改",editor.value());assertEquals(2,Selection.getSelectionStart(editor.content));assertEquals(7,Selection.getSelectionEnd(editor.content));assertEquals(0,editor.commits)
    }
    @Test fun changedRightHandTextCannotBecomeANewCompletionAnchorOrContextualCommit()=onMain {
        val editor=Editor("前文旧后文");editor.selection(2);val writer=CommitController {editor}
        val expected=EditorContext.capture(editor.value(),0,2,2,true)!!
        editor.content.replace(2,5,"新后文");editor.selection(2)
        var shown=true
        writer.previewCompletion("建议",true,{true},expected){shown=it}
        assertFalse(shown);assertFalse(writer.hasGhost);assertEquals(0,editor.compositions)
        assertFalse(writer.commitObserved("建议",expected).submitted)
        assertEquals(0,editor.commits);assertEquals("前文新后文",editor.value())
    }
    @Test fun asynchronousPreviewChecksTheRequestedRightHandContextBeforeWriting(){
        val ready=CountDownLatch(1);var shown=true;lateinit var editor:Editor
        onMain {
            editor=Editor("前文旧后文");editor.selection(2)
            val expected=EditorContext.capture(editor.value(),0,2,2,true)!!
            editor.content.replace(2,5,"新后文");editor.selection(2)
            val connection=AsyncCompletionConnection(editor);val writer=CommitController {connection}
            writer.previewCompletion("建议",true,{true},expected){shown=it;ready.countDown()}
        }
        assertTrue(ready.await(3,TimeUnit.SECONDS))
        onMain {assertFalse(shown);assertEquals(0,editor.compositions);assertEquals("前文新后文",editor.value())}
    }
    @Test fun requestedStreamingWritesProgressivelyAndStopKeepsTheWrittenText(){
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val editor=Editor("原文：");val writer=CommitController {editor}
            assertTrue(writer.stream("周三"));assertEquals("原文：周三",editor.value())
            assertTrue(writer.consumeStreamAck(5,5))
            assertTrue(writer.stream("周三下午一起吃炸鸡吧！"));assertEquals("原文：周三下午一起吃炸鸡吧！",editor.value())
            assertTrue(writer.consumeStreamAck(3,5)) // A delayed acknowledgement of our own replacement selection.
            assertTrue(writer.finishStream());assertFalse(writer.hasGhost)
            assertEquals("原文：周三下午一起吃炸鸡吧！",editor.value());assertEquals("",writer.composing)
        }
    }
    @Test fun streamingRefusesChangedEditorAndNeverDeletesUserEdits(){
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val first=Editor("A");val second=Editor("B");var owner:InputConnection=first
            val writer=CommitController {owner};assertTrue(writer.stream("邀请"))
            first.content.replace(0,1,"用户改动");first.selection(0)
            assertFalse(writer.consumeStreamAck(3,3));assertFalse(writer.stream("邀请朋友"))
            assertFalse(writer.finishStream());assertEquals("用户改动邀请",first.value())
            owner=second;assertTrue(writer.stream("新位置"));owner=first
            assertFalse(writer.stream("不能串框"));assertFalse(writer.finishStream())
            assertEquals("B新位置",second.value());assertEquals("用户改动邀请",first.value())
        }
    }
    @Test fun visualCompletionAndRequestedStreamCannotTakeOverEachOthersOwnership(){
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val editor=Editor("原文");val writer=CommitController {editor}
            assertTrue(writer.ghost("未采用"));assertFalse(writer.stream("不能覆盖"));assertEquals("原文",editor.value())
            assertTrue(writer.discardGhost());assertTrue(writer.stream("主动写作"));assertFalse(writer.ghost("普通补全"))
            assertTrue(writer.finishStream());assertEquals("原文主动写作",editor.value())
        }
    }
    @Test fun movingTheCaretStopsStreamingAndReleasesOnlyItsOwnComposition()=onMain {
        val editor=Editor("原文");val writer=CommitController {editor}
        assertTrue(writer.stream("主动写作"));editor.selection(1)
        assertFalse(writer.consumeStreamAck(6,6));assertFalse(writer.finishStream());assertFalse(writer.hasGhost)
        assertEquals("原文主动写作",editor.value());assertEquals(-1,BaseInputConnection.getComposingSpanStart(editor.content))
        assertEquals(1,Selection.getSelectionEnd(editor.content));writer.commit("新输入")
        assertEquals("原新输入文主动写作",editor.value())
    }
    @Test fun longClipboardCommitsAllTextWithoutSplittingSurrogatePairs(){
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val editor=Editor("prefix");val writer=CommitController {editor}
            val text="甲".repeat(8191)+"😊"+"多行\n内容".repeat(7000)
            assertTrue(writer.commitChecked(text));assertEquals("prefix"+text,editor.content.toString())
            assertTrue(editor.commits>1)
            editor.rejectCommit=true;assertFalse(writer.commitChecked("不应写入"));assertEquals("prefix"+text,editor.content.toString())
        }
    }
    private class Editor(initial:String) : BaseInputConnection(
        View(InstrumentationRegistry.getInstrumentation().targetContext), true
    ) {
        val content=SpannableStringBuilder(initial).apply {Selection.setSelection(this,length)}
        var rejectSelection=false
        var ignoreSelection=false
        var rejectCommit=false
        var ignoreCommit=false
        var rejectComposing=false
        var ignoreComposing=false
        var rejectFinish=false
        var nullSnapshot=false
        var nullSelectedSnapshot=false
        var afterSelect:(()->Unit)?=null
        var afterFinish:(()->Unit)?=null
        var commits=0
        var deletions=0
        var finishes=0
        var compositions=0
        override fun getEditable():Editable=content
        override fun getExtractedText(request:ExtractedTextRequest?,flags:Int):ExtractedText=ExtractedText().apply {
            text=if(nullSnapshot||nullSelectedSnapshot&&Selection.getSelectionStart(content)!=Selection.getSelectionEnd(content))null else content.toString()
            startOffset=0
            partialStartOffset=-1;partialEndOffset=-1
            selectionStart=Selection.getSelectionStart(content);selectionEnd=Selection.getSelectionEnd(content)
        }
        override fun setSelection(start:Int,end:Int):Boolean = when {
            rejectSelection->false
            ignoreSelection->true
            else->super.setSelection(start,end).also {if(start!=end)afterSelect?.invoke()}
        }
        override fun commitText(text:CharSequence?,newCursorPosition:Int):Boolean {
            commits++
            if(ignoreCommit)return true
            return !rejectCommit && super.commitText(text,newCursorPosition)
        }
        override fun setComposingText(text:CharSequence?,newCursorPosition:Int):Boolean {
            compositions++
            if(ignoreComposing)return true
            return !rejectComposing && super.setComposingText(text,newCursorPosition)
        }
        override fun finishComposingText():Boolean {
            finishes++
            if(rejectFinish)return false
            val result=super.finishComposingText()
            afterFinish?.also {afterFinish=null}?.invoke()
            return result
        }
        override fun deleteSurroundingText(beforeLength:Int,afterLength:Int):Boolean {
            deletions++
            return super.deleteSurroundingText(beforeLength,afterLength)
        }
        fun selection(start:Int,end:Int=start){Selection.setSelection(content,start,end)}
        fun value()=content.toString()
    }
    private fun onMain(block:()->Unit)=InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    @Test fun legacyCompositionIsExplicitlyOptInAndStillSupportsRevisionAndAcceptance()=onMain {
        val editor=Editor("前文");val writer=CommitController {editor}
        assertTrue(writer.ghost("建议",true));assertTrue(writer.hasHostGhost)
        assertEquals("前文建议",editor.value());assertEquals("前文",writer.context(100))
        assertTrue(writer.ghost("修订",true));assertEquals("前文修订",editor.value())
        assertFalse(writer.ghost("不能混入视觉模式"))
        assertTrue(writer.acceptGhost());assertFalse(writer.hasGhost);assertEquals("前文修订",editor.value())
        assertTrue(writer.ghost("新建议"));assertFalse(writer.hasHostGhost)
        assertEquals("前文修订",editor.value());assertTrue(writer.discardGhost())
    }
    @Test fun hostGhostAcknowledgementChecksObservedOwnerCaretAndTheWholeAnchor()=onMain {
        val editor=Editor("前文");val writer=CommitController {editor}
        assertTrue(writer.ghost("建议",true));assertTrue(writer.ownsHostGhostAck(4,4))
        val writes=Triple(editor.commits,editor.compositions,editor.finishes)
        repeat(3){assertTrue(writer.ownsHostGhostAck(4,4))}
        assertEquals(writes,Triple(editor.commits,editor.compositions,editor.finishes))
        editor.selection(1);assertFalse(writer.ownsHostGhostAck(4,4))
        editor.selection(4);assertFalse(writer.ownsHostGhostAck(3,3))
        editor.content.replace(0,1,"改");assertFalse(writer.ownsHostGhostAck(4,4))
    }
    @Test fun hostGhostAcknowledgementRejectsEqualLengthForeignReplacementAndAnotherConnection()=onMain {
        val editor=Editor("前文");var owner:InputConnection=editor;val writer=CommitController {owner}
        assertTrue(writer.ghost("建议",true));assertTrue(writer.ownsHostGhostAck(4,4))
        editor.content.replace(2,4,"改字");editor.selection(4)
        assertFalse(writer.ownsHostGhostAck(4,4))
        editor.content.replace(2,4,"建议");editor.selection(4)
        owner=Editor("前文建议");assertFalse(writer.ownsHostGhostAck(4,4))
    }
    @Test fun asyncCompletionRequiresKnownNativeOffsetsBeforeDispatchAndObservedTextBeforeReady(){
        val ready=CountDownLatch(1);lateinit var editor:Editor;lateinit var writer:CommitController;var shown=false
        onMain {
            editor=Editor("前文");val connection=AsyncCompletionConnection(editor);writer=CommitController {connection}
            assertFalse(writer.ghost("建议",true));assertEquals(0,editor.compositions)
            writer.previewCompletion("建议",true,{true}){shown=it;ready.countDown()}
            assertTrue(writer.hasPendingCompletion);assertFalse(writer.hasHostGhost);assertEquals("前文",editor.value())
        }
        assertTrue(ready.await(3,TimeUnit.SECONDS))
        onMain {assertTrue(shown);assertTrue(writer.hasHostGhost);assertFalse(writer.hasPendingCompletion);assertEquals("前文建议",editor.value())}
    }
    @Test fun anUnknownNativeOffsetCannotBeGuessedFromTextOrSelection(){
        val ready=CountDownLatch(1);lateinit var editor:Editor;lateinit var writer:CommitController;var shown=true
        onMain {
            editor=Editor("前文");val connection=AsyncCompletionConnection(editor).apply {nativeOffsetUnknown=true};writer=CommitController {connection}
            writer.previewCompletion("建议",true,{true}){shown=it;ready.countDown()}
        }
        assertTrue(ready.await(3,TimeUnit.SECONDS))
        onMain {assertFalse(shown);assertFalse(writer.hasGhost);assertEquals("前文",editor.value());assertEquals(0,editor.compositions)}
    }
    @Test fun asyncCancellationNeverDeletesAForeignEqualLengthReplacement(){
        val ready=CountDownLatch(1);val cancelled=CountDownLatch(1);lateinit var editor:Editor;lateinit var writer:CommitController;var cleared=true
        onMain {
            editor=Editor("前文");val connection=AsyncCompletionConnection(editor);writer=CommitController {connection}
            writer.previewCompletion("建议",true,{true}){ready.countDown()}
        }
        assertTrue(ready.await(3,TimeUnit.SECONDS))
        onMain {
            assertTrue(writer.hasHostGhost);editor.content.replace(2,4,"改字");editor.selection(4)
            writer.cancelCompletionPreview {cleared=it;cancelled.countDown()}
        }
        assertTrue(cancelled.await(3,TimeUnit.SECONDS))
        onMain {assertFalse(cleared);assertFalse(writer.hasGhost);assertEquals("前文改字",editor.value());assertEquals(0,editor.commits)}
    }
    @Test fun changingTheOwnerDuringAsyncPreparationWritesNeitherEditor(){
        val ready=CountDownLatch(1);lateinit var first:Editor;lateinit var second:Editor;var shown=true
        onMain {
            first=Editor("甲");second=Editor("乙");var owner:InputConnection=AsyncCompletionConnection(first)
            val writer=CommitController {owner};writer.previewCompletion("建议",true,{true}){shown=it;ready.countDown()}
            owner=AsyncCompletionConnection(second)
        }
        assertTrue(ready.await(3,TimeUnit.SECONDS))
        onMain {assertFalse(shown);assertEquals("甲",first.value());assertEquals("乙",second.value());assertEquals(0,first.compositions+second.compositions)}
    }
    @Test fun legacyDiscardStillVerifiesOwnedRangeAndNeverDeletesAnotherSelection()=onMain {
        val editor=Editor("甲乙");val writer=CommitController {editor}
        assertTrue(writer.ghost("建议",true));editor.selection(0,1);editor.rejectSelection=true
        assertFalse(writer.discardGhost());assertEquals("甲乙建议",editor.value());assertEquals(0,editor.commits)
        editor.rejectSelection=false;assertTrue(writer.discardGhost());assertEquals("甲乙",editor.value())
        assertEquals(0,Selection.getSelectionStart(editor.content));assertEquals(1,Selection.getSelectionEnd(editor.content))
    }

    @Test fun previewUpdatesStayOutsideHostUntilExplicitAcceptance()=onMain {
        val editor=Editor("前文");val writer=CommitController {editor}
        assertTrue(writer.ghost("第一段"));assertTrue(writer.ghost("第一段修订"))
        assertEquals("前文",editor.value());assertEquals("",writer.composing)
        assertEquals("前文",writer.context(100));assertEquals(2,Selection.getSelectionStart(editor.content))
        assertEquals(0,editor.commits);assertEquals(0,editor.compositions);assertEquals(0,editor.finishes)
        assertTrue(writer.hasGhost);assertTrue(writer.acceptGhost())
        assertEquals("前文第一段修订",editor.value());assertFalse(writer.hasGhost)
        assertFalse(writer.acceptGhost());assertEquals(1,editor.commits)
    }
    @Test fun hostSendReadsOnlyUserTextEvenBeforeAnyImeCallback()=onMain {
        val editor=Editor("你好");val writer=CommitController {editor}
        assertTrue(writer.ghost("，今天怎么样"))
        val sent=editor.value() // Host click reads immediately, before selection/finish callbacks.
        editor.content.clear();editor.selection(0)
        assertEquals("你好",sent);assertFalse(writer.acceptGhost());assertFalse(writer.hasGhost)
        assertEquals("",editor.value());assertEquals(0,editor.commits)
    }
    @Test fun cancellationAndGenericFinishNeverMutateTextOrSelection()=onMain {
        val editor=Editor("甲乙");val writer=CommitController {editor}
        assertTrue(writer.ghost("建议"));editor.selection(0,1)
        editor.rejectSelection=true;editor.rejectFinish=true;editor.rejectCommit=true
        assertTrue(writer.discardGhost());assertEquals("甲乙",editor.value())
        assertEquals(0,Selection.getSelectionStart(editor.content));assertEquals(1,Selection.getSelectionEnd(editor.content))
        editor.selection(2);assertTrue(writer.ghost("建议"));writer.finish()
        assertFalse(writer.hasGhost);assertEquals("甲乙",editor.value())
        assertEquals(0,editor.commits);assertEquals(0,editor.compositions);assertEquals(0,editor.finishes)
    }
    @Test fun changedCaretSameLengthEditOrConnectionRejectsAcceptance()=onMain {
        val old=Editor("前文");var current:InputConnection=old;val writer=CommitController {current}
        assertTrue(writer.ghost("建议"));old.selection(1);assertFalse(writer.acceptGhost())
        old.selection(2);assertTrue(writer.ghost("建议"));old.content.replace(0,2,"改文");old.selection(2)
        assertFalse(writer.acceptGhost());assertEquals("改文",old.value())
        assertTrue(writer.ghost("建议"));val fresh=Editor("改文");current=fresh
        assertFalse(writer.acceptGhost());assertEquals("改文",fresh.value());assertEquals(0,fresh.commits)
        assertEquals(0,old.commits)
    }
    @Test fun staleStreamingUpdatesDoNotChangeAnyEditor()=onMain {
        val editor=Editor("前文");val writer=CommitController {editor}
        assertTrue(writer.ghost("建议"));editor.selection(1)
        assertFalse(writer.ghost("新建议"));assertTrue(writer.discardGhost())
        assertEquals("前文",editor.value());assertEquals(0,editor.commits)
    }
    @Test fun finishMutationAndRejectedOrIgnoredCommitAreNotAccepted()=onMain {
        val editor=Editor("前文");val writer=CommitController {editor}
        assertTrue(writer.ghost("建议"));editor.rejectCommit=true
        assertFalse(writer.acceptGhost());assertTrue(writer.hasGhost);assertEquals("前文",editor.value())
        editor.rejectCommit=false;editor.ignoreCommit=true
        assertFalse(writer.acceptGhost());assertTrue(writer.hasGhost);assertEquals("前文",editor.value())
        editor.ignoreCommit=false;editor.afterFinish={editor.content.replace(0,2,"改文");editor.selection(2)}
        val count=editor.commits;assertFalse(writer.acceptGhost());assertFalse(writer.hasGhost)
        assertEquals(count,editor.commits);assertEquals("改文",editor.value())
    }
    @Test fun missingSnapshotOrExistingCompositionCannotBecomeGhost()=onMain {
        val editor=Editor("原文").apply {nullSnapshot=true};val writer=CommitController {editor}
        assertFalse(writer.ghost("建议"));assertFalse(writer.replaceTail("原文","修改"))
        editor.selection(0,2);assertFalse(writer.replaceSelected("原文","修改"))
        assertEquals(0,editor.commits);assertEquals(0,editor.compositions)
        editor.nullSnapshot=false;editor.selection(2);writer.compose("word")
        assertFalse(writer.ghost(" suggestion"));assertEquals("原文word",editor.value())
    }
    @Test fun tailReplacementIsAtomicWhenHostRejectsCommit()=onMain {
        val editor=Editor("前文错别子");val writer=CommitController {editor}
        editor.rejectCommit=true
        assertFalse(writer.replaceTail("错别子","错别字"))
        assertEquals("前文错别子",editor.value())
        assertEquals(0,editor.deletions)
        editor.rejectCommit=false
        assertTrue(writer.replaceTail("错别子","错别字"))
        assertEquals("前文错别字",editor.value())
    }

    @Test fun tailReplacementStopsOnSelectionFailureOrStaleText()=onMain {
        val editor=Editor("前文错别子");val writer=CommitController {editor}
        editor.rejectSelection=true
        assertFalse(writer.replaceTail("错别子","错别字"))
        assertEquals("前文错别子",editor.value());assertEquals(0,editor.commits)
        editor.rejectSelection=false
        assertFalse(writer.replaceTail("不同文字","修改"))
        editor.selection(0,2)
        assertFalse(writer.replaceTail("错别子","修改"))
        assertEquals(0,editor.commits)
    }

    @Test fun selectedReplacementUsesSameConnectionAndRechecksAfterFinish()=onMain {
        val editor=Editor("前错误后");val writer=CommitController {editor}
        editor.selection(3,1)
        assertEquals("错误",writer.selected())
        editor.rejectCommit=true
        assertFalse(writer.replaceSelected("错误","正确"))
        assertEquals("前错误后",editor.value())
        editor.rejectCommit=false
        assertTrue(writer.replaceSelected("错误","正确"))
        assertEquals("前正确后",editor.value())
        editor.selection(1,3)
        editor.afterFinish={editor.content.replace(1,3,"变动");editor.selection(1,3)}
        val commits=editor.commits
        assertFalse(writer.replaceSelected("正确","其他"))
        assertEquals("前变动后",editor.value());assertEquals(commits,editor.commits)
    }

}

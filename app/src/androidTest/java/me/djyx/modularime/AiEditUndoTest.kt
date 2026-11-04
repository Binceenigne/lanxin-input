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
import me.djyx.modularime.core.EditorContext
import me.djyx.modularime.ime.CommitController
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Synthetic editor text only; no network, user inputs or persistent edit history. */
@RunWith(AndroidJUnit4::class)
class AiEditUndoTest {
    private fun main(block:()->Unit)=InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private class Editor(text:String):BaseInputConnection(View(InstrumentationRegistry.getInstrumentation().targetContext),true){
        val content=SpannableStringBuilder(text).apply {Selection.setSelection(this,length)}
        var reject=false;var ignore=false;var partial=false;var unavailable=false;var afterSelect:(()->Unit)?=null
        override fun getEditable():Editable=content
        override fun getExtractedText(r:ExtractedTextRequest?,flags:Int)=if(unavailable)null else ExtractedText().apply {
            text=content.toString();startOffset=0;partialStartOffset=-1;partialEndOffset=if(partial)content.length else -1
            selectionStart=Selection.getSelectionStart(content);selectionEnd=Selection.getSelectionEnd(content)
        }
        override fun setSelection(start:Int,end:Int)=super.setSelection(start,end).also {if(start!=end)afterSelect?.invoke()}
        override fun commitText(text:CharSequence?,position:Int)=if(reject)false else if(ignore)true else super.commitText(text,position)
        fun select(start:Int,end:Int=start){Selection.setSelection(content,start,end)}
        fun value()=content.toString()
    }
    private fun undo(writer:CommitController,id:Long):Boolean {var value:Boolean?=null;writer.undoAiEdit(id){value=it};return value?:error("Expected synchronous fixture")}

    @Test fun agentPartialReplacementRestoresWholeOriginalAndItsCaretOnUndo()=main {
        val editor=Editor("前原文后原文尾");editor.select(2);val writer=CommitController {editor};var id=0L;writer.onAiEditCompleted={id=it.id}
        writer.agentTarget({true}){target->assertNotNull(target);writer.agentReplace(target!!,4,6,"新😊",{true}){ok->assertTrue(ok)}}
        assertEquals("前原文后新😊尾",editor.value());assertTrue(id>0);assertTrue(undo(writer,id));assertEquals("前原文后原文尾",editor.value());assertEquals(2,Selection.getSelectionEnd(editor.content))
    }
    @Test fun agentMovementDoesNotWriteTextAndForeignChangesRejectItsOldTarget()=main {
        val editor=Editor("原文😊尾");val writer=CommitController {editor}
        writer.agentTarget({true}){target->
            assertNotNull(target);writer.agentSelection(target!!,2,valid={true}){assertTrue(it)}
            assertEquals(2,Selection.getSelectionEnd(editor.content));assertEquals("原文😊尾",editor.value())
            writer.agentReplace(target,0,2,"不应覆盖",{true}){assertFalse(it)}
        }
        assertEquals("原文😊尾",editor.value())
    }
    @Test fun asynchronousAgentEditVerifiesReadbackBeforePublishingUndo(){
        val finished=CountDownLatch(1);lateinit var editor:Editor;var ok=false;var id=0L
        main {editor=Editor("原文尾");editor.select(3);val connection=AsyncCompletionConnection(editor);val writer=CommitController {connection};writer.onAiEditCompleted={id=it.id}
            writer.agentTarget({true}){target->assertNotNull(target);writer.agentReplace(target!!,0,2,"新文",{true}){ok=it;finished.countDown()}}
        }
        assertTrue(finished.await(5,TimeUnit.SECONDS));main {assertTrue(ok);assertTrue(id>0);assertEquals("新文尾",editor.value())}
    }
    @Test fun rejectedAgentReplacementRestoresOnlyItsTemporarySelection()=main {
        val editor=Editor("原文与尾");editor.select(4);editor.reject=true;val writer=CommitController {editor}
        writer.agentTarget({true}){target->writer.agentReplace(target!!,0,2,"拒绝",{true}){assertFalse(it)}}
        assertEquals("原文与尾",editor.value());assertEquals(4,Selection.getSelectionStart(editor.content));assertEquals(4,Selection.getSelectionEnd(editor.content))
    }
    @Test fun ordinaryTypingDoesNotNotifyButAiInsertionUndoesOnlyItsOwnText()=main {
        val editor=Editor("前：后");editor.select(2);val writer=CommitController {editor};val edits=mutableListOf<CommitController.AiEdit>()
        writer.onAiEditCompleted={edits+=it};writer.commit("普");assertTrue(edits.isEmpty())
        assertTrue(writer.commitObserved("AI😊",aiEdit=true).verified);assertEquals(1,edits.size);assertFalse(edits.single().replacement)
        assertTrue(undo(writer,edits.single().id));assertEquals("前：普后",editor.value());assertEquals(3,Selection.getSelectionEnd(editor.content))
        assertFalse(undo(writer,edits.single().id))
    }
    @Test fun selectedReplacementRestoresOriginalTextAndReversedSelection()=main {
        val editor=Editor("前：原来文字：后");editor.select(6,2);val writer=CommitController {editor};var edit:CommitController.AiEdit?=null
        writer.onAiEditCompleted={edit=it};assertTrue(writer.commitObserved("新😊",aiEdit=true).verified)
        assertTrue(edit!!.replacement);assertEquals("前：新😊：后",editor.value());assertTrue(undo(writer,edit!!.id))
        assertEquals("前：原来文字：后",editor.value());assertEquals(6,Selection.getSelectionStart(editor.content));assertEquals(2,Selection.getSelectionEnd(editor.content))
    }
    @Test fun wholeEditorPolishPreservesItsOriginalCaretOnUndo()=main {
        val editor=Editor("完整原文");editor.select(1);val writer=CommitController {editor};var edit:CommitController.AiEdit?=null
        writer.onAiEditCompleted={edit=it};assertTrue(writer.replaceTarget(writer.textTarget()!!,"润色后"));assertTrue(edit!!.replacement)
        assertTrue(undo(writer,edit!!.id));assertEquals("完整原文",editor.value());assertEquals(1,Selection.getSelectionEnd(editor.content))
    }
    @Test fun streamingNotifiesOnceAtActualFinishAndUndoRestoresThePreStreamSelection()=main {
        val editor=Editor("前原文后");editor.select(1,3);val writer=CommitController {editor};val edits=mutableListOf<CommitController.AiEdit>()
        writer.onAiEditCompleted={edits+=it};assertTrue(writer.prepareStreamReplacement(writer.textTarget()!!))
        assertTrue(writer.stream("第"));assertTrue(writer.stream("第一段\n第二段😊"));assertTrue(edits.isEmpty());assertTrue(writer.finishStream());assertEquals(1,edits.size)
        assertTrue(undo(writer,edits.single().id));assertEquals("前原文后",editor.value());assertEquals(1,Selection.getSelectionStart(editor.content));assertEquals(3,Selection.getSelectionEnd(editor.content))
    }
    @Test fun stoppedStreamAndUnacceptedGhostNeverClaimCompletion()=main {
        val editor=Editor("原文");val writer=CommitController {editor};var count=0;writer.onAiEditCompleted={count++}
        assertTrue(writer.ghost("灰字",false));assertEquals(0,count);assertTrue(writer.discardGhost());assertTrue(writer.ghost("组合灰字",true));assertTrue(writer.discardGhost());assertEquals(0,count)
        assertTrue(writer.stream("未完成"));assertTrue(writer.finishStream(completed=false));assertEquals(0,count)
    }
    @Test fun bothAcceptedCompletionModesHaveReversibleInsertion()=main {
        for(composing in listOf(false,true)){
            val editor=Editor("前后");editor.select(1);val writer=CommitController {editor};var edit:CommitController.AiEdit?=null;writer.onAiEditCompleted={edit=it}
            assertTrue(writer.ghost("补全",composing));assertNull(edit);assertTrue(writer.acceptGhost());assertNotNull(edit)
            assertTrue(undo(writer,edit!!.id));assertEquals("前后",editor.value())
        }
    }
    @Test fun contextualPhraseAndSpeechDecorationAlsoNotifyAndRestore()=main {
        val editor=Editor("今天好开心。");val writer=CommitController {editor};var edit:CommitController.AiEdit?=null;writer.onAiEditCompleted={edit=it}
        var result=false;val context=EditorContext.capture(editor.value(),0,editor.content.length,editor.content.length,true)!!
        writer.replaceTailContextual("好开心。","好开心。😊",context,{true}){result=it};assertTrue(result);assertTrue(edit!!.replacement)
        assertTrue(undo(writer,edit!!.id));assertEquals("今天好开心。",editor.value())
        val next=EditorContext.capture(editor.value(),0,editor.content.length,editor.content.length,true)!!
        writer.commitContextual("一起去玩",next,{true}){result=it.verified};assertTrue(result);assertFalse(edit!!.replacement)
        assertTrue(undo(writer,edit!!.id));assertEquals("今天好开心。",editor.value())
    }
    @Test fun handwritingAiReplacementKeepsTheRecognizedOriginalForUndo()=main {
        val editor=Editor("前");val writer=CommitController {editor};writer.compose("合");var edit:CommitController.AiEdit?=null;writer.onAiEditCompleted={edit=it}
        assertTrue(writer.commitObserved("喝",aiEdit=true).submitted);assertTrue(edit!!.replacement);assertTrue(undo(writer,edit!!.id));assertEquals("前合",editor.value())
    }
    @Test fun anyForeignEditOrMovedCaretOrDifferentOwnerRefusesUndo()=main {
        for(kind in 0..2){
            val editor=Editor("原文");var owner:InputConnection=editor;val writer=CommitController {owner};var id=0L;writer.onAiEditCompleted={id=it.id};writer.commitObserved("补全",aiEdit=true)
            when(kind){0->editor.content.replace(0,1,"改");1->editor.select(0);2->owner=Editor(editor.value())}
            val before=editor.value();assertFalse(undo(writer,id));assertEquals(before,editor.value())
        }
    }
    @Test fun anEditBetweenUndoSelectionAndWriteIsNeverOverwritten()=main {
        val editor=Editor("原文");val writer=CommitController {editor};var id=0L;writer.onAiEditCompleted={id=it.id};writer.commitObserved("补全",aiEdit=true)
        editor.afterSelect={editor.content.replace(0,1,"改")};assertFalse(undo(writer,id));assertEquals("改文补全",editor.value())
    }
    @Test fun refusedAndUnobservedWritesCannotClaimSuccessfulUndo()=main {
        for(ignore in listOf(false,true)){
            val editor=Editor("原文");val writer=CommitController {editor};var id=0L;writer.onAiEditCompleted={id=it.id};writer.commitObserved("补全",aiEdit=true)
            if(ignore)editor.ignore=true else editor.reject=true
            assertFalse(undo(writer,id));assertEquals("原文补全",editor.value());assertEquals(editor.content.length,Selection.getSelectionEnd(editor.content))
        }
    }
    @Test fun expiryAndNewEditorSessionDiscardUndoWhileInternalDraftCloseCanPreserveIt()=main {
        val editor=Editor("前文");val writer=CommitController {editor};var id=0L;writer.onAiEditCompleted={id=it.id}
        writer.commitObserved("甲",aiEdit=true);writer.forget(preserveAiUndo=true);assertTrue(undo(writer,id))
        writer.commitObserved("乙",aiEdit=true);writer.expireAiUndo(id);assertFalse(undo(writer,id))
        writer.commitObserved("丙",aiEdit=true);writer.forget();assertFalse(undo(writer,id))
    }
    @Test fun aLongUnicodeOriginalIsRestoredInBinderSafeChunks()=main {
        val original="甲".repeat(8191)+"😊\n"+"长文".repeat(6000)
        val editor=Editor(original);val writer=CommitController {editor};var id=0L;writer.onAiEditCompleted={id=it.id}
        assertTrue(writer.prepareStreamReplacement(writer.textTarget()!!));assertTrue(writer.stream("简短正文"));assertTrue(writer.finishStream())
        assertTrue(undo(writer,id));assertEquals(original,editor.value());assertEquals(original.length,Selection.getSelectionEnd(editor.content))
    }
    @Test fun asyncAcceptedGhostUndoesAfterRealHostReadback(){
        val shown=CountDownLatch(1);val accepted=CountDownLatch(1);val undone=CountDownLatch(1);lateinit var editor:Editor;lateinit var writer:CommitController;var id=0L
        main {
            editor=Editor("前后");editor.select(1);val connection=AsyncCompletionConnection(editor);writer=CommitController {connection};writer.onAiEditCompleted={id=it.id}
            writer.previewCompletion("补全😊",true,{true}){assertTrue(it);shown.countDown()}
        }
        assertTrue(shown.await(4,TimeUnit.SECONDS));main {assertEquals(0L,id);writer.acceptCompletionPreview {assertTrue(it);accepted.countDown()}}
        assertTrue(accepted.await(4,TimeUnit.SECONDS));main {assertTrue(id>0);writer.undoAiEdit(id){assertTrue(it);undone.countDown()}}
        assertTrue(undone.await(4,TimeUnit.SECONDS));main {assertEquals("前后",editor.value());assertEquals(1,Selection.getSelectionEnd(editor.content))}
    }
    @Test fun asyncVoiceExpressionUndoRestoresTheOriginalDictation(){
        val replaced=CountDownLatch(1);val undone=CountDownLatch(1);lateinit var editor:Editor;lateinit var writer:CommitController;var id=0L
        main {
            editor=Editor("开心。尾");editor.select(3);val connection=AsyncCompletionConnection(editor);writer=CommitController {connection};writer.onAiEditCompleted={id=it.id}
            val context=EditorContext.capture(editor.value(),0,3,3,true)!!
            writer.replaceTailContextual("开心。","开心。😊",context,{true}){assertTrue(it);replaced.countDown()}
        }
        assertTrue(replaced.await(4,TimeUnit.SECONDS));main {writer.undoAiEdit(id){assertTrue(it);undone.countDown()}}
        assertTrue(undone.await(4,TimeUnit.SECONDS));main {assertEquals("开心。尾",editor.value());assertEquals(3,Selection.getSelectionEnd(editor.content))}
    }
    @Test fun asyncAdoptedResultRecordsOnlyAfterTheHostWriteAndSurvivesInternalDraftClosure(){
        val completed=CountDownLatch(1);val undone=CountDownLatch(1);lateinit var editor:Editor;lateinit var writer:CommitController;var id=0L
        main {
            editor=Editor("原文尾");editor.select(2);val connection=AsyncCompletionConnection(editor).apply {cachedSnapshotValid=true}
            writer=CommitController {connection};writer.onAiEditCompleted={id=it.id;completed.countDown()}
            val result=writer.commitObserved("采用😊",aiEdit=true);assertTrue(result.submitted);assertFalse(result.verified);assertEquals(0L,id)
            writer.forget(preserveAiUndo=true)
        }
        assertTrue(completed.await(4,TimeUnit.SECONDS));main {assertEquals("原文采用😊尾",editor.value());writer.undoAiEdit(id){assertTrue(it);undone.countDown()}}
        assertTrue(undone.await(4,TimeUnit.SECONDS));main {assertEquals("原文尾",editor.value());assertEquals(2,Selection.getSelectionEnd(editor.content))}
    }
    @Test fun sessionChangeBeforeAnAsyncWriteReadbackCannotPublishAnOldUndo(){
        val observed=CountDownLatch(1);var notifications=0;lateinit var editor:Editor
        main {
            editor=Editor("原文");val connection=AsyncCompletionConnection(editor).apply {cachedSnapshotValid=true};val writer=CommitController {connection}
            writer.onAiEditCompleted={notifications++};writer.commitObserved("采用",aiEdit=true);writer.forget()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({observed.countDown()},120)
        }
        assertTrue(observed.await(3,TimeUnit.SECONDS));main {assertEquals(0,notifications);assertEquals("原文采用",editor.value())}
    }
}

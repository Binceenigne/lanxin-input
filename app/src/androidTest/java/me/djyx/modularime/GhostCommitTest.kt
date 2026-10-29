package me.djyx.modularime

import android.graphics.Color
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
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GhostCommitTest {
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
        var afterFinish:(()->Unit)?=null
        var commits=0
        var deletions=0
        var finishes=0
        var compositions=0
        override fun getEditable():Editable=content
        override fun getExtractedText(request:ExtractedTextRequest?,flags:Int):ExtractedText=ExtractedText().apply {
            text=if(nullSnapshot)null else content.toString()
            startOffset=0
            partialStartOffset=-1;partialEndOffset=-1
            selectionStart=Selection.getSelectionStart(content);selectionEnd=Selection.getSelectionEnd(content)
        }
        override fun setSelection(start:Int,end:Int):Boolean = when {
            rejectSelection->false
            ignoreSelection->true
            else->super.setSelection(start,end)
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

    @Test fun ghostUpdatesOnlyItsSegmentAndExplicitAcceptanceKeepsIt()=onMain {
        val editor=Editor("前文");val writer=CommitController {editor}
        assertTrue(writer.ghost("第一段",Color.GRAY))
        assertEquals("前文第一段",editor.value())
        assertTrue(writer.ghost("第一段修订",Color.GRAY))
        assertEquals("前文第一段修订",editor.value())
        assertTrue(writer.hasGhost)
        assertTrue(writer.acceptGhost())
        assertFalse(writer.hasGhost)
        assertEquals("",writer.composing)
        assertEquals("前文第一段修订",editor.value())
    }

    @Test fun discardPreservesUnrelatedSelectionAndText()=onMain {
        val editor=Editor("甲乙");val writer=CommitController {editor}
        assertTrue(writer.ghost("建议",Color.GRAY))
        editor.selection(0,1)
        assertTrue(writer.discardGhost())
        assertEquals("甲乙",editor.value())
        assertEquals(0,Selection.getSelectionStart(editor.content))
        assertEquals(1,Selection.getSelectionEnd(editor.content))
        assertFalse(writer.hasGhost)
    }

    @Test fun rejectedSelectionNeverDeletesTheCurrentUserSelection()=onMain {
        val editor=Editor("甲乙");val writer=CommitController {editor}
        assertTrue(writer.ghost("建议",Color.GRAY))
        editor.selection(0,1);editor.rejectSelection=true
        assertFalse(writer.discardGhost())
        assertEquals("甲乙建议",editor.value())
        assertEquals(0,editor.commits)
        assertTrue(writer.hasGhost)
        editor.rejectSelection=false
        assertTrue(writer.discardGhost())
        assertEquals("甲乙",editor.value())
    }

    @Test fun hostIgnoringSelectionCannotCauseDeletionElsewhere()=onMain {
        val editor=Editor("甲乙");val writer=CommitController {editor}
        assertTrue(writer.ghost("建议",Color.GRAY))
        editor.selection(0,1);editor.ignoreSelection=true
        assertFalse(writer.discardGhost())
        assertEquals("甲乙建议",editor.value())
        assertEquals(0,editor.commits)
    }

    @Test fun cancellationAfterConnectionSwitchNeverTouchesNewEditor()=onMain {
        val old=Editor("前文");val fresh=Editor("前文建议")
        var current:InputConnection=old
        val writer=CommitController {current}
        assertTrue(writer.ghost("建议",Color.GRAY))
        current=fresh
        assertFalse(writer.ghost("另一段",Color.GRAY))
        assertFalse(writer.discardGhost())
        assertEquals("前文建议",fresh.value())
        assertEquals(0,fresh.commits);assertEquals(0,fresh.finishes);assertEquals(0,fresh.compositions)
        assertFalse(writer.hasGhost)
    }

    @Test fun changedCaretOrRangeRejectsFurtherGhostUpdates()=onMain {
        val editor=Editor("前文");val writer=CommitController {editor}
        assertTrue(writer.ghost("建议",Color.GRAY))
        editor.selection(1)
        assertFalse(writer.ghost("新建议",Color.GRAY))
        assertEquals("前文建议",editor.value())
        editor.content.replace(2,4,"自填");editor.selection(4)
        assertFalse(writer.ghost("新建议",Color.GRAY))
        assertFalse(writer.discardGhost())
        assertEquals("前文自填",editor.value())
    }

    @Test fun hostEndingCompositionDoesNotDuplicateNextGhostDelta()=onMain {
        val editor=Editor("前文");val writer=CommitController {editor}
        assertTrue(writer.ghost("建议",Color.GRAY))
        editor.finishComposingText()
        assertTrue(writer.ghost("修订",Color.GRAY))
        assertEquals("前文修订",editor.value())
    }

    @Test fun failedGhostUpdatePreservesOwnershipForSafeRemoval()=onMain {
        val editor=Editor("前文");val writer=CommitController {editor}
        assertTrue(writer.ghost("建议",Color.GRAY))
        editor.rejectComposing=true
        assertFalse(writer.ghost("修订",Color.GRAY))
        assertTrue(writer.hasGhost)
        editor.rejectComposing=false
        assertTrue(writer.discardGhost())
        assertEquals("前文",editor.value())
    }

    @Test fun missingExtractedTextFailsWithoutHostWrites()=onMain {
        val editor=Editor("原文").apply {nullSnapshot=true}
        val writer=CommitController {editor}
        assertFalse(writer.ghost("建议",Color.GRAY))
        assertFalse(writer.replaceTail("原文","修改"))
        editor.selection(0,2)
        assertFalse(writer.replaceSelected("原文","修改"))
        assertEquals("原文",editor.value())
        assertEquals(0,editor.commits);assertEquals(0,editor.compositions)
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

    @Test fun acceptanceRequiresUnchangedCaretAndSuccessfulFinish()=onMain {
        val editor=Editor("前文");val writer=CommitController {editor}
        assertTrue(writer.ghost("建议",Color.GRAY))
        editor.selection(1)
        assertFalse(writer.acceptGhost());assertTrue(writer.hasGhost)
        editor.selection(editor.content.length);editor.rejectFinish=true
        assertFalse(writer.acceptGhost());assertTrue(writer.hasGhost)
        editor.rejectFinish=false
        assertTrue(writer.acceptGhost());assertFalse(writer.hasGhost)
    }

    @Test fun remoteStyleDispatchSuccessWithoutMutationIsNotReportedAsSuccess()=onMain {
        val editor=Editor("前文");val writer=CommitController {editor}
        editor.ignoreComposing=true
        assertFalse(writer.ghost("建议",Color.GRAY))
        assertEquals("前文",editor.value());assertFalse(writer.hasGhost)
        editor.ignoreComposing=false
        assertTrue(writer.ghost("建议",Color.GRAY))
        editor.ignoreCommit=true
        assertFalse(writer.discardGhost())
        assertTrue(writer.hasGhost);assertEquals("前文建议",editor.value())
        editor.ignoreCommit=false
        assertTrue(writer.discardGhost())
        editor.ignoreCommit=true
        assertFalse(writer.replaceTail("前文","改文"))
        assertEquals("前文",editor.value())
        editor.selection(0,2)
        assertFalse(writer.replaceSelected("前文","改文"))
        assertEquals("前文",editor.value())
    }

    @Test fun genericFinishNeverAcceptsAnUnapprovedGhost()=onMain {
        val editor=Editor("前文");val writer=CommitController {editor}
        assertTrue(writer.ghost("建议",Color.GRAY))
        editor.rejectSelection=true
        writer.finish()
        assertTrue(writer.hasGhost)
        assertEquals("前文建议",editor.value())
        editor.rejectSelection=false
        writer.finish()
        assertFalse(writer.hasGhost);assertEquals("前文",editor.value())
    }
}

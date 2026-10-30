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
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** The gesture may remove only the exact observed space inserted by its own first tap. */
@RunWith(AndroidJUnit4::class)
class SpaceTapOwnershipTest {
    private class Editor(initial:String):BaseInputConnection(View(InstrumentationRegistry.getInstrumentation().targetContext),true){
        val text=SpannableStringBuilder(initial).apply {Selection.setSelection(this,length)}
        var ignore=false;var partial=false;var missing=false;var deletes=0
        override fun getEditable():Editable=text
        override fun getExtractedText(request:ExtractedTextRequest?,flags:Int)=if(missing)null else ExtractedText().apply {
            this.text=this@Editor.text.toString();startOffset=0;partialStartOffset=if(partial)0 else -1;partialEndOffset=if(partial)0 else -1
            selectionStart=Selection.getSelectionStart(this@Editor.text);selectionEnd=Selection.getSelectionEnd(this@Editor.text)
        }
        override fun commitText(value:CharSequence?,newCursorPosition:Int)=if(ignore)true else super.commitText(value,newCursorPosition)
        override fun deleteSurroundingText(beforeLength:Int,afterLength:Int):Boolean {deletes++;return super.deleteSurroundingText(beforeLength,afterLength)}
        fun caret(value:Int)=Selection.setSelection(text,value)
    }
    private fun main(block:()->Unit)=InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    @Test fun recognizedDoubleTapConsumesExactlyItsOwnExtraSpaceOnce()=main {
        val editor=Editor("已有文字  ");val writer=CommitController {editor}
        assertTrue(writer.commitTapSpace(101));assertEquals("已有文字   ",editor.text.toString())
        assertTrue(writer.consumeTapSpace(101));assertEquals("已有文字  ",editor.text.toString())
        assertFalse(writer.consumeTapSpace(101));assertEquals(1,editor.deletes)
    }
    @Test fun foreignChangesMovedCaretAndDifferentConnectionNeverLoseText()=main {
        val editor=Editor("前文");var current:InputConnection=editor;val writer=CommitController {current}
        writer.commitTapSpace(201);editor.text.append("外部");editor.caret(editor.text.length)
        assertFalse(writer.consumeTapSpace(201));assertEquals("前文 外部",editor.text.toString());assertEquals(0,editor.deletes)
        writer.commitTapSpace(202);editor.caret(1);assertFalse(writer.consumeTapSpace(202));assertEquals(0,editor.deletes)
        editor.caret(editor.text.length);writer.commitTapSpace(203)
        val other=Editor(editor.text.toString());current=other
        assertFalse(writer.consumeTapSpace(203));assertEquals(0,other.deletes)
    }
    @Test fun partialMissingIgnoredAndSelectedWritesCannotAcquireSpaceOwnership()=main {
        for(kind in listOf("partial","missing","ignored","selected")){
            val editor=Editor("前文");val writer=CommitController {editor}
            when(kind){"partial"->editor.partial=true;"missing"->editor.missing=true;"ignored"->editor.ignore=true;else->Selection.setSelection(editor.text,0,2)}
            assertTrue(writer.commitTapSpace(301));val after=editor.text.toString()
            assertFalse(writer.consumeTapSpace(301));assertEquals(after,editor.text.toString());assertEquals(0,editor.deletes)
        }
    }
    @Test fun wrongTokenAndSubsequentTypingFailClosed()=main {
        val editor=Editor("前文");val writer=CommitController {editor}
        writer.commitTapSpace(401);assertFalse(writer.consumeTapSpace(400));assertFalse(writer.consumeTapSpace(401));assertEquals("前文 ",editor.text.toString())
        writer.commitTapSpace(402);writer.compose("新")
        assertFalse(writer.consumeTapSpace(402));assertEquals("前文  新",editor.text.toString());assertEquals(0,editor.deletes)
    }
}

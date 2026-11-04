package me.djyx.modularime

import android.text.Editable
import android.text.Selection
import android.text.SpannableStringBuilder
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ime.EditorTextProtocol
import me.djyx.modularime.ime.EditorTextSnapshot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Fixed synthetic content, actual Android InputConnection operations. */
@RunWith(AndroidJUnit4::class)
class EditorTextProtocolTest {
    @Test fun unusedEndOffsetsDoNotRejectACompleteNativeCommit(){
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for(unusedEnd in listOf(-1,0,1,Int.MAX_VALUE)){
                val value=SpannableStringBuilder("前后").apply {Selection.setSelection(this,1)}
                val connection=object:BaseInputConnection(View(InstrumentationRegistry.getInstrumentation().targetContext),true){
                    override fun getEditable():Editable=value
                    override fun getExtractedText(request:ExtractedTextRequest?,flags:Int)=ExtractedText().apply {
                        text=value.toString();startOffset=0;partialStartOffset=-1;partialEndOffset=unusedEnd
                        selectionStart=Selection.getSelectionStart(value);selectionEnd=Selection.getSelectionEnd(value)
                    }
                }
                val writer=CommitController {connection};writer.selectionChanged(1,1)
                assertTrue("Unused partialEndOffset=$unusedEnd rejected native learning verification",writer.commitObserved("我").verified)
                assertTrue(writer.consumeCommitAck(2,2));assertEquals("前我后",value.toString())
            }
        }
    }
    @Test fun aCursorWindowStartingAtZeroStillCannotAuthorizeWholeEditorReplacement(){
        val window=EditorTextSnapshot(false).apply {text="局部";startOffset=0;selectionStart=2;selectionEnd=2;partialStartOffset=-1;partialEndOffset=-1}
        assertFalse(EditorTextProtocol.wholeDocument(window))
        assertFalse(EditorTextProtocol.wholeDocument(EditorTextProtocol.freeze(window)))
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val connection=object:BaseInputConnection(View(InstrumentationRegistry.getInstrumentation().targetContext),true){
                override fun getExtractedText(request:ExtractedTextRequest?,flags:Int):ExtractedText=window
            }
            assertNull("A cursor window authorized replacement of the whole editor",CommitController {connection}.textTarget())
        }
    }
    @Test fun aRealDeltaIsNotACompleteSnapshot(){
        assertFalse(EditorTextProtocol.wholeDocument(ExtractedText().apply {startOffset=0;partialStartOffset=0;partialEndOffset=1;text="变"}))
    }
}

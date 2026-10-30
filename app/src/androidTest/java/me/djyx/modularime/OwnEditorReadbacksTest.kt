package me.djyx.modularime

import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.text.Selection
import android.text.SpannableStringBuilder
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ime.OwnEditorReadbacks
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OwnEditorReadbacksTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private class FocusedView:View(InstrumentationRegistry.getInstrumentation().targetContext){
        var focused=true
        override fun isAttachedToWindow()=true
        override fun hasFocus()=focused
        override fun isShown()=true
    }
    @Test fun frameworkWritesAndStrictObservationStayOnTheSameEditor()=instrumentation.runOnMainSync {
        val view=FocusedView();val text=SpannableStringBuilder("原文").apply {Selection.setSelection(this,length)}
        val local=object:BaseInputConnection(view,true){
            override fun getEditable()=text
            override fun getExtractedText(request:ExtractedTextRequest?,flags:Int)=ExtractedText().apply {
                this.text=text;startOffset=0;partialStartOffset=-1;partialEndOffset=-1;selectionStart=Selection.getSelectionStart(text);selectionEnd=Selection.getSelectionEnd(text)
            }
        }
        var writes=0
        val framework=object:android.view.inputmethod.InputConnectionWrapper(local,false){
            override fun getTextBeforeCursor(n:Int,flags:Int):CharSequence?=error("Blocking remote read")
            override fun getSelectedText(flags:Int):CharSequence?=error("Blocking remote read")
            override fun getExtractedText(request:ExtractedTextRequest?,flags:Int):ExtractedText?=error("Blocking remote read")
            override fun commitText(text:CharSequence?,position:Int):Boolean{writes++;return super.commitText(text,position)}
        }
        val info=EditorInfo()
        OwnEditorReadbacks.capture(view,info,local)
        try {
            val connection=OwnEditorReadbacks.wrap(framework,OwnEditorReadbacks.token(info))
            val writer=CommitController {connection}
            assertEquals("原文",writer.context(10))
            assertTrue(writer.commitObserved("测试").verified)
            assertEquals("原文测试",text.toString());assertEquals(1,writes)
            view.focused=false
            assertEquals("",writer.context(10))
            assertFalse("An unfocused local source authorized a destructive replacement",writer.clearEditor())
            assertEquals(1,writes)
        }finally {OwnEditorReadbacks.release(view)}
    }
    @Test fun staleOrUnregisteredTokensNeverReadAnotherFieldOrFallbackToRemote()=instrumentation.runOnMainSync {
        val view=FocusedView();val first=EditorInfo();val second=EditorInfo()
        val source=object:BaseInputConnection(view,true){override fun getTextBeforeCursor(n:Int,flags:Int)="current"}
        val remote=object:BaseInputConnection(view,true){override fun getTextBeforeCursor(n:Int,flags:Int):CharSequence?=error("Remote fallback must stay unreachable")}
        OwnEditorReadbacks.capture(view,first,source)
        val old=OwnEditorReadbacks.wrap(remote,OwnEditorReadbacks.token(first))
        OwnEditorReadbacks.capture(view,second,source)
        try {
            assertNull(old.getTextBeforeCursor(10,0))
            assertNull(OwnEditorReadbacks.wrap(remote,null).getTextBeforeCursor(10,0))
            assertEquals("current",OwnEditorReadbacks.wrap(remote,OwnEditorReadbacks.token(second)).getTextBeforeCursor(10,0))
        }finally {OwnEditorReadbacks.release(view)}
    }
}

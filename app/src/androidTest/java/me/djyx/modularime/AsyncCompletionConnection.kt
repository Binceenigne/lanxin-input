package me.djyx.modularime

import android.os.Handler
import android.os.Looper
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import me.djyx.modularime.ime.AsyncEditorSnapshot

/** Test-only remote-style dispatch. Unknown cached offsets never become absolute proof. */
internal class AsyncCompletionConnection(private val target:InputConnection):InputConnectionWrapper(target,false),AsyncEditorSnapshot {
    private val main=Handler(Looper.getMainLooper())
    var nativeOffsetUnknown=false
    var cachedSnapshotValid=false
    var afterComposition:(()->Unit)?=null
    var afterSelection:(()->Unit)?=null
    var selectionChanged:((Int,Int,Int,Int,Int,Int)->Unit)?=null
    private fun read()=target.getExtractedText(ExtractedTextRequest(),0)?.let {value->ExtractedText().apply {
        text=value.text?.toString();startOffset=value.startOffset;selectionStart=value.selectionStart;selectionEnd=value.selectionEnd
        partialStartOffset=value.partialStartOffset;partialEndOffset=value.partialEndOffset;flags=value.flags
    }}
    override fun getExtractedText(request:ExtractedTextRequest?,flags:Int)=read()?.apply {if(cachedSnapshotValid)partialEndOffset=text?.length?:0 else startOffset=-1}
    override fun readEditorSnapshot(done:(ExtractedText?)->Unit){main.post {done(read()?.apply {if(nativeOffsetUnknown)startOffset=-1})}}
    private fun dispatch(composition:Boolean=false,write:()->Unit):Boolean {
        main.post {
            val before=read();write();val after=read()
            if(composition)afterComposition?.invoke()
            if(before!=null&&after!=null)selectionChanged?.invoke(before.selectionStart,before.selectionEnd,after.selectionStart,after.selectionEnd,-1,-1)
        }
        return true
    }
    override fun setComposingText(text:CharSequence?,newCursorPosition:Int)=dispatch(true){target.setComposingText(text,newCursorPosition)}
    override fun commitText(text:CharSequence?,newCursorPosition:Int)=dispatch {target.commitText(text,newCursorPosition)}
    override fun finishComposingText()=dispatch {target.finishComposingText()}
    override fun setSelection(start:Int,end:Int)=dispatch {target.setSelection(start,end);afterSelection?.invoke()}
}

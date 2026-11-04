package me.djyx.modularime.ime
import android.content.Context
import android.text.SpannableStringBuilder
import android.view.View
import android.view.inputmethod.BaseInputConnection
/** Local prompt editor: ordinary IME actions never leak instructions into the host. */
class AssistantDraft(context:Context,private val editor:android.widget.EditText?=null){
    private val fallback=SpannableStringBuilder()
    // setText (including draft restoration) replaces EditText's Editable instance.
    // Always use the same current document as its EditableInputConnection.
    val text:android.text.Editable get()=editor?.text?:fallback
    val connection=editor?.onCreateInputConnection(android.view.inputmethod.EditorInfo())?:object:BaseInputConnection(View(context),true){override fun getEditable()=text}
}

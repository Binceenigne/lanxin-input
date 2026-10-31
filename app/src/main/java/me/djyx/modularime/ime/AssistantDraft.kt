package me.djyx.modularime.ime
import android.content.Context
import android.text.SpannableStringBuilder
import android.view.View
import android.view.inputmethod.BaseInputConnection
/** Local prompt editor: ordinary IME actions never leak instructions into the host. */
class AssistantDraft(context:Context,editor:android.widget.EditText?=null){
    val text:android.text.Editable=editor?.text?:SpannableStringBuilder()
    val connection=editor?.onCreateInputConnection(android.view.inputmethod.EditorInfo())?:object:BaseInputConnection(View(context),true){override fun getEditable()=text}
}

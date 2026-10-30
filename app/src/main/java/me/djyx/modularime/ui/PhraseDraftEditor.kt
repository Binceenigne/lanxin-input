package me.djyx.modularime.ui

import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import android.widget.LinearLayout
import me.djyx.modularime.data.PhraseStore

/** A local IME editor. Its connection is used only by CommitController, never by the host. */
class PhraseDraftEditor(
    private val root:KeyboardRoot,
    val original:String?,
    cancel:()->Unit,
    save:()->Unit,
    caretMoved:()->Unit
):LinearLayout(root.context) {
    val editor=EditText(context).apply {
        tag="phrase_draft_input";contentDescription="常用语内容"
        inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions=EditorInfo.IME_FLAG_NO_ENTER_ACTION or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        showSoftInputOnFocus=false
        textSize=17f;typeface=android.graphics.Typeface.DEFAULT
        setTextColor(root.theme.label.toInt());setHintTextColor(root.theme.muted.toInt())
        hint="输入常用语";gravity=Gravity.TOP or Gravity.START
        setPadding(root.dp(12),root.dp(8),root.dp(12),root.dp(8))
        background=GradientDrawable().apply {cornerRadius=root.dp(6).toFloat();setColor(root.theme.canvas.toInt());setStroke(root.dp(1),root.theme.border.toInt())}
        setText(original.orEmpty());setSelection(length())
    }
    val connection:InputConnection=checkNotNull(editor.onCreateInputConnection(EditorInfo()))
    private val counter=root.label("",11f).apply {gravity=Gravity.END or Gravity.CENTER_VERTICAL}
    private val saveButton=root.button("保存",save).apply {tag="phrase_draft_save";textSize=14f;setTextColor(root.theme.accent.toInt())}
    private val cancelButton=root.button("取消",cancel).apply {tag="phrase_draft_cancel";textSize=14f}
    var busy=false
        set(value){field=value;editor.isEnabled=!value;cancelButton.isEnabled=!value;refresh()}
    val value get()=editor.text.toString()
    val dirty get()=value!=original.orEmpty()
    init {
        tag="phrase_draft";orientation=VERTICAL;setBackgroundColor(root.theme.candidate.toInt())
        val header=LinearLayout(context).apply {gravity=Gravity.CENTER_VERTICAL}
        header.addView(cancelButton,LayoutParams(root.dp(56),root.dp(40)))
        header.addView(root.label(if(original==null)"添加常用语"else"编辑常用语",15f).apply {gravity=Gravity.CENTER},LayoutParams(0,root.dp(40),1f))
        header.addView(saveButton,LayoutParams(root.dp(56),root.dp(40)))
        addView(header,LayoutParams(-1,root.dp(40)))
        addView(editor,LayoutParams(-1,root.dp(72)).apply {leftMargin=root.dp(10);rightMargin=root.dp(10)})
        addView(counter,LayoutParams(-1,root.dp(22)))
        editor.addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){refresh()}
            override fun afterTextChanged(s:Editable?){}
        })
        // Finish an old composition before a manual caret move; ordinary IME edits don't
        // pass through this callback, so their asynchronous acknowledgements stay ordered.
        editor.setOnTouchListener {_,event->if(event.actionMasked==MotionEvent.ACTION_DOWN)caretMoved();false}
        refresh()
    }
    private fun refresh(){
        val count=value.codePointCount(0,value.length)
        counter.text=if(busy)"正在保存…"else "$count / ${PhraseStore.MAX_CODE_POINTS}"
        counter.setTextColor(if(count>PhraseStore.MAX_CODE_POINTS)0xffc0392b.toInt()else root.theme.muted.toInt())
        saveButton.isEnabled=!busy&&value.isNotBlank()&&count<=PhraseStore.MAX_CODE_POINTS
        saveButton.alpha=if(saveButton.isEnabled)1f else .4f
    }
}

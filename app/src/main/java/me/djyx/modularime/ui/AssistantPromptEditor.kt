package me.djyx.modularime.ui

import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout

/** Local prompt above the unchanged candidate/toolbar slot, at most five visible lines. */
class AssistantPromptEditor(private val root:KeyboardRoot,private val focus:()->Unit):LinearLayout(root.context) {
    val editor=EditText(context).apply {
        tag="assistant_prompt_input";contentDescription="助手指令输入栏"
        inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions=EditorInfo.IME_FLAG_NO_ENTER_ACTION or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        showSoftInputOnFocus=false;minLines=1;maxLines=5;textSize=16f;typeface=android.graphics.Typeface.DEFAULT
        gravity=Gravity.TOP or Gravity.START;setPadding(root.dp(12),root.dp(9),root.dp(12),root.dp(9))
        setTextColor(root.theme.label.toInt());setHintTextColor(root.theme.muted.toInt());hint="写下要求，按笔形回车开始"
        background=GradientDrawable().apply {cornerRadius=root.dp(7).toFloat();setColor(root.theme.canvas.toInt());setStroke(root.dp(1),root.theme.accent.toInt())}
    }
    private val option=root.button(""){root.action("ai_prompt_option")}.apply {textSize=12f;setTextColor(root.theme.accent.toInt());setPadding(root.dp(8),0,root.dp(8),0);tag="assistant_prompt_option";setCompoundDrawables(null,null,LucideIcons.drawable(context,"down",root.theme.accent.toInt(),root.dp(14)),null);compoundDrawablePadding=root.dp(3)}
    private val clear=root.actionKey("清空指令","ai_prompt_clear","clear").apply {tag="assistant_prompt_clear";visibility=GONE}
    private val status=root.label("",14f).apply {tag="assistant_prompt_status";maxLines=2;visibility=GONE;setTextColor(root.theme.accent.toInt());setOnClickListener {focus()}}
    private var busy=false
    init {
        tag="assistant_prompt_bar";orientation=VERTICAL;setPadding(root.dp(10),root.dp(5),root.dp(10),root.dp(7));setBackgroundColor(root.theme.candidate.toInt())
        val header=LinearLayout(context).apply {gravity=Gravity.CENTER_VERTICAL}
        header.addView(option,LayoutParams(-2,root.dp(34)));header.addView(root.label("",12f),LayoutParams(0,root.dp(34),1f))
        header.addView(clear,LayoutParams(root.dp(34),root.dp(34)))
        header.addView(root.actionKey("关闭指令栏","ai_prompt_cancel","stop").apply {tag="assistant_prompt_close"},LayoutParams(root.dp(34),root.dp(34)))
        addView(header,LayoutParams(-1,-2));addView(editor,LayoutParams(-1,-2));addView(status,LayoutParams(-1,root.dp(44)))
        editor.addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){clear.visibility=if(!busy&&(s?.length?:0)>80)VISIBLE else GONE;requestLayout()}
            override fun afterTextChanged(s:Editable?){}
        })
        editor.setOnTouchListener {_,event->if(event.actionMasked==MotionEvent.ACTION_DOWN)focus();false}
    }
    fun bind(label:String,focused:Boolean,progress:String=""){
        option.text=label;busy=progress.isNotBlank();option.isEnabled=!busy
        editor.visibility=if(busy)GONE else VISIBLE;status.visibility=if(busy)VISIBLE else GONE;status.text=progress
        editor.isCursorVisible=focused&&!busy;editor.alpha=if(focused)1f else .72f
        clear.visibility=if(!busy&&editor.length()>80)VISIBLE else GONE
    }
}

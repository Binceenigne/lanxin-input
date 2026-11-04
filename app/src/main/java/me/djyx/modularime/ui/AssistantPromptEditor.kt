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
import android.widget.FrameLayout
import me.djyx.modularime.core.KeySpec
import me.djyx.modularime.core.ThemeContrast

/** Local prompt above the unchanged candidate/toolbar slot, at most five visible lines. */
@android.annotation.SuppressLint("ViewConstructor","AppCompatCustomView") // Programmatic child of the platform Material IME theme, not an AppCompat/XML view.
class AssistantPromptEditor(private val root:KeyboardRoot,private val focus:()->Unit):LinearLayout(root.context) {
    private var localFocused=true
    private var agentRunning=false
    val editor=object:EditText(context){
        @android.annotation.SuppressLint("ClickableViewAccessibility") // EditText handles its own click/selection; keep that path and activate the local route first.
        override fun onTouchEvent(event:MotionEvent):Boolean {if(event.actionMasked==MotionEvent.ACTION_DOWN)focus();if(agentRunning)return true;return super.onTouchEvent(event)}
        override fun performClick():Boolean {if(!localFocused)focus();return super.performClick()}
        override fun performAccessibilityAction(action:Int,arguments:android.os.Bundle?):Boolean {
            if(!localFocused&&action in setOf(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,android.view.accessibility.AccessibilityNodeInfo.ACTION_FOCUS,android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT))focus()
            return super.performAccessibilityAction(action,arguments)
        }
    }.apply {
        tag="assistant_prompt_input";contentDescription="助手指令输入栏"
        inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions=EditorInfo.IME_FLAG_NO_ENTER_ACTION or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        showSoftInputOnFocus=false;minLines=1;maxLines=visibleLines();textSize=16f;typeface=android.graphics.Typeface.DEFAULT
        gravity=Gravity.TOP or Gravity.START;setPadding(root.dp(12),root.dp(9),root.dp(12),root.dp(9))
        setTextColor(root.theme.label.toInt());setHintTextColor(root.theme.muted.toInt());hint="写下要求，点右侧铅笔发送"
        background=GradientDrawable().apply {cornerRadius=root.dp(7).toFloat();setColor(root.theme.canvas.toInt());setStroke(root.dp(1),root.theme.accent.toInt())}
    }
    private val option=root.button(""){root.action("ai_prompt_option")}.apply {textSize=12f;maxLines=1;maxWidth=root.dp(100);ellipsize=android.text.TextUtils.TruncateAt.END;setTextColor(root.theme.accent.toInt());setPadding(root.dp(6),0,root.dp(6),0);tag="assistant_prompt_option";setCompoundDrawables(null,null,LucideIcons.drawable(context,"down",root.theme.accent.toInt(),root.dp(14)),null);compoundDrawablePadding=root.dp(3)}
    private val trailing=FrameLayout(context)
    private var trailingMode=""
    private val status=root.label("",14f).apply {tag="assistant_prompt_status";maxLines=2;visibility=GONE;setTextColor(root.theme.accent.toInt());setOnClickListener {focus()}}
    private var busy=false
    private fun visibleLines()=if(resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE&&resources.configuration.screenHeightDp<500)2 else 5
    init {
        tag="assistant_prompt_bar";orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(root.dp(8),root.dp(5),root.dp(8),root.dp(7));setBackgroundColor(root.theme.candidate.toInt())
        addView(option,LayoutParams(-2,root.dp(40)))
        addView(editor,LayoutParams(0,-2,1f));addView(status,LayoutParams(0,root.dp(44),1f))
        addView(trailing,LayoutParams(root.dp(40),root.dp(40)).apply {leftMargin=root.dp(6)})
        editor.addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){renderTrailing();requestLayout()}
            override fun afterTextChanged(s:Editable?){}
        })
        renderTrailing()
    }
    private fun renderTrailing(){
        val sending=!busy&&editor.text.isNotBlank()
        val mode=if(sending)"send"else if(busy)"stop"else"close"
        if(mode==trailingMode)return
        trailingMode=mode;trailing.removeAllViews()
        val colors=if(sending)root.theme.copy(label=ThemeContrast.textOn(root.theme.accent))else root.theme
        val key=KeyView(context,KeySpec(if(sending)"发送指令"else if(agentRunning)"停止回答"else"关闭指令栏",if(sending)"ai_prompt_send"else if(agentRunning)"agent_stop"else"ai_prompt_cancel",icon=if(sending)"pencil"else if(agentRunning)"stop"else"clear"),colors,root.prefs,root.feedback,root.action).apply {
            tag=if(sending)"assistant_prompt_send"else"assistant_prompt_close"
            contentDescription=if(sending)"发送指令"else if(agentRunning)"停止回答"else if(busy)"停止生成并关闭指令栏"else"关闭指令栏"
            if(sending)background=GradientDrawable().apply {cornerRadius=root.dp(7).toFloat();setColor(root.theme.accent.toInt())}
        }
        trailing.addView(key,FrameLayout.LayoutParams(-1,-1))
    }
    fun bind(label:String,focused:Boolean,progress:String="",running:Boolean=false){
        localFocused=focused
        if(agentRunning!=running)trailingMode=""
        agentRunning=running
        trailing.visibility=if(running)GONE else VISIBLE
        editor.maxLines=visibleLines()
        option.text=label;busy=progress.isNotBlank()||running;option.isEnabled=!busy
        editor.visibility=if(progress.isNotBlank())GONE else VISIBLE;status.visibility=if(progress.isNotBlank())VISIBLE else GONE;status.text=progress
        editor.isCursorVisible=focused&&!busy;editor.alpha=if(focused)1f else .72f
        renderTrailing()
    }
}

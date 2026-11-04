package me.djyx.modularime.ui

import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONObject

/** Native conversation; the settings WebView is never used to render an IME. */
class AgentPanel(private val ui:KeyboardRoot,private val action:(String)->Unit) {
    private val list=LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL}
    private val scroll=ScrollView(ui.context).apply {isFillViewport=true;addView(list)}
    private var signature=""
    private val expandedThoughts=hashSetOf<String>()
    init {
        val box=ui.panel("小蓝","agent",ui.keyboardHeight()+40)
        box.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val controls=LinearLayout(ui.context)
        for((title,id) in listOf("输入问题" to "agent_prompt","新对话" to "agent_new","停止" to "agent_stop"))controls.addView(ui.button(title){action(id)}.apply {textSize=13f},LinearLayout.LayoutParams(0,ui.dp(40),1f))
        box.addView(controls)
    }
    fun bind(state:JSONObject){
        if(signature==state.toString())return;signature=state.toString()
        val keepBottom=scroll.getChildAt(0).height-scroll.scrollY-scroll.height<ui.dp(36)
        list.removeAllViews();val turns=state.getJSONArray("turns")
        fun text(value:String,size:Float=15f,muted:Boolean=false){if(value.isEmpty())return;list.addView(ui.label(value,size).apply {setPadding(ui.dp(12),ui.dp(8),ui.dp(12),ui.dp(8));gravity=Gravity.START;setTextIsSelectable(true);if(muted)setTextColor(ui.theme.muted.toInt())},LinearLayout.LayoutParams(-1,-2))}
        if(turns.length()==0)text("可以问问题、聊想法，也可以让我搜索或把文字写入当前输入框。",15f,true)
        for(i in 0 until turns.length()){
            val turn=turns.getJSONObject(i);text(turn.getString("prompt"),14f,true)
            val thought=turn.optString("thinking")
            if(thought.isNotBlank()){
                val title=ui.button("思考过程 ▾"){}
                // No timers or fabricated reasoning: this is provider-returned text only.
                val id=turn.getString("id")
                val detail=ui.label(thought,12f).apply {visibility=if(id in expandedThoughts)View.VISIBLE else View.GONE;setTextColor(ui.theme.muted.toInt());setTextIsSelectable(true)}
                title.setOnClickListener {if(!expandedThoughts.add(id))expandedThoughts.remove(id);detail.visibility=if(id in expandedThoughts)View.VISIBLE else View.GONE}
                list.addView(title,LinearLayout.LayoutParams(-1,ui.dp(32)));list.addView(detail)
            }
            val traces=turn.getJSONArray("traces")
            for(j in 0 until traces.length()){val trace=traces.getJSONObject(j);text("${when(trace.getString("status")){"running"->"·";"error"->"!";else->"✓"}} ${toolName(trace.getString("name"))} ${trace.optString("summary")}",12f,true)}
            text(turn.optString("text"))
            if(i==turns.length()-1&&state.optBoolean("busy"))text(if(turn.optString("status")=="tool")"正在使用工具…"else if(turn.optString("text").isBlank())"思考中…"else"正在回答…",12f,true)
            turn.getJSONArray("cards").let {cards->for(j in 0 until cards.length()){val c=cards.getJSONObject(j);if(c.optString("kind")=="settings-link")list.addView(ui.button("打开${c.getString("page")}设置"){action("agent_settings:${c.getString("page")}")})}}
        }
        text(state.optString("error"),13f,true)
        if(keepBottom)scroll.post {scroll.fullScroll(View.FOCUS_DOWN)}
    }
    private fun toolName(name:String)=when(name){"web_search"->"搜索网络";"write_input"->"写入输入框";"read_screen"->"读取屏幕";"open_settings"->"设置入口";else->name}
}

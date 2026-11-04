package me.djyx.modularime.ui

import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONObject

/** Reused native transcript rows. The compact view sits ABOVE the local prompt. */
class AgentPanel(private val ui:KeyboardRoot,private val action:(String)->Unit,private val compact:Boolean) {
    constructor(ui:KeyboardRoot,action:(String)->Unit):this(ui,action,false)
    val view=if(compact)LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL;setBackgroundColor(ui.theme.candidate.toInt())}else ui.panel("小蓝","agent",ui.keyboardHeight()+40)
    private val list=LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL}
    private val scroll=ScrollView(ui.context).apply {isFillViewport=true;addView(list);tag="agent_transcript_scroll"}
    private val rows=linkedMapOf<String,TextView>()
    private val controls=linkedMapOf<String,TextView>()
    private var signature=""
    init {
        val buttons=LinearLayout(ui.context).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        val actions=if(compact)listOf("新对话" to "agent_new","展开对话" to "agent_history","停止" to "agent_stop")else listOf("输入问题" to "agent_prompt","新对话" to "agent_new","停止" to "agent_stop")
        actions.forEach {(title,id)->val button=ui.button(title){action(id)}.apply {textSize=12f;isSingleLine=true;setPadding(ui.dp(4),0,ui.dp(4),0)};controls[id]=button;buttons.addView(button,LinearLayout.LayoutParams(0,ui.dp(32),1f))}
        if(compact){
            view.addView(buttons)
            val height=if(ui.resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE)52 else 116
            view.addView(scroll,LinearLayout.LayoutParams(-1,ui.dp(height)))
        }else {view.addView(scroll,LinearLayout.LayoutParams(-1,0,1f));view.addView(buttons)}
        view.tag="agent_transcript"
    }
    fun bind(state:JSONObject){
        val next=state.toString();if(signature==next)return;signature=next
        val keepBottom=list.height-scroll.scrollY-scroll.height<ui.dp(36)
        val wanted=mutableListOf<String>();val turns=state.getJSONArray("turns")
        fun row(id:String,value:String,size:Float=14f,muted:Boolean=false,markdown:Boolean=false,tap:(()->Unit)?=null){
            if(value.isBlank())return
            wanted.add(id)
            val label=rows.getOrPut(id){ui.label("",size).apply {setPadding(ui.dp(12),ui.dp(5),ui.dp(12),ui.dp(5));gravity=Gravity.START;setTextIsSelectable(tap==null)}.also {list.addView(it)}}
            label.setTextColor(if(muted)ui.theme.muted.toInt()else ui.theme.label.toInt())
            if(markdown)MarkdownText.bind(label,value,ui.theme.accent.toInt())else if(label.text.toString()!=value)label.text=value
            if(tap!=null){label.setOnClickListener {tap()};label.isClickable=true}
        }
        if(turns.length()==0)row("welcome","问个问题，或让我调整键盘。",14f,true)
        for(i in 0 until turns.length()){
            val turn=turns.getJSONObject(i);val id=turn.getString("id");row(id+":prompt",turn.getString("prompt"),13f,true)
            val parts=turn.optJSONArray("parts")
            if(parts!=null)for(j in 0 until parts.length()){
                val part=parts.getJSONObject(j);val partId=part.getString("id")
                if(part.optString("type")=="text"){
                    val thought=part.optString("thinking")
                    if(thought.isNotBlank()){
                        row(partId+":thought-toggle","思考过程 ▾",11f,true,tap={rows[partId+":thought"]?.let {it.visibility=if(it.visibility==View.GONE)View.VISIBLE else View.GONE}})
                        val fresh=rows[partId+":thought"]==null
                        row(partId+":thought",thought,11f,true)
                        if(fresh)rows[partId+":thought"]?.visibility=View.GONE
                    }
                    row(partId,part.optString("text"),14f,markdown=true)
                }else part.optJSONObject("trace")?.let {trace->row(partId,traceLabel(trace),11f,true)}
            }else {
                val thought=turn.optString("thinking")
                if(thought.isNotBlank()){
                    row(id+":thought-toggle","思考过程 ▾",11f,true,tap={rows[id+":thought"]?.let {it.visibility=if(it.visibility==View.GONE)View.VISIBLE else View.GONE}})
                    val fresh=rows[id+":thought"]==null;row(id+":thought",thought,11f,true);if(fresh)rows[id+":thought"]?.visibility=View.GONE
                }
                row(id+":text",turn.optString("text"),14f,markdown=true)
                val traces=turn.getJSONArray("traces");for(j in 0 until traces.length())row(id+":trace:"+j,traceLabel(traces.getJSONObject(j)),11f,true)
            }
            if(i==turns.length()-1&&state.optBoolean("busy"))row(id+":progress",if(turn.optString("status")=="tool")"正在使用工具…"else if(turn.optString("text").isBlank())"思考中…"else"正在回答…",11f,true)
            val cards=turn.getJSONArray("cards")
            for(j in 0 until cards.length()){val c=cards.getJSONObject(j);if(c.optString("kind")=="settings-link")row(id+":setting:"+j,"打开${c.getString("page")}设置 →",12f,tap={action("agent_settings:${c.getString("page")}")})}
        }
        row("error",state.optString("error"),12f,true)
        for(key in rows.keys.toList())if(key !in wanted){list.removeView(rows.remove(key))}
        // New text can precede a just-inserted tool row: reconcile actual event order.
        wanted.forEachIndexed {index,key->val child=rows.getValue(key);if(list.indexOfChild(child)!=index){list.removeView(child);list.addView(child,index)}}
        controls["agent_stop"]?.apply {isEnabled=state.optBoolean("busy");alpha=if(isEnabled)1f else .4f}
        if(keepBottom)scroll.post {scroll.fullScroll(View.FOCUS_DOWN)}
    }
    private fun traceLabel(trace:JSONObject)=when(trace.optString("status")){"running"->"· ";"error"->"! ";"stopped"->"■ ";else->"✓ "}+toolName(trace.optString("name"))+" "+trace.optString("summary")
    private fun toolName(name:String)=when(name){"web_search"->"搜索网络";"write_input"->"写入输入框";"replace_input"->"替换文字";"move_cursor"->"移动光标";"read_input"->"读取输入框";"read_screen"->"读取屏幕";"open_settings"->"设置入口";"set_setting"->"调整设置";"search_settings"->"查找设置";"configure_toolbar"->"调整工具栏";"open_keyboard_tool"->"打开键盘调节";else->name}
}

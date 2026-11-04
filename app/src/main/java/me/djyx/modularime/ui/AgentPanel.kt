package me.djyx.modularime.ui

import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import android.text.TextUtils
import android.graphics.drawable.GradientDrawable
import androidx.core.graphics.ColorUtils
import org.json.JSONObject

/** Native current-answer preview and full reading surface. The session itself owns
 * history; this object retains only presentation/unsent draft state in process memory. */
class AgentPanel(private val ui:KeyboardRoot,private val action:(String)->Unit,private val compact:Boolean,
    private val presentation:Presentation=Presentation()) {
    companion object { val keyboardMemory=Presentation() }
    constructor(ui:KeyboardRoot,action:(String)->Unit):this(ui,action,false)
    enum class Mode { COLLAPSED, PREVIEW, FOCUS }
    class Presentation {
        var mode=Mode.PREVIEW
        var previewY=0;var historyY=0
        var followPreview=true;var followHistory=true
        var unseenPreview=false;var unseenHistory=false
        var previewRevision=-1L;var historyRevision=-1L
        var latestId="";var appliedTurn="";var undoneTurn="";var undoId:Long?=null
        var writing=false
        var anchorTurn=""
        var draft="";var selection=0;var selectionEnd=0
        val thoughts=mutableSetOf<String>();val tools=mutableSetOf<String>()
        fun reset(){mode=Mode.PREVIEW;previewY=0;historyY=0;followPreview=true;followHistory=true;unseenPreview=false;unseenHistory=false;previewRevision=-1;historyRevision=-1;latestId="";appliedTurn="";undoneTurn="";undoId=null;draft="";selection=0;selectionEnd=0;writing=false;anchorTurn="";thoughts.clear();tools.clear()}
    }
    private fun short()=ui.resources.configuration.screenHeightDp<420
    private fun previewHeight()=when {short()->44;ui.resources.configuration.smallestScreenWidthDp>=600->104;else->76}
    val view=if(compact)LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL;setBackgroundColor(ui.theme.candidate.toInt())}
        else ui.panel("","agent",ui.keyboardHeight()+previewHeight()+128)
    private val list=object:LinearLayout(ui.context){
        override fun onMeasure(widthSpec:Int,heightSpec:Int){
            val inset=if(compact)ui.dp(10)else maxOf(ui.dp(10),(MeasureSpec.getSize(widthSpec)-ui.dp(780))/2)
            if(paddingLeft!=inset)setPadding(inset,ui.dp(3),inset,ui.dp(5))
            super.onMeasure(widthSpec,heightSpec)
        }
    }.apply {orientation=LinearLayout.VERTICAL;setPadding(ui.dp(10),ui.dp(3),ui.dp(10),ui.dp(5))}
    private val scroll=object:ScrollView(ui.context){
        override fun dispatchTouchEvent(event:MotionEvent):Boolean {
            if(event.actionMasked==MotionEvent.ACTION_DOWN)dragging=true
            val result=super.dispatchTouchEvent(event)
            if(event.actionMasked in setOf(MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL))post {dragging=false}
            return result
        }
    }.apply {isFillViewport=false;addView(list);tag="agent_transcript_scroll";isVerticalScrollBarEnabled=true;isVerticalFadingEdgeEnabled=true;setFadingEdgeLength(ui.dp(8))}
    private val rows=linkedMapOf<String,TextView>()
    private val header=LinearLayout(ui.context).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(ui.dp(8),0,ui.dp(4),0)}
    private val title=ui.button("小蓝"){action(if(compact&&presentation.mode==Mode.COLLAPSED)"agent_expand"else if(compact)"agent_collapse"else"agent_prompt")}.apply {
        tag="agent_state";textSize=12f;isSingleLine=true;ellipsize=TextUtils.TruncateAt.END;gravity=Gravity.START or Gravity.CENTER_VERTICAL
        setPadding(ui.dp(2),0,ui.dp(4),0);compoundDrawablePadding=ui.dp(6)
        setCompoundDrawables(LucideIcons.drawable(ui.context,"agent",ui.theme.muted.toInt(),ui.dp(14)),null,null,null)
    }
    private fun control(label:String,id:String)=ui.button(label){action(id)}.apply {tag=id;textSize=11f;isSingleLine=true;setPadding(ui.dp(7),0,ui.dp(7),0)}
    private val focus=control(if(compact)"展开"else"回到键盘",if(compact)"agent_history"else"agent_prompt")
    private val stop=control("停止","agent_stop").apply {setTextColor(ui.theme.accent.toInt())}
    private val more=control("更多","agent_more")
    private val question=ui.label("",12f).apply {tag="agent_current_question";isSingleLine=true;ellipsize=TextUtils.TruncateAt.END;setTextColor(ui.theme.muted.toInt());setPadding(ui.dp(10),0,ui.dp(10),0);setOnClickListener {action("agent_history")}}
    private val footer=LinearLayout(ui.context).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(ui.dp(5),0,ui.dp(4),0)}
    private val previous=control("","agent_previous").apply {tag="agent_previous_turn";ellipsize=TextUtils.TruncateAt.END;gravity=Gravity.START or Gravity.CENTER_VERTICAL;setTextColor(ui.theme.muted.toInt())}
    private val apply=control("写入","agent_apply")
    private val copy=control("复制","agent_copy")
    private val answerMore=control("更多","agent_more").apply {tag="agent_answer_more"}
    private val fresh=ui.button("查看新内容 ↓"){follow(true);unseen(false);scroll.post {scroll.fullScroll(View.FOCUS_DOWN)};refreshFresh()}.apply {tag="agent_new_content";textSize=11f;isSingleLine=true;setPadding(ui.dp(6),0,ui.dp(6),0);setTextColor(ui.theme.accent.toInt())}
    private var dragging=false
    private var restored=false
    private var signature=""
    private fun follows()=if(compact)presentation.followPreview else presentation.followHistory
    private fun follow(value:Boolean){if(compact)presentation.followPreview=value else presentation.followHistory=value}
    private fun unseen(value:Boolean){if(compact)presentation.unseenPreview=value else presentation.unseenHistory=value}
    private fun savedY()=if(compact)presentation.previewY else presentation.historyY
    private fun refreshFresh(){fresh.visibility=if(if(compact)presentation.unseenPreview else presentation.unseenHistory)View.VISIBLE else View.GONE}
    fun saveReading(){if(restored){if(compact)presentation.previewY=scroll.scrollY else presentation.historyY=scroll.scrollY}}
    init {
        header.addView(title,LinearLayout.LayoutParams(0,-1,1f));header.addView(stop,LinearLayout.LayoutParams(-2,-1));header.addView(focus,LinearLayout.LayoutParams(-2,-1));header.addView(more,LinearLayout.LayoutParams(-2,-1))
        if(compact){view.addView(header,LinearLayout.LayoutParams(-1,ui.dp(28)));view.addView(question,LinearLayout.LayoutParams(-1,ui.dp(20)));view.addView(scroll,LinearLayout.LayoutParams(-1,ui.dp(previewHeight())))}
        else {ui.customHeader(header);view.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))}
        footer.addView(previous,LinearLayout.LayoutParams(0,-1,1f));footer.addView(fresh,LinearLayout.LayoutParams(-2,-1));footer.addView(apply,LinearLayout.LayoutParams(-2,-1));footer.addView(copy,LinearLayout.LayoutParams(-2,-1));footer.addView(answerMore,LinearLayout.LayoutParams(-2,-1))
        view.addView(footer,LinearLayout.LayoutParams(-1,ui.dp(26)));view.tag="agent_transcript"
        scroll.setOnScrollChangeListener {_,_,_,_,_->
            if(restored)saveReading()
            if(dragging){val near=list.height-scroll.scrollY-scroll.height<ui.dp(18);follow(near);if(near)unseen(false);refreshFresh()}
        }
        list.addOnLayoutChangeListener {_,_,_,_,_,_,_,_,_->if(follows()&&!dragging&&scroll.visibility==View.VISIBLE)scroll.post {if(follows()&&!dragging)scroll.fullScroll(View.FOCUS_DOWN)}}
    }
    fun attachComposer(composer:View){(composer.parent as?ViewGroup)?.removeView(composer);view.addView(composer,LinearLayout.LayoutParams(-1,-2))}
    fun bind(state:JSONObject){
        val turns=state.getJSONArray("turns");val last=turns.optJSONObject(turns.length()-1);val busy=state.optBoolean("busy")
        val revision=state.optLong("revision")
        val stateKey=if(state.has("revision"))revision.toString()else state.toString()
        val next=stateKey+"|mode=${presentation.mode}|applied=${presentation.appliedTurn}|undone=${presentation.undoneTurn}|undo=${presentation.undoId}|writing=${presentation.writing}"
        if(signature==next)return
        val changed=signature.isNotEmpty();signature=next
        val lastId=last?.optString("id").orEmpty()
        if(presentation.latestId!=lastId){presentation.latestId=lastId;presentation.previewY=0;presentation.followPreview=true;presentation.unseenPreview=false}
        val previousRevision=if(compact)presentation.previewRevision else presentation.historyRevision
        if((changed||previousRevision>=0&&revision!=previousRevision)&&!follows())unseen(true)
        if(compact)presentation.previewRevision=revision else presentation.historyRevision=revision
        view.visibility=if(compact&&last==null)View.GONE else View.VISIBLE
        val collapsed=compact&&presentation.mode==Mode.COLLAPSED
        question.visibility=if(compact&&!collapsed)View.VISIBLE else View.GONE
        scroll.visibility=if(collapsed)View.GONE else View.VISIBLE;footer.visibility=if(collapsed)View.GONE else View.VISIBLE
        question.text=last?.optString("prompt").orEmpty();question.contentDescription="当前问题：${question.text}"
        val traces=last?.optJSONArray("traces")
        val running=if(traces==null)null else (0 until traces.length()).map {traces.getJSONObject(it)}.lastOrNull {it.optString("status")=="running"}
        title.text="小蓝 · "+when {presentation.writing->"正在写入";busy&&running!=null->"正在"+toolName(running.optString("name"));busy&&last?.optString("text").isNullOrBlank()->"思考中";busy->"正在回答";state.optString("error").isNotBlank()->"未完成";last?.optString("status")=="stopped"->"已停止";last!=null->"已回答";else->"当前会话"}
        title.contentDescription=if(collapsed)"展开当前回答"else if(compact)"收起当前回答"else"回到键盘"
        stop.visibility=if(busy)View.VISIBLE else View.GONE;stop.isEnabled=busy
        more.visibility=if(busy||collapsed||last==null)View.VISIBLE else View.GONE
        answerMore.visibility=if(!busy&&last!=null)View.VISIBLE else View.GONE
        val toolWritten=traces!=null&&(0 until traces.length()).map {traces.getJSONObject(it)}.any {it.optString("name") in setOf("write_input","replace_input","fill_form_field")&&it.optString("status")=="done"}
        val done=last!=null&&!busy&&(last.optString("text").isNotBlank()||toolWritten)
        val written=lastId==presentation.appliedTurn||toolWritten
        apply.visibility=if(done)View.VISIBLE else View.GONE;copy.visibility=if(done&&last?.optString("text").isNullOrBlank().not())View.VISIBLE else View.GONE
        apply.text=when {presentation.writing->"写入中";lastId==presentation.undoneTurn&&toolWritten->"已撤销";written&&presentation.undoId!=null->"已写入 · 撤销";written->"已写入";else->"写入"}
        apply.setTextColor(if(written&&presentation.undoId!=null)ui.theme.accent.toInt()else ui.theme.label.toInt())
        apply.isEnabled=!presentation.writing&&(!written||presentation.undoId!=null)&&!(lastId==presentation.undoneTurn&&toolWritten)
        apply.setOnClickListener {action(if(written)"agent_undo"else"agent_apply")}
        previous.text=if(compact&&turns.length()>1)"上轮 · "+turns.getJSONObject(turns.length()-2).optString("prompt")else""
        previous.isEnabled=turns.length()>1;refreshFresh()
        val wanted=mutableListOf<String>()
        fun row(id:String,value:String,size:Float=15f,muted:Boolean=false,markdown:Boolean=false,tap:(()->Unit)?=null):TextView? {
            if(value.isBlank())return null
            wanted.add(id)
            val label=rows.getOrPut(id){ui.label("",size).apply {setPadding(0,ui.dp(4),0,ui.dp(4));gravity=Gravity.START;includeFontPadding=false;setLineSpacing(ui.dp(2).toFloat(),1.2f);setTextIsSelectable(tap==null);tag="agent-row:$id"}.also {list.addView(it,LinearLayout.LayoutParams(-1,-2))}}
            label.setTextColor(if(muted)ui.theme.muted.toInt()else ui.theme.label.toInt())
            if(markdown)MarkdownText.bind(label,value,ui.theme.accent.toInt())else if(label.text.toString()!=value)label.text=value
            if(tap!=null){label.setOnClickListener {tap()};label.isClickable=true}
            return label
        }
        fun trace(id:String,value:JSONObject){row(id,toolName(value.optString("name"))+" · "+when(value.optString("status")){"running"->"正在处理…";"stopped"->"已停止";else->value.optString("summary").ifBlank {"已完成"}},12f,true)?.apply {
            tag="agent-tool:${value.optString("name")}";setTextIsSelectable(false);isSingleLine=id !in presentation.tools;maxLines=if(id in presentation.tools)5 else 1;ellipsize=if(id in presentation.tools)null else TextUtils.TruncateAt.END
            setPadding(0,ui.dp(5),0,ui.dp(5));compoundDrawablePadding=ui.dp(7);setCompoundDrawables(LucideIcons.drawable(ui.context,toolIcon(value),ui.theme.muted.toInt(),ui.dp(13)),null,null,null)
            setOnClickListener {val expanding=presentation.tools.add(id);if(!expanding)presentation.tools.remove(id);isSingleLine=!expanding;maxLines=if(expanding)5 else 1;ellipsize=if(expanding)null else TextUtils.TruncateAt.END}
        }}
        fun thought(id:String,value:String){if(value.isBlank())return
            row(id+":toggle","思考过程 ▾",11f,true,tap={val expanding=presentation.thoughts.add(id);if(!expanding)presentation.thoughts.remove(id);rows[id]?.visibility=if(expanding)View.VISIBLE else View.GONE})
            row(id,value,12f,true)?.visibility=if(id in presentation.thoughts)View.VISIBLE else View.GONE
        }
        if(turns.length()==0)row("welcome","说说你的想法。",14f,true)
        for(i in (if(compact)(turns.length()-1).coerceAtLeast(0)else 0) until turns.length()){
            val turn=turns.getJSONObject(i);val id=turn.getString("id")
            if(!compact)row(id+":prompt",turn.optString("prompt"),13f)?.apply {
                tag="agent-prompt";setPadding(ui.dp(10),ui.dp(7),ui.dp(10),ui.dp(7))
                background=GradientDrawable().apply {cornerRadius=ui.dp(7).toFloat();setColor(ColorUtils.blendARGB(ui.theme.candidate.toInt(),ui.theme.label.toInt(),.065f))}
                (layoutParams as LinearLayout.LayoutParams).apply {width=-2;gravity=Gravity.END;topMargin=ui.dp(7);bottomMargin=ui.dp(9);leftMargin=ui.dp(24)}
            }
            val parts=turn.optJSONArray("parts")
            if(parts!=null)for(j in 0 until parts.length()){
                val part=parts.getJSONObject(j);val key=id+":"+part.getString("id")
                if(part.optString("type")=="text"){thought(key+":thought",part.optString("thinking"));row(key,part.optString("text"),markdown=true)}else part.optJSONObject("trace")?.let {trace(key,it)}
            }else {
                thought(id+":thought",turn.optString("thinking"));row(id+":text",turn.optString("text"),markdown=true)
                val calls=turn.getJSONArray("traces");for(j in 0 until calls.length())trace(id+":trace:"+j,calls.getJSONObject(j))
            }
            val cards=turn.optJSONArray("cards");if(cards!=null)for(j in 0 until cards.length())cards.getJSONObject(j).takeIf {it.optString("kind")=="settings-link"}?.let {c->row(id+":setting:"+j,"打开设置 →",12f,tap={action("agent_settings:${c.getString("page")}")})}
        }
        row("error",state.optString("error"),12f,true)
        val wantedKeys=wanted.toHashSet()
        rows.keys.toList().filter {it !in wantedKeys}.forEach {list.removeView(rows.remove(it))}
        wanted.forEachIndexed {index,key->val child=rows.getValue(key);if(list.indexOfChild(child)!=index){list.removeView(child);list.addView(child,index)}}
        val targetY=savedY();val chase=follows()
        if(!collapsed&&!(compact&&last==null))scroll.post {
            if(!dragging){
                val anchor=if(compact)null else rows[presentation.anchorTurn+":prompt"].takeIf {presentation.anchorTurn.isNotEmpty()}
                if(anchor!=null){scroll.scrollTo(0,anchor.top);presentation.anchorTurn="";follow(false)}
                else if(chase)scroll.fullScroll(View.FOCUS_DOWN)else if(!restored)scroll.scrollTo(0,targetY)
            };restored=true;saveReading()
        }
    }
    private fun toolIcon(trace:JSONObject)=if(trace.optString("status")=="error")"close_associations"else when(trace.optString("name")){"web_search"->"search";"read_screen"->"select_all";"read_form","move_cursor","read_input"->"edit";"write_input","replace_input","fill_form_field"->"pencil";"set_setting","configure_toolbar","open_keyboard_tool"->"settings";else->"check"}
    private fun toolName(name:String)=when(name){"web_search"->"搜索网络";"read_form"->"读取表单";"fill_form_field"->"填写表单";"write_input"->"写入输入框";"replace_input"->"替换文字";"move_cursor"->"移动光标";"read_input"->"读取输入框";"read_screen"->"读取屏幕";"open_settings"->"打开设置";"set_setting"->"调整设置";"search_settings"->"查找设置";"configure_toolbar"->"调整工具栏";"open_keyboard_tool"->"打开键盘调节";else->name}
}

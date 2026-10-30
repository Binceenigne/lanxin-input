package me.djyx.modularime.ui

import android.view.Gravity
import android.view.View
import android.widget.*

/** Native icon tabs, quiet empty state and fixed action bar; streamed cards update in place. */
class AiPanel(private val ui:KeyboardRoot,selected:String,choose:(String)->Unit,action:(String)->Unit) {
    private val status:TextView
    private val progress:TextView
    private val empty:LinearLayout
    private val scroll:ScrollView
    private val list:LinearLayout
    private val cards=mutableListOf<TextView>()
    private val failures=linkedMapOf<Int,String>()
    private val errorBox:LinearLayout
    private val errorText:TextView
    init {
        ui.resetGhosts();ui.clearAi()
        val box=ui.panel("","assistant",ui.keyboardHeight()+40)
        box.setPadding(0,0,0,0)
        val names=linkedMapOf("reply" to "回复","write" to "写作","proofread" to "润色","translate" to "翻译")
        val header=LinearLayout(ui.context);ui.customHeader(header)
        names.forEach {(id,title)->
            val selectedTab=id==selected
            val cell=FrameLayout(ui.context)
            cell.addView(iconLabel(title,id,if(selectedTab)ui.theme.accent.toInt()else ui.theme.muted.toInt()){choose(id)},FrameLayout.LayoutParams(-1,-1))
            if(selectedTab)cell.addView(View(ui.context).apply {setBackgroundColor(ui.theme.accent.toInt())},FrameLayout.LayoutParams(-1,ui.dp(2),Gravity.BOTTOM).apply {leftMargin=ui.dp(8);rightMargin=ui.dp(8)})
            header.addView(cell,LinearLayout.LayoutParams(0,-1,1f))
        }
        header.addView(ui.actionKey("返回","back_panel","return"),LinearLayout.LayoutParams(ui.dp(42),-1))
        val area=FrameLayout(ui.context);box.addView(area,LinearLayout.LayoutParams(-1,0,1f))
        empty=LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(ui.dp(16),ui.dp(12),ui.dp(16),ui.dp(12));tag="ai_empty"}
        val icon=ImageView(ui.context).apply {setImageDrawable(LucideIcons.drawable(context,selected,ui.theme.accent.toInt(),ui.dp(25)));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO}
        empty.addView(icon,LinearLayout.LayoutParams(ui.dp(28),ui.dp(28)))
        val title=when(selected){"reply"->"回复得体，心意不缺席。";"write"->"把想法，写成想说的话。";"proofread"->"保留本意，让表达更顺畅。";else->"换一种语言，也表达准确。"}
        empty.addView(ui.label(title,17f).apply {gravity=Gravity.CENTER;setTextColor(ui.theme.label.toInt())},LinearLayout.LayoutParams(-1,ui.dp(38)))
        status=ui.label("",12f).apply {gravity=Gravity.CENTER;setTextColor(ui.theme.muted.toInt());maxLines=3;setLineSpacing(ui.dp(2).toFloat(),1f)}
        empty.addView(status,LinearLayout.LayoutParams(-1,-2).apply {topMargin=ui.dp(4)});area.addView(empty,FrameLayout.LayoutParams(-1,-1))
        val results=LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL}
        progress=ui.label("",12f).apply {setTextColor(ui.theme.muted.toInt());maxLines=2}
        results.addView(progress,LinearLayout.LayoutParams(-1,ui.dp(36)))
        val primaryAction=if(selected=="reply")"ai_capture"else if(selected=="write")"ai_prompt"else"ai_process"
        errorBox=LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL;setPadding(ui.dp(12),ui.dp(6),ui.dp(12),ui.dp(4));tag="ai_errors";visibility=View.GONE;ui.surface(this,6)}
        errorBox.addView(ui.label("暂时无法生成",14f).apply {setPadding(0,0,0,0);setCompoundDrawables(LucideIcons.drawable(context,"stop",ui.theme.muted.toInt(),ui.dp(16)),null,null,null);compoundDrawablePadding=ui.dp(6)},LinearLayout.LayoutParams(-1,ui.dp(28)))
        errorText=ui.label("",12f).apply {setPadding(0,0,0,0);setTextColor(ui.theme.muted.toInt());maxLines=6;tag="ai_error_message";accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE}
        errorBox.addView(errorText,LinearLayout.LayoutParams(-1,-2))
        errorBox.addView(ui.button("重试"){action(primaryAction)}.apply {textSize=13f;setTextColor(ui.theme.accent.toInt());gravity=Gravity.CENTER_VERTICAL;setPadding(0,0,0,0);contentDescription="重试生成"},LinearLayout.LayoutParams(-1,ui.dp(40)))
        results.addView(errorBox,LinearLayout.LayoutParams(-1,-2).apply {setMargins(ui.dp(12),0,ui.dp(12),ui.dp(6))})
        scroll=ScrollView(ui.context);list=LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL}
        scroll.addView(list);results.addView(scroll,LinearLayout.LayoutParams(-1,0,1f));results.visibility=View.GONE
        area.addView(results,FrameLayout.LayoutParams(-1,-1));scroll.tag=results
        box.addView(View(ui.context).apply {setBackgroundColor((ui.theme.label.toInt() and 0xffffff) or 0x16000000)},LinearLayout.LayoutParams(-1,ui.dp(1)))
        val controls=LinearLayout(ui.context).apply {tag="ai_footer"}
        box.addView(controls,LinearLayout.LayoutParams(-1,ui.dp(40)))
        fun control(title:String,id:String,primary:Boolean=false){
            controls.addView(ui.button(title){action(id)}.apply {
                textSize=13f;setPadding(ui.dp(4),0,ui.dp(4),0);maxLines=1
                setTextColor(if(primary)ui.theme.accent.toInt()else ui.theme.muted.toInt())
            },LinearLayout.LayoutParams(0,-1,1f))
        }
        control(if(selected=="reply")"截屏回复"else if(selected=="write")"输入指令"else"处理选文",primaryAction,true)
        control("默认动作","ai_default");control("设置","ai_settings:$selected");control("停止","ai_stop")
        status(when(selected){"reply"->"收起键盘，截取聊天，再选一句合适的回复。";"write"->"用拼音、手写或语音输入要求，按回车开始写作。";else->"选中文字后开始；未选中时使用光标前最近一段。"})
    }
    private fun iconLabel(text:String,icon:String,color:Int,click:()->Unit)=ui.button(text,click).apply {
        textSize=13f;setPadding(ui.dp(5),0,ui.dp(5),0);setTextColor(color);gravity=Gravity.CENTER;maxLines=1
        setCompoundDrawables(LucideIcons.drawable(context,icon,color,ui.dp(17)),null,null,null);compoundDrawablePadding=ui.dp(5)
    }
    fun status(text:String){status.text=text;progress.text=text}
    fun prepare(count:Int,select:(Int)->Unit){
        empty.visibility=View.GONE;(scroll.tag as View).visibility=View.VISIBLE
        failures.clear();errorText.text="";errorBox.visibility=View.GONE
        list.removeAllViews();cards.clear()
        repeat(count){index->
            val card=ui.button("正在生成…"){select(index)}.apply {
                gravity=Gravity.CENTER_VERTICAL;textSize=17f;minHeight=ui.dp(64);setPadding(ui.dp(12),ui.dp(10),ui.dp(12),ui.dp(10));isEnabled=false;ui.surface(this,6)
            }
            cards.add(card);list.addView(card,LinearLayout.LayoutParams(-1,-2).apply {setMargins(ui.dp(8),ui.dp(4),ui.dp(8),ui.dp(4))})
        }
    }
    fun result(index:Int,text:String,ready:Boolean){
        if(index in failures)return
        cards.getOrNull(index)?.let {it.text=text;it.isEnabled=ready;it.alpha=if(ready)1f else .8f;it.contentDescription=if(ready)"采用此结果：$text"else text}
    }
    /** Errors are terminal request state, never candidate text or an adoptable partial result. */
    fun error(index:Int,message:String){
        val card=cards.getOrNull(index)?:return
        card.text="";card.contentDescription="";card.setOnClickListener(null);card.isEnabled=false;card.isClickable=false;card.isFocusable=false;card.visibility=View.GONE
        failures[index]=message.trim().ifEmpty {"生成失败，请检查连接后重试"}
        errorText.text=failures.values.distinct().joinToString("\n")
        errorBox.visibility=View.VISIBLE
    }
}

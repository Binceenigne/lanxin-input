package me.djyx.modularime.ui

import android.view.Gravity
import android.widget.*

/** Native, bounded result surface. Streaming updates never replace the view hierarchy. */
class AiPanel(private val ui:KeyboardRoot, selected:String, choose:(String)->Unit, action:(String)->Unit) {
    private val status:TextView
    private val list:LinearLayout
    private val cards=mutableListOf<TextView>()
    private val controls:LinearLayout
    init {
        ui.resetGhosts();ui.clearAi()
        val box=ui.panel("","assistant",ui.keyboardHeight()+40)
        val names=linkedMapOf("reply" to "回复","write" to "写作","proofread" to "润色","translate" to "翻译")
        ui.tabHeader(names.values.toList(),names[selected]?:"写作"){label->choose(names.entries.first {it.value==label}.key)}
        status=ui.label("",12f).apply {setTextColor(ui.theme.muted.toInt());maxLines=2}
        box.addView(status,LinearLayout.LayoutParams(-1,ui.dp(38)))
        val scroll=ScrollView(ui.context);list=LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL}
        scroll.addView(list);box.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        controls=LinearLayout(ui.context);box.addView(controls,LinearLayout.LayoutParams(-1,ui.dp(42)))
        fun control(text:String,id:String){controls.addView(ui.button(text){action(id)}.apply {textSize=13f;setPadding(0,0,0,0)},LinearLayout.LayoutParams(0,-1,1f))}
        control(if(selected=="reply")"截屏回复"else if(selected=="write")"输入指令"else"处理选文",if(selected=="reply")"ai_capture"else if(selected=="write")"ai_prompt"else"ai_process")
        control("默认动作","ai_default");control("设置","ai_settings:$selected");control("停止","ai_stop")
        status(when(selected){"reply"->"截取当前画面，生成可选择的回复";"write"->"输入要求后，按回车开始写作";else->"先选中文字；未选中时使用光标前的最近一段"})
    }
    fun status(text:String){status.text=text}
    fun prepare(count:Int,select:(Int)->Unit){
        list.removeAllViews();cards.clear()
        repeat(count){index->
            val card=ui.button("正在生成…"){select(index)}.apply {
                gravity=Gravity.CENTER_VERTICAL;textSize=17f;minHeight=ui.dp(64);setPadding(ui.dp(12),ui.dp(10),ui.dp(12),ui.dp(10));isEnabled=false
                ui.surface(this,6)
            }
            cards.add(card);list.addView(card,LinearLayout.LayoutParams(-1,-2).apply {setMargins(ui.dp(4),ui.dp(3),ui.dp(4),ui.dp(3))})
        }
    }
    fun result(index:Int,text:String,ready:Boolean){cards.getOrNull(index)?.let {it.text=text;it.isEnabled=ready;it.alpha=if(ready)1f else .8f;it.contentDescription=if(ready)"采用此结果：$text"else text}}
}

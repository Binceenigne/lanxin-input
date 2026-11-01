package me.djyx.modularime.ui

import android.widget.LinearLayout
import android.widget.ScrollView

/** Shared by normal assistant input and its isolated, automatic tutorial. */
object AssistantChoicePanel {
    fun show(ui:KeyboardRoot,title:String,options:Map<String,String>,selected:String,back:()->Unit,choose:(String)->Unit){
        val box=ui.panel("","assistant_choice",ui.keyboardHeight()+20)
        val header=LinearLayout(ui.context)
        header.addView(ui.label(title,15f),LinearLayout.LayoutParams(0,-1,1f))
        header.addView(ui.button("返回",back),LinearLayout.LayoutParams(ui.dp(56),-1));ui.customHeader(header)
        val list=LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL}
        box.addView(ScrollView(ui.context).apply {addView(list)},LinearLayout.LayoutParams(-1,0,1f))
        options.forEach {(id,label)->list.addView(ui.button(label){choose(id)}.apply {
            tag="assistant_choice_$id";setTextColor(if(id==selected)ui.theme.accent.toInt()else ui.theme.label.toInt())
        },LinearLayout.LayoutParams(-1,ui.dp(46)))}
    }
}

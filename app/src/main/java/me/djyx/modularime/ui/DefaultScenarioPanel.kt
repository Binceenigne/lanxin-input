package me.djyx.modularime.ui

import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout

/** Four local choices; the service retains ownership of saving and opening the selected action. */
class DefaultScenarioPanel(ui:KeyboardRoot,selected:String,choose:(String)->Unit) {
    private data class Scenario(val id:String,val title:String,val detail:String)
    init {
        val box=ui.panel("默认动作","ai_default")
        box.setPadding(ui.dp(8),ui.dp(6),ui.dp(8),ui.dp(8))
        box.addView(ui.label("为当前应用选择常用动作",12f).apply {setTextColor(ui.theme.muted.toInt())},LinearLayout.LayoutParams(-1,ui.dp(28)))
        val grid=LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL;tag="ai_default_grid"}
        box.addView(grid,LinearLayout.LayoutParams(-1,0,1f))
        val scenarios=listOf(Scenario("reply","回复","根据聊天画面准备回复"),Scenario("write","写作","输入要求生成文字"),Scenario("proofread","润色","保留原意，调整表达"),Scenario("translate","翻译","转换选文的语言"))
        scenarios.chunked(2).forEach {pair->
            val row=LinearLayout(ui.context)
            pair.forEach {scenario->
                val active=selected==scenario.id
                val color=if(active)ui.theme.accent.toInt()else ui.theme.label.toInt()
                val tile=LinearLayout(ui.context).apply {
                    orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL;setPadding(ui.dp(12),ui.dp(8),ui.dp(12),ui.dp(8))
                    tag="scenario:${scenario.id}";isClickable=true;isFocusable=true
                    contentDescription=scenario.title+"，"+scenario.detail+if(active)"，当前默认"else"，设为默认"
                    ui.selectionCard(this,active)
                    setOnClickListener {ui.feedback.tap(this);choose(scenario.id)}
                }
                val heading=LinearLayout(ui.context).apply {gravity=Gravity.CENTER_VERTICAL}
                heading.addView(ImageView(ui.context).apply {setImageDrawable(LucideIcons.drawable(context,scenario.id,color,ui.dp(22)));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(ui.dp(24),ui.dp(24)))
                heading.addView(ui.label(scenario.title,16f).apply {setTextColor(color);setPadding(ui.dp(7),0,0,0)},LinearLayout.LayoutParams(0,-1,1f))
                heading.addView(ImageView(ui.context).apply {setImageDrawable(LucideIcons.drawable(context,"check",ui.theme.accent.toInt(),ui.dp(16)));visibility=if(active)View.VISIBLE else View.INVISIBLE;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(ui.dp(16),ui.dp(16)))
                tile.addView(heading,LinearLayout.LayoutParams(-1,ui.dp(26)))
                tile.addView(ui.label(scenario.detail,12f).apply {setPadding(0,0,0,0);setTextColor(ui.theme.muted.toInt());maxLines=2},LinearLayout.LayoutParams(-1,-2).apply {topMargin=ui.dp(4)})
                row.addView(tile,LinearLayout.LayoutParams(0,-1,1f).apply {setMargins(ui.dp(4),ui.dp(4),ui.dp(4),ui.dp(4))})
            }
            grid.addView(row,LinearLayout.LayoutParams(-1,0,1f))
        }
    }
}

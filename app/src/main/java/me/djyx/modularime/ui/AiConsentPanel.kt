package me.djyx.modularime.ui

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*

/** Per-app consent uses the same native toolbar surfaces and palette as AI tools. */
class AiConsentPanel(ui:KeyboardRoot,app:String,endpoint:String,keyMissing:Boolean=false,allow:()->Unit={},settings:()->Unit) {
    init {
        ui.resetGhosts();ui.clearAi()
        val box=ui.panel(if(keyMissing)"连接 AI"else"应用授权","ai_consent",ui.keyboardHeight()+32)
        box.setPadding(ui.dp(6),0,ui.dp(6),0)
        val scroll=ScrollView(ui.context);val content=LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL;setPadding(ui.dp(10),ui.dp(12),ui.dp(10),ui.dp(8))}
        scroll.addView(content);box.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val heading=LinearLayout(ui.context).apply {gravity=Gravity.CENTER_VERTICAL}
        heading.addView(ImageView(ui.context).apply {setImageDrawable(LucideIcons.drawable(context,if(keyMissing)"settings"else"private",ui.theme.accent.toInt(),ui.dp(25)));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(ui.dp(36),ui.dp(36)))
        heading.addView(ui.label(if(keyMissing)"设置本机连接"else"仅在允许的应用中使用 AI",18f).apply {setPadding(ui.dp(6),0,0,0);isAccessibilityHeading=true},LinearLayout.LayoutParams(0,-1,1f))
        content.addView(heading,LinearLayout.LayoutParams(-1,ui.dp(42)))
        content.addView(ui.label(if(keyMissing)"API Key 加密保存在本机。保存后即可返回键盘使用。"else"授权由你掌握，可随时在 AI 设置中撤销。",12f).apply {setTextColor(ui.theme.muted.toInt());setPadding(0,ui.dp(4),0,ui.dp(12))},LinearLayout.LayoutParams(-1,-2))
        val appCard=LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL;setPadding(ui.dp(12),ui.dp(10),ui.dp(12),ui.dp(10));background=GradientDrawable().apply {cornerRadius=ui.dp(6).toFloat();setColor((ui.theme.label.toInt() and 0xffffff) or 0x0d000000)}}
        appCard.addView(ui.label("当前应用",11f).apply {setTextColor(ui.theme.muted.toInt());setPadding(0,0,0,0)},LinearLayout.LayoutParams(-1,ui.dp(20)))
        appCard.addView(ui.label(app.ifBlank {"未知应用"},14f).apply {setPadding(0,0,0,0);maxLines=2},LinearLayout.LayoutParams(-1,-2))
        content.addView(appCard,LinearLayout.LayoutParams(-1,-2))
        content.addView(ui.label(if(keyMissing)"请先填写服务地址、模型 ID 和 API Key，再测试连接。"else"你主动使用 AI 时，输入片段和本次截取的画面会发送到：\n$endpoint",12f).apply {setTextColor(ui.theme.muted.toInt());setPadding(0,ui.dp(10),0,ui.dp(4))},LinearLayout.LayoutParams(-1,-2))
        box.addView(View(ui.context).apply {setBackgroundColor((ui.theme.label.toInt() and 0xffffff) or 0x16000000)},LinearLayout.LayoutParams(-1,ui.dp(1)))
        val actions=LinearLayout(ui.context).apply {setPadding(ui.dp(4),ui.dp(4),ui.dp(4),ui.dp(4))}
        fun control(title:String,icon:String,primary:Boolean,click:()->Unit){
            actions.addView(ui.button(title,click).apply {textSize=13f;setPadding(ui.dp(5),0,ui.dp(5),0);val color=if(primary)ui.theme.accent.toInt()else ui.theme.muted.toInt();setTextColor(color);setCompoundDrawables(LucideIcons.drawable(context,icon,color,ui.dp(17)),null,null,null);compoundDrawablePadding=ui.dp(5);if(primary)ui.surface(this,6)},LinearLayout.LayoutParams(0,-1,if(primary)1.3f else 1f))
        }
        if(!keyMissing)control("允许此应用","check",true,allow)
        if(keyMissing){
            actions.gravity=Gravity.CENTER
            actions.addView(ui.button("打开 AI 设置",settings).apply {
                textSize=13f;setTextColor(ui.theme.accent.toInt());background=null
                paintFlags=paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                setPadding(ui.dp(12),0,ui.dp(12),0)
            },LinearLayout.LayoutParams(-2,-1))
        }else control("连接与授权设置","settings",false,settings)
        box.addView(actions,LinearLayout.LayoutParams(-1,ui.dp(50)))
    }
}

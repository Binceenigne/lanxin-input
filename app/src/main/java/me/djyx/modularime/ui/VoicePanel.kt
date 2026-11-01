package me.djyx.modularime.ui

import android.view.Gravity
import android.view.View
import android.widget.*

/** Recording and language selection share one stable panel; completion never navigates away. */
class VoicePanel(private val ui:KeyboardRoot,private val language:()->String,private val choose:(String)->Unit,private val start:()->Unit,private val stop:()->Unit,private val pause:()->Unit={},private val stopAssistant:()->Unit={}){
    private val box=ui.panel("","voice")
    private val content=LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL}
    private val status=ui.label("点击开始录音",13f).apply {gravity=Gravity.CENTER}
    private val wave=VoiceWaveView(ui.context,ui.theme.label.toInt())
    private val prompt=ui.label("",15f).apply {maxLines=3;visibility=View.GONE;setPadding(ui.dp(16),ui.dp(4),ui.dp(16),ui.dp(4))}
    private var assistant=false
    private val control=ui.button("开始录音"){if(working)stopAssistant()else if(recording){controlStop()}else start()}
    var working=false;private set
    var recording=false;private set
    private val languages=linkedMapOf("keyboard" to "随键盘","auto" to "自动","zh" to "普通话","en" to "English")
    init {box.addView(content,LinearLayout.LayoutParams(-1,-1));showContent()}
    private fun header(){ui.centerHeader(languages[language()].orEmpty()){showLanguages()}}
    private fun showContent(){
        content.removeAllViews();content.addView(status,LinearLayout.LayoutParams(-1,ui.dp(32)))
        content.addView(prompt,LinearLayout.LayoutParams(-1,-2))
        content.addView(wave,LinearLayout.LayoutParams(-1,0,1f));content.addView(control,LinearLayout.LayoutParams(-1,ui.dp(48)));header()
    }
    private fun showLanguages(){
        if(working)return
        // Changing language is deliberate and must not restart the microphone.
        if(recording){pause();ended();status.text="点击开始录音"}
        content.removeAllViews()
        ui.centerHeader("选择语言",expanded=true){showContent()}
        val scroll=ScrollView(ui.context);val list=LinearLayout(ui.context).apply {orientation=LinearLayout.VERTICAL}
        scroll.addView(list);content.addView(scroll,LinearLayout.LayoutParams(-1,-1))
        languages.forEach {(id,label)->list.addView(ui.button(label){choose(id);showContent()}.apply {isSelected=id==language();if(isSelected)setTextColor(ui.theme.accent2.toInt())},LinearLayout.LayoutParams(-1,ui.dp(52)))}
    }
    private fun controlStop(){control.isEnabled=false;control.text="正在完成…";stop()}
    fun began(){working=false;transcription();recording=true;control.isEnabled=true;control.text="说完了";status.text="准备识别"}
    fun ended(){if(working)return;recording=false;wave.level(0f);control.isEnabled=true;control.text="开始录音"}
    fun status(text:String){if(!working)status.text=text}
    fun assistantWork(message:String,request:String=""){
        working=true;recording=false;wave.level(0f);control.isEnabled=true;control.text="停止"
        assistantPrompt(request);status.text=message
    }
    fun idle(message:String="点击开始录音"){
        working=false;ended();transcription();status.text=message
    }
    fun level(value:Float){wave.level(value)}
    fun awaitPrompt(){ended();assistantPrompt("");control.text="继续说要求"}
    fun assistantPrompt(text:String){
        assistant=true;status.setTextColor(ui.theme.accent2.toInt());status.text="助手已唤醒 · 继续说你的要求"
        val icon=androidx.appcompat.content.res.AppCompatResources.getDrawable(ui.context,me.djyx.modularime.R.drawable.lucide_sparkles)!!.mutate().apply {setTint(ui.theme.accent2.toInt());setBounds(0,0,ui.dp(16),ui.dp(16))}
        status.setCompoundDrawables(icon,null,null,null);status.compoundDrawablePadding=ui.dp(5)
        prompt.visibility=View.VISIBLE;prompt.text=text.ifBlank {"说完后自动开始写作，指令不会写入聊天框"}
    }
    fun transcription(){
        if(!assistant)return
        assistant=false;status.setTextColor(ui.theme.muted.toInt());status.setCompoundDrawables(null,null,null,null);prompt.visibility=View.GONE;prompt.text=""
    }
}

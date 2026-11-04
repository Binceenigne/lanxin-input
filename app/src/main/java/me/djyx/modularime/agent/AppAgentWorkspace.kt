package me.djyx.modularime.agent

import android.content.Context
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.core.AgentPolicy
import me.djyx.modularime.data.*
import org.json.JSONArray
import org.json.JSONObject

/** App controller survives route changes through process-only sessions, never a database. */
class AppAgentWorkspace(private val context:Context,private val prefs:AppPrefs,private val secrets:SecretStore,
    private val foreground:()->Boolean,private val changed:()->Unit,private val modify:(String,Any)->Unit) {
    companion object {
        val quick=AgentSession(AgentPolicy.Surface.VOCABULARY)
        val actions=setOf("agentSend","agentNew","agentStop","quickExpandSend","quickExpandNew","quickExpandStop","agentUndoSetting")
        private val undo=mutableMapOf<String,Triple<String,Any,Any>>()
    }
    private val remove=AgentSessions.app.listen(changed)
    private val removeQuick=quick.listen(changed)
    private fun allowed()=foreground()&&prefs.flag("aiConsent")&&prefs.allowed(context.packageName)&&!prefs.flag("private")&&!prefs.excluded(context.packageName)
    private fun config()=CompletionClient.Config(prefs.text("apiBase"),secrets.get("apiKey"),prefs.text("model"),reasoningFormat=prefs.text("aiReasoningFormat",AiPreferences.DEFAULT_REASONING_FORMAT))
    fun snapshot()=JSONObject().put("agent",AgentSessions.app.snapshot()).put("quickExpansion",quick.snapshot())
    fun pause(){if(AgentSessions.app.busy)AgentSessions.app.cancel();if(quick.busy)quick.cancel()}
    fun close(){pause();remove();removeQuick()}
    fun configurationChanged(){pause()}
    fun handle(data:JSONObject):Boolean {
        val action=data.optString("action");if(action !in actions)return false
        val session=if(action.startsWith("quick"))quick else AgentSessions.app
        when(action){
            "agentNew","quickExpandNew"->{session.newConversation();if(action=="agentNew")undo.clear()}
            "agentStop","quickExpandStop"->session.cancel()
            "agentUndoSetting"->{
                val id=data.getString("id");val value=undo[id]?:error("这次设置没有可撤回记录")
                val item=AgentSettingCatalog.items.first {it.key==value.first};check(item.value(prefs)==value.third){"设置已再次改变，未覆盖"}
                modify(value.first,value.second);undo.remove(id);changed()
            }
            else->{
                check(allowed()){"请开启云端 AI 并允许蓝心使用"}
                val cfg=config();val tools=AgentTools(session.surface,prefs,cfg,::settings,{key,value->
                    val item=AgentSettingCatalog.items.firstOrNull {it.key==key}?:error("设置不在可操作清单")
                    val old=item.value(prefs);val next=item.parse(value);modify(key,next)
                    val id=java.util.UUID.randomUUID().toString();undo[id]=Triple(key,old,next)
                    AgentTools.success("${item.label}：$old → $next").put("key",key).put("before",old).put("after",next).put("undoId",id).put("page",item.page)
                })
                session.send(data.getString("prompt"),cfg,::allowed,tools,thinking=data.optString("thinking","high"))
            }
        };return true
    }
    private fun settings()=JSONArray(AgentSettingCatalog.items.map {it.json(prefs)})
}

object AgentSettingCatalog {
    data class Item(val key:String,val label:String,val page:String,val default:Any,val min:Int=0,val max:Int=0,val choices:List<String> = emptyList()) {
        fun value(p:AppPrefs):Any=when(default){is Boolean->p.flag(key,default);is Int->p.number(key,default);else->p.text(key,default.toString())}
        fun parse(raw:String):Any=when(default){is Boolean->when(raw){"true"->true;"false"->false;else->error("需要布尔值")};is Int->raw.toInt().also {require(it in min..max)};else->raw.also {require(it in choices)}}
        fun json(p:AppPrefs)=JSONObject().put("key",key).put("label",label).put("page",page).put("value",value(p)).put("type",when(default){is Boolean->"boolean";is Int->"integer";else->"choice"})
            .put("min",min).put("max",max).put("choices",JSONArray(choices))
    }
    val items=listOf(
        Item("haptic","按键触感震动","appearance",true),Item("sound","按键音效","appearance",false),Item("animations","界面动画","appearance",true),
        Item("volume","按键音量","appearance",25,0,100),Item("amplitude","震动强度","appearance",80,1,255),
        Item("keyGapHorizontalDp","键帽左右间距","appearance",2,0,8),Item("keyGapVerticalDp","键帽上下间距","appearance",2,0,8),
        Item("keyWidthPercent","键帽宽度","appearance",100,50,200),Item("keyHeightPercent","键帽高度","appearance",100,50,200),
        Item("fontScale","按键字号","appearance",100,75,125),Item("keyboardWidth","键盘宽度","appearance",100,65,100),Item("rowHeight","按键行高","appearance",62,40,76),
        Item("bottomHeight","底栏高度","appearance",54,42,96),Item("bottomIconSize","底栏图标大小","appearance",28,18,38),Item("bottomMargin","底栏边距","appearance",16,0,64),
        Item("texture","键盘质感","appearance","jelly",choices=listOf("jelly","material","glass","lan","trigger","flat")),
        Item("layout","键盘布局","appearance","full",choices=listOf("full","split","one-handed","floating")),
        Item("touchpadMode","触摸板跟随或摇杆模式","enhancement","follow",choices=listOf("follow","joystick")),
        Item("touchpadEdgeRepeat","触摸板外圈持续移动","enhancement",false),Item("touchpadJoystickSpeed","摇杆速度","enhancement",100,50,200),
        Item("spaceTouchpad","空格触摸板开关","enhancement",true),Item("editTouchpad","文字编辑触摸板","enhancement",false),
        Item("aiInputMode","输入补全开关","completion",false),Item("aiInline","智能联想开关","prediction",false),Item("aiProofread","拼写建议开关","spelling",false),
        Item("aiDelay","输入补全等待时间","completion",500,200,2000),Item("aiInlineDelay","智能联想等待时间","prediction",500,200,2000),Item("aiSpellDelay","拼写建议等待时间","spelling",1000,200,3000),
        Item("swipeDeletePreedit","左滑退格清除音节","enhancement",true),Item("spaceDoubleSwipeSelect","双击空格滑动选择","enhancement",true),
        Item("spaceHoldVoice","按住空格语音","enhancement",true),Item("globalHandwriting","快捷手写","enhancement",true),
        Item("stylusHaptic","手写笔摩擦反馈","stylus",true),Item("stylusQuickInk","手写笔快捷手写","stylus",true),Item("stylusHapticStrength","手写笔摩擦强度","stylus",45,0,100),
        Item("flick","按键上滑副字符","enhancement",true),Item("longPressHints","长按副字符提示","enhancement",true),
        Item("aiWake","关键词唤醒小蓝","keywords",false),Item("speechLively","语音自动添加表情","speech",false),
        Item("speechExpressionStyle","语音表情风格","speech","emoji",choices=listOf("emoji","kaomoji")),
        Item("aiUndoBadge","显示AI完成撤销按钮","service",true),Item("aiUndoFade","撤销按钮渐隐","service",true),
        Item("aiUndoDuration","撤销按钮显示时长","service",1500,500,10000),Item("aiUndoPosition","撤销按钮位置","service","caret",choices=listOf("left","right","caret"))
    )
    val pages=setOf("speech","speech-api","service","appearance","vocabulary","ai","enhancement","hardware","stylus","privacy","completion","prediction","spelling","assistant","reply","write","proofread","translate","keywords","authorization","models","demos")
}

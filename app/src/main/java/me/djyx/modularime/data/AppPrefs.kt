package me.djyx.modularime.data

import android.content.Context
import android.content.res.Configuration
import me.djyx.modularime.core.*

class AppPrefs(val context:Context) {
    val raw=context.getSharedPreferences("preferences",Context.MODE_PRIVATE)
    init {
        if(!raw.contains("aiApps"))raw.edit().putString("aiApps",context.packageName).apply()
        if(!raw.contains("rowHeight"))raw.edit().putInt("rowHeight",Layouts.referenceRowHeight(context.resources.displayMetrics.widthPixels/context.resources.displayMetrics.density)).apply()
        if(raw.contains("toolbar")){
            val saved=raw.getString("toolbar",null);val normalized=ToolbarConfig.normalize(saved).joinToString(",")
            if(saved!=normalized)raw.edit().putString("toolbar",normalized).apply()
        }
        // Preserve an explicitly customized legacy alias, while adding the common action rules.
        if(!raw.contains("aiWakeRules") && raw.contains("aiWakeWord")){
            val legacy=raw.getString("aiWakeWord","小蓝").orEmpty().trim()
            val defaults=AiPreferences.wakeRules(AiPreferences.DEFAULT_WAKE_RULES)
            if(legacy.isNotBlank() && legacy.length<=24 && legacy.none {it.isISOControl()} && defaults.none {it.word.equals(legacy,true)})
                raw.edit().putString("aiWakeRules",AiPreferences.serializeWakeRules(defaults+AiPreferences.WakeRule(legacy,"panel",true))).apply()
        }
    }
    fun text(key:String,default:String="")=raw.getString(key,default)?:default
    fun flag(key:String,default:Boolean=false)=raw.getBoolean(key,default)
    fun number(key:String,default:Int)=raw.getInt(key,default)
    fun put(key:String,value:String){
        if(key in AiPreferences.passiveThinkingDefaults)AiPreferences.validatePassiveThinking(key,value)
        val normalized=when(key){"aiUndoPosition"->value.also {require(it in AiNoticePreferences.choices.getValue(key))};"toolbar"->ToolbarConfig.normalize(value).joinToString(",");"model"->AiPreferences.validateModel(value,allowEmpty=true);"fimBaseUrl"->AiPreferences.validateBaseUrl(value,allowEmpty=true);"aiCompletionMode"->AiPreferences.validateCompletionMode(value);"aiReasoningFormat"->AiPreferences.validateReasoningFormat(value);"speechExpressionEngine"->value.also {require(it in setOf("llm","bailian"))};"touchpadMode"->value.also {require(it in setOf("follow","joystick"))};else->value}
        val edit=raw.edit().putString(key,normalized)
        if(key=="aiTranslateLanguages"&&normalized.isNotBlank())edit.putString("aiTranslateLanguage",AssistantPreferences.languageOrder(normalized).first())
        if(key=="aiTranslateLanguage"&&normalized in AssistantPreferences.languages){
            val order=AssistantPreferences.orderedLanguages(this).keys
            edit.putString("aiTranslateLanguages",org.json.JSONArray(listOf(normalized)+order.filter {it!=normalized}).toString())
        }
        if(key=="apiBase"&&text(key)!=normalized){edit.putString("cloudSpeechBinding","");if(!SpeechApiPreferences.independent(this))edit.putString("speechBackend","local")}
        edit.apply()
    }
    fun put(key:String,value:Boolean){raw.edit().putBoolean(key,value).apply()}
    fun put(key:String,value:Int){raw.edit().putInt(key,value).apply {if(key=="floatX"||key=="floatY")remove(key+"Fine")}.apply()}
    fun completionMode()=text("aiCompletionMode",AiPreferences.DEFAULT_COMPLETION_MODE).takeIf {it in AiPreferences.completionModes}?:AiPreferences.DEFAULT_COMPLETION_MODE
    var mode:InputMode
        get()=runCatching {InputMode.valueOf(text("mode","ZH26"))}.getOrDefault(InputMode.ZH26)
        set(value){put("mode",value.name)}
    fun toolbarItems():List<String> = ToolbarConfig.normalize(raw.getString("toolbar",null))
    fun actionList(key:String,default:List<String>,max:Int=8):List<String> = if(key=="toolbar")toolbarItems()else text(key,default.joinToString(","))
        .split(',').map {it.trim()}.filter {it in Layouts.actions}.let {if(key=="bottomActions")it else it.distinct()}.take(max).ifEmpty {default}
    fun spaceTouchpad()=flag("spaceTouchpad",true)&&text("touchpadLocation","space")!="bottom"
    fun touchpadMode()=TouchpadJoystick.Mode.fromPreference(text("touchpadMode","follow"))
    fun touchpadJoystickSpeed()=number("touchpadJoystickSpeed",TouchpadJoystick.DEFAULT_SPEED_PERCENT)
        .coerceIn(TouchpadJoystick.MIN_SPEED_PERCENT,TouchpadJoystick.MAX_SPEED_PERCENT)
    /** Conflicting imported or partially updated preferences must never cover center tools. */
    fun bottomTouchpad()=flag("spaceTouchpad",true)&&text("touchpadLocation","space")=="bottom"&&
        text("bottomMode","system")=="accessory"&&actionList("bottomActions",listOf("ime","hide"),6).size<=2
    fun gestureConflict(key:String,value:Any):String? {
        if(key=="bottomMode"&&value=="system")return null
        val enabled=if(key=="spaceTouchpad")value as Boolean else if(key=="touchpadLocation")true else flag("spaceTouchpad",true)
        val location=if(key=="touchpadLocation")value as String else text("touchpadLocation","space")
        val actions=if(key=="bottomActions")(value as String).split(',')else actionList("bottomActions",listOf("ime","hide"),6)
        if(!enabled||location!="bottom"||actions.size<=2)return null
        return if(key in setOf("spaceTouchpad","touchpadLocation"))"center_tools"else"bottom_touchpad"
    }
    /** The native settings bridge and IME use the same explicit, atomic conflict resolution. */
    fun setGesturePreference(key:String,value:Any,confirmed:Boolean=false):Boolean {
        when(key){
            "spaceTouchpad"->require(value is Boolean)
            "touchpadLocation"->require(value is String&&value in setOf("space","bottom"))
            "bottomMode"->require(value is String&&value in setOf("system","accessory"))
            "bottomActions"->{require(value is String);val items=value.split(',');require(items.size in 1..6&&items.all {it in Layouts.actions})}
            else->error("Unsupported gesture preference")
        }
        val conflict=gestureConflict(key,value)
        if(conflict!=null&&!confirmed)return false
        val edit=raw.edit()
        if(value is Boolean)edit.putBoolean(key,value)else edit.putString(key,value as String)
        if(key=="touchpadLocation")edit.putBoolean("spaceTouchpad",true)
        if(key in setOf("touchpadLocation","spaceTouchpad")&&
            (if(key=="touchpadLocation")value=="bottom"else value==true&&text("touchpadLocation","space")=="bottom")){
            edit.putString("bottomMode","accessory")
            if(conflict=="center_tools"){
                val actions=actionList("bottomActions",listOf("ime","hide"),6)
                edit.putString("bottomActions",listOf(actions.first(),actions.last()).joinToString(","))
            }
        }
        if(conflict=="bottom_touchpad")edit.putBoolean("spaceTouchpad",false)
        edit.apply();return true
    }
    fun theme():ThemeTokens {
        val dark=(context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES
        val customThemes=AppearancePreferences.customThemes(text("customThemes","[]"))
        val current=text("theme","porcelain")
        val currentIsDark=customThemes.firstOrNull {it.id==current}?.dark?:ThemeTokens.get(current).dark
        val lightId=text("themeLight",if(currentIsDark)"porcelain"else current)
        val darkId=text("themeDark",if(raw.contains("theme"))"dark"else"ink")
        val background=hasBackground()
        val id=if(background)current else when(text("colorMode","custom")){"dark"->darkId;"light"->lightId;"system"->if(dark)darkId else lightId;else->current}
        val preview=if(flag("settingsAppearancePreview"))runCatching {
            val item=org.json.JSONObject(text("settingsThemePreview")).put("id","custom_preview")
            AppearancePreferences.customThemes(org.json.JSONArray().put(item).toString()).singleOrNull()
        }.getOrNull()else null
        val base=preview?:customThemes.firstOrNull {it.id==id}?:ThemeTokens.get(id)
        fun c(k:String,d:Long)=ThemeTokens.color(text("color.$id.$k"))?:d
        val colors=if(preview!=null)base else base.copy(canvas=c("canvas",base.canvas),candidate=c("candidate",base.candidate),label=c("label",base.label),muted=c("muted",base.muted),accent=c("accent",base.accent),accent2=c("accent2",base.accent2),fill=c("fill",base.fill),border=c("border",base.border))
        if(!background)return colors.readable()
        val average=ThemeTokens.color(text("backgroundAverage"))?:0xffdfe4eaL
        val text=ThemeTokens.color(text("backgroundTextColor","auto"))?:ThemeContrast.textOn(average)
        val isDark=ThemeContrast.luminance(average)<.3
        val palette=flag("backgroundPaletteEnabled",false)||preview!=null
        val fill=if(palette)colors.fill else if(isDark)0xff28313aL else 0xfff5f6f8L
        val accent=if(palette)colors.accent else ThemeContrast.mix(average,text,.75f)
        val accent2=if(palette)colors.accent2 else ThemeContrast.mix(average,text,.60f)
        return colors.copy(id="background",canvas=average,candidate=ThemeContrast.mix(average,text,.07f),label=text,muted=ThemeContrast.mix(average,text,.76f),accent=ThemeContrast.readable(accent,listOf(average),3.0),accent2=ThemeContrast.readable(accent2,listOf(average),3.0),fill=fill,border=if(palette)colors.border else ThemeContrast.mix(average,text,.24f),dark=isDark)
    }
    fun texture()=KeyboardTexture.get(text("texture","jelly"))
    fun hasBackground()=flag("backgroundEnabled",true)&&BackgroundCoverage.any(::flag)&&java.io.File(context.filesDir,"keyboard-background").isFile
    fun bottomBarColor():Int=if(hasBackground())(ThemeTokens.color(text("backgroundBarColor","auto"))?:ThemeTokens.color(text("backgroundBottomAverage"))?:theme().canvas).toInt()else theme().canvas.toInt()
    fun inkColor():Int {
        val theme=theme()
        return (ThemeTokens.color(text("inkColor"))?:ThemeContrast.readable(theme.label,listOf(theme.canvas),4.5)).toInt()
    }
    fun allowed(pkg:String)=text("aiApps").lineSequence().map {it.trim()}.any {it==pkg && it.isNotEmpty()}
    fun excluded(pkg:String)=text("excludedApps").lineSequence().map {it.trim()}.any {it==pkg && it.isNotEmpty()}
    fun aiWakeRules():List<AiPreferences.WakeRule> = runCatching {AiPreferences.wakeRules(text("aiWakeRules",AiPreferences.DEFAULT_WAKE_RULES))}
        .getOrElse {AiPreferences.wakeRules(AiPreferences.DEFAULT_WAKE_RULES)}
    fun resetToolbar(){put("toolbar",Layouts.defaultToolbar.joinToString(","));put("bottomActions","ime,hide")}
}

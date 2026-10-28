package me.djyx.modularime.data

import android.content.Context
import android.content.res.Configuration
import me.djyx.modularime.core.*

class AppPrefs(val context:Context) {
    val raw=context.getSharedPreferences("preferences",Context.MODE_PRIVATE)
    fun text(key:String,default:String="")=raw.getString(key,default)?:default
    fun flag(key:String,default:Boolean=false)=raw.getBoolean(key,default)
    fun number(key:String,default:Int)=raw.getInt(key,default)
    fun put(key:String,value:String){raw.edit().putString(key,value).apply()}
    fun put(key:String,value:Boolean){raw.edit().putBoolean(key,value).apply()}
    fun put(key:String,value:Int){raw.edit().putInt(key,value).apply()}
    var mode:InputMode
        get()=runCatching {InputMode.valueOf(text("mode","ZH26"))}.getOrDefault(InputMode.ZH26)
        set(value){put("mode",value.name)}
    fun actionList(key:String,default:List<String>,max:Int=8):List<String> = text(key,default.joinToString(","))
        .split(',').map {it.trim()}.filter {it in Layouts.actions}.distinct().take(max).ifEmpty {default}
    fun theme():ThemeTokens {
        val dark=(context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES
        val id=when(text("colorMode","custom")){"dark"->"dark";"light"->text("theme","blue");"system"->if(dark) "dark" else text("theme","blue");else->text("theme","blue")}
        val base=ThemeTokens.get(id)
        fun c(k:String,d:Long)=ThemeTokens.color(text("color.$id.$k"))?:d
        return base.copy(canvas=c("canvas",base.canvas),candidate=c("candidate",base.candidate),label=c("label",base.label),muted=c("muted",base.muted),accent=c("accent",base.accent),accent2=c("accent2",base.accent2),fill=c("fill",base.fill),border=c("border",base.border))
    }
    fun allowed(pkg:String)=text("aiApps").lineSequence().map {it.trim()}.any {it==pkg && it.isNotEmpty()}
    fun excluded(pkg:String)=text("excludedApps").lineSequence().map {it.trim()}.any {it==pkg && it.isNotEmpty()}
    fun resetToolbar(){put("toolbar",Layouts.defaultToolbar.joinToString(","));put("bottomActions","ime,hide")}
}

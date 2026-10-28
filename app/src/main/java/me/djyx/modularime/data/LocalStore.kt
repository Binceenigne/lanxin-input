package me.djyx.modularime.data

import android.content.Context
import me.djyx.modularime.core.TextSafety
import org.json.JSONArray
import org.json.JSONObject

/** Explicit capture only: no background clipboard observer and no all-keystroke log. */
class LocalStore(context:Context) {
    private val secrets=SecretStore(context)
    private val prefs=context.getSharedPreferences("personal",Context.MODE_PRIVATE)
    data class Clip(val text:String,val pinned:Boolean=false)
    fun clips():List<Clip> = runCatching {
        val a=JSONArray(secrets.get("clips").ifEmpty {"[]"})
        (0 until a.length()).map {a.getJSONObject(it)}.map {Clip(it.getString("text"),it.optBoolean("pinned"))}
    }.getOrDefault(emptyList())
    private fun write(clips:List<Clip>) {
        val a=JSONArray();clips.take(100).forEach {a.put(JSONObject().put("text",it.text).put("pinned",it.pinned))};secrets.put("clips",a.toString())
    }
    fun capture(text:String) {
        if(text.isBlank() || text.length>4096 || TextSafety.looksSecret(text))return
        val old=clips();val pin=old.firstOrNull {it.text==text}?.pinned?:false
        write((listOf(Clip(text,pin))+old.filter {it.text!=text}).sortedByDescending {it.pinned})
    }
    fun delete(text:String)=write(clips().filter {it.text!=text})
    fun pin(text:String)=write(clips().map {if(it.text==text)it.copy(pinned=!it.pinned)else it}.sortedByDescending {it.pinned})
    fun clearClips()=secrets.remove("clips")
    fun englishCounts():Map<String,Int> = prefs.all.mapNotNull {(k,v)->if(k.startsWith("en.") && v is Int)k.removePrefix("en.") to v else null}.toMap()
    fun learnEnglish(text:String){if(!text.matches(Regex("[A-Za-z']{1,32}")))return;val k="en."+text.lowercase();prefs.edit().putInt(k,(prefs.getInt(k,0)+1).coerceAtMost(100000)).apply()}
    fun clearEnglish(){prefs.edit().clear().apply()}
}

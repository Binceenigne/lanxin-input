package me.djyx.modularime.data

import me.djyx.modularime.core.ThemeTokens
import org.json.JSONArray
import org.json.JSONObject

/** Shared native bridge / backup validation for named eight-colour palettes. */
object AppearancePreferences {
    const val MAX_CUSTOM_THEMES=24
    val keyGapRanges=mapOf("keyGapHorizontalDp" to Triple(0,8,2),"keyGapVerticalDp" to Triple(0,8,2))
    /** Missing axes inherit the old common gap independently, including old backups. */
    fun keyGapDp(key:String,number:(String,Int)->Int):Int {
        val range=requireNotNull(keyGapRanges[key])
        return number(key,number("gapDp",range.third).coerceIn(range.first,range.second)).coerceIn(range.first,range.second)
    }
    fun keyGapDp(prefs:AppPrefs,key:String)=keyGapDp(key,prefs::number)
    private val customId=Regex("custom_[A-Za-z0-9_-]{1,48}")
    fun validThemeId(id:String)=ThemeTokens.allPresets.any {it.id==id} || customId.matches(id)
    fun validateCustomThemes(value:String):String {
        require(value.length<=32768)
        val themes=JSONArray(value);require(themes.length()<=MAX_CUSTOM_THEMES)
        val ids=mutableSetOf<String>()
        for(i in 0 until themes.length()){
            val theme=themes.getJSONObject(i)
            require(theme.keys().asSequence().toSet()==setOf("id","name","dark","colors"))
            require(theme.get("id") is String&&theme.get("name") is String)
            val id=theme.getString("id");require(customId.matches(id)&&ids.add(id))
            val name=theme.getString("name");require(name.isNotBlank()&&name.length<=40&&name.none {it.isISOControl()})
            require(theme.get("dark") is Boolean)
            val colors=theme.getJSONObject("colors")
            require(colors.keys().asSequence().toSet()==ThemeTokens.colorSlots.toSet())
            ThemeTokens.colorSlots.forEach {key->require(colors.get(key) is String && colors.getString(key).matches(Regex("#[0-9a-fA-F]{6}")))}
        }
        return themes.toString()
    }
    fun customThemes(value:String):List<ThemeTokens> = runCatching {
        val array=JSONArray(validateCustomThemes(value))
        (0 until array.length()).map {index->
            val item=array.getJSONObject(index);val colors=item.getJSONObject("colors")
            fun c(key:String)=ThemeTokens.color(colors.getString(key))!!
            ThemeTokens(item.getString("id"),item.getString("name"),c("canvas"),c("candidate"),c("label"),c("muted"),c("accent"),c("accent2"),c("fill"),c("border"),item.getBoolean("dark"))
        }
    }.getOrDefault(emptyList())
}

package me.djyx.modularime.data

import android.content.Context
/** Personal counts share the reset boundary with adopted AI words. Clipboard is never retained here. */
class LocalStore(context:Context) {
    private val secrets=SecretStore(context)
    private val prefs=context.getSharedPreferences("personal",Context.MODE_PRIVATE)
    @Volatile private var counts:Map<String,Int>?=null
    private val changed=android.content.SharedPreferences.OnSharedPreferenceChangeListener {_,key->
        if(key==null||key.startsWith("en."))synchronized(this){counts=null}
    }
    init {prefs.registerOnSharedPreferenceChangeListener(changed)}
    /** Explicit cleanup of a legacy preference only; never decrypts or migrates its content. */
    fun clearClips()=secrets.remove("clips")
    fun englishCounts():Map<String,Int> = counts?:synchronized(this){counts?:prefs.all.mapNotNull {(k,v)->if(k.startsWith("en.") && v is Int)k.removePrefix("en.") to v else null}.toMap().also {counts=it}}
    fun learnEnglish(text:String){if(!text.matches(englishWord))return;val k="en."+text.lowercase(java.util.Locale.ROOT);synchronized(this){counts=null};prefs.edit().putInt(k,(prefs.getInt(k,0)+1).coerceAtMost(100000)).apply()}
    /** Legacy name: clear every personal learning item, including AI adoption counters and words. */
    fun clearEnglish(){synchronized(this){counts=null};prefs.edit().clear().apply()}
    fun close(){prefs.unregisterOnSharedPreferenceChangeListener(changed)}
    companion object {private val englishWord=Regex("[A-Za-z']{1,32}")}
}

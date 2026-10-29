package me.djyx.modularime.data

import android.content.Context
/** Personal counts share the reset boundary with adopted AI words. Clipboard is never retained here. */
class LocalStore(context:Context) {
    private val secrets=SecretStore(context)
    private val prefs=context.getSharedPreferences("personal",Context.MODE_PRIVATE)
    /** Explicit cleanup of a legacy preference only; never decrypts or migrates its content. */
    fun clearClips()=secrets.remove("clips")
    fun englishCounts():Map<String,Int> = prefs.all.mapNotNull {(k,v)->if(k.startsWith("en.") && v is Int)k.removePrefix("en.") to v else null}.toMap()
    fun learnEnglish(text:String){if(!text.matches(Regex("[A-Za-z']{1,32}")))return;val k="en."+text.lowercase();prefs.edit().putInt(k,(prefs.getInt(k,0)+1).coerceAtMost(100000)).apply()}
    /** Legacy name: clear every personal learning item, including AI adoption counters and words. */
    fun clearEnglish(){prefs.edit().clear().apply()}
}

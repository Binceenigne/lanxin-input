package me.djyx.modularime.data

import me.djyx.modularime.speech.CloudSpeechProbe

/** Credential sources remain separate; a verified binding belongs to exactly one source. */
object SpeechApiPreferences {
    const val SWITCH="speechIndependentApi"
    const val KEY="speechApiKey"
    const val BASE="speechApiBase"
    const val MODEL="speechApiModel"
    const val BINDING="speechApiBinding"
    val texts=mapOf(BASE to "", MODEL to "")
    fun independent(prefs:AppPrefs)=prefs.flag(SWITCH)
    fun key(prefs:AppPrefs)=if(independent(prefs))KEY else "apiKey"
    fun base(prefs:AppPrefs)=prefs.text(if(independent(prefs))BASE else "apiBase")
    fun modelKey(prefs:AppPrefs)=if(independent(prefs))MODEL else "cloudSpeechModel"
    fun model(prefs:AppPrefs)=prefs.text(modelKey(prefs)).ifBlank {CloudSpeechProbe.DEFAULT_MODEL}
    fun bindingKey(prefs:AppPrefs)=if(independent(prefs))BINDING else "cloudSpeechBinding"
    fun binding(prefs:AppPrefs)=prefs.text(bindingKey(prefs))
    fun affects(prefs:AppPrefs,key:String?)=key==null||key==SWITCH||key in setOf("speechBackend","aiConsent","private","aiApps","excludedApps")||
        if(independent(prefs))key in setOf(BASE,MODEL,BINDING)else key in setOf("apiBase","cloudSpeechModel","cloudSpeechBinding")
    fun configured(prefs:AppPrefs)=binding(prefs).isNotBlank()&&CloudSpeechProbe.isSupportedBase(base(prefs))&&runCatching {CloudSpeechProbe.validateModel(model(prefs))}.isSuccess
    fun invalidateShared(prefs:AppPrefs){
        val edit=prefs.raw.edit().putString("cloudSpeechBinding","")
        if(!independent(prefs))edit.putString("speechBackend","local")
        edit.apply()
    }
    fun invalidateActive(prefs:AppPrefs){prefs.raw.edit().putString(bindingKey(prefs),"").putString("speechBackend","local").apply()}
    fun chooseIndependent(prefs:AppPrefs,enabled:Boolean){
        if(enabled==independent(prefs))return
        // A source change never silently starts an untested remote session.
        prefs.raw.edit().putBoolean(SWITCH,enabled).putString("speechBackend","local").apply()
    }
}

package me.djyx.modularime.settings

import android.content.Context
import me.djyx.modularime.data.AiPreferences
import me.djyx.modularime.speech.CloudSpeechProbe
import org.json.JSONObject
import java.net.URI

/** Optional private-build asset. The credential never enters Vue snapshots or Git. */
internal class BetaEnrollment private constructor(val base:String,val model:String,private val key:String,private val code:String,private val speechBase:String,private val speechModel:String){
    fun accepts(value:String)=value==code
    fun credential(base:String,model:String):String {require(this.base==base&&this.model==model);return key}
    fun speechConfig()=CloudSpeechProbe.Config(speechBase,key,speechModel)
    companion object {
        fun load(context:Context):BetaEnrollment?=runCatching {
            val data=context.assets.open("beta-enrollment.json").bufferedReader().use {JSONObject(it.readText())}
            val base=data.getString("base").trimEnd('/');val uri=URI(base)
            require(uri.scheme=="https"&&!uri.host.isNullOrBlank()&&uri.userInfo==null&&uri.query==null&&uri.fragment==null)
            val key=data.getString("key");require(key.length in 16..8192)
            val code=data.getString("code");require(code.length in 4..32)
            val speechBase=data.optString("speechBase",base).trimEnd('/')
            require(CloudSpeechProbe.isSupportedBase(speechBase))
            val speechModel=CloudSpeechProbe.validateModel(data.optString("speechModel",CloudSpeechProbe.DEFAULT_MODEL))
            BetaEnrollment(base,AiPreferences.validateModel(data.getString("model")),key,code,speechBase,speechModel)
        }.getOrNull()
    }
}

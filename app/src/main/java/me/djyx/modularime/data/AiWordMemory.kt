package me.djyx.modularime.data

import android.content.Context
import me.djyx.modularime.core.AiWordHistory
import me.djyx.modularime.core.PinyinReadingValidator
import org.json.JSONObject

/** Bounded personal words; never retains unaccepted suggestions or editor context. */
class AiWordMemory(context:Context,private val now:()->Long=System::currentTimeMillis) {
    private val prefs=context.getSharedPreferences("personal",Context.MODE_PRIVATE)
    private val settings=context.getSharedPreferences("preferences",Context.MODE_PRIVATE)
    private var saved:String?=null
    private var resetEpoch:Int?=null
    private var history=AiWordHistory(now=now)
    private fun current():AiWordHistory {
        val value=prefs.getString(PREF_KEY,"").orEmpty()
        val reset=settings.getInt("resetLearning",0)
        if(value!=saved || reset!=resetEpoch){history=runCatching {if(value.isEmpty())AiWordHistory(now=now)else parse(JSONObject(value),now)}.getOrElse {AiWordHistory(now=now)};saved=value;resetEpoch=reset}
        return history
    }
    private fun persist(){saved=encode(history).toString();prefs.edit().putString(PREF_KEY,saved).apply()}
    @Synchronized fun exposure(kind:AiWordHistory.Kind)=current().exposure(kind)
    @Synchronized fun shown(exposure:AiWordHistory.Exposure?,allowed:Boolean):Boolean = current().shown(exposure,allowed).also {if(it)persist()}
    @Synchronized fun accept(exposure:AiWordHistory.Exposure?,text:String,hostAccepted:Boolean,allowed:Boolean):Boolean = current().accept(exposure,text,hostAccepted,allowed).also {if(it)persist()}
    @Synchronized fun reuse(text:String,allowed:Boolean):Boolean = current().reuse(text,allowed).also {if(it)persist()}
    @Synchronized fun learn(text:String,hostAccepted:Boolean,allowed:Boolean):Boolean = current().learn(text,hostAccepted,allowed).also {if(it)persist()}
    @Synchronized fun weights(allowed:Boolean)=if(allowed)current().weights(true)else emptyMap()
    @Synchronized fun contains(text:String)=current().contains(text)
    @Synchronized fun learnAssociation(context:String,text:String,hostAccepted:Boolean,allowed:Boolean):Boolean = current().learnAssociation(context,text,hostAccepted,allowed).also {if(it)persist()}
    @Synchronized fun pinyin(raw:String,readings:PinyinReadingValidator?,allowed:Boolean)=current().pinyin(raw,readings,allowed)
    @Synchronized fun english(raw:String,allowed:Boolean)=current().english(raw,allowed)
    @Synchronized fun associations(context:String,allowed:Boolean)=current().associations(context,allowed)
    @Synchronized fun reuseAssociation(context:String,text:String,allowed:Boolean):Boolean = current().reuseAssociation(context,text,allowed).also {if(it)persist()}
    @Synchronized fun counter(kind:AiWordHistory.Kind)=current().counter(kind)
    @Synchronized fun snapshot():JSONObject=encode(current())

    companion object {
        const val PREF_KEY="aiWordMemory"
        private fun encode(history:AiWordHistory)=JSONObject().put("version",1).put("words",history.serializedWords()).also {obj->
            AiWordHistory.Kind.values().forEach {kind->val count=history.counter(kind);obj.put(kind.id,JSONObject().put("shown",count.shown).put("accepted",count.accepted))}
        }
        private fun parse(obj:JSONObject,now:()->Long):AiWordHistory {
            require(obj.keys().asSequence().toSet()==setOf("version","words","spell","inline") && obj.get("version")==1)
            require(obj.get("words") is String);val words=obj.getString("words");require(words.length<=196608)
            val counts=AiWordHistory.Kind.values().associateWith {kind->
                val count=obj.getJSONObject(kind.id);require(count.keys().asSequence().toSet()==setOf("shown","accepted"))
                fun number(key:String):Long {val value=count.get(key);require(value is Int || value is Long);return (value as Number).toLong()}
                AiWordHistory.Counter(number("shown"),number("accepted"))
            }
            return AiWordHistory(words,counts,now=now).also {require(it.serializedWords()==words)}
        }
        fun validateSnapshot(obj:JSONObject){parse(obj,System::currentTimeMillis)}
    }
}

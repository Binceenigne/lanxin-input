package me.djyx.modularime.data

import android.content.Context
import me.djyx.modularime.core.AiWordHistory
import me.djyx.modularime.core.PinyinReadingValidator
import me.djyx.modularime.core.SpellingChoiceHistory
import org.json.JSONObject

/** Bounded personal words; never retains unaccepted suggestions or editor context. */
class AiWordMemory(context:Context,private val now:()->Long=System::currentTimeMillis) {
    private val prefs=context.getSharedPreferences("personal",Context.MODE_PRIVATE)
    private val settings=context.getSharedPreferences("preferences",Context.MODE_PRIVATE)
    private var saved:String?=null
    private var resetEpoch:Int?=null
    private var history=AiWordHistory(now=now)
    private var spellingChoices=SpellingChoiceHistory(now=now)
    private var cachedWeights:Map<String,Double>?=null
    private var weightBucket=Long.MIN_VALUE
    private var cachedLookup:AiWordHistory.Lookup?=null
    private var lookupBucket=Long.MIN_VALUE
    private fun current():AiWordHistory {
        val value=prefs.getString(PREF_KEY,"").orEmpty()
        val reset=settings.getInt("resetLearning",0)
        if(value!=saved || reset!=resetEpoch){
            val loaded=runCatching {if(value.isEmpty())Stored(AiWordHistory(now=now),SpellingChoiceHistory(now=now))else parse(JSONObject(value),now)}
                .getOrElse {Stored(AiWordHistory(now=now),SpellingChoiceHistory(now=now))}
            history=loaded.words;spellingChoices=loaded.spellingChoices
            saved=value;resetEpoch=reset;cachedWeights=null;cachedLookup=null
        }
        return history
    }
    private fun persist(){cachedWeights=null;cachedLookup=null;saved=encode(history,spellingChoices).toString();prefs.edit().putString(PREF_KEY,saved).apply()}
    @Synchronized fun exposure(kind:AiWordHistory.Kind)=current().exposure(kind)
    @Synchronized fun shown(exposure:AiWordHistory.Exposure?,allowed:Boolean):Boolean = current().shown(exposure,allowed).also {if(it)persist()}
    @Synchronized fun accept(exposure:AiWordHistory.Exposure?,text:String,hostAccepted:Boolean,allowed:Boolean):Boolean = current().accept(exposure,text,hostAccepted,allowed).also {if(it)persist()}
    @Synchronized fun reuse(text:String,allowed:Boolean):Boolean = current().reuse(text,allowed).also {if(it)persist()}
    @Synchronized fun learn(text:String,hostAccepted:Boolean,allowed:Boolean):Boolean = current().learn(text,hostAccepted,allowed).also {if(it)persist()}
    @Synchronized fun learnSpellingChoice(raw:String,text:String,hostAccepted:Boolean,allowed:Boolean):Boolean {
        if(!allowed||!hostAccepted)return false
        current()
        return spellingChoices.record(raw,text,hostAccepted,true).also {if(it)persist()}
    }
    @Synchronized fun spellingChoiceWeights(raw:String,allowed:Boolean):Map<String,Double> {
        if(!allowed)return emptyMap()
        current()
        return spellingChoices.weights(raw,true)
    }
    /** Heat changes only on the existing half-hour bucket or an accepted learning mutation.
     * Publishing a new native frame must not rebuild all 512 word weights on every key. */
    @Synchronized fun weights(allowed:Boolean):Map<String,Double>{
        if(!allowed)return emptyMap()
        val value=current();val bucket=(now()/1_800_000L).coerceAtLeast(0)
        cachedWeights?.takeIf {weightBucket==bucket}?.let {return it}
        return value.weights(true).also {cachedWeights=it;weightBucket=bucket}
    }
    @Synchronized fun contains(text:String)=current().contains(text)
    @Synchronized fun learnAssociation(context:String,text:String,hostAccepted:Boolean,allowed:Boolean):Boolean = current().learnAssociation(context,text,hostAccepted,allowed).also {if(it)persist()}
    @Synchronized private fun lookup():AiWordHistory.Lookup {
        val value=current();val bucket=(now()/1_800_000L).coerceAtLeast(0)
        cachedLookup?.takeIf {lookupBucket==bucket}?.let {return it}
        return value.lookupSnapshot().also {cachedLookup=it;lookupBucket=bucket}
    }
    // Only capturing the immutable view takes the monitor. An old auxiliary match can never
    // make foreground candidate publication wait for its full phonetic/typo search.
    fun pinyin(raw:String,readings:PinyinReadingValidator?,allowed:Boolean,cancelled:()->Boolean={false})=if(!allowed||readings==null||raw.isEmpty()||cancelled())emptyList()else lookup().pinyin(raw,readings,cancelled=cancelled)
    fun pinyinMatches(raw:String,readings:PinyinReadingValidator?,allowed:Boolean,cancelled:()->Boolean={false})=if(!allowed||readings==null||raw.isEmpty()||cancelled())emptyList()else lookup().pinyinMatches(raw,readings,cancelled=cancelled)
    fun english(raw:String,allowed:Boolean)=if(!allowed||!raw.matches(Regex("[A-Za-z']{1,32}")))emptyList()else lookup().english(raw)
    fun associations(context:String,allowed:Boolean)=if(!allowed||context.isEmpty())emptyList()else lookup().associations(context)
    @Synchronized fun reuseAssociation(context:String,text:String,allowed:Boolean):Boolean = current().reuseAssociation(context,text,allowed).also {if(it)persist()}
    @Synchronized fun counter(kind:AiWordHistory.Kind)=current().counter(kind)
    @Synchronized fun snapshot():JSONObject {val words=current();return encode(words,spellingChoices)}

    companion object {
        const val PREF_KEY="aiWordMemory"
        private data class Stored(val words:AiWordHistory,val spellingChoices:SpellingChoiceHistory)
        private fun encode(history:AiWordHistory,choices:SpellingChoiceHistory):JSONObject {
            val savedChoices=choices.serialize()
            return JSONObject().put("version",if(savedChoices.isEmpty())1 else 2).put("words",history.serializedWords()).also {obj->
                if(savedChoices.isNotEmpty())obj.put("spellingChoices",savedChoices)
                AiWordHistory.Kind.values().forEach {kind->val count=history.counter(kind);obj.put(kind.id,JSONObject().put("shown",count.shown).put("accepted",count.accepted))}
            }
        }
        private fun parse(obj:JSONObject,now:()->Long):Stored {
            val version=obj.get("version");require(version is Int&&version in 1..2)
            require(obj.keys().asSequence().toSet()==setOf("version","words","spell","inline")+if(version==2)setOf("spellingChoices")else emptySet())
            require(obj.get("words") is String);val words=obj.getString("words");require(words.length<=196608)
            val choices=if(version==1)""else {require(obj.get("spellingChoices") is String);obj.getString("spellingChoices")}
            require(choices.length<=SpellingChoiceHistory.MAX_SERIALIZED_CHARS)
            val counts=AiWordHistory.Kind.values().associateWith {kind->
                val count=obj.getJSONObject(kind.id);require(count.keys().asSequence().toSet()==setOf("shown","accepted"))
                fun number(key:String):Long {val value=count.get(key);require(value is Int || value is Long);return (value as Number).toLong()}
                AiWordHistory.Counter(number("shown"),number("accepted"))
            }
            val history=AiWordHistory(words,counts,now=now).also {require(it.serializedWords()==words)}
            return Stored(history,SpellingChoiceHistory(choices,now))
        }
        fun validateSnapshot(obj:JSONObject){parse(obj,System::currentTimeMillis)}
    }
}

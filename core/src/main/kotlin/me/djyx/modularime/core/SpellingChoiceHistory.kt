package me.djyx.modularime.core

import java.security.MessageDigest

/** Aggregate confirmed spelling choices. No raw spelling, editor context or key events are stored. */
class SpellingChoiceHistory(
    serialized:String="",
    private val now:()->Long=System::currentTimeMillis
) {
    private val usage=PaletteUsage(serialized.also {require(it.length<=MAX_SERIALIZED_CHARS)},CAPACITY,now)
    private var indexBucket=Long.MIN_VALUE
    private var cachedIndex:Map<String,Map<String,Double>>?=null
    private var lastRaw:String?=null
    private var lastHash=""
    private var serializedCache:String?=serialized

    init {
        require(usage.serialize()==serialized)
        require(usage.ranked(emptyList(),CAPACITY).all(::validKey))
    }

    fun record(raw:String,text:String,hostAccepted:Boolean,allowed:Boolean):Boolean {
        if(!allowed||!hostAccepted||!validRaw(raw)||!validWord(text))return false
        return usage.record("${queryHash(raw)}:$text",true).also {if(it){cachedIndex=null;serializedCache=null}}
    }

    /** The immutable index changes only with a confirmed mutation or the existing heat bucket. */
    fun weights(raw:String,allowed:Boolean=true):Map<String,Double> {
        if(!allowed||!validRaw(raw))return emptyMap()
        val choices=index()
        if(choices.isEmpty())return emptyMap()
        return choices[queryHash(raw)].orEmpty()
    }

    private fun queryHash(raw:String):String {
        if(lastRaw==raw)return lastHash
        return rawHash(raw).also {lastRaw=raw;lastHash=it}
    }

    private fun index():Map<String,Map<String,Double>> {
        val bucket=(now()/1_800_000L).coerceAtLeast(0)
        cachedIndex?.takeIf {indexBucket==bucket}?.let {return it}
        val grouped=linkedMapOf<String,MutableMap<String,Double>>()
        usage.weights().forEach {(key,weight)->
            grouped.getOrPut(key.substring(0,HASH_CHARS)){linkedMapOf()}[key.substring(HASH_CHARS+1)]=weight
        }
        return grouped.mapValues {(_,words)->words.toMap()}.also {cachedIndex=it;indexBucket=bucket}
    }

    fun serialize()=serializedCache?:usage.serialize().also {serializedCache=it}

    companion object {
        const val CAPACITY=512
        const val MAX_SERIALIZED_CHARS=196608
        private const val HASH_CHARS=64
        private const val HEX="0123456789abcdef"
        private fun validRaw(raw:String)=raw.length in 1..128&&raw.first() in 'a'..'z'&&raw.last() in 'a'..'z'&&
            raw.all {it in 'a'..'z'||it=='\''}&&"''" !in raw
        private fun validWord(word:String)=word.length in 1..63&&AiWordHistory.canonicalWord(word)==word
        private fun validKey(key:String)=key.length in (HASH_CHARS+2)..128&&key[HASH_CHARS]==':'&&
            key.take(HASH_CHARS).all {it in HEX}&&validWord(key.substring(HASH_CHARS+1))
        private fun rawHash(raw:String):String {
            val digest=MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return buildString(HASH_CHARS){digest.forEach {byte->val value=byte.toInt() and 255;append(HEX[value ushr 4]);append(HEX[value and 15])}}
        }
    }
}

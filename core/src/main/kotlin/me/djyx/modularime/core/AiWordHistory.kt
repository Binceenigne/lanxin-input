package me.djyx.modularime.core

/** Only explicitly adopted words and aggregate counters survive a suggestion's lifetime. */
class AiWordHistory(
    words:String="",
    counters:Map<Kind,Counter> = emptyMap(),
    private val capacity:Int=512,
    now:()->Long=System::currentTimeMillis
) {
    enum class Kind(val id:String) { SPELL("spell"), INLINE("inline") }
    data class Counter(val shown:Long=0,val accepted:Long=0) {
        init {require(shown>=0 && accepted in 0..shown)}
        val acceptanceRate:Double get()=if(shown==0L)0.0 else accepted.toDouble()/shown
    }
    /** No suggestion text, spelling, editor context, app identity, or event timestamp. */
    class Exposure internal constructor(internal val owner:Any,val kind:Kind) {
        internal var shown=false
        internal var accepted=false
    }
    private val owner=Any()
    private val usage=PaletteUsage(words,capacity,now)
    private val counts=Kind.values().associateWith {counters[it]?:Counter()}.toMutableMap()
    init {usage.retainKeys(usage.ranked(emptyList(),capacity).filter {canonicalWord(it)==it}.toSet())}

    fun exposure(kind:Kind)=Exposure(owner,kind)
    fun counter(kind:Kind)=counts.getValue(kind)
    fun shown(exposure:Exposure?,allowed:Boolean):Boolean {
        if(!allowed || exposure==null || exposure.owner!==owner || exposure.shown)return false
        exposure.shown=true
        val old=counter(exposure.kind)
        counts[exposure.kind]=old.copy(shown=increment(old.shown))
        return true
    }
    fun accept(exposure:Exposure?,text:String,hostAccepted:Boolean,allowed:Boolean):Boolean {
        if(!allowed || !hostAccepted || exposure==null || exposure.owner!==owner || !exposure.shown || exposure.accepted)return false
        exposure.accepted=true
        val old=counter(exposure.kind)
        counts[exposure.kind]=old.copy(accepted=increment(old.accepted).coerceAtMost(old.shown))
        canonicalWord(text)?.let {usage.record(it,true)}
        return true
    }
    /** A later local selection may strengthen a word that was actually adopted before. */
    fun reuse(text:String,allowed:Boolean):Boolean {
        if(!allowed)return false
        val word=canonicalWord(text)?:return false
        return word in usage.ranked(emptyList(),capacity) && usage.record(word,true)
    }
    fun pinyin(raw:String,readings:PinyinReadingValidator?,allowed:Boolean,limit:Int=3):List<String> {
        if(!allowed || readings==null || raw.isEmpty())return emptyList()
        return usage.ranked(emptyList(),capacity).asSequence().filter {readings.matches(raw,it)}.take(limit.coerceIn(0,12)).toList()
    }
    fun english(raw:String,allowed:Boolean,limit:Int=3):List<String> {
        if(!allowed || !raw.matches(Regex("[A-Za-z']{1,32}")))return emptyList()
        return usage.ranked(emptyList(),capacity).asSequence()
            .filter {englishPhrase.matches(it) && it.startsWith(raw,true)}.take(limit.coerceIn(0,12)).toList()
    }
    /** A suffix is offered only when the editor ends with an actual prefix of an adopted phrase. */
    fun associations(context:String,allowed:Boolean,limit:Int=6):List<String> {
        if(!allowed || context.isEmpty())return emptyList()
        return associationWords(context).map {it.first}.distinct().take(limit.coerceIn(0,12))
    }
    fun reuseAssociation(context:String,text:String,allowed:Boolean):Boolean {
        if(!allowed || context.isEmpty())return false
        val word=associationWords(context).firstOrNull {it.first==text}?.second?:return false
        return usage.record(word,true)
    }
    private fun associationWords(context:String):List<Pair<String,String>> {
        return usage.ranked(emptyList(),capacity).asSequence().mapNotNull {word->
            (minOf(word.length-1,context.length,24) downTo 1).firstOrNull {length->
                context.endsWith(word.take(length)) &&
                    (word.first() !in 'A'..'Z' && word.first() !in 'a'..'z' || context.length==length ||
                        context[context.length-length-1].let {it !in 'A'..'Z' && it !in 'a'..'z'}) &&
                    // English continuations require a word boundary, never an arbitrary final letter.
                    (word[length-1] !in 'A'..'Z' && word[length-1] !in 'a'..'z' || word[length]==' ')
            }?.let {word.drop(it) to word}
        }.toList()
    }
    fun serializedWords()=usage.serialize()

    companion object {
        private val englishPhrase=Regex("[A-Za-z]+(?:'[A-Za-z]+)*(?: [A-Za-z]+(?:'[A-Za-z]+)*)*")
        private fun increment(value:Long)=if(value==Long.MAX_VALUE)value else value+1
        fun canonicalWord(text:String):String?=text.trim().takeIf {value->
            value.isNotEmpty() && value.length<=128 && value.none {it.isISOControl()} &&
                value.codePoints().anyMatch {Character.isLetter(it)} &&
                value.codePoints().noneMatch {it in 0xD800..0xDFFF} && !TextSafety.looksSecret(value)
        }
    }
}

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
        recordText(text)
        return true
    }
    /** Ordinary confirmed choices share word heat without inflating AI adoption counters. */
    fun learn(text:String,hostAccepted:Boolean,allowed:Boolean)=allowed&&hostAccepted&&recordText(text)
    private fun recordText(text:String):Boolean {
        val word=canonicalWord(text)?:return false
        val recorded=usage.record(word,true)
        val bare=lexeme(word)
        return if(bare!=word&&canonicalWord(bare)!=null)usage.record(bare,true)||recorded else recorded
    }
    fun weights(allowed:Boolean):Map<String,Double> {
        if(!allowed)return emptyMap()
        val direct=usage.weights()
        val aliases=linkedMapOf<String,Double>()
        direct.forEach {(text,weight)->val key=lexeme(text);aliases[key]=maxOf(aliases[key]?:0.0,weight)}
        return CandidateWeights.merge(direct,aliases)
    }
    fun contains(text:String)=canonicalWord(text)?.let {it in weights(true)}==true
    /** A later local selection may strengthen a word that was actually adopted before. */
    fun reuse(text:String,allowed:Boolean):Boolean {
        if(!allowed)return false
        val word=canonicalWord(text)?:return false
        return contains(word) && recordText(word)
    }
    /** A query owns immutable ranked words; phonetic matching must not hold the learning lock. */
    fun lookupSnapshot()=Lookup(usage.ranked(emptyList(),capacity))
    data class PinyinMatch(val word:String,val exact:Boolean)
    class Lookup internal constructor(private val words:List<String>) {
        private val lexemes by lazy(LazyThreadSafetyMode.PUBLICATION){words.map(::lexeme).distinct()}
        fun pinyin(raw:String,readings:PinyinReadingValidator?,limit:Int=3,cancelled:()->Boolean={false}):List<String> =
            pinyinMatches(raw,readings,limit,cancelled).map {it.word}
        fun pinyinMatches(raw:String,readings:PinyinReadingValidator?,limit:Int=3,cancelled:()->Boolean={false}):List<PinyinMatch> {
            if(readings==null||raw.isEmpty())return emptyList()
            val count=limit.coerceIn(0,12);if(count==0)return emptyList()
            val exact=lexemes.asSequence().takeWhile {!cancelled()}.filter {readings.matches(raw,it)}.take(count).toList()
            if(cancelled())return emptyList()
            val repaired=if(exact.size>=count)emptyList()else lexemes.asSequence().take(32)
                .takeWhile {!cancelled()}.filter {it !in exact&&readings.matchesWithSingleKeyRepair(raw,it,cancelled)}.take(count-exact.size).toList()
            return if(cancelled())emptyList()else exact.map {PinyinMatch(it,true)}+repaired.map {PinyinMatch(it,false)}
        }
        fun english(raw:String,limit:Int=3):List<String> = lexemes.asSequence()
            .filter {englishPhrase.matches(it)&&it.startsWith(raw,true)}.take(limit.coerceIn(0,12)).toList()
        fun associations(context:String,limit:Int=6):List<String> = associationWords(context).map {it.first}.distinct().take(limit.coerceIn(0,12))
        internal fun associationWords(context:String):List<Pair<String,String>> = words.asSequence().mapNotNull {word->
            (minOf(word.length-1,context.length,24) downTo 1).firstOrNull {length->
                context.endsWith(word.take(length)) &&
                    (word.first() !in 'A'..'Z' && word.first() !in 'a'..'z' || context.length==length ||
                        context[context.length-length-1].let {it !in 'A'..'Z' && it !in 'a'..'z'}) &&
                    (word[length-1] !in 'A'..'Z' && word[length-1] !in 'a'..'z' || word[length]==' ')
            }?.let {word.drop(it) to word}
        }.toList()
    }
    fun pinyin(raw:String,readings:PinyinReadingValidator?,allowed:Boolean,limit:Int=3):List<String> {
        if(!allowed || readings==null || raw.isEmpty())return emptyList()
        return lookupSnapshot().pinyin(raw,readings,limit)
    }
    fun english(raw:String,allowed:Boolean,limit:Int=3):List<String> {
        if(!allowed || !raw.matches(Regex("[A-Za-z']{1,32}")))return emptyList()
        return lookupSnapshot().english(raw,limit)
    }
    /** A suffix is offered only when the editor ends with an actual prefix of an adopted phrase. */
    fun associations(context:String,allowed:Boolean,limit:Int=6):List<String> {
        if(!allowed || context.isEmpty())return emptyList()
        return lookupSnapshot().associations(context,limit)
    }
    fun reuseAssociation(context:String,text:String,allowed:Boolean):Boolean {
        if(!allowed || context.isEmpty())return false
        val word=associationWords(context).firstOrNull {it.first==text}?.second?:return false
        return usage.record(word,true)
    }
    fun learnAssociation(context:String,text:String,hostAccepted:Boolean,allowed:Boolean):Boolean {
        if(!allowed||!hostAccepted||context.isEmpty())return false
        val parentChanged=reuseAssociation(context,text,true)
        return recordText(text)||parentChanged
    }
    private fun associationWords(context:String)=lookupSnapshot().associationWords(context)
    fun serializedWords()=usage.serialize()

    companion object {
        private val englishPhrase=Regex("[A-Za-z]+(?:'[A-Za-z]+)*(?: [A-Za-z]+(?:'[A-Za-z]+)*)*")
        private fun lexeme(value:String)=value.trimEnd {it in "。，！？、；：.!?,;:~～… "}
        private fun increment(value:Long)=if(value==Long.MAX_VALUE)value else value+1
        fun canonicalWord(text:String):String?=text.trim().takeIf {value->
            value.isNotEmpty() && value.length<=128 && value.none {it.isISOControl()} &&
                value.codePoints().anyMatch {Character.isLetter(it)||Character.getType(it)==Character.OTHER_SYMBOL.toInt()||it==0x20e3} &&
                value.codePoints().noneMatch {it in 0xD800..0xDFFF} && !TextSafety.looksSecret(value)
        }
    }
}

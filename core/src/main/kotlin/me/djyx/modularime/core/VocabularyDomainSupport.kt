package me.djyx.modularime.core

/** Period-level evidence, not per-word expansion. Zero-use imports and common lexicon terms do not count. */
object VocabularyDomainSupport {
    const val MIN_WORDS=3
    const val MIN_USES=8L
    data class Support(val words:Int,val uses:Long){val eligible get()=words>=MIN_WORDS&&uses>=MIN_USES}
    fun assess(terms:Iterable<Pair<String,Long>>):Support {
        val counts=linkedMapOf<String,Long>()
        terms.forEach {(word,count)->if(count>0){val key=VocabularyTerms.key(word);if(key.isNotBlank())counts[key]=maxOf(counts[key]?:0,count)}}
        val uses=counts.values.fold(0L){sum,count->if(Long.MAX_VALUE-sum<count)Long.MAX_VALUE else sum+count}
        return Support(counts.size,uses)
    }
}

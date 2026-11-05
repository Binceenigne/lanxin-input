package me.djyx.modularime.core

/** Conservative suggestions only. Does not silently rewrite the user's text. */
class EnglishEngine(words:List<String>) {
    private val words=words.map { it.trim().lowercase(java.util.Locale.ROOT) }
        .filter { it.length in 1..32 && it.all { letter -> letter in 'a'..'z' || letter=='\'' } }.distinct()
    private val order=this.words.withIndex().associate {it.value to it.index}
    private val sorted=this.words.sorted()
    private val byInitialAndLength=this.words.groupBy {it.first()}.mapValues {(_,words)->words.groupBy {it.length}}
    private val prefixCache=BoundedQueryCache<String,List<String>>(96)
    private val correctionCache=BoundedQueryCache<String,List<String>>(96)
    /** Chinese supplemental recall only needs a real whole word, not prefix/typo work. */
    fun exact(raw:String):String? = raw.takeIf {order.containsKey(it.lowercase(java.util.Locale.ROOT))}
    private fun prefixes(query:String):List<String> {
        prefixCache.get(query)?.let {return it}
        if(query.length>32)return emptyList()
        var low=0;var high=sorted.size
        while(low<high){val mid=(low+high) ushr 1;if(sorted[mid]<query)low=mid+1 else high=mid}
        val prefixes=mutableListOf<String>()
        while(low<sorted.size&&sorted[low].startsWith(query))prefixes.add(sorted[low++])
        // Cache the zero-count ordering once. Each request needs only its first eleven
        // unlearned words; learned weights are merged separately without sorting this list.
        return prefixes.sortedWith(compareBy<String>{it.length}.thenBy {order.getValue(it)}).also {prefixCache.put(query,it)}
    }
    private fun corrections(query:String):List<String> {
        if(query.length<3||query.length>33)return emptyList()
        correctionCache.get(query)?.let {return it}
        return (query.length-1..query.length+1)
            .flatMap {byInitialAndLength[query.first()]?.get(it).orEmpty()}
            .filter {withinOneEdit(query,it)}.sortedBy {order.getValue(it)}.also {correctionCache.put(query,it)}
    }
    /** Keeps only the requested distinct winners; a rejected word allocates no ranking object. */
    private class Best(private val capacity:Int,private val byLength:Boolean,private val excluded:Set<String>) {
        private data class Word(val text:String,val count:Int,val rank:Int,val canonical:String)
        private val values=ArrayList<Word>(capacity)
        val size get()=values.size
        private fun compare(text:String,count:Int,rank:Int,other:Word):Int {
            val weight=other.count.compareTo(count);if(weight!=0)return weight
            if(byLength){val length=text.length.compareTo(other.text.length);if(length!=0)return length}
            return rank.compareTo(other.rank)
        }
        fun offer(text:String,count:Int,rank:Int,canonical:String=text){
            if(canonical in excluded)return
            val duplicate=values.indexOfFirst {it.canonical==canonical}
            if(duplicate>=0){if(compare(text,count,rank,values[duplicate])>=0)return;values.removeAt(duplicate)}
            var position=0
            while(position<values.size&&compare(text,count,rank,values[position])>=0)position++
            if(position>=capacity)return
            values.add(position,Word(text,count,rank,canonical))
            if(values.size>capacity)values.removeAt(capacity)
        }
        fun texts()=values.map {it.text}
        fun canonical()=values.mapTo(HashSet()) {it.canonical}
    }
    fun suggest(raw:String, learned:Map<String,Int> = emptyMap(), includeUnknownRaw:Boolean=true):List<String> {
        if(raw.isBlank()) return emptyList()
        val q=raw.lowercase(java.util.Locale.ROOT)
        val exact=Best(11,true,setOf(q))
        var ordinal=0
        for((word,count) in learned){
            if(word.startsWith(q)){
                val rank=if(word.first()==q.first())order[word]?:words.size+ordinal else words.size+ordinal
                exact.offer(word,count,rank,word.lowercase(java.util.Locale.ROOT))
            }
            ordinal++
        }
        var neutral=0
        for(word in prefixes(q)){
            if(word==q||learned.containsKey(word))continue
            exact.offer(word,0,order.getValue(word))
            if(++neutral==11)break
        }
        val result=ArrayList<String>(12)
        // English word mode needs an escape for an unknown spelling. Chinese
        // supplemental recall must not mistake that escape for an English match.
        if(includeUnknownRaw||order.containsKey(q)||learned.containsKey(q))result.add(raw)
        result.addAll(exact.texts())
        if(result.size<12&&q.length>=3){
            val excluded=exact.canonical().apply {add(q)}
            val corrected=Best(12-result.size,false,excluded)
            ordinal=0
            for((word,count) in learned){
                if(withinOneEdit(q,word)){
                    val rank=if(word.firstOrNull()==q.first())order[word]?:words.size+ordinal else words.size+ordinal
                    corrected.offer(word,count,rank,word.lowercase(java.util.Locale.ROOT))
                }
                ordinal++
            }
            neutral=0
            for(word in corrections(q)){
                if(word in excluded||learned.containsKey(word))continue
                corrected.offer(word,0,order.getValue(word))
                if(++neutral==12-result.size)break
            }
            result.addAll(corrected.texts())
        }
        return if(raw.first().isUpperCase())result.map {it.replaceFirstChar(Char::uppercaseChar)}else result
    }
    companion object {
        /** Exact distance <= 1 predicate, including adjacent transposition, without a matrix. */
        fun withinOneEdit(a:String,b:String):Boolean {
            if(kotlin.math.abs(a.length-b.length)>1)return false
            var index=0;val common=minOf(a.length,b.length)
            while(index<common&&a[index]==b[index])index++
            if(index==common)return true
            fun sameTail(fromA:Int,fromB:Int):Boolean {
                var i=fromA;var j=fromB
                while(i<a.length&&j<b.length){if(a[i++]!=b[j++])return false}
                return i==a.length&&j==b.length
            }
            return when {
                a.length>b.length->sameTail(index+1,index)
                a.length<b.length->sameTail(index,index+1)
                sameTail(index+1,index+1)->true
                else->index+1<a.length&&a[index]==b[index+1]&&a[index+1]==b[index]&&sameTail(index+2,index+2)
            }
        }
        /** Damerau-Levenshtein with adjacent transposition. */
        fun distance(a:String,b:String):Int {
            val d=Array(a.length+1) {IntArray(b.length+1)}
            for(i in 0..a.length) d[i][0]=i
            for(j in 0..b.length) d[0][j]=j
            for(i in 1..a.length) for(j in 1..b.length) {
                d[i][j]=minOf(d[i-1][j]+1,d[i][j-1]+1,d[i-1][j-1]+if(a[i-1]==b[j-1]) 0 else 1)
                if(i>1&&j>1&&a[i-1]==b[j-2]&&a[i-2]==b[j-1]) d[i][j]=minOf(d[i][j],d[i-2][j-2]+1)
            }
            return d[a.length][b.length]
        }
    }
}

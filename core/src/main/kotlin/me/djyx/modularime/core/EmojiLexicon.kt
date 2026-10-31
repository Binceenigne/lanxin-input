package me.djyx.modularime.core

/** Offline CLDR annotation lookup. Every match comes from bundled data, never generated output. */
class EmojiLexicon(lines:List<String>) {
    data class Entry(val emoji:String,val aliases:List<String>)
    private val entries=lines.mapNotNull { line ->
        val p=line.split('\t',limit=2)
        // Keep the official default (yellow) presentation. Do not synthesize a new
        // ZWJ sequence by stripping modifiers from a skin-tone variant.
        if(p.size!=2 || p[0].codePoints().anyMatch {it in 0x1f3fb..0x1f3ff}) null
        else Entry(p[0],p[1].split('|').map(::normalize).filter {it.isNotEmpty()}.distinct())
    }
    private val aliases:Map<String,IntArray>
    private val prefixes:List<String>
    private val trigrams:Map<String,IntArray>
    private val hanCharacters:Map<Char,IntArray>
    private val cache=BoundedQueryCache<String,List<String>>(64)
    init {
        val byAlias=HashMap<String,MutableList<Int>>()
        val byTrigram=HashMap<String,MutableList<Int>>()
        val byHan=HashMap<Char,MutableList<Int>>()
        entries.forEachIndexed {index,entry->
            val grams=HashSet<String>();val han=HashSet<Char>()
            entry.aliases.forEach {alias->
                byAlias.getOrPut(alias){mutableListOf()}.add(index)
                for(i in 0 until alias.length-2)grams.add(alias.substring(i,i+3))
                alias.forEach {if(it in '\u3400'..'\u9fff')han.add(it)}
            }
            grams.forEach {byTrigram.getOrPut(it){mutableListOf()}.add(index)}
            han.forEach {byHan.getOrPut(it){mutableListOf()}.add(index)}
        }
        aliases=byAlias.mapValues {it.value.toIntArray()};prefixes=aliases.keys.sorted()
        trigrams=byTrigram.mapValues {it.value.toIntArray()};hanCharacters=byHan.mapValues {it.value.toIntArray()}
    }
    fun search(raw:String,limit:Int=8,weights:Map<String,Double> = emptyMap()):List<String> {
        val q=normalize(raw);val han=q.any {it in '\u3400'..'\u9fff'}
        if(q.isEmpty()||q.length<2&&!han)return emptyList()
        require(limit>=0);if(limit==0)return emptyList()
        cache.get(q)?.let {return ranked(it,limit,weights)}
        val scores=HashMap<Int,Int>()
        aliases[q]?.forEach {scores[it]=0}
        var low=0;var high=prefixes.size
        while(low<high){val mid=(low+high) ushr 1;if(prefixes[mid]<q)low=mid+1 else high=mid}
        while(low<prefixes.size&&prefixes[low].startsWith(q)){
            aliases.getValue(prefixes[low++]).forEach {if(it !in scores)scores[it]=1}
        }
        if(q.length>=3||han){
            // Every real substring must contain each of its trigrams (or its Han character).
            // Search only the rarest posting list, then verify the original annotation.
            val posting=if(q.length>=3)(0 until q.length-2).map {trigrams[q.substring(it,it+3)]?:IntArray(0)}.minByOrNull {it.size}
                else q.filter {it in '\u3400'..'\u9fff'}.map {hanCharacters[it]?:IntArray(0)}.minByOrNull {it.size}
            posting?.forEach {index->if(index !in scores&&entries[index].aliases.any {it.contains(q)})scores[index]=2}
        }
        val result=scores.keys.sortedWith(compareBy<Int>{scores.getValue(it)}.thenBy {if(entries[it].emoji=="😊")0 else 1}.thenBy {it})
            .map {entries[it].emoji}.distinctBy {it.replace("\uFE0F","")}
        cache.put(q,result)
        return ranked(result,limit,weights)
    }
    private fun ranked(matches:List<String>,limit:Int,weights:Map<String,Double>):List<String> {
        if(weights.isEmpty())return matches.take(limit)
        val scores=linkedMapOf<String,Double>()
        weights.forEach {(text,weight)->if(weight.isFinite()&&weight>0){val key=text.replace("\uFE0F","");scores[key]=maxOf(scores[key]?:0.0,weight)}}
        return matches.sortedByDescending {scores[it.replace("\uFE0F","")]?:0.0}.take(limit)
    }
    fun all()=entries.map {it.emoji}
    companion object {
        private val separators=Regex("[\\s_'’:-]")
        fun normalize(text:String)=text.lowercase(java.util.Locale.ROOT).replace(separators,"")
    }
}

package me.djyx.modularime.core

/** Conservative suggestions only. Does not silently rewrite the user's text. */
class EnglishEngine(words:List<String>) {
    private val words=words.map { it.trim().lowercase(java.util.Locale.ROOT) }
        .filter { it.length in 1..32 && it.all { letter -> letter in 'a'..'z' || letter=='\'' } }.distinct()
    private val byInitial=this.words.groupBy {it.first()}
    fun suggest(raw:String, learned:Map<String,Int> = emptyMap()):List<String> {
        if(raw.isBlank()) return emptyList()
        val q=raw.lowercase(); val dictionary=(byInitial[q.first()].orEmpty()+learned.keys).distinct()
        val exact=dictionary.filter { it.startsWith(q) }.sortedWith(compareByDescending<String>{learned[it]?:0}.thenBy { it.length })
        val corrections=if(q.length>=3) dictionary.filter { kotlin.math.abs(it.length-q.length)<=1 && distance(q,it)<=1 }.sortedByDescending { learned[it]?:0 } else emptyList()
        return (listOf(raw)+exact+corrections).distinctBy { it.lowercase() }.take(12).map { if(raw.first().isUpperCase()) it.replaceFirstChar(Char::uppercaseChar) else it }
    }
    companion object {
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

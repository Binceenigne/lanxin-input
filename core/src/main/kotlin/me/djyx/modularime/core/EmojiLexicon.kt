package me.djyx.modularime.core

/** Offline CLDR annotation lookup. Every match comes from bundled data, never generated output. */
class EmojiLexicon(lines:List<String>) {
    data class Entry(val emoji:String,val aliases:List<String>)
    private val entries=lines.mapNotNull { line ->
        val p=line.split('\t',limit=2)
        if(p.size!=2) null else Entry(p[0],p[1].split('|').map(::normalize).filter {it.isNotEmpty()}.distinct())
    }
    fun search(raw:String,limit:Int=8):List<String> {
        val q=normalize(raw);val han=q.any {it in '\u3400'..'\u9fff'}
        if(q.isEmpty()||q.length<2&&!han)return emptyList()
        return entries.mapNotNull { entry ->
            val score=entry.aliases.minOfOrNull {when {it==q->0;it.startsWith(q)->1;it.contains(q)&&(q.length>=3||han)->2;else->99}}?:99
            if(score<99)score to entry.emoji else null
        }.sortedWith(compareBy<Pair<Int,String>> {it.first}.thenBy {if(it.second=="😊")0 else 1})
            .distinctBy {it.second.replace("\uFE0F","")}.take(limit).map {it.second}
    }
    fun all()=entries.map {it.emoji}
    companion object {
        private val separators=Regex("[\\s_'’:-]")
        fun normalize(text:String)=text.lowercase(java.util.Locale.ROOT).replace(separators,"")
    }
}

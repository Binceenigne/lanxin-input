package me.djyx.modularime.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/** Explicitly saved local vocabulary. Never records keys, editor text, or input events. */
class PersonalLexicon(private val prefs:AppPrefs) {
    data class Entry(val id:String,val word:String,val code:String,val language:String,val frequency:Int) {
        fun json()=JSONObject().put("id",id).put("word",word).put("code",code).put("language",language).put("frequency",frequency)
    }
    private data class IndexedEntry(val entry:Entry,val code:String)
    private data class Snapshot(val raw:String,val entries:List<Entry>,val indexed:List<IndexedEntry>)
    @Volatile private var cached:Snapshot?=null
    companion object {
        const val LIMIT=300
        private val identifiers=Regex("[A-Za-z0-9_-]{1,72}")
        private val codes=Regex("[a-zA-Z0-9' -]{0,200}")
        private fun parse(value:JSONObject):Entry {
            require(value.keys().asSequence().toSet()==setOf("id","word","code","language","frequency")){"词条字段不完整"}
            require(listOf("id","word","code","language").all {value.get(it) is String} && value.get("frequency") is Int){"词条字段类型无效"}
            val id=value.getString("id");val word=value.getString("word").trim();val code=value.getString("code").trim().lowercase(Locale.ROOT)
            val language=value.getString("language");val frequency=value.getInt("frequency")
            require(identifiers.matches(id)){"词条编号无效"}
            require(word.isNotBlank() && word.codePointCount(0,word.length)<=100 && word.none {it.isISOControl()}){"词语应为1至100字，不能包含控制字符"}
            require(codes.matches(code) && (language!="zh" || code.isNotBlank())){"中文词条需要拼音编码；编码仅支持字母、数字、空格、单引号和连字符"}
            require(language in setOf("zh","en") && frequency in 1..9999){"语言或词频无效"}
            return Entry(id,word,code,language,frequency)
        }
        private fun validatedEntries(text:String):List<Entry> {
            require(text.length<=200_000){"个人词库文件过大"}
            val array=JSONArray(text);require(array.length()<=LIMIT){"个人词库最多300条"}
            val entries=(0 until array.length()).map {parse(array.getJSONObject(it))}
            require(entries.map {it.id}.distinct().size==entries.size){"词条编号重复"}
            require(entries.map {Triple(it.word.lowercase(Locale.ROOT),it.code,it.language)}.distinct().size==entries.size){"词语与编码重复"}
            return entries
        }
        fun validateJson(text:String)=JSONArray(validatedEntries(text).map {it.json()}).toString()
        private fun normalized(value:String)=value.lowercase(Locale.ROOT).filter {it.isLetterOrDigit()}
    }
    private fun snapshot():Snapshot {
        val raw=prefs.text("personalWords","[]")
        cached?.takeIf {it.raw==raw}?.let {return it}
        return synchronized(this){cached?.takeIf {it.raw==raw}?:run {
            val entries=runCatching {validatedEntries(raw)}.getOrDefault(emptyList())
            Snapshot(raw,entries,entries.map {IndexedEntry(it,normalized(it.code.ifBlank {it.word}))}).also {cached=it}
        }}
    }
    fun items():List<Entry> = snapshot().entries
    fun itemsJson()=JSONArray(items().map {it.json()})
    private fun save(entries:List<Entry>){
        val raw=validateJson(JSONArray(entries.map {it.json()}).toString());prefs.put("personalWords",raw)
        cached=Snapshot(raw,entries.toList(),entries.map {IndexedEntry(it,normalized(it.code.ifBlank {it.word}))})
    }
    @Synchronized fun upsert(value:JSONObject) {
        val input=JSONObject(value.toString())
        if(input.optString("id").isBlank())input.put("id","word_${UUID.randomUUID()}")
        val entry=parse(input);val entries=items().toMutableList();val index=entries.indexOfFirst {it.id==entry.id}
        if(index>=0)entries[index]=entry else entries.add(entry)
        save(entries)
    }
    @Synchronized fun remove(id:String){require(identifiers.matches(id));save(items().filterNot {it.id==id})}
    @Synchronized fun clear(){prefs.put("personalWords","[]")}
    fun suggest(raw:String,language:String):List<Entry> {
        if(prefs.flag("private") || !prefs.flag("learning",true))return emptyList()
        val query=normalized(raw);if(query.isBlank())return emptyList()
        return snapshot().indexed.asSequence().filter {it.entry.language==language && (it.code==query || (language=="en" && it.code.startsWith(query)))}.map {it.entry}
            .sortedWith(compareByDescending<Entry> {it.frequency}.thenBy {it.word}).take(16)
            .toList()
    }
    @Synchronized fun recordUse(id:String,learningAllowed:Boolean){
        if(!learningAllowed || prefs.flag("private") || !prefs.flag("learning",true))return
        save(items().map {if(it.id==id)it.copy(frequency=(it.frequency+1).coerceAtMost(9999))else it})
    }
    fun exportTsv()="# lanxin-personal-words-v1\nlanguage\tcode\tword\tfrequency\n"+items().joinToString("\n"){"${it.language}\t${it.code}\t${it.word}\t${it.frequency}"}
    @Synchronized fun importTsv(text:String):Int {
        require(text.length<=250_000){"词库文件限250KB"}
        val imported=text.lineSequence().map {it.trimEnd('\r')}.filter {it.isNotBlank()&&!it.startsWith('#')}.filterNot {it=="language\tcode\tword\tfrequency"}.map {line->
            val cells=line.split('\t');require(cells.size==4){"每行须为语言、编码、词语、词频四列TSV"}
            parse(JSONObject().put("id","word_${UUID.randomUUID()}").put("language",cells[0]).put("code",cells[1]).put("word",cells[2]).put("frequency",cells[3].toIntOrNull()?:error("词频必须为整数")))
        }.toList()
        require(imported.isNotEmpty()){"文件中没有词条"}
        val existing=items();val merged=(existing+imported).distinctBy {Triple(it.word.lowercase(Locale.ROOT),it.code,it.language)}
        require(merged.size<=LIMIT){"合并后超过300条，请先移除部分词语"}
        save(merged);return merged.size-existing.size
    }
}

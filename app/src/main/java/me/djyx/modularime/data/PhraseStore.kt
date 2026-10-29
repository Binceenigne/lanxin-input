package me.djyx.modularime.data

import android.content.Context
import me.djyx.modularime.core.PaletteUsage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Individual user-authored strings; ranking never changes their stored editing order. */
class PhraseStore(context:Context,private val now:()->Long=System::currentTimeMillis){
    data class Entry(val text:String,val pinned:Boolean)
    internal data class State(val items:List<String>,val pinned:Set<String> = emptySet(),val usage:String="")
    companion object {
        const val MAX_CODE_POINTS=10000
        private fun id(text:String)=MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it)}
        fun validate(items:List<String>){items.forEach {text->
            require(text.isNotBlank()){"常用语不能为空"}
            require(text.codePointCount(0,text.length)<=MAX_CODE_POINTS){"每条常用语最多10000字，请缩短后保存"}
            var i=0
            while(i<text.length){val c=text[i++];if(c.isHighSurrogate()){require(i<text.length && text[i].isLowSurrogate()){"常用语包含无效字符"};i++}else require(!c.isLowSurrogate()){"常用语包含无效字符"}}
        }}
        fun fromLegacy(value:String)=value.lineSequence().filter {it.isNotBlank()}.distinct().toList().also {validate(it)}
        fun fromJson(array:JSONArray):List<String> = strings(array).also {validate(it)}
        private fun strings(array:JSONArray):List<String> = (0 until array.length()).map {require(array.get(it) is String);array.getString(it)}
        private fun validate(state:State){
            validate(state.items);require(state.items.distinct()==state.items)
            val ids=state.items.map(::id).toSet();require(ids.size==state.items.size && state.pinned.all {it in ids})
            // Canonical parsing rejects malformed, duplicate, overflowing or orphaned statistics.
            val usage=PaletteUsage(state.usage,ids.size.coerceAtLeast(1),now={0L})
            require(usage.serialize()==state.usage)
            if(state.usage.isNotEmpty())state.usage.lineSequence().forEach {require(it.substringAfterLast('\t') in ids)}
        }
        internal fun fromSnapshot(obj:JSONObject):State {
            val keys=obj.keys().asSequence().toSet()
            val result=when(keys){
                setOf("phrases")->{require(obj.get("phrases") is String && obj.getString("phrases").length<=8192);State(fromLegacy(obj.getString("phrases")))}
                setOf("items")->State(fromJson(obj.getJSONArray("items")).distinct())
                setOf("items","pinned","usage")->{
                    require(obj.get("usage") is String)
                    val pins=strings(obj.getJSONArray("pinned"));require(pins.distinct()==pins)
                    State(fromJson(obj.getJSONArray("items")),pins.toSet(),obj.getString("usage"))
                }
                else->error("Invalid phrase data")
            }
            return result.also {validate(it)}
        }
        private fun snapshot(state:State)=JSONObject().put("items",JSONArray(state.items)).put("pinned",JSONArray(state.pinned.toList())).put("usage",state.usage)
    }
    private val prefs=context.getSharedPreferences("preferences",Context.MODE_PRIVATE)
    // Keep the v2 file location/AAD to upgrade in place without losing existing encrypted phrases.
    private val file=EncryptedTextFile(context,File(context.filesDir,"phrases-v2.enc"),"phrases-v2")
    private val lock=StoreLocks.forFile(file.file)
    fun hasSaved():Boolean=synchronized(lock){file.exists()||prefs.contains("phrases")}
    fun all():List<String> = synchronized(lock){read().items}
    fun ranked():List<String> = rankedEntries().map {it.text}
    fun rankedEntries():List<Entry> = synchronized(lock){
        val state=read();val texts=state.items.associateBy(::id)
        val pinned=state.items.filter {id(it) in state.pinned}
        val ranked=usage(state).ranked(texts.keys.toList(),texts.size).filter {it !in state.pinned}.map {texts.getValue(it)}
        pinned.map {Entry(it,true)}+ranked.map {Entry(it,false)}
    }
    fun isPinned(text:String):Boolean=synchronized(lock){id(text) in read().pinned}
    fun togglePin(text:String):Boolean=synchronized(lock){
        val state=read();require(text in state.items){"常用语已变更，请返回刷新"}
        val key=id(text);val pinned=key !in state.pinned
        write(state.copy(pinned=if(pinned)state.pinned+key else state.pinned-key));pinned
    }
    /** Apply one pin state to all still-existing selections; stale/empty selections are harmless. */
    fun setPinned(texts:Collection<String>,pinned:Boolean):Unit=synchronized(lock){
        val selected=texts.toSet();if(selected.isEmpty())return@synchronized
        val old=read(migrate=false);val keys=old.items.filter {it in selected}.map(::id).toSet()
        val updated=if(pinned)old.pinned+keys else old.pinned-keys
        if(updated!=old.pinned)write(old.copy(pinned=updated))
    }
    fun recordUse(text:String,allowed:Boolean):Boolean=synchronized(lock){
        if(!allowed)return@synchronized false
        val state=read();if(text !in state.items)return@synchronized false
        val usage=usage(state);usage.record(id(text),true);write(state.copy(usage=usage.serialize()));true
    }
    /** Reset aggregate habits, including permanent floors; user-authored text and pins remain. */
    fun clearUsage():Unit=synchronized(lock){
        val state=read(migrate=false)
        if(state.usage.isNotEmpty())write(state.copy(usage=""))
    }
    internal fun snapshot():JSONObject=synchronized(lock){snapshot(read())}
    private fun usage(state:State)=PaletteUsage(state.usage,state.items.size.coerceAtLeast(1),now)
    private fun read(migrate:Boolean=true):State {
        if(file.exists()){
            val obj=JSONObject(file.read());val version=obj.remove("version");require(version in setOf(2,3))
            if(version==2)require(obj.keys().asSequence().toSet()==setOf("items"))
            return fromSnapshot(obj)
        }
        if(!prefs.contains("phrases"))return State(emptyList())
        val migrated=State(fromLegacy(prefs.getString("phrases","").orEmpty()));if(migrate)write(migrated);return migrated
    }
    private fun write(state:State){
        validate(state)
        file.write(snapshot(state).put("version",3).toString())
        check(prefs.edit().remove("phrases").putInt("phrasesRevision",prefs.getInt("phrasesRevision",0)+1).commit()){"常用语状态保存失败"}
    }
    private fun retaining(state:State,items:List<String>):State {
        val ids=items.map(::id).toSet();val usage=usage(state);usage.retainKeys(ids)
        return State(items,state.pinned.intersect(ids),usage.serialize())
    }
    fun replaceAll(items:List<String>)=synchronized(lock){validate(items);write(retaining(read(),items.distinct()))}
    /** Recover phrases and ranking metadata if another selected local backup group cannot be saved. */
    internal fun <T> replaceForRestore(state:State,action:()->T):T=synchronized(lock){
        validate(state)
        val previous=if(file.exists())file.read()else null
        val legacy=prefs.getString("phrases",null);val revision=prefs.all["phrasesRevision"] as? Int
        try{write(state);action()}catch(error:Throwable){
            runCatching {
                if(previous==null)file.delete()else file.write(previous)
                val edit=prefs.edit()
                if(legacy==null)edit.remove("phrases")else edit.putString("phrases",legacy)
                if(revision==null)edit.remove("phrasesRevision")else edit.putInt("phrasesRevision",revision)
                check(edit.commit()){"常用语恢复保护未完整写入"}
            }.exceptionOrNull()?.let {error.addSuppressed(it)}
            throw error
        }
    }
    fun add(text:String)=addAll(listOf(text))
    /** Validate the entire selection before reading/migrating, then append once without changing metadata. */
    fun addAll(items:List<String>):Unit=synchronized(lock){
        val incoming=items.toList();validate(incoming)
        if(incoming.isEmpty())return@synchronized
        val old=read(migrate=false);val combined=(old.items+incoming).distinct()
        if(combined!=old.items)write(old.copy(items=combined))
    }
    fun update(original:String,text:String)=synchronized(lock){
        validate(listOf(text));val old=read();require(original in old.items){"常用语已变更，请返回刷新"}
        if(original!=text){
            val before=id(original);val after=id(text);val usage=usage(old);usage.rename(before,after)
            val pins=if(before in old.pinned)(old.pinned-before)+after else old.pinned
            write(State(old.items.map {if(it==original)text else it}.distinct(),pins,usage.serialize()))
        }
    }
    fun remove(text:String)=removeAll(listOf(text))
    /** Delete one selection atomically, including only those entries' aggregate metadata. */
    fun removeAll(texts:Collection<String>):Unit=synchronized(lock){
        val selected=texts.toSet();if(selected.isEmpty())return@synchronized
        val old=read(migrate=false);val remaining=old.items.filter {it !in selected}
        if(remaining!=old.items)write(retaining(old,remaining))
    }
}

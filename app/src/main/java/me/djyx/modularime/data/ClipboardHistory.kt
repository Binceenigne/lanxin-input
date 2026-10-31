package me.djyx.modularime.data

import android.content.Context
import android.util.AtomicFile
import me.djyx.modularime.core.TextSafety
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Explicit clipboard history, separate from input learning and never exported or sent to AI.
 * Metadata contains only a short preview; full, untruncated entries live in individual private files.
 * Call on a storage worker. No encryption layer, polling service, key or audio logging. */
class ClipboardHistory(context:Context) {
    data class Entry(val id:String,val preview:String,val copiedAt:Long)
    private data class State(val token:Long,val observed:String,val entries:List<Entry>)
    private val directory=File(context.filesDir,"clipboard-history")
    private val manifest=File(directory,"index.json")
    private val lock=StoreLocks.forFile(manifest)
    companion object {
        const val MAX_ENTRIES=300
        private fun digest(text:String)=MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it)}
    }
    private fun payload(id:String):File {require(id.matches(Regex("[0-9a-f]{64}")));return File(directory,"$id.txt")}
    private fun read():State {
        if(!manifest.exists()&&!File(manifest.path+".bak").exists())return State(-1,"",emptyList())
        val value=JSONObject(AtomicFile(manifest).openRead().bufferedReader(Charsets.UTF_8).use {it.readText()})
        require(value.getInt("version")==1)
        val array=value.getJSONArray("entries");require(array.length()<=MAX_ENTRIES)
        val entries=(0 until array.length()).map {i->val entry=array.getJSONObject(i)
            Entry(entry.getString("id"),entry.getString("preview"),entry.getLong("copiedAt")).also {require(payload(it.id).isFile)}
        }
        require(entries.map {it.id}.distinct().size==entries.size)
        return State(value.getLong("token"),value.getString("observed"),entries)
    }
    private fun atomic(file:File,text:String){
        check(directory.isDirectory||directory.mkdirs())
        val target=AtomicFile(file);val stream=target.startWrite()
        try {stream.write(text.toByteArray(Charsets.UTF_8));target.finishWrite(stream)}catch(error:Throwable){target.failWrite(stream);throw error}
    }
    private fun write(state:State){
        val entries=JSONArray();state.entries.forEach {entries.put(JSONObject().put("id",it.id).put("preview",it.preview).put("copiedAt",it.copiedAt))}
        atomic(manifest,JSONObject().put("version",1).put("token",state.token).put("observed",state.observed).put("entries",entries).toString())
    }
    fun entries():List<Entry> = synchronized(lock){read().entries}
    fun text(id:String):String = synchronized(lock){
        require(read().entries.any {it.id==id}){"剪贴板条目已变更，请刷新"}
        payload(id).readText(Charsets.UTF_8).also {require(digest(it)==id){"剪贴板条目损坏"}}
    }
    /** Sensitive metadata/fields are rejected before even creating a directory. */
    fun record(texts:List<String>,token:Long,allowed:Boolean,sensitive:Boolean=false,isCurrent:()->Boolean={true}):Boolean = synchronized(lock){
        if(!allowed||sensitive||!isCurrent())return@synchronized false
        val accepted=texts.filter {it.isNotBlank()&&!TextSafety.looksClipboardSecret(it)}.distinct().take(MAX_ENTRIES)
        val observed=digest(accepted.joinToString(""){"${it.length}:$it"})
        val old=read()
        if(old.token==token&&old.observed==observed)return@synchronized false
        val created=mutableListOf<File>()
        val incoming=accepted.map {text->
            val id=digest(text);if(!payload(id).isFile){atomic(payload(id),text);created.add(payload(id))}
            Entry(id,TextSafety.headCodePoints(text,180),token)
        }
        if(!isCurrent()){created.forEach {AtomicFile(it).delete()};return@synchronized false}
        // A draining old IME instance can finish after its replacement. Never move an older
        // observation ahead of a newer copy, or roll the deletion/deduplication token back.
        val entries=(incoming+old.entries).sortedByDescending {it.copiedAt}.distinctBy {it.id}.take(MAX_ENTRIES)
        write(State(maxOf(token,old.token),if(token>=old.token)observed else old.observed,entries))
        old.entries.filter {entry->entries.none {it.id==entry.id}}.forEach {payload(it.id).delete()}
        created.filter {file->entries.none {payload(it.id)==file}}.forEach {AtomicFile(it).delete()}
        entries!=old.entries
    }
    /** Keep the observation token so opening the panel cannot resurrect a deleted current clip. */
    fun remove(ids:Set<String>):Unit=synchronized(lock){
        val old=read();val entries=old.entries.filter {it.id !in ids}
        if(entries!=old.entries){write(old.copy(entries=entries));old.entries.filter {it.id in ids}.forEach {payload(it.id).delete()}}
    }
    fun clear():Unit=synchronized(lock){
        val old=runCatching {read()}.getOrDefault(State(-1,"",emptyList()))
        write(old.copy(entries=emptyList()))
        directory.listFiles()?.filter {it.name.matches(Regex("[0-9a-f]{64}\\.txt(?:\\.bak|\\.new)?"))}?.forEach {it.delete()};Unit
    }
}

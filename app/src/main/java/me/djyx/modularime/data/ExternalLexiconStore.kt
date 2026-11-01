package me.djyx.modularime.data

import android.content.Context
import me.djyx.modularime.core.ExternalLexiconParser
import me.djyx.modularime.core.LocalLexiconIndex
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Independent imported sources. Nothing is merged into Rime's inseparable user dictionary. */
class ExternalLexiconStore(context: Context, private val now: () -> Long = System::currentTimeMillis) {
    data class Source(val id: String, val name: String, val format: String, val count: Int, val bytes: Long, val importedAt: Long,
                      val duplicates: Int, val sha256: String, val ready: Boolean = true, val error: String = "") {
        fun json() = JSONObject().put("id", id).put("name", name).put("format", format).put("count", count).put("bytes", bytes)
            .put("importedAt", importedAt).put("duplicates", duplicates).put("sha256", sha256).put("ready", ready).put("error", error)
    }
    data class Candidate(val id: String, val sourceId: String, val sourceName: String, val word: String, val code: String, val frequency: Int)
    private data class Dictionary(val source: Source, val entries: List<ExternalLexiconParser.Entry>) {
        val index = LocalLexiconIndex(entries.mapIndexed { index, entry -> LocalLexiconIndex.Record(index.toString(), entry.word, entry.code, "zh", entry.frequency) })
    }
    private class Shared { @Volatile var dictionaries: Map<String, Dictionary>? = null }
    private val context = context.applicationContext
    private val directory = File(this.context.filesDir, "external-lexicons-v1")
    private val lock = StoreLocks.forFile(directory)
    private val shared = stores.getOrPut(directory.canonicalPath) { Shared() }
    private val settings = this.context.getSharedPreferences("preferences", Context.MODE_PRIVATE)
    companion object {
        const val MAX_SOURCES = 32
        const val MAX_TOTAL_ENTRIES = 500_000
        private const val MAX_STORED_CHARS = 64 * 1024 * 1024
        private val ids = Regex("lex_[a-f0-9-]{36}")
        private val fileNames = Regex("(lex_[a-f0-9-]{36})\\.dict\\.enc(?:\\.bak)?")
        private val stores = ConcurrentHashMap<String, Shared>()
        private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
    private fun file(id: String): EncryptedTextFile {
        require(ids.matches(id)) { "外部词库编号无效" }
        val path = File(directory, "$id.dict.enc")
        require(path.canonicalFile.parentFile == directory.canonicalFile) { "外部词库路径无效" }
        return EncryptedTextFile(context, path, "external-lexicon-v1:$id")
    }
    fun warmUp(): Unit = synchronized(lock) { current(); Unit }
    private fun current(): Map<String, Dictionary> {
        shared.dictionaries?.let { return it }
        val files = directory.listFiles().orEmpty().mapNotNull { fileNames.matchEntire(it.name)?.groupValues?.get(1) }.distinct().sorted()
        require(files.size <= MAX_SOURCES) { "外部词库文件数量超过32个，请先整理" }
        var total = 0
        val dictionaries = linkedMapOf<String, Dictionary>()
        files.forEach { id ->
            val stored = file(id)
            val dictionary = try {
                require(stored.file.length() <= MAX_STORED_CHARS * 4L + 1024) { "词库文件过大" }
                val value = JSONObject(stored.read()); require(value.keys().asSequence().toSet() == setOf("version", "source", "entries") && value.get("version") == 1)
                val source = parseSource(value.getJSONObject("source")); require(source.id == id && source.ready && source.error.isEmpty())
                val rows = value.getJSONArray("entries"); require(rows.length() == source.count && rows.length() in 1..ExternalLexiconParser.MAX_ROWS)
                require(total + rows.length() <= MAX_TOTAL_ENTRIES) { "外部词库总量超过500000条" }
                val entries = (0 until rows.length()).map { index ->
                        val row = rows.getJSONObject(index); require(row.keys().asSequence().toSet() == setOf("word", "code", "frequency"))
                        require(row.get("word") is String && row.get("code") is String && row.get("frequency") is Int)
                        ExternalLexiconParser.Entry(row.getString("word"), row.getString("code"), row.getInt("frequency")).also(ExternalLexiconParser::validateEntry)
                }
                require(entries.map { it.word to it.code }.distinct().size == entries.size)
                Dictionary(source, entries).also { total += it.entries.size }
            } catch (_: Exception) {
                Dictionary(Source(id, id, "unknown", 0, stored.file.length(), 0, 0, "", false, "词库文件不可读取或校验失败；可删除后重新导入"), emptyList())
            }
            dictionaries[id] = dictionary
        }
        return dictionaries.toMap().also { shared.dictionaries = it }
    }
    private fun parseSource(value: JSONObject): Source {
        require(value.keys().asSequence().toSet() == setOf("id", "name", "format", "count", "bytes", "importedAt", "duplicates", "sha256", "ready", "error"))
        require(listOf("id", "name", "format", "sha256", "error").all { value.get(it) is String })
        require(listOf("count", "duplicates").all { value.get(it) is Int } && value.get("ready") is Boolean)
        require(listOf("bytes", "importedAt").all { value.get(it) is Int || value.get(it) is Long })
        val source = Source(value.getString("id"), value.getString("name"), value.getString("format"), value.getInt("count"), value.getLong("bytes"), value.getLong("importedAt"), value.getInt("duplicates"), value.getString("sha256"), value.getBoolean("ready"), value.getString("error"))
        require(ids.matches(source.id) && source.name.isNotBlank() && source.name.length <= 120 && source.name.none { it.isISOControl() })
        require(source.format in setOf("rime", "tsv") && source.count in 1..ExternalLexiconParser.MAX_ROWS && source.bytes in 1..ExternalLexiconParser.MAX_BYTES.toLong())
        require(source.importedAt >= 0 && source.duplicates in 0..ExternalLexiconParser.MAX_ROWS && Regex("[a-f0-9]{64}").matches(source.sha256))
        return source
    }
    fun listSources(): List<Source> = synchronized(lock) { current().values.map { it.source } }
    fun sourcesJson() = JSONArray(listSources().map { it.json() })
    /** Explicit App review worker only, never a per-key whole-source scan. */
    fun matchingWords(keys: Set<String>): Set<String> = synchronized(lock) {
        current().values.asSequence().flatMap { it.entries.asSequence() }
            .map { me.djyx.modularime.core.VocabularyTerms.key(it.word) }.filter { it in keys }.toSet()
    }
    fun importText(name: String, text: String): Source {
        val label = name.trim(); require(label.isNotBlank() && label.length <= 120 && label.none { it.isISOControl() }) { "词库文件名须为1至120字且不含控制字符" }
        val parsed = ExternalLexiconParser.parse(text) // Validate the complete source before any file write.
        val source = Source("lex_${UUID.randomUUID()}", label, parsed.format, parsed.entries.size, text.toByteArray(Charsets.UTF_8).size.toLong(), now().coerceAtLeast(0), parsed.duplicateRows, digest(text))
        val dictionary = Dictionary(source, parsed.entries)
        val serialized = JSONObject().put("version", 1).put("source", source.json()).put("entries", JSONArray(parsed.entries.map { entry -> JSONObject().put("word", entry.word).put("code", entry.code).put("frequency", entry.frequency) })).toString()
        require(serialized.length <= MAX_STORED_CHARS) { "转换后的词库文件过大" }
        return synchronized(lock) {
            val existing = current(); require(existing.size < MAX_SOURCES) { "外部词库最多32个，请先删除不再使用的词库" }
            require(existing.values.sumOf { it.entries.size } + dictionary.entries.size <= MAX_TOTAL_ENTRIES) { "外部词库总量最多500000条" }
            file(source.id).write(serialized)
            shared.dictionaries = existing + (source.id to dictionary)
            source
        }
    }
    fun preview(id: String, offset: Int = 0, limit: Int = 100): JSONObject = synchronized(lock) {
        require(offset >= 0 && limit in 1..200) { "预览分页参数无效" }
        val dictionary = current()[id] ?: error("词库已删除，请刷新列表")
        val start = offset.coerceAtMost(dictionary.entries.size)
        val selected = dictionary.entries.subList(start, (start + limit).coerceAtMost(dictionary.entries.size))
        JSONObject().put("source", dictionary.source.json()).put("items", JSONArray(selected.map { JSONObject().put("word", it.word).put("code", it.code).put("frequency", it.frequency) }))
            .put("total", dictionary.entries.size).put("offset", offset).put("limit", limit).put("hasMore", offset.toLong() + selected.size < dictionary.entries.size)
    }
    /** Deletes the complete source and AtomicFile recovery/pending files, including unreadable data. */
    fun remove(id: String): Boolean = synchronized(lock) {
        require(ids.matches(id)) { "外部词库编号无效" }; val existing = current(); if (id !in existing) return@synchronized false
        file(id).delete(); shared.dictionaries = existing - id; true
    }
    /** Ready indexes only. No disk access or whole-source scans on a key press. */
    fun suggest(raw: String, language: String = "zh", learningAllowed: Boolean = true, limit: Int = 16): List<Candidate> {
        require(limit in 1..200)
        if (!learningAllowed || language != "zh" || settings.getBoolean("private", false) || !settings.getBoolean("learning", true)) return emptyList()
        val dictionaries = shared.dictionaries ?: return emptyList()
        return dictionaries.values.asSequence().filter { it.source.ready }.flatMap { dictionary ->
            dictionary.index.suggest(raw, "zh", limit, prefix = true).asSequence().map { entry -> Candidate("${dictionary.source.id}_${entry.id}", dictionary.source.id, dictionary.source.name, entry.word, entry.code, entry.frequency) }
        }.sortedWith(compareByDescending<Candidate> { it.frequency }.thenBy { it.word }.thenBy { it.sourceId }).distinctBy { it.word to it.code }.take(limit).toList()
    }
}

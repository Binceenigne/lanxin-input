package me.djyx.modularime.data

import me.djyx.modularime.core.HanReadingTable
import me.djyx.modularime.core.CandidateWeights
import me.djyx.modularime.core.LocalLexiconIndex
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Confirmed local vocabulary only; never keys, editor context or unaccepted AI output. */
class PersonalLexicon(private val prefs: AppPrefs) {
    data class Entry(val id: String, val word: String, val code: String, val language: String, val frequency: Int) {
        fun json() = JSONObject().put("id", id).put("word", word).put("code", code).put("language", language).put("frequency", frequency)
    }
    data class PendingReading(val id: String, val word: String, val reason: String) {
        fun json() = JSONObject().put("id", id).put("word", word).put("reason", reason)
    }
    data class AddResult(val added: Int, val duplicates: Int, val pending: List<PendingReading>) {
        fun json() = JSONObject().put("added", added).put("duplicates", duplicates).put("pending", JSONArray(pending.map { it.json() }))
    }
    data class ReadingResult(val code: String?, val reason: String, val unknown: List<String> = emptyList(), val ambiguous: List<String> = emptyList()) {
        fun json() = JSONObject().put("code", code ?: JSONObject.NULL).put("reason", reason).put("unknown", JSONArray(unknown)).put("ambiguous", JSONArray(ambiguous))
    }
    private data class State(val entries: List<Entry>, val sources: Map<String, String>, val legacyHash: String) {
        val byId = entries.associateBy { it.id }
        val byWord = entries.groupBy { it.word.lowercase(Locale.ROOT) }
        val wordLanguages = entries.map { it.word.lowercase(Locale.ROOT) to it.language }.toHashSet()
    }
    private data class Cached(val state: State, val legacyRaw: String, val index: LocalLexiconIndex, val readingIndexReady: Boolean)
    private class Shared {
        @Volatile var cached: Cached? = null
        var readings: HanReadingTable? = null
        var readingFailure: String? = null
    }
    private val file = EncryptedTextFile(prefs.context, File(prefs.context.filesDir, "personal-lexicon-v2.enc"), "personal-lexicon-v2")
    private val lock = StoreLocks.forFile(file.file)
    private val shared = stores.getOrPut(file.file.canonicalPath) { Shared() }

    companion object {
        const val LIMIT = 50_000
        const val MAX_JSON_CHARS = 32 * 1024 * 1024
        const val MAX_WORD_POINTS = 10_000
        const val MAX_READING_COMBINATIONS = 8
        const val MAX_READING_WORD_POINTS = 12
        private val stores = ConcurrentHashMap<String, Shared>()
        private val identifiers = Regex("[A-Za-z0-9_-]{1,80}")
        private val codes = Regex("[a-zA-Z0-9' -]{0,200}")
        private val sourceNames = setOf("manual", "learned", "ai", "phrase")
        private fun digest(text: String) = digest(text.toByteArray(Charsets.UTF_8))
        private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        private fun checkedWord(value: String): String {
            val text = value.trim()
            require(text.isNotBlank() && text.codePointCount(0, text.length) <= MAX_WORD_POINTS && text.none { it.isISOControl() && it !in "\n\r\t" }) { "词语或常用语应为1至10000字，不能包含无效控制字符" }
            var position = 0
            while (position < text.length) {
                val char = text[position++]
                if (char.isHighSurrogate()) { require(position < text.length && text[position].isLowSurrogate()) { "词语包含无效字符" }; position++ }
                else require(!char.isLowSurrogate()) { "词语包含无效字符" }
            }
            return text
        }
        private fun parse(value: JSONObject): Entry {
            require(value.keys().asSequence().toSet() == setOf("id", "word", "code", "language", "frequency")) { "词条字段不完整" }
            require(listOf("id", "word", "code", "language").all { value.get(it) is String } && value.get("frequency") is Int) { "词条字段类型无效" }
            val id = value.getString("id"); val text = checkedWord(value.getString("word")); val code = value.getString("code").trim().lowercase(Locale.ROOT)
            val language = value.getString("language"); val frequency = value.getInt("frequency")
            require(identifiers.matches(id)) { "词条编号无效" }
            require(codes.matches(code)) { "编码仅支持200个以内字母、数字、空格、单引号和连字符" }
            require(language in setOf("zh", "en") && frequency in 1..9999) { "语言或词频无效" }
            return Entry(id, text, code, language, frequency)
        }
        private fun validatedEntries(text: String): List<Entry> {
            require(text.length <= MAX_JSON_CHARS) { "个人词库文件最多32Mi字符" }
            val array = JSONArray(text); require(array.length() <= LIMIT) { "个人词库最多50000条" }
            val entries = (0 until array.length()).map { parse(array.getJSONObject(it)) }
            require(entries.map { it.id }.distinct().size == entries.size) { "词条编号重复" }
            require(entries.map { Triple(it.word.lowercase(Locale.ROOT), it.code, it.language) }.distinct().size == entries.size) { "词语与编码重复" }
            return entries
        }
        /** Legacy backups keep the original five fields. Source metadata is stored separately. */
        fun validateJson(text: String) = JSONArray(validatedEntries(text).map { it.json() }).toString()
        private fun parseSnapshot(value: JSONObject, legacyHash: String): State {
            require(value.toString().length.toLong() + 96 <= MAX_JSON_CHARS) { "个人词库快照超过32Mi字符" }
            require(value.keys().asSequence().toSet() == setOf("version", "entries", "sources") && value.get("version") == 2) { "个人词库快照格式无效" }
            val entries = validatedEntries(value.getJSONArray("entries").toString()); val ids = entries.map { it.id }.toSet()
            val sourceObject = value.getJSONObject("sources")
            val sources = sourceObject.keys().asSequence().associateWith { id ->
                require(id in ids && sourceObject.get(id) is String && sourceObject.getString(id) in sourceNames) { "个人词源元数据无效" }
                sourceObject.getString(id)
            }
            return State(entries, sources, legacyHash)
        }
        fun validateSnapshot(value: JSONObject) { parseSnapshot(value, "") }
        private fun encode(state: State) = JSONObject().put("version", 2).put("entries", JSONArray(state.entries.map { it.json() })).put("sources", JSONObject(state.sources))
        private fun languageFor(word: String) = if (word.length <= 200 && Regex("[A-Za-z][A-Za-z0-9' -]*").matches(word)) "en" else "zh"
        private fun newId() = "word_${UUID.randomUUID()}"
        fun phraseId(text: String) = "phrase_${digest(text)}"
    }

    /** Invoke on a worker before candidate lookup or settings paging. */
    fun warmUp(loadReadings: Boolean = true): Unit = synchronized(lock) { if (loadReadings) readingTable(); current(); Unit }
    private fun indexed(state: State, legacyRaw: String): Cached {
        val table = shared.readings
        val alternatives = if (table == null) emptyMap() else state.entries.asSequence().filter { it.language == "zh" && it.code.isBlank() && state.sources[it.id] != "phrase" }
            .mapNotNull { entry -> table.indexCodes(entry.word, MAX_READING_COMBINATIONS, MAX_READING_WORD_POINTS).takeIf { it.isNotEmpty() }?.let { entry.id to it } }.toMap()
        val records = state.entries.map { LocalLexiconIndex.Record(it.id, it.word, it.code, it.language, it.frequency) }
        return Cached(state, legacyRaw, LocalLexiconIndex(records, alternatives), table != null)
    }
    private fun current(): State {
        val raw = prefs.text("personalWords", "[]")
        shared.cached?.takeIf { it.legacyRaw == raw }?.let {
            if (!it.readingIndexReady && shared.readings != null) shared.cached = indexed(it.state, raw)
            else if (it.legacyRaw !== raw) shared.cached = it.copy(legacyRaw = raw)
            return it.state
        }
        val hash = digest(raw)
        val old = shared.cached?.state ?: if (file.exists()) {
            require(file.file.length() <= MAX_JSON_CHARS * 4L + 1024) { "个人词库文件过大" }
            val stored = JSONObject(file.read()); val savedHash = stored.remove("legacyHash")
            require(savedHash is String && Regex("[a-f0-9]{64}").matches(savedHash)) { "个人词库迁移标记无效" }
            parseSnapshot(stored, savedHash)
        } else null
        val state = if (old != null && old.legacyHash == hash) old else State(validatedEntries(raw), emptyMap(), hash)
        if ((old == null && state.entries.isNotEmpty()) || (old != null && old.legacyHash != hash)) persist(state, raw)
        else shared.cached = indexed(state, raw)
        return state
    }
    private fun persist(state: State, legacyRaw: String = prefs.text("personalWords", "[]")) {
        var characters = 128L
        state.entries.forEach { characters += it.json().toString().length + 1L; require(characters <= MAX_JSON_CHARS) { "个人词库总量超过32Mi字符，请分组导出后整理" } }
        state.sources.forEach { (id, source) -> characters += JSONObject.quote(id).length + JSONObject.quote(source).length + 2L }
        require(characters <= MAX_JSON_CHARS) { "个人词库总量超过32Mi字符，请分组导出后整理" }
        val text = encode(state).put("legacyHash", state.legacyHash).toString()
        require(text.length <= MAX_JSON_CHARS) { "个人词库总量超过32Mi字符，请分组导出后整理" }
        if (state.entries.any { it.language == "zh" && it.code.isBlank() && it.word.codePointCount(0, it.word.length) <= MAX_READING_WORD_POINTS }) readingTable()
        val cached = indexed(state, legacyRaw) // Finish the immutable index before replacing the file.
        file.write(text); shared.cached = cached
    }
    private fun readingTable(): HanReadingTable? {
        if (shared.readings != null || shared.readingFailure != null) return shared.readings
        try {
            val manifest = JSONObject(prefs.context.assets.open("rime/PACK.json").bufferedReader().use { it.readText() })
            val expected = manifest.getJSONObject("files").getString("han_readings.tsv")
            require(Regex("[a-f0-9]{64}").matches(expected)) { "读音清单无效" }
            val bytes = prefs.context.assets.open("rime/han_readings.tsv").use { input ->
                val buffer = java.io.ByteArrayOutputStream(); val chunk = ByteArray(8192)
                while (true) { val count = input.read(chunk); if (count < 0) break; require(buffer.size() + count <= 2_000_000) { "读音表过大" }; buffer.write(chunk, 0, count) }; buffer.toByteArray()
            }
            require(digest(bytes) == expected) { "读音表校验失败" }
            val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            shared.readings = HanReadingTable.parse(decoder.decode(ByteBuffer.wrap(bytes)).toString())
        } catch (_: Exception) { shared.readingFailure = "本地读音表不可用，请补充编码" }
        return shared.readings
    }
    fun readingFor(word: String, spelling: String? = null): ReadingResult = synchronized(lock) {
        val text = checkedWord(word)
        if (languageFor(text) == "en") return@synchronized ReadingResult(text.lowercase(Locale.ROOT), "英文原词")
        val table = readingTable() ?: return@synchronized ReadingResult(null, shared.readingFailure ?: "本地读音表未就绪")
        val result = table.resolve(text, spelling)
        if ((result.code?.length ?: 0) > 200) ReadingResult(null, "词条较长，请在常用语中使用或补充200字符以内编码")
        else ReadingResult(result.code, result.reason, result.unknown, result.ambiguous)
    }
    fun items(): List<Entry> = synchronized(lock) { current().entries.toList() }
    fun itemsJson() = JSONArray(items().map { it.json() })
    fun metadataJson(): JSONObject = synchronized(lock) { JSONObject(current().sources) }
    fun contains(word: String, language: String? = null): Boolean = synchronized(lock) {
        val state = current(); val normalized = word.trim().lowercase(Locale.ROOT)
        if (language == null) normalized in state.byWord else normalized to language in state.wordLanguages
    }
    fun source(id: String): String = synchronized(lock) { current().sources[id] ?: "manual" }
    /** Candidate labels read already-warmed metadata without IO or taking the store lock. */
    fun sourceOf(id: String): String = shared.cached?.state?.sources?.get(id) ?: "manual"
    fun phraseText(id: String): String? {
        if (!id.startsWith("phrase_") || !identifiers.matches(id)) return null
        return PhraseStore(prefs.context).all().firstOrNull { phraseId(it) == id }
    }
    fun removeCombined(id: String): Boolean {
        if (id.startsWith("phrase_")) { val text = phraseText(id) ?: return false; PhraseStore(prefs.context).remove(text); return true }
        return synchronized(lock) { if (id !in current().byId) false else { remove(id); true } }
    }
    fun snapshot(): JSONObject = synchronized(lock) { encode(current()) }
    fun restoreSnapshot(value: JSONObject): Unit = synchronized(lock) { persist(parseSnapshot(value, digest(prefs.text("personalWords", "[]")))) }
    /** Restore a group transactionally, keeping an old five-field preference restore compatible. */
    fun <T> replaceForRestore(value: JSONObject, action: () -> T): T = synchronized(lock) {
        val raw = prefs.text("personalWords", "[]"); val state = parseSnapshot(value, digest(raw))
        val previous = if (file.exists()) file.read() else null; val before = shared.cached
        try {
            persist(state); val result = action(); val after = prefs.text("personalWords", "[]")
            if (raw != after) persist(State(state.entries, state.sources, digest(after)), after)
            result
        } catch (failure: Throwable) {
            runCatching { if (previous == null) file.delete() else file.write(previous); shared.cached = before }.exceptionOrNull()?.let(failure::addSuppressed)
            throw failure
        }
    }
    private fun mayLearn(allowed: Boolean) = allowed && !prefs.flag("private") && prefs.flag("learning", true)
    /** Manual actions are explicit; automatic learned/AI saves also enforce learning/privacy settings. */
    fun upsert(value: JSONObject) { upsertBatch(listOf(value)) }
    fun upsertBatch(values: List<JSONObject>, source: String = "manual", learningAllowed: Boolean = true): Int = synchronized(lock) {
        require(source in sourceNames) { "个人词源无效" }
        if (!learningAllowed || (source in setOf("learned", "ai") && !mayLearn(learningAllowed))) return@synchronized 0
        require(values.size <= LIMIT) { "一次最多保存50000条词语" }
        require(values.sumOf { it.toString().length.toLong() } <= MAX_JSON_CHARS) { "批量词条超过32Mi字符" }
        val incoming = values.map { value -> val copy = JSONObject(value.toString()); if (copy.optString("id").isBlank()) copy.put("id", newId()); parse(copy) }
        require(incoming.map { it.id }.distinct().size == incoming.size) { "批量词条编号重复" }
        val old = current(); val merged = LinkedHashMap(old.byId); incoming.forEach { merged[it.id] = it }
        val validated = validatedEntries(JSONArray(merged.values.map { it.json() }).toString()); val sources = old.sources + incoming.associate { it.id to source }
        if (validated != old.entries || sources != old.sources) persist(State(validated, sources, old.legacyHash))
        incoming.size
    }
    fun addWords(text: String, learningAllowed: Boolean = true): AddResult {
        require(text.length <= MAX_JSON_CHARS) { "批量词语过多" }
        return addWords(text.lineSequence().filter { it.isNotBlank() }.toList(), "manual", learningAllowed)
    }
    fun addWords(words: Collection<String>, source: String = "manual", learningAllowed: Boolean = true): AddResult = synchronized(lock) {
        require(source in sourceNames) { "个人词源无效" }
        if (!learningAllowed || (source in setOf("learned", "ai") && !mayLearn(learningAllowed))) return@synchronized AddResult(0, 0, emptyList())
        require(words.size <= LIMIT) { "一次最多保存50000条词语" }
        require(words.sumOf { it.length.toLong() } <= MAX_JSON_CHARS) { "批量词语超过32Mi字符" }
        val incoming = words.map(::checkedWord) // Validate the complete batch before writing.
        val old = current(); val known = old.byWord.keys.toMutableSet(); val added = mutableListOf<Entry>(); val pending = mutableListOf<PendingReading>(); var duplicates = 0
        for (text in incoming) {
            if (!known.add(text.lowercase(Locale.ROOT))) { duplicates++; continue }
            val result = readingFor(text); val entry = Entry(newId(), text, result.code.orEmpty(), languageFor(text), 1)
            added += entry; if (result.code == null) pending += PendingReading(entry.id, entry.word, result.reason)
        }
        require(old.entries.size + added.size <= LIMIT) { "个人词库最多50000条" }
        if (added.isNotEmpty()) persist(State(old.entries + added, old.sources + added.associate { it.id to source }, old.legacyHash))
        AddResult(added.size, duplicates, pending)
    }
    fun learnConstructed(word: String, code: String, hostAccepted: Boolean, learningAllowed: Boolean): Boolean = synchronized(lock) {
        if (!hostAccepted || !mayLearn(learningAllowed)) return@synchronized false
        val text = checkedWord(word)
        if (text.codePointCount(0, text.length) !in 2..LocalLexiconIndex.MAX_CANDIDATE_POINTS) return@synchronized false
        val old = current(); val resolved = readingFor(text, code).code
        val matching = old.byWord[text.lowercase(Locale.ROOT)].orEmpty().filter { it.language == "zh" }
        val existing = matching.firstOrNull { resolved != null && it.code == resolved } ?: matching.firstOrNull { it.code.isBlank() } ?: matching.firstOrNull()
        if (existing != null) {
            val updated = existing.copy(code = existing.code.ifBlank { resolved.orEmpty() }, frequency = (existing.frequency + 1).coerceAtMost(9999))
            if (updated != existing && mayLearn(learningAllowed)) persist(State(old.entries.map { if (it.id == existing.id) updated else it }, old.sources, old.legacyHash))
            return@synchronized true
        }
        if (old.entries.size >= LIMIT) return@synchronized false
        if (!mayLearn(learningAllowed)) return@synchronized false
        val entry = Entry(newId(), text, resolved.orEmpty(), "zh", 1)
        persist(State(old.entries + entry, old.sources + (entry.id to "learned"), old.legacyHash)); true
    }
    fun remove(id: String): Unit = synchronized(lock) { require(identifiers.matches(id)); val old = current(); if (id in old.byId) persist(State(old.entries.filterNot { it.id == id }, old.sources - id, old.legacyHash)) }
    fun clear(): Unit = synchronized(lock) { val old = current(); persist(State(emptyList(), emptyMap(), old.legacyHash)) }
    /** Hot path: immutable ready index only. A worker warms it after a legacy preference restore. */
    fun suggest(raw: String, language: String, learningAllowed: Boolean = true, limit: Int = 16): List<Entry> {
        if (!mayLearn(learningAllowed)) return emptyList()
        val cached = shared.cached ?: return emptyList()
        if (cached.legacyRaw !== prefs.text("personalWords", "[]")) return emptyList()
        return cached.index.suggest(raw, language, limit).mapNotNull { cached.state.byId[it.id] }
    }
    /** Same exact-code matches as recall; bounded immutable-index reads only, never file IO.
     * Existing AI/manual/constructed entries participate immediately, including native duplicates. */
    fun candidateWeights(raw: String, language: String, learningAllowed: Boolean = true): Map<String,Double> =
        suggest(raw,language,learningAllowed).groupBy {it.word}.mapValues {(_,entries)->
            CandidateWeights.savedWordWeight(entries.maxOf {it.frequency})
        }
    fun recordUse(id: String, learningAllowed: Boolean): Unit = synchronized(lock) {
        if (!mayLearn(learningAllowed)) return@synchronized
        val old = current(); val entry = old.byId[id] ?: return@synchronized
        if (entry.frequency < 9999) persist(State(old.entries.map { if (it.id == id) it.copy(frequency = it.frequency + 1) else it }, old.sources, old.legacyHash))
    }
    /** PhraseStore remains authoritative for existing long/multiline content, pins and usage. */
    fun page(offset: Int = 0, limit: Int = 100, query: String = "", source: String = "all", language: String = ""): JSONObject = synchronized(lock) {
        require(offset >= 0 && limit in 1..200 && query.length <= 200 && source in sourceNames + "all" && language in setOf("", "zh", "en"))
        val old = current(); val phraseTexts = if (source in setOf("all", "phrase")) PhraseStore(prefs.context).all() else emptyList()
        val needle = query.trim().lowercase(Locale.ROOT)
        fun view(entry: Entry, entrySource: String) = entry.json().put("source", entrySource).put("readingPending", entry.language == "zh" && entry.code.isBlank() && entrySource != "phrase")
        if (needle.isEmpty() && source == "all" && language.isEmpty()) {
            val total = old.entries.size + phraseTexts.size
            val selected = sequence {
                val wordStart = offset.coerceAtMost(old.entries.size)
                old.entries.subList(wordStart, (wordStart + limit).coerceAtMost(old.entries.size)).forEach { yield(view(it, old.sources[it.id] ?: "manual")) }
                val remaining = limit - (old.entries.size - offset).coerceIn(0, limit)
                val phraseStart = (offset - old.entries.size).coerceIn(0, phraseTexts.size)
                if (remaining > 0) phraseTexts.subList(phraseStart, (phraseStart + remaining).coerceAtMost(phraseTexts.size)).forEach { text -> yield(view(Entry(phraseId(text), text, "", languageFor(text), 1), "phrase")) }
            }.toList()
            return@synchronized JSONObject().put("items", JSONArray(selected)).put("total", total).put("offset", offset).put("limit", limit).put("hasMore", offset.toLong() + selected.size < total)
        }
        val matches = sequence {
            old.entries.forEach { entry -> val origin = old.sources[entry.id] ?: "manual"; if ((source == "all" || source == origin) && (language.isEmpty() || entry.language == language) && (needle.isEmpty() || entry.word.lowercase(Locale.ROOT).contains(needle) || entry.code.contains(needle))) yield(view(entry, origin)) }
            phraseTexts.forEach { text -> val lang = languageFor(text); if ((language.isEmpty() || lang == language) && (needle.isEmpty() || text.lowercase(Locale.ROOT).contains(needle))) yield(view(Entry(phraseId(text), text, "", lang, 1), "phrase")) }
        }
        val selected = mutableListOf<JSONObject>(); var total = 0
        matches.forEach { item -> if (total >= offset && selected.size < limit) selected += item; total++ }
        JSONObject().put("items", JSONArray(selected)).put("total", total).put("offset", offset).put("limit", limit).put("hasMore", offset.toLong() + selected.size < total)
    }
    fun combinedItemsJson(): JSONArray = synchronized(lock) {
        val old = current(); val result = JSONArray(old.entries.map { it.json().put("source", old.sources[it.id] ?: "manual") })
        PhraseStore(prefs.context).all().forEach { text -> result.put(Entry(phraseId(text), text, "", languageFor(text), 1).json().put("source", "phrase")) }; result
    }
    fun exportTsv(): String = synchronized(lock) {
        val entries = current().entries
        require(entries.none { it.word.any { char -> char in "\n\r\t" } }) { "多行词条请使用设置备份导出，TSV不能无损保存换行或制表符" }
        "# lanxin-personal-words-v1\nlanguage\tcode\tword\tfrequency\n" + entries.joinToString("\n") { "${it.language}\t${it.code}\t${it.word}\t${it.frequency}" }
    }
    fun importTsv(text: String): Int = synchronized(lock) {
        require(text.length <= MAX_JSON_CHARS) { "词库文件最多32Mi字符" }
        val imported = text.lineSequence().map { it.trimEnd('\r') }.filter { it.isNotBlank() && !it.startsWith('#') }.filterNot { it == "language\tcode\tword\tfrequency" }.map { line ->
            val cells = line.split('\t'); require(cells.size == 4) { "每行须为语言、编码、词语、词频四列TSV" }
            parse(JSONObject().put("id", newId()).put("language", cells[0]).put("code", cells[1]).put("word", cells[2]).put("frequency", cells[3].toIntOrNull() ?: error("词频必须为整数")))
        }.toList()
        require(imported.isNotEmpty()) { "文件中没有词条" }
        val old = current(); val merged = (old.entries + imported).distinctBy { Triple(it.word.lowercase(Locale.ROOT), it.code, it.language) }
        require(merged.size <= LIMIT) { "合并后超过50000条词语" }
        val added = merged.drop(old.entries.size)
        persist(State(merged, old.sources + added.associate { it.id to "manual" }, old.legacyHash)); added.size
    }
}

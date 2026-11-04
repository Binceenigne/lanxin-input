package me.djyx.modularime.data

import android.content.Context
import me.djyx.modularime.core.TextSafety
import me.djyx.modularime.core.VocabularyTerms
import me.djyx.modularime.core.VocabularyDomainSupport
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Coarse, confirmed-word aggregates, never an input/event log. No network work lives here.
 *
 * IME calls only enqueue confirmed words. One shared process-local queue owns memory and the
 * encrypted AtomicFile; bursts produce one delayed write. snapshot/backup/checkpoint methods
 * wait for that queue, so callers use their data executor, especially during first loading.
 * Android auto-backup is disabled. exportBackup is an explicit, credential-free transfer;
 * clear removes aggregates, archives, scenario/history indexes and the resumable checkpoint.
 */
class VocabularyReviewStore private constructor(private val shared: Shared) {
    constructor(context: Context) : this(sharedFor(context.applicationContext))
    internal constructor(backend: Backend, clock: () -> Long) : this(Shared(backend, clock))

    data class WordCount(
        val word: String, val language: String = "zh", val count: Long = 0,
        val sources: List<String> = emptyList(), val isNew: Boolean = false,
        val reviewedCount: Long = 0, val reviewedNew: Boolean = false
    ) {
        fun toJson() = JSONObject().put("word", word).put("language", language).put("count", count)
            .put("sources", JSONArray(sources)).put("isNew", isNew)
            .put("reviewedCount", reviewedCount).put("reviewedNew", reviewedNew)
    }
    data class Scene(
        val id: String, val title: String, val description: String,
        val seedWords: List<String>, val updatedAt: Long = 0
    ) {
        fun toJson() = JSONObject().put("id", id).put("title", title).put("description", description)
            .put("seedWords", JSONArray(seedWords)).put("updatedAt", updatedAt)
    }
    /** The model supplies no pronunciation/code; only offline verified words become usable. */
    data class Candidate(val word: String, val language: String, val sceneId: String, val accepted: Boolean = false) {
        fun toJson() = JSONObject().put("word", word).put("language", language).put("sceneId", sceneId).put("accepted", accepted)
    }
    data class Checkpoint(
        val runId: String, val periodId: String, val stage: String, val words: List<WordCount>,
        val scenes: List<Scene> = emptyList(), val completedSceneIds: List<String> = emptyList(),
        val candidates: List<Candidate> = emptyList(), val startedAt: Long, val updatedAt: Long,
        val thinking: String = "default", val error: String = "",
        val parallelism: Int = 10, val retryAttempt: Int = 0, val retryAt: Long = 0,
        val duplicateCount: Int = 0, val rateLimitCount: Int = 0, val rejectedCount: Int = 0
    ) {
        fun toJson() = JSONObject().put("runId", runId).put("periodId", periodId).put("stage", stage)
            .put("words", JSONArray(words.map { it.toJson() })).put("scenes", JSONArray(scenes.map { it.toJson() }))
            .put("completedSceneIds", JSONArray(completedSceneIds)).put("candidates", JSONArray(candidates.map { it.toJson() }))
            .put("startedAt", startedAt).put("updatedAt", updatedAt).put("thinking", thinking).put("error", error)
            .put("parallelism", parallelism).put("retryAttempt", retryAttempt).put("retryAt", retryAt)
            .put("duplicateCount", duplicateCount).put("rateLimitCount", rateLimitCount)
            .put("rejectedCount", rejectedCount)
    }
    data class Period(
        val id: String, val startAt: Long, val endAt: Long, val words: List<WordCount> = emptyList(),
        val reviewedAt: Long = 0, val overflowCount: Long = 0
    ) {
        val pendingWords get() = words.filter { it.count > it.reviewedCount || it.isNew && !it.reviewedNew }
        fun toJson() = JSONObject().put("id", id).put("startAt", startAt).put("endAt", endAt)
            .put("words", JSONArray(words.map { it.toJson() })).put("reviewedAt", reviewedAt).put("overflowCount", overflowCount)
        fun toUiJson(limit: Int): JSONObject {
            val frequent = words.filter { it.count > 0 }.sortedWith(wordOrder)
            val added = words.filter { it.isNew }.sortedWith(wordOrder)
            val shown = (frequent.take(limit / 2) + added.take(limit / 2) + words.sortedWith(wordOrder))
                .distinctBy { wordKey(it.word, it.language) }.take(limit)
            return JSONObject().put("id", id).put("startAt", startAt).put("endAt", endAt)
                .put("words", JSONArray(shown.map { it.toJson() })).put("reviewedAt", reviewedAt).put("overflowCount", overflowCount)
                .put("totalWordCount", words.size).put("totalNewCount", added.size).put("totalFrequencyCount", frequent.size)
                .put("totalPendingCount", pendingWords.size).put("totalPendingNewCount", pendingWords.count { it.isNew && !it.reviewedNew }).put("wordsTruncated", words.size > shown.size)
        }
    }
    data class Snapshot(
        val periodDays: Int, val current: Period, val archives: List<Period>, val scenes: List<Scene>,
        val expanded: List<Candidate>, val checkpoint: Checkpoint?, val due: Boolean,
        val snoozedUntil: Long, val storageError: String = "",
        val reports: List<Checkpoint> = emptyList(), val dismissed: List<String> = emptyList()
    ) {
        val highFrequency get() = current.words.filter { it.count > 0 }.sortedWith(wordOrder)
        val newWords get() = current.words.filter { it.isNew }.sortedWith(wordOrder)
        /** A bounded settings bridge projection, never the persistence/backup document. The
         * workspace controller caches this until review data changes, outside IME typing. */
        fun toUiJson(): JSONObject {
            val byScene = expanded.groupingBy { it.sceneId }.eachCount()
            val cp = checkpoint?.let { value -> value.copy(candidates = value.candidates.take(200)).toJson()
                .put("totalCandidateCount", value.candidates.size).put("acceptedCandidateCount", value.candidates.count { it.accepted })
                .put("pendingCandidateCount", value.candidates.count { !it.accepted }).put("candidatesTruncated", value.candidates.size > 200) }
            return JSONObject().put("periodDays", periodDays).put("current", current.toUiJson(600))
            .put("archives", JSONArray(archives.map { it.toUiJson(100) })).put("scenes", JSONArray(scenes.take(48).map { it.toJson().put("expandedCount", byScene[it.id] ?: 0) }))
            .put("expanded", JSONArray(expanded.takeLast(1000).map { it.toJson() })).put("checkpoint", cp ?: JSONObject.NULL)
            .put("highFrequency", JSONArray(highFrequency.take(200).map { it.toJson() })).put("newWords", JSONArray(newWords.take(200).map { it.toJson() }))
            .put("totalSceneCount", scenes.size).put("scenesTruncated", scenes.size > 48).put("totalExpandedCount", expanded.size).put("expandedTruncated", expanded.size > 1000)
            .put("reports", JSONArray(reports.map { cp -> JSONObject().put("runId", cp.runId).put("periodId", cp.periodId)
                .put("startedAt", cp.startedAt).put("updatedAt", cp.updatedAt).put("stage", cp.stage).put("sceneCount", cp.scenes.size)
                .put("wordCount", cp.candidates.size).put("newCount", cp.words.count { it.isNew && !it.reviewedNew }) }))
            .put("due", due).put("snoozedUntil", snoozedUntil).put("storageError", storageError)
        }
        fun toJson() = toUiJson()
    }

    /** allowed is the caller's current learning/private/editor gate, not stored consent. */
    fun recordConfirmed(word: String, source: String, allowed: Boolean, language: String = languageOf(word), isNew: Boolean = false) {
        if (!allowed || !validWord(word, language)) return
        shared.enqueue { add(word, language, safeSource(source), 1, isNew) }
    }
    fun recordAdded(words: Collection<String>, source: String, allowed: Boolean, language: String = "auto") {
        if (!allowed) return
        // Freeze the caller's collection before the asynchronous boundary.
        val safe = words.take(MAX_TERMS_PER_PERIOD).mapNotNull { word ->
            val lang = if (language == "auto") languageOf(word) else language
            if (validWord(word, lang)) word to lang else null
        }
        val omitted = (words.size - MAX_TERMS_PER_PERIOD).coerceAtLeast(0)
        shared.enqueue {
            safe.forEach { (word, lang) -> add(word, lang, safeSource(source), 0, true) }
            if (omitted > 0) { current = current.copy(overflowCount = (current.overflowCount + omitted).coerceAtMost(MAX_COUNT)); dirty() }
        }
    }
    fun snapshot(now: Long = System.currentTimeMillis()): Snapshot = shared.call { rotate(now); snapshot(now) }
    fun due(days: Int? = null, now: Long = System.currentTimeMillis()): Boolean = shared.call {
        require(days == null || days in setOf(3, 7))
        rotate(now)
        // A reminder never changes the collection period or starts a request.
        now >= snoozedUntil && (archives.any { it.pendingWords.isNotEmpty() } ||
            currentWords.isNotEmpty() && now - current.startAt >= (days ?: periodDays) * DAY)
    }
    fun setPeriodDays(days: Int): Snapshot = shared.call {
        require(days in setOf(3, 7)) { "整理周期只能是 3 天或 7 天" }
        writable(); rotate(clock())
        if (periodDays != days) {
            // Keep every count in the same period; shortening may make it immediately due.
            periodDays = days; current = current.copy(endAt = current.startAt + days * DAY); dirty(); rotate(clock())
        }
        snapshot(clock())
    }
    fun snooze(now: Long = System.currentTimeMillis()): Snapshot = shared.call {
        writable(); snoozedUntil = now + DAY; dirty(); snapshot(now)
    }
    fun beginReview(periodId: String): Checkpoint = shared.call {
        writable(); rotate(clock())
        require(checkpoint == null || checkpoint!!.stage in setOf("complete", "cancelled")) { "请先继续或取消尚未完成的整理" }
        val period = period(periodId) ?: error("这份归档已不存在，请刷新后重试")
        val primary = period.pendingWords.filter { it.isNew && !it.reviewedNew }.sortedWith(wordOrder).take(480)
        val primaryKeys = primary.map { wordKey(it.word, it.language) }.toSet()
        val auxiliary = period.words.filter { it.count > 0 && wordKey(it.word, it.language) !in primaryKeys }.sortedWith(wordOrder).take(120)
        val words = if (primary.isEmpty()) period.pendingWords.sortedWith(wordOrder).take(MAX_CHECKPOINT_WORDS) else primary + auxiliary
        require(words.isNotEmpty()) { "这份周期还没有待整理的新词或词频变化" }
        val now = clock()
        Checkpoint(UUID.randomUUID().toString(), periodId, "analysis", words, startedAt = now, updatedAt = now).also {
            checkpoint = it; snoozedUntil = 0; dirty(); flush()
        }
    }
    /** Persist each completed stage before scheduling more work. Late results after clear,
     * cancellation, replacement or another completed run cannot revive a checkpoint. */
    fun saveCheckpoint(value: Checkpoint): Snapshot = shared.call {
        writable(); validateCheckpoint(value)
        val active = checkpoint ?: error("整理检查点已清除")
        require(active.runId == value.runId && active.periodId == value.periodId && active.stage !in setOf("complete", "cancelled")) { "整理任务已失效" }
        require(value.words == active.words && value.startedAt == active.startedAt) { "整理词语快照不可更换" }
        require(value.completedSceneIds.containsAll(active.completedSceneIds) && value.candidates.containsAll(active.candidates)) { "已完成的阶段结果不可丢失" }
        remember(value); checkpoint = value; dirty(); flush(); snapshot(clock())
    }
    fun finishReview(value: Checkpoint, acceptedWords: Collection<String> = emptyList()): Snapshot = shared.call {
        writable(); validateCheckpoint(value)
        val active = checkpoint ?: error("整理检查点已清除")
        if (active.runId == value.runId && active.periodId == value.periodId && active.stage == "complete") {
            require(value.words == active.words && value.scenes == active.scenes && value.completedSceneIds == active.completedSceneIds &&
                value.candidates.map { it.copy(accepted = false) } == active.candidates.map { it.copy(accepted = false) }) { "完成结果与原整理批次不一致" }
            return@call snapshot(clock())
        }
        require(active.runId == value.runId && active.periodId == value.periodId && active.stage !in setOf("complete", "cancelled")) { "整理任务已失效" }
        require(value.words == active.words && value.completedSceneIds.toSet() == value.scenes.map { it.id }.toSet()) { "整理仍有未完成的场景" }
        val accepted = acceptedWords.toSet()
        val completed = value.copy(stage = "complete", updatedAt = clock(), error = "", candidates = value.candidates.map { it.copy(accepted = it.accepted || it.word in accepted) })
        // The last inventory check can discard terms that became known while this run was
        // working. Do not leave its provisional rows in the global scene index.
        val retained = completed.candidates.map { VocabularyTerms.key(it.word) }.toSet()
        val discarded = active.candidates.filter { !it.accepted && VocabularyTerms.key(it.word) !in retained }.map { VocabularyTerms.key(it.word) }.toSet()
        expanded = expanded.filterNot { !it.accepted && VocabularyTerms.key(it.word) in discarded }.toMutableList()
        remember(completed)
        val counts = value.words.associateBy { wordKey(it.word, it.language) }
        val observing=if(value.scenes.isEmpty()&&!domainSupport(value.words).eligible)value.words.filter {it.isNew}.map {wordKey(it.word,it.language)}.toSet()
            else value.scenes.filter {!domainSupport(value.words,it.seedWords).eligible}.flatMap {it.seedWords}.map {VocabularyTerms.key(it)}.toSet()
        fun reviewed(period: Period): Period = if (period.id != value.periodId) period else period.copy(reviewedAt = clock(), words = period.words.map { word ->
            counts[wordKey(word.word, word.language)]?.let { old -> word.copy(reviewedCount = maxOf(word.reviewedCount, old.count), reviewedNew = word.reviewedNew || old.isNew&&wordKey(word.word,word.language) !in observing&&VocabularyTerms.key(word.word) !in observing) } ?: word
        })
        replaceCurrent(reviewed(materializedCurrent())); archives = archives.map(::reviewed).toMutableList(); checkpoint = completed
        reports = (listOf(completed) + reports.filterNot { it.runId == completed.runId }).take(MAX_REPORTS).toMutableList()
        dirty(); flush(); snapshot(clock())
    }
    fun markAccepted(words: Collection<String>): Snapshot = shared.call {
        writable(); val accepted = words.toSet()
        expanded = expanded.map { it.copy(accepted = it.accepted || it.word in accepted) }.toMutableList()
        checkpoint = checkpoint?.let { cp -> cp.copy(candidates = cp.candidates.map { it.copy(accepted = it.accepted || it.word in accepted) }) }
        reports = reports.map { cp -> cp.copy(candidates = cp.candidates.map { it.copy(accepted = it.accepted || it.word in accepted) }) }.toMutableList()
        dirty(); flush(); snapshot(clock())
    }
    /** Bounded detail projection for the standalone report, with real pagination per scene. */
    fun report(runId: String = "", sceneId: String = "", offset: Int = 0, limit: Int = 80): JSONObject = shared.call {
        require(offset >= 0 && limit in 1..200)
        val cp = if(runId.isBlank()) checkpoint else checkpoint?.takeIf {it.runId==runId} ?: reports.firstOrNull {it.runId==runId}
        if(cp==null)return@call JSONObject()
        val selected=cp.candidates.filter {sceneId.isBlank() || it.sceneId==sceneId}
        val start=offset.coerceAtMost(selected.size)
        cp.copy(candidates=selected.drop(start).take(limit)).toJson().put("offset",start).put("limit",limit)
            .put("domainSupport",JSONObject().apply {cp.scenes.forEach {scene->val support=domainSupport(cp.words,scene.seedWords);put(scene.id,JSONObject().put("words",support.words).put("uses",support.uses).put("eligible",support.eligible))}})
            .put("sceneId",sceneId).put("filteredCount",selected.size).put("hasMore",start+limit<selected.size)
            .put("totalCandidateCount",cp.candidates.size).put("acceptedCandidateCount",cp.candidates.count {it.accepted})
            .put("sceneCounts",JSONObject().apply {cp.scenes.forEach {put(it.id,cp.candidates.count {word->word.sceneId==it.id})}})
            .put("scenePreviews",JSONObject().apply {cp.scenes.forEach {scene->put(scene.id,JSONArray(cp.candidates.filter {it.sceneId==scene.id}.take(8).map {it.toJson()}))}})
    }
    fun sceneWords(sceneId: String, offset: Int = 0, limit: Int = 80): JSONObject = shared.call {
        require(offset>=0 && limit in 1..200)
        val scene=scenes.firstOrNull {it.id==sceneId}?:return@call JSONObject()
        val words=expanded.filter {it.sceneId==sceneId};val start=offset.coerceAtMost(words.size)
        JSONObject().put("scene",scene.toJson()).put("items",JSONArray(words.drop(start).take(limit).map {it.toJson()}))
            .put("offset",start).put("limit",limit).put("total",words.size).put("hasMore",start+limit<words.size)
    }
    /** Explicit deletion only. Frequency/new-word aggregates are never deleted here. */
    fun removeExpanded(words: Collection<String> = emptyList(), sceneId: String = ""): Snapshot = shared.call {
        writable();require(words.size<=MAX_CANDIDATES)
        val requested=words.map(VocabularyTerms::key).toSet()
        val removed=(expanded + checkpoint?.candidates.orEmpty() + reports.flatMap {it.candidates})
            .filter {it.sceneId==sceneId && sceneId.isNotBlank() || VocabularyTerms.key(it.word) in requested}
            .map {VocabularyTerms.key(it.word)}.toSet()
        require(dismissed.size+removed.count {it !in dismissed}<=MAX_EXPANDED_WORDS)
        fun update(cp:Checkpoint):Checkpoint {
            val removedScene=sceneId.isNotBlank()&&cp.scenes.any {it.id==sceneId}
            return cp.copy(
                stage=if(removedScene&&cp.stage !in setOf("complete","cancelled"))"cancelled"else cp.stage,
                scenes=cp.scenes.filterNot {sceneId.isNotBlank() && it.id==sceneId},
                completedSceneIds=cp.completedSceneIds.filterNot {sceneId.isNotBlank() && it==sceneId},
                candidates=cp.candidates.filterNot {VocabularyTerms.key(it.word) in removed})
        }
        expanded=expanded.filterNot {VocabularyTerms.key(it.word) in removed}.toMutableList()
        if(sceneId.isNotBlank())scenes=scenes.filterNot {it.id==sceneId}.toMutableList()
        checkpoint=checkpoint?.let(::update);reports=reports.map(::update).toMutableList()
        dismissed=(dismissed+removed).distinct().toMutableList();dirty();flush();snapshot(clock())
    }
    fun cancelReview(): Snapshot = shared.call {
        writable(); checkpoint = checkpoint?.let { it.copy(stage = "cancelled", updatedAt = clock(), error = "") }; dirty(); flush(); snapshot(clock())
    }
    fun clear(): Snapshot = shared.call {
        // Explicit clear is also the recovery path for an unreadable authenticated file.
        pendingWrite?.cancel(false); pendingWrite = null; backend.delete()
        reset(clock()); storageError = ""; loadFailed = false; changed = false; snapshot(clock())
    }
    fun exportBackup(): JSONObject = shared.call { writable(); rotate(clock()); document() }
    fun restoreBackup(value: JSONObject): Snapshot = shared.call {
        val parsed = pausedAfterReload(decode(value)) // A transferred job never resumes network automatically.
        backend.write(encode(parsed).toString())
        applyState(parsed); loadFailed = false; storageError = ""; changed = false
        snapshot(clock())
    }
    /** Coordinate an explicitly selected local backup group. New confirmed statistics queue
     * behind the transaction. action runs on this data queue and may nest other local stores;
     * it must not wait on UI/network work. A failure restores the prior authenticated payload
     * and memory before the queued real confirmations are applied. */
    fun <T> replaceForRestore(value: JSONObject, action: () -> T): T = shared.call {
        val parsed = pausedAfterReload(decode(value)); writable(); flush()
        val previous = Saved(periodDays, materializedCurrent(), archives.toList(), scenes.toList(), expanded.toList(), checkpoint, snoozedUntil, reports.toList(), dismissed.toList())
        val previousPayload = backend.read()
        pendingWrite?.cancel(false); pendingWrite = null
        try {
            backend.write(encode(parsed).toString()); applyState(parsed); changed = false; storageError = ""
            val result = action()
            flush(); result
        } catch (failure: Throwable) {
            pendingWrite?.cancel(false); pendingWrite = null
            try {
                if (previousPayload == null) backend.delete() else backend.write(previousPayload)
                applyState(previous); changed = false; storageError = ""; loadFailed = false
            } catch (rollback: Throwable) {
                failure.addSuppressed(rollback); applyState(previous); loadFailed = true
                storageError = "备份恢复失败且旧归档未能完整回写，请保留原备份并重新恢复。"
            }
            throw failure
        }
    }
    fun flush() = shared.call { flush() }

    internal interface Backend { fun read(): String?; fun write(text: String); fun delete() }
    private data class Saved(val days: Int, val current: Period, val archives: List<Period>, val scenes: List<Scene>,
        val expanded: List<Candidate>, val checkpoint: Checkpoint?, val snoozedUntil: Long,
        val reports: List<Checkpoint> = emptyList(), val dismissed: List<String> = emptyList())

    private class Shared(val backend: Backend, val clock: () -> Long) {
        @Volatile private var ownerThread: Thread? = null
        val executor = Executors.newSingleThreadScheduledExecutor { action -> Thread(action, "vocabulary-review-store").apply { isDaemon = true }.also { ownerThread = it } }
        var periodDays = 7
        var current = newPeriod(clock(), periodDays)
        val currentWords = linkedMapOf<String, WordCount>()
        var archives = mutableListOf<Period>()
        var scenes = mutableListOf<Scene>()
        var expanded = mutableListOf<Candidate>()
        var checkpoint: Checkpoint? = null
        var reports = mutableListOf<Checkpoint>()
        var dismissed = mutableListOf<String>()
        var snoozedUntil = 0L
        var storageError = ""
        var loadFailed = false
        var changed = false
        var pendingWrite: ScheduledFuture<*>? = null
        init {
            executor.execute {
                try { backend.read()?.let { require(it.length <= MAX_FILE_CHARS); applyState(pausedAfterReload(decode(JSONObject(it)))) } }
                catch (_: Exception) { loadFailed = true; storageError = "周归档无法读取；为保留原文件已停止写入，可从备份恢复或主动清空。" }
            }
        }
        fun <T> call(action: Shared.() -> T): T = if (Thread.currentThread() === ownerThread) action() else
            try { executor.submit<T> { action() }.get() } catch (failure: java.util.concurrent.ExecutionException) { throw failure.cause ?: failure }
        fun enqueue(action: Shared.() -> Unit) { executor.execute { if (!loadFailed) action() } }
        fun writable() { check(!loadFailed) { storageError } }
        fun reset(now: Long) { periodDays = 7; replaceCurrent(newPeriod(now, 7)); archives.clear(); scenes.clear(); expanded.clear(); reports.clear(); dismissed.clear(); checkpoint = null; snoozedUntil = 0 }
        fun materializedCurrent() = current.copy(words = currentWords.values.toList())
        fun replaceCurrent(value: Period) {
            current = value.copy(words = emptyList()); currentWords.clear()
            value.words.forEach { currentWords[wordKey(it.word, it.language)] = it }
        }
        fun applyState(value: Saved) {
            periodDays = value.days; replaceCurrent(value.current); archives = value.archives.toMutableList(); scenes = value.scenes.toMutableList()
            expanded = value.expanded.toMutableList(); checkpoint = value.checkpoint; snoozedUntil = value.snoozedUntil; reports = value.reports.toMutableList(); dismissed = value.dismissed.toMutableList()
        }
        fun dirty() {
            changed = true
            if (pendingWrite?.isDone != false) pendingWrite = executor.schedule({ pendingWrite = null; runCatching { flush() } }, 900, TimeUnit.MILLISECONDS)
        }
        fun flush() {
            if (!changed) return
            try { writable(); val payload=document().toString();require(payload.length<=MAX_FILE_CHARS);backend.write(payload); changed = false; storageError = "" }
            catch (failure: Exception) { storageError = "周归档暂未保存，请保留本页并重试。"; throw failure }
        }
        fun document() = encode(Saved(periodDays, materializedCurrent(), archives, scenes, expanded, checkpoint, snoozedUntil, reports.toList(), dismissed.toList()))
        fun period(id: String) = if (current.id == id) materializedCurrent() else archives.firstOrNull { it.id == id }
        fun rotate(now: Long) {
            if (loadFailed || now < current.endAt) return
            if (currentWords.isNotEmpty() || checkpoint?.periodId == current.id) {
                archives.add(0, materializedCurrent())
                if (archives.size > MAX_ARCHIVES) {
                    // Keep a paused job's source period even when the ordinary history ages out.
                    val protected = checkpoint?.takeIf { it.stage !in setOf("complete", "cancelled") }?.periodId
                    val remove = archives.indexOfLast { it.id != protected }
                    if (remove >= 0) {
                        val removed = archives.removeAt(remove)
                        if (checkpoint?.periodId == removed.id) checkpoint = null
                    }
                }
            }
            replaceCurrent(newPeriod(now, periodDays)); dirty()
        }
        fun add(word: String, language: String, source: String, count: Long, isNew: Boolean) {
            rotate(clock())
            val key = wordKey(word, language)
            val previous = currentWords[key]
            if (previous == null && currentWords.size >= MAX_TERMS_PER_PERIOD) {
                current = current.copy(overflowCount = (current.overflowCount + 1).coerceAtMost(MAX_COUNT)); dirty(); return
            }
            currentWords[key] = previous?.copy(count = (previous.count + count).coerceAtMost(MAX_COUNT), sources = (previous.sources + source).distinct(), isNew = previous.isNew || isNew)
                ?: WordCount(word, language, count, listOf(source), isNew)
            dirty()
        }
        fun remember(cp: Checkpoint) {
            val history = expanded.associateBy { wordKey(it.word, it.language) }.toMutableMap()
            cp.candidates.forEach { candidate ->
                val key = wordKey(candidate.word, candidate.language)
                history[key] = candidate.copy(accepted = candidate.accepted || history[key]?.accepted == true)
            }
            require(history.size <= MAX_EXPANDED_WORDS) { "历史拓词索引已满，请先导出或清理周归档" }
            val sceneIndex = scenes.associateBy { it.id }.toMutableMap()
            cp.scenes.forEach { scene ->
                val old = sceneIndex[scene.id]
                sceneIndex[scene.id] = scene.copy(seedWords = (scene.seedWords + old?.seedWords.orEmpty()).distinct().take(MAX_SCENE_SEEDS), updatedAt = cp.updatedAt)
            }
            require(sceneIndex.size <= MAX_SCENES) { "场景索引已满，请先导出或清理周归档" }
            expanded = history.values.toMutableList(); scenes = sceneIndex.values.sortedByDescending { it.updatedAt }.toMutableList()
        }
        fun snapshot(now: Long) = Snapshot(periodDays, materializedCurrent().let { it.copy(words = it.words.sortedWith(wordOrder)) }, archives.toList(), scenes.toList(), expanded.toList(), checkpoint,
            now >= snoozedUntil && archives.any { it.pendingWords.isNotEmpty() }, snoozedUntil, storageError, reports.toList(), dismissed.toList())
    }

    companion object {
        fun domainSupport(words:List<WordCount>,seeds:List<String>?=null):VocabularyDomainSupport.Support {
            val keys=seeds?.map(VocabularyTerms::key)?.toSet()
            return VocabularyDomainSupport.assess(words.filter {it.isNew&&(keys==null||VocabularyTerms.key(it.word) in keys)}.map {it.word to it.count})
        }
        const val DAY = 86_400_000L
        const val MAX_ARCHIVES = 16
        const val MAX_REPORTS = 16
        const val MAX_TERMS_PER_PERIOD = 4096
        const val MAX_CHECKPOINT_WORDS = 600
        const val MAX_SCENES = 128
        const val MAX_RUN_SCENES = 8
        const val MAX_SCENE_SEEDS = 80
        const val MAX_CANDIDATES = 2400
        const val MAX_EXPANDED_WORDS = 100_000
        private const val MAX_COUNT = 1_000_000_000L
        private const val MAX_FILE_CHARS = 32 * 1024 * 1024
        private val sharedStores = ConcurrentHashMap<String, Shared>()
        private val sourceNames = setOf("local", "manual", "import", "imported", "ai", "rime", "english", "custom", "association", "emoji", "phrase", "handwriting", "learned")
        private val stages = setOf("analysis", "expansion", "saving", "paused", "failed", "complete", "cancelled")
        private val wordOrder = compareByDescending<WordCount> { it.count }.thenBy { it.word }
        fun validateBackup(value: JSONObject) { decode(value) }
        private fun pausedAfterReload(value: Saved) = value.copy(checkpoint = value.checkpoint?.let { checkpoint ->
            if (checkpoint.stage in setOf("analysis", "expansion", "saving")) checkpoint.copy(stage = "paused", error = "") else checkpoint
        })
        private fun safeSource(value: String) = value.takeIf { it in sourceNames } ?: "local"
        fun languageOf(word: String) = if (word.codePoints().anyMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN }) "zh" else "en"
        fun wordKey(word: String, language: String) = language + ":" + Normalizer.normalize(word, Normalizer.Form.NFC).let { if (language == "en") it.lowercase(Locale.ROOT) else it }
        fun validWord(word: String, language: String): Boolean {
            if (language !in setOf("zh", "en") || word != word.trim() || word.isBlank() || word.codePointCount(0, word.length) !in 1..40 || TextSafety.looksSecret(word)) return false
            if (word.codePoints().anyMatch { Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt() || it in 0xD800..0xDFFF }) return false
            if (word.codePoints().anyMatch { !Character.isLetterOrDigit(it) && it !in " ·.'+#-".map(Char::code) }) return false
            if (word.split(' ').size > 6 || word.contains("  ")) return false
            return if (language == "zh") languageOf(word) == "zh" else Regex("[A-Za-z][A-Za-z0-9 .'+#-]*").matches(word)
        }
        private fun newPeriod(now: Long, days: Int) = Period(UUID.randomUUID().toString(), now.coerceAtLeast(0), now.coerceAtLeast(0) + days * DAY)
        private fun sharedFor(context: Context): Shared {
            val file = File(context.filesDir, "personal/vocabulary-review.bhe")
            return sharedStores.getOrPut(file.canonicalPath) {
                val encrypted = EncryptedTextFile(context, file, "vocabulary-review-v1")
                Shared(object : Backend {
                    override fun read(): String? {
                        require(!file.exists() || file.length() <= MAX_FILE_CHARS * 4L) { "周归档文件过大" }
                        return if (encrypted.exists()) encrypted.read() else null
                    }
                    override fun write(text: String) = encrypted.write(text)
                    override fun delete() = encrypted.delete()
                }, System::currentTimeMillis)
            }
        }
        private fun encode(value: Saved) = JSONObject().put("version", 2).put("periodDays", value.days).put("current", value.current.toJson())
            .put("archives", JSONArray(value.archives.map { it.toJson() })).put("scenes", JSONArray(value.scenes.map { it.toJson() }))
            .put("expanded", JSONArray(value.expanded.map { it.toJson() })).put("checkpoint", value.checkpoint?.toJson() ?: JSONObject.NULL)
            .put("snoozedUntil", value.snoozedUntil).put("reports", JSONArray(value.reports.map { it.toJson() })).put("dismissed", JSONArray(value.dismissed))
        private fun <T> list(json: JSONObject, key: String, max: Int, parse: (JSONObject) -> T): List<T> {
            val array = json.getJSONArray(key); require(array.length() <= max) { "$key 超过容量" }
            return (0 until array.length()).map { parse(array.getJSONObject(it)) }
        }
        private fun strings(json: JSONObject, key: String, max: Int): List<String> {
            val array = json.getJSONArray(key); require(array.length() <= max)
            return (0 until array.length()).map { require(array.get(it) is String); array.getString(it) }.also { require(it.distinct().size == it.size) }
        }
        private fun keys(json: JSONObject, vararg names: String) {
            require(json.keys().asSequence().toSet() == names.toSet()) { "整理备份包含未知字段或缺少必要字段" }
        }
        private fun string(json: JSONObject, key: String): String {
            val value = json.get(key); require(value is String) { "$key 必须是字符串" }; return value
        }
        private fun count(json: JSONObject, key: String, max: Long = Long.MAX_VALUE): Long {
            val value = json.get(key); require(value is Long || value is Int || value is Short || value is Byte) { "$key 必须是整数" }
            value as Number
            return value.toLong().also { require(it in 0..max) }
        }
        private fun id(value: String) = value.also { require(Regex("[A-Za-z0-9_-]{1,80}").matches(it)) }
        private fun text(value: String, max: Int) = value.also { require(it.isNotBlank() && it.codePointCount(0, it.length) <= max && it.none(Char::isISOControl) && !TextSafety.looksSecret(it)) }
        private fun word(json: JSONObject): WordCount {
            keys(json, "word", "language", "count", "sources", "isNew", "reviewedCount", "reviewedNew")
            val word = string(json, "word"); val language = string(json, "language"); require(validWord(word, language))
            val count = count(json, "count", MAX_COUNT); val reviewed = count(json, "reviewedCount", count)
            val sources = strings(json, "sources", sourceNames.size); require(sources.all { it in sourceNames })
            require(json.get("isNew") is Boolean && json.get("reviewedNew") is Boolean)
            return WordCount(word, language, count, sources, json.getBoolean("isNew"), reviewed, json.getBoolean("reviewedNew"))
        }
        private fun scene(json: JSONObject): Scene {
            keys(json, "id", "title", "description", "seedWords", "updatedAt")
            return Scene(id(string(json, "id")), text(string(json, "title"), 40), text(string(json, "description"), 240),
                strings(json, "seedWords", MAX_SCENE_SEEDS).also { require(it.isNotEmpty() && it.all { word -> validWord(word, languageOf(word)) }) }, count(json, "updatedAt"))
        }
        private fun candidate(json: JSONObject): Candidate {
            keys(json, "word", "language", "sceneId", "accepted")
            val word = string(json, "word"); val language = string(json, "language"); require(validWord(word, language)); require(json.get("accepted") is Boolean)
            return Candidate(word, language, id(string(json, "sceneId")), json.getBoolean("accepted"))
        }
        private fun period(json: JSONObject): Period {
            keys(json, "id", "startAt", "endAt", "words", "reviewedAt", "overflowCount")
            val start = count(json, "startAt"); val end = count(json, "endAt"); require(end > start && end - start <= 7 * DAY)
            val words = list(json, "words", MAX_TERMS_PER_PERIOD, ::word); require(words.distinctBy { wordKey(it.word, it.language) }.size == words.size)
            return Period(id(string(json, "id")), start, end, words, count(json, "reviewedAt"), count(json, "overflowCount", MAX_COUNT))
        }
        private fun checkpoint(json: JSONObject): Checkpoint {
            val extras = setOf("parallelism", "retryAttempt", "retryAt", "duplicateCount", "rateLimitCount", "rejectedCount")
            require(json.keys().asSequence().toSet() - extras == setOf("runId", "periodId", "stage", "words", "scenes", "completedSceneIds", "candidates", "startedAt", "updatedAt", "thinking", "error"))
            return Checkpoint(id(string(json, "runId")), id(string(json, "periodId")), string(json, "stage"),
                list(json, "words", MAX_CHECKPOINT_WORDS, ::word), list(json, "scenes", MAX_RUN_SCENES, ::scene), strings(json, "completedSceneIds", MAX_RUN_SCENES),
                list(json, "candidates", MAX_CANDIDATES, ::candidate), count(json, "startedAt"), count(json, "updatedAt"), string(json, "thinking"), string(json, "error"),
                if(json.has("parallelism"))count(json,"parallelism",10).toInt() else 10,
                if(json.has("retryAttempt"))count(json,"retryAttempt",10000).toInt() else 0,
                if(json.has("retryAt"))count(json,"retryAt") else 0,
                if(json.has("duplicateCount"))count(json,"duplicateCount",MAX_COUNT).toInt() else 0,
                if(json.has("rateLimitCount"))count(json,"rateLimitCount",10000).toInt() else 0,
                if(json.has("rejectedCount"))count(json,"rejectedCount",MAX_COUNT).toInt() else 0).also(::validateCheckpoint)
        }
        private fun validateCheckpoint(value: Checkpoint) {
            require(value.parallelism in 1..10 && value.retryAttempt in 0..10000 && value.retryAt >= 0 && value.duplicateCount >= 0 && value.rateLimitCount in 0..10000 && value.rejectedCount>=0)
            id(value.runId); id(value.periodId); require(value.stage in stages && value.startedAt >= 0 && value.updatedAt >= value.startedAt)
            require(value.thinking in setOf("default", "disabled", "enabled", "minimal", "low", "medium", "high", "xhigh", "max"))
            require(value.error.length <= 300 && value.error.none(Char::isISOControl) && !TextSafety.looksSecret(value.error))
            require(value.words.size in 1..MAX_CHECKPOINT_WORDS); value.words.forEach { word(it.toJson()) }
            require(value.words.distinctBy { wordKey(it.word, it.language) }.size == value.words.size)
            require(value.scenes.size <= MAX_RUN_SCENES && value.scenes.distinctBy { it.id }.size == value.scenes.size)
            value.scenes.forEach { scene -> scene(scene.toJson()); require(scene.seedWords.all { seed -> value.words.any { it.word == seed } }) }
            val ids = value.scenes.map { it.id }.toSet(); require(value.completedSceneIds.distinct().size == value.completedSceneIds.size && value.completedSceneIds.all { it in ids })
            require(value.candidates.size <= MAX_CANDIDATES && value.candidates.all { validWord(it.word, it.language) && it.sceneId in value.completedSceneIds })
            require(value.candidates.distinctBy { wordKey(it.word, it.language) }.size == value.candidates.size)
        }
        private fun decode(json: JSONObject): Saved {
            val version=count(json,"version",2);require(version in 1L..2L)
            val base=setOf("version","periodDays","current","archives","scenes","expanded","checkpoint","snoozedUntil")
            require(json.keys().asSequence().toSet()==base+if(version==2L)setOf("reports","dismissed")else emptySet())
             val days = count(json, "periodDays", 7).toInt(); require(days in setOf(3, 7))
            val current = period(json.getJSONObject("current")); val archives = list(json, "archives", MAX_ARCHIVES, ::period)
            require((archives.map { it.id } + current.id).distinct().size == archives.size + 1)
            val scenes = list(json, "scenes", MAX_SCENES, ::scene); require(scenes.distinctBy { it.id }.size == scenes.size)
            val expanded = list(json, "expanded", MAX_EXPANDED_WORDS, ::candidate); require(expanded.distinctBy { wordKey(it.word, it.language) }.size == expanded.size)
            require(expanded.all { candidate -> scenes.any { it.id == candidate.sceneId } })
            val checkpoint = if (json.isNull("checkpoint")) null else checkpoint(json.getJSONObject("checkpoint"))
            require(checkpoint == null || checkpoint.periodId == current.id || archives.any { it.id == checkpoint.periodId })
            val reports=if(version==2L)list(json,"reports",MAX_REPORTS,::checkpoint)else emptyList()
            require(reports.map {it.runId}.distinct().size==reports.size && reports.all {it.stage in setOf("complete","cancelled")})
            val dismissed=if(version==2L)strings(json,"dismissed",MAX_EXPANDED_WORDS)else emptyList()
            require(dismissed.all {it.length in 1..160 && it.none(Char::isISOControl) && !TextSafety.looksSecret(it)})
            return Saved(days, current, archives, scenes, expanded, checkpoint, count(json, "snoozedUntil"),reports,dismissed)
        }
    }
}

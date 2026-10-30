package me.djyx.modularime.settings

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.handwriting.InkProvider
import me.djyx.modularime.resources.*
import me.djyx.modularime.speech.SpeechModel
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Process-owned state; transfer lifetime belongs to ResourceDownloadService, never an Activity. */
object ResourcePreparation {
    var phase = "idle"; private set
    @Volatile var rime = false; private set
    @Volatile var grammar = false; private set
    @Volatile var speech = false; private set
    var error = ""; private set
    var running = false; private set
    var consented = false; private set
    private var failedStage = ""
    val languages = setOf("zh-Hans", "en-US")
    private val ink = InkProvider()
    private val inkReady = languages.associateWith { false }.toMutableMap()
    private val inkDownloading = mutableSetOf<String>()
    private val inkErrors = mutableMapOf<String, String>()
    private val inkGeneration = languages.associateWith { 0L }.toMutableMap()
    private val tasks = linkedMapOf<String, Pair<DownloadSpec, TransferProgress>>()
    private val listeners = mutableSetOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "ime-resource-packs") }
    private val downloader = VerifiedDownloader(clientProvider = { base ->
        ResourceNetworkPolicy.client(checkNotNull(app), base)
    })
    private var cancellation = AtomicBoolean(false)
    @Volatile private var activeTransferCancellation: AtomicBoolean? = null
    private val networkSignal = Object()
    private var app: Context? = null
    private var catalog: ResourceCatalog? = null
    private var checking = false
    private var preparedDictionaryRevision = ""
    private var current = ""
    private var lastProgressAt = 0L
    private var waitingInk = false
    private var queueFailures = emptyList<Pair<String, String>>()
    private fun preferences(context: Context) = context.getSharedPreferences("resource-preparation", Context.MODE_PRIVATE)

    fun listen(fn: () -> Unit) { listeners.add(fn) }
    fun remove(fn: () -> Unit) { listeners.remove(fn) }
    fun json(): JSONObject {
        val total = tasks.values.sumOf { it.first.bytes }
        val downloaded = tasks.values.sumOf { it.second.downloaded.coerceIn(0, it.first.bytes) }
        val active = tasks[current]?.second
        val entries = JSONArray()
        tasks.values.forEach { (spec, progress) ->
            entries.put(JSONObject().put("id", spec.id).put("group", spec.group).put("title", spec.title)
                .put("state", progress.state).put("bytesDownloaded", progress.downloaded).put("bytesTotal", spec.bytes)
                .put("percent", ((progress.downloaded * 100) / spec.bytes).toInt().coerceIn(0, 100))
                .put("source", progress.source).put("error", progress.error).put("ready", progress.state == "ready")
                .put("indeterminate", false))
        }
        languages.forEach { language ->
            entries.put(JSONObject().put("id", "ink-$language").put("group", "ink").put("title", "手写 $language")
                .put("state", if (inkReady[language] == true) "ready" else if (language in inkDownloading) {
                    if (app?.let { ResourceNetworkPolicy.allowed(it) } == false) "waiting_wifi" else "downloading"
                } else if (language in inkErrors) "error" else "pending")
                .put("bytesDownloaded", 0).put("bytesTotal", -1).put("percent", -1).put("ready", inkReady[language] == true)
                .put("indeterminate", true).put("source", "Google ML Kit 官方模型服务 · 无兼容镜像")
                .put("error", inkErrors[language].orEmpty()))
        }
        return JSONObject().put("phase", phase).put("rime", rime).put("grammar", grammar).put("speech", speech)
            .put("error", error).put("failedStage", failedStage).put("running", running).put("consented", consented)
            .put("canFinish", allReady(languages)).put("allReady", allReady(languages)).put("current", current).put("bytesDownloaded", downloaded).put("bytesTotal", total)
            .put("percent", if (allReady(languages)) 100 else if (total > 0) ((downloaded * 100) / total).toInt().coerceAtMost(99) else -1)
            .put("indeterminate", phase == "ink" && !allReady(languages))
            .put("source", if (phase == "waiting_wifi") "等待 Wi-Fi，已保留下载断点" else if (phase == "ink") "Google ML Kit 官方模型服务 · 无兼容镜像" else active?.source.orEmpty())
            .put("wifiOnly", app?.let { ResourceNetworkPolicy.wifiOnly(it) } ?: true)
            .put("tasks", entries)
            .put("pauseNotice", if (inkDownloading.isNotEmpty()) "暂停保留词库/语音断点；Google SDK 已开始的手写下载由系统管理，无法强制取消。" else "暂停保留已下载字节，继续时校验断点。")
    }
    fun inkJson(): JSONObject = JSONObject(inkReady.toMap())
    fun downloadsJson(): JSONArray = JSONArray(inkDownloading.toList())
    fun inkErrorsJson(): JSONObject = JSONObject(inkErrors.toMap())
    /** Setup prepares the complete supported bundle; existing basic typing remains available. */
    fun allReady(@Suppress("UNUSED_PARAMETER") requiredInk: Collection<String>): Boolean =
        rime && grammar && speech && languages.all { inkReady[it] == true }
    private fun changed() { listeners.toList().forEach { it() } }
    private fun post(action: () -> Unit) { main.post(action) }
    private fun initialize(context: Context): ResourceCatalog {
        app = context.applicationContext
        consented = preferences(context).getBoolean("consent-v1", false)
        return catalog ?: ResourceCatalog(context).also { value ->
            catalog = value
            value.specs.forEach { tasks[it.id] = it to TransferProgress("pending", 0, it.bytes) }
        }
    }

    /** Opening/resuming settings only verifies local bytes. It never grants download consent. */
    fun refresh(context: Context) {
        val resources = initialize(context)
        if (running || checking) return
        checking = true; phase = "checking"; changed()
        worker.execute {
            val outcome = runCatching { checkLocal(context.applicationContext, resources) }
            post {
                checking = false
                if (!running) phase = if (outcome.isFailure) "error" else if (allReady(languages)) "ready" else if (preferences(context).getBoolean("paused", false)) "paused" else "idle"
                if (outcome.isFailure) { error = "本地资源校验未完成，请检查空间后重试。"; failedStage = "local" }
                changed()
            }
        }
        checkInk()
    }

    private fun checkLocal(context: Context, resources: ResourceCatalog) {
        val installed = resources.specs.associateWith { resources.installed(it) != null }
        installed.forEach { (spec, ready) ->
            val bytes = if (ready) spec.bytes else File(resources.destination(spec).path + ".part").length().coerceAtMost(spec.bytes)
            publish(spec, TransferProgress(if (ready) "ready" else "pending", bytes, spec.bytes, if (ready) "复用已校验的本地资源" else ""), force = true)
        }
        if (installed.filterKeys { it.group == "dictionary" }.values.all { it }) prepareDictionary(context)
        else post { rime = false; grammar = false; changed() }
        if (installed.filterKeys { it.group == "speech" }.values.all { it }) prepareSpeech(context)
        else post { speech = false; changed() }
    }

    private fun prepareDictionary(context: Context) {
        // Validate installed files off the UI/decoding queues; do not create four probe
        // sessions every time settings resumes with the identical verified resource set.
        RimeResources.install(context)
        val revision = RimeResources.installedRevision
        if (revision.isNotEmpty() && revision == preparedDictionaryRevision && rime) {
            post { grammar = RimeResources.grammarReady; changed() }
            return
        }
        val latch = CountDownLatch(1)
        var result: Result<Unit>? = null
        val engine = RimeEngine(context)
        engine.prepare { outcome -> result = outcome; engine.close(); latch.countDown() }
        check(latch.await(180, TimeUnit.SECONDS)) { "词库初始化超时，请重试" }
        checkNotNull(result).getOrThrow()
        preparedDictionaryRevision = revision
        post { rime = true; grammar = RimeResources.grammarReady; changed() }
    }
    private fun prepareSpeech(context: Context) {
        SpeechModel.worker.submit { SpeechModel.prepare(context) }.get()
        post { speech = SpeechModel.ready; changed() }
    }
    private fun publish(spec: DownloadSpec, progress: TransferProgress, force: Boolean = false) {
        val now = System.nanoTime()
        if (!force && progress.state == "downloading" && now - lastProgressAt < 200_000_000) return
        lastProgressAt = now
        post { tasks[spec.id] = spec to progress; current = spec.id; changed() }
    }

    /** Call only from an explicit user download/retry/continue action. Separate from AI consent. */
    fun start(context: Context) {
        initialize(context)
        AppPrefs(context).raw.edit().putBoolean("downloadWifi", false)
            .putString("settingsRequiredInk", languages.joinToString(",")).apply()
        if (running) return
        preferences(context).edit().putBoolean("consent-v1", true).putBoolean("paused", false).commit()
        consented = true; error = ""; failedStage = ""
        context.startForegroundService(Intent(context, ResourceDownloadService::class.java))
        changed()
    }
    fun pause(context: Context) {
        preferences(context).edit().putBoolean("paused", true).commit()
        cancellation.set(true); activeTransferCancellation?.set(true); downloader.cancel()
        synchronized(networkSignal) { networkSignal.notifyAll() }
        waitingInk = false
        if (phase == "ink") running = false
        phase = "paused"; changed()
    }
    internal fun networkChanged(rebind: Boolean = false) {
        val context = app ?: return
        if (!running) return
        if (rebind || !ResourceNetworkPolicy.allowed(context)) {
            activeTransferCancellation?.set(true); downloader.cancel()
        }
        synchronized(networkSignal) { networkSignal.notifyAll() }
        changed()
    }

    /** Service entry point; a system recreation cannot manufacture consent or unpause a task. */
    internal fun runDownloads(context: Context) {
        val resources = initialize(context)
        if (running || !consented || preferences(context).getBoolean("paused", false)) return
        running = true; cancellation = AtomicBoolean(false)
        val cancelled = cancellation
        phase = "dictionary"; error = ""; failedStage = ""; changed()
        worker.execute {
            val failures = mutableListOf<Pair<String, String>>()
            fun stopped() { if (cancelled.get()) throw DownloadPaused() }
            fun awaitNetwork(group: String, spec: DownloadSpec) {
                var waiting = false
                while (!ResourceNetworkPolicy.allowed(context)) {
                    stopped()
                    if (!waiting) {
                        waiting = true
                        val bytes = File(resources.destination(spec).path + ".part").length().coerceAtMost(spec.bytes)
                        publish(spec, TransferProgress("waiting_wifi", bytes, spec.bytes, "等待 Wi-Fi，已保留下载断点"), true)
                        post { phase = "waiting_wifi"; changed() }
                    }
                    synchronized(networkSignal) { networkSignal.wait(1000) }
                }
                stopped()
                if (waiting) post { phase = group; changed() }
            }
            fun group(name: String) {
                stopped(); post { phase = name; changed() }
                resources.specs.filter { it.group == name }.forEach { spec ->
                    stopped()
                    if (resources.installed(spec) == null) {
                        while (true) {
                            awaitNetwork(name, spec)
                            val transferCancelled = AtomicBoolean(cancelled.get())
                            activeTransferCancellation = transferCancelled
                            stopped()
                            if (!ResourceNetworkPolicy.allowed(context)) { activeTransferCancellation = null; continue }
                            try {
                                downloader.fetch(spec, resources.destination(spec), transferCancelled) { publish(spec, it, it.state != "downloading") }
                                stopped(); break
                            } catch (_: DownloadPaused) {
                                stopped() // User pause exits; a network change waits/rebinds and resumes.
                            } catch (failure: Exception) {
                                stopped()
                                if (!ResourceNetworkPolicy.allowed(context)) continue
                                val message = failure.message ?: "资源下载失败，请联网后重试"
                                failures.add(name to message)
                                publish(spec, TransferProgress("error", File(resources.destination(spec).path + ".part").length(), spec.bytes, error = message), true)
                                if (name == "dictionary") throw failure
                                break
                            } finally { activeTransferCancellation = null }
                        }
                    } else publish(spec, TransferProgress("ready", spec.bytes, spec.bytes, "复用已校验的本地资源"), true)
                }
            }
            try {
                group("dictionary"); stopped(); prepareDictionary(context)
                group("grammar"); stopped()
                if (resources.specs.filter { it.group == "grammar" }.all { resources.installed(it) != null }) {
                    RimeResources.install(context)
                    post { grammar = true; changed() }
                }
                group("speech"); stopped()
                if (resources.specs.filter { it.group == "speech" }.all { resources.installed(it) != null }) {
                    try { prepareSpeech(context) } catch (_: Exception) { failures.add("speech" to "模型已校验，但离线语音初始化失败，请重试。") }
                }
                stopped()
                post {
                    if (!cancelled.get()) {
                        phase = "ink"; changed()
                        waitingInk = true; queueFailures = failures.toList()
                        languages.forEach { downloadInk(it) }
                        finishInkQueue()
                    } else { running = false; phase = "paused"; changed() }
                }
            } catch (_: DownloadPaused) { post { running = false; phase = "paused"; changed() } }
            catch (failure: Exception) {
                post { running = false; phase = "error"; failedStage = failures.firstOrNull()?.first ?: "dictionary"; error = failure.message ?: "资源准备失败，请检查网络与空间后重试。"; changed() }
            }
        }
    }

    fun checkInk() {
        languages.forEach { language ->
            val ticket = inkGeneration.getValue(language)
            ink.ready(language) { ready ->
                if (ticket == inkGeneration[language] && language !in inkDownloading) {
                    inkReady[language] = ready
                    if (ready) inkErrors.remove(language)
                    if (!running && !checking && allReady(languages)) phase = "ready"
                    changed()
                }
            }
        }
    }
    private fun finishInkQueue() {
        if (!waitingInk || inkDownloading.isNotEmpty()) return
        waitingInk = false; running = false
        val failures = queueFailures + inkErrors.values.map { "ink" to it }
        phase = if (failures.isEmpty()) "ready" else "error"
        error = failures.joinToString("；") { it.second }; failedStage = failures.firstOrNull()?.first.orEmpty()
        changed()
    }
    /** ML Kit owns its network and verification. It exposes completion, not byte progress/mirrors. */
    fun downloadInk(language: String) {
        require(language in languages)
        val context = app ?: return
        if (!consented) { inkErrors[language] = "请先同意资源下载。手写模型由 Google 官方服务提供。"; changed(); return }
        if (inkReady[language] == true || !inkDownloading.add(language)) return
        inkGeneration[language] = inkGeneration.getValue(language) + 1
        inkErrors.remove(language); changed()
        fun finish(ok: Boolean) {
            inkGeneration[language] = inkGeneration.getValue(language) + 1
            inkDownloading.remove(language); inkReady[language] = ok
            if (ok) inkErrors.remove(language)
            else inkErrors[language] = "Google 官方手写模型未下载完成。暂无可验证的兼容国内镜像；请检查网络、可用空间与 Google 模型服务后重试。"
            changed()
            finishInkQueue()
        }
        if (preferences(context).getBoolean("paused", false)) { inkDownloading.remove(language); changed(); return }
        runCatching { ink.download(language, ResourceNetworkPolicy.wifiOnly(context), ::finish) }.onFailure { finish(false) }
    }
}

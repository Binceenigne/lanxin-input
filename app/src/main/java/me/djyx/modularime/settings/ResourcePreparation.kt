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
    val languages = ResourceReadiness.REQUIRED_INK
    private val ink = InkProvider()
    private val inkReady = languages.associateWith { false }.toMutableMap()
    private val inkDownloading = mutableSetOf<String>()
    private val inkErrors = mutableMapOf<String, String>()
    private val inkGeneration = languages.associateWith { 0L }.toMutableMap()
    private val inkChecking = mutableSetOf<String>()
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
    private var localChecked = false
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
        val readiness = readiness(downloaded,total)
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
            .put("canFinish", readiness.allRequired).put("allReady", readiness.allRequired).put("current", current).put("bytesDownloaded", downloaded).put("bytesTotal", total)
            .put("percent", readiness.percent).put("downloadPercent",readiness.downloadPercent)
            .put("checking", readiness.checking).put("progressStage",readiness.progressStage)
            .put("indeterminate", readiness.indeterminate)
            .put("source", if(readiness.checking)"正在检查本机资源" else if (phase == "waiting_wifi") "等待 Wi-Fi，已保留下载断点" else if (phase == "ink") "Google ML Kit 官方模型服务 · 无兼容镜像" else active?.source.orEmpty())
            .put("wifiOnly", app?.let { ResourceNetworkPolicy.wifiOnly(it) } ?: true)
            .put("tasks", entries)
            .put("pauseNotice", if (inkDownloading.isNotEmpty()) "暂停保留词库/语音断点；Google SDK 已开始的手写下载由系统管理，无法强制取消。" else "暂停保留已下载字节，继续时校验断点。")
    }
    fun inkJson(): JSONObject = JSONObject(inkReady.toMap())
    fun downloadsJson(): JSONArray = JSONArray(inkDownloading.toList())
    fun inkErrorsJson(): JSONObject = JSONObject(inkErrors.toMap())
    /** Setup prepares the complete supported bundle; existing basic typing remains available. */
    fun allReady(@Suppress("UNUSED_PARAMETER") requiredInk: Collection<String>): Boolean =
        readiness().allRequired
    private fun readiness(downloaded:Long=0,total:Long=0)=ResourceReadiness(localChecked,checking||inkChecking.isNotEmpty(),running,rime,grammar,speech,inkReady.toMap(),downloaded,total)
    private fun settleIdleState(){
        if(running)return
        phase=when {
            checking||inkChecking.isNotEmpty()->"checking"
            allReady(languages)->"ready"
            error.isNotEmpty()->"error"
            app?.let {preferences(it).getBoolean("paused",false)}==true->"paused"
            else->"idle"
        }
        if(phase=="ready"){error="";failedStage=""}
    }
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
                outcome.onSuccess { state->
                    state.progress.forEach {(spec,progress)->tasks[spec.id]=spec to progress}
                    rime=state.rime;grammar=state.grammar;speech=state.speech;localChecked=true
                    if(state.error.isNotEmpty()){error=state.error;failedStage="local"}
                    else if(failedStage=="local"){error="";failedStage=""}
                }.onFailure {
                    rime=false;grammar=false;speech=false;localChecked=false
                    tasks.replaceAll {_,item->item.first to TransferProgress("pending",0,item.first.bytes)}
                    error = "本地资源校验未完成，请检查空间后重试。"; failedStage = "local"
                }
                settleIdleState()
                changed()
            }
        }
        checkInk()
    }

    private data class LocalCheck(val progress:Map<DownloadSpec,TransferProgress>,val rime:Boolean,val grammar:Boolean,val speech:Boolean,val error:String)
    private fun checkLocal(context: Context, resources: ResourceCatalog):LocalCheck {
        val installed = resources.specs.associateWith { resources.installed(it) != null }
        val progress=installed.mapValues { (spec, ready) ->
            val bytes = if (ready) spec.bytes else File(resources.destination(spec).path + ".part").length().coerceAtMost(spec.bytes)
            TransferProgress(if (ready) "ready" else "pending", bytes, spec.bytes, if (ready) "复用已校验的本地资源" else "")
        }
        val dictionary=if(installed.filterKeys {it.group=="dictionary"}.values.all {it})runCatching {prepareDictionary(context)}else null
        val voice=if(installed.filterKeys {it.group=="speech"}.values.all {it})runCatching {prepareSpeech(context)}else null
        val failures=listOfNotNull(dictionary?.exceptionOrNull()?.let {"中文词库已校验但初始化失败，请重试。"},voice?.exceptionOrNull()?.let {"离线语音已校验但初始化失败，请重试。"})
        return LocalCheck(progress,dictionary?.isSuccess==true,dictionary?.getOrDefault(false)==true,voice?.getOrDefault(false)==true,failures.joinToString("；"))
    }

    private fun prepareDictionary(context: Context):Boolean {
        // Validate installed files off the UI/decoding queues; do not create four probe
        // sessions every time settings resumes with the identical verified resource set.
        RimeResources.install(context)
        val revision = RimeResources.installedRevision
        if (revision.isNotEmpty() && revision == preparedDictionaryRevision && rime) {
            return RimeResources.grammarReady
        }
        val latch = CountDownLatch(1)
        var result: Result<Unit>? = null
        val engine = RimeEngine(context)
        engine.prepare { outcome -> result = outcome; engine.close(); latch.countDown() }
        check(latch.await(180, TimeUnit.SECONDS)) { "词库初始化超时，请重试" }
        checkNotNull(result).getOrThrow()
        preparedDictionaryRevision = revision
        return RimeResources.grammarReady
    }
    private fun prepareSpeech(context: Context):Boolean = SpeechModel.worker.submit<Boolean> {
        // A settings/local-file check must not rebuild an already resident English model
        // back to auto while the IME is using it. The complete files were checked above.
        if(!SpeechModel.ready)SpeechModel.prepare(context)
        SpeechModel.ready
    }.get()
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
        localChecked=false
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
                group("dictionary"); stopped()
                val dictionaryGrammar=prepareDictionary(context)
                post {rime=true;grammar=dictionaryGrammar;changed()}
                group("grammar"); stopped()
                val grammarInstalled=resources.specs.filter { it.group == "grammar" }.all { resources.installed(it) != null }
                if (grammarInstalled) {
                    RimeResources.install(context)
                }
                val grammarPrepared=grammarInstalled&&RimeResources.grammarReady
                post {grammar=grammarPrepared;changed()}
                group("speech"); stopped()
                if (resources.specs.filter { it.group == "speech" }.all { resources.installed(it) != null }) {
                    try {val prepared=prepareSpeech(context);post {speech=prepared;changed()}} catch (_: Exception) { failures.add("speech" to "模型已校验，但离线语音初始化失败，请重试。");post {speech=false;changed()} }
                }else post {speech=false;changed()}
                stopped()
                post {
                    if (!cancelled.get()) {
                        localChecked=true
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
        val pending=languages.filter {it !in inkDownloading&&inkChecking.add(it)}
        if(pending.isEmpty())return
        settleIdleState();changed()
        pending.forEach { language ->
            val ticket = inkGeneration.getValue(language)+1
            inkGeneration[language]=ticket
            fun finish(ready:Boolean) {
                if (ticket == inkGeneration[language] && language !in inkDownloading) {
                    inkChecking.remove(language)
                    inkReady[language] = ready
                    if (ready) inkErrors.remove(language)
                    settleIdleState()
                    changed()
                }
            }
            runCatching {ink.ready(language,::finish)}.onFailure {finish(false)}
        }
    }
    private fun finishInkQueue() {
        if (!waitingInk || inkDownloading.isNotEmpty()) return
        waitingInk = false; running = false
        val failures = queueFailures + inkErrors.values.map { "ink" to it }
        error = failures.joinToString("；") { it.second }; failedStage = failures.firstOrNull()?.first.orEmpty()
        settleIdleState()
        changed()
    }
    /** ML Kit owns its network and verification. It exposes completion, not byte progress/mirrors. */
    fun downloadInk(language: String) {
        require(language in languages)
        val context = app ?: return
        if (!consented) { inkErrors[language] = "请先同意资源下载。手写模型由 Google 官方服务提供。"; changed(); return }
        if (inkReady[language] == true && language !in inkChecking || !inkDownloading.add(language)) return
        inkChecking.remove(language)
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

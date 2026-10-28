package me.djyx.modularime.settings

import android.content.Context
import android.os.Handler
import android.os.Looper
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.handwriting.InkProvider
import me.djyx.modularime.speech.SpeechModel
import org.json.JSONArray
import org.json.JSONObject

/** Process-owned preparation survives Activity recreation. All observable state lives on main. */
object ResourcePreparation {
    var phase = "idle"; private set
    var rime = false; private set
    var speech = false; private set
    var error = ""; private set
    private var failedStage = ""
    val languages = setOf("zh-Hans", "en-US")
    private val ink = InkProvider()
    private val inkReady = languages.associateWith { false }.toMutableMap()
    private val inkDownloading = mutableSetOf<String>()
    private val inkErrors = mutableMapOf<String, String>()
    private val inkGeneration = languages.associateWith { 0L }.toMutableMap()
    private val listeners = mutableSetOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun listen(fn: () -> Unit) { listeners.add(fn) }
    fun remove(fn: () -> Unit) { listeners.remove(fn) }
    fun json(): JSONObject = JSONObject().put("phase", phase).put("rime", rime)
        .put("speech", speech).put("error", error).put("failedStage", failedStage)
    fun inkJson(): JSONObject = JSONObject(inkReady.toMap())
    fun downloadsJson(): JSONArray = JSONArray(inkDownloading.toList())
    fun inkErrorsJson(): JSONObject = JSONObject(inkErrors.toMap())
    fun allReady(requiredInk: Collection<String>): Boolean = phase == "ready" && rime && speech &&
        requiredInk.all { it in languages && inkReady[it] == true }
    private fun changed() { listeners.toList().forEach { it() } }

    fun checkInk() {
        languages.forEach { language ->
            val ticket = inkGeneration.getValue(language)
            ink.ready(language) { ready ->
                if (ticket == inkGeneration[language] && language !in inkDownloading) {
                    inkReady[language] = ready
                    if (ready) inkErrors.remove(language)
                    changed()
                }
            }
        }
    }

    /** Called only after a user chooses a language/download; this is the sole network preparation. */
    fun downloadInk(language: String) {
        require(language in languages)
        if (inkReady[language] == true || !inkDownloading.add(language)) return
        inkGeneration[language] = inkGeneration.getValue(language) + 1
        inkErrors.remove(language)
        changed()
        fun finish(ok: Boolean) {
            inkGeneration[language] = inkGeneration.getValue(language) + 1
            inkDownloading.remove(language)
            inkReady[language] = ok
            if (ok) inkErrors.remove(language)
            else inkErrors[language] = "下载未完成。请检查 Wi-Fi、可用空间与 Google 模型服务后重试；也可在引导中取消勾选。"
            changed()
        }
        runCatching { ink.download(language, ::finish) }.onFailure { finish(false) }
    }

    fun start(context: Context) {
        if (phase in setOf("rime", "speech", "ready")) return
        val app = context.applicationContext
        error = ""; failedStage = ""
        fun prepareSpeech() {
            phase = "speech"; changed()
            SpeechModel.worker.execute {
                val outcome = runCatching { SpeechModel.prepare(app) }
                main.post {
                    speech = outcome.isSuccess
                    phase = if (speech) "ready" else "error"
                    if (!speech) {
                        failedStage = "speech"
                        error = "离线语音初始化失败。请确认安装包完整、存储空间充足后重试。校验失败的模型不会被使用。"
                    }
                    changed()
                }
            }
        }
        // A speech failure does not erase a successful dictionary deployment.
        if (rime) { prepareSpeech(); return }
        phase = "rime"; changed()
        val engine = RimeEngine(app)
        engine.prepare { outcome ->
            engine.close()
            if (outcome.isFailure) {
                phase = "error"; failedStage = "rime"
                error = "中文词库校验或部署失败。请确认安装包完整、存储空间充足后重试。"
                changed()
            } else {
                rime = true
                prepareSpeech()
            }
        }
    }
}

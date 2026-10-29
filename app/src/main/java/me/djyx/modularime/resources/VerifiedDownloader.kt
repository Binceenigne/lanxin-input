package me.djyx.modularime.resources

import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class ResourceSource(val label: String, val url: String)
data class DownloadSpec(val id: String, val group: String, val title: String, val path: String,
                        val bytes: Long, val sha256: String, val sources: List<ResourceSource>)
data class TransferProgress(val state: String, val downloaded: Long, val total: Long,
                            val source: String = "", val error: String = "")

class DownloadPaused : IOException("下载已暂停，已保留断点")

/** No input text, audio, cookies or credentials enter this client. Only pinned public files. */
class VerifiedDownloader(
    private val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS).followSslRedirects(false).build(),
    private val allowInsecureForTests: Boolean = false,
    private val clientProvider: ((OkHttpClient) -> OkHttpClient)? = null
) {
    @Volatile private var call: Call? = null
    fun cancel() { call?.cancel() }

    fun fetch(spec: DownloadSpec, destination: File, cancelled: AtomicBoolean,
              progress: (TransferProgress) -> Unit): File {
        require(spec.bytes > 0 && Regex("[0-9a-f]{64}").matches(spec.sha256))
        require(spec.sources.isNotEmpty())
        destination.parentFile?.let { check(it.isDirectory || it.mkdirs()) { "无法创建资源目录" } }
        val part = File(destination.path + ".part")
        val marker = File(destination.path + ".part.sha256")
        val sourceMarker = File(destination.path + ".part.source")
        fun paused() { if (cancelled.get()) throw DownloadPaused() }
        if (verified(destination, spec)) {
            progress(TransferProgress("ready", spec.bytes, spec.bytes, "已安装资源"))
            return destination
        }
        if (!marker.isFile || marker.readText() != spec.sha256 || part.length() > spec.bytes) {
            check(!part.exists() || part.delete()) { "无法清理未验证的下载断点" }
        }
        marker.writeText(spec.sha256)
        val failures = mutableListOf<String>()
        val resumeSource = if (sourceMarker.isFile) sourceMarker.readText() else ""
        for (source in spec.sources.sortedBy { if (it.url == resumeSource) 0 else 1 }) {
            paused()
            val url = source.url.toHttpUrl()
            require(url.isHttps || (allowInsecureForTests && url.host in setOf("localhost", "127.0.0.1")))
            try {
                // A process may have stopped after writing the last byte, before verifying it.
                if (part.length() == spec.bytes && part.isFile) {
                    progress(TransferProgress("verifying", spec.bytes, spec.bytes, source.label))
                    if (verified(part, spec)) {
                        paused(); install(part, destination); marker.delete(); sourceMarker.delete()
                        progress(TransferProgress("ready", spec.bytes, spec.bytes, source.label))
                        return destination
                    }
                    check(part.delete()) { "无法清理校验失败的资源" }
                }
                // A failed mirror must not poison the origin's resumed bytes. Resume only the
                // same pinned source; a different mirror starts clean and must pass the same SHA.
                if (part.isFile && (!sourceMarker.isFile || sourceMarker.readText() != source.url))
                    check(part.delete()) { "无法切换资源下载源" }
                sourceMarker.writeText(source.url)
                var offset = if (part.isFile) part.length() else 0L
                progress(TransferProgress("connecting", offset, spec.bytes, source.label))
                val request = Request.Builder().url(url).header("Accept-Encoding", "identity")
                    .header("User-Agent", "LanxinIME-resource/1")
                    .apply { if (offset > 0) header("Range", "bytes=$offset-") }.build()
                val active = (clientProvider?.invoke(client) ?: client).newCall(request); call = active
                paused()
                active.execute().use { response ->
                    check(response.request.url.isHttps || allowInsecureForTests) { "拒绝非 HTTPS 重定向" }
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    if (response.code == 206) {
                        val range = Regex("bytes (\\d+)-(\\d+)/(\\d+)")
                            .matchEntire(response.header("Content-Range").orEmpty())
                        if (range == null || range.groupValues[1].toLong() != offset ||
                            range.groupValues[3].toLong() != spec.bytes) throw IOException("下载源返回无效断点范围")
                    } else if (response.code == 200) offset = 0L
                    else throw IOException("下载源返回不支持的响应 ${response.code}")
                    val body = response.body ?: throw IOException("下载源未返回资源")
                    val length = body.contentLength()
                    if (length >= 0 && length != spec.bytes - offset) throw IOException("资源大小与固定清单不符")
                    body.byteStream().use { input ->
                        java.io.FileOutputStream(part, offset > 0).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var count = offset
                            while (true) {
                                paused()
                                val n = input.read(buffer)
                                if (n < 0) break
                                if (count + n > spec.bytes) throw IOException("资源超过清单大小")
                                output.write(buffer, 0, n); count += n
                                progress(TransferProgress("downloading", count, spec.bytes, source.label))
                            }
                            output.fd.sync()
                        }
                    }
                }
                paused()
                progress(TransferProgress("verifying", part.length(), spec.bytes, source.label))
                if (!verified(part, spec)) {
                    check(part.delete()) { "无法清理校验失败的资源" }
                    throw IOException("SHA-256 校验失败，已拒绝安装并切换备用源")
                }
                paused(); install(part, destination); marker.delete(); sourceMarker.delete()
                progress(TransferProgress("ready", spec.bytes, spec.bytes, source.label))
                return destination
            } catch (failure: IOException) {
                if (failure is DownloadPaused) throw failure
                paused()
                failures.add("${source.label}：${failure.message ?: "连接失败"}")
                progress(TransferProgress("retrying", part.length(), spec.bytes, source.label, failures.last()))
            } finally { call = null }
        }
        throw IOException("所有固定下载源均未完成；可离线使用已就绪功能，联网后继续。" + failures.joinToString("；"))
    }

    companion object {
        fun sha256(file: File): String = file.inputStream().use { input ->
            val md = MessageDigest.getInstance("SHA-256"); val bytes = ByteArray(64 * 1024)
            while (true) { val n = input.read(bytes); if (n < 0) break; md.update(bytes, 0, n) }
            md.digest().joinToString("") { "%02x".format(it) }
        }
        fun verified(file: File, spec: DownloadSpec): Boolean = file.isFile && file.length() == spec.bytes && sha256(file) == spec.sha256
        private fun install(from: File, to: File) {
            try { Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }
}

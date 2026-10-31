package me.djyx.modularime.resources

import android.content.Context
import android.system.Os
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.io.File

/** This manifest is shipped with the application; no remote URL or digest can override it. */
class ResourceCatalog(context: Context) {
    private val app = context.applicationContext
    val specs: List<DownloadSpec>
    init {
        val manifest = JSONObject(app.assets.open("resource-downloads.json").bufferedReader().use { it.readText() })
        require(manifest.getInt("format") == 1)
        val tasks = manifest.getJSONArray("files")
        val allowedHosts = setOf("cdn.jsdelivr.net", "gh-proxy.org", "gh-proxy.com", "ghfast.top",
            "raw.githubusercontent.com", "github.com", "hf-mirror.com", "huggingface.co")
        specs = (0 until tasks.length()).map { index ->
            val item = tasks.getJSONObject(index)
            val sources = item.getJSONArray("sources")
            val path = item.getString("path")
            require(path.matches(Regex("(?:rime|speech)/[-A-Za-z0-9_./]+")) && path.split('/').none { it == ".." })
            DownloadSpec(item.getString("id"), item.getString("group"), item.getString("title"), path,
                item.getLong("bytes"), item.getString("sha256"), (0 until sources.length()).map { n ->
                    val source = sources.getJSONObject(n)
                    val url = source.getString("url").toHttpUrl()
                    require(url.isHttps && url.host in allowedHosts && url.username.isEmpty() && url.password.isEmpty())
                    ResourceSource(source.getString("label"), url.toString())
                })
        }
        require(specs.map { it.id }.distinct().size == specs.size)
    }
    fun destination(spec: DownloadSpec): File = if (spec.group == "speech")
        confined(File(app.filesDir, "speech"), spec.path.removePrefix("speech/"))
    else confined(File(app.filesDir, "resource-packs"), spec.path)

    /** Older APKs used rime-shared/speech; verify and reuse those bytes without a download. */
    fun installed(spec: DownloadSpec): File? {
        val choices = listOf(destination(spec), if (spec.path.startsWith("rime/"))
            confined(File(app.filesDir, "rime-shared"), spec.path.removePrefix("rime/")) else destination(spec))
        return choices.distinct().firstOrNull { verifiedCached(it, spec) }
    }

    companion object {
        // Some Android filesystems report unchanged ctime even at nanosecond precision for two
        // writes in one clock tick. Recent bytes must be hashed, not accepted from metadata.
        internal const val CACHE_QUIET_PERIOD_MILLIS = 2_000L
        internal fun cacheableChangeTime(seconds: Long, nanos: Long, nowMillis: Long): Boolean {
            if (seconds < 0 || seconds > (Long.MAX_VALUE - 1000) / 1000 ||
                nanos !in 0..999_999_999L || nowMillis < 0) return false
            // Round upward so a sub-millisecond timestamp cannot age into the cache early.
            val changedMillis = seconds * 1000 + (nanos + 999_999) / 1_000_000
            return nowMillis >= changedMillis && nowMillis - changedMillis >= CACHE_QUIET_PERIOD_MILLIS
        }
        private data class FileIdentity(val device: Long, val inode: Long, val size: Long,
            val modifiedSeconds: Long, val modifiedNanos: Long, val changedSeconds: Long, val changedNanos: Long)
        private data class VerifiedIdentity(val file: FileIdentity, val sha256: String)
        private val verified = mutableMapOf<String, VerifiedIdentity>()
        private fun identity(file: File): FileIdentity? = runCatching {
            val stat = Os.stat(file.absolutePath)
            FileIdentity(stat.st_dev, stat.st_ino, stat.st_size, stat.st_mtim.tv_sec, stat.st_mtim.tv_nsec,
                stat.st_ctim.tv_sec, stat.st_ctim.tv_nsec)
        }.getOrNull()
        @Synchronized fun verifiedCached(file: File, spec: DownloadSpec): Boolean {
            if (!file.isFile || file.length() != spec.bytes) return false
            val key = file.absolutePath
            val before = identity(file) ?: return false
            val stamp = VerifiedIdentity(before, spec.sha256)
            val cacheableBeforeHash = cacheableChangeTime(before.changedSeconds, before.changedNanos, System.currentTimeMillis())
            if (cacheableBeforeHash && verified[key] == stamp) return true
            // Remove old entries before hashing: a fresh same-tick mutation may retain every
            // stat field, and must not become a cache hit after that tick has aged out.
            verified.remove(key)
            if (!VerifiedDownloader.verified(file, spec)) return false
            // Atomic replacement, hardlink mutation or a concurrent write must invalidate even
            // when length and Java's millisecond mtime happen to remain identical.
            if (identity(file) != before) return false
            // Eligibility is captured before hashing. A long hash must not promote a file that
            // was still in the unsafe coarse tick when its first bytes were read.
            if (cacheableBeforeHash && cacheableChangeTime(before.changedSeconds, before.changedNanos, System.currentTimeMillis()))
                verified[key] = stamp
            return true
        }
        fun confined(root: File, relative: String): File {
            val child = File(root, relative)
            require(child.canonicalPath.startsWith(root.canonicalPath + File.separator))
            return child
        }
    }
}

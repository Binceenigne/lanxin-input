package me.djyx.modularime.resources

import android.content.Context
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
        val allowedHosts = setOf("gh-proxy.com", "ghfast.top", "raw.githubusercontent.com", "github.com", "hf-mirror.com", "huggingface.co")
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
        private val verified = mutableMapOf<String, Triple<Long, Long, String>>()
        @Synchronized fun verifiedCached(file: File, spec: DownloadSpec): Boolean {
            if (!file.isFile || file.length() != spec.bytes) return false
            val key = file.absolutePath
            val stamp = Triple(file.length(), file.lastModified(), spec.sha256)
            if (verified[key] == stamp) return true
            if (!VerifiedDownloader.verified(file, spec)) return false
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

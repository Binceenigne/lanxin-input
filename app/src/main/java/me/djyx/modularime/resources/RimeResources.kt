package me.djyx.modularime.resources

import android.content.Context
import android.system.Os
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Installs only verified local bytes. Starting the IME can never initiate a download. */
object RimeResources {
    @Volatile var installedRevision = ""; private set
    @Volatile var dictionaryReady = false; private set
    @Volatile var grammarReady = false; private set

    /** Installing a newer pack cannot exchange shared paths during native initialization. */
    @Synchronized fun <T> withInstalled(context: Context, operation: (File, String) -> T): T {
        val shared = install(context)
        return operation(shared, installedRevision)
    }

    @Synchronized fun install(context: Context): File {
        val shared = File(context.filesDir, "rime-shared")
        val old = File(context.filesDir, "rime-shared.old")
        if (!shared.exists() && old.exists()) check(old.renameTo(shared))
        val catalog = ResourceCatalog(context)
        val dictionaries = catalog.specs.filter { it.group == "dictionary" }
        val located = dictionaries.associateWith { spec ->
            catalog.installed(spec) ?: error("中文词库尚未下载或校验失败，请在应用引导中准备资源")
        }.toMutableMap()
        val grammar = catalog.specs.single { it.group == "grammar" }
        catalog.installed(grammar)?.let { located[grammar] = it }
        val hasGrammar = grammar in located
        val manifest = context.assets.open("rime/PACK.json").bufferedReader().use { it.readText() }
        val schemas = context.assets.list("rime").orEmpty().filter { it.endsWith(".yaml") }.sorted()
        val contents = schemas.associateWith { name ->
            val text = context.assets.open("rime/$name").bufferedReader().use { it.readText() }.replace("\r\n", "\n")
            // Grammar is optional until its own checksum passes. Keep normal local sentence search.
            if (hasGrammar) text else text.replace(Regex("(?s)\\ngrammar:\\n.*$"), "\n")
        }
        val stamp = digest(manifest + contents.entries.joinToString("\n") { it.key + it.value } + hasGrammar)
        val files = JSONObject(manifest).getJSONObject("files")
        val resourceNames = located.keys.map { it.path.removePrefix("rime/") }.toSet()
        val metadataNames = files.keys().asSequence().filter { it !in resourceNames && !it.endsWith(".gram") }.toList()
        val temp = File(context.filesDir, "rime-shared.new")
        val marker = File(shared, ".installed")
        val sharedMatches = marker.isFile && marker.readText() == stamp &&
            located.keys.all { spec -> ResourceCatalog.verifiedCached(ResourceCatalog.confined(shared, spec.path.removePrefix("rime/")), spec) } &&
            contents.all { (name, text) -> File(shared, name).isFile && File(shared, name).readText() == text } &&
            File(shared, "PACK.json").let { it.isFile && it.readText() == manifest } &&
            metadataNames.all { name -> ResourceCatalog.confined(shared, name).let { it.isFile && VerifiedDownloader.sha256(it) == files.getString(name) } }
        if (sharedMatches) {
            // A process death after the successful swap can leave either cleanup directory.
            check(!temp.exists() || temp.deleteRecursively())
            check(!old.exists() || old.deleteRecursively())
            dictionaryReady = true; grammarReady = hasGrammar; installedRevision = stamp
            return shared
        }
        check(!temp.exists() || temp.deleteRecursively())
        check(temp.mkdirs()) { "无法建立词库安装目录" }
        try {
            fun copySmall(asset: String, destination: File) {
                val entries = context.assets.list(asset).orEmpty()
                if (entries.isNotEmpty()) {
                    check(destination.isDirectory || destination.mkdirs())
                    entries.forEach { name ->
                        if (name != "cn_dicts" && !name.endsWith(".gram")) copySmall("$asset/$name", File(destination, name))
                    }
                } else context.assets.open(asset).use { input ->
                    destination.parentFile?.mkdirs(); destination.outputStream().use { input.copyTo(it) }
                }
            }
            copySmall("rime", temp)
            contents.forEach { (name, text) -> File(temp, name).writeText(text) }
            located.forEach { (spec, source) ->
                val target = ResourceCatalog.confined(temp, spec.path.removePrefix("rime/"))
                target.parentFile?.mkdirs()
                // Private, immutable model bytes can share an inode; avoid a second 418MB copy.
                runCatching { Os.link(source.absolutePath, target.absolutePath) }.getOrElse { source.copyTo(target, overwrite = true) }
                check(ResourceCatalog.verifiedCached(target, spec)) { "词库安装校验失败" }
            }
            files.keys().forEach { name ->
                if (!name.endsWith(".gram") || hasGrammar) {
                    val file = ResourceCatalog.confined(temp, name)
                    check(file.isFile && VerifiedDownloader.sha256(file) == files.getString(name)) { "词库校验失败" }
                }
            }
            File(temp, ".installed").writeText(stamp)
            check(!old.exists() || old.deleteRecursively())
            if (shared.exists()) check(shared.renameTo(old))
            if (!temp.renameTo(shared)) {
                if (old.exists()) old.renameTo(shared)
                error("词库原子安装失败，请检查空间并重试")
            }
            old.deleteRecursively()
            installedRevision = stamp; dictionaryReady = true; grammarReady = hasGrammar
            return shared
        } catch (failure: Throwable) { temp.deleteRecursively(); throw failure }
    }
    private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}

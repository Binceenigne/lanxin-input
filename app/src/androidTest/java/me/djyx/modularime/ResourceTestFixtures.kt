package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.system.Os
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.resources.DownloadSpec
import me.djyx.modularime.resources.ResourceCatalog
import me.djyx.modularime.resources.VerifiedDownloader
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Fixed upstream test fixtures only. Nothing here creates production candidates or model output. */
object ResourceTestFixtures {
    class IsolatedContext internal constructor(base: Context, private val directory: File) : ContextWrapper(base) {
        private val preferenceNames = mutableSetOf<String>()
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = directory
        override fun getCacheDir(): File = File(directory, "cache").apply { mkdirs() }
        override fun getNoBackupFilesDir(): File = File(directory, "no-backup").apply { mkdirs() }
        override fun getDir(name: String, mode: Int): File = ResourceCatalog.confined(directory, "app_$name").apply { mkdirs() }
        override fun getDatabasePath(name: String): File = ResourceCatalog.confined(directory, "databases/$name").also { it.parentFile?.mkdirs() }
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val isolated = directory.name + "-" + name
            synchronized(preferenceNames) { preferenceNames.add(isolated) }
            return baseContext.getSharedPreferences(isolated, mode)
        }
        internal fun cleanup() {
            synchronized(preferenceNames) { preferenceNames.forEach { baseContext.deleteSharedPreferences(it) } }
            check(directory.canonicalFile.parentFile == baseContext.cacheDir.canonicalFile)
            check(directory.name.startsWith("resource-test-"))
            check(directory.deleteRecursively())
        }
    }
    fun isolatedContext(label: String = "resources"): IsolatedContext {
        require(label.matches(Regex("[a-z-]+")))
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(target.cacheDir, "resource-test-$label-${System.nanoTime()}")
        check(root.mkdirs())
        return IsolatedContext(target, root)
    }
    fun cleanup(context: IsolatedContext) = context.cleanup()

    @Synchronized private fun fixture(spec: DownloadSpec): File {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val root = File(instrumentation.targetContext.cacheDir, "resource-test-fixtures").apply { mkdirs() }
        val file = ResourceCatalog.confined(root, spec.path)
        if (!VerifiedDownloader.verified(file, spec)) {
            file.parentFile?.mkdirs()
            val staged = File(file.path + ".new")
            instrumentation.context.assets.open("resources/${spec.path}").use { input -> staged.outputStream().use { input.copyTo(it) } }
            check(VerifiedDownloader.verified(staged, spec)) { "Official resource fixture does not match pinned manifest" }
            Files.move(staged.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
        return file
    }
    fun seedDictionaries(context: Context, legacyBackup: Boolean = false) {
        require(context.filesDir.name.startsWith("resource-test-"))
        val catalog = ResourceCatalog(context)
        catalog.specs.filter { it.group == "dictionary" }.forEach { spec ->
            val source = fixture(spec)
            val destination = if (legacyBackup) ResourceCatalog.confined(File(context.filesDir, "rime-shared.old"), spec.path.removePrefix("rime/")) else catalog.destination(spec)
            destination.parentFile?.mkdirs()
            runCatching { Os.link(source.absolutePath, destination.absolutePath) }.getOrElse { source.copyTo(destination, overwrite = true) }
            check(VerifiedDownloader.verified(destination, spec))
        }
    }
}

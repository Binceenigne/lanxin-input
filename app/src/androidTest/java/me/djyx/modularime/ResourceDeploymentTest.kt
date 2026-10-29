package me.djyx.modularime

import android.system.Os
import android.system.ErrnoException
import android.system.OsConstants
import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.engine.RimeNative
import me.djyx.modularime.resources.*
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Run this class separately: its explicit JNI probe invalidates all process-global sessions.
 * All bytes come from pinned official build-cache fixtures, never a substitute dictionary.
 */
@RunWith(AndroidJUnit4::class)
class ResourceDeploymentTest {
    private inline fun isolated(action: (ResourceTestFixtures.IsolatedContext) -> Unit) {
        val context = ResourceTestFixtures.isolatedContext()
        try { action(context) } finally { ResourceTestFixtures.cleanup(context) }
    }
    private fun <T> probe(context: ResourceTestFixtures.IsolatedContext, action: (File) -> T): T {
        val latch = CountDownLatch(1); val answer = AtomicReference<Result<T>>()
        RimeEngine.withIsolatedRuntimeForTest(context, action) { answer.set(it); latch.countDown() }
        assertTrue("Real isolated JNI deployment timed out", latch.await(180, TimeUnit.SECONDS))
        return answer.get().getOrThrow()
    }
    private fun candidates(handle: Long): List<String> {
        val frame = RimeNative.command(handle, 0, 0)
        return (0 until frame[7].toInt()).map { frame[8 + it * 2] }
    }

    @Test fun firstDictionaryOnlyDeploymentInitializesAllRealSchemasAndProducesCandidates() = isolated { context ->
        ResourceTestFixtures.seedDictionaries(context)
        val catalog = ResourceCatalog(context)
        assertNull(catalog.installed(catalog.specs.single { it.group == "grammar" }))
        val pack = JSONObject(context.assets.open("rime/PACK.json").bufferedReader().use { it.readText() }).getJSONObject("files")
        assertFalse("The shipped PACK must not accidentally hash the rewritten schemas", pack.keys().asSequence().any { it.endsWith(".schema.yaml") || it == "default.yaml" || it == "modular_zh.dict.yaml" })
        probe(context) { shared ->
            assertFalse(File(shared, "wanxiang-lts-zh-hans.gram").exists())
            for (schema in listOf("modular_zh", "modular_t9", "modular_zh_private", "modular_t9_private")) {
                val deployed = File(shared, "$schema.schema.yaml").readText()
                assertFalse(deployed.contains("\ngrammar:\n"))
                assertTrue(deployed.contains("enable_sentence: true"))
                val handle = RimeNative.createSession(schema)
                assertNotEquals(0L, handle)
                try {
                    val raw = if (schema.startsWith("modular_t9")) "64426" else "nihao"
                    raw.forEach { RimeNative.command(handle, 1, it.code) }
                    val choices = candidates(handle)
                    assertTrue("Missing real dictionary candidate for $schema", "你好" in choices)
                    assertEquals("你好", RimeNative.command(handle, 2, choices.indexOf("你好"))[3])
                } finally { RimeNative.destroySession(handle) }
            }
            assertTrue(RimeResources.dictionaryReady)
            assertFalse(RimeResources.grammarReady)
        }
    }

    @Test fun interruptedLegacyBackupRecoversAndPreservesUserDirectory() = isolated { context ->
        ResourceTestFixtures.seedDictionaries(context, legacyBackup = true)
        File(context.filesDir, "rime-shared.old/.installed").writeText("legacy-version")
        File(context.filesDir, "rime-shared.new").mkdirs()
        File(context.filesDir, "rime-shared.new/incomplete").writeText("interrupted public resource staging")
        val user = File(context.filesDir, "rime-user/synthetic-user-marker").apply { parentFile!!.mkdirs(); writeText("preserve") }
        val shared = RimeResources.install(context)
        assertEquals("preserve", user.readText())
        assertFalse(File(context.filesDir, "rime-shared.old").exists())
        assertFalse(File(context.filesDir, "rime-shared.new").exists())
        ResourceCatalog(context).specs.filter { it.group == "dictionary" }.forEach { spec ->
            assertTrue(VerifiedDownloader.verified(File(shared, spec.path.removePrefix("rime/")), spec))
        }
        assertTrue(File(shared, ".installed").readText().isNotBlank())
    }

    @Test fun successfulSwapCleanupAndActualSharedIntegrityDoNotTrustMarkerAlone() = isolated { context ->
        ResourceTestFixtures.seedDictionaries(context)
        val shared = RimeResources.install(context)
        val old = File(context.filesDir, "rime-shared.old").apply { mkdirs() }
        File(old, "obsolete").writeText("old public staging")
        val staging = File(context.filesDir, "rime-shared.new").apply { mkdirs() }
        File(staging, "partial").writeText("partial public staging")
        // Replace the shared inode only: the verified resource-packs source must remain intact.
        val spec = ResourceCatalog(context).specs.first { it.group == "dictionary" }
        val broken = File(shared, spec.path.removePrefix("rime/")).apply { delete(); writeText("corrupt shared copy") }
        File(shared, "modular_zh.schema.yaml").appendText("\n# corrupt deployed schema\n")
        assertEquals(shared, RimeResources.install(context))
        assertTrue(VerifiedDownloader.verified(broken, spec))
        assertFalse(File(shared, "modular_zh.schema.yaml").readText().contains("corrupt deployed schema"))
        assertFalse(old.exists()); assertFalse(staging.exists())
        // Simulate death after a later successful rename but before cleanup, with intact marker.
        old.mkdirs(); File(old, "stale").writeText("stale")
        staging.mkdirs(); File(staging, "stale").writeText("stale")
        RimeResources.install(context)
        assertFalse(old.exists()); assertFalse(staging.exists())
    }

    @Test fun sameSizeTimestampReplacementAndHardlinkMutationInvalidateVerificationCache() = isolated { context ->
        ResourceTestFixtures.seedDictionaries(context)
        val catalog = ResourceCatalog(context)
        val spec = catalog.specs.first { it.group == "dictionary" }
        val file = catalog.destination(spec)
        // Copy off the shared immutable fixture inode before deliberately mutating test bytes.
        val detached = File(file.path + ".detached"); file.copyTo(detached)
        Files.move(detached.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        val alias = File(context.filesDir, "hardlink.dict.yaml")
        val linked = try {
            Os.link(file.absolutePath, alias.absolutePath)
            assertEquals(Os.stat(file.path).st_ino, Os.stat(alias.path).st_ino)
            true
        } catch (error: ErrnoException) {
            if (error.errno != OsConstants.EACCES && error.errno != OsConstants.EPERM) throw error
            val reason = if (error.errno == OsConstants.EACCES) "EACCES" else "EPERM"
            InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
                putString("stream", "Resource test: hardlinks unavailable ($reason); retaining atomic-replace and same-inode ctime assertions.\n")
            })
            false
        }
        assertTrue(ResourceCatalog.verifiedCached(file, spec))
        if (linked) assertTrue(ResourceCatalog.verifiedCached(alias, spec))
        val modified = file.lastModified()
        val official = file.readBytes()
        val bad = official.copyOf().apply { this[0] = (this[0].toInt() xor 1).toByte() }
        val replacement = File(file.path + ".replacement").apply { writeBytes(bad); setLastModified(modified) }
        Files.move(replacement.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        assertEquals(modified, file.lastModified()); assertEquals(spec.bytes, file.length())
        assertFalse("Same length and millisecond mtime must not reuse the old inode's SHA", ResourceCatalog.verifiedCached(file, spec))
        val mutationTarget = if (linked) {
            assertTrue("Atomic replacement must preserve the old hardlink's verified bytes", ResourceCatalog.verifiedCached(alias, spec))
            alias
        } else {
            val restored = File(file.path + ".restored").apply { writeBytes(official) }
            Files.move(restored.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            file
        }
        assertTrue(mutationTarget.setLastModified(modified))
        assertTrue(ResourceCatalog.verifiedCached(mutationTarget, spec))
        val before = Os.stat(mutationTarget.path)
        RandomAccessFile(mutationTarget, "rw").use { it.writeByte(bad[0].toInt()) }
        assertTrue(mutationTarget.setLastModified(modified))
        val after = Os.stat(mutationTarget.path)
        assertEquals("Mutation must keep the inode", before.st_ino, after.st_ino)
        assertEquals("Mutation must restore the exact mtime", before.st_mtim, after.st_mtim)
        assertNotEquals("The on-disk mutation must actually change the pinned digest", spec.sha256, VerifiedDownloader.sha256(mutationTarget))
        if (before.st_ctim == after.st_ctim) InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
            putString("stream", "Resource test: coarse ctime stayed unchanged; requiring a real SHA rejection for recent bytes.\n")
        })
        assertFalse("Same-inode changes with restored mtime must invalidate verification even within a coarse ctime tick", ResourceCatalog.verifiedCached(mutationTarget, spec))
        official.fill(0); bad.fill(0)
    }

    @Test fun resourceInstallCannotSwapDirectoryInsideExclusiveNativeInitializationWindow() = isolated { context ->
        ResourceTestFixtures.seedDictionaries(context)
        val started = CountDownLatch(1); val finished = CountDownLatch(1)
        val failure = AtomicReference<Throwable>()
        var installer: Thread? = null
        try { probe(context) { _ ->
            installer = Thread {
                started.countDown()
                try { RimeResources.install(context) } catch (error: Throwable) { failure.set(error) }
                finally { finished.countDown() }
            }.apply { start() }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertFalse("A parallel installer entered the native initialization window", finished.await(150, TimeUnit.MILLISECONDS))
            val handle = RimeNative.createSession("modular_zh_private")
            try { "nihao".forEach { RimeNative.command(handle, 1, it.code) }; assertTrue("你好" in candidates(handle)) }
            finally { RimeNative.destroySession(handle) }
        } } finally { installer?.join(30_000) }
        assertTrue(finished.await(30, TimeUnit.SECONDS))
        failure.get()?.let { throw it }
    }

    @Test fun cancelledTransferKeepsPrivatePartAndNewDownloaderInstallsVerifiedRange() = isolated { context ->
        ResourceTestFixtures.seedDictionaries(context)
        val catalog = ResourceCatalog(context)
        val original = catalog.specs.first { it.group == "dictionary" }
        val bytes = catalog.destination(original).readBytes()
        val spec = original.copy(sources = listOf(ResourceSource("official bytes in test transport", "https://resource-fixture.invalid/8105")))
        val resumedRange = AtomicReference<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val range = chain.request().header("Range")
            val offset = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
            if (range != null) resumedRange.set(range)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (range == null) 200 else 206)
                .message("official fixture transport").apply { if (range != null) header("Content-Range", "bytes $offset-${bytes.size - 1}/${bytes.size}") }
                .body(bytes.copyOfRange(offset, bytes.size).toResponseBody()).build()
        }.build()
        val destination = File(context.filesDir, "transfer/8105.dict.yaml")
        val cancelled = AtomicBoolean(false); val first = VerifiedDownloader(client)
        try {
            first.fetch(spec, destination, cancelled) { state ->
                if (state.state == "downloading" && state.downloaded >= 32768) { cancelled.set(true); first.cancel() }
            }
            fail("Expected a user pause")
        } catch (_: DownloadPaused) { }
        val part = File(destination.path + ".part")
        assertFalse(destination.exists()); assertTrue(part.length() in 1L until spec.bytes)
        val offset = part.length()
        VerifiedDownloader(client).fetch(spec, destination, AtomicBoolean(false)) {}
        assertEquals("bytes=$offset-", resumedRange.get())
        assertTrue(VerifiedDownloader.verified(destination, spec)); assertFalse(part.exists())
        bytes.fill(0)
    }
}

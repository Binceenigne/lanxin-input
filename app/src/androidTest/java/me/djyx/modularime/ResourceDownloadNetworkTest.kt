package me.djyx.modularime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.resources.ResourceCatalog
import me.djyx.modularime.resources.TransferProgress
import me.djyx.modularime.resources.VerifiedDownloader
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean

/** Explicit opt-in: real pinned public bytes, no AI credentials, input text or audio. */
@RunWith(AndroidJUnit4::class)
class ResourceDownloadNetworkTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private inline fun isolated(action: (File) -> Unit) {
        assumeTrue("Pass resourceNetworkReplay=true to download public resource fixtures",
            InstrumentationRegistry.getArguments().getString("resourceNetworkReplay") == "true")
        val directory = Files.createTempDirectory(instrumentation.targetContext.cacheDir.toPath(), "resource-network-replay-").toFile()
        try { action(directory) } finally { directory.deleteRecursively() }
    }

    @Test fun everyPinnedFileDownloadsAndVerifiesUsingProductionSources() = isolated { directory ->
        val catalog = ResourceCatalog(instrumentation.targetContext)
        assertEquals(6, catalog.specs.size)
        for (spec in catalog.specs) {
            val started = System.nanoTime()
            val sources = linkedSetOf<String>(); val retries = mutableListOf<String>()
            var requests = 0
            val file = File(directory, spec.id)
            VerifiedDownloader().fetch(spec, file, AtomicBoolean(false)) { progress ->
                sources.add(progress.source)
                if (progress.state == "connecting") requests++
                if (progress.state == "retrying") retries.add(progress.error)
            }
            assertTrue("Pinned resource failed final SHA: ${spec.id}", VerifiedDownloader.verified(file, spec))
            println("RESOURCE_NETWORK_REPLAY " + JSONObject().put("id", spec.id).put("bytes", file.length())
                .put("sha256", spec.sha256).put("verified", true).put("requests", requests)
                .put("sources", JSONArray(sources.toList())).put("retries", JSONArray(retries))
                .put("elapsedMillis", (System.nanoTime() - started) / 1_000_000))
            assertTrue(file.delete())
        }
    }

    @Test fun anExistingGhProxyDictionaryBreakpointCanRecoverWithoutAnotherMirror() = isolated { directory ->
        val spec = ResourceCatalog(instrumentation.targetContext).specs.single { it.id == "dictionary-8105" }
            .let { original -> original.copy(sources = original.sources.filter { it.url.startsWith("https://gh-proxy.com/") }) }
        assertEquals(1, spec.sources.size)
        val file = File(directory, "resumed-dictionary")
        val official = instrumentation.context.assets.open("resources/rime/cn_dicts/8105.dict.yaml").use { it.readBytes() }
        assertEquals(spec.bytes, official.size.toLong())
        File(file.path + ".part").writeBytes(official.copyOf(1234))
        File(file.path + ".part.sha256").writeText(spec.sha256)
        File(file.path + ".part.source").writeText(spec.sources.single().url)
        val states = mutableListOf<TransferProgress>()
        VerifiedDownloader().fetch(spec, file, AtomicBoolean(false), states::add)
        assertArrayEquals(official, file.readBytes())
        assertEquals("ready", states.last().state)
        println("RESOURCE_NETWORK_RESUME " + JSONObject().put("id", spec.id).put("bytes", file.length())
            .put("verified", true).put("requests", states.count { it.state == "connecting" })
            .put("cleanRestarts", states.count { it.state == "retrying" && it.error.contains("从头重试") }))
    }
}

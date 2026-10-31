package me.djyx.modularime.resources

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class VerifiedDownloaderTest {
    @get:Rule val temp = TemporaryFolder()
    private val bytes = ByteArray(150_000) { (it * 31).toByte() }
    private fun hash(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    private fun spec(vararg sources: String) = DownloadSpec("test", "dictionary", "test", "rime/test", bytes.size.toLong(), hash(bytes),
        sources.mapIndexed { i, url -> ResourceSource("source-$i", url) })
    private fun response(data: ByteArray = bytes) = MockResponse().setBody(Buffer().write(data))
    private fun downloader() = VerifiedDownloader(allowInsecureForTests = true)
    private fun output() = File(temp.root, "model.bin")
    private fun server() = MockWebServer().apply { start(InetAddress.getByName("127.0.0.1"), 0) }
    private fun MockWebServer.endpoint(path: String) = url(path).newBuilder().host("127.0.0.1").build().toString()
    private fun seedPartial(file: File, resource: DownloadSpec, offset: Int = 1234) {
        File(file.path + ".part").writeBytes(bytes.copyOf(offset))
        File(file.path + ".part.sha256").writeText(resource.sha256)
        File(file.path + ".part.source").writeText(resource.sources[0].url)
    }

    @Test fun httpFailureFallsBackAndInstallsOnlyVerifiedBytes() {
        server().use { server ->
            server.enqueue(MockResponse().setResponseCode(503)); server.enqueue(response())
            val states = mutableListOf<TransferProgress>(); val file = output()
            downloader().fetch(spec(server.endpoint("/mirror"), server.endpoint("/origin")), file, AtomicBoolean(false), states::add)
            assertArrayEquals(bytes, file.readBytes())
            assertTrue(states.any { it.state == "retrying" && it.error.contains("503") })
            assertEquals("source-1", states.last().source)
            assertEquals("ready", states.last().state)
        }
    }
    @Test fun corruptMirrorIsRejectedBeforeValidFallback() {
        server().use { server ->
            server.enqueue(response(ByteArray(bytes.size) { 1 })); server.enqueue(response())
            val file = output(); file.writeText("existing installation")
            val states = mutableListOf<TransferProgress>()
            downloader().fetch(spec(server.endpoint("/bad"), server.endpoint("/good")), file, AtomicBoolean(false), states::add)
            assertArrayEquals(bytes, file.readBytes())
            assertTrue(states.any { it.error.contains("SHA-256") })
        }
    }
    @Test fun allSourcesFailWithoutReplacingExistingFile() {
        server().use { server ->
            server.enqueue(MockResponse().setResponseCode(404)); server.enqueue(MockResponse().setResponseCode(403))
            val file = output(); file.writeText("existing installation")
            try { downloader().fetch(spec(server.endpoint("/one"), server.endpoint("/two")), file, AtomicBoolean(false)) {}; fail("Expected failure") }
            catch (expected: IOException) { assertTrue(expected.message!!.contains("所有固定下载源")) }
            assertEquals("existing installation", file.readText())
        }
    }
    @Test fun pausePreservesBytesAndNewDownloaderResumesWithRange() {
        server().use { server ->
            server.enqueue(response())
            val file = output(); val cancel = AtomicBoolean(false); val resource = spec(server.endpoint("/file"))
            val first = downloader()
            try { first.fetch(resource, file, cancel) { if (it.state == "downloading" && it.downloaded >= 32768) { cancel.set(true); first.cancel() } }; fail("Expected pause") }
            catch (_: DownloadPaused) { }
            assertFalse(file.exists())
            val part = File(file.path + ".part"); val offset = part.length()
            assertTrue(offset > 0 && offset < bytes.size)
            server.takeRequest()
            server.enqueue(response(bytes.copyOfRange(offset.toInt(), bytes.size)).setResponseCode(206)
                .setHeader("Content-Range", "bytes $offset-${bytes.size - 1}/${bytes.size}"))
            downloader().fetch(resource, file, AtomicBoolean(false)) {}
            assertEquals("bytes=$offset-", server.takeRequest().getHeader("Range"))
            assertArrayEquals(bytes, file.readBytes()); assertFalse(part.exists())
        }
    }
    @Test fun rangeIgnoredByServerRestartsSafely() {
        server().use { server ->
            val file = output(); val resource = spec(server.endpoint("/file"))
            File(file.path + ".part").writeBytes(bytes.copyOf(1234))
            File(file.path + ".part.sha256").writeText(resource.sha256)
            File(file.path + ".part.source").writeText(resource.sources[0].url)
            server.enqueue(response())
            downloader().fetch(resource, file, AtomicBoolean(false)) {}
            assertEquals("bytes=1234-", server.takeRequest().getHeader("Range"))
            assertArrayEquals(bytes, file.readBytes())
        }
    }
    @Test fun invalidRangeRestartsTheSameMirrorWithoutAppendingOldBytes() {
        server().use { server ->
            val file = output(); val resource = spec(server.endpoint("/one"), server.endpoint("/two"))
            File(file.path + ".part").writeBytes(bytes.copyOf(1234))
            File(file.path + ".part.sha256").writeText(resource.sha256)
            File(file.path + ".part.source").writeText(resource.sources[0].url)
            server.enqueue(response().setResponseCode(206).setHeader("Content-Range", "bytes 0-${bytes.size - 1}/${bytes.size}"))
            server.enqueue(response())
            downloader().fetch(resource, file, AtomicBoolean(false)) {}
            assertEquals("bytes=1234-", server.takeRequest().getHeader("Range"))
            assertNull(server.takeRequest().getHeader("Range"))
            assertArrayEquals(bytes, file.readBytes())
            assertEquals(2, server.requestCount)
        }
    }
    @Test fun completedButUnverifiedPartIsCheckedBeforeInstallation() {
        val file = output(); val resource = spec("http://127.0.0.1:1/offline")
        File(file.path + ".part").writeBytes(bytes)
        File(file.path + ".part.sha256").writeText(resource.sha256)
        downloader().fetch(resource, file, AtomicBoolean(false)) {}
        assertArrayEquals(bytes, file.readBytes())
    }
    @Test fun deniedNetworkPolicyPausesWithoutTryingAnotherMirrorAndKeepsPartialBytes() {
        val file = output(); val resource = spec("https://primary.invalid/file", "https://fallback.invalid/file")
        val partial = bytes.copyOf(1234)
        File(file.path + ".part").writeBytes(partial)
        File(file.path + ".part.sha256").writeText(resource.sha256)
        File(file.path + ".part.source").writeText(resource.sources[0].url)
        val policyCalls = AtomicInteger()
        val transfer = VerifiedDownloader(clientProvider = { policyCalls.incrementAndGet(); throw DownloadPaused() })
        try { transfer.fetch(resource, file, AtomicBoolean(false)) {}; fail("Expected network policy pause") }
        catch (_: DownloadPaused) { }
        assertEquals("Denied Wi-Fi must not fall through to another source/client", 1, policyCalls.get())
        assertFalse(file.exists())
        assertArrayEquals(partial, File(file.path + ".part").readBytes())
    }

    @Test fun range416RecoversWithOneFreshFullRequest() {
        server().use { server ->
            val file = output(); val resource = spec(server.endpoint("/file")); seedPartial(file, resource)
            server.enqueue(MockResponse().setResponseCode(416)); server.enqueue(response())
            downloader().fetch(resource, file, AtomicBoolean(false)) {}
            assertEquals("bytes=1234-", server.takeRequest().getHeader("Range"))
            val restarted = server.takeRequest()
            assertNull(restarted.getHeader("Range"))
            assertNotNull(restarted.requestUrl!!.queryParameter("_lanxin_download"))
            assertEquals("identity", restarted.getHeader("Accept-Encoding"))
            assertEquals("no-cache", restarted.getHeader("Cache-Control"))
            assertArrayEquals(bytes, file.readBytes())
        }
    }

    @Test fun validPartialResponsesContinueAtTheExactNextByte() {
        server().use { server ->
            for ((start, end) in listOf(0 to 65536, 65536 to 131072, 131072 to bytes.size)) {
                server.enqueue(response(bytes.copyOfRange(start, end)).setResponseCode(206)
                    .setHeader("Content-Range", "bytes $start-${end - 1}/${bytes.size}"))
            }
            val file = output(); downloader().fetch(spec(server.endpoint("/file")), file, AtomicBoolean(false)) {}
            assertNull(server.takeRequest().getHeader("Range"))
            assertEquals("bytes=65536-", server.takeRequest().getHeader("Range"))
            assertEquals("bytes=131072-", server.takeRequest().getHeader("Range"))
            assertArrayEquals(bytes, file.readBytes())
        }
    }

    @Test fun aCachedEarlierSegmentCannotBeAppendedToTheNextSegment() {
        server().use { server ->
            repeat(2) { server.enqueue(response(bytes.copyOf(65536)).setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-65535/${bytes.size}")) }
            server.enqueue(response())
            val file = output(); downloader().fetch(spec(server.endpoint("/file")), file, AtomicBoolean(false)) {}
            assertNull(server.takeRequest().getHeader("Range"))
            assertEquals("bytes=65536-", server.takeRequest().getHeader("Range"))
            val restarted = server.takeRequest()
            assertNull(restarted.getHeader("Range"))
            assertNotNull(restarted.requestUrl!!.queryParameter("_lanxin_download"))
            assertArrayEquals(bytes, file.readBytes())
        }
    }

    @Test fun anUnreachableFallbackDoesNotEraseTheOriginalResumableBytes() {
        server().use { server ->
            val file = output(); val resource = spec(server.endpoint("/one"), server.endpoint("/two"))
            seedPartial(file, resource)
            server.enqueue(MockResponse().setResponseCode(503)); server.enqueue(MockResponse().setResponseCode(503))
            try { downloader().fetch(resource, file, AtomicBoolean(false)) {}; fail("Expected failure") }
            catch (_: IOException) { }
            assertArrayEquals(bytes.copyOf(1234), File(file.path + ".part").readBytes())
            assertEquals(resource.sources[0].url, File(file.path + ".part.source").readText())
            server.takeRequest(); assertNull(server.takeRequest().getHeader("Range"))
            server.enqueue(response(bytes.copyOfRange(1234, bytes.size)).setResponseCode(206)
                .setHeader("Content-Range", "bytes 1234-${bytes.size - 1}/${bytes.size}"))
            downloader().fetch(resource, file, AtomicBoolean(false)) {}
            assertEquals("bytes=1234-", server.takeRequest().getHeader("Range"))
            assertArrayEquals(bytes, file.readBytes())
        }
    }

    @Test fun repeatedBadRangesAreBoundedThenUseACleanFallback() {
        server().use { server ->
            val file = output(); val resource = spec(server.endpoint("/one"), server.endpoint("/two"))
            seedPartial(file, resource)
            repeat(2) { server.enqueue(response().setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-${bytes.size - 1}/9999999999999999999999999")) }
            server.enqueue(response())
            downloader().fetch(resource, file, AtomicBoolean(false)) {}
            assertEquals("/one", server.takeRequest().requestUrl!!.encodedPath)
            assertEquals("/one", server.takeRequest().requestUrl!!.encodedPath)
            val fallback = server.takeRequest()
            assertEquals("/two", fallback.requestUrl!!.encodedPath); assertNull(fallback.getHeader("Range"))
            assertEquals(3, server.requestCount); assertArrayEquals(bytes, file.readBytes())
        }
    }

    @Test fun invalidRangeEndAndLengthAreRejectedBeforeInstallation() {
        server().use { server ->
            val file = output(); val resource = spec(server.endpoint("/one"), server.endpoint("/two"))
            seedPartial(file, resource)
            server.enqueue(response(bytes.copyOf(10)).setResponseCode(206)
                .setHeader("Content-Range", "bytes 1234-${bytes.size}/${bytes.size}"))
            server.enqueue(response(bytes.copyOf(10)).setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-${bytes.size - 1}/${bytes.size}"))
            server.enqueue(response())
            downloader().fetch(resource, file, AtomicBoolean(false)) {}
            assertEquals(3, server.requestCount); assertArrayEquals(bytes, file.readBytes())
        }
    }

    @Test fun aDisconnectedBodyCanResumeWithinTheSameFetch() {
        server().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val range = request.getHeader("Range")
                    if (range == null) return response().setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
                    val offset = range.removePrefix("bytes=").removeSuffix("-").toInt()
                    return response(bytes.copyOfRange(offset, bytes.size)).setResponseCode(206)
                        .setHeader("Content-Range", "bytes $offset-${bytes.size - 1}/${bytes.size}")
                }
            }
            val file = output(); downloader().fetch(spec(server.endpoint("/file")), file, AtomicBoolean(false)) {}
            assertArrayEquals(bytes, file.readBytes()); assertEquals(2, server.requestCount)
            server.takeRequest(); assertNotNull(server.takeRequest().getHeader("Range"))
        }
    }

    @Test fun aResumedCorruptPrefixStillFailsTheWholeFileHash() {
        server().use { server ->
            val file = output(); val resource = spec(server.endpoint("/one"), server.endpoint("/two"))
            seedPartial(file, resource)
            File(file.path + ".part").writeBytes(ByteArray(1234) { 7 })
            server.enqueue(response(bytes.copyOfRange(1234, bytes.size)).setResponseCode(206)
                .setHeader("Content-Range", "bytes 1234-${bytes.size - 1}/${bytes.size}"))
            server.enqueue(response())
            val states = mutableListOf<TransferProgress>()
            downloader().fetch(resource, file, AtomicBoolean(false), states::add)
            assertTrue(states.any { it.error.contains("SHA-256") })
            assertArrayEquals(bytes, file.readBytes())
        }
    }

    @Test fun pauseDuringRangeRecoveryDoesNotIssueTheSecondRequest() {
        server().use { server ->
            val file = output(); val resource = spec(server.endpoint("/file")); seedPartial(file, resource)
            server.enqueue(MockResponse().setResponseCode(416))
            val cancel = AtomicBoolean(false)
            try {
                downloader().fetch(resource, file, cancel) { if (it.state == "retrying") cancel.set(true) }
                fail("Expected pause")
            } catch (_: DownloadPaused) { }
            assertEquals(1, server.requestCount)
            assertArrayEquals(bytes.copyOf(1234), File(file.path + ".part").readBytes())
        }
    }

    @Test fun networkPolicyIsRecheckedBeforeTheRecoveryRequest() {
        server().use { server ->
            val file = output(); val resource = spec(server.endpoint("/file")); seedPartial(file, resource)
            server.enqueue(MockResponse().setResponseCode(416))
            val checks = AtomicInteger()
            val transfer = VerifiedDownloader(allowInsecureForTests = true, clientProvider = {
                if (checks.incrementAndGet() > 1) throw DownloadPaused() else it
            })
            try { transfer.fetch(resource, file, AtomicBoolean(false)) {}; fail("Expected policy pause") }
            catch (_: DownloadPaused) { }
            assertEquals(2, checks.get()); assertEquals(1, server.requestCount)
            assertArrayEquals(bytes.copyOf(1234), File(file.path + ".part").readBytes())
        }
    }
}

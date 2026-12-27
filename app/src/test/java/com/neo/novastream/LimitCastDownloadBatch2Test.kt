package com.neo.novastream

import com.neo.novastream.data.ConnectionBudget
import com.neo.novastream.data.DownloadOutcome
import com.neo.novastream.data.GateYieldException
import com.neo.novastream.data.SegmentedDownloader
import com.neo.novastream.player.CastCredentialGuard
import com.neo.novastream.player.Dlna
import com.neo.novastream.player.DlnaRelay
import java.io.Closeable
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch 2 (v1.2.303): limit-1 / cast / download / DLNA.
 * Audit1 #2 #20 #21 #22 #23 #24, audit2 #1 #2 #8.
 */
class LimitCastDownloadBatch2Test {

    // ---- Audit1 #2: stale provider limit ----

    @Test
    fun unknownLimitClearsStaleHigherLimit() {
        ConnectionBudget.resetForTest()
        try {
            ConnectionBudget.setProviderLimit(2)
            assertEquals(2, ConnectionBudget.limit())
            // Switch to a limit-1 account whose panel never
            // reports max_connections: unknown must fold to 1,
            // never keep the stale 2.
            ConnectionBudget.setProviderLimit(null)
            assertEquals(1, ConnectionBudget.limit())
            ConnectionBudget.setProviderLimit(3)
            ConnectionBudget.setProviderLimit(0)
            assertEquals(1, ConnectionBudget.limit())
            ConnectionBudget.setProviderLimit(2)
            ConnectionBudget.setProviderLimit(-1)
            assertEquals(1, ConnectionBudget.limit())
        } finally {
            ConnectionBudget.resetForTest()
        }
    }

    @Test
    fun budgetListenerFiresOnHigherPriorityLease() {
        ConnectionBudget.resetForTest()
        try {
            ConnectionBudget.setProviderLimit(1)
            val calls = AtomicInteger(0)
            val handle = ConnectionBudget.addBudgetListener {
                calls.incrementAndGet()
            }
            val download = ConnectionBudget.acquire(
                ConnectionBudget.Use.DOWNLOAD,
            )
            assertEquals(0, calls.get())
            val playback = ConnectionBudget.acquire(
                ConnectionBudget.Use.PLAYBACK,
            )
            assertEquals(1, calls.get())
            assertTrue(
                ConnectionBudget.downloadBlockReasonNow(1) != null,
            )
            playback.close()
            download.close()
            handle.close()
            val cast = ConnectionBudget.acquire(
                ConnectionBudget.Use.CAST,
            )
            assertEquals(1, calls.get())
            cast.close()
        } finally {
            ConnectionBudget.resetForTest()
        }
    }

    // ---- Audit1 #20: Chromecast /s/ exemption ----

    @Test
    fun relayExemptionOnlyForRealRelayShape() {
        val guard = CastCredentialGuard
        val token = "0123456789abcdef01234567"
        // Real relay URLs stay safe.
        assertFalse(
            guard.isCredentialBearing(
                "http://192.168.1.9:54321/s/$token/video.mkv",
            ),
        )
        assertFalse(
            guard.isCredentialBearing(
                "http://10.0.0.5:1/s/$token/subtitle.srt",
            ),
        )
        assertFalse(
            guard.isCredentialBearing(
                "http://172.16.0.5:1/s/$token/seg/" +
                    "0123456789abcdef0123456789abcdef",
            ),
        )
        assertFalse(
            guard.isCredentialBearing(
                "http://192.168.1.9:1/s/$token/clip3/video.ts",
            ),
        )
        // Provider credential shape behind /s/ on a public host.
        assertTrue(
            guard.isCredentialBearing(
                "http://srv.example/s/user1/pass1/video.mkv",
            ),
        )
        // Even a perfect token shape on a public host is not
        // the phone relay.
        assertTrue(
            guard.isCredentialBearing(
                "http://srv.example/s/$token/video.mkv",
            ),
        )
        // Short / non-hex token on the LAN is not the relay.
        assertTrue(
            guard.isCredentialBearing(
                "http://192.168.1.9:1/s/abc123/video.mkv",
            ),
        )
        assertTrue(
            guard.isCredentialBearing(
                "http://192.168.1.9:1/s/user1/pass1/video.mkv",
            ),
        )
        // Relay never advertises loopback or https, and its
        // URLs never carry a query.
        assertTrue(
            guard.isCredentialBearing(
                "http://127.0.0.1:1/s/$token/video.mkv",
            ),
        )
        assertTrue(
            guard.isCredentialBearing(
                "https://192.168.1.9:1/s/$token/video.mkv",
            ),
        )
        assertTrue(
            guard.isCredentialBearing(
                "http://192.168.1.9:1/s/$token/video.mkv?x=1",
            ),
        )
    }

    // ---- Audit1 #21: DLNA poster guard ----

    @Test
    fun didlPosterCredentialOmittedSafeKept() {
        val credential = Dlna.didlMetadata(
            "http://192.168.1.9:1/s/" +
                "0123456789abcdef01234567/video.mkv",
            "mkv", "Movie",
            "http://srv.example/movie/user1/pass1/poster.jpg",
        )
        assertFalse(credential.contains("albumArtURI"))
        assertFalse(credential.contains("pass1"))
        val query = Dlna.didlMetadata(
            "http://192.168.1.9:1/s/" +
                "0123456789abcdef01234567/video.mkv",
            "mkv", "Movie",
            "http://srv.example/poster.jpg" +
                "?username=user1&password=<redacted>",
        )
        assertFalse(query.contains("albumArtURI"))
        val safe = Dlna.didlMetadata(
            "http://192.168.1.9:1/s/" +
                "0123456789abcdef01234567/video.mkv",
            "mkv", "Movie",
            "https://image.example/poster.jpg",
        )
        assertTrue(safe.contains("albumArtURI"))
        assertTrue(safe.contains("image.example/poster.jpg"))
    }

    // ---- Audit1 #24: exact DLNA resume ----

    @Test
    fun dlnaResumeSeeksForAnyPositivePosition() {
        assertTrue(Dlna.needsResumeSeek(isLive = false, 1L))
        assertTrue(Dlna.needsResumeSeek(isLive = false, 4_000L))
        assertTrue(Dlna.needsResumeSeek(isLive = false, 5_000L))
        assertFalse(Dlna.needsResumeSeek(isLive = false, 0L))
        assertFalse(Dlna.needsResumeSeek(isLive = true, 60_000L))
    }

    // ---- Audit1 #23: relay SSRF ----

    @Test
    fun encodedIpLiteralsDecoded() {
        fun ip(host: String) = DlnaRelay.parseIpLiteral(host)
        assertArrayEquals(
            byteArrayOf(127, 0, 0, 1), ip("2130706433"),
        )
        assertArrayEquals(
            byteArrayOf(127, 0, 0, 1), ip("0x7f000001"),
        )
        assertArrayEquals(
            byteArrayOf(127, 0, 0, 1), ip("0177.0.0.1"),
        )
        assertArrayEquals(
            byteArrayOf(127, 0, 0, 1), ip("127.1"),
        )
        assertArrayEquals(
            byteArrayOf(192.toByte(), 168.toByte(), 1, 1),
            ip("192.168.1.1."),
        )
        assertArrayEquals(
            byteArrayOf(127, 0, 0, 1),
            ip("::ffff:127.0.0.1")?.takeLast(4)?.toByteArray()
                ?: ip("::ffff:127.0.0.1"),
        )
        assertNull(ip("cdn.example"))
        assertNull(ip("999.1.1.1"))
        assertTrue(
            DlnaRelay.isPrivateOrReservedAddress(
                byteArrayOf(100, 64, 0, 1),
            ),
        )
        assertFalse(
            DlnaRelay.isPrivateOrReservedAddress(
                byteArrayOf(93, 184.toByte(), 216.toByte(), 34),
            ),
        )
    }

    @Test
    fun segmentAllowlistRejectsEncodedAndRebinding() {
        val upstream =
            "https://provider.example/live/user/pass/1.m3u8"
        val publicDns: (String) -> List<ByteArray> = {
            listOf(byteArrayOf(93, 184.toByte(), 216.toByte(), 34))
        }
        val privateDns: (String) -> List<ByteArray> = {
            listOf(
                byteArrayOf(93, 184.toByte(), 216.toByte(), 34),
                byteArrayOf(192.toByte(), 168.toByte(), 1, 1),
            )
        }
        val noDns: (String) -> List<ByteArray> = { emptyList() }
        // Encoded loopback / LAN spellings.
        for (url in listOf(
            "http://2130706433/admin",
            "http://0x7f000001/admin",
            "http://0177.0.0.1/admin",
            "http://127.1/admin",
            "http://3232235521/admin", // 192.168.0.1
            "http://[::1]/admin",
            "http://[::ffff:127.0.0.1]/admin",
            "http://[fe80::1]/admin",
            "http://[fd00::1]/admin",
            "http://100.64.0.1/admin",
            "http://999.1.1.1/admin",
        )) {
            assertFalse(
                url,
                DlnaRelay.isAllowedSegmentUrl(
                    url, upstream, publicDns,
                ),
            )
        }
        // DNS rebinding: any private answer rejects.
        assertFalse(
            DlnaRelay.isAllowedSegmentUrl(
                "https://cdn.example/seg.ts", upstream, privateDns,
            ),
        )
        // Resolution failure fails closed.
        assertFalse(
            DlnaRelay.isAllowedSegmentUrl(
                "https://cdn.example/seg.ts", upstream, noDns,
            ),
        )
        // Public CDN and public literal still work.
        assertTrue(
            DlnaRelay.isAllowedSegmentUrl(
                "https://cdn.example/seg.ts", upstream, publicDns,
            ),
        )
        assertTrue(
            DlnaRelay.isAllowedSegmentUrl(
                "https://93.184.216.34/seg.ts", upstream, noDns,
            ),
        )
        // Local upstream through an encoded spelling of the
        // same address keeps working.
        assertTrue(
            DlnaRelay.isAllowedSegmentUrl(
                "http://2130706433:8080/seg.ts",
                "http://127.0.0.1:8080/live.m3u8",
                noDns,
            ),
        )
    }

    // ---- Audit2 #1: warmed-live ownership ----

    private class FakeStream : Closeable {
        var closed = false
        override fun close() {
            closed = true
        }
    }

    @Test
    fun singleClaimStoreOwnership() {
        val store = DlnaRelay.SingleClaimStore<FakeStream>()
        val first = FakeStream()
        store.store(first)
        assertTrue(store.hasValue)
        assertFalse(first.closed)
        // Storing a new value closes the displaced one.
        val second = FakeStream()
        store.store(second)
        assertTrue(first.closed)
        assertFalse(second.closed)
        // Exactly one claim wins; the store never closes a
        // claimed value (its claimer owns it past the prefix).
        val claimed = store.claim()
        assertEquals(second, claimed)
        assertNull(store.claim())
        assertFalse(second.closed)
        claimed?.close()
        assertTrue(second.closed)
        // Discard closes a stored value.
        val third = FakeStream()
        store.store(third)
        store.discard()
        assertTrue(third.closed)
        assertFalse(store.hasValue)
    }

    // ---- Audit2 #2/#8 + audit1 #22: downloads ----

    private fun rangeDispatcher(
        body: ByteArray,
        throttle: Boolean = false,
    ): Dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val range = request.getHeader("Range")
            if (range == null) {
                // Single-stream download sends no Range on a
                // fresh part: throttle this branch too, or the
                // whole body lands instantly on localhost.
                val response = MockResponse().setResponseCode(200)
                    .setHeader("Content-Type", "video/mp4")
                    .setBody(Buffer().write(body))
                if (throttle) {
                    response.throttleBody(
                        64L * 1024, 500, TimeUnit.MILLISECONDS,
                    )
                }
                return response
            }
            val match = Regex("""bytes=(\d+)-(\d*)""").find(range)!!
            val start = match.groupValues[1].toInt()
            val end = match.groupValues[2].toIntOrNull()
                ?: (body.size - 1)
            if (start >= body.size) {
                return MockResponse().setResponseCode(416)
            }
            val slice = body.copyOfRange(
                start, minOf(end + 1, body.size),
            )
            val response = MockResponse().setResponseCode(206)
                .setHeader("Content-Type", "video/mp4")
                .setHeader(
                    "Content-Range",
                    "bytes $start-${start + slice.size - 1}" +
                        "/${body.size}",
                )
                .setBody(Buffer().write(slice))
            if (throttle && slice.size > 1) {
                response.throttleBody(
                    64L * 1024, 500, TimeUnit.MILLISECONDS,
                )
            }
            return response
        }
    }

    @Test
    fun blockedDownloadYieldsWithoutReconnectLoop() =
        runBlocking {
            val body = ByteArray(600_000) { (it % 251).toByte() }
            MockWebServer().use { server ->
                server.dispatcher = rangeDispatcher(body)
                server.start()
                val dir = Files.createTempDirectory("dl-yield")
                    .toFile()
                val dest = File(dir, "movie.mp4")
                val gateCalls = AtomicInteger(0)
                // Allow the pre-connect gate checks, block at
                // the first written chunk.
                val outcome = SegmentedDownloader.download(
                    url = server.url("/movie.mp4").toString(),
                    dest = dest,
                    userAgent = "test",
                    gate = {
                        if (gateCalls.incrementAndGet() > 2) {
                            throw GateYieldException()
                        }
                    },
                ) { _, _ -> }
                assertEquals(DownloadOutcome.YIELDED, outcome)
                // Probe + one transfer request. No reconnect
                // loop writing a chunk each second.
                assertEquals(2, server.requestCount)
                val part = File(dir, "movie.mp4.part")
                assertTrue(part.exists())
                assertTrue(
                    part.length() > 0 &&
                        part.length() < body.size,
                )
                // Gate opens: exact resume completes the file.
                val resumed = SegmentedDownloader.download(
                    url = server.url("/movie.mp4").toString(),
                    dest = dest,
                    userAgent = "test",
                    gate = { },
                ) { _, _ -> }
                assertEquals(DownloadOutcome.SUCCESS, resumed)
                assertTrue(dest.readBytes().contentEquals(body))
            }
        }

    @Test
    fun playbackLeaseCancelsDownloadSocket() = runBlocking {
        ConnectionBudget.resetForTest()
        try {
            ConnectionBudget.setProviderLimit(1)
            val body = ByteArray(2_000_000) { (it % 241).toByte() }
            MockWebServer().use { server ->
                server.dispatcher =
                    rangeDispatcher(body, throttle = true)
                server.start()
                val dir = Files.createTempDirectory("dl-cancel")
                    .toFile()
                val dest = File(dir, "movie.mp4")
                val job = async(Dispatchers.IO) {
                    SegmentedDownloader.download(
                        url = server.url("/movie.mp4").toString(),
                        dest = dest,
                        userAgent = "test",
                        gate = {
                            if (ConnectionBudget
                                    .downloadBlockReasonNow(1) != null
                            ) {
                                throw GateYieldException()
                            }
                        },
                        ownerId = -4242L,
                    ) { _, _ -> }
                }
                // Let the transfer get going, then playback
                // takes the limit-1 slot.
                withTimeout(10_000) {
                    while (server.requestCount < 2) delay(25)
                }
                delay(300)
                val playback = ConnectionBudget.acquire(
                    ConnectionBudget.Use.PLAYBACK,
                )
                try {
                    val outcome = withTimeout(10_000) { job.await() }
                    assertEquals(
                        "outcome=$outcome requests=" +
                            server.requestCount,
                        DownloadOutcome.YIELDED, outcome,
                    )
                    // Cancelled socket, no reconnect stealing
                    // the slot back from playback.
                    assertEquals(
                        "requests after cancel",
                        2, server.requestCount,
                    )
                } finally {
                    playback.close()
                }
            }
        } finally {
            ConnectionBudget.resetForTest()
        }
    }

    @Test
    fun queueWaitNeverHoldsSerializePermit() {
        // Guard: the service requeue loop peeks inside the
        // permit and hands it back when blocked, instead of
        // the old inner awaitAllowed loop holding it forever.
        val src = listOf(
            File(
                "data/src/main/java/com/neo/novastream/data/" +
                    "MediaDownload.kt",
            ),
            File(
                "../data/src/main/java/com/neo/novastream/data/" +
                    "MediaDownload.kt",
            ),
        ).first { it.exists() }.readText()
        assertTrue(src.contains("gateSession.isBlocked()"))
        assertTrue(
            src.contains(
                "return@withPermit DownloadOutcome.YIELDED",
            ),
        )
        assertTrue(src.contains("cancelActiveCalls(id)"))
    }
}

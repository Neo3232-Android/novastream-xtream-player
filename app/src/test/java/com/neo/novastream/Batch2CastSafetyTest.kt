package com.neo.novastream

import com.neo.novastream.data.BridgeSync
import com.neo.novastream.data.CredentialUrls
import com.neo.novastream.player.CastCredentialGuard
import com.neo.novastream.player.CastStartDecision
import com.neo.novastream.player.DlnaRelay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch2 cast safety (v1.2.397 candidate): bare Xtream
 * credential shape, relay call registry, cast start/paused
 * decisions. Behaviour tests only — no source-text asserts.
 */
class Batch2CastSafetyTest {

    // ---- Bare Xtream /USER/PASS/id.ext ----

    @Test fun bareXtreamUrlDetectedAsCredential() {
        assertTrue(
            CredentialUrls.hasCredentials(
                "http://srv.example/user1/pass1/12345.ts",
            ),
        )
        assertTrue(
            CredentialUrls.hasCredentials(
                "http://srv.example/user1/pass1/987.mkv",
            ),
        )
        // Provider prefix before the credential pair.
        assertTrue(
            CredentialUrls.hasCredentials(
                "http://srv.example/pre/user1/pass1/12345.m3u8",
            ),
        )
        // No extension, numeric id.
        assertTrue(
            CredentialUrls.hasCredentials(
                "http://srv.example/user1/pass1/12345",
            ),
        )
        // Typed shape still detected.
        assertTrue(
            CredentialUrls.hasCredentials(
                "http://srv.example/live/user1/pass1/12345.ts",
            ),
        )
    }

    @Test fun plainUrlsNotFlaggedAsBareXtream() {
        assertFalse(
            CredentialUrls.hasCredentials(
                "http://cdn.example/folder/movie.mp4",
            ),
        )
        assertFalse(
            CredentialUrls.hasCredentials(
                "https://image.tmdb.org/t/p/w500/abc.jpg",
            ),
        )
        assertFalse(
            CredentialUrls.hasCredentials(
                "http://cdn.example/poster.jpg",
            ),
        )
        assertFalse(
            CredentialUrls.hasCredentials(
                "http://cdn.example/a/b/trailer.mp4",
            ),
        )
    }

    @Test fun bareXtreamRedactionMasksLoginKeepsFile() {
        val redacted = CredentialUrls.redact(
            "http://srv.example/user1/pass1/12345.ts",
        )
        assertFalse("user1" in redacted)
        assertFalse("pass1" in redacted)
        assertEquals(
            "http://srv.example/***/***/12345.ts",
            redacted,
        )
        val prefixed = CredentialUrls.redact(
            "http://srv.example/pre/user1/pass1/12345.ts?x=1",
        )
        assertFalse("user1" in prefixed)
        assertFalse("pass1" in prefixed)
        assertTrue("/pre/***/***/12345.ts" in prefixed)
    }

    @Test fun castGuardRoutesBareXtreamThroughRelayOrConsent() {
        val bare = "http://srv.example/user1/pass1/12345.ts"
        assertTrue(CastCredentialGuard.isCredentialBearing(bare))
        // No relay: never direct without explicit consent.
        assertEquals(
            CastCredentialGuard.Route.NEEDS_CONSENT,
            CastCredentialGuard.route(bare, "", false),
        )
        // Relay available: relay route.
        assertEquals(
            CastCredentialGuard.Route.RELAY,
            CastCredentialGuard.route(
                bare,
                "http://192.168.1.9:1/s/" +
                    "0123456789abcdef01234567/video.ts",
                false,
            ),
        )
        // Bare-art poster aux URL is dropped, safe art kept.
        assertEquals(
            "",
            CastCredentialGuard.safeAuxUrl(
                "http://srv.example/user1/pass1/123.jpg",
            ),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w500/abc.jpg",
            CastCredentialGuard.safeAuxUrl(
                "https://image.tmdb.org/t/p/w500/abc.jpg",
            ),
        )
    }

    @Test fun bridgeSyncArtworkRejectsBareXtream() {
        assertEquals(
            "",
            BridgeSync.sanitizeArtUrl(
                "http://srv.example/user1/pass1/12345.ts",
            ),
        )
        assertEquals(
            "",
            BridgeSync.sanitizeArtUrl(
                "http://srv.example/user1/pass1/123.jpg",
            ),
        )
        assertTrue(
            BridgeSync.sanitizeArtUrl(
                "https://image.tmdb.org/t/p/w500/abc.jpg",
            ).isNotBlank(),
        )
    }

    // ---- Relay call registry ----

    private class FakeCall(val name: String) {
        var cancelled = false
    }

    @Test fun relayRegistryUnregisterFreesCap() {
        val registry = DlnaRelay.RelayCallRegistry<FakeCall>(
            cap = 4,
        ) { it.cancelled = true }
        val playing = FakeCall("playing")
        registry.register(playing, protectedStream = true)
        // Many completed TV requests: each unregisters, so the
        // playing stream is never the eviction victim.
        repeat(10) { i ->
            val done = FakeCall("done$i")
            registry.register(done, protectedStream = true)
            registry.unregister(done)
        }
        assertFalse(playing.cancelled)
        assertTrue(playing in registry)
        assertEquals(1, registry.size)
    }

    @Test fun relayRegistryNeverEvictsPlayingStream() {
        val registry = DlnaRelay.RelayCallRegistry<FakeCall>(
            cap = 4,
        ) { it.cancelled = true }
        val playing = FakeCall("playing")
        registry.register(playing, protectedStream = true)
        val streams = (1..6).map { FakeCall("stream$it") }
        streams.forEach {
            registry.register(it, protectedStream = true)
        }
        // Over cap, but no stream was cancelled to get there.
        assertFalse(playing.cancelled)
        assertTrue(streams.none { it.cancelled })
        assertTrue(playing in registry)
    }

    @Test fun relayRegistryEvictsOldestAuxOnly() {
        val registry = DlnaRelay.RelayCallRegistry<FakeCall>(
            cap = 4,
        ) { it.cancelled = true }
        val playing = FakeCall("playing")
        registry.register(playing, protectedStream = true)
        val probes = (1..3).map { FakeCall("probe$it") }
        probes.forEach {
            registry.register(it, protectedStream = false)
        }
        val extra = FakeCall("extra")
        registry.register(extra, protectedStream = false)
        // Oldest aux evicted; playing stream and the new call
        // untouched.
        assertTrue(probes[0].cancelled)
        assertFalse(probes[1].cancelled)
        assertFalse(playing.cancelled)
        assertFalse(extra.cancelled)
        assertEquals(4, registry.size)
    }

    @Test fun relayRegistryCancelAllClears() {
        val registry = DlnaRelay.RelayCallRegistry<FakeCall>(
            cap = 4,
        ) { it.cancelled = true }
        val a = FakeCall("a")
        val b = FakeCall("b")
        registry.register(a, protectedStream = true)
        registry.register(b, protectedStream = false)
        registry.cancelAll()
        assertTrue(a.cancelled)
        assertTrue(b.cancelled)
        assertEquals(0, registry.size)
    }

    // ---- Cast start position / paused failure ----

    @Test fun castStartUsesActualPositionNotStaleFurthest() {
        // Seeked back to 10 min; UI furthest was 40 min.
        assertEquals(
            600_000L,
            CastStartDecision.startPositionMs(
                tvPositionMs = null,
                playerReady = true,
                playerPositionMs = 600_000L,
                uiPositionMs = 2_400_000L,
                resumePositionMs = 2_400_000L,
            ),
        )
        // Seeked to the very start: 0 is the truth.
        assertEquals(
            0L,
            CastStartDecision.startPositionMs(
                tvPositionMs = null,
                playerReady = true,
                playerPositionMs = 0L,
                uiPositionMs = 2_400_000L,
                resumePositionMs = 2_400_000L,
            ),
        )
    }

    @Test fun castStartFallbacksBeforePlayerReady() {
        assertEquals(
            900_000L,
            CastStartDecision.startPositionMs(
                tvPositionMs = null,
                playerReady = false,
                playerPositionMs = 0L,
                uiPositionMs = 900_000L,
                resumePositionMs = 300_000L,
            ),
        )
        assertEquals(
            300_000L,
            CastStartDecision.startPositionMs(
                tvPositionMs = null,
                playerReady = false,
                playerPositionMs = 0L,
                uiPositionMs = 0L,
                resumePositionMs = 300_000L,
            ),
        )
    }

    @Test fun castStartTvPositionOutranksStoppedPhone() {
        assertEquals(
            1_200_000L,
            CastStartDecision.startPositionMs(
                tvPositionMs = 1_200_000L,
                playerReady = true,
                playerPositionMs = 2_400_000L,
                uiPositionMs = 2_400_000L,
                resumePositionMs = 0L,
            ),
        )
    }

    @Test fun castFailureResumesOnlyIfWasPlaying() {
        assertTrue(
            CastStartDecision.resumePhoneOnFailure(
                wasPlaying = true,
            ),
        )
        assertFalse(
            CastStartDecision.resumePhoneOnFailure(
                wasPlaying = false,
            ),
        )
    }
}

package com.neo.novastream

import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.LiveNowDismissals
import com.neo.novastream.data.SettingsRegistry
import com.neo.novastream.data.ViewerProfile
import com.neo.novastream.data.ViewerProfiles
import com.neo.novastream.data.ViewerSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home Live Now X dismiss, same as Continue Watching:
 * persistent per viewer + server profile, undo restores,
 * bounded, and carried by the viewer settings subset (never
 * leaked into global settings or another viewer's row).
 */
class LiveNowDismissTest {

    @Test fun dismissAndRestoreAreScopedAndIdempotent() {
        var keys = LiveNowDismissals.dismiss(emptyList(), "p1", "42")
        assertTrue(LiveNowDismissals.isDismissed(keys, "p1", "42"))
        // Same channel id on another server is a different channel.
        assertFalse(LiveNowDismissals.isDismissed(keys, "p2", "42"))
        assertFalse(LiveNowDismissals.isDismissed(keys, "p1", "43"))
        // Dismissing twice keeps one key.
        keys = LiveNowDismissals.dismiss(keys, "p1", "42")
        assertEquals(1, keys.size)
        // Undo restores; restoring again is a no-op.
        keys = LiveNowDismissals.restore(keys, "p1", "42")
        assertTrue(keys.isEmpty())
        assertTrue(
            LiveNowDismissals.restore(keys, "p1", "42").isEmpty(),
        )
    }

    @Test fun dismissalsAreBoundedOldestEvicted() {
        var keys = emptyList<String>()
        repeat(LiveNowDismissals.MAX + 5) { i ->
            keys = LiveNowDismissals.dismiss(keys, "p1", "$i")
        }
        assertEquals(LiveNowDismissals.MAX, keys.size)
        assertFalse(LiveNowDismissals.isDismissed(keys, "p1", "0"))
        assertTrue(
            LiveNowDismissals.isDismissed(
                keys, "p1", "${LiveNowDismissals.MAX + 4}",
            ),
        )
    }

    @Test fun sanitizeDropsMalformedAndCaps() {
        val cleaned = LiveNowDismissals.sanitize(
            listOf(
                "p1|LIVE_42", "junk", "p1|LIVE_", "|LIVE_7",
                "p1|LIVE_42", "  p1|LIVE_9  ",
            ),
        )
        assertEquals(
            listOf("p1|LIVE_42", "|LIVE_7", "p1|LIVE_9"), cleaned,
        )
    }

    @Test fun viewerSubsetCarriesDismissalsWithoutGlobalLeak() {
        val viewer = ViewerSettings(
            liveNowDismissedKeys = listOf("p1|LIVE_42"),
        )
        // Overlay: effective settings see the viewer's keys.
        val effective = viewer.applyTo(AppSettings())
        assertEquals(
            listOf("p1|LIVE_42"), effective.liveNowDismissedKeys,
        )
        // Capture back into the viewer subset.
        assertEquals(
            listOf("p1|LIVE_42"),
            ViewerSettings.from(effective).liveNowDismissedKeys,
        )
        // Persisted global settings keep the global base value:
        // one viewer's dismissals never become everyone's.
        val global = ViewerSettings.stripFrom(
            effective, AppSettings(),
        )
        assertTrue(global.liveNowDismissedKeys.isEmpty())
        // Registered as a viewer field for sync classification.
        assertTrue(
            "liveNowDismissedKeys" in SettingsRegistry.viewerFields,
        )
        assertEquals(
            SettingsRegistry.SyncClass.VIEWER,
            SettingsRegistry.classify("liveNowDismissedKeys"),
        )
    }

    @Test fun storedViewerDismissalsAreSanitized() {
        val viewer = ViewerProfile(
            id = "00000000-0000-0000-0000-000000000001",
            serverProfileId = "p1",
            name = "Viewer",
            settings = ViewerSettings(
                liveNowDismissedKeys =
                    listOf("p1|LIVE_42", "junk", "p1|LIVE_42"),
            ),
        )
        val cleaned = ViewerProfiles.sanitized(viewer)
        assertEquals(
            listOf("p1|LIVE_42"),
            cleaned?.settings?.liveNowDismissedKeys,
        )
    }
}

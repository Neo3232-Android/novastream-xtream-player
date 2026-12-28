package com.neo.novastream

import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.BufferProfile
import com.neo.novastream.data.FeaturedCardStyle
import com.neo.novastream.data.SettingsRegistry
import com.neo.novastream.data.PlaybackTuning
import com.neo.novastream.data.Profile
import com.neo.novastream.data.StreamFormat
import com.neo.novastream.data.XtreamApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSettingsTest {
    @Test fun nebulaSilkIsDefaultDesignTheme() {
        // New installs / settings without a stored choice: Nebula Silk.
        assertEquals("Nebula Silk", AppSettings().designTheme)
        // An explicit stored choice is preserved, never migrated away.
        assertEquals("Aurora", AppSettings(designTheme = "Aurora").designTheme)
        assertEquals("Classic", AppSettings(designTheme = "Classic").designTheme)
    }

    @Test fun classicFeaturedIsDefaultAndTiltedIsOption() {
        assertEquals(
            FeaturedCardStyle.CLASSIC,
            AppSettings().featuredCardStyle,
        )
        assertEquals(
            FeaturedCardStyle.TILTED,
            AppSettings(
                featuredCardStyle = FeaturedCardStyle.TILTED,
            ).featuredCardStyle,
        )
        assertEquals(
            "appearance",
            SettingsRegistry.groupOf("featuredCardStyle"),
        )
    }

    @Test fun liveFormatChangesUrlExtension() {
        val p = Profile(id="p", name="p", server = "http://example.com:8080", username = "u")
        val hls = XtreamApi.liveUrl(p, "pw", "42", StreamFormat.HLS)
        val ts = XtreamApi.liveUrl(p, "pw", "42", StreamFormat.TS)
        assertTrue(hls.endsWith("/live/u/pw/42.m3u8"))
        assertTrue(ts.endsWith("/live/u/pw/42.ts"))
    }

    @Test fun bufferProfilesAllDifferent() {
        val low = PlaybackTuning.forProfile(BufferProfile.LOW)
        val def = PlaybackTuning.forProfile(BufferProfile.DEFAULT)
        val high = PlaybackTuning.forProfile(BufferProfile.HIGH)
        assertTrue(low.maxBufferMs < def.maxBufferMs)
        assertTrue(def.maxBufferMs < high.maxBufferMs)
        assertTrue(low.bufferForPlaybackMs < high.bufferForPlaybackMs)
    }

    @Test fun userAgentPresetsAllDifferent() {
        val uas = listOf("Streamora", "VLC", "ExoPlayer", "Smart TV")
            .map { AppSettings(userAgentPreset = it).effectiveUserAgent() }
        assertEquals(uas.size, uas.toSet().size)
        assertTrue(uas[1].contains("VLC"))
        assertTrue(uas[2].contains("ExoPlayer"))
        assertTrue(uas[3].contains("SMART-TV"))
        assertNotEquals(
            AppSettings(userAgentPreset = "Custom", userAgentCustom = "MyAgent/1")
                .effectiveUserAgent(),
            uas[0],
        )
    }
}

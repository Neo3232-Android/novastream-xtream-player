package com.neo.novastream

import com.neo.novastream.data.AdultFilter
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.Updater
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.player.Dlna
import com.neo.novastream.ui.NovaColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditFixTest {
    @Test fun updaterRejectsWindowsTagAndForeignUrl() {
        val body = """
        [{"tag_name":"windows-v2.9.0","draft":false,"prerelease":false,
          "assets":[{"name":"Streamora.apk","size":1,
            "browser_download_url":"https://github.com/x/y/Streamora.apk"}]},
         {"tag_name":"v1.2.76","draft":false,"prerelease":false,
          "assets":[{"name":"Streamora.apk","size":1,
            "browser_download_url":"https://evil.example/Streamora.apk"}]}]
        """.trimIndent()
        assertTrue(Updater.parseReleases(body).isEmpty())
    }

    @Test fun dlnaOnlyPrivateLan() {
        assertTrue(Dlna.isPrivateLanUrl("http://192.168.1.5:9197/desc.xml"))
        assertTrue(Dlna.isPrivateLanUrl("http://10.0.0.2/desc.xml"))
        assertFalse(Dlna.isPrivateLanUrl("http://8.8.8.8/desc.xml"))
        assertFalse(Dlna.isPrivateLanUrl("http://evil.example/desc.xml"))
    }

    @Test fun adultFlagAndGenreAmpersand() {
        val item = StreamItem(
            id = "1", name = "Innocent Title", type = ContentType.VOD,
            isAdult = true,
        )
        assertTrue(AdultFilter.isAdult(item))
        assertEquals(
            listOf("Action", "Adventure"),
            CatalogQuery.splitGenres("Action & Adventure"),
        )
    }

    @Test fun watchTogetherDriftHalfSecond() {
        assertEquals(
            WatchTogether.SyncAction.HARD_SEEK,
            WatchTogether.syncDecision(1000, true, 1700, true),
        )
        assertEquals(
            WatchTogether.SyncAction.NONE,
            WatchTogether.syncDecision(1000, true, 1400, true),
        )
    }

    @Test fun themeReapplyDoesNotRewriteBrushes() {
        NovaColors.applyTheme("indigo", "Nova")
        val rim = NovaColors.auroraRim
        val accent = NovaColors.accentGradient
        NovaColors.applyTheme("indigo", "Nova")
        assertSame(rim, NovaColors.auroraRim)
        assertSame(accent, NovaColors.accentGradient)
    }
}

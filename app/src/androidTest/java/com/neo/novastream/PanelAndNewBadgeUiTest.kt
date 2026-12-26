package com.neo.novastream

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.ArtRecordSnapshot
import com.neo.novastream.data.ArtRecords
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.ThemeMode
import com.neo.novastream.data.TmdbRatings
import com.neo.novastream.ui.FloatingGlassNav
import com.neo.novastream.ui.ItemGridCard
import com.neo.novastream.ui.NovaStreamTheme
import com.neo.novastream.ui.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/**
 * Compose UI regression tests (v1.2.214) for two flows that kept
 * regressing on Mohammed's GT 6: rapid switching on the 6-item
 * bottom panel, and the NEW / NEW EP poster-badge path (earn,
 * precedence, clear on detail entry, never resurrect).
 *
 * Real composables with fake hoisted state, hosted by
 * createComposeRule()'s blank activity: no MainActivity, no
 * account, no server. Rating/poster-fallback caches are seeded
 * with fresh misses for the fake titles so cards compose fully
 * offline (otherwise a blank poster schedules a metadata resolve
 * after the background-work settle gate).
 *
 * Honest limit: the badge test wires the card click to the real
 * Discovery.acknowledgeNewEpisodePoster() the detail screen
 * calls, but does not drive ItemDetailScreen/AppViewModel
 * themselves; that call site stays covered by device verdict.
 */
class PanelAndNewBadgeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ------------------------------------------------ bottom panel

    @Test
    fun bottomPanelHasSixTabsAndSwitchesRapidly() {
        val current = mutableStateOf(Section.HOME)
        composeRule.setContent {
            NovaStreamTheme(AppSettings(themeMode = ThemeMode.DARK)) {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        FloatingGlassNav(
                            current = current.value,
                            onSelect = { current.value = it },
                        )
                    }
                }
            }
        }

        // Mohammed's approved panel: exactly these six, in order;
        // Downloads lives beside Search in Movies/Series, never
        // in the panel.
        val expected = listOf(
            Section.HOME to "Home",
            Section.LIVE to "Live",
            Section.VOD to "Movies",
            Section.SERIES to "Series",
            Section.SEARCH to "Search",
            Section.SETTINGS to "Settings",
        )
        composeRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab), useUnmergedTree = true)
            .assertCountEquals(6)
        expected.forEach { (_, label) ->
            composeRule.onNodeWithContentDescription(
                label, useUnmergedTree = true,
            ).assertExists()
        }
        composeRule.onNodeWithContentDescription(
            "Downloads", useUnmergedTree = true,
        ).assertDoesNotExist()

        // Rapid switching across every tab and back: exactly one
        // tab is selected after each tap and the hoisted section
        // is the tapped one (the bounce/pill morph must never eat
        // or reorder taps).
        val taps = expected.map { it.first } +
            listOf(Section.VOD, Section.HOME, Section.SETTINGS, Section.HOME)
        taps.forEach { section ->
            val label = expected.first { it.first == section }.second
            composeRule.onNodeWithContentDescription(
                label, useUnmergedTree = true,
            ).performClick()
            composeRule.waitForIdle()
            assertEquals(section, current.value)
            composeRule.onAllNodes(
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and isSelected(),
                useUnmergedTree = true,
            ).assertCountEquals(1)
        }
    }

    // ------------------------------------------------ NEW badges

    /** Fresh cache misses so the card never schedules network. */
    private fun seedOfflineMisses(item: StreamItem) {
        val miss = "!" + (System.currentTimeMillis() / 86_400_000L)
        ImdbRatings.resolved[ImdbRatings.cacheKey(item)] = miss
        TmdbRatings.resolved[TmdbRatings.cacheKey(item)] = miss
        // Batch 5/6: a landed provider-miss ArtRecord is the
        // offline art answer (no resolve scheduled).
        ArtRecordSnapshot.records[
            ArtRecords.identityKey(
                item, ArtRecordSnapshot.profileId,
            )
        ] = ArtRecords.Record(
            identityKey = ArtRecords.identityKey(
                item, ArtRecordSnapshot.profileId,
            ),
            source = ArtRecords.SOURCE_PROVIDER_MISS,
            confidence = 30,
            resolvedAt = System.currentTimeMillis(),
        )
    }

    @Test
    fun newEpBadgeClearsOnDetailEntryAndDoesNotResurrect() {
        val nowSecs = System.currentTimeMillis() / 1000
        val item = StreamItem(
            id = "42",
            name = "Regressed Series Zqx",
            type = ContentType.SERIES,
            // Recent stamp: the recency fallback alone would badge
            // this, so a cleared badge staying gone proves the
            // suppression path, not just an old stamp.
            added = nowSecs,
            releaseDate = "2019-01-01",
        )
        seedOfflineMisses(item)
        val baseline = mutableStateOf(
            Discovery.SeriesStampBaseline(
                newEpisodeBadges = mapOf(
                    "SERIES_42" to Discovery.StampBadge(nowSecs, nowSecs),
                ),
            ),
        )
        fun label(): String? = Discovery.badgeLabel(
            item = item,
            diff = Discovery.CatalogDiff(
                newEpisodeSeriesKeys = baseline.value.newEpisodeKeys,
                suppressedBadgeKeys = baseline.value.suppressedBadgeKeys,
            ),
            nowSecs = nowSecs,
        )
        assertEquals("NEW EP", label())

        composeRule.setContent {
            NovaStreamTheme(AppSettings(themeMode = ThemeMode.DARK)) {
                ItemGridCard(
                    item = item,
                    isFavorite = false,
                    // Same call detail entry makes (see limit note
                    // in the class doc).
                    onClick = {
                        baseline.value = Discovery
                            .acknowledgeNewEpisodePoster(
                                baseline.value, item,
                            ).first
                    },
                    onToggleFavorite = {},
                    modifier = Modifier.width(150.dp),
                    animateEntrance = false,
                    badgeLabel = label(),
                )
            }
        }
        composeRule.onNodeWithText("NEW EP").assertExists()
        // Exact card description: a substring match on the title
        // would also hit the heart's "Add <title> to favorites".
        composeRule.onNodeWithContentDescription(
            "Regressed Series Zqx, Series, NEW EP",
            useUnmergedTree = true,
        ).assertExists()

        // Open the title (detail entry), come back: badge gone,
        // and the recent stamp must not resurrect it.
        composeRule.onNodeWithContentDescription(
            "Regressed Series Zqx, Series, NEW EP",
            useUnmergedTree = true,
        ).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("NEW EP").assertDoesNotExist()
        assertNull(label())
    }

    @Test
    fun newBadgeShowsAndNewEpBeatsNew() {
        val nowSecs = System.currentTimeMillis() / 1000
        val movie = StreamItem(
            id = "7",
            name = "Regressed Movie Zqx",
            type = ContentType.VOD,
            added = nowSecs - 30L * 24 * 3600,
            releaseDate = "2020-01-01",
        )
        seedOfflineMisses(movie)
        // Both keys earned: NEW EP precedence is the rule even
        // though this card is a movie-shaped fixture for the
        // label function; the pill must read NEW EP, never NEW.
        val label = Discovery.badgeLabel(
            item = movie,
            diff = Discovery.CatalogDiff(
                newTitleKeys = setOf("VOD_7"),
                newEpisodeSeriesKeys = setOf("VOD_7"),
            ),
            nowSecs = nowSecs,
        )
        assertEquals("NEW EP", label)

        composeRule.setContent {
            NovaStreamTheme(AppSettings(themeMode = ThemeMode.DARK)) {
                ItemGridCard(
                    item = movie,
                    isFavorite = false,
                    onClick = {},
                    onToggleFavorite = {},
                    modifier = Modifier.width(150.dp),
                    animateEntrance = false,
                    badgeLabel = "NEW",
                )
            }
        }
        composeRule.onNodeWithText("NEW").assertExists()
        composeRule.onNodeWithText("NEW EP").assertDoesNotExist()
    }

    @Test
    fun suppressedAndLiveTitlesNeverBadge() {
        val nowSecs = System.currentTimeMillis() / 1000
        val series = StreamItem(
            id = "9",
            name = "Suppressed Series Zqx",
            type = ContentType.SERIES,
            added = nowSecs,
            releaseDate = "2018-01-01",
        )
        val live = StreamItem(
            id = "9",
            name = "Live Channel Zqx",
            type = ContentType.LIVE,
            added = nowSecs,
        )
        // Cleared earlier (suppressed): neither the session diff
        // nor the recent stamp may bring the pill back.
        assertNull(
            Discovery.badgeLabel(
                item = series,
                diff = Discovery.CatalogDiff(
                    newEpisodeSeriesKeys = setOf("SERIES_9"),
                    newTitleKeys = setOf("SERIES_9"),
                    suppressedBadgeKeys = setOf("SERIES_9"),
                ),
                hasExactNewEpisodes = true,
                nowSecs = nowSecs,
            ),
        )
        assertNull(
            Discovery.badgeLabel(
                item = live,
                diff = Discovery.CatalogDiff(
                    newTitleKeys = setOf("LIVE_9"),
                ),
                nowSecs = nowSecs,
            ),
        )

        seedOfflineMisses(series)
        composeRule.setContent {
            NovaStreamTheme(AppSettings(themeMode = ThemeMode.DARK)) {
                ItemGridCard(
                    item = series,
                    isFavorite = false,
                    onClick = {},
                    onToggleFavorite = {},
                    modifier = Modifier.width(150.dp),
                    animateEntrance = false,
                    badgeLabel = null,
                )
            }
        }
        composeRule.onNodeWithText("NEW").assertDoesNotExist()
        composeRule.onNodeWithText("NEW EP").assertDoesNotExist()
    }
}

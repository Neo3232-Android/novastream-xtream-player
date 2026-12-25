package com.neo.novastream

import com.neo.novastream.data.ContentType
import com.neo.novastream.ui.canonicalTypeMismatch
import com.neo.novastream.ui.detailArtCandidates
import com.neo.novastream.ui.detailHeroPredictedWideBanner
import com.neo.novastream.ui.stableHeroCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.172 wide detail hero banner: only wide-only art (a
 * landscape backdrop fallback with no portrait poster, e.g.
 * True Love in Disguise) gets the full-width banner below the
 * back button. Portrait titles keep the small centred poster.
 */
class DetailHeroArtTest {

    private fun predicted(
        icon: String = "",
        backdrop: String = "",
        fetchedPoster: String = "",
        fetchedBackdrop: String = "",
        fetchPending: Boolean = false,
        knownAspects: Map<String, Float> = emptyMap(),
    ): Boolean = detailHeroPredictedWideBanner(
        icon = icon,
        backdrop = backdrop,
        fetchedPoster = fetchedPoster,
        fetchedBackdrop = fetchedBackdrop,
        fetchPending = fetchPending,
        knownAspects = knownAspects,
    )

    @Test
    fun fetchedBackdropOnlyIsWideBanner() {
        // True Love in Disguise: no server poster, no fetched
        // portrait poster, only the wide TMDB backdrop.
        assertTrue(predicted(fetchedBackdrop = "https://img/backdrop.jpg"))
    }

    @Test
    fun serverBackdropOnlyIsWideBanner() {
        assertTrue(predicted(backdrop = "https://img/backdrop.jpg"))
    }

    @Test
    fun serverPosterStaysSmallPortrait() {
        assertFalse(
            predicted(
                icon = "https://img/poster.jpg",
                fetchedBackdrop = "https://img/backdrop.jpg",
            )
        )
    }

    @Test
    fun fetchedPosterBeatsBackdropAndStaysPortrait() {
        assertFalse(
            predicted(
                fetchedPoster = "https://img/poster.jpg",
                backdrop = "https://img/server-backdrop.jpg",
                fetchedBackdrop = "https://img/backdrop.jpg",
            )
        )
    }

    @Test
    fun knownWideAspectOfServerPosterIsBanner() {
        // Server "poster" that actually loaded landscape.
        assertTrue(
            predicted(
                icon = "https://img/wide.jpg",
                knownAspects = mapOf("https://img/wide.jpg" to 16f / 9f),
            )
        )
    }

    @Test
    fun knownPortraitAspectOfBackdropStaysSmall() {
        // A backdrop URL whose real art is not landscape must
        // not stretch into a banner.
        assertFalse(
            predicted(
                fetchedBackdrop = "https://img/square.jpg",
                knownAspects = mapOf("https://img/square.jpg" to 1f),
            )
        )
    }

    @Test
    fun aspectBoundaryIsStrictlyAboveOnePointTwo() {
        assertFalse(
            predicted(
                icon = "https://img/a.jpg",
                knownAspects = mapOf("https://img/a.jpg" to 1.2f),
            )
        )
        assertTrue(
            predicted(
                icon = "https://img/a.jpg",
                knownAspects = mapOf("https://img/a.jpg" to 1.21f),
            )
        )
    }

    @Test
    fun fetchPendingReservesWideBanner() {
        // No candidate yet, metadata fetch in flight: reserve
        // the banner so a backdrop landing does not jump.
        assertTrue(predicted(fetchPending = true))
    }

    @Test
    fun noArtDefinitiveMissStaysSmallMonogram() {
        assertFalse(predicted(fetchPending = false))
    }

    @Test
    fun blankAndDuplicateUrlsAreIgnored() {
        assertTrue(
            predicted(
                icon = "  ",
                fetchedPoster = "",
                backdrop = " https://img/backdrop.jpg ",
                fetchedBackdrop = "https://img/backdrop.jpg",
            )
        )
        assertFalse(
            predicted(
                icon = " https://img/poster.jpg ",
                fetchedPoster = "https://img/poster.jpg",
                fetchedBackdrop = "https://img/backdrop.jpg",
            )
        )
    }
    @Test
    fun fetchedIdentityArtBeatsProviderMoviePoster() {
        // Harry Potter: provider icon is the Deathly Hallows
        // movie poster, fetched art is the HBO series poster.
        val candidates = detailArtCandidates(
            icon = "https://img/deathly-hallows.jpg",
            backdrop = "https://img/provider-back.jpg",
            fetchedPoster = "https://img/hbo-poster.jpg",
            fetchedBackdrop = "https://img/hbo-back.jpg",
        )
        assertEquals(
            "https://img/hbo-poster.jpg",
            candidates.first().first,
        )
    }

    @Test
    fun untrustedProviderArtIsExcludedEntirely() {
        val candidates = detailArtCandidates(
            icon = "https://img/deathly-hallows.jpg",
            backdrop = "https://img/provider-back.jpg",
            fetchedPoster = "",
            fetchedBackdrop = "",
            providerArtTrusted = false,
        )
        assertEquals(emptyList<Pair<String, Float>>(), candidates)
        assertFalse(
            detailHeroPredictedWideBanner(
                icon = "https://img/deathly-hallows.jpg",
                backdrop = "",
                fetchedPoster = "",
                fetchedBackdrop = "",
                fetchPending = false,
                knownAspects = emptyMap(),
                providerArtTrusted = false,
            )
        )
    }

    @Test
    fun trustedProviderPosterBeatsFetchedBackdropOnly() {
        // No fetched poster: a trusted provider poster keeps
        // the small-portrait layout ahead of fetched backdrop.
        val candidates = detailArtCandidates(
            icon = "https://img/provider-poster.jpg",
            backdrop = "",
            fetchedPoster = "",
            fetchedBackdrop = "https://img/fetched-back.jpg",
        )
        assertEquals(
            listOf(
                "https://img/provider-poster.jpg",
                "https://img/fetched-back.jpg",
            ),
            candidates.map { it.first },
        )
        // Untrusted: fetched backdrop is the only candidate.
        val untrusted = detailArtCandidates(
            icon = "https://img/deathly-hallows.jpg",
            backdrop = "",
            fetchedPoster = "",
            fetchedBackdrop = "https://img/hbo-back.jpg",
            providerArtTrusted = false,
        )
        assertEquals(
            listOf("https://img/hbo-back.jpg"),
            untrusted.map { it.first },
        )
    }

    @Test
    fun canonicalTypeMismatchDetection() {
        assertTrue(
            canonicalTypeMismatch(
                "tmdb:movie:671", ContentType.SERIES,
            )
        )
        assertTrue(
            canonicalTypeMismatch(
                "tmdb:tv:224377", ContentType.VOD,
            )
        )
        assertFalse(
            canonicalTypeMismatch(
                "tmdb:tv:224377", ContentType.SERIES,
            )
        )
    }

    @Test
    fun stableHeroUpgradesOnceAndNeverFlipsBack() {
        val provider = "https://img/provider.jpg" to (2f / 3f)
        val fetched = "https://img/fetched.jpg" to (2f / 3f)
        // First paint: provider (fetched not landed yet).
        assertEquals(
            provider,
            stableHeroCandidate(
                null, listOf(provider), emptySet(), false,
            ),
        )
        // Identity art lands at index 0: one upgrade switch.
        assertEquals(
            fetched,
            stableHeroCandidate(
                provider, listOf(fetched, provider),
                emptySet(), false,
            ),
        )
        // Detail refresh reorders back: never flip back/flash.
        assertEquals(
            fetched,
            stableHeroCandidate(
                fetched, listOf(provider, fetched),
                emptySet(), true,
            ),
        )
        // Displayed art fails: advance to next usable.
        assertEquals(
            provider,
            stableHeroCandidate(
                fetched, listOf(fetched, provider),
                setOf(fetched.first), true,
            ),
        )
        // Everything failed: no candidate, monogram.
        assertEquals(
            null,
            stableHeroCandidate(
                fetched, listOf(fetched),
                setOf(fetched.first), true,
            ),
        )
    }
}

package com.neo.novastream

import com.neo.novastream.data.ContentType
import com.neo.novastream.ui.identityArtCandidates
import com.neo.novastream.ui.identityArtKnown
import com.neo.novastream.ui.stableArtCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * App-wide identity art (Mohammed, 2026-12-26): fixing Harry
 * Potter on detail only left Top 10 with the Deathly Hallows
 * movie poster, and detail art still flashed/swapped. One
 * resolver serves Featured/Home/Top10/Recently/Search/
 * Movies/Series/detail/Franchise/Continue/MyList/Downloads
 * via PosterImage; detail/episode surfaces moved to the
 * Canonical Art Record in batch 4/6.
 */
class IdentityArtTest {

    @Test
    fun top10CachedIdentityArtBeatsProviderMoviePoster() {
        val candidates = identityArtCandidates(
            providerUrl = "https://img/deathly-hallows.jpg",
            fetchedPoster = "https://img/hbo-poster.jpg",
            fetchedBackdrop = "https://img/hbo-back.jpg",
            identityKnown = true,
        )
        assertEquals(
            "https://img/hbo-poster.jpg",
            candidates.first().first,
        )
    }

    @Test
    fun identityPendingExcludesProviderArt() {
        val candidates = identityArtCandidates(
            providerUrl = "https://img/deathly-hallows.jpg",
            providerBackdrop = "https://img/movie-back.jpg",
            identityKnown = true,
            identityPending = true,
        )
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun definitiveMissAllowsProviderArt() {
        val candidates = identityArtCandidates(
            providerUrl = "https://img/provider.jpg",
            identityKnown = true,
            identityPending = false,
        )
        assertEquals(
            listOf("https://img/provider.jpg"),
            candidates.map { it.first },
        )
    }

    @Test
    fun typeMismatchNeverTrustsProvider() {
        assertTrue(
            identityArtKnown("tmdb:movie:671", ContentType.SERIES),
        )
        val candidates = identityArtCandidates(
            providerUrl = "https://img/deathly-hallows.jpg",
            fetchedPoster = "https://img/hbo-poster.jpg",
            identityKnown = true,
            providerTrusted = false,
        )
        assertEquals(
            listOf("https://img/hbo-poster.jpg"),
            candidates.map { it.first },
        )
    }

    @Test
    fun featuredPrefersIdentityBackdrop() {
        val candidates = identityArtCandidates(
            providerUrl = "https://img/deathly-hallows.jpg",
            providerBackdrop = "https://img/movie-back.jpg",
            fetchedPoster = "https://img/hbo-poster.jpg",
            fetchedBackdrop = "https://img/hbo-back.jpg",
            identityKnown = true,
            preferWide = true,
        )
        assertEquals(
            "https://img/hbo-back.jpg",
            candidates.first().first,
        )
    }

    @Test
    fun franchiseMovieKeepsMovieArt() {
        // The films in the Franchise row are VOD entries with
        // their own identity: their movie posters stay.
        val candidates = identityArtCandidates(
            providerUrl = "https://img/philosophers-stone.jpg",
            fetchedPoster = "https://img/philosophers-tmdb.jpg",
            identityKnown = true,
        )
        assertEquals(
            "https://img/philosophers-tmdb.jpg",
            candidates.first().first,
        )
        val noIdentity = identityArtCandidates(
            providerUrl = "https://img/philosophers-stone.jpg",
        )
        assertEquals(
            "https://img/philosophers-stone.jpg",
            noIdentity.first().first,
        )
    }

    @Test
    fun displayedArtNeverSwapsInView() {
        val displayed = "https://img/provider.jpg" to (2f / 3f)
        val later = listOf(
            "https://img/hbo-poster.jpg" to (2f / 3f),
            displayed,
        )
        assertEquals(
            displayed,
            stableArtCandidate(displayed, later, emptySet()),
        )
        // Placeholder -> first art is allowed.
        assertEquals(
            later.first(),
            stableArtCandidate(null, later, emptySet()),
        )
        // Failed art advances, never flips back.
        assertEquals(
            later.first(),
            stableArtCandidate(
                displayed, later, setOf(displayed.first),
            ),
        )
    }

}

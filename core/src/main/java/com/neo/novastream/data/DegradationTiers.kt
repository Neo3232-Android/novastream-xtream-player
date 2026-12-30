package com.neo.novastream.data

/**
 * Explicit degradation tiers (v1.2.381 audit): every fallback
 * the app already had is named in one place, so a tier can
 * never silently become the primary path.
 *
 * - Browse: a verified prepared list is final; a stale
 *   snapshot may paint instantly but must verify/recompute
 *   behind the paint; anything else recomputes from blank.
 * - Ratings: IMDb is always priority; TMDB is backup only
 *   while IMDb fails to show; unresolved keeps resolving in
 *   the background (no title is left without a rating path).
 * - Title cards: Accent Cards is the default tier and does
 *   zero colour-engine work; Art Colour is the only tier
 *   that may precompute poster colours; Classic is static.
 */
object DegradationTiers {

    enum class BrowseTier {
        /** Prepared list verified against this catalog. */
        VERIFIED,

        /** Stale snapshot paints now, verifies behind it. */
        STALE_PAINT,

        /** No paintable snapshot: compute before paint. */
        RECOMPUTE,
    }

    fun browseTier(
        snapshotPaintable: Boolean,
        sameCatalogGeneration: Boolean,
    ): BrowseTier = when {
        !snapshotPaintable -> BrowseTier.RECOMPUTE
        sameCatalogGeneration -> BrowseTier.VERIFIED
        else -> BrowseTier.STALE_PAINT
    }

    enum class RatingTier {
        /** IMDb rating shows (always priority). */
        IMDB,

        /** TMDB shows only while IMDb fails to show. */
        TMDB_BACKUP,

        /** Nothing shows yet; background resolve continues. */
        UNRESOLVED,
    }

    fun ratingTier(hasImdb: Boolean, hasTmdb: Boolean): RatingTier =
        when {
            hasImdb -> RatingTier.IMDB
            hasTmdb -> RatingTier.TMDB_BACKUP
            else -> RatingTier.UNRESOLVED
        }

    enum class CardColourTier {
        /** Default: follows the accent, zero engine work. */
        ACCENT,

        /** Poster-extracted colours; may precompute. */
        ART_COLOUR,

        /** Static classic panel; zero engine work. */
        CLASSIC,
    }

    fun cardColourTier(style: TitleCardStyle): CardColourTier =
        when (style) {
            TitleCardStyle.ACCENT -> CardColourTier.ACCENT
            TitleCardStyle.ART_COLOUR -> CardColourTier.ART_COLOUR
            TitleCardStyle.CLASSIC -> CardColourTier.CLASSIC
        }

    /** Only the Art Colour tier may spend colour-engine work. */
    fun needsColourPrecompute(tier: CardColourTier): Boolean =
        tier == CardColourTier.ART_COLOUR
}

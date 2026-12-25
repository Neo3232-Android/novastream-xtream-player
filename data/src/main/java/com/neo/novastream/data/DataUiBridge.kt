package com.neo.novastream.data

/**
 * :data implementation of the :core [UiDataBridge] the
 * design system reads through (integration K). Installed
 * once by :app at startup; delegates verbatim to the
 * existing singletons, so behaviour/reactivity is exact.
 */
object DataUiBridge : UiDataBridge {
    override fun ratingCacheKey(item: StreamItem): String =
        ImdbRatings.cacheKey(item)

    override fun imdbRaw(key: String): String? =
        ImdbRatings.resolved[key]

    override fun tmdbRaw(key: String): String? =
        TmdbRatings.resolved[key]

    override fun plausibleRating(rating: Double): Boolean =
        TmdbRatings.plausible(rating)

    override fun imdbRatingFor(item: StreamItem): Double? =
        ImdbRatings.ratingFor(item)

    override fun resolveImdb(item: StreamItem) =
        ImdbRatings.resolve(item)

    override fun resolveTmdb(item: StreamItem) =
        TmdbRatings.resolve(item)

    override fun channelLogoFor(title: String): String =
        ChannelLogos.logoFor(title)

    override fun resolveChannelLogo(title: String) =
        ChannelLogos.resolve(title)

    override fun backdropCacheSize(): Int =
        BackdropArt.resolved.size

    override fun backdropArtFor(item: StreamItem): UiBackdropArt =
        BackdropArt.artFor(item).let {
            UiBackdropArt(it.backdrop, it.poster)
        }

    override fun backdropNeedsResolve(
        item: StreamItem,
        art: UiBackdropArt,
    ): Boolean = BackdropArt.needsResolve(
        item,
        BackdropArt.Art(art.backdrop, art.poster),
    )

    override fun backdropFallbackUrl(
        art: UiBackdropArt,
        serverBackdrop: String,
        failedUrls: Set<String>,
    ): String = BackdropArt.fallbackUrl(
        art = BackdropArt.Art(art.backdrop, art.poster),
        serverBackdrop = serverBackdrop,
        failedUrls = failedUrls,
    )

    override fun resolveBackdropArt(item: StreamItem) =
        BackdropArt.resolve(item)

    override fun artDecision(
        item: StreamItem,
        slot: ArtSlot,
        providerTrusted: Boolean,
    ): UiArtDecision = ArtRecordSnapshot.decision(
        item, slot, providerTrusted,
    )

    override fun episodeStillDecision(
        series: StreamItem,
        episodeIcon: String,
        season: Int,
        episodeNum: Int,
        providerTrusted: Boolean,
    ): UiArtDecision = ArtRecordSnapshot.episodeDecision(
        series, episodeIcon, season, episodeNum,
        providerTrusted,
    )

    override fun requestArtRecord(item: StreamItem) =
        ArtRecordResolver.request(item)

    override fun markArtSuspect(item: StreamItem) =
        ArtRecordResolver.markSuspect(item)

    override suspend fun awaitBackgroundIdle() =
        BackgroundWorkGate.awaitIdle()

    override suspend fun awaitNotScrolling() =
        BackgroundWorkGate.awaitNotScrolling()

    override fun onScrollingChanged(scrolling: Boolean) =
        BackgroundWorkGate.onScrollingChanged(scrolling)
}

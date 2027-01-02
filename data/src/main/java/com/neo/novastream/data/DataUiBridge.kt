package com.neo.novastream.data

/**
 * :data implementation of the :core [UiDataBridge] the
 * design system reads through (integration K). Installed
 * once by :app at startup; delegates verbatim to the
 * existing singletons, so behaviour/reactivity is exact.
 */
object DataUiBridge : UiDataBridge {
    override fun colourPrecomputeAllowed(): Boolean =
        PerformanceEngine.Flags.colourPrecompute &&
            PerformanceEngine.admit(
                PerformanceEngine.Lane.COLOUR,
                countDeferred = false,
            )

    // Lease bounding the real precompute chunk work; the
    // synchronous check above stays for UI queries.
    // Watchdog covers the single-thread solve queue ahead
    // of the chunk, not just the chunk itself.
    override fun tryAcquireColourLease(): AutoCloseable? =
        if (!PerformanceEngine.Flags.colourPrecompute) {
            null
        } else {
            PerformanceEngine.tryAcquireLease(
                PerformanceEngine.Lane.COLOUR,
                label = "colour-precompute",
                watchdogMs = 60_000L,
            )
        }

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

    override fun imdbRetryDue(
        imdbRaw: String?,
        tmdbRaw: String?,
    ): Boolean = ImdbRatings.retryDue(
        imdbRaw,
        tmdbRaw,
        System.currentTimeMillis() / 86_400_000L,
    )

    // Batch 5/6: both badge resolves join the one unified
    // IdentityMetadata fetch (deduped per identity).
    override fun resolveImdb(item: StreamItem) =
        ImdbRatings.resolve(item)

    override fun resolveTmdb(item: StreamItem) =
        TmdbRatings.resolve(item)

    override fun channelLogoFor(title: String): String =
        ChannelLogos.logoFor(title)

    override fun resolveChannelLogo(title: String) =
        ChannelLogos.resolve(title)

    /**
     * Legacy PosterImage fetched art, from the Canonical Art
     * Record (batch 5/6). Snapshot-map read subscribes only
     * this identity, so a record landing recomposes only its
     * own cards. Poster w500 / backdrop w1280 match the URLs
     * the retired BackdropArt chain painted; Coil decode
     * sizing + grid rewrite cap the bitmap as before. A
     * provider-miss record returns the provider art it
     * recorded (definitive miss: provider paints, no swap);
     * a suspect blank record returns blank (monogram).
     */
    override fun fetchedArtFor(item: StreamItem): UiBackdropArt {
        val record = ArtRecordSnapshot.records[
            ArtRecords.identityKey(
                item, ArtRecordSnapshot.profileId,
            )
        ] ?: return UiBackdropArt()
        return UiBackdropArt(
            backdrop = ArtRecords.urlFor(
                record.backdropPath, "w1280",
            ),
            poster = ArtRecords.urlFor(
                record.posterPath, "w500",
            ),
        )
    }

    /** No record yet = a resolve can add art. A landed
     *  record (found or definitive miss) needs none; miss
     *  retry is the background queue's job. */
    override fun fetchedArtNeedsResolve(
        item: StreamItem,
    ): Boolean =
        item.type != ContentType.LIVE &&
            !ArtRecordSnapshot.records.containsKey(
                ArtRecords.identityKey(
                    item, ArtRecordSnapshot.profileId,
                )
            )

    override fun requestFetchedArt(item: StreamItem) =
        ArtRecordResolver.request(item)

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

    override fun requestArtRecord(
        item: StreamItem,
        urgent: Boolean,
    ) = ArtRecordResolver.request(item, urgent)

    override fun markArtSuspect(item: StreamItem) =
        ArtRecordResolver.markSuspect(item)

    override fun titleCardColor(key: String): String? =
        TitleCardColors.resolved[key]

    override fun titleCardColorForIdentity(
        identity: String,
    ): Pair<String, String>? =
        TitleCardColors.forIdentity(identity)

    override fun saveTitleCardColor(
        key: String,
        value: String,
    ) = TitleCardColors.save(key, value)

    // Badge/visible-art class offset 150 (v1.2.316).
    override suspend fun awaitBackgroundIdle() =
        PerformanceEngine.awaitAdmission(
            PerformanceEngine.Lane.PREFETCH,
            staggerMs = 150L,
        )

    override suspend fun awaitNotScrolling() =
        BackgroundWorkGate.awaitNotScrolling()

    override fun onScrollingChanged(scrolling: Boolean) =
        BackgroundWorkGate.onScrollingChanged(scrolling)

    override fun posterLoadsYielding(): Boolean =
        PosterLoads.shouldYieldNow()

    override fun prefetchSaturated(): Boolean =
        PosterLoads.prefetchSaturated()

    override fun tryReservePrefetch(): Boolean =
        PosterLoads.tryReservePrefetch()

    override fun releasePrefetch() =
        PosterLoads.onPrefetchFinish()

    override fun logArtPrefetch(line: String) =
        AppLog.w("ArtPrefetch") { line }

    override fun artTierShouldContinue(
        elapsedMs: Long,
        remaining: Int,
    ): Boolean = ArtPrefetch.tierShouldContinue(
        elapsedMs, remaining,
    )

    override fun artPrefetchAdmitted(): Boolean =
        PerformanceEngine.admit(
            PerformanceEngine.Lane.PREFETCH,
            countDeferred = false,
        )

    // Lease bounding one art-prefetch chunk's enqueue
    // work; the synchronous check above stays for UI
    // queries. Refused = chunk deferred by the caller.
    override fun tryAcquireArtPrefetchLease():
        AutoCloseable? =
        PerformanceEngine.tryAcquireLease(
            PerformanceEngine.Lane.PREFETCH,
            label = "art-prefetch-chunk",
        )

    // Signal wait (admission version), no 150ms poll;
    // the tier runner bounds it with its tier budget.
    override suspend fun awaitArtPrefetchAdmission() =
        PerformanceEngine.awaitAdmission(
            PerformanceEngine.Lane.PREFETCH,
        )

    override fun tryBeginArtTier(): Boolean =
        ArtPrefetch.tryBeginTier()

    override fun endArtTier() = ArtPrefetch.endTier()
}

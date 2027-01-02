package com.neo.novastream.data

/**
 * :ui -> :data inversion (integration K).
 *
 * The design system (:ui) used to read data-layer singletons
 * directly (ImdbRatings/TmdbRatings, ChannelLogos,
 * BackdropArt, BackgroundWorkGate), which forced a :ui ->
 * :data module edge. Those reads now go through this :core
 * interface; :data provides the implementation
 * (DataUiBridge) and :app installs it once at startup
 * (MainActivity). Until installed, every call is a safe
 * no-op/empty, so previews and tests render without data.
 *
 * Snapshot reactivity is preserved: implementations read
 * their Compose snapshot maps inside these calls, and the
 * calls happen during composition exactly where the direct
 * map reads used to.
 */
data class UiBackdropArt(
    val backdrop: String = "",
    val poster: String = "",
)

interface UiDataBridge {
    // Ratings badge
    fun ratingCacheKey(item: StreamItem): String
    fun imdbRaw(key: String): String?
    fun tmdbRaw(key: String): String?
    fun plausibleRating(rating: Double): Boolean
    fun imdbRatingFor(item: StreamItem): Double?
    /** IMDb priority (Mohammed): TMDB pill is backup only;
     *  true when a background IMDb retry is due (miss aged
     *  out or hit stale) so the badge can replace TMDB. */
    fun imdbRetryDue(imdbRaw: String?, tmdbRaw: String?): Boolean =
        false
    fun resolveImdb(item: StreamItem)
    fun resolveTmdb(item: StreamItem)

    // Channel logos
    fun channelLogoFor(title: String): String
    fun resolveChannelLogo(title: String)

    // Fetched backdrop/poster art for the legacy PosterImage
    // surfaces (batch 5/6: read from the Canonical Art
    // Record, per-identity snapshot read; the BackdropArt
    // 600-entry map and its global cache-size invalidation
    // are retired)
    fun fetchedArtFor(item: StreamItem): UiBackdropArt
    fun fetchedArtNeedsResolve(item: StreamItem): Boolean
    fun requestFetchedArt(item: StreamItem)

    // Canonical Art Record (batch 2/6 Home/Featured, 3
    // Browse/Search/MyList/Downloads, 4 detail/episodes):
    // one immutable URL per identity + slot + record version.
    fun artDecision(
        item: StreamItem,
        slot: ArtSlot,
        providerTrusted: Boolean = true,
    ): UiArtDecision
    fun episodeStillDecision(
        series: StreamItem,
        episodeIcon: String,
        season: Int,
        episodeNum: Int,
        providerTrusted: Boolean = true,
    ): UiArtDecision
    fun requestArtRecord(item: StreamItem, urgent: Boolean = false)
    fun markArtSuspect(item: StreamItem)

    // Persisted title-card art colour (Mohammed
    // 2026-12-29): assigned once per title+poster
    // identity, instant/stable on reopen/scroll/tab.
    // Value is an opaque encoded palette from :ui.
    fun titleCardColor(key: String): String? = null
    /** Synchronous first-paint peek by title identity
     *  (v6 instant colour): returns key to encoded
     *  pool for the current cache version, or null. */
    fun titleCardColorForIdentity(
        identity: String,
    ): Pair<String, String>? = null
    fun saveTitleCardColor(key: String, value: String) = Unit
    /** Performance Engine admission for colour precompute:
     *  false = zero background colour work (flag off, lane
     *  breaker open, or scrolling owns the frame budget). */
    fun colourPrecomputeAllowed(): Boolean = true

    /**
     * Bounded COLOUR lease for the actual precompute work
     * (engine routing batch): the admission check above
     * reserves nothing, so the caller holds this lease
     * around the chunk preparation and closes it when the
     * work ends. Null = refused (flag off / breaker /
     * backpressure): skip the precompute, visible cards
     * still prepare on demand. Default (previews/tests):
     * an unbounded no-op handle, work proceeds.
     */
    fun tryAcquireColourLease(): AutoCloseable? =
        AutoCloseable { }

    // Background-work gate (scroll/poster idle)
    suspend fun awaitBackgroundIdle()
    suspend fun awaitNotScrolling()
    fun onScrollingChanged(scrolling: Boolean)

    // Batch 6/6 prefetch: true while visible Coil loads are
    // in flight (or just finished) — prefetch chunks yield
    // so visible posters always win bandwidth/decode.
    fun posterLoadsYielding(): Boolean = false
    fun prefetchSaturated(): Boolean = false
    fun tryReservePrefetch(): Boolean = true
    fun releasePrefetch() = Unit

    // Batch 6/6 measurement: one log line per prefetch tier
    // (enqueued / memory-hit / pending-record counts + ms),
    // so cold-Home/scroll warmth is observable on device
    // instead of claimed from code.
    fun logArtPrefetch(line: String) = Unit

    /** Art tier enqueue budget policy (data-owned constants;
     *  :ui must not depend on :data). */
    fun artTierShouldContinue(
        elapsedMs: Long,
        remaining: Int,
    ): Boolean = remaining > 0 && elapsedMs < 2_500L

    /** Coordinator admission for art prefetch chunks
     *  (v1.2.385): critical sections and jank degradation
     *  defer warmth; visible poster loads never use this. */
    fun artPrefetchAdmitted(): Boolean = true

    /**
     * Bounded PREFETCH lease for one art-prefetch chunk's
     * enqueue work (engine routing batch): the admission
     * check above reserves nothing. Null = refused: defer
     * the chunk (visible loads unaffected). Default
     * (previews/tests): unbounded no-op handle.
     */
    fun tryAcquireArtPrefetchLease(): AutoCloseable? =
        AutoCloseable { }

    /**
     * Signal wait until art prefetch is admitted again
     * (engine routing batch): replaces the 150ms
     * artPrefetchAdmitted() poll in the tier runner. The
     * caller bounds it with its tier budget. Default:
     * already admitted.
     */
    suspend fun awaitArtPrefetchAdmission() = Unit

    /** Single-flight art tier (v1.2.405): false = another
     *  tier is running, defer this warmth tier entirely. */
    fun tryBeginArtTier(): Boolean = true
    fun endArtTier() = Unit

    companion object {
        /** No-data bridge for previews/tests/pre-install. */
        val NONE: UiDataBridge = object : UiDataBridge {
            override fun ratingCacheKey(item: StreamItem) =
                "${item.type}|${item.name.trim().lowercase()}"
            override fun imdbRaw(key: String): String? = null
            override fun tmdbRaw(key: String): String? = null
            override fun plausibleRating(rating: Double) =
                rating > 0 && rating <= 9.5
            override fun imdbRatingFor(item: StreamItem) = null
            override fun resolveImdb(item: StreamItem) = Unit
            override fun resolveTmdb(item: StreamItem) = Unit
            override fun channelLogoFor(title: String) = ""
            override fun resolveChannelLogo(title: String) = Unit
            override fun fetchedArtFor(item: StreamItem) =
                UiBackdropArt()
            override fun fetchedArtNeedsResolve(
                item: StreamItem,
            ) = false
            override fun requestFetchedArt(item: StreamItem) =
                Unit
            override fun artDecision(
                item: StreamItem,
                slot: ArtSlot,
                providerTrusted: Boolean,
            ) = UiArtDecision(
                identityKey = "${item.type}|${item.id}",
                slot = slot,
                url = if (!providerTrusted) {
                    ""
                } else if (slot.wide) {
                    item.backdrop.ifBlank { item.icon }
                } else {
                    item.icon.ifBlank { item.backdrop }
                },
                wideArt = providerTrusted &&
                    item.backdrop.isNotBlank() &&
                    (slot.wide || item.icon.isBlank()),
            )
            override fun episodeStillDecision(
                series: StreamItem,
                episodeIcon: String,
                season: Int,
                episodeNum: Int,
                providerTrusted: Boolean,
            ) = UiArtDecision(
                identityKey = "${series.type}|${series.id}",
                slot = ArtSlot.EPISODE_STILL,
                url = episodeIcon.ifBlank {
                    if (providerTrusted) {
                        series.backdrop.ifBlank { series.icon }
                    } else {
                        ""
                    }
                },
                wideArt = true,
                keySuffix = "|s${season}e$episodeNum",
            )
            override fun requestArtRecord(
                item: StreamItem,
                urgent: Boolean,
            ) = Unit
            override fun markArtSuspect(item: StreamItem) = Unit
            override suspend fun awaitBackgroundIdle() = Unit
            override suspend fun awaitNotScrolling() = Unit
            override fun onScrollingChanged(scrolling: Boolean) = Unit
        }
    }
}

/** Installed bridge; :app sets this once at startup. */
object UiData {
    @Volatile
    var bridge: UiDataBridge = UiDataBridge.NONE
}

/** Pure poster math shared by :ui/:app (was CatalogQuery). */
object PosterMath {
    fun posterAspect(width: Int, height: Int): Float =
        if (width <= 0 || height <= 0) 2f / 3f
        else (width.toFloat() / height.toFloat())
            .coerceIn(0.5f, 1.8f)

    /** Best display refresh for [fps] (was MediumLater). */
    fun bestRefreshForFps(
        fps: Float,
        supported: List<Float>,
    ): Float {
        if (fps <= 0f || supported.isEmpty()) return 0f
        val rates = supported.filter { it > 0f }
            .distinct().sorted()
        if (rates.isEmpty()) return 0f
        fun isMultiple(rate: Float): Boolean {
            val ratio = rate / fps
            return kotlin.math.abs(
                ratio - kotlin.math.round(ratio),
            ) < 0.03f && kotlin.math.round(ratio) >= 1
        }
        val multiples = rates.filter { isMultiple(it) }
        if (multiples.isNotEmpty()) return multiples.max()
        return rates.minWithOrNull(
            compareBy<Float> { rate ->
                val ratio = rate / fps
                kotlin.math.abs(
                    ratio - kotlin.math.round(ratio)
                        .coerceAtLeast(1f),
                )
            }.thenByDescending { it },
        ) ?: 0f
    }
}

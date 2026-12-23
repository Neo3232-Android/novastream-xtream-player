package com.neo.novastream.data

/**
 * Density-aware poster decode size, smoothness-first
 * (v1.2.210). Moved verbatim from :data PosterLoads to
 * :core (integration K, same package): pure math the
 * design system needs without a :data edge. Cap at the
 * proven instant sizes; density only scales DOWN on
 * low-density devices. Frame smoothness beats marginal
 * sharpness (Mohammed).
 */
object PosterDecodeSize {
    fun grid(density: Float, thumb: Boolean, fitLogo: Boolean, dataSaver: Boolean): Pair<Int, Int> {
        val d = density.coerceIn(1f, 4f)
        return when {
            thumb -> (96f * d).toInt().coerceIn(192, 288) to (56f * d).toInt().coerceIn(112, 168)
            fitLogo -> (110f * d).toInt().coerceIn(220, 320) to (69f * d).toInt().coerceIn(138, 200)
            dataSaver -> 180 to 270
            else -> (120f * d).toInt().coerceIn(240, 300) to (180f * d).toInt().coerceIn(360, 450)
        }
    }

    fun hero(density: Float, wide: Boolean): Pair<Int, Int> {
        val d = density.coerceIn(1f, 4f)
        return if (wide) {
            (400f * d).toInt().coerceIn(800, 1152) to (225f * d).toInt().coerceIn(450, 648)
        } else {
            (200f * d).toInt().coerceIn(400, 512) to (300f * d).toInt().coerceIn(600, 768)
        }
    }

    fun castPhoto(density: Float, sizeDp: Float): Int =
        (sizeDp * density.coerceIn(1f, 4f)).toInt().coerceIn(160, 320)
}

/**
 * Grid/Home card art size (audit item 3): TMDB posters fetched
 * for small cards were w500 (fetched art) or w1280/original
 * (server backdrop fallback) while the decode cap is ~300px —
 * bytes + decode the card can never show. Rewrite ONLY the
 * TMDB size segment down to w342 for grid cards; hero/detail
 * (WideArtImage) never calls this and keeps large art.
 * Non-TMDB URLs, smaller sizes and face crops pass through.
 */
object TmdbImageUrl {
    private val sized = Regex(
        """^(https?://image\.tmdb\.org/t/p/)(original|w(\d+))(/.*)$""",
    )

    private const val GRID_WIDTH = 342

    fun gridUrl(url: String): String {
        val m = sized.matchEntire(url.trim())
        val width = m?.groupValues?.get(WIDTH_GROUP)
            ?.toIntOrNull()
        return if (m == null ||
            (width != null && width <= GRID_WIDTH)
        ) {
            url
        } else {
            m.groupValues[PREFIX_GROUP] + "w$GRID_WIDTH" +
                m.groupValues[SUFFIX_GROUP]
        }
    }

    private const val PREFIX_GROUP = 1
    private const val WIDTH_GROUP = 3
    private const val SUFFIX_GROUP = 4
}

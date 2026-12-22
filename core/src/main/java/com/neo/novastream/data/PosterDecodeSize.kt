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

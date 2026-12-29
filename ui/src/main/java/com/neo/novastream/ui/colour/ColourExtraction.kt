package com.neo.novastream.ui.colour

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.Color
import com.neo.novastream.ui.FeaturedColorCandidate
import com.neo.novastream.ui.FeaturedColorTool
import kotlin.math.abs

/**
 * Poster colour extraction for the Colour Engine:
 * a tiny 48x27 sample of the already-loaded poster
 * (no extra download), clustered into real colour
 * groups. Top-12 groups are kept — secondary and
 * tertiary families (sky, clothes, background,
 * props) are exactly what lets the solver spend a
 * different real colour instead of repeating a
 * neighbour. Narrow pools are what made the old
 * assignment fail.
 *
 * Never invents a hue. Banned tones drop out during
 * sampling: grey/black/white, skin (faces), brown,
 * mustard, olive/yellow-green. Charcoal is genuine
 * only: when no group survives, the art truly is
 * grey/B&W/snow and the caller paints charcoal.
 */
object ColourExtraction {

    data class Result(
        val candidates: List<FeaturedColorCandidate>,
        /** True only when no real colour group
         *  survived: genuine grey/B&W/snow art. */
        val genuineCharcoal: Boolean,
    )

    const val SAMPLE_W = 48
    const val SAMPLE_H = 27

    /**
     * Scale-draw straight into the 48x27 sample.
     * Hardware bitmaps cannot be drawn into a
     * software canvas on many devices (throws, and a
     * swallowed throw once painted red art teal), so
     * copy to software first, once per title, off
     * Main. Caller runs this on a bounded worker.
     */
    fun samplePixels(bitmap: Bitmap): IntArray {
        fun sampleFrom(source: Bitmap): IntArray {
            val small = Bitmap.createBitmap(
                SAMPLE_W, SAMPLE_H, Bitmap.Config.ARGB_8888,
            )
            val canvas = Canvas(small)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(
                source, null,
                RectF(
                    0f, 0f,
                    SAMPLE_W.toFloat(), SAMPLE_H.toFloat(),
                ),
                paint,
            )
            val out = IntArray(SAMPLE_W * SAMPLE_H)
            small.getPixels(out, 0, SAMPLE_W, 0, 0, SAMPLE_W, SAMPLE_H)
            small.recycle()
            return out
        }
        if (bitmap.config == Bitmap.Config.HARDWARE) {
            val software = bitmap.copy(
                Bitmap.Config.ARGB_8888, false,
            )
            if (software != null) {
                try {
                    return sampleFrom(software)
                } finally {
                    software.recycle()
                }
            }
        }
        return sampleFrom(bitmap)
    }

    fun extractFromBitmap(
        bitmap: Bitmap,
        poolSize: Int = 12,
    ): Result = extract(samplePixels(bitmap), poolSize)

    /**
     * ARGB pixels -> top-[poolSize] real colour
     * groups. 36 hue bands x 2 lightness bands,
     * coverage-first weighting (a small neon logo
     * cannot beat the art's real field; bright red
     * walls are not punished), hue-distinct by >=12
     * degrees so secondary families survive.
     */
    fun extract(
        pixels: IntArray,
        poolSize: Int = 12,
    ): Result {
        // r,g,b,weight per cluster.
        val clusters = Array(72) { DoubleArray(4) }
        for (px in pixels) {
            // Pure ARGB unpacking: unit-testable, no
            // android.graphics.Color stub in the way.
            if ((px ushr 24) < 200) continue
            val r = ((px shr 16) and 0xFF) / 255.0
            val g = ((px shr 8) and 0xFF) / 255.0
            val b = (px and 0xFF) / 255.0
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val delta = max - min
            val sat = if (max <= 0.0) 0.0 else delta / max
            // Grey/black/white never pick the colour.
            if (max < 0.07 || min > 0.90) continue
            if (sat < 0.18 || delta <= 0.001) continue
            val hue = hueOf(r, g, b, max, delta)
            // Skin tones (faces) are not poster colour.
            val skin = hue in 5.0..48.0 && r > g && g > b &&
                sat in 0.12..0.68 && max in 0.25..0.98 &&
                (r - b) in 0.08..0.45
            if (skin) continue
            // Brown/mustard panel risk: dark warm.
            if (hue in 12.0..38.0 && max < 0.42) continue
            if (hue in 20.0..60.0 && max < 0.45 &&
                sat < 0.55
            ) {
                continue
            }
            // Olive / yellow-green banned family.
            if (hue in 55.0..98.0 && sat < 0.85) continue
            if (hue in 58.0..98.0) continue
            var factor = 1.0
            if (sat < 0.30) factor *= 0.70
            val weight = (0.35 + 0.65 * sat) * factor
            val band = if (max < 0.5) 0 else 36
            val cluster =
                clusters[band + (hue / 10.0).toInt() % 36]
            cluster[0] += r * weight
            cluster[1] += g * weight
            cluster[2] += b * weight
            cluster[3] += weight
        }
        fun clusterColor(c: DoubleArray): Color =
            // Exact sampled average: never saturate it
            // up (approved slate stays slate).
            Color(
                (c[0] / c[3]).toFloat(),
                (c[1] / c[3]).toFloat(),
                (c[2] / c[3]).toFloat(),
            )
        fun clusterHue(c: DoubleArray): Double {
            val r = c[0] / c[3]
            val g = c[1] / c[3]
            val b = c[2] / c[3]
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val delta = max - min
            if (delta <= 0.001) return 285.0
            return hueOf(r, g, b, max, delta)
        }
        val ranked = clusters.filter { it[3] > 0.0 }
            .sortedByDescending { it[3] }
        val best = ranked.firstOrNull()
            ?: return Result(emptyList(), genuineCharcoal = true)
        // Per-family quota first: best real group from
        // every rendered mega-family (ratio >=1%) before
        // filling by weight, so a small blue sky/green
        // prop survives a warm-heavy poster. Then fill
        // top-12 by weight, hue-distinct >=12deg.
        val raw = mutableListOf<FeaturedColorCandidate>()
        val selectedHues = mutableListOf<Double>()
        fun tryAdd(c: DoubleArray, minRatio: Float): Boolean {
            if (raw.size >= poolSize) return false
            val ratio = (c[3] / best[3]).toFloat()
            if (ratio < minRatio) return false
            val hue = clusterHue(c)
            if (selectedHues.any { selected ->
                    val d = abs(hue - selected)
                    minOf(d, 360.0 - d) < 12.0
                }
            ) return false
            raw += FeaturedColorCandidate(
                clusterColor(c),
                if (raw.isEmpty()) 1f else ratio,
            )
            selectedHues += hue
            return true
        }
        tryAdd(best, 0f)
        val familiesSeen = raw.map {
            megaFamily(FeaturedColorTool.renderedHueOf(it.color))
        }.toMutableSet()
        for (c in ranked.drop(1)) {
            val family = megaFamily(
                FeaturedColorTool.renderedHueOf(clusterColor(c)),
            )
            if (family in familiesSeen) continue
            if (tryAdd(c, 0.01f)) familiesSeen += family
        }
        for (c in ranked.drop(1)) {
            if (raw.size >= poolSize) break
            tryAdd(c, 0.015f)
        }
        raw.sortByDescending { it.weight }
        // Banned candidates drop while an allowed real
        // colour exists; vivid same-hue only as last
        // resort. Empty = genuine charcoal art.
        val candidates = FeaturedColorTool.sanitize(raw)
            .take(poolSize)
        return if (candidates.isEmpty()) {
            Result(emptyList(), genuineCharcoal = true)
        } else {
            Result(candidates, genuineCharcoal = false)
        }
    }

    private fun hueOf(
        r: Double,
        g: Double,
        b: Double,
        max: Double,
        delta: Double,
    ): Double = when (max) {
        r -> ((g - b) / delta + 6.0) % 6.0
        g -> (b - r) / delta + 2.0
        else -> (r - g) / delta + 4.0
    } * 60.0
}

package com.neo.novastream.ui.colour

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * OKLab / OKLCH perceptual colour (Mohammed approved
 * Colour Engine OKLCH rebuild 2026-12-29, oklch-skill
 * + critique-color): the law for whether two title
 * cards repeat is perceptual distance (Delta E in
 * OKLab) on the RENDERED panel colour, never HSL hue
 * gaps. Equal HSL lightness is not equal perceived
 * brightness and dark panels compress hue differences,
 * which is exactly how plum beside maroon and two
 * blues passed the old hue rules on the GT 6.
 *
 * Conversion: sRGB -> linear -> LMS (cube root) ->
 * OKLab, Bjorn Ottosson's matrices. OKLCH is the
 * polar form (L lightness, C chroma, H hue degrees).
 */
data class OkLab(
    val l: Float,
    val a: Float,
    val b: Float,
) {
    val chroma: Float get() = sqrt(a * a + b * b)

    /** OKLCH hue in degrees, 0..360. */
    val hue: Float
        get() {
            val deg = Math.toDegrees(
                kotlin.math.atan2(
                    b.toDouble(), a.toDouble(),
                ),
            ).toFloat()
            return ((deg % 360f) + 360f) % 360f
        }

    fun deltaE(other: OkLab): Float {
        val dl = l - other.l
        val da = a - other.a
        val db = b - other.b
        return sqrt(dl * dl + da * da + db * db)
    }

    companion object {
        fun of(color: Color): OkLab {
            fun lin(c: Float): Double {
                val v = c.toDouble()
                return if (v <= 0.04045) {
                    v / 12.92
                } else {
                    ((v + 0.055) / 1.055).pow(2.4)
                }
            }
            val r = lin(color.red)
            val g = lin(color.green)
            val b = lin(color.blue)
            val l = 0.4122214708 * r +
                0.5363325363 * g + 0.0514459929 * b
            val m = 0.2119034982 * r +
                0.6806995451 * g + 0.1073969566 * b
            val s = 0.0883024619 * r +
                0.2817188376 * g + 0.6299787005 * b
            val lc = cbrt(l)
            val mc = cbrt(m)
            val sc = cbrt(s)
            return OkLab(
                (0.2104542553 * lc +
                    0.7936177850 * mc -
                    0.0040720468 * sc).toFloat(),
                (1.9779984951 * lc -
                    2.4285922050 * mc +
                    0.4505937099 * sc).toFloat(),
                (0.0259040371 * lc +
                    0.7827717662 * mc -
                    0.8086757660 * sc).toFloat(),
            )
        }

        fun ofOklch(
            lightness: Float,
            chroma: Float,
            hue: Float,
        ): OkLab {
            val rad = Math.toRadians(hue.toDouble())
            return OkLab(
                lightness,
                (chroma * cos(rad)).toFloat(),
                (chroma * sin(rad)).toFloat(),
            )
        }

        private fun cbrt(v: Double): Double =
            if (v >= 0) v.pow(1.0 / 3.0)
            else -((-v).pow(1.0 / 3.0))
    }
}

/** Perceptual distance between two rendered colours. */
fun deltaE(a: Color, b: Color): Float =
    OkLab.of(a).deltaE(OkLab.of(b))

object Oklch {
    /** Linear sRGB for an OKLCH triple (may be out
     *  of gamut: components outside 0..1). */
    private fun linearRgb(
        lightness: Float,
        chroma: Float,
        hue: Float,
    ): DoubleArray {
        val lab = OkLab.ofOklch(lightness, chroma, hue)
        val l = lab.l + 0.3963377774 * lab.a +
            0.2158037573 * lab.b
        val m = lab.l - 0.1055613458 * lab.a -
            0.0638541728 * lab.b
        val s = lab.l - 0.0894841775 * lab.a -
            1.2914855480 * lab.b
        val lc = l * l * l
        val mc = m * m * m
        val sc = s * s * s
        return doubleArrayOf(
            4.0767416621 * lc - 3.3077115913 * mc +
                0.2309699292 * sc,
            -1.2684380046 * lc + 2.6097574011 * mc -
                0.3413193965 * sc,
            -0.0041960863 * lc - 0.7034186147 * mc +
                1.7076147010 * sc,
        )
    }

    /** Largest in-gamut chroma at this L/H (binary
     *  search; deterministic). */
    fun maxChroma(lightness: Float, hue: Float): Float {
        var lo = 0f
        var hi = 0.4f
        repeat(24) {
            val mid = (lo + hi) / 2f
            val rgb = linearRgb(lightness, mid, hue)
            if (rgb.all { it >= -0.000001 && it <= 1.000001 }) {
                lo = mid
            } else {
                hi = mid
            }
        }
        return lo
    }

    /** OKLCH -> sRGB colour, chroma clamped into
     *  gamut at the same L/H (hue never drifts). */
    fun color(
        lightness: Float,
        chroma: Float,
        hue: Float,
    ): Color {
        val c = minOf(chroma, maxChroma(lightness, hue))
        val rgb = linearRgb(lightness, c, hue)
        fun enc(v: Double): Float {
            val clamped = v.coerceIn(0.0, 1.0)
            val s = if (clamped <= 0.0031308) {
                clamped * 12.92
            } else {
                1.055 * clamped.pow(1.0 / 2.4) - 0.055
            }
            return s.toFloat().coerceIn(0f, 1f)
        }
        return Color(enc(rgb[0]), enc(rgb[1]), enc(rgb[2]))
    }

    /**
     * Gamut-safe vivid panel colour at OKLCH [hue] /
     * [lightness]: chroma is a fixed fraction of the
     * gamut maximum, so every hue is equally vivid
     * relative to what sRGB can show (oklch-skill
     * palette rule: same C% of max, never same
     * absolute C). 0.92 reproduces palette-v2's
     * measured separation (min visible Delta E about
     * 0.13, touching about 0.15).
     */
    fun vividPanel(
        hue: Float,
        lightness: Float,
        chromaFraction: Float = 0.92f,
    ): Color = color(
        lightness,
        maxChroma(lightness, hue) * chromaFraction,
        hue,
    )

    fun hueDistance(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return minOf(d, 360f - d)
    }
}

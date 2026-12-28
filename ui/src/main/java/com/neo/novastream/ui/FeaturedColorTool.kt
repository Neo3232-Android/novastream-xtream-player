package com.neo.novastream.ui

import androidx.compose.ui.graphics.Color
import kotlin.math.abs

/**
 * Deterministic Featured colour tool (Mohammed
 * 2026-12-28: "build smth that can help u").
 *
 * One classifier judges every Featured colour at the
 * lightness it will actually RENDER at, because that is
 * where the failures happened: Dune's real amber art
 * (#D0962B, hue 39) passed sampling, then the panel
 * darkened it to L=0.13-0.20 and dark amber IS brown.
 * A colour is only allowed if its rendered panel stops
 * are allowed.
 *
 * Banned, no exceptions: brown, olive, yellow-green,
 * muted, skin, charcoal. Colours come from the art;
 * the only transformation ever applied is the nearest
 * vivid shade of the SAME hue (warm amber renders as
 * vivid burnt orange instead of brown). No invented
 * family, no random, no steering.
 */
enum class FeaturedTone {
    ALLOWED, BROWN, OLIVE, YELLOW_GREEN, MUTED, SKIN,
    CHARCOAL,
}

data class FeaturedHsl(
    val hue: Float,
    val saturation: Float,
    val lightness: Float,
)

object FeaturedColorTool {
    /** Panel lightness stops for ordinary hues. */
    val panelLightness = listOf(0.20f, 0.16f, 0.13f)

    /**
     * Warm hues (orange/amber/gold) render brown at
     * ordinary panel lightness, so they render at the
     * nearest vivid shade of the same hue instead.
     */
    val warmPanelLightness = listOf(0.38f, 0.34f, 0.31f)

    fun hslOf(color: Color): FeaturedHsl {
        val r = color.red
        val g = color.green
        val b = color.blue
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val lightness = (max + min) / 2f
        if (delta <= 0.001f) {
            return FeaturedHsl(0f, 0f, lightness)
        }
        val hue = when (max) {
            r -> ((g - b) / delta + 6f) % 6f * 60f
            g -> ((b - r) / delta + 2f) * 60f
            else -> ((r - g) / delta + 4f) * 60f
        }
        val denom = 1f - abs(2f * lightness - 1f)
        val saturation = if (denom <= 0.001f) {
            0f
        } else {
            (delta / denom).coerceIn(0f, 1f)
        }
        return FeaturedHsl(hue, saturation, lightness)
    }

    /**
     * Judge one rendered colour. Brown is dark
     * orange/amber/yellow whatever its saturation
     * (Dune panel #403000: hue 45, sat 1.0, L 0.13).
     * Slate-blue from real art (hue ~209, sat ~0.22)
     * is allowed: muted means near-grey, not slate.
     */
    fun classify(hsl: FeaturedHsl): FeaturedTone {
        val (hue, sat, light) = hsl
        if (sat < 0.07f) return FeaturedTone.CHARCOAL
        if (hue in 58f..98f) {
            return if (light < 0.32f) {
                FeaturedTone.OLIVE
            } else {
                FeaturedTone.YELLOW_GREEN
            }
        }
        if (hue in 10f..58f && light < 0.30f) {
            return FeaturedTone.BROWN
        }
        if (sat < 0.15f) return FeaturedTone.MUTED
        return FeaturedTone.ALLOWED
    }

    fun classify(color: Color): FeaturedTone =
        classify(hslOf(color))

    /** Skin-tone candidate (faces), judged on the art
     * colour itself, not the rendered panel. Sand /
     * explosion amber (r-b large) is not skin. */
    fun isSkin(color: Color): Boolean {
        val hsl = hslOf(color)
        val max = maxOf(color.red, color.green, color.blue)
        val delta = max -
            minOf(color.red, color.green, color.blue)
        val hsvSat = if (max <= 0f) 0f else delta / max
        return hsl.hue in 5f..48f &&
            color.red > color.green &&
            color.green > color.blue &&
            hsvSat in 0.12f..0.68f &&
            max in 0.25f..0.98f &&
            (color.red - color.blue) in 0.08f..0.48f
    }

    private fun isWarm(hue: Float): Boolean =
        hue in 10f..58f

    /**
     * Rendered panel stops for an art colour: same hue,
     * saturation preserved (slate stays slate, red stays
     * red), except warm hues lift to vivid same-hue
     * lightness so they can never render brown, and a
     * muted-but-real colour lifts saturation only to
     * the allowed floor, hue untouched.
     */
    fun panelStops(color: Color): List<Color> {
        val hsl = hslOf(color)
        val warm = isWarm(hsl.hue)
        val sat = if (warm) {
            hsl.saturation.coerceIn(0.72f, 0.88f)
        } else {
            hsl.saturation.coerceIn(0.16f, 0.85f)
        }
        val lightness = if (warm) {
            warmPanelLightness
        } else {
            panelLightness
        }
        return lightness.map { light ->
            Color.hsl(hsl.hue, sat, light)
        }
    }

    /** Every rendered stop must classify ALLOWED. */
    fun rendersAllowed(color: Color): Boolean =
        panelStops(color).all {
            classify(it) == FeaturedTone.ALLOWED
        }

    /**
     * A candidate may pick the panel colour only if it
     * is not a banned art tone and renders allowed.
     * Warm amber/gold candidates are allowed: they
     * render as vivid same-hue shades, never brown.
     */
    fun isAllowedCandidate(color: Color): Boolean {
        if (isSkin(color)) return false
        val hsl = hslOf(color)
        if (hsl.saturation < 0.07f) return false
        if (hsl.hue in 58f..98f) return false
        if (hsl.saturation < 0.15f) return false
        // Dark warm art colour is brown itself; a bright
        // warm cluster is amber/orange art and renders
        // vivid. The boundary is rendered lightness.
        if (isWarm(hsl.hue) && hsl.lightness < 0.30f) {
            return false
        }
        return rendersAllowed(color)
    }

    /**
     * Nearest vivid shade of the same hue, used only
     * when the art offers no allowed colour at all.
     * Hue is preserved exactly; family never changes.
     * Olive/yellow-green hues are banned families, so
     * they have no vivid same-hue shade: null.
     */
    fun vividSameHue(color: Color): Color? {
        val hsl = hslOf(color)
        if (hsl.hue in 58f..98f) return null
        if (hsl.saturation < 0.07f) return null
        val vivid = Color.hsl(
            hsl.hue,
            hsl.saturation.coerceIn(0.72f, 0.88f),
            0.38f,
        )
        return vivid.takeIf { isAllowedCandidate(it) }
    }

    /**
     * Sanitize one poster's ranked art candidates:
     * banned candidates drop out while any allowed real
     * colour exists (dominant allowed wins, duplicate
     * spends next real). Only when nothing allowed
     * exists does the dominant banned colour become its
     * vivid same-hue shade. Empty only for grey/olive
     * -only art, where inventing would be a lie.
     */
    fun sanitize(
        candidates: List<FeaturedColorCandidate>,
    ): List<FeaturedColorCandidate> {
        val allowed = candidates.filter {
            isAllowedCandidate(it.color)
        }
        if (allowed.isNotEmpty()) return allowed
        val vivid = candidates.firstNotNullOfOrNull {
            vividSameHue(it.color)?.let { color ->
                FeaturedColorCandidate(color, it.weight)
            }
        }
        return listOfNotNull(vivid)
    }

    /** WCAG contrast of white text on [color]. */
    fun whiteContrast(color: Color): Float {
        fun lin(c: Float): Float =
            if (c <= 0.03928f) c / 12.92f
            else Math.pow(
                ((c + 0.055f) / 1.055f).toDouble(), 2.4,
            ).toFloat()
        val lum = 0.2126f * lin(color.red) +
            0.7152f * lin(color.green) +
            0.0722f * lin(color.blue)
        return 1.05f / (lum + 0.05f)
    }

    /**
     * Featured button colours from the same art colour
     * as the card (Mohammed approved preview
     * 2026-12-28, Classic + Tilted): Play is a brighter
     * shade of the card family, Details/My List/heart
     * the deep shade, both with a light same-family
     * outline. Play lightness is capped per hue so the
     * white label stays >= 4.6:1, but warm hues never
     * drop below L=0.31 (below that is brown, banned).
     * Unsampled charcoal stays neutral grey.
     */
    data class ButtonColors(
        val play: List<Color>,
        val deep: List<Color>,
        val outline: Color,
    )

    fun buttonColors(color: Color): ButtonColors {
        val hsl = hslOf(color)
        if (hsl.saturation < 0.07f) {
            return ButtonColors(
                play = listOf(
                    Color.hsl(0f, 0f, 0.30f),
                    Color.hsl(0f, 0f, 0.22f),
                ),
                deep = listOf(
                    Color.hsl(0f, 0f, 0.15f),
                    Color.hsl(0f, 0f, 0.11f),
                ),
                outline = Color.White.copy(alpha = 0.55f),
            )
        }
        val warm = isWarm(hsl.hue)
        // Yellow-leaning warm hues cap saturation lower:
        // at the L=0.31 no-brown floor, vivid yellow
        // cannot reach 4.5:1 white contrast otherwise.
        val sat = if (warm && hsl.hue >= 48f) {
            hsl.saturation.coerceIn(0.40f, 0.50f)
        } else if (warm) {
            hsl.saturation.coerceIn(0.55f, 0.72f)
        } else {
            hsl.saturation.coerceIn(0.35f, 0.85f)
        }
        val floor = if (warm) 0.31f else 0.20f
        var playLight = 0.46f
        while (playLight > floor &&
            whiteContrast(
                Color.hsl(hsl.hue, sat, playLight),
            ) < 4.6f
        ) {
            playLight -= 0.01f
        }
        val playEnd = maxOf(floor, playLight - 0.07f)
        val deep = if (warm) {
            listOf(
                Color.hsl(hsl.hue, sat, 0.32f),
                Color.hsl(hsl.hue, sat, 0.31f),
            )
        } else {
            listOf(
                Color.hsl(hsl.hue, sat, 0.15f),
                Color.hsl(hsl.hue, sat, 0.11f),
            )
        }
        return ButtonColors(
            play = listOf(
                Color.hsl(hsl.hue, sat, playLight),
                Color.hsl(hsl.hue, sat, playEnd),
            ),
            deep = deep,
            outline = Color.hsl(
                hsl.hue,
                hsl.saturation.coerceIn(0.35f, 0.65f),
                0.80f,
            ),
        )
    }

    /** 30-degree family bucket; duplicates are family
     * repeats, not just identical hues. */
    fun familyOf(color: Color): Int =
        (hslOf(color).hue / 30f).toInt() % 12
}

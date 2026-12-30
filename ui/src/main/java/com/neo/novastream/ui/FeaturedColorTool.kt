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
 * muted, skin, charcoal. Colours come from the art.
 * Warm amber/gold cannot be a large panel fill at any
 * lightness Mohammed accepts: dark is brown, lifted
 * is mustard (his Dune screenshot, v1.2.347). Approved
 * Art Bleed Seam (2026-12-28): warm art hue lives in
 * the words, Play, seam and glow; the large panel is
 * its deep plum companion. No random, no steering of
 * the art hue itself.
 */
/** Never-charcoal primary for Art Colour cards
 *  before a palette exists (peek normally always
 *  returns one): curated Teal panel colour. */
val CuratedFallbackPrimary: Color
    get() = com.neo.novastream.ui.colour.CuratedPalette
        .TEAL.panel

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

    /** Deep plum companion panel for warm art.
     * A Plum Play preview (Mohammed 2026-12-29):
     * panel #3D1030 -> #240818 at companion hue ~308,
     * expressed as hue/saturation/lightness offsets so
     * every warm title derives from its own companion. */
    val warmPanelLightness = listOf(0.151f, 0.12f, 0.086f)

    /**
     * Companion panel hue for warm art (10..58): deep
     * plum-magenta, varying with the art hue so Dune
     * amber (39) lands ~308, orange ~322, gold ~294.
     * Warm words keep the art hue; panel, Play, deep
     * buttons and glow use this plum family so orange
     * Play never clashes with the plum panel.
     */
    fun warmPanelHue(hue: Float): Float =
        (330f - (hue - 10f).coerceIn(0f, 48f) * 0.75f)
            .coerceIn(285f, 330f)

    fun isWarmArt(color: Color): Boolean =
        isWarm(hslOf(color).hue) &&
            hslOf(color).saturation >= 0.07f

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
     * red), except warm hues use the deep plum companion
     * (dark warm = brown, lifted warm = mustard; both
     * banned by Mohammed). A muted-but-real colour lifts
     * saturation only to the allowed floor, hue untouched.
     */
    fun panelStops(color: Color): List<Color> {
        val hsl = hslOf(color)
        val warm = isWarm(hsl.hue) &&
            hsl.saturation >= 0.07f
        if (warm) {
            val base = warmPanelHue(hsl.hue)
            // Preview stops at base ~308:
            // #3D1030 (h+9, s.584, l.151) ->
            // #240818 (h+18, s.636, l.086).
            return listOf(
                Color.hsl(base + 9f, 0.584f, 0.151f),
                Color.hsl(base + 14f, 0.61f, 0.12f),
                Color.hsl(base + 18f, 0.636f, 0.086f),
            )
        }
        val sat = hsl.saturation.coerceIn(0.16f, 0.85f)
        return panelLightness.map { light ->
            Color.hsl(hsl.hue, sat, light)
        }
    }

    /**
     * Art Bleed Seam (Mohammed chose B 2026-12-28,
     * glow behind card from poster art 2026-12-29):
     * vivid art hue for the thin seam and the ambient
     * glow behind the card, panel companion as second
     * glow colour. Static only: no 3D, no card motion.
     * Coloured shadow still excluded (crash suspect).
     */
    fun seamColor(color: Color): Color {
        val hsl = hslOf(color)
        if (hsl.saturation < 0.07f) {
            return Color.White.copy(alpha = 0.55f)
        }
        return Color.hsl(
            hsl.hue,
            hsl.saturation.coerceIn(0.55f, 0.90f),
            0.52f,
        )
    }



    fun bleedColors(
        color: Color,
        secondary: Color? = null,
    ): List<Color> {
        val hsl = hslOf(color)
        if (hsl.saturation < 0.07f) {
            // Grey/unsampled art: still THREE stops.
            // v1.2.351 returned two and the glow shader
            // read colours[2] -> length=2 index=2 crash
            // on the GT 6 (API 37 shader path).
            // Equal Light (Mohammed B 2026-12-29): grey
            // lifted too so every card glows equally.
            return listOf(
                Color.hsl(0f, 0f, 0.60f),
                Color.hsl(0f, 0f, 0.40f),
                Color.hsl(0f, 0f, 0.60f),
            )
        }
        if (isWarm(hsl.hue)) {
            // A Plum Play glow: #E58BB4 -> #7E1E4F at
            // companion ~308 (h+25/s.634/l.722 ->
            // h+21/s.615/l.306), three stops always.
            val base = warmPanelHue(hsl.hue)
            // B Vivid: saturation/lightness lifted to the
            // preview strength, hue family unchanged.
            val light = Color.hsl(base + 25f, 0.70f, 0.74f)
            val deep = Color.hsl(base + 21f, 0.68f, 0.34f)
            return listOf(light, deep, light)
        }
        // Equal Light + Wider (Mohammed B 2026-12-29):
        // normalize every branch to [light, deep, light]
        // at Digger pink's lightness floor. Same alpha/
        // spread previously looked weaker for dark blue
        // because its stops were far darker (L 0.42/0.20
        // vs pink 0.722). Hue stays the poster colour.
        // B Vivid preview strength: saturation floor
        // 0.72 (was 0.63), lightness 0.74 (was 0.72).
        val light = Color.hsl(
            hsl.hue,
            hsl.saturation.coerceIn(0.72f, 0.92f),
            0.74f,
        )
        val cleanSecondary = secondary?.takeIf {
            isAllowedCandidate(it)
        }
        val companionHsl = cleanSecondary?.let { hslOf(it) }
        val deep = Color.hsl(
            companionHsl?.hue ?: hsl.hue,
            (companionHsl?.saturation ?: hsl.saturation)
                .coerceIn(0.65f, 0.88f),
            0.46f,
        )
        return listOf(light, deep, light)
    }

    /**
     * Featured card outline/rim (Mohammed 2026-12-29):
     * follows the Featured card/poster colour, never the
     * app accent. Warm = A plum family, non-warm = poster
     * palette, grey = neutral. Three stops always.
     */
    fun rimColors(
        color: Color,
        secondary: Color? = null,
    ): List<Color> {
        val hsl = hslOf(color)
        if (hsl.saturation < 0.07f) {
            val grey = Color.hsl(0f, 0f, 0.55f)
            return listOf(grey, Color.hsl(0f, 0f, 0.35f), grey)
        }
        if (isWarm(hsl.hue)) {
            val base = warmPanelHue(hsl.hue)
            val light = Color.hsl(base + 25f, 0.634f, 0.722f)
            val deep = Color.hsl(base + 21f, 0.615f, 0.42f)
            return listOf(light, deep, light)
        }
        val vivid = Color.hsl(
            hsl.hue,
            hsl.saturation.coerceIn(0.55f, 0.90f),
            0.58f,
        )
        val companion = secondary?.takeIf {
            isAllowedCandidate(it)
        }?.let { seamColor(it) }
            ?: Color.hsl(
                hsl.hue,
                hsl.saturation.coerceIn(0.45f, 0.80f),
                0.38f,
            )
        return listOf(vivid, companion, vivid)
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
     * the deep shade, both with a light outline. Play
     * lightness is capped per hue so the white label
     * stays >= 4.6:1. Warm art: A Plum Play joins the
     * plum panel family (orange Play clashed), Details/
     * My List/heart flat deep plum, filled never empty.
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
        if (warm) {
            // A Plum Play (Mohammed 2026-12-29): Play
            // joins the plum family, brighter than panel
            // but harmonized; no orange clash. Preview
            // at companion ~308: Play #B83A6B ->
            // #7E1E4F, deep flat #35102B, outline
            // #E58BB4. Derived from companion hue.
            val base = warmPanelHue(hsl.hue)
            var playLight = 0.475f
            while (playLight > 0.35f &&
                whiteContrast(
                    Color.hsl(base + 29f, 0.521f, playLight),
                ) < 5.45f
            ) {
                playLight -= 0.005f
            }
            val flat = Color.hsl(base + 8f, 0.536f, 0.135f)
            return ButtonColors(
                play = listOf(
                    Color.hsl(base + 29f, 0.521f, playLight),
                    Color.hsl(base + 21f, 0.615f, 0.306f),
                ),
                deep = listOf(flat, flat),
                outline = Color.hsl(
                    base + 25f, 0.634f, 0.722f,
                ),
            )
        }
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
            val plum = warmPanelHue(hsl.hue)
            listOf(
                Color.hsl(plum, 0.50f, 0.19f),
                Color.hsl(plum, 0.50f, 0.14f),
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
            outline = if (warm) {
                Color.hsl(
                    warmPanelHue(hsl.hue), 0.65f, 0.72f,
                )
            } else {
                Color.hsl(
                    hsl.hue,
                    hsl.saturation.coerceIn(0.35f, 0.65f),
                    0.80f,
                )
            },
        )
    }


    /** Title-card Full Art colours (Mohammed approved
     *  preview 2026-12-29): stronger art panel, art
     *  outline, readable Featured-mechanic gradient
     *  title. No glow. Warm = plum/peach harmony,
     *  grey = neutral charcoal. */
    data class TitleCardColors(
        val panel: List<Color>,
        val outline: Color,
        val titleFill: List<Color>,
        val titleOutline: List<Color>,
        val meta: Color,
    )

    fun titleCardColors(color: Color): TitleCardColors {
        val hsl = hslOf(color)
        if (hsl.saturation < 0.07f) {
            return TitleCardColors(
                panel = listOf(
                    Color.hsl(0f, 0f, 0.22f),
                    Color.hsl(0f, 0f, 0.12f),
                ),
                outline = Color.hsl(0f, 0f, 0.62f),
                titleFill = listOf(
                    Color.hsl(0f, 0f, 0.96f),
                    Color.hsl(0f, 0f, 0.82f),
                ),
                titleOutline = listOf(
                    Color.hsl(0f, 0f, 0.30f),
                    Color.hsl(0f, 0f, 0.20f),
                ),
                meta = Color.hsl(0f, 0f, 0.82f),
            )
        }
        val warm = isWarm(hsl.hue)
        val panelHue = if (warm) {
            warmPanelHue(hsl.hue) + 14f
        } else {
            hsl.hue
        }
        val titleHue = if (warm) {
            warmPanelHue(hsl.hue) + 25f
        } else {
            hsl.hue
        }
        return TitleCardColors(
            panel = listOf(
                Color.hsl(panelHue, 0.78f, 0.30f),
                Color.hsl(panelHue, 0.72f, 0.14f),
            ),
            outline = Color.hsl(panelHue, 0.85f, 0.62f),
            titleFill = listOf(
                Color.hsl(titleHue, 0.35f, 0.96f),
                Color.hsl(titleHue, 0.65f, 0.82f),
            ),
            titleOutline = listOf(
                Color.hsl(panelHue, 0.70f, 0.30f),
                Color.hsl(panelHue, 0.70f, 0.20f),
            ),
            meta = Color.hsl(titleHue, 0.45f, 0.84f),
        )
    }

    /**
     * Representative RENDERED title-card panel colour
     * for an art colour: the OKLab mean of the two
     * panel gradient stops titleCardColors actually
     * paints. The Colour Engine's Delta E law judges
     * this colour, never the raw art hue (warm art
     * renders plum, dark stops compress hue gaps).
     */
    fun titleCardPanelRepresentative(color: Color): Color {
        val stops = titleCardColors(color).panel
        val labs = stops.map {
            com.neo.novastream.ui.colour.OkLab.of(it)
        }
        val mean = com.neo.novastream.ui.colour.OkLab(
            labs.map { it.l }.average().toFloat(),
            labs.map { it.a }.average().toFloat(),
            labs.map { it.b }.average().toFloat(),
        )
        return com.neo.novastream.ui.colour.Oklch.color(
            mean.l, mean.chroma, mean.hue,
        )
    }

    /**
     * Title-card colours for an explicit rendered
     * panel colour (Colour Engine curated fallback /
     * derived / lightness-variant candidates, palette
     * v2 OKLCH families). The panel colour IS the
     * representative: gradient runs L+0.07 -> L-0.09
     * at the same OKLCH hue so its OKLab mean is the
     * panel colour the solver judged. This is how a
     * vivid orange panel renders orange instead of
     * the warm-art plum companion; extracted art
     * colours keep titleCardColors exactly as before.
     * Featured panel/button/glow paths are untouched.
     */
    fun titleCardColorsForPanel(panel: Color): TitleCardColors {
        val lab = com.neo.novastream.ui.colour.OkLab.of(panel)
        val hue = lab.hue
        fun at(
            lightness: Float,
            chromaScale: Float = 1f,
        ): Color = com.neo.novastream.ui.colour.Oklch.color(
            lightness.coerceIn(0.05f, 0.95f),
            lab.chroma * chromaScale,
            hue,
        )
        return TitleCardColors(
            panel = listOf(
                at(lab.l + 0.07f),
                at(lab.l - 0.09f, 0.92f),
            ),
            outline = at(lab.l + 0.30f, 0.95f),
            titleFill = listOf(
                at(0.96f, 0.18f),
                at(0.84f, 0.42f),
            ),
            titleOutline = listOf(
                at(lab.l + 0.02f, 0.85f),
                at(lab.l - 0.08f, 0.85f),
            ),
            meta = at(0.86f, 0.38f),
        )
    }

    /** Rendered family for neighbour-distinct checks:
     *  warm art renders plum, so plum is its family. */
    fun renderedFamilyOf(color: Color): Int {
        val hsl = hslOf(color)
        if (hsl.saturation < 0.07f) return -1
        val hue = if (isWarm(hsl.hue)) {
            warmPanelHue(hsl.hue)
        } else {
            hsl.hue
        }
        return (hue / 30f).toInt() % 12
    }

    /** Rendered panel hue (warm -> plum), null grey. */
    fun renderedHueOf(color: Color): Float? {
        val hsl = hslOf(color)
        if (hsl.saturation < 0.07f) return null
        return if (isWarm(hsl.hue)) {
            warmPanelHue(hsl.hue) + 14f
        } else {
            hsl.hue
        }
    }

    /**
     * Perceptual mega-family (Mohammed 2026-12-29,
     * Colour Engine): warm plum/rose/red/orange
     * (285-45) is ONE family — plum beside red is a
     * repeat; green/teal/cyan (75-192) is ONE;
     * blue 192-257; violet 257-285; gold 45-75.
     * -1 charcoal, 0 green, 1 blue, 2 violet,
     * 3 warm, 4 gold. Judged on rendered panel hue.
     */
    fun perceptualFamilyOf(color: Color): Int {
        val hue = renderedHueOf(color) ?: return -1
        return when {
            hue >= 285f || hue < 45f -> 3
            hue < 75f -> 4
            hue < 192f -> 0
            hue < 257f -> 1
            else -> 2
        }
    }

    fun hueDistance(a: Float, b: Float): Float {
        val d = kotlin.math.abs(a - b) % 360f
        return minOf(d, 360f - d)
    }

    /** Encode assigned primary/secondary for the
     *  persisted per-title cache (ARGB hex). */
    fun encodePalette(
        primary: Color,
        secondary: Color?,
    ): String {
        fun hex(c: Color): String =
            "%08x".format(c.value.toLong() ushr 32)
        return hex(primary) + "," +
            (secondary?.let { hex(it) } ?: "")
    }

    /** Persist the whole candidate pool (top 12,
     *  weights) under |c9 so a restored colour is a
     *  candidate that can yield to a neighbour,
     *  never a pin (Colour Engine, 2026-12-29). */
    fun encodePaletteWithCandidates(
        primary: Color,
        secondary: Color?,
        candidates: List<FeaturedColorCandidate>,
    ): String {
        fun hex(c: Color): String =
            "%08x".format(c.value.toLong() ushr 32)
        // Never persist charcoal in the pool.
        val pool = candidates
            .filter { hslOf(it.color).saturation >= 0.07f }
            .take(12).joinToString(";") {
            hex(it.color) + ":" +
                "%.3f".format(it.weight)
        }
        return encodePalette(primary, secondary) +
            "|" + pool
    }

    fun decodeCandidates(
        raw: String?,
    ): List<FeaturedColorCandidate> {
        val pool = raw?.substringAfter('|', "")
            .orEmpty()
        if (pool.isBlank()) return emptyList()
        return pool.split(";").mapNotNull { part ->
            val bits = part.split(":")
            val color = bits.getOrNull(0)
                ?.toLongOrNull(16)?.let {
                    Color((it shl 32).toULong())
                } ?: return@mapNotNull null
            FeaturedColorCandidate(
                color,
                bits.getOrNull(1)?.toFloatOrNull()
                    ?.takeIf { it > 0f && it <= 2f }
                    ?: 0.5f,
            )
        }.filter {
            hslOf(it.color).saturation >= 0.07f
        }.take(12)
    }

    fun decodePalette(raw: String?): Pair<Color, Color?>? {
        if (raw.isNullOrBlank()) return null
        // Strip |pool first, else secondary
        // field is "secondary|pool" and never parses.
        val parts = raw.substringBefore('|').split(",")
        fun parse(s: String): Color? =
            s.toLongOrNull(16)?.let {
                Color((it shl 32).toULong())
            }
        val primary = parts.getOrNull(0)?.let { parse(it) }
            ?: return null
        return primary to parts.getOrNull(1)
            ?.takeIf { it.isNotBlank() }?.let { parse(it) }
    }

    /** 30-degree family bucket; duplicates are family
     * repeats, not just identical hues. */
    fun familyOf(color: Color): Int =
        (hslOf(color).hue / 30f).toInt() % 12
}

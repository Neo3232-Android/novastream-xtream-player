package com.neo.novastream.ui

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.ThemeMode
import com.neo.novastream.data.TitleCardStyle

/** Data-saver preference mirrored from settings (poster sizing, hero autoplay). */
object DataSaverPrefs { var enabled: Boolean by mutableStateOf(false) }

/** Design theme: Nebula Silk (v1.2.49) = Aurora glass design with
 *  still glowy premium aurora borealis artwork background; Aurora (v1.2.35) = stylish
 *  glass design with moving nebula lights; Classic = previous look.
 *  Mirrored from settings like AnimationPrefs. */
object DesignPrefs {
    // Snapshot state (v1.2.56): plain vars let Compose skip
    // AmbientBackdrop on a theme switch, so Nebula Silk could keep
    // showing Aurora's backdrop. State-backed reads recompose.
    var aurora: Boolean by mutableStateOf(true)
    // Nebula Silk default (v1.2.71) so the very first frame before
    // settings load already shows the default theme, no Aurora flash.
    var nebulaSilk: Boolean by mutableStateOf(true)
    // AMOLED pure black (backlog D): AmbientBackdrop renders a
    // true-black box and skips the nebula bitmap entirely, so the
    // backdrop is #000000 (pixels off), not artwork over black.
    var amoledBlack: Boolean by mutableStateOf(false)
    // Title-card style mirror (Mohammed 2026-12-29):
    // Accent Cards calm premium default; Art Colour
    // keeps the OKLCH engine; Classic dark panel.
    var titleCardStyle: TitleCardStyle by
        mutableStateOf(TitleCardStyle.ACCENT)
    val titleCardArtColour: Boolean
        get() = titleCardStyle ==
            TitleCardStyle.ART_COLOUR
    val titleCardAccent: Boolean
        get() = titleCardStyle ==
            TitleCardStyle.ACCENT
}

/** Global animation preference, mirrored from settings (read by components). */
object AnimationPrefs {
    var bouncy: Boolean by mutableStateOf(true)

    /**
     * Reduce motion (audit2 #45): bouncy=false only calmed
     * springs; infinite transitions (shimmer, splash, logo
     * pulse, loading orbs) kept running. Components with
     * endless animation read this and render their static
     * frame instead. Animation v2 entrance/press is
     * untouched when the toggle is off (default).
     */
    var reduceMotion: Boolean by mutableStateOf(false)

    fun <T> springSpec() = if (bouncy) {
        spring<T>(
            dampingRatio = 0.5f,
            stiffness = 260f,
        )
    } else {
        spring<T>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        )
    }

    /** Big overshoot pop (heart, chip select, play/pause, nav icon). */
    fun <T> popSpec() = if (bouncy) {
        spring<T>(dampingRatio = 0.34f, stiffness = 420f)
    } else {
        spring<T>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        )
    }

    /** Snappy press squash with a lively bounce-back on release. */
    fun <T> pressSpec() = if (bouncy) {
        spring<T>(dampingRatio = 0.42f, stiffness = 520f)
    } else {
        spring<T>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        )
    }

    /** Whole-screen entrance: firm enough to feel instant, soft landing. */
    fun <T> screenSpec() = if (bouncy) {
        spring<T>(dampingRatio = 0.68f, stiffness = 260f)
    } else {
        spring<T>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        )
    }
}

/**
 * Consolidated design tokens (audit D): the sizes/radii/colors
 * the button/chip/pill/toast components used to hardcode inline.
 * Values are byte-identical to the literals they replace — this
 * is consolidation only, no design change. New components read
 * tokens from here instead of inventing one-off numbers.
 */
object NovaTokens {
    /** Minimum touch target (Material / TalkBack / D-pad). */
    val TouchTarget = 48.dp
    val ButtonMinHeight = 50.dp
    val ChipVisualHeight = 42.dp
    const val PillRadiusPercent = 50
    val OptionRowRadius = 18.dp
    // Card/poster slice (structure batch): identical values to
    // the literals they replace in ComponentsCards/Poster.
    val CardRadius = 20.dp
    val PosterRadius = 18.dp
    val CardInnerRadius = 12.dp
    val CardShape = RoundedCornerShape(CardRadius)
    val PosterShape = RoundedCornerShape(PosterRadius)
    val PillShape = RoundedCornerShape(PillRadiusPercent)
    val FocusRingWidth = 2.dp
    /** Section/quality pill surface (was 0xFF1C1E3E inline). */
    val PillSurface = Color(0xFF1C1E3E)
    const val PillSurfaceAlpha = 0.72f
    /** Destructive gradient (was inline in DangerButton). */
    val DangerStart = Color(0xFF8E2DE2)
    val DangerEnd = Color(0xFFFF416C)
    val dangerGradient: Brush
        get() = Brush.horizontalGradient(listOf(DangerStart, DangerEnd))
    /** Toast pill gradient ends (was inline in NovaToastHost). */
    val ToastSurfaceStart = Color(0xFF17142E)
    val ToastSurfaceEnd = Color(0xFF0B1030)
}

/**
 * NovaStream design tokens — cinematic streaming look:
 * near-black surfaces, violet → magenta → cyan accent gradient,
 * glass panels with hairline borders.
 */
object NovaColors {
    // Surface tokens: driven by the THEME PACK only (v1.2.75).
    // Pack = surfaces / background / cards / borders / mood;
    // accent = highlights only. They combine independently —
    // neither resets the other. Snapshot state so a pack tap
    // recolors every card/border/backdrop reading these.
    var Ink by mutableStateOf(Color(0xFF05050A))
    var InkRaised by mutableStateOf(Color(0xFF0B0B16))
    var InkCard by mutableStateOf(Color(0xFF12121F))
    var InkCardSoft by mutableStateOf(Color(0xFF1A1A2B))
    var InkHighest by mutableStateOf(Color(0xFF222238))
    var packOutline by mutableStateOf(Color(0xFF3A3A52))
    var packOutlineVariant by mutableStateOf(Color(0xFF262640))
    /** Pack mood colors (backdrop pools, card rims, glass tint). */
    var packMood: List<Color> by mutableStateOf(
        listOf(Color(0xFF8B5CF6), Color(0xFF22D3EE), Color(0xFFEC4899))
    )

    // Light-mode theme-pack tokens (backlog D): the light scheme
    // and every light branch in Components/Screens used to be
    // hardcoded lavender-white whatever pack was picked, so the
    // pack only existed in dark mode. These are derived from the
    // pack mood in applyPack (mood blended toward white); the
    // on-dark Ink/Text tokens above are NOT flipped, because
    // always-dark surfaces (player, Watch Together sheet, update
    // dialog) read them in both modes.
    var lightBackground by mutableStateOf(Color(0xFFF6F5FC))
    var lightSurface by mutableStateOf(Color(0xFFFCFBFF))
    var lightSurfaceVariant by mutableStateOf(Color(0xFFECEAF8))
    var lightOutline by mutableStateOf(Color(0xFFB9B3E0))
    var lightOutlineVariant by mutableStateOf(Color(0xFFDDD9F2))
    var lightBackdropGradient: Brush by mutableStateOf(
        Brush.verticalGradient(listOf(Color(0xFFE7E2FA), Color(0xFFF6F5FC)))
    )

    // Accent trio: HIGHLIGHTS only (buttons, chips, selected
    // states, glows, primary). Driven by the accent-color choice
    // or Material You dynamic color — never by the theme pack.
    // Snapshot state so every highlight reading these tokens
    // recomposes the moment the choice changes.
    // Role tokens (legacy names): start / middle / end accent
    // roles. Initial values are Deep Ocean Glow, the default.
    var Violet by mutableStateOf(Color(0xFF38BDF8))
    var Magenta by mutableStateOf(Color(0xFF22D3EE))
    var Cyan by mutableStateOf(Color(0xFF0EA5E9))
    val Gold = Color(0xFFFBBF24)
    val LiveRed = Color(0xFFDC2626) // white LIVE text 4.83:1 (was EF4444, 3.76:1)
    val HeartPink = Color(0xFFF43F5E)

    val TextPrimary = Color(0xFFF5F5FA)
    var TextSecondary by mutableStateOf(Color(0xFFC9C9DC))
    var TextTertiary by mutableStateOf(Color(0xFFA7A7BE))

    /** Signature accent gradient (accent highlights / dynamic). */
    var accentColors: List<Color> by mutableStateOf(
        listOf(
            Color(0xFF061E3A), Color(0xFF075985),
            Color(0xFF0369A1), Color(0xFF0E7490),
        ),
    )
    var accentGradient: Brush by mutableStateOf(Brush.horizontalGradient(accentColors))
    var accentGradientDiagonal: Brush by mutableStateOf(Brush.linearGradient(accentColors))

    /** Vertical form of the signature gradient for the slim
     *  section tick beside Facts / Tune recommendations / Cast /
     *  Director / every SectionHeader (v1.2.166, Mohammed: every
     *  vertical line the same colour as Facts, changing with the
     *  theme). The horizontal brush on a 4dp-wide tick only ever
     *  showed its middle slice (solid pink), so the ticks looked
     *  different from Facts' vertical violet->pink->cyan. One
     *  shared token: all ticks are identical by construction and
     *  follow the accent/theme trio via setAccents. */
    var accentGradientVertical: Brush by mutableStateOf(Brush.verticalGradient(accentColors))

    /**
     * Contrast-safe accent gradient for surfaces carrying
     * WHITE text (primary buttons, selected nav pill —
     * audit1 #44): white on the raw cyan stop is ~1.8:1.
     * Each stop is darkened only until white reaches
     * 4.5:1; hue family and order are unchanged, and the
     * raw accentGradient still drives glows/borders/
     * progress where no text sits. Preview-needed: the
     * cyan end reads deeper teal on buttons/nav.
     */
    var accentColorsContrastSafe: List<Color> by mutableStateOf(
        accentColors.map { contrastSafeForWhite(it) }
    )
    var accentGradientContrastSafe: Brush by mutableStateOf(
        Brush.horizontalGradient(accentColorsContrastSafe)
    )
    var accentGradientDiagonalContrastSafe: Brush by mutableStateOf(
        Brush.linearGradient(accentColorsContrastSafe)
    )

    /** Accent Cards (Mohammed 2026-12-29): calm premium
     *  title-card panel/outline/title/meta derived once
     *  from the selected accent (or wallpaper/dynamic
     *  palette). Shared brushes: every card reads the
     *  same tokens, zero per-card colour work. Deep
     *  Ocean dark is the exact approved preview. */
    data class AccentCardColors(
        val panel: List<Color>,
        val outline: List<Color>,
        val title: Color,
        val meta: Color,
    )
    var accentCardColors: AccentCardColors by mutableStateOf(
        accentCardColorsFor(
            accentPalette("deepocean", dark = true),
            dark = true, amoled = false,
        ),
    )
    var accentCardPanelBrush: Brush by mutableStateOf(
        Brush.verticalGradient(accentCardColors.panel),
    )
    var accentCardOutlineBrush: Brush by mutableStateOf(
        Brush.linearGradient(accentCardColors.outline),
    )
    private var accentPaletteCurrent: AccentPalette =
        accentPalette("deepocean", dark = true)
    private var accentDark: Boolean = true
    private var accentAmoled: Boolean = false

    private fun refreshAccentCard() {
        val next = accentCardColorsFor(
            accentPaletteCurrent, accentDark,
            accentAmoled && accentDark,
        )
        if (next == accentCardColors) return
        accentCardColors = next
        accentCardPanelBrush =
            Brush.verticalGradient(next.panel)
        accentCardOutlineBrush =
            Brush.linearGradient(next.outline)
    }

    /** Pure derivation, unit-tested for every accent,
     *  dynamic palette, light and AMOLED: title >= 7:1,
     *  meta >= 4.5:1 against every panel stop. */
    internal fun accentCardColorsFor(
        palette: AccentPalette,
        dark: Boolean,
        amoled: Boolean,
    ): AccentCardColors {
        val deepOcean = palette.stops == listOf(
            Color(0xFF061E3A), Color(0xFF075985),
            Color(0xFF0369A1), Color(0xFF0E7490),
        )
        if (deepOcean && dark && !amoled) {
            return AccentCardColors(
                panel = listOf(
                    Color(0xFF07233D), Color(0xFF09304E),
                    Color(0xFF0A3A59), Color(0xFF0A4256),
                ),
                outline = listOf(
                    Color(0xFF38BDF8), Color(0xFF22D3EE),
                    Color(0xFF67E8F9),
                ),
                title = Color(0xFFEAF7FF),
                meta = Color(0xFFA9D6EE),
            )
        }
        fun readable(
            start: Color, panel: List<Color>,
            floor: Float, toward: Color,
        ): Color {
            var c = start
            var f = 0f
            while (panel.minOf { contrastRatio(c, it) } <
                floor && f < 1f
            ) {
                f += 0.04f
                c = start.blend(toward, f.coerceAtMost(1f))
            }
            return c
        }
        val panel = if (dark) {
            palette.stops.map { stop ->
                var c = if (amoled) {
                    stop.blend(Color.Black, 0.86f)
                } else {
                    stop.blend(Color(0xFF05050A), 0.58f)
                }
                var f = 0.58f
                while (!amoled &&
                    relativeLuminance(c) > 0.04f && f < 0.92f
                ) {
                    f += 0.04f
                    c = stop.blend(Color(0xFF05050A), f)
                }
                c
            }
        } else {
            palette.stops.mapIndexed { i, stop ->
                stop.blend(
                    Color.White, 0.90f - i * 0.02f,
                )
            }
        }
        val outline = listOf(
            palette.startRole, palette.midRole,
            palette.glow,
        ).map { c ->
            if (dark) c else readable(
                c, panel, 3f, Color.Black,
            )
        }
        val title = readable(
            if (dark) {
                palette.glow.blend(Color.White, 0.86f)
            } else {
                palette.startRole.blend(Color.Black, 0.55f)
            },
            panel, 7f,
            if (dark) Color.White else Color.Black,
        )
        val meta = readable(
            if (dark) {
                palette.glow.blend(Color.White, 0.45f)
            } else {
                palette.midRole.blend(Color.Black, 0.35f)
            },
            panel, 4.5f,
            if (dark) Color.White else Color.Black,
        )
        return AccentCardColors(panel, outline, title, meta)
    }

    /** Darken [color] until white text on it is >= 4.5:1. */
    fun contrastSafeForWhite(color: Color): Color {
        // Relative luminance ceiling for 4.5:1 with white:
        // (1.0 + 0.05) / (L + 0.05) >= 4.5  =>  L <= 0.1833.
        if (relativeLuminance(color) <= 0.1833f) return color
        var factor = 0.99f
        while (factor > 0.25f) {
            val scaled = Color(
                color.red * factor,
                color.green * factor,
                color.blue * factor,
                color.alpha,
            )
            if (relativeLuminance(scaled) <= 0.1833f) return scaled
            factor -= 0.01f
        }
        return Color(
            color.red * 0.25f, color.green * 0.25f,
            color.blue * 0.25f, color.alpha,
        )
    }

    private fun Color.darken(factor: Float): Color =
        Color(red * factor, green * factor, blue * factor, alpha)

    /**
     * One accent highlight: exact gradient [stops] plus the
     * start/middle/end role colors single-color surfaces read
     * (Violet/Magenta/Cyan tokens) and the [glow] edge color.
     * Deep Ocean Glow is 4 stops with a cyan edge/glow only;
     * every older accent is its exact previous trio.
     */
    data class AccentPalette(
        val stops: List<Color>,
        val startRole: Color,
        val midRole: Color,
        val endRole: Color,
        val glow: Color,
    )

    private fun setAccents(palette: AccentPalette) {
        accentPaletteCurrent = palette
        refreshAccentCard()
        val colors = palette.stops
        // Perf (v1.2.76): NovaStreamTheme runs on every UiState tick;
        // rewriting brushes (no structural equals) invalidated every
        // NovaColors reader app-wide each time. No-op if unchanged.
        if (accentColors == colors &&
            Violet == palette.startRole &&
            Magenta == palette.midRole &&
            Cyan == palette.endRole &&
            auroraGlowColor == palette.glow
        ) return
        accentColors = colors
        Violet = palette.startRole
        Magenta = palette.midRole
        Cyan = palette.endRole
        accentGradient = Brush.horizontalGradient(colors)
        accentGradientDiagonal = Brush.linearGradient(colors)
        accentGradientVertical = Brush.verticalGradient(colors)
        accentColorsContrastSafe =
            colors.map { contrastSafeForWhite(it) }
        accentGradientContrastSafe =
            Brush.horizontalGradient(accentColorsContrastSafe)
        accentGradientDiagonalContrastSafe =
            Brush.linearGradient(accentColorsContrastSafe)
        // Aurora BUTTONS are highlights, so they follow the accent.
        // Card rims/fills/glass are pack mood (applyPack below).
        auroraButtonFill = Brush.horizontalGradient(
            listOf(
                palette.endRole.darken(0.35f).copy(alpha = 0.55f),
                colors.first().darken(0.30f).copy(alpha = 0.50f),
                palette.midRole.darken(0.30f).copy(alpha = 0.55f),
            )
        )
        auroraButtonBorder = Brush.horizontalGradient(
            listOf(
                palette.glow.copy(alpha = 0.85f),
                palette.startRole.copy(alpha = 0.55f),
                palette.glow.copy(alpha = 0.85f),
            )
        )
        auroraGlowColor = palette.glow
    }

    private fun setAccents(colors: List<Color>) {
        // Dynamic-color trio: roles/glow are its exact stops.
        setAccents(
            AccentPalette(
                stops = colors,
                startRole = colors[0],
                midRole = colors[1],
                endRole = colors[2],
                glow = colors[2],
            ),
        )
    }

    private fun Color.blend(other: Color, fraction: Float): Color = Color(
        red + (other.red - red) * fraction,
        green + (other.green - green) * fraction,
        blue + (other.blue - blue) * fraction,
        alpha,
    )

    /** Theme-pack surface palette: background, raised surface,
     *  cards, borders and mood colors. Nova is the exact current
     *  look, so the default (Nebula Silk + Nova + indigo) and any
     *  stored Nova choice are unchanged. */
    data class PackPalette(
        val ink: Color, val raised: Color, val card: Color,
        val cardSoft: Color, val highest: Color,
        val outline: Color, val outlineVariant: Color,
        val backdropTop: Color, val backdropMid: Color,
        val mood: List<Color>,
    )

    fun packPalette(pack: String): PackPalette = when (pack) {
        "Sunset" -> PackPalette(
            Color(0xFF0D0508), Color(0xFF170A10), Color(0xFF22101A),
            Color(0xFF2E1622), Color(0xFF3A1E2C),
            Color(0xFF5A3444), Color(0xFF3D2230),
            Color(0xFF2E1020), Color(0xFF170A12),
            listOf(Color(0xFFF59E0B), Color(0xFFEF4444), Color(0xFFEC4899)),
        )
        "Ocean" -> PackPalette(
            Color(0xFF020812), Color(0xFF06121F), Color(0xFF0A1B2E),
            Color(0xFF10263D), Color(0xFF16314D),
            Color(0xFF2A4A66), Color(0xFF1B344D),
            Color(0xFF06263D), Color(0xFF04101E),
            listOf(Color(0xFF0EA5E9), Color(0xFF2563EB), Color(0xFF22D3EE)),
        )
        "Emerald" -> PackPalette(
            Color(0xFF020A07), Color(0xFF061510), Color(0xFF0A2018),
            Color(0xFF102B20), Color(0xFF16382A),
            Color(0xFF2A5240), Color(0xFF1B3A2C),
            Color(0xFF06301F), Color(0xFF04140D),
            listOf(Color(0xFF10B981), Color(0xFF059669), Color(0xFF84CC16)),
        )
        "Crimson" -> PackPalette(
            Color(0xFF0D0306), Color(0xFF17070D), Color(0xFF221016),
            Color(0xFF2E1620), Color(0xFF3A1E2A),
            Color(0xFF5A2E3E), Color(0xFF3D1F2A),
            Color(0xFF340A18), Color(0xFF17060D),
            listOf(Color(0xFFE11D48), Color(0xFFBE123C), Color(0xFFF97316)),
        )
        "Royal" -> PackPalette(
            Color(0xFF070512), Color(0xFF100B22), Color(0xFF181233),
            Color(0xFF211A45), Color(0xFF2B2257),
            Color(0xFF453A7A), Color(0xFF2E2654),
            Color(0xFF211254), Color(0xFF0D0820),
            listOf(Color(0xFF7C3AED), Color(0xFF4F46E5), Color(0xFFF59E0B)),
        )
        "Mono" -> PackPalette(
            Color(0xFF050505), Color(0xFF0D0D0D), Color(0xFF161616),
            Color(0xFF202020), Color(0xFF2A2A2A),
            Color(0xFF444444), Color(0xFF2E2E2E),
            Color(0xFF1C1C1C), Color(0xFF0D0D0D),
            listOf(Color(0xFF9CA3AF), Color(0xFF6B7280), Color(0xFFE5E7EB)),
        )
        else -> PackPalette(
            Color(0xFF05050A), Color(0xFF0B0B16), Color(0xFF12121F),
            Color(0xFF1A1A2B), Color(0xFF222238),
            Color(0xFF3A3A52), Color(0xFF262640),
            Color(0xFF17102E), Color(0xFF0A0A18),
            listOf(Color(0xFF8B5CF6), Color(0xFF22D3EE), Color(0xFFEC4899)),
        )
    }

    /** Light-mode surface tint for a pack (mood blended to white). */
    fun packLight(pack: String, fraction: Float): Color =
        packPalette(pack).mood[0].blend(Color.White, fraction)

    /**
     * Gradient stops for an accent-color choice. Deep Ocean
     * Glow (default, Mohammed-approved preview B) is the exact
     * 4-stop pure blue-cyan mix abyss -> ocean blue -> blue ->
     * cyan, with bright cyan reserved for edges/glow only,
     * never filled text. Indigo keeps its exact previous
     * signature trio; unknown stored values (including the
     * removed Midnight) land on Deep Ocean, never crash/blank.
     */
    fun accentPalette(
        accent: String,
        dark: Boolean = true,
    ): AccentPalette =
        when (accent) {
            "indigo" -> trioPalette(
                Color(0xFF8B5CF6), Color(0xFFEC4899),
                Color(0xFF22D3EE),
            )
            "teal" -> trioPalette(
                Color(0xFF2DD4BF), Color(0xFF22D3EE),
                Color(0xFF34D399),
            )
            "violet" -> trioPalette(
                Color(0xFF8B5CF6), Color(0xFFA855F7),
                Color(0xFFEC4899),
            )
            "amber" -> trioPalette(
                Color(0xFFF59E0B), Color(0xFFF97316),
                Color(0xFFEF4444),
            )
            "rose" -> trioPalette(
                Color(0xFFF43F5E), Color(0xFFEC4899),
                Color(0xFFA855F7),
            )
            "green" -> trioPalette(
                Color(0xFF22C55E), Color(0xFF10B981),
                Color(0xFF84CC16),
            )
            else -> AccentPalette(
                // Gradient stops are exact in both modes; white
                // text on every stop is >= 5.36:1.
                stops = listOf(
                    Color(0xFF061E3A), Color(0xFF075985),
                    Color(0xFF0369A1), Color(0xFF0E7490),
                ),
                // Single-color roles brighten on dark surfaces
                // (raw stops are 1.2-3.8:1 there); light mode
                // keeps readable raw stops. Bright cyan
                // edge/glow is dark only — on light it is
                // 1.35:1, so the edge deepens to the cyan stop.
                startRole = if (dark) {
                    Color(0xFF38BDF8)
                } else {
                    Color(0xFF075985)
                },
                midRole = if (dark) {
                    Color(0xFF22D3EE)
                } else {
                    Color(0xFF0369A1)
                },
                endRole = if (dark) {
                    Color(0xFF0EA5E9)
                } else {
                    Color(0xFF0E7490)
                },
                glow = if (dark) {
                    Color(0xFF67E8F9)
                } else {
                    Color(0xFF0E7490)
                },
            )
        }

    private fun trioPalette(
        start: Color, mid: Color, end: Color,
    ): AccentPalette = AccentPalette(
        stops = listOf(start, mid, end),
        startRole = start,
        midRole = mid,
        endRole = end,
        glow = end,
    )

    fun accentStops(accent: String): List<Color> =
        accentPalette(accent).stops

    /** Legacy name: exact gradient stops (4 for Deep Ocean). */
    fun accentTrio(accent: String): List<Color> =
        accentStops(accent)

    /** Accent highlights only — surfaces/backdrop untouched. */
    fun applyAccent(accent: String, dark: Boolean = true) {
        accentDark = dark
        setAccents(accentPalette(accent, dark))
    }

    /** Theme pack surfaces/mood only — accent highlights untouched,
     *  so e.g. Emerald surfaces combine with an amber accent. */
    private var appliedPack: String? = null

    /**
     * @param amoled AMOLED pure black (dark mode only): surfaces
     * collapse to true black / near-black and the backdrop
     * gradient is solid #000000. Default false keeps every pack's
     * exact previous palette (Nova default look unchanged).
     */
    fun applyPack(pack: String, amoled: Boolean = false) {
        val key = pack + "|" + amoled
        accentAmoled = amoled
        refreshAccentCard()
        if (appliedPack == key) return
        appliedPack = key
        val p = packPalette(pack)
        // Pack scope (Mohammed, backlog D): SUBTLE card/surface/
        // border colors only. No global tint/wash over artwork,
        // background, posters, text or icons — Nebula artwork
        // stays true, background/text/glass stay neutral signature
        // whatever pack is picked. Only card-level surfaces below
        // (card/cardSoft/highest, outlines, rim) carry the pack.
        Ink = if (amoled) Color.Black else Color(0xFF05050A)
        InkRaised = if (amoled) Color.Black else Color(0xFF0B0B16)
        InkCard = if (amoled) Color(0xFF050505) else p.card
        InkCardSoft = if (amoled) Color(0xFF0A0A0A) else p.cardSoft
        InkHighest = if (amoled) Color(0xFF141414) else p.highest
        packOutline = if (amoled) Color(0xFF2E2E2E) else p.outline
        packOutlineVariant = if (amoled) Color(0xFF1C1C1C) else p.outlineVariant
        packMood = p.mood
        // Text stays neutral in every pack (no mood blend).
        TextSecondary = Color(0xFFC9C9DC)
        TextTertiary = Color(0xFFA7A7BE)
        // Light mode: background/backdrop neutral; only surface
        // and border tokens carry a subtle pack tint.
        lightBackground = Color(0xFFF6F6FB)
        lightSurface = p.mood[0].blend(Color.White, 0.98f)
        lightSurfaceVariant = p.mood[0].blend(Color.White, 0.90f)
        lightOutline = p.mood[0].blend(Color.White, 0.50f)
        lightOutlineVariant = p.mood[0].blend(Color.White, 0.78f)
        lightBackdropGradient = Brush.verticalGradient(
            listOf(Color(0xFFF0EFF7), lightBackground)
        )
        backdropGradient = if (amoled) {
            Brush.verticalGradient(listOf(Color.Black, Color.Black))
        } else {
            // Neutral signature backdrop in every pack.
            Brush.verticalGradient(
                listOf(Color(0xFF17102E), Color(0xFF0A0A18), Color(0xFF05050A))
            )
        }
        glassFill = Brush.verticalGradient(
            if (amoled) {
                listOf(Color(0xFF0A0A0A), Color(0xFF050505))
            } else {
                listOf(
                    Color.White.copy(alpha = 0.09f),
                    Color.White.copy(alpha = 0.04f),
                )
            }
        )
        glassBorder = Color.White.copy(alpha = 0.13f)
        glassBorderSoft = Color.White.copy(alpha = 0.08f)
        // Aurora/Nebula card rims + fills are pack mood (borders),
        // while buttons/glows stay accent highlights.
        // Border is in pack scope, but subtle: mood muted toward
        // neutral ink instead of a vivid full-strength gradient.
        auroraRim = Brush.linearGradient(
            listOf(p.mood[1], p.mood[0], p.mood[2], p.mood[1])
                .map { it.blend(Color(0xFF12121F), 0.45f) }
        )
        auroraGlassFill = Brush.verticalGradient(
            if (amoled) {
                listOf(
                    Color(0xFF0A0A0A).copy(alpha = 0.92f),
                    Color(0xFF050505).copy(alpha = 0.94f),
                    Color.Black.copy(alpha = 0.96f),
                )
            } else {
                listOf(
                    p.cardSoft.blend(Color(0xFF1A1A2B), 0.45f).copy(alpha = 0.78f),
                    p.card.blend(Color(0xFF12121F), 0.45f).copy(alpha = 0.80f),
                    Color(0xFF05050A).copy(alpha = 0.84f),
                )
            }
        )
        auroraCardFill = Brush.verticalGradient(
            if (amoled) {
                listOf(Color(0xFF0A0A0A), Color(0xFF050505), Color.Black)
            } else {
                listOf(
                    p.cardSoft.blend(Color(0xFF1A1A2B), 0.45f),
                    p.card.blend(Color(0xFF12121F), 0.45f),
                    Color(0xFF05050A),
                )
            }
        )
    }

    /** Both axes together, independently. */
    fun applyTheme(accent: String, pack: String) {
        applyPack(pack)
        applyAccent(accent)
    }

    /**
     * Material You: dynamic scheme drives accent HIGHLIGHTS only;
     * theme-pack surfaces/mood stay in charge of background/cards.
     */
    fun applyDynamic(scheme: androidx.compose.material3.ColorScheme, dark: Boolean) {
        accentDark = dark
        setAccents(listOf(scheme.primary, scheme.tertiary, scheme.secondary))
    }

    private val defaultBackdrop = Brush.verticalGradient(
        listOf(Color(0xFF17102E), Color(0xFF0A0A18), Ink)
    )

    /** Ambient backdrop: deep ink with a violet wash at the top. */
    var backdropGradient: Brush by mutableStateOf(defaultBackdrop)

    /** Glass panel fill/border: pack-mood tint (applyPack). */
    var glassFill: Brush by mutableStateOf(Brush.verticalGradient(
        listOf(Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.04f))
    ))
    var glassBorder by mutableStateOf(Color.White.copy(alpha = 0.13f))
    var glassBorderSoft by mutableStateOf(Color.White.copy(alpha = 0.08f))

    /** Aurora design: card rim/glass/fill from the theme pack,
     *  button fill/border/glow from the accent highlights. */
    var auroraRim: Brush by mutableStateOf( Brush.linearGradient(
        listOf(Color(0xFF22D3EE), Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF22D3EE))
    ))
    // Deep near-black glass, NOT saturated rainbow tints
    // (muddy brown/orange card bodies, v1.2.39).
    var auroraCardFill: Brush by mutableStateOf( Brush.verticalGradient(
        listOf(Color(0xFF0C1428), Color(0xFF070B18), Color(0xFF04060F))
    ))
    var auroraGlassFill: Brush by mutableStateOf( Brush.verticalGradient(
        listOf(Color(0xFF0E2233).copy(alpha = 0.72f), Color(0xFF141033).copy(alpha = 0.72f), Color(0xFF070B18).copy(alpha = 0.78f))
    ))
    var auroraButtonFill: Brush by mutableStateOf( Brush.horizontalGradient(
        listOf(
            Color(0xFF0EA5E9).darken(0.35f).copy(alpha = 0.55f),
            Color(0xFF061E3A).darken(0.30f).copy(alpha = 0.50f),
            Color(0xFF22D3EE).darken(0.30f).copy(alpha = 0.55f),
        )
    ))
    var auroraButtonBorder: Brush by mutableStateOf( Brush.horizontalGradient(
        listOf(
            Color(0xFF67E8F9).copy(alpha = 0.85f),
            Color(0xFF38BDF8).copy(alpha = 0.55f),
            Color(0xFF67E8F9).copy(alpha = 0.85f),
        )
    ))
    var auroraGlowColor: Color by mutableStateOf( Color(0xFF67E8F9))

    // v1.2.36 real Aurora upgrade: every card gets a vivid tinted
    // glass body + glowing rim (like the approved reference, where
    // each card glows in its own colour), picked deterministically
    // from the title so it is stable and scroll-cheap.
    val auroraTints: List<Pair<Color, Color>> = listOf(
        Color(0xFF0E7490) to Color(0xFF312E81), // cyan -> indigo
        Color(0xFF9A3412) to Color(0xFF713F12), // ember orange
        Color(0xFF86198F) to Color(0xFF500724), // magenta
        Color(0xFF115E59) to Color(0xFF134E4A), // teal
        Color(0xFF1D4ED8) to Color(0xFF581C87), // blue -> violet
        Color(0xFF9D174D) to Color(0xFF4A044E), // pink -> plum
        Color(0xFF166534) to Color(0xFF14532D), // emerald
        Color(0xFF7C2D12) to Color(0xFF831843), // rust -> rose
    )
    fun auroraTint(seed: String): Pair<Color, Color> =
        auroraTints[(seed.hashCode() and Int.MAX_VALUE) % auroraTints.size]
    // Precomputed once (v1.2.38): allocating a fresh Brush for every
    // card on every recomposition was scroll churn. Richer diagonal
    // glass: bright tint corner -> deep body -> dark base.
    // Cached (v1.2.55): the getter allocated a fresh 8-brush list
    // on EVERY card composition — Aurora/Nebula-only scroll churn
    // Classic never paid. Rebuilt only when the pack brush changes.
    private var cachedCardBrushes: List<Brush>? = null
    private var cachedCardSource: Brush? = null
    private val auroraCardBrushes: List<Brush>
        get() {
            if (cachedCardSource !== auroraCardFill) {
                cachedCardSource = auroraCardFill
                cachedCardBrushes = auroraTints.map { auroraCardFill }
            }
            return cachedCardBrushes.orEmpty()
        }
    private var cachedRimBrushes: List<Brush>? = null
    private var cachedRimSource: Brush? = null
    private val auroraRimBrushes: List<Brush>
        get() {
            if (cachedRimSource !== auroraRim) {
                cachedRimSource = auroraRim
                cachedRimBrushes = auroraTints.map { auroraRim }
            }
            return cachedRimBrushes.orEmpty()
        }
    private fun auroraIndex(seed: String): Int =
        (seed.hashCode() and Int.MAX_VALUE) % auroraTints.size
    fun auroraCardBrush(seed: String): Brush = auroraCardBrushes[auroraIndex(seed)]
    fun auroraRimBrush(seed: String): Brush = auroraRimBrushes[auroraIndex(seed)]

    /** Poster placeholder art gradients, picked deterministically by title. */
    val posterGradients: List<Brush> = listOf(
        Brush.linearGradient(listOf(Color(0xFF312E81), Color(0xFF7C3AED), Color(0xFFDB2777))),
        Brush.linearGradient(listOf(Color(0xFF0F2027), Color(0xFF203A43), Color(0xFF2C5364))),
        Brush.linearGradient(listOf(Color(0xFF3A1C71), Color(0xFFD76D77), Color(0xFFFFAF7B))),
        Brush.linearGradient(listOf(Color(0xFF0F0C29), Color(0xFF302B63), Color(0xFF24243E))),
        Brush.linearGradient(listOf(Color(0xFF134E5E), Color(0xFF71B280))),
        Brush.linearGradient(listOf(Color(0xFF41295A), Color(0xFF2F0743))),
        Brush.linearGradient(listOf(Color(0xFF1A2980), Color(0xFF26D0CE))),
        Brush.linearGradient(listOf(Color(0xFF5F2C82), Color(0xFF49A09D))),
    )

    fun posterGradient(seed: String): Brush =
        posterGradients[(seed.hashCode() and Int.MAX_VALUE) % posterGradients.size]
}

/** True when the current scheme is dark (glass tokens assume dark). */
val LocalNovaDark = staticCompositionLocalOf { true }

/** WCAG relative luminance of an sRGB color (0 black .. 1 white). */
internal fun relativeLuminance(color: Color): Float {
    fun channel(c: Float): Float =
        if (c <= 0.03928f) c / 12.92f
        else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    return 0.2126f * channel(color.red) +
        0.7152f * channel(color.green) +
        0.0722f * channel(color.blue)
}

/** WCAG contrast ratio between two colors (1:1 .. 21:1). */
internal fun contrastRatio(a: Color, b: Color): Float {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    val hi = maxOf(la, lb)
    val lo = minOf(la, lb)
    return (hi + 0.05f) / (lo + 0.05f)
}

/**
 * Black or white — whichever reads better on [background].
 * White on the amber/teal/indigo accents was 1.9–3.0:1; the
 * scheme's onPrimary/onSecondary/onTertiary now pick per accent
 * instead of assuming white.
 */
internal fun readableOn(background: Color): Color =
    if (contrastRatio(Color.Black, background) >=
        contrastRatio(Color.White, background)
    ) Color.Black else Color.White

/** Single accent color for Material primary (switches, sliders).
 *  Fixed values — reading NovaColors here was circular, since the
 *  trio itself is what the accent choice drives. */
internal fun accentColor(
    name: String,
    dark: Boolean = true,
): Color = when (name) {
    "indigo" -> Color(0xFF818CF8)
    "teal" -> Color(0xFF2DD4BF)
    "violet" -> Color(0xFF8B5CF6)
    "amber" -> Color(0xFFF59E0B)
    "rose" -> Color(0xFFEC4899)
    "green" -> Color(0xFF34D399)
    // Deep Ocean Glow + unknown: ocean blue primary,
    // brightened on dark so switches/sliders read there too.
    else -> if (dark) Color(0xFF38BDF8) else Color(0xFF0369A1)
}

// v1.2.10: optically centered text in every shape — no font padding,
// line height trimmed both sides and centered, so button/chip/pill
// labels (e.g. "Mark watched") sit dead-center, not high/low.
private val CenteredPlatform = PlatformTextStyle(includeFontPadding = false)
private val CenteredLineHeight = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.Both,
)


/** True when the first strong-directional character is RTL
 *  (Arabic/Hebrew blocks). Used to align Arabic titles/plots
 *  right-to-left instead of forcing them into the LTR column. */
fun String.isRtlText(): Boolean {
    // First STRONG directional character only (audit #40):
    // Arabic-Indic digits, punctuation and marks inside the
    // Arabic/Hebrew blocks are weak/neutral and must not
    // decide direction ("١٢٣ Movie" is LTR, "١٢٣ فيلم" RTL).
    var i = 0
    while (i < length) {
        val cp = Character.codePointAt(this, i)
        when (Character.getDirectionality(cp)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT,
            Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC,
            -> return true
            Character.DIRECTIONALITY_LEFT_TO_RIGHT,
            -> return false
            else -> Unit
        }
        i += Character.charCount(cp)
    }
    return false
}

/** Zero letter-spacing for Arabic text / Arabic UI (audit
 *  #38): tracking breaks Arabic cursive joining. Typography
 *  already zeroes it in Arabic mode; explicit styles and
 *  Arabic titles inside the English UI go through here.
 *  Latin text keeps its exact approved tracking. */
fun TextStyle.arabicTrackingSafe(text: String): TextStyle =
    if (L10n.arabic || text.isRtlText()) {
        copy(letterSpacing = 0.sp)
    } else {
        this
    }

/** Effective font scale (audit #5): system fontScale x the
 *  in-app font-size setting. Large-font layout guards read
 *  this, never the system scale alone — in-app 160% on a
 *  100% system previously got no guards at all. At 100%/100%
 *  this is exactly 1f, so the approved design is unchanged. */
val LocalEffectiveFontScale =
    androidx.compose.runtime.compositionLocalOf { 1f }

fun effectiveFontScale(system: Float, inApp: Float): Float =
    system * inApp.coerceIn(0.85f, 1.6f)

/** Shared large-font guard threshold on the effective scale. */
@Composable
fun rememberLargeFont(): Boolean =
    LocalEffectiveFontScale.current >= 1.3f

/** Arabic-safe variant of a text style: letter-spacing breaks
 *  Arabic cursive joining, and Arabic glyphs/diacritics need a
 *  taller line box than Latin at the same size. */
fun TextStyle.rtlSafe(text: String): TextStyle =
    if (text.isRtlText()) copy(
        letterSpacing = 0.sp,
        lineHeight = fontSize * 1.45f,
    ) else this

private val NovaTypography = Typography(
    displaySmall = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.ExtraBold,
        fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = 0.sp,
    ),
    headlineLarge = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.ExtraBold,
        fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = 0.sp,
    ),
    headlineMedium = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 27.sp, lineHeight = 33.sp, letterSpacing = 0.sp,
    ),
    headlineSmall = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 23.sp, lineHeight = 29.sp, letterSpacing = 0.sp,
    ),
    titleLarge = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 20.sp, lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp, lineHeight = 23.sp,
    ),
    titleSmall = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp, lineHeight = 21.sp,
    ),
    bodyLarge = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
        fontSize = 16.sp, lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
        fontSize = 14.5.sp, lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
        fontSize = 12.5.sp, lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, lineHeight = 16.sp, letterSpacing = 0.2.sp,
    ),
    labelMedium = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp, lineHeight = 14.sp, letterSpacing = 0.6.sp,
    ),
    labelSmall = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 10.sp, lineHeight = 12.sp, letterSpacing = 1.1.sp,
    ),
)

private val NovaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private fun scaledTypography(scale: Float, arabic: Boolean = false): Typography {
    if (scale == 1f && !arabic) return NovaTypography
    fun TextStyle.scaled() = copy(
        fontSize = fontSize * scale,
        lineHeight = if (arabic && fontSize.value * scale * 1.45f > lineHeight.value * scale) fontSize * scale * 1.45f else lineHeight * scale,
        letterSpacing = if (arabic) 0.sp else letterSpacing,
    )
    val t = NovaTypography
    return Typography(
        displaySmall = t.displaySmall.scaled(),
        headlineLarge = t.headlineLarge.scaled(),
        headlineMedium = t.headlineMedium.scaled(),
        headlineSmall = t.headlineSmall.scaled(),
        titleLarge = t.titleLarge.scaled(),
        titleMedium = t.titleMedium.scaled(),
        titleSmall = t.titleSmall.scaled(),
        bodyLarge = t.bodyLarge.scaled(),
        bodyMedium = t.bodyMedium.scaled(),
        bodySmall = t.bodySmall.scaled(),
        labelLarge = t.labelLarge.scaled(),
        labelMedium = t.labelMedium.scaled(),
        labelSmall = t.labelSmall.scaled(),
    )
}

@Composable
fun NovaStreamTheme(settings: AppSettings, content: @Composable () -> Unit) {
    // Reduce motion (opt-in, default off): calms bouncy/ambient
    // animation through the same gate as Data saver. Animation v2
    // itself is untouched — with the toggle off nothing changes.
    val configuration = LocalConfiguration.current
    val systemArabic = configuration.locales.get(0)?.language == "ar"
    val arabic = settings.appLanguage.startsWith("ar") || (settings.appLanguage.isBlank() && systemArabic)
    L10n.arabic = arabic
    AnimationPrefs.bouncy = settings.bouncyAnimations &&
        !settings.dataSaver && !settings.reduceMotion
    AnimationPrefs.reduceMotion = settings.reduceMotion
    DataSaverPrefs.enabled = settings.dataSaver
    DesignPrefs.aurora = settings.designTheme != "Classic"
    DesignPrefs.nebulaSilk = settings.designTheme == "Nebula Silk"
    DesignPrefs.titleCardStyle =
        settings.titleCardStyle
    val dark = when (settings.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    // AMOLED only exists in dark mode; in light mode the toggle
    // is inert (and the backdrop stays the light pack gradient).
    DesignPrefs.amoledBlack = dark && settings.amoledBlack
    val context = LocalContext.current
    val dynamic = settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    // Two independent axes (v1.2.75), applied BEFORE the scheme so
    // everything agrees in the same frame:
    //  - theme pack = surfaces/background/cards/borders/mood
    //  - accent (or dynamic wallpaper color) = highlights only
    // Stored choices are preserved exactly; they now combine
    // instead of last-tapped-wins resetting each other. Nebula
    // Silk design default; Deep Ocean Glow is the default accent.
    val palette = NovaColors.packPalette(settings.themePack)
    NovaColors.applyPack(settings.themePack, amoled = dark && settings.amoledBlack)
    val accentPalette =
        NovaColors.accentPalette(settings.accent, dark)
    val accent = accentColor(settings.accent, dark)
    val dynamicScheme = remember(dynamic, dark, context) {
        if (dynamic) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else null
    }
    val colorScheme = remember(settings, dark, dynamicScheme) { when {
        dynamicScheme != null && dark -> dynamicScheme.copy(
            background = if (settings.amoledBlack) Color.Black else Color(0xFF05050A),
            surface = if (settings.amoledBlack) Color.Black else palette.raised,
            surfaceVariant = if (settings.amoledBlack) Color(0xFF050505) else palette.card,
            surfaceContainerLowest = if (settings.amoledBlack) Color.Black else Color(0xFF05050A),
            surfaceContainerLow = if (settings.amoledBlack) Color.Black else palette.raised,
            surfaceContainer = if (settings.amoledBlack) Color(0xFF050505) else palette.card,
            surfaceContainerHigh = if (settings.amoledBlack) Color(0xFF0A0A0A) else palette.cardSoft,
            surfaceContainerHighest = if (settings.amoledBlack) Color(0xFF141414) else palette.highest,
            outline = if (settings.amoledBlack) Color(0xFF2E2E2E) else palette.outline,
            outlineVariant = if (settings.amoledBlack) Color(0xFF1C1C1C) else palette.outlineVariant,
        )
        dynamicScheme != null -> dynamicScheme.copy(
            background = Color(0xFFF6F6FB),
            surface = NovaColors.packLight(settings.themePack, 0.98f),
            surfaceVariant = NovaColors.packLight(settings.themePack, 0.88f),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color(0xFFF6F6FB),
            surfaceContainer = NovaColors.packLight(settings.themePack, 0.90f),
            surfaceContainerHigh = NovaColors.packLight(settings.themePack, 0.86f),
            surfaceContainerHighest = NovaColors.packLight(settings.themePack, 0.82f),
            outline = NovaColors.packLight(settings.themePack, 0.55f),
            outlineVariant = NovaColors.packLight(settings.themePack, 0.75f),
        )
        dark -> darkColorScheme(
            primary = accent,
            onPrimary = readableOn(accent),
            primaryContainer = if (settings.amoledBlack) Color(0xFF0A0A0A) else palette.cardSoft,
            onPrimaryContainer = Color(0xFFE6E0FF),
            secondary = accentPalette.endRole,
            onSecondary = readableOn(accentPalette.endRole),
            tertiary = accentPalette.midRole,
            onTertiary = readableOn(accentPalette.midRole),
            background = if (settings.amoledBlack) Color.Black else Color(0xFF05050A),
            onBackground = NovaColors.TextPrimary,
            surface = if (settings.amoledBlack) Color.Black else palette.raised,
            onSurface = NovaColors.TextPrimary,
            surfaceVariant = if (settings.amoledBlack) Color(0xFF050505) else palette.card,
            onSurfaceVariant = NovaColors.TextSecondary,
            surfaceContainerLowest = if (settings.amoledBlack) Color.Black else Color(0xFF05050A),
            surfaceContainerLow = if (settings.amoledBlack) Color.Black else palette.raised,
            surfaceContainer = if (settings.amoledBlack) Color(0xFF050505) else palette.card,
            surfaceContainerHigh = if (settings.amoledBlack) Color(0xFF0A0A0A) else palette.cardSoft,
            surfaceContainerHighest = if (settings.amoledBlack) Color(0xFF141414) else palette.highest,
            outline = if (settings.amoledBlack) Color(0xFF2E2E2E) else palette.outline,
            outlineVariant = if (settings.amoledBlack) Color(0xFF1C1C1C) else palette.outlineVariant,
            error = Color(0xFFF87171),
            errorContainer = Color(0xFF450A0A),
            onErrorContainer = Color(0xFFFECACA),
        )
        else -> lightColorScheme(
            primary = accent,
            onPrimary = readableOn(accent),
            secondary = accentPalette.endRole,
            onSecondary = readableOn(accentPalette.endRole),
            tertiary = accentPalette.midRole,
            onTertiary = readableOn(accentPalette.midRole),
            background = Color(0xFFF6F6FB),
            onBackground = Color(0xFF12121F),
            surface = NovaColors.packLight(settings.themePack, 0.98f),
            onSurface = Color(0xFF12121F),
            surfaceVariant = NovaColors.packLight(settings.themePack, 0.88f),
            onSurfaceVariant = Color(0xFF3D3D55),
            primaryContainer = NovaColors.packLight(settings.themePack, 0.82f),
            onPrimaryContainer = Color(0xFF2A2150),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color(0xFFF6F6FB),
            surfaceContainer = NovaColors.packLight(settings.themePack, 0.90f),
            surfaceContainerHigh = NovaColors.packLight(settings.themePack, 0.86f),
            surfaceContainerHighest = NovaColors.packLight(settings.themePack, 0.82f),
            outline = NovaColors.packLight(settings.themePack, 0.55f),
            outlineVariant = NovaColors.packLight(settings.themePack, 0.75f),
        )
    } }
    if (dynamic) {
        NovaColors.applyDynamic(colorScheme, dark)
    } else {
        NovaColors.applyAccent(settings.accent, dark)
    }
    // High contrast (opt-in, default off): secondary/tertiary text
    // and outlines move to full-strength values. Off = exact
    // previous tokens (applyPack defaults restored below).
    if (settings.highContrast) {
        NovaColors.TextSecondary =
            if (dark) Color.White else Color(0xFF1A1A2E)
        NovaColors.TextTertiary =
            if (dark) Color(0xFFE8E8F5) else Color(0xFF2A2A44)
    } else {
        NovaColors.TextSecondary = Color(0xFFC9C9DC)
        NovaColors.TextTertiary = Color(0xFFA7A7BE)
    }
    val effectiveScheme = if (settings.highContrast) {
        colorScheme.copy(
            onSurface = if (dark) Color.White else Color.Black,
            onSurfaceVariant =
                if (dark) Color(0xFFF0F0FA) else Color(0xFF14142A),
            onBackground = if (dark) Color.White else Color.Black,
            outline = if (dark) Color(0xFFB8B8D8) else Color(0xFF44445E),
            outlineVariant =
                if (dark) Color(0xFF8A8AB0) else Color(0xFF6A6A88),
        )
    } else colorScheme
    val systemFontScale =
        androidx.compose.ui.platform.LocalDensity.current.fontScale
    androidx.compose.runtime.CompositionLocalProvider(
        LocalNovaDark provides dark,
        LocalEffectiveFontScale provides effectiveFontScale(
            systemFontScale, settings.fontScale,
        ),
    ) {
        MaterialTheme(
            colorScheme = effectiveScheme,
            typography = remember(settings.fontScale, arabic) { scaledTypography(settings.fontScale.coerceIn(0.85f, 1.6f), arabic) },
            shapes = NovaShapes,
        ) {
            // Surface sets LocalContentColor from the scheme. Without it,
            // Texts without an explicit color default to BLACK — which is
            // exactly the black-on-dark bug seen on device.
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = effectiveScheme.background,
                contentColor = effectiveScheme.onBackground,
                content = content,
            )
        }
    }
}

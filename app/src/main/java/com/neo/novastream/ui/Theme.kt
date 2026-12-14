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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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

/** Data-saver preference mirrored from settings (poster sizing, hero autoplay). */
object DataSaverPrefs { var enabled: Boolean = false }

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
}

/** Global animation preference, mirrored from settings (read by components). */
object AnimationPrefs {
    var bouncy: Boolean = true

    fun <T> springSpec() = if (bouncy) {
        spring<T>(
            dampingRatio = 0.62f,
            stiffness = Spring.StiffnessMediumLow,
        )
    } else {
        spring<T>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        )
    }

    /** Big overshoot pop (heart, chip select, play/pause, nav icon). */
    fun <T> popSpec() = if (bouncy) {
        spring<T>(dampingRatio = 0.42f, stiffness = Spring.StiffnessMedium)
    } else {
        spring<T>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        )
    }

    /** Snappy press squash with a lively bounce-back on release. */
    fun <T> pressSpec() = if (bouncy) {
        spring<T>(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium)
    } else {
        spring<T>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        )
    }

    /** Whole-screen entrance: firm enough to feel instant, soft landing. */
    fun <T> screenSpec() = if (bouncy) {
        spring<T>(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
    } else {
        spring<T>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        )
    }
}

/**
 * NovaStream design tokens — cinematic streaming look:
 * near-black surfaces, violet → magenta → cyan accent gradient,
 * glass panels with hairline borders.
 */
object NovaColors {
    val Ink = Color(0xFF05050A)
    val InkRaised = Color(0xFF0B0B16)
    val InkCard = Color(0xFF12121F)
    val InkCardSoft = Color(0xFF1A1A2B)

    // Accent trio: driven by the accent-color choice (v1.2.74),
    // a non-default theme pack, or the Material You dynamic scheme
    // — whichever the user picked last. Snapshot state so every
    // button/chip/border/glow reading these tokens recomposes the
    // moment the choice changes (plain vars let Compose skip them,
    // which is why accent taps looked like they did nothing).
    var Violet by mutableStateOf(Color(0xFF8B5CF6)))
        private set
    var Magenta by mutableStateOf(Color(0xFFEC4899)))
        private set
    var Cyan by mutableStateOf(Color(0xFF22D3EE)))
        private set
    val Gold = Color(0xFFFBBF24)
    val LiveRed = Color(0xFFEF4444)
    val HeartPink = Color(0xFFF43F5E)

    val TextPrimary = Color(0xFFF5F5FA)
    val TextSecondary = Color(0xFFC9C9DC)
    val TextTertiary = Color(0xFFA7A7BE)

    /** Signature accent gradient (accent / theme-pack / dynamic). */
    var accentColors: List<Color> by mutableStateOf(listOf(Violet, Magenta, Cyan)))
        private set
    var accentGradient: Brush by mutableStateOf(Brush.horizontalGradient(accentColors)))
        private set
    var accentGradientDiagonal: Brush by mutableStateOf(Brush.linearGradient(accentColors)))
        private set

    private fun Color.darken(factor: Float): Color =
        Color(red * factor, green * factor, blue * factor, alpha)

    private fun setAccents(colors: List<Color>) {
        accentColors = colors
        Violet = colors[0]
        Magenta = colors[1]
        Cyan = colors[2]
        accentGradient = Brush.horizontalGradient(colors)
        accentGradientDiagonal = Brush.linearGradient(colors)
        // Aurora design follows the chosen theme pack (v1.2.40):
        // rim/glass/button brushes are derived from the pack trio
        // instead of hardcoded teal/violet, so Sunset/Ocean/etc.
        // actually recolor Aurora buttons like they do Classic.
        auroraRim = Brush.linearGradient(
            listOf(colors[2], colors[0], colors[1], colors[2])
        )
        auroraGlassFill = Brush.verticalGradient(
            listOf(
                colors[2].darken(0.22f).copy(alpha = 0.72f),
                colors[0].darken(0.20f).copy(alpha = 0.72f),
                Color(0xFF070B18).copy(alpha = 0.78f),
            )
        )
        auroraButtonFill = Brush.horizontalGradient(
            listOf(
                colors[2].darken(0.35f).copy(alpha = 0.55f),
                colors[0].darken(0.30f).copy(alpha = 0.50f),
                colors[1].darken(0.30f).copy(alpha = 0.55f),
            )
        )
        auroraButtonBorder = Brush.horizontalGradient(
            listOf(
                colors[2].copy(alpha = 0.85f),
                colors[0].copy(alpha = 0.55f),
                colors[2].copy(alpha = 0.85f),
            )
        )
        auroraGlowColor = colors[2]
        auroraCardFill = Brush.verticalGradient(
            listOf(
                colors[0].darken(0.16f),
                colors[2].darken(0.10f),
                Color(0xFF04060F),
            )
        )
    }

    /** Gradient trio for an accent-color choice. Indigo is the
     *  signature violet → magenta → cyan, so the default look is
     *  unchanged; every other accent visibly recolors buttons,
     *  chips, selected states, borders and glows in all design
     *  themes (they all read this trio). */
    fun accentTrio(accent: String): List<Color> = when (accent) {
        "teal" -> listOf(Color(0xFF2DD4BF), Color(0xFF22D3EE), Color(0xFF34D399))
        "violet" -> listOf(Color(0xFF8B5CF6), Color(0xFFA855F7), Color(0xFFEC4899))
        "amber" -> listOf(Color(0xFFF59E0B), Color(0xFFF97316), Color(0xFFEF4444))
        "rose" -> listOf(Color(0xFFF43F5E), Color(0xFFEC4899), Color(0xFFA855F7))
        "green" -> listOf(Color(0xFF22C55E), Color(0xFF10B981), Color(0xFF84CC16))
        else -> listOf(Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF22D3EE))
    }

    fun packTrio(pack: String): List<Color> = when (pack) {
        "Sunset" -> listOf(Color(0xFFF59E0B), Color(0xFFEF4444), Color(0xFFEC4899))
        "Ocean" -> listOf(Color(0xFF0EA5E9), Color(0xFF2563EB), Color(0xFF22D3EE))
        "Emerald" -> listOf(Color(0xFF10B981), Color(0xFF059669), Color(0xFF84CC16))
        "Royal" -> listOf(Color(0xFF7C3AED), Color(0xFF4F46E5), Color(0xFFF59E0B))
        "Mono" -> listOf(Color(0xFF9CA3AF), Color(0xFF6B7280), Color(0xFFE5E7EB))
        else -> listOf(Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF22D3EE))
    }

    /** Which trio is live: a non-default theme pack wins over the
     *  accent choice; picking an accent resets the pack to Nova
     *  (and picking a pack/dynamic turns the others off), so the
     *  last thing tapped is always what shows. */
    fun trioFor(accent: String, pack: String): List<Color> =
        if (pack != "Nova") packTrio(pack) else accentTrio(accent)

    fun applyAccent(accent: String) {
        setAccents(accentTrio(accent))
        backdropGradient = defaultBackdrop
    }

    fun applyPack(pack: String) {
        setAccents(packTrio(pack))
        backdropGradient = defaultBackdrop
    }

    /**
     * Material You: dynamic scheme drives the accent trio + gradients
     * and the ambient backdrop, instead of hardcoded NovaColors.
     */
    fun applyDynamic(scheme: androidx.compose.material3.ColorScheme, dark: Boolean) {
        setAccents(listOf(scheme.primary, scheme.tertiary, scheme.secondary))
        backdropGradient = if (dark) {
            Brush.verticalGradient(
                listOf(scheme.surfaceContainerHigh, scheme.background, scheme.background)
            )
        } else {
            Brush.verticalGradient(
                listOf(scheme.primaryContainer, scheme.background)
            )
        }
    }

    private val defaultBackdrop = Brush.verticalGradient(
        listOf(Color(0xFF17102E), Color(0xFF0A0A18), Ink)
    )

    /** Ambient backdrop: deep ink with a violet wash at the top. */
    var backdropGradient: Brush by mutableStateOf(defaultBackdrop)
        private set

    /** Glass panel fill (translucent white over the backdrop). */
    val glassFill = Brush.verticalGradient(
        listOf(Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.04f))
    )
    val glassBorder = Color.White.copy(alpha = 0.13f)
    val glassBorderSoft = Color.White.copy(alpha = 0.08f)

    /** Aurora design (v1.2.35): rim/glass/button brushes derived
     *  from the selected theme pack in setAccents (v1.2.40) —
     *  defaults below are the Nova pack, replaced on applyPack /
     *  applyDynamic before content composes. */
    var auroraRim: Brush by mutableStateOf( Brush.linearGradient(
        listOf(Color(0xFF22D3EE), Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF22D3EE))
    ))
        private set
    // Deep near-black glass, NOT saturated rainbow tints
    // (muddy brown/orange card bodies, v1.2.39).
    var auroraCardFill: Brush by mutableStateOf( Brush.verticalGradient(
        listOf(Color(0xFF0C1428), Color(0xFF070B18), Color(0xFF04060F))
    ))
        private set
    var auroraGlassFill: Brush by mutableStateOf( Brush.verticalGradient(
        listOf(Color(0xFF0E2233).copy(alpha = 0.72f), Color(0xFF141033).copy(alpha = 0.72f), Color(0xFF070B18).copy(alpha = 0.78f))
    ))
        private set
    var auroraButtonFill: Brush by mutableStateOf( Brush.horizontalGradient(
        listOf(
            Color(0xFF155E75).copy(alpha = 0.55f),
            Color(0xFF312E81).copy(alpha = 0.50f),
            Color(0xFF134E4A).copy(alpha = 0.55f),
        )
    ))
        private set
    var auroraButtonBorder: Brush by mutableStateOf( Brush.horizontalGradient(
        listOf(
            Color(0xFF67E8F9).copy(alpha = 0.85f),
            Color(0xFFA78BFA).copy(alpha = 0.55f),
            Color(0xFF67E8F9).copy(alpha = 0.85f),
        )
    ))
        private set
    var auroraGlowColor: Color by mutableStateOf( Color(0xFF22D3EE))
        private set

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
            return cachedCardBrushes!!
        }
    private var cachedRimBrushes: List<Brush>? = null
    private var cachedRimSource: Brush? = null
    private val auroraRimBrushes: List<Brush>
        get() {
            if (cachedRimSource !== auroraRim) {
                cachedRimSource = auroraRim
                cachedRimBrushes = auroraTints.map { auroraRim }
            }
            return cachedRimBrushes!!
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

/** Single accent color for Material primary (switches, sliders).
 *  Fixed values — reading NovaColors here was circular, since the
 *  trio itself is what the accent choice drives. */
internal fun accentColor(name: String): Color = when (name) {
    "teal" -> Color(0xFF2DD4BF)
    "violet" -> Color(0xFF8B5CF6)
    "amber" -> Color(0xFFF59E0B)
    "rose" -> Color(0xFFEC4899)
    "green" -> Color(0xFF34D399)
    else -> Color(0xFF818CF8) // indigo
}

// v1.2.10: optically centered text in every shape — no font padding,
// line height trimmed both sides and centered, so button/chip/pill
// labels (e.g. "Mark watched") sit dead-center, not high/low.
private val CenteredPlatform = PlatformTextStyle(includeFontPadding = false)
private val CenteredLineHeight = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.Both,
)

private val NovaTypography = Typography(
    displaySmall = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.ExtraBold,
        fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = (-0.5).sp,
    ),
    headlineLarge = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.ExtraBold,
        fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 27.sp, lineHeight = 33.sp, letterSpacing = (-0.3).sp,
    ),
    headlineSmall = TextStyle(
        platformStyle = CenteredPlatform, lineHeightStyle = CenteredLineHeight,
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 23.sp, lineHeight = 29.sp, letterSpacing = (-0.2).sp,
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

private fun scaledTypography(scale: Float): Typography {
    if (scale == 1f) return NovaTypography
    fun TextStyle.scaled() = copy(
        fontSize = fontSize * scale,
        lineHeight = lineHeight * scale,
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
    AnimationPrefs.bouncy = settings.bouncyAnimations && !settings.dataSaver
    DataSaverPrefs.enabled = settings.dataSaver
    DesignPrefs.aurora = settings.designTheme != "Classic"
    DesignPrefs.nebulaSilk = settings.designTheme == "Nebula Silk"
    val dark = when (settings.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val dynamic = settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    // Resolve + apply the live trio BEFORE building the scheme, so
    // primary/secondary/tertiary and every NovaColors gradient,
    // border and glow agree in the same frame. Precedence is
    // last-tapped-wins: accent/pack taps turn dynamic off and an
    // accent tap resets the pack to Nova (DetailSettings), so a
    // non-default pack here means the pack was picked last.
    val trio = NovaColors.trioFor(settings.accent, settings.themePack)
    val accent = if (settings.themePack != "Nova") trio[0] else accentColor(settings.accent)
    val colorScheme = when {
        dynamic -> {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> darkColorScheme(
            primary = accent,
            onPrimary = Color.White,
            primaryContainer = Color(0xFF2A2150),
            onPrimaryContainer = Color(0xFFE6E0FF),
            secondary = trio[2],
            onSecondary = Color(0xFF04222B),
            tertiary = trio[1],
            onTertiary = Color.White,
            background = if (settings.amoledBlack) Color.Black else NovaColors.Ink,
            onBackground = NovaColors.TextPrimary,
            surface = if (settings.amoledBlack) Color.Black else NovaColors.InkRaised,
            onSurface = NovaColors.TextPrimary,
            surfaceVariant = NovaColors.InkCard,
            onSurfaceVariant = NovaColors.TextSecondary,
            surfaceContainerLowest = if (settings.amoledBlack) Color.Black else NovaColors.Ink,
            surfaceContainerLow = NovaColors.InkRaised,
            surfaceContainer = NovaColors.InkCard,
            surfaceContainerHigh = NovaColors.InkCardSoft,
            surfaceContainerHighest = Color(0xFF222238),
            outline = Color(0xFF3A3A52),
            outlineVariant = Color(0xFF262640),
            error = Color(0xFFF87171),
            errorContainer = Color(0xFF450A0A),
            onErrorContainer = Color(0xFFFECACA),
        )
        else -> lightColorScheme(
            primary = accent,
            onPrimary = Color.White,
            secondary = trio[2],
            tertiary = trio[1],
            background = Color(0xFFF6F6FB),
            onBackground = Color(0xFF12121F),
            surface = Color.White,
            onSurface = Color(0xFF12121F),
            surfaceVariant = Color(0xFFE9E9F4),
            onSurfaceVariant = Color(0xFF3D3D55),
            primaryContainer = Color(0xFFE6E0FF),
            onPrimaryContainer = Color(0xFF2A2150),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color(0xFFF6F6FB),
            surfaceContainer = Color(0xFFEEEEF7),
            surfaceContainerHigh = Color(0xFFE9E9F4),
            surfaceContainerHighest = Color(0xFFE0E0F0),
            outline = Color(0xFFC6C6DA),
            outlineVariant = Color(0xFFDEDEEE),
        )
    }
    if (dynamic) {
        NovaColors.applyDynamic(colorScheme, dark)
    } else if (settings.themePack != "Nova") {
        NovaColors.applyPack(settings.themePack)
    } else {
        NovaColors.applyAccent(settings.accent)
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalNovaDark provides dark) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = scaledTypography(settings.fontScale.coerceIn(0.85f, 1.3f)),
            shapes = NovaShapes,
        ) {
            // Surface sets LocalContentColor from the scheme. Without it,
            // Texts without an explicit color default to BLACK — which is
            // exactly the black-on-dark bug seen on device.
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = colorScheme.background,
                contentColor = colorScheme.onBackground,
                content = content,
            )
        }
    }
}

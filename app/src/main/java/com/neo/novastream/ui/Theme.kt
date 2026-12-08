package com.neo.novastream.ui

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.ThemeMode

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

    val Violet = Color(0xFF8B5CF6)
    val Magenta = Color(0xFFEC4899)
    val Cyan = Color(0xFF22D3EE)
    val Gold = Color(0xFFFBBF24)
    val LiveRed = Color(0xFFEF4444)
    val HeartPink = Color(0xFFF43F5E)

    val TextPrimary = Color(0xFFF5F5FA)
    val TextSecondary = Color(0xFFA1A1B8)
    val TextTertiary = Color(0xFF6E6E85)

    /** Signature accent gradient used for buttons, indicators, logo. */
    val accentGradient = Brush.horizontalGradient(listOf(Violet, Magenta, Cyan))
    val accentGradientDiagonal = Brush.linearGradient(listOf(Violet, Magenta, Cyan))

    /** Ambient backdrop: deep ink with a violet wash at the top. */
    val backdropGradient = Brush.verticalGradient(
        listOf(Color(0xFF17102E), Color(0xFF0A0A18), Ink)
    )

    /** Glass panel fill (translucent white over the backdrop). */
    val glassFill = Brush.verticalGradient(
        listOf(Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.04f))
    )
    val glassBorder = Color.White.copy(alpha = 0.13f)
    val glassBorderSoft = Color.White.copy(alpha = 0.08f)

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

private fun accentColor(name: String): Color = when (name) {
    "teal" -> Color(0xFF2DD4BF)
    "violet" -> NovaColors.Violet
    "amber" -> Color(0xFFF59E0B)
    "rose" -> NovaColors.Magenta
    "green" -> Color(0xFF34D399)
    else -> Color(0xFF818CF8) // indigo
}

private val NovaTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.ExtraBold,
        fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = (-0.5).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.ExtraBold,
        fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.3).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 19.sp, lineHeight = 25.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp, lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 16.sp, lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 14.sp, lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 12.sp, lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.2.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.6.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 1.1.sp,
    ),
)

private val NovaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun NovaStreamTheme(settings: AppSettings, content: @Composable () -> Unit) {
    AnimationPrefs.bouncy = settings.bouncyAnimations
    val dark = when (settings.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val accent = accentColor(settings.accent)
    val colorScheme = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> darkColorScheme(
            primary = accent,
            onPrimary = Color.White,
            primaryContainer = Color(0xFF2A2150),
            onPrimaryContainer = Color(0xFFE6E0FF),
            secondary = NovaColors.Cyan,
            onSecondary = Color(0xFF04222B),
            tertiary = NovaColors.Magenta,
            onTertiary = Color.White,
            background = NovaColors.Ink,
            onBackground = NovaColors.TextPrimary,
            surface = NovaColors.InkRaised,
            onSurface = NovaColors.TextPrimary,
            surfaceVariant = NovaColors.InkCard,
            onSurfaceVariant = NovaColors.TextSecondary,
            surfaceContainerLowest = NovaColors.Ink,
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
            secondary = Color(0xFF0891B2),
            tertiary = NovaColors.Magenta,
            background = Color(0xFFF6F6FB),
            onBackground = Color(0xFF12121F),
            surface = Color.White,
            onSurface = Color(0xFF12121F),
            surfaceVariant = Color(0xFFE9E9F4),
            onSurfaceVariant = Color(0xFF55556E),
            outline = Color(0xFFC6C6DA),
            outlineVariant = Color(0xFFDEDEEE),
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalNovaDark provides dark) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = NovaTypography,
            shapes = NovaShapes,
            content = content,
        )
    }
}

package com.neo.novastream.ui

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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

object NovaColors {
    val DeepNavy = Color(0xFF070B1A)
    val NavySurface = Color(0xFF0E152E)
    val NavyCard = Color(0xFF16203F)
    val NavyCardSoft = Color(0xFF1B2749)
    val Indigo = Color(0xFF3D5AFE)
    val Violet = Color(0xFF7C4DFF)
    val Cyan = Color(0xFF00B8D4)
    val Gold = Color(0xFFFFC107)

    val heroGradient = Brush.horizontalGradient(listOf(Indigo, Violet, Cyan))
    val backdropGradient = Brush.verticalGradient(
        listOf(Color(0xFF101A3E), DeepNavy, Color(0xFF04060F))
    )
}

private fun accentColor(name: String): Color = when (name) {
    "teal" -> Color(0xFF00BFA5)
    "violet" -> Color(0xFF7C4DFF)
    "amber" -> Color(0xFFFF8F00)
    "rose" -> Color(0xFFE91E63)
    "green" -> Color(0xFF00C853)
    else -> Color(0xFF3D5AFE) // indigo
}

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
            secondary = NovaColors.Cyan,
            tertiary = NovaColors.Gold,
            background = NovaColors.DeepNavy,
            surface = NovaColors.NavySurface,
            surfaceVariant = NovaColors.NavyCard,
            onBackground = Color(0xFFE8ECFA),
            onSurface = Color(0xFFE8ECFA),
            onSurfaceVariant = Color(0xFFA7B0D0),
        )
        else -> lightColorScheme(
            primary = accent,
            secondary = NovaColors.Cyan,
            background = Color(0xFFF4F6FF),
            surface = Color.White,
            surfaceVariant = Color(0xFFE3E8FA),
        )
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}

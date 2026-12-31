package com.neo.novastream

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.neo.novastream.ui.DangerButton
import com.neo.novastream.ui.GlassButton
import com.neo.novastream.ui.GradientButton
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.ThemeMode
import com.neo.novastream.ui.L10n
import com.neo.novastream.ui.NovaStreamTheme
import com.neo.novastream.ui.NovaChip
import com.neo.novastream.ui.SeeAllButton
import com.neo.novastream.ui.WindowAlignedAmbientBackdrop
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Screenshot-diff harness (structure batch): the exact button /
 * chip states from the debug previews, rendered on the JVM.
 * Record with :ui:recordRoborazziDebug, verify in CI with
 * :ui:verifyRoborazziDebug. Design values unchanged; a pixel
 * diff means a design change nobody approved.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp")
class ComponentsScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @After fun restoreLanguage() {
        L10n.arabic = false
    }

    @Test fun buttonsEnglish() {
        composeRule.setContent {
            NovaStreamTheme(AppSettings(themeMode = ThemeMode.DARK)) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .background(Color(0xFF0B0B16))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GradientButton(text = "Play", onClick = {})
                    GlassButton(text = "Trailer", onClick = {})
                    DangerButton(text = "Delete", onClick = {})
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NovaChip(label = "Movies", selected = true) {}
                        NovaChip(label = "Series", selected = false) {}
                    }
                    SeeAllButton(onClick = {})
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test fun seeAllBackdropIsOpaqueOverHome() {
        composeRule.setContent {
            NovaStreamTheme(AppSettings(themeMode = ThemeMode.DARK)) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Home behind the overlay: bright red with
                    // text that must not show through.
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Red)
                            .padding(16.dp),
                    ) {
                        androidx.compose.material3.Text(
                            "HOME BEHIND SEE ALL",
                            color = Color.White,
                        )
                    }
                    WindowAlignedAmbientBackdrop(
                        modifier = Modifier.fillMaxSize(),
                    )
                    androidx.compose.material3.Text(
                        "Highly Rated 7.5+",
                        color = Color.White,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test fun buttonsArabicRtl() {
        L10n.arabic = true
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                NovaStreamTheme(AppSettings(themeMode = ThemeMode.DARK, appLanguage = "ar")) {
                    Column(
                        modifier = Modifier
                            .width(360.dp)
                            .background(Color(0xFF0B0B16))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        GradientButton(text = "Play", onClick = {})
                        GlassButton(text = "Trailer", onClick = {})
                        DangerButton(text = "Delete", onClick = {})
                        SeeAllButton(onClick = {})
                    }
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test fun buttonsLargeFont() {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = density.density, fontScale = 1.6f,
                ),
            ) {
                NovaStreamTheme(AppSettings(themeMode = ThemeMode.DARK)) {
                    Column(
                        modifier = Modifier
                            .width(360.dp)
                            .background(Color(0xFF0B0B16))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        GradientButton(text = "Check for updates", onClick = {})
                        GlassButton(text = "Open-source licenses", onClick = {})
                    }
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }
}

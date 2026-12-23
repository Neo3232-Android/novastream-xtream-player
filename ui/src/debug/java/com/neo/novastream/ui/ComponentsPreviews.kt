package com.neo.novastream.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

// Debug-only previews (structure batch): moved out of the
// release source set so no preview tooling ships in the APK.
// Same previews, same design values.
// ------------------------------------------------------------ previews
// Audit D preview/screenshot infra: button/chip states in
// English, Arabic RTL, and 160% font, renderable in Android
// Studio preview / screenshot tooling without new modules.
// (A Roborazzi/Paparazzi harness needs build-file + test-source
// changes outside this subset; these previews are its inputs.)

@Preview(name = "Buttons EN", showBackground = true, backgroundColor = 0xFF0B0B16)
@Composable
private fun NovaButtonsPreview() {
    MaterialTheme {
        Column(
            modifier = Modifier.padding(16.dp),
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

@Preview(name = "Buttons Arabic RTL", showBackground = true, backgroundColor = 0xFF0B0B16)
@Composable
private fun NovaButtonsArabicPreview() {
    // Preview-only: flips the dictionary + layout direction.
    L10n.arabic = true
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GradientButton(text = "Play", onClick = {})
                GlassButton(text = "Trailer", onClick = {})
                DangerButton(text = "Delete", onClick = {})
                SeeAllButton(onClick = {})
                QualityPickerButton(
                    currentQuality = "1080p", copies = 3, onClick = {},
                )
            }
        }
    }
}

@Preview(name = "Buttons 160% font", showBackground = true, backgroundColor = 0xFF0B0B16)
@Composable
private fun NovaButtonsLargeFontPreview() {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides androidx.compose.ui.unit.Density(
            density = density.density, fontScale = 1.6f,
        ),
    ) {
        MaterialTheme {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GradientButton(text = "Check for updates", onClick = {})
                GlassButton(text = "Open-source licenses", onClick = {})
                NovaOptionRow(
                    label = "Automatic refresh",
                    subtitle = "On app open when due, never mid-session",
                    selected = true,
                ) {}
            }
        }
    }
}

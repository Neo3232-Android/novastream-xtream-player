package com.neo.novastream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import java.text.SimpleDateFormat
import java.util.Date

// Formatting, seek slider, subtitle preview and button previews.
// The rest of the former god file lives in ComponentsAnimation,
// ComponentsBackdrop, ComponentsSurfaces, ComponentsBadges,
// ComponentsPoster and ComponentsCards (audit J, verbatim moves,
// same package, behaviour/design exact).
//
// ui -> data inversion DONE (integration K): ratings/logos/
// backdrop/gate reads go through the :core UiDataBridge
// (UiData.bridge, installed by :app from :data), and
// BoundedLruCache/PosterDecodeSize/PosterMath live in :core.
// :ui depends on :core only, never :data.
// ------------------------------------------------------------ formatting

// Dates/numbers follow the app language (audit D): Arabic
// month names + Arabic-Indic digits in Arabic mode, system
// locale otherwise. Patterns/shapes unchanged.
fun formatCatalogTimestamp(epochMs: Long): String =
    SimpleDateFormat("dd MMM HH:mm", L10n.locale()).format(Date(epochMs))

fun formatEpochDate(epochSec: Long): String {
    if (epochSec <= 0) return "—"
    return SimpleDateFormat("dd MMM yyyy", L10n.locale()).format(Date(epochSec * 1000))
}

fun formatEpochTime(epochSec: Long): String {
    if (epochSec <= 0) return ""
    return SimpleDateFormat("HH:mm", L10n.locale()).format(Date(epochSec * 1000))
}

fun formatDuration(secs: Long): String {
    if (secs <= 0) return ""
    val h = secs / 3600
    val m = (secs % 3600) / 60
    if (L10n.arabic) {
        return when {
            h > 0 -> "${L10n.digits(h)} س ${L10n.digits(m)} د"
            m > 0 -> "${L10n.digits(m)} د"
            else -> "${L10n.digits(secs)} ث"
        }
    }
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m"
        else -> "${secs}s"
    }
}

/** Seek fraction 0..1, safe for live/unknown durations. Pure. */
fun novaSeekFraction(positionMs: Long, durationMs: Long): Float =
    if (durationMs <= 0) 0f
    else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

/**
 * TalkBack semantics for the player seek bar (audit D). The
 * seek bar itself lives in the player module
 * (PlayerSheets.NovaSeekBar), outside this subset, so this is
 * the integration helper: apply to its gesture Box as
 *   Modifier.novaSeekSemantics(positionMs, durationMs,
 *       onSeekToFraction = onTapSeek,
 *       onSeekByMs = { delta -> ... })
 * Gives one focusable node: label, spoken position/total/
 * percent state, progress range + set-progress (TalkBack
 * swipe up/down), and ±10s custom actions. 48dp minimum
 * touch height (compact 38dp seek grows to 48dp when applied;
 * pass minTouchHeight to keep a smaller visual if required).
 */
fun Modifier.novaSeekSemantics(
    positionMs: Long,
    durationMs: Long,
    onSeekToFraction: (Float) -> Unit,
    onSeekByMs: ((Long) -> Unit)? = null,
    minTouchHeight: Dp = NovaTokens.TouchTarget,
): Modifier = this
    .heightIn(min = minTouchHeight)
    .semantics(mergeDescendants = true) {
        contentDescription = L10n.seekLabel()
        stateDescription = L10n.seekState(positionMs, durationMs)
        progressBarRangeInfo = ProgressBarRangeInfo(
            current = novaSeekFraction(positionMs, durationMs),
            range = 0f..1f,
        )
        setProgress { target ->
            onSeekToFraction(target.coerceIn(0f, 1f))
            true
        }
        if (onSeekByMs != null) {
            customActions = listOf(
                CustomAccessibilityAction(L10n.t("Back 10 seconds")) {
                    onSeekByMs(-10_000L); true
                },
                CustomAccessibilityAction(L10n.t("Forward 10 seconds")) {
                    onSeekByMs(10_000L); true
                },
            )
        }
    }

/**
 * Fitted slider (screenshots 2026-12-14): the stock Material3
 * expressive slider rendered a ~45dp vertical-bar thumb and a
 * thick split track that looked distorted in Settings. Same
 * gesture/semantics, premium proportions: 22dp round thumb,
 * 6dp pill track, accent-gradient active portion, step ticks.
 * 48dp touch height preserved by the Slider itself.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun NovaSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    // TalkBack label (e.g. "Font size"); the slider's own
    // progress semantics stay, this names what is adjusting.
    description: String? = null,
) {
    val inactive = MaterialTheme.colorScheme.surfaceContainerHighest
    // thumb/track slots exist only on the SliderState overload in
    // this Material3; keep state synced with the hoisted value.
    val sliderState = remember(steps, valueRange) {
        SliderState(
            value = value,
            steps = steps,
            trackRange = valueRange,
        )
    }
    LaunchedEffect(value) {
        if (sliderState.value != value) sliderState.value = value
    }
    // Physical LTR always: a slider's fill/thumb/gesture must
    // not mirror in RTL (min stays left, max right), matching
    // the player seek bar. Design/animation unchanged.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Slider(
        state = sliderState,
        onValueChange = onValueChange,
        modifier = modifier
            .heightIn(min = NovaTokens.TouchTarget)
            .then(
                if (description != null) {
                    Modifier.semantics {
                        contentDescription = L10n.t(description)
                    }
                } else {
                    Modifier
                },
            ),
        onValueChangeFinished = onValueChangeFinished,
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = Color.Transparent,
            inactiveTrackColor = Color.Transparent,
            activeTickColor = Color.White.copy(alpha = 0.7f),
            inactiveTickColor = MaterialTheme.colorScheme.onSurfaceVariant
                .copy(alpha = 0.55f),
        ),
        thumb = {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .shadow(4.dp, CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(2.dp, NovaColors.Magenta, CircleShape),
            )
        },
        track = { state ->
            val fraction = if (state.trackRange.endInclusive > state.trackRange.start) {
                ((state.value - state.trackRange.start) /
                    (state.trackRange.endInclusive - state.trackRange.start))
                    .coerceIn(0f, 1f)
            } else 0f
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(inactive),
            ) {
                Box(
                    modifier = Modifier
                        .align(androidx.compose.ui.AbsoluteAlignment.CenterLeft)
                        .fillMaxWidth(fraction)
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.accentGradient),
                )
                if (state.steps > 0) {
                    for (i in 0..state.steps + 1) {
                        val tickFraction = i.toFloat() / (state.steps + 1)
                        Box(
                            modifier = Modifier
                                .align(androidx.compose.ui.AbsoluteAlignment.CenterLeft)
                                .offset(x = (maxWidth - 5.dp) * tickFraction)
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (tickFraction <= fraction) {
                                        Color.White.copy(alpha = 0.75f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                            .copy(alpha = 0.55f)
                                    }
                                ),
                        )
                    }
                }
            }
        },
    )
    }
}

/** Compose colour for a stored subtitle colour name. */
fun subtitleComposeColor(name: String): Color = when (name) {
    "Yellow" -> Color.Yellow
    "Cyan" -> Color.Cyan
    "Green" -> Color.Green
    "Pink" -> Color(0xFFFF7AC6)
    else -> Color.White
}

/**
 * Live subtitle-look preview (v1.2.156): a mini cinema stage that
 * re-renders instantly as size/colour/background/bold/outline
 * change, using exactly the same rendering choices as the player
 * overlay. Shown in the player subtitle sheet and in Settings.
 */
@Composable
fun SubtitleStylePreview(
    sizeSp: Int,
    colorName: String,
    background: Boolean,
    bold: Boolean,
    outline: Boolean,
    previewText: String = "هذه ترجمة تجريبية · Subtitle preview",
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(104.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        Color(0xFF1B1035),
                        Color(0xFF3B1154),
                        Color(0xFF062A3A),
                    ),
                ),
            )
            .border(
                1.dp, Color.White.copy(alpha = 0.16f),
                RoundedCornerShape(20.dp),
            )
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            "LIVE PREVIEW",
            color = Color.White.copy(alpha = 0.55f),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.align(Alignment.TopStart),
        )
        Text(
            previewText.ifBlank {
                "هذه ترجمة تجريبية · Subtitle preview"
            },
            color = subtitleComposeColor(colorName),
            fontSize = sizeSp.coerceIn(12, 32).sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge.copy(
                shadow = if (outline) {
                    androidx.compose.ui.graphics.Shadow(
                        color = Color.Black,
                        offset = Offset(1.5f, 1.5f),
                        blurRadius = 3f,
                    )
                } else {
                    null
                },
            ),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (background) {
                        Color.Black.copy(alpha = 0.63f)
                    } else {
                        Color.Transparent
                    },
                )
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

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

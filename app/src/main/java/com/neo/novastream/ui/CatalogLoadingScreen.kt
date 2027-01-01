package com.neo.novastream.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Dedicated full-screen catalog loading: Live TV → Movies → Series.
 *
 * Smoothness rules: every animation is graphicsLayer/alpha only, progress
 * state writes are throttled in the ViewModel, and all network/parsing
 * happens off the main thread — so this screen animates at display rate
 * even while 60k items stream in. Data-saver / bouncy-off calm it down.
 */
@Composable
fun CatalogLoadingScreen(vm: AppViewModel, state: UiState) {
    val load by vm.catalogLoadState.collectAsStateWithLifecycle()
    val lively = AnimationPrefs.bouncy && !state.settings.dataSaver
    val transition = rememberInfiniteTransition(label = "loadingAmbient")
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (lively) 1.07f else 1f,
        animationSpec = infiniteRepeatable(
            tween(1_600, easing = FastOutSlowInEasing), RepeatMode.Reverse,
        ),
        label = "logoPulse",
    )
    val floatY by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (lively) -10f else 0f,
        animationSpec = infiniteRepeatable(
            tween(2_200, easing = FastOutSlowInEasing), RepeatMode.Reverse,
        ),
        label = "logoFloat",
    )
    val glowAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = if (lively) 0.65f else 0.35f,
        animationSpec = infiniteRepeatable(
            tween(2_600, easing = LinearEasing), RepeatMode.Reverse,
        ),
        label = "glow",
    )

    // Sections download sequentially: Live finishes, then
    // Movies, then Series. Row percent is that section's
    // downloaded wire bytes / total wire bytes; overall is
    // total wire bytes received / total wire bytes, capped
    // at 99 until the swap is verified. Numbers are exact
    // (never tweened, which made them lag real bytes);
    // only the bar fill animates smoothly between them.
    val steps = listOf(
        Triple("live", "Live TV", load.loadedLiveCount) to load.loadLivePercent,
        Triple("vod", "Movies", load.loadedVodCount) to load.loadVodPercent,
        Triple("series", "Series", load.loadedSeriesCount) to load.loadSeriesPercent,
    )
    // -1 = unknown total (first-ever chunked load):
    // indeterminate, no invented percent (Phase 7).
    // Same sequential design; only the number/bar fill
    // become indeterminate until a real denominator or
    // verified completion exists.
    val overallKnown = load.loadOverallPercent >= 0
    val targetProgress =
        load.loadOverallPercent.coerceAtLeast(0) / 100f
    val animatedOverall = load.loadOverallPercent
    val indeterminateSlide by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1_400, easing = LinearEasing),
            RepeatMode.Restart,
        ),
        label = "loadIndeterminate",
    )
    val progress by animateFloatAsState(
        targetValue = targetProgress,
        // Smooth monotonic fill, no spring overshoot past
        // the real downloaded fraction.
        animationSpec = tween(300, easing = FastOutSlowInEasing),
        label = "loadProgress",
    )

    Box(modifier = Modifier.fillMaxSize()) {
        AmbientBackdrop(modifier = Modifier.fillMaxSize())
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 36.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(contentAlignment = Alignment.Center) {
                // Soft breathing glow behind the logo.
                Box(
                    modifier = Modifier
                        .size(168.dp)
                        .graphicsLayer {
                            alpha = glowAlpha
                            scaleX = pulse
                            scaleY = pulse
                        }
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    NovaColors.Magenta.copy(alpha = 0.45f),
                                    NovaColors.Violet.copy(alpha = 0.22f),
                                    Color.Transparent,
                                )
                            )
                        )
                )
                Box(
                    modifier = Modifier.graphicsLayer {
                        scaleX = pulse
                        scaleY = pulse
                        translationY = floatY
                    }
                ) {
                    NovaLogo(size = 104.dp)
                }
            }
            Spacer(Modifier.height(26.dp))
            Text(L10n.t("STREAMORA"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                L10n.t("Loading your catalog"),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                state.activeProfile?.name ?: "",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(36.dp))

            steps.forEachIndexed { index, (step, percent) ->
                val (key, label, count) = step
                val done = count >= 0
                val active = !done && (
                    load.loadStep == key ||
                        load.loadStep == key + "Cats" ||
                        (key == "vod" &&
                            load.loadStep == "enrichVod") ||
                        (key == "series" &&
                            load.loadStep == "enrichSeries")
                    )
                LoadingStepRow(
                    label = label,
                    count = count,
                    done = done,
                    active = active,
                    percent = percent,
                    lively = lively,
                    entranceDelayMs = index * 90L,
                )
            }

            Text(
                when (load.loadStep) {
                    "account" -> L10n.t("Checking account…")
                    "publish" -> L10n.t("Applying new catalog…")
                    "prepare" -> L10n.t("Preparing Movies and Series…")
                    "done" -> L10n.t("Catalog verified")
                    else -> if (overallKnown) {
                        L10n.t(
                            "Downloading catalog… " +
                                "$animatedOverall%"
                        )
                    } else {
                        L10n.t("Downloading catalog…")
                    }
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
            load.loadWarning?.let { warning ->
                Text(
                    L10n.t(warning),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Spacer(Modifier.height(28.dp))
            // Gradient progress track; fill width driven by animated
            // fraction, drawn as a scaled layer (no relayout per frame).
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (overallKnown) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX =
                                    progress.coerceAtLeast(0.001f)
                                transformOrigin =
                                    androidx.compose.ui.graphics.TransformOrigin(if (L10n.arabic) 1f else 0f, 0.5f)
                            }
                            .clip(RoundedCornerShape(50))
                            .background(NovaColors.accentGradient)
                    )
                } else {
                    // Indeterminate: same track/gradient, a
                    // sliding segment (graphicsLayer only).
                    // Direction follows layout (RTL mirrors).
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val segment = 0.35f
                                scaleX = segment
                                val travel = 1f + segment
                                // LTR: segment enters left,
                                // exits right; RTL mirrored.
                                val offset = if (L10n.arabic) {
                                    1f - indeterminateSlide *
                                        travel
                                } else {
                                    indeterminateSlide * travel -
                                        segment
                                }
                                translationX = offset * size.width
                                transformOrigin =
                                    androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                            }
                            .clip(RoundedCornerShape(50))
                            .background(NovaColors.accentGradient)
                    )
                }
            }
            Spacer(Modifier.height(30.dp))
            GlassButton(text = L10n.t("Cancel"), onClick = { vm.cancelRefresh() })
            Text(L10n.t("Cancelling keeps your current catalog."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

@Composable
private fun LoadingStepRow(
    label: String,
    count: Int,
    done: Boolean,
    active: Boolean,
    percent: Int,
    lively: Boolean,
    entranceDelayMs: Long,
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (lively) delay(entranceDelayMs)
        shown = true
    }
    val rowAlpha by animateFloatAsState(
        targetValue = when {
            !shown -> 0f
            done || active -> 1f
            else -> 0.55f
        },
        animationSpec = tween(450, easing = FastOutSlowInEasing),
        label = "rowAlpha",
    )
    val rowOffset by animateFloatAsState(
        targetValue = if (shown) 0f else 36f,
        animationSpec = if (lively) {
            spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(300)
        },
        label = "rowOffset",
    )
    // Checkmark pops in with spring overshoot when the section lands.
    val checkScale by animateFloatAsState(
        targetValue = if (done) 1f else 0.4f,
        animationSpec = if (lively) {
            spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium)
        } else {
            tween(200)
        },
        label = "checkScale",
    )
    val animatedPercent = percent.coerceIn(0, 100)
    val animatedCount by animateIntAsState(
        targetValue = count.coerceAtLeast(0),
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "countUp",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .graphicsLayer {
                alpha = rowAlpha
                translationY = rowOffset
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Fixed 32dp slot for every state so nothing shifts or clips.
        Box(
            modifier = Modifier.size(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                done -> Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = Color(0xFF34D399),
                    modifier = Modifier
                        .size(30.dp)
                        .graphicsLayer {
                            scaleX = checkScale
                            scaleY = checkScale
                        },
                )
                active -> CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    color = NovaColors.Magenta,
                    strokeWidth = 3.dp,
                )
                else -> Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Text(
            L10n.t(label),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        Text(
            when {
                done -> if (label == "Live TV") {
                    L10n.channels(animatedCount)
                } else {
                    L10n.number(animatedCount.toLong())
                }
                active -> if (percent >= 0) {
                    L10n.t("Loading… $animatedPercent%")
                } else {
                    L10n.t("Loading…")
                }
                else -> L10n.t("Waiting")
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}


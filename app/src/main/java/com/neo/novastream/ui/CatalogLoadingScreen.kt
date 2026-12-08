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
import java.util.Locale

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
        targetValue = if (lively) 0.65f else 0.4f,
        animationSpec = infiniteRepeatable(
            tween(2_600, easing = LinearEasing), RepeatMode.Reverse,
        ),
        label = "glow",
    )

    val steps = listOf(
        Triple("live", "Live TV", state.loadedLiveCount),
        Triple("vod", "Movies", state.loadedVodCount),
        Triple("series", "Series", state.loadedSeriesCount),
    )
    val doneCount = steps.count { it.third >= 0 }
    val activeFraction = when {
        state.loadBytesTotal > 0 ->
            (state.loadBytesReceived.toFloat() / state.loadBytesTotal).coerceIn(0f, 1f)
        state.loadBytesReceived > 0 -> 0.5f // alive, size unknown
        else -> 0f
    }
    val targetProgress = ((doneCount + activeFraction) / 3f).coerceIn(0f, 1f)
    val progress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = if (lively) {
            spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow)
        } else {
            tween(400, easing = FastOutSlowInEasing)
        },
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
            Text(
                "STREAMORA",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "Loading your catalog",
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

            steps.forEachIndexed { index, (key, label, count) ->
                val done = count >= 0
                val active = !done && (state.loadStep == key ||
                    (key == "live" && state.loadStep == "account"))
                LoadingStepRow(
                    label = label,
                    count = count,
                    done = done,
                    active = active,
                    bytesReceived = if (active) state.loadBytesReceived else 0L,
                    lively = lively,
                    entranceDelayMs = index * 90L,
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
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = progress.coerceAtLeast(0.001f)
                            transformOrigin =
                                androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                        }
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.accentGradient)
                )
            }
            Spacer(Modifier.height(30.dp))
            GlassButton(text = "Cancel", onClick = { vm.cancelRefresh() })
            Text(
                "Cancelling keeps your current catalog.",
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
    bytesReceived: Long,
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
            label,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        Text(
            when {
                done -> String.format(Locale.US, "%,d", animatedCount) +
                    if (label == "Live TV") " channels" else ""
                active && bytesReceived > 0 ->
                    "Loading… ${formatBytes(bytesReceived)}"
                active -> "Loading…"
                else -> "Waiting"
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 ->
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

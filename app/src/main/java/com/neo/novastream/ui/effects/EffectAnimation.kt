package com.neo.novastream.ui.effects

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.sin

// Effects-engine animation core (Mohammed, 2026-12-25):
// animations belong in the engine from day one. One clock,
// easing/spring presets, breathing/drift/colour travel/sheen
// phases, touch press/drag/release, entrance and carousel
// transitions. Everything is read in the draw phase only, so
// animating light never recomposes layout and never touches
// Animation v2 card bounce or scroll smoothness.
//
// Pause rules: the clock runs only while composed AND the
// lifecycle is RESUMED (off-screen/background = no work).
// Animations-off or data-saver = static balanced light.
// Scrolling NEVER fades the light (v1.2.255 complaint).

/** Easing presets shared by every effect. */
object EffectEasing {
    /** Gentle in/out for breathing and drift. */
    fun smooth(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /** Fast start, soft landing for blooms and entrances. */
    fun bloom(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return 1f - (1f - x) * (1f - x) * (1f - x)
    }

    /** 0..1 breathing wave from a 0..1 phase. */
    fun breath(phase: Float): Float =
        0.5f + 0.5f * sin(phase * 2f * PI.toFloat() - PI.toFloat() / 2f)
}

/** Spring presets: touch settle and entrance feel. */
object EffectSprings {
    fun <T> touch() = spring<T>(
        dampingRatio = 0.72f,
        stiffness = Spring.StiffnessMediumLow,
    )

    fun <T> entrance() = spring<T>(
        dampingRatio = 0.8f,
        stiffness = Spring.StiffnessLow,
    )

    fun <T> settle() = tween<T>(560, easing = FastOutSlowInEasing)
}

/**
 * Batch 4 (audit #13): ONE shared clock for every effect
 * instance (the three composed Featured pages used to run
 * three frame loops + three shader-time writes). A single
 * driver instance advances it at ~20Hz while RESUMED; if
 * that page is disposed another instance takes over within
 * 250ms. Entrance/bloom stay per-instance. Phases are now
 * in sync across pages; the light itself is unchanged.
 */
internal object SharedEffectClock {
    var timeSeconds by mutableFloatStateOf(0f)
    val driverActive = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Trace v1.2.409: false while Featured is not the
     * visible surface (Home kept composed under another
     * section, See All/detail covering it). The driver
     * pauses instead of invalidating hidden glow draw;
     * phase resumes without a jump on return.
     */
    @Volatile var visible: Boolean = true
}

/**
 * Live animation state for one effect instance. All values
 * are snapshot floats read inside drawBehind, so updates
 * invalidate drawing only -- never composition or layout.
 */
class EffectAnimationState internal constructor(
    private val spec: EffectSpec,
    private val motion: Boolean,
) {
    /** Shared-clock seconds; frozen when motion is off. */
    val timeSeconds: Float
        get() = if (motion) SharedEffectClock.timeSeconds else 0f

    /** Entrance 0..1 (fade/rise-in, never a pop). */
    val entrance = Animatable(if (motion) 0f else 1f)

    /** Touch bloom 0..1: press blooms, release settles. */
    val bloom = Animatable(0f)
    val touchX = Animatable(0.5f)
    val touchY = Animatable(0.35f)

    val breathPhase: Float
        get() = if (motion) {
            (timeSeconds * 1000f / spec.breathPeriodMs) % 1f
        } else {
            0.25f
        }

    val breath: Float get() = EffectEasing.breath(breathPhase)

    val driftPhase: Float
        get() = if (motion) {
            (timeSeconds * 1000f / spec.driftPeriodMs) % 1f
        } else {
            0f
        }

    /** Sheen sweep position 0..1, looping with a rest gap. */
    val sheenPhase: Float
        get() = if (motion) {
            (timeSeconds * 1000f / spec.sheenPeriodMs) % 1f
        } else {
            2f // parked off-card: no sheen when static
        }
}

/**
 * Remember + drive an [EffectAnimationState]: entrance on
 * first composition, clock while RESUMED. Carousel pages are
 * disposed when far off-screen by the pager, which stops the
 * clock with them; off-centre dimming is the caller's factor.
 */
@Composable
internal fun rememberEffectAnimation(
    spec: EffectSpec,
    motion: Boolean,
): EffectAnimationState {
    val state = remember(spec, motion) { EffectAnimationState(spec, motion) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(state, motion) {
        if (motion) {
            state.entrance.animateTo(1f, EffectSprings.entrance())
        } else {
            state.entrance.snapTo(1f)
        }
    }
    LaunchedEffect(state, motion, lifecycleOwner) {
        if (!motion) return@LaunchedEffect
        // Driver election: exactly one composed instance
        // advances the shared clock; the rest wait and take
        // over if the driver page is disposed.
        while (true) {
            if (SharedEffectClock.driverActive
                    .compareAndSet(false, true)
            ) {
                try {
                    lifecycleOwner.repeatOnLifecycle(
                        Lifecycle.State.RESUMED,
                    ) {
                        var startNanos = -1L
                        var baseSeconds =
                            SharedEffectClock.timeSeconds
                        var lastWriteNanos = 0L
                        while (true) {
                            // Freeze breath/beam writes during
                            // any scroll (v1.2.317): idle AGSL
                            // re-raster x3 pages competed with
                            // fling frames. Swipe lean is
                            // draw-phase and still updates;
                            // phase resumes without a jump.
                            if (!SharedEffectClock.visible) {
                                startNanos = -1L
                                kotlinx.coroutines.delay(250)
                                continue
                            }
                            if (com.neo.novastream.ui
                                    .ScrollGate.scrolling
                            ) {
                                startNanos = -1L
                                kotlinx.coroutines.delay(48)
                                continue
                            }
                            // Sleep to just before the next
                            // ~20Hz quantum, then resync on
                            // one frame (v1.2.308): waking on
                            // every vsync (120x/s) to write
                            // 20x/s competed with scroll
                            // frames. Phase is frame-time
                            // based, so the light is identical.
                            withFrameNanos { frame ->
                                if (startNanos < 0L) {
                                    startNanos = frame
                                    baseSeconds =
                                        SharedEffectClock.timeSeconds
                                }
                                if (frame - lastWriteNanos >=
                                    48_000_000L
                                ) {
                                    lastWriteNanos = frame
                                    SharedEffectClock.timeSeconds =
                                        baseSeconds +
                                        (frame - startNanos) /
                                        1_000_000_000f
                                }
                            }
                            kotlinx.coroutines.delay(44)
                        }
                    }
                } finally {
                    SharedEffectClock.driverActive.set(false)
                }
            }
            kotlinx.coroutines.delay(250)
        }
    }
    return state
}

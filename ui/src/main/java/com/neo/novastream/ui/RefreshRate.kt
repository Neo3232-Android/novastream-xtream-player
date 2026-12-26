package com.neo.novastream.ui

import android.app.Activity
import android.content.Context
import android.view.View

/**
 * Real display refresh-rate control: requests the highest (or chosen)
 * supported mode at the current resolution and reads back the live Hz.
 * Panel max still depends on device display settings — no fake label.
 */
object RefreshRate {
    private const val PREFS = "refresh_rate"
    private const val KEY = "option"

    /** Last chosen option, readable before first composition. */
    fun savedOption(context: Context): String =
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY, "Auto") ?: "Auto"
        }.getOrDefault("Auto")

    fun apply(activity: Activity, option: String) {
        runCatching {
            val prefs = activity.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE,
            )
            if (prefs.getString(KEY, "Auto") != option) {
                prefs.edit().putString(KEY, option).apply()
            }
            // ARR vote (API 35+): without it the system/vendor
            // can vote the window down to 60 between touches
            // even with a preferred display mode. Auto/120 ask
            // for the high category and opt out of the
            // power-savings frame-rate balance; explicit
            // 90/60 ask for that rate. Design untouched.
            if (android.os.Build.VERSION.SDK_INT >= 35) {
                val decor = activity.window.decorView
                decor.requestedFrameRate = when (option) {
                    "90" -> 90f
                    "60" -> 60f
                    else -> View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
                }
                activity.window.isFrameRatePowerSavingsBalanced =
                    option == "60"
            }
            val display = if (android.os.Build.VERSION.SDK_INT >= 30) activity.display
                else @Suppress("DEPRECATION") activity.windowManager.defaultDisplay
            val modes = display?.supportedModes.orEmpty()
            if (modes.isEmpty()) return
            val target = when (option) {
                "120" -> 120f; "90" -> 90f; "60" -> 60f; else -> Float.MAX_VALUE
            }
            val current = display?.mode
            // Same resolution only; never fall back to a
            // different-resolution mode (that renegotiates
            // the panel and can break the user's cap).
            val best = modes
                .filter {
                    current == null ||
                        (it.physicalWidth == current.physicalWidth &&
                            it.physicalHeight == current.physicalHeight)
                }
                .filter { it.refreshRate <= target + 1f }
                .maxByOrNull { it.refreshRate }
                ?: return
            val attrs = activity.window.attributes
            // Idempotent: re-assigning attributes on every
            // resume schedules a traversal/relayout hitch
            // even when nothing changed.
            if (attrs.preferredDisplayModeId != best.modeId) {
                attrs.preferredDisplayModeId = best.modeId
                activity.window.attributes = attrs
            }
        }
    }

    /**
     * Frame-rate matching (opt-in): request the display mode whose
     * refresh rate is an exact multiple of the video [fps]
     * (24fps film -> 120/72/48Hz, 25 -> 100/50, 30 -> 120/60),
     * same resolution only, so motion has no pull-down judder.
     * No-op for unknown fps or when no mode qualifies.
     */
    fun applyForFps(activity: Activity, fps: Float) {
        if (fps <= 0f) return
        runCatching {
            val display = if (android.os.Build.VERSION.SDK_INT >= 30) {
                activity.display
            } else {
                @Suppress("DEPRECATION")
                activity.windowManager.defaultDisplay
            }
            val current = display?.mode
            val modes = display?.supportedModes.orEmpty().filter {
                current == null ||
                    (it.physicalWidth == current.physicalWidth &&
                        it.physicalHeight == current.physicalHeight)
            }
            if (modes.isEmpty()) return
            val target = com.neo.novastream.data.PosterMath
                .bestRefreshForFps(fps, modes.map { it.refreshRate })
            if (target <= 0f) return
            val best = modes.minByOrNull {
                kotlin.math.abs(it.refreshRate - target)
            } ?: return
            val attrs = activity.window.attributes
            if (attrs.preferredDisplayModeId != best.modeId) {
                attrs.preferredDisplayModeId = best.modeId
                activity.window.attributes = attrs
            }
        }
    }

    /** Live read-back: (current Hz, max supported Hz at this resolution). */
    fun info(activity: Activity): Pair<Float, Float> = runCatching {
        val display = if (android.os.Build.VERSION.SDK_INT >= 30) activity.display
            else @Suppress("DEPRECATION") activity.windowManager.defaultDisplay
        val current = display?.mode
        val max = display?.supportedModes.orEmpty()
            .filter {
                current == null ||
                    (it.physicalWidth == current.physicalWidth &&
                        it.physicalHeight == current.physicalHeight)
            }
            .maxOfOrNull { it.refreshRate } ?: 0f
        (display?.refreshRate ?: 0f) to max
    }.getOrDefault(0f to 0f)
}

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
            // Candidates include each mode's alternative
            // refresh rates (LTPO panels expose 90/60 only
            // there). Pick the highest rate at or under the
            // target. If the best is far under the target
            // (90 on a 60/120 panel, 60 on a 120-only
            // panel), pin NOTHING and let the ARR vote ask
            // for the rate — pinning 60 would cap the panel
            // below what the vote could reach, and a stale
            // pin from a previous setting must never
            // survive (v1.2.308).
            val sameRes = modes.filter {
                current == null ||
                    (it.physicalWidth == current.physicalWidth &&
                        it.physicalHeight == current.physicalHeight)
            }
            val candidates = sameRes.flatMap { mode ->
                val rates = if (
                    android.os.Build.VERSION.SDK_INT >= 31
                ) {
                    listOf(mode.refreshRate) +
                        mode.alternativeRefreshRates.toList()
                } else {
                    listOf(mode.refreshRate)
                }
                rates.map { mode to it }
            }
            val best = candidates
                .filter { it.second <= target + 1f }
                .maxByOrNull { it.second }
                ?.takeIf {
                    target == Float.MAX_VALUE ||
                        it.second >= target * 0.8f
                }
            val attrs = activity.window.attributes
            // Idempotent: re-assigning attributes on every
            // resume schedules a traversal/relayout hitch
            // even when nothing changed.
            val bestId = best?.first?.modeId ?: 0
            // Pre-API35 vote: preferredRefreshRate (never
            // set before) so vendor LTPO cannot vote the
            // window down between touches on older panels.
            val bestRate = best?.second ?: 0f
            if (attrs.preferredDisplayModeId != bestId ||
                attrs.preferredRefreshRate != bestRate
            ) {
                attrs.preferredDisplayModeId = bestId
                attrs.preferredRefreshRate = bestRate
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
            if (attrs.preferredDisplayModeId != best.modeId ||
                attrs.preferredRefreshRate != best.refreshRate
            ) {
                attrs.preferredDisplayModeId = best.modeId
                attrs.preferredRefreshRate = best.refreshRate
                activity.window.attributes = attrs
            }
            // ARR vote must agree with the matched mode
            // (v1.2.308): the decor vote still said HIGH /
            // 90 / 60 from the browse setting, fighting the
            // film-rate mode pin. Vote the matched rate and
            // opt out of power-savings balancing; the browse
            // apply() on player exit restores the setting.
            if (android.os.Build.VERSION.SDK_INT >= 35) {
                activity.window.decorView.requestedFrameRate =
                    best.refreshRate
                activity.window
                    .isFrameRatePowerSavingsBalanced = false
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

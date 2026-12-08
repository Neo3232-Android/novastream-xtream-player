package com.neo.novastream.ui

import android.app.Activity

/**
 * Real display refresh-rate control: requests the highest (or chosen)
 * supported mode at the current resolution and reads back the live Hz.
 * Panel max still depends on device display settings — no fake label.
 */
object RefreshRate {
    fun apply(activity: Activity, option: String) {
        runCatching {
            val display = if (android.os.Build.VERSION.SDK_INT >= 30) activity.display
                else @Suppress("DEPRECATION") activity.windowManager.defaultDisplay
            val modes = display?.supportedModes.orEmpty()
            if (modes.isEmpty()) return
            val target = when (option) {
                "120" -> 120f; "90" -> 90f; "60" -> 60f; else -> Float.MAX_VALUE
            }
            val current = display?.mode
            val best = modes
                .filter {
                    current == null ||
                        (it.physicalWidth == current.physicalWidth &&
                            it.physicalHeight == current.physicalHeight)
                }
                .filter { it.refreshRate <= target + 1f }
                .maxByOrNull { it.refreshRate }
                ?: modes.maxByOrNull { it.refreshRate }
            if (best != null) {
                val attrs = activity.window.attributes
                attrs.preferredDisplayModeId = best.modeId
                attrs.preferredRefreshRate = best.refreshRate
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

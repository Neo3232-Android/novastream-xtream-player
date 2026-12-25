package com.neo.novastream.ui

/**
 * Header text fitting (2026-12-25): greeting and
 * "Name • Server" shrink to fit their column first;
 * ellipsizing is only for truly long text at the floor.
 * Fixed header elements (logo, chevron, refresh, profile)
 * are never pushed or clipped by text.
 */
internal fun headerTextFit(
    measuredPx: Int,
    availablePx: Float,
    minScale: Float = 0.60f,
): Float {
    if (measuredPx <= 0 || availablePx <= 0f) return 1f
    return (availablePx / measuredPx).coerceIn(minScale, 1f)
}

/** Width left for header text after fixed elements/gaps. */
internal fun headerTextAvailablePx(
    columnPx: Float,
    reservedPx: Float,
): Float = (columnPx - reservedPx).coerceAtLeast(0f)

/**
 * Optical greeting nudge (2026-12-25, Mohammed approved
 * preview A): measured left edges of greeting and name are
 * identical, but the name's straight stem looks like it
 * starts before the greeting's curved first letter. Shift
 * the greeting only 2dp toward its start edge so they look
 * aligned; Arabic/RTL mirrors the direction. Layout, fit,
 * name, chevron, orbs and gaps are untouched.
 */
internal fun greetingOpticalOffsetDp(rtl: Boolean): Float =
    if (rtl) 2f else -2f

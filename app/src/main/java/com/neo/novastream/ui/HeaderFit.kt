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

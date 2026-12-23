package com.neo.novastream.data

import kotlinx.serialization.Serializable

/**
 * Multi-view (split-screen live) state machine (audit P2,
 * subset G). Pure, serializable state + transitions only: the
 * player layer owns the actual decoders/surfaces and reads
 * [MultiViewState.audioIndex]/[MultiViewState.gainFor] to decide
 * which single slot is audible. No UI, no design decisions here.
 *
 * Invariants every transition preserves:
 *  - a channel id occupies at most one slot;
 *  - [MultiViewState.focusedIndex] and
 *    [MultiViewState.audioIndex] always point at an occupied
 *    slot, or are -1 when the view is empty;
 *  - exactly one slot is audible (gain 1f), the rest are 0f —
 *    switching audio never restarts a stream, it only moves
 *    which decoder's audio track is enabled.
 */
@Serializable
enum class MultiViewLayout(val slots: Int) {
    SINGLE(1),
    SPLIT_2(2),
    GRID_4(4),
    ;

    companion object {
        /** Largest layout that fits [maxSlots] decoders. */
        fun forMaxSlots(maxSlots: Int): MultiViewLayout = when {
            maxSlots >= GRID_4.slots -> GRID_4
            maxSlots >= SPLIT_2.slots -> SPLIT_2
            else -> SINGLE
        }
    }
}

@Serializable
data class MultiViewState(
    val layout: MultiViewLayout = MultiViewLayout.SPLIT_2,
    /** Channel (stream) ids by slot; null = empty slot.
     *  Size always equals layout.slots after [normalized]. */
    val slotChannelIds: List<String?> = listOf(null, null),
    val focusedIndex: Int = -1,
    val audioIndex: Int = -1,
) {
    val occupiedCount: Int get() = slotChannelIds.count { it != null }
    val isEmpty: Boolean get() = occupiedCount == 0
    val isFull: Boolean get() = occupiedCount >= layout.slots

    fun indexOf(channelId: String): Int = slotChannelIds.indexOf(channelId)

    /** Audio gain the player applies to [index]: 1f for the one
     *  audible slot, 0f for every other slot (empty or not). */
    fun gainFor(index: Int): Float =
        if (index == audioIndex && slotChannelIds.getOrNull(index) != null) {
            1f
        } else {
            0f
        }

    /** Repair size/focus/audio after deserialization or a layout
     *  change made outside these transitions. */
    fun normalized(): MultiViewState {
        val slots = List(layout.slots) { slotChannelIds.getOrNull(it) }
            .let { sized ->
                // A channel in two slots keeps only its first slot.
                val seen = HashSet<String>()
                sized.map { id ->
                    if (id != null && !seen.add(id)) null else id
                }
            }
        val firstOccupied = slots.indexOfFirst { it != null }
        fun repair(index: Int): Int =
            if (index in slots.indices && slots[index] != null) {
                index
            } else {
                firstOccupied
            }
        return copy(
            slotChannelIds = slots,
            focusedIndex = repair(focusedIndex),
            audioIndex = repair(audioIndex),
        )
    }

    /**
     * Put [channelId] on screen. Already visible -> just focus it
     * (and give it audio when [audioFollowsFocus]). Empty slot ->
     * fill the first empty one. Full -> replace the focused slot,
     * which is the slot the user is looking at. The newly shown
     * channel takes focus; audio moves only when
     * [audioFollowsFocus] or nothing was audible yet.
     */
    fun open(channelId: String, audioFollowsFocus: Boolean = true): MultiViewState {
        require(channelId.isNotBlank()) { "channelId must not be blank" }
        val state = normalized()
        val existing = state.indexOf(channelId)
        if (existing >= 0) return state.focus(existing, audioFollowsFocus)
        val target = state.slotChannelIds.indexOfFirst { it == null }
            .takeIf { it >= 0 }
            ?: state.focusedIndex.takeIf { it >= 0 }
            ?: 0
        val slots = state.slotChannelIds.toMutableList()
        slots[target] = channelId
        return state.copy(
            slotChannelIds = slots,
            focusedIndex = target,
            audioIndex = if (audioFollowsFocus || state.audioIndex < 0) {
                target
            } else {
                state.audioIndex
            },
        ).normalized()
    }

    /** Remove the channel at [index]; focus/audio fall back to
     *  the first remaining occupied slot. */
    fun close(index: Int): MultiViewState {
        val state = normalized()
        if (index !in state.slotChannelIds.indices ||
            state.slotChannelIds[index] == null
        ) {
            return state
        }
        val slots = state.slotChannelIds.toMutableList()
        slots[index] = null
        return state.copy(
            slotChannelIds = slots,
            focusedIndex = if (state.focusedIndex == index) -1
            else state.focusedIndex,
            audioIndex = if (state.audioIndex == index) -1
            else state.audioIndex,
        ).normalized()
    }

    fun closeChannel(channelId: String): MultiViewState {
        val index = normalized().indexOf(channelId)
        return if (index >= 0) close(index) else normalized()
    }

    /** Focus [index] (no-op for an empty/out-of-range slot).
     *  Audio follows focus only when [audioFollowsFocus]. */
    fun focus(index: Int, audioFollowsFocus: Boolean = true): MultiViewState {
        val state = normalized()
        if (index !in state.slotChannelIds.indices ||
            state.slotChannelIds[index] == null
        ) {
            return state
        }
        return state.copy(
            focusedIndex = index,
            audioIndex = if (audioFollowsFocus) index else state.audioIndex,
        )
    }

    /** Move the one audible slot without changing focus. */
    fun setAudio(index: Int): MultiViewState {
        val state = normalized()
        if (index !in state.slotChannelIds.indices ||
            state.slotChannelIds[index] == null
        ) {
            return state
        }
        return state.copy(audioIndex = index)
    }

    /** Swap two slots; focus/audio follow their channels. */
    fun swap(first: Int, second: Int): MultiViewState {
        val state = normalized()
        if (first !in state.slotChannelIds.indices ||
            second !in state.slotChannelIds.indices || first == second
        ) {
            return state
        }
        val slots = state.slotChannelIds.toMutableList()
        val tmp = slots[first]
        slots[first] = slots[second]
        slots[second] = tmp
        fun remap(index: Int): Int = when (index) {
            first -> second
            second -> first
            else -> index
        }
        return state.copy(
            slotChannelIds = slots,
            focusedIndex = remap(state.focusedIndex),
            audioIndex = remap(state.audioIndex),
        ).normalized()
    }

    /**
     * Change layout. Shrinking keeps the focused channel (it is
     * moved into the kept range if needed) and drops the rest
     * from the end; growing pads with empty slots. Focus/audio
     * are repaired by [normalized].
     */
    fun withLayout(newLayout: MultiViewLayout): MultiViewState {
        val state = normalized()
        if (newLayout == state.layout) return state
        var slots = List(newLayout.slots) { state.slotChannelIds.getOrNull(it) }
        val focusedChannel = state.slotChannelIds.getOrNull(state.focusedIndex)
        if (focusedChannel != null && focusedChannel !in slots) {
            // Keep what the user is watching: it takes the last slot.
            slots = slots.dropLast(1) + focusedChannel
        }
        val audioChannel = state.slotChannelIds.getOrNull(state.audioIndex)
        return MultiViewState(
            layout = newLayout,
            slotChannelIds = slots,
            focusedIndex = focusedChannel?.let { slots.indexOf(it) } ?: -1,
            audioIndex = audioChannel?.let { slots.indexOf(it) } ?: -1,
        ).normalized()
    }

    companion object {
        fun empty(layout: MultiViewLayout = MultiViewLayout.SPLIT_2): MultiViewState =
            MultiViewState(
                layout = layout,
                slotChannelIds = List(layout.slots) { null },
            )
    }
}

object MultiViewPolicy {
    /**
     * How many simultaneous live decoders this device should be
     * offered. Conservative on purpose: a second 1080p decode is
     * the usual failure point on low-RAM boxes, and providers
     * also cap concurrent connections (account max_connections),
     * so the smaller of the two budgets wins. [providerMaxConnections]
     * <= 0 means unknown and is treated as 1 (one connection
     * budget, audit slice 4) — never unlimited. Never returns
     * less than 1.
     */
    fun maxSlots(
        totalRamMb: Long,
        providerMaxConnections: Int,
        isTv: Boolean = false,
    ): Int {
        val byRam = when {
            totalRamMb >= 6_000 -> MultiViewLayout.GRID_4.slots
            totalRamMb >= 3_000 -> MultiViewLayout.SPLIT_2.slots
            // TVs report modest RAM but ship hardware decoders
            // built for picture-in-picture; still cap at two.
            isTv && totalRamMb >= 1_500 -> MultiViewLayout.SPLIT_2.slots
            else -> 1
        }
        val byProvider =
            ConnectionBudget.effectiveLimit(providerMaxConnections)
        return minOf(byRam, byProvider).coerceAtLeast(1)
    }
}

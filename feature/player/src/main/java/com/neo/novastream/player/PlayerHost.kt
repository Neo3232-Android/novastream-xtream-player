package com.neo.novastream.player

import com.neo.novastream.data.BufferProfile

/**
 * Construction-time player configuration. Anything in here is
 * baked into the ExoPlayer at build time (LoadControl, data
 * source user-agent/headers, renderers, audio attributes), so
 * a change must rebuild; everything else (media item, speed,
 * track parameters) is reset/applied per title on the reused
 * instance.
 */
data class PlayerHostConfig(
    val bufferProfile: BufferProfile,
    val userAgent: String,
    val httpHeaders: Map<String, String>,
    val backgroundAudio: Boolean,
    val useDelayProcessor: Boolean,
    val useSubtitleDelayRenderer: Boolean,
    /** FFmpeg unsupported-audio fallback (extension mode ON). */
    val useFfmpegFallback: Boolean = true,
    /** VOD range cache in the data-source chain (never live). */
    val usePlaybackCache: Boolean = false,
)

/**
 * Hosts ONE player across zap / episode / title transitions
 * (structural phase: player-host reuse).
 *
 * Before this, Screens keyed PlayerScreen by url+title, so
 * every channel zap and episode change disposed the screen
 * and released the ExoPlayer, then cold-built a new one —
 * renderer/codec/buffer cold-start on every switch, exactly
 * the freeze/stutter Mohammed reported on Versions/episode
 * switching. The host lives OUTSIDE that key: PlayerScreen
 * still recomposes from scratch per title (all per-title
 * state resets exactly as before), but [obtain] returns the
 * same player when the construction config is unchanged.
 *
 * Ownership rules:
 * - [obtain] with a different config releases the old player
 *   first (buffer/UA/headers/background-audio/delay-renderer
 *   changes rebuild, never silently reuse stale construction).
 * - [release] is idempotent and exactly-once; the owner
 *   (Screens) calls it when the player screen leaves for
 *   good (playRequest == null) or the composition dies.
 * - PlayerScreen must NOT release a hosted player on its own
 *   dispose — that dispose is the zap/episode transition.
 *
 * The delay processor/holder live here, not in PlayerScreen:
 * they are captured by the renderers factory at build time,
 * so a reused player must keep the SAME instances while
 * PlayerScreen writes the per-title delay values into them.
 * Generic over the player type so the reuse/release logic is
 * unit-testable without Android/ExoPlayer.
 */
@androidx.media3.common.util.UnstableApi
class PlayerHost<T>(
    private val releasePlayer: (T) -> Unit,
) {
    private var held: T? = null
    private var heldConfig: PlayerHostConfig? = null

    /** Captured by the audio sink when delay is enabled. */
    val audioDelayProcessor = AudioDelayProcessor()

    /** Captured by DelayedTextRenderer when enabled. */
    val subtitleDelayHolder = SubtitleDelayHolder(0L)

    @Synchronized
    fun obtain(
        config: PlayerHostConfig,
        create: () -> T,
    ): T {
        val current = held
        if (current != null && heldConfig == config) {
            return current
        }
        if (current != null) {
            held = null
            heldConfig = null
            runCatching { releasePlayer(current) }
        }
        val created = create()
        held = created
        heldConfig = config
        return created
    }

    /** True when [player] is the currently hosted instance. */
    @Synchronized
    fun isHosted(player: T): Boolean = held === player

    /** Release the hosted player exactly once. Idempotent. */
    @Synchronized
    fun release() {
        val current = held ?: return
        held = null
        heldConfig = null
        runCatching { releasePlayer(current) }
    }
}

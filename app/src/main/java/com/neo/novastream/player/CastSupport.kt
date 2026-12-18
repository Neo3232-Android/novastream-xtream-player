package com.neo.novastream.player

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.mediarouter.app.MediaRouteButton
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.common.images.WebImage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Reflectively instantiated by the Cast framework — must stay public. */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions =
        CastOptions.Builder()
            .setReceiverApplicationId(
                CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
            )
            .build()

    override fun getAdditionalSessionProviders(
        context: Context,
    ): List<SessionProvider>? = null
}

/**
 * Chromecast sender (v1.2.63) using Google's Default Media Receiver.
 * The TV fetches the stream itself: HLS/MP4 work best, raw TS is
 * unreliable, MKV is not supported by the default receiver, and
 * streams needing custom headers/CORS may fail on TV even though
 * they play on the phone. The player UI states this honestly.
 */
/** Survives episode change so "cast next episode" can auto-load. */
var pendingCastNextEpisode: Boolean = false

/** DLNA cast episode change in flight: the next player screen
 *  re-casts the new episode to the same TV instead of letting
 *  the phone autoplay while the TV keeps the old episode. */
var pendingDlnaEpisodeNav: Boolean = false

/**
 * Single cast owner (structural phase): exactly one of phone,
 * DLNA TV or Chromecast owns playback/transport at a time.
 * Starting one cast stops the other (wired at the send sites);
 * main-player transport routes to the owner instead of the
 * stopped local player. Pure decision, unit-tested.
 */
object CastOwnership {
    enum class Owner { PHONE, DLNA, CHROMECAST }

    fun owner(dlnaActive: Boolean, chromecastActive: Boolean): Owner =
        when {
            dlnaActive -> Owner.DLNA
            chromecastActive -> Owner.CHROMECAST
            else -> Owner.PHONE
        }

    /** True when starting [starting] must stop the other cast. */
    fun mustStopOther(
        starting: Owner,
        dlnaActive: Boolean,
        chromecastActive: Boolean,
    ): Boolean = when (starting) {
        Owner.DLNA -> chromecastActive
        Owner.CHROMECAST -> dlnaActive
        Owner.PHONE -> false
    }
}

/**
 * Global cast generation gate (structural phase).
 *
 * [CastOwnership] decides routing from two booleans, but it
 * cannot tell a CURRENT cast from a STALE async completion:
 * a slow DLNA send, Chromecast load callback, service poll
 * or notification Stop belonging to cast A could land after
 * cast B (or phone playback) already took over and stop the
 * relay, clear the UI owner, or resume the phone over B —
 * double playback / dead controls. Every cast claim now
 * takes a monotonically increasing generation token; async
 * completions must check [isCurrent] before mutating shared
 * state, and [release] only frees the gate for its own
 * generation, so a stale stop can never kill a newer cast.
 *
 * The gate also remembers WHICH title the cast owns
 * ([identity]), so opening a different title while a cast is
 * live blocks local autoplay instead of consuming the max-1
 * connection alongside the TV (different-title blocking),
 * while re-opening the same title adopts the cast.
 *
 * Pure/synchronized, unit-tested. Identity is an opaque
 * caller-built key (type/series/item/episode/title) — never
 * a stream URL or credential.
 */
object CastGate {

    data class Token(
        val owner: CastOwnership.Owner,
        val generation: Long,
        val identity: String,
    )

    enum class LocalStart {
        /** No cast owns playback: phone may play. */
        ALLOW,

        /** Same title is casting: adopt, phone stays stopped. */
        ADOPT,

        /** Another title is casting: block local autoplay. */
        BLOCK_DIFFERENT_TITLE,
    }

    private var generation = 0L
    private var current: Token? = null

    /** Claim ownership for [owner]/[identity]; supersedes any
     *  previous claim (its token immediately goes stale). */
    @Synchronized
    fun claim(
        owner: CastOwnership.Owner,
        identity: String,
    ): Token {
        val token = Token(owner, ++generation, identity)
        current = token
        return token
    }

    @Synchronized
    fun currentToken(): Token? = current

    @Synchronized
    fun isCurrent(token: Token?): Boolean =
        token != null && current == token

    /**
     * Free the gate only when [token] still owns it. Returns
     * true when this call actually released ownership; a
     * stale token releases nothing.
     */
    @Synchronized
    fun release(token: Token?): Boolean {
        if (token == null || current != token) return false
        current = null
        generation++
        return true
    }

    /** Decision for starting LOCAL playback of [identity]
     *  while the gate may be held by a cast. [pendingNav] is
     *  an explicit cast episode/channel transition: the new
     *  identity is about to claim the gate, so local stays
     *  stopped (ADOPT) instead of blocking or autoplaying. */
    @Synchronized
    fun localStart(
        identity: String,
        pendingNav: Boolean = false,
    ): LocalStart {
        val held = current ?: return LocalStart.ALLOW
        if (held.owner == CastOwnership.Owner.PHONE) {
            return LocalStart.ALLOW
        }
        return if (pendingNav || held.identity == identity) {
            LocalStart.ADOPT
        } else {
            LocalStart.BLOCK_DIFFERENT_TITLE
        }
    }

    /** Test-only reset so unit tests stay independent. */
    @Synchronized
    internal fun resetForTest() {
        current = null
        generation = 0L
    }
}

object CastSupport {

    /**
     * The ONE executor handed to the Cast framework (context
     * init in MainActivity, MediaRouteButton setup below).
     * Previously every activity creation and every CastButton
     * composition created a fresh single-thread executor that
     * was never shut down, leaking a live thread per instance
     * for the life of the process. Daemon so it can never keep
     * the process alive on its own.
     */
    val executor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "cast-init").apply { isDaemon = true }
        }

    fun contentTypeFor(url: String, ext: String): String {
        val lower = (url + "|" + ext).lowercase()
        return when {
            ".m3u8" in lower -> "application/x-mpegURL"
            ".mpd" in lower -> "application/dash+xml"
            ".mp4" in lower || "mp4" == ext.lowercase() -> "video/mp4"
            ".webm" in lower -> "video/webm"
            ".mkv" in lower || "mkv" == ext.lowercase() -> "video/x-matroska"
            ".ts" in lower || "ts" == ext.lowercase() -> "video/mp2t"
            else -> "video/mp4"
        }
    }

    fun formatWarning(url: String, ext: String): String? {
        val lower = (url + "|" + ext).lowercase()
        return when {
            url.startsWith("file:") || url.startsWith("content:") ->
                "Downloaded files can't be cast — Chromecast can't reach phone storage."
            ".mkv" in lower || ext.equals("mkv", true) ->
                "MKV usually won't play on Chromecast's default receiver. " +
                    "Try an FHD/MP4 or HLS copy if your server has one."
            ".ts" in lower || ext.equals("ts", true) ->
                "Raw TS casting is unreliable. If it fails, switch Live " +
                    "format to HLS in Settings and cast again."
            else -> null
        }
    }

    fun currentSession(context: Context): CastSession? = runCatching {
        CastContext.getSharedInstance()?.sessionManager?.currentCastSession
    }.getOrNull()

    fun load(
        session: CastSession,
        url: String,
        title: String,
        posterUrl: String,
        ext: String,
        isLive: Boolean,
        startMs: Long,
        subtitleUrl: String = "",
        subtitleLanguage: String = "",
        onResult: (Boolean, String) -> Unit,
    ) {
        val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, title)
            if (posterUrl.startsWith("http")) {
                addImage(WebImage(Uri.parse(posterUrl)))
            }
        }
        val mediaInfo = MediaInfo.Builder(url)
            .setContentUrl(url)
            .setContentType(contentTypeFor(url, ext))
            .setStreamType(
                if (isLive) MediaInfo.STREAM_TYPE_LIVE
                else MediaInfo.STREAM_TYPE_BUFFERED
            )
            .setMetadata(metadata)
            .apply {
                // External subtitle track where the receiver supports
                // it (remote SRT/VTT URL only; local files can't cast).
                if (subtitleUrl.startsWith("http")) {
                    val mime = if (subtitleUrl.contains(".vtt", true)) {
                        "text/vtt"
                    } else {
                        "application/x-subrip"
                    }
                    setMediaTracks(
                        listOf(
                            MediaTrack.Builder(1L, MediaTrack.TYPE_TEXT)
                                .setContentId(subtitleUrl)
                                .setContentType(mime)
                                .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                                .setLanguage(
                                    subtitleLanguage.ifBlank { "und" }
                                )
                                .setName("Subtitles")
                                .build()
                        )
                    )
                }
            }
            .build()
        val request = MediaLoadRequestData.Builder()
            .setMediaInfo(mediaInfo)
            .setAutoplay(true)
            .setCurrentTime(if (isLive) 0L else startMs.coerceAtLeast(0L))
            .apply {
                if (subtitleUrl.startsWith("http")) {
                    setActiveTrackIds(longArrayOf(1L))
                }
            }
            .build()
        val client = session.remoteMediaClient
        if (client == null) {
            onResult(false, "No Cast session")
            return
        }
        client.load(request).setResultCallback { result ->
            onResult(
                result.status.isSuccess,
                if (result.status.isSuccess) {
                    "Casting to TV"
                } else {
                    "Cast load failed (${result.status.statusCode}). " +
                        "The TV may not support this format or the server " +
                        "may block TV requests (CORS/headers)."
                },
            )
        }
    }

    fun play(session: CastSession) {
        runCatching { session.remoteMediaClient?.play() }
    }

    fun pause(session: CastSession) {
        runCatching { session.remoteMediaClient?.pause() }
    }

    fun seek(session: CastSession, positionMs: Long) {
        runCatching {
            session.remoteMediaClient?.seek(
                MediaSeekOptions.Builder()
                    .setPosition(positionMs.coerceAtLeast(0L))
                    .setResumeState(MediaSeekOptions.RESUME_STATE_UNCHANGED)
                    .build()
            )
        }
    }

    fun stop(session: CastSession) {
        runCatching { session.remoteMediaClient?.stop() }
    }
    fun deviceName(session: CastSession): String =
        runCatching { session.castDevice?.friendlyName.orEmpty() }
            .getOrDefault("")

    /**
     * Which position Continue Watching must persist. While casting,
     * the phone player is paused at the pre-cast spot; saving its
     * stale position would overwrite the TV's progress. Cast
     * position wins whenever a cast is active and reporting.
     * Pure + unit-tested.
     */
    fun persistPositionMs(
        castActive: Boolean,
        localPositionMs: Long,
        castPositionMs: Long,
    ): Long =
        if (castActive && castPositionMs > 0L) {
            castPositionMs
        } else {
            localPositionMs.coerceAtLeast(0L)
        }

    /** Duration to persist alongside [persistPositionMs]. Pure. */
    fun persistDurationMs(
        castActive: Boolean,
        localDurationMs: Long,
        castDurationMs: Long,
    ): Long =
        if (castActive && castDurationMs > 0L) {
            castDurationMs
        } else {
            localDurationMs.coerceAtLeast(0L)
        }

    /** Title of media already loaded on the receiver, if any. */
    fun mediaTitle(session: CastSession): String = runCatching {
        session.remoteMediaClient?.mediaInfo?.metadata
            ?.getString(MediaMetadata.KEY_TITLE).orEmpty()
    }.getOrDefault("")

    fun positionMs(session: CastSession): Long = runCatching {
        session.remoteMediaClient?.approximateStreamPosition ?: 0L
    }.getOrDefault(0L)

    fun durationMs(session: CastSession): Long = runCatching {
        session.remoteMediaClient?.mediaInfo?.streamDuration ?: 0L
    }.getOrDefault(0L)

    fun isPlaying(session: CastSession): Boolean = runCatching {
        session.remoteMediaClient?.isPlaying == true
    }.getOrDefault(false)

    fun setVolume(session: CastSession, fraction: Double) {
        runCatching { session.setVolume(fraction.coerceIn(0.0, 1.0)) }
    }

    fun volume(session: CastSession): Double = runCatching {
        session.volume
    }.getOrDefault(0.5)

    fun disconnect(context: Context) {
        runCatching {
            CastContext.getSharedInstance()?.sessionManager
                ?.endCurrentSession(true)
        }
    }
}

@Composable
fun CastButton(modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier.size(48.dp),
        factory = { ctx ->
            MediaRouteButton(ctx).apply {
                runCatching {
                    CastButtonFactory.setUpMediaRouteButton(
                        ctx.applicationContext,
                        CastSupport.executor,
                        this,
                    )
                }
            }
        },
    )
}

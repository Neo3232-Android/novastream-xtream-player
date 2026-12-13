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
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.common.images.WebImage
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
object CastSupport {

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
            .build()
        val request = MediaLoadRequestData.Builder()
            .setMediaInfo(mediaInfo)
            .setAutoplay(true)
            .setCurrentTime(if (isLive) 0L else startMs.coerceAtLeast(0L))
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
                        Executors.newSingleThreadExecutor(),
                        this,
                    )
                }
            }
        },
    )
}

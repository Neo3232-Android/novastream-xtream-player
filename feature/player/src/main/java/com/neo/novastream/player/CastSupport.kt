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
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.common.images.WebImage
import com.neo.novastream.data.CredentialUrls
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
 * HLS/MP4 work best, raw TS is unreliable, and MKV is not
 * supported by the default receiver. Audit C: the stream is
 * served through the phone relay ([DlnaRelay] token URL,
 * LAN-only) so the credential-bearing Xtream URL never reaches
 * the TV; a direct credential send needs explicit warned
 * consent ([CastCredentialGuard]). Relay HLS still depends on
 * the receiver fetching LAN playlists/segments, so a load
 * failure falls back to that consent gate, never silently.
 */
/**
 * Pending cast episode navigation. Deferred process-death
 * item, safe part: flags expire after 10 minutes so a stale
 * flag can never hijack a much later episode change (the old
 * plain booleans lived for the whole process). Full
 * persistence across process death needs the nav identity
 * plumbed through the player; documented as deferred.
 */
private class ExpiringFlag {
    @Volatile private var setAtMs = 0L
    @Volatile private var value = false

    fun get(): Boolean =
        value && System.currentTimeMillis() - setAtMs < 600_000L

    fun set(next: Boolean) {
        value = next
        setAtMs = if (next) System.currentTimeMillis() else 0L
    }
}

private val pendingCastFlag = ExpiringFlag()
private val pendingDlnaFlag = ExpiringFlag()

/** Survives episode change so "cast next episode" can auto-load. */
var pendingCastNextEpisode: Boolean
    get() = pendingCastFlag.get()
    set(value) = pendingCastFlag.set(value)

/** DLNA cast episode change in flight: the next player screen
 *  re-casts the new episode to the same TV instead of letting
 *  the phone autoplay while the TV keeps the old episode. */
var pendingDlnaEpisodeNav: Boolean
    get() = pendingDlnaFlag.get()
    set(value) = pendingDlnaFlag.set(value)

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
    fun resetForTest() {
        current = null
        generation = 0L
    }
}

/**
 * Chromecast credential gate (audit C).
 *
 * An Xtream stream URL carries the account login in the path
 * (/movie/USER/PASS/id.mkv) or query. Handing that URL to a
 * Chromecast receiver gives the login to the TV (and anything
 * that can read the receiver's media session), so it must never
 * be sent silently. The phone relay ([DlnaRelay]) already
 * serves the stream on the LAN behind a random token path with
 * a LAN-only allowlist, keeping the credential URL on the
 * phone — Chromecast now routes through it exactly like DLNA.
 * Only when no relay is available (no LAN address) or the
 * receiver cannot fetch the relay may the direct URL go out,
 * and then only after the user explicitly taps "Send anyway"
 * having been told the login is in the URL.
 *
 * Pure + unit-tested; parsing is manual so it runs on the JVM.
 */
object CastCredentialGuard {

    private const val PERCENT_ESCAPE_LENGTH = 3

    /** DlnaRelay token: 12 SecureRandom bytes as lowercase hex. */
    private const val RELAY_TOKEN_LENGTH = 24

    /** Segment-registry ID: 16 SecureRandom bytes as hex. */
    private const val RELAY_SEGMENT_ID_LENGTH = 32


    enum class Route {
        /** Serve through the phone relay token URL. */
        RELAY,

        /** No credentials in the URL: direct send is safe. */
        DIRECT,

        /** Credential URL and no relay: warn, need consent. */
        NEEDS_CONSENT,

        /** Receiver can never fetch this (phone storage). */
        UNSUPPORTED,
    }

    private val sensitiveKeys = setOf(
        "username", "user", "password", "pass", "pwd", "token",
        "access_token", "auth", "api_key", "apikey", "session",
        "signature", "sig", "key", "secret", "credential",
        "credentials", "login", "account", "uid", "hash",
    )

    private val xtreamTypes = setOf(
        "live", "movie", "series", "timeshift",
    )

    /** Percent-decode one component; malformed escapes stay
     *  literal (and then fail closed via the shape checks). */
    private fun percentDecode(raw: String): String {
        if ('%' !in raw) return raw
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '%' && i + 2 < raw.length) {
                val hex = raw.substring(i + 1, i + 3)
                val value = hex.toIntOrNull(16)
                if (value != null) {
                    out.append(value.toChar())
                    i += PERCENT_ESCAPE_LENGTH
                    continue
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    /**
     * True when [url] embeds a login/secret — FAIL-CLOSED
     * (audit slice 6): anything we cannot positively clear is
     * treated as credential-bearing and routed through the
     * relay or explicit consent. Detected: URL userinfo, a
     * sensitive query/fragment/path parameter (percent-decoded,
     * so %75sername= counts), the Xtream
     * /live|movie|series/USER/PASS/… shape anywhere in the
     * path (prefix segments and %2F separators included), a
     * sensitive path segment followed by a value
     * (/token/…), non-http(s) schemes, and malformed URLs.
     * The relay's own /s/TOKEN/video.ext and
     * /s/TOKEN/seg/ID URLs are deliberately NOT flagged: they
     * are short-lived LAN-only tokens, not the account login,
     * and flagging them would block the safe route. The
     * exemption is narrow (audit #20): private-LAN IPv4 host,
     * http, the exact 24-hex relay token shape, a known relay
     * tail (video.ext / subtitle.srt|vtt / seg/ID /
     * clipN/video.ext) and no query/fragment. Any other /s/…
     * URL — e.g. a provider's /s/USER/PASS/file on a public
     * host — fails closed as credential-bearing.
     */
    /**
     * True only for a URL DlnaRelay itself could have minted:
     * http on a private-LAN IPv4 literal (the address the
     * relay advertises; never loopback, never a hostname),
     * /s/<24 lowercase hex token>/ plus a known tail, and no
     * query or fragment (relay URLs never carry either).
     */
    private fun isRelayTokenUrl(
        scheme: String,
        authority: String,
        segments: List<String>,
        pathAndQuery: String,
    ): Boolean {
        if (scheme != "http") return false
        if ('?' in pathAndQuery || '#' in pathAndQuery) {
            return false
        }
        val host = authority.substringBefore(':')
        val octets = host.split('.')
            .map { it.toIntOrNull() ?: return false }
        if (octets.size != 4 || octets.any { it !in 0..255 }) {
            return false
        }
        val privateLan = octets[0] == 10 ||
            (octets[0] == 172 && octets[1] in 16..31) ||
            (octets[0] == 192 && octets[1] == 168) ||
            (octets[0] == 169 && octets[1] == 254)
        if (!privateLan) return false
        if (segments.size < 3) return false
        val token = segments[1]
        if (token.length != RELAY_TOKEN_LENGTH ||
            !token.all { it in '0'..'9' || it in 'a'..'f' }
        ) {
            return false
        }
        val tail = segments.drop(2)
        return when {
            tail.size == 1 ->
                (tail[0].startsWith("video.") &&
                    tail[0].length > "video.".length) ||
                    tail[0] == "subtitle.srt" ||
                    tail[0] == "subtitle.vtt"
            tail.size == 2 && tail[0] == "seg" ->
                tail[1].length == RELAY_SEGMENT_ID_LENGTH &&
                    tail[1].all {
                        it in '0'..'9' || it in 'a'..'f'
                    }
            tail.size == 2 &&
                tail[0].startsWith("clip") &&
                tail[0].drop(4).isNotEmpty() &&
                tail[0].drop(4).all { it.isDigit() } ->
                tail[1].startsWith("video.") &&
                    tail[1].length > "video.".length
            else -> false
        }
    }

    // Fail-closed checklist; every branch is a distinct
    // credential shape that must stay explicit.
    @Suppress("CyclomaticComplexMethod", "ReturnCount")
    fun isCredentialBearing(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return true
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd < 0) return true
        val scheme = trimmed.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return true
        val rest = trimmed.substring(schemeEnd + 3)
        val authority = rest.substringBefore('/')
            .substringBefore('?').substringBefore('#')
        if (authority.isBlank()) return true
        if ('@' in authority) return true
        val pathAndQuery = rest.substring(authority.length)
        val rawPath = pathAndQuery.substringBefore('?')
            .substringBefore('#')
        // Decode %2F etc. before segmenting so encoded
        // separators cannot hide the Xtream shape.
        val path = percentDecode(rawPath)
        val segments = path.split('/').filter { it.isNotEmpty() }
        // Relay token URLs are the safe route — but ONLY the
        // exact shape DlnaRelay mints (audit #20). Any other
        // /s/… path could be a provider credential shape
        // (/s/USER/PASS/file), so it fails closed here instead
        // of falling through the shape checks below, which
        // would not recognise it.
        if (segments.isNotEmpty() && segments[0] == "s") {
            return !isRelayTokenUrl(
                scheme, authority, segments, pathAndQuery,
            )
        }
        // Batch2 cast safety: bare Xtream /USER/PASS/id.ts
        // (no type segment) is credential-bearing too — the
        // shared detector in CredentialUrls is the one place
        // that shape is defined, so this guard cannot drift
        // from the sync/backup guards again.
        if (CredentialUrls.hasCredentials(trimmed)) return true
        // Bare art form /USER/PASS/123.jpg as a poster/subtitle
        // aux URL: same login, image extension. Cast-context
        // fail-closed (dropping a poster beats leaking it).
        if (segments.size == 3) {
            val stem = segments[2]
                .substringBeforeLast('.', segments[2])
            if (stem.isNotEmpty() && stem.all { it.isDigit() }) {
                return true
            }
        }
        // Xtream shape anywhere: type/USER/PASS/file.
        for (i in segments.indices) {
            if (segments[i].lowercase() in xtreamTypes &&
                segments.size - i >= 4
            ) {
                return true
            }
            // /token/<value>, /password/<value>, …
            if (segments[i].lowercase() in sensitiveKeys &&
                i + 1 < segments.size
            ) {
                return true
            }
        }
        // Query + fragment parameters, percent-decoded keys.
        val params = listOf(
            pathAndQuery.substringAfter('?', "")
                .substringBefore('#'),
            pathAndQuery.substringAfter('#', ""),
            // ;key=value path parameters.
            path.substringAfter(';', ""),
        )
        for (paramString in params) {
            if (paramString.isEmpty()) continue
            for (pair in paramString.split('&', ';')) {
                val key = percentDecode(
                    pair.substringBefore('='),
                ).trim().lowercase()
                if (key in sensitiveKeys) return true
            }
        }
        val lower = percentDecode(trimmed).lowercase()
        return "username=" in lower || "password=" in lower ||
            "token=" in lower
    }

    /**
     * Decide how a cast load may proceed. [relayUrl] is the
     * phone-relay LAN URL when the relay started, else blank.
     * [directConsent] is true only after the user was warned
     * and explicitly chose to send the credential URL direct.
     */
    fun route(
        url: String,
        relayUrl: String,
        directConsent: Boolean,
    ): Route = when {
        url.startsWith("file:") || url.startsWith("content:") ->
            Route.UNSUPPORTED
        relayUrl.startsWith("http") && !directConsent ->
            Route.RELAY
        isCredentialBearing(url) && !directConsent ->
            Route.NEEDS_CONSENT
        else -> Route.DIRECT
    }

    /**
     * Poster/subtitle URL safe to hand the receiver, or "" to
     * omit it: non-http and credential-bearing aux URLs are
     * dropped rather than leaked alongside the stream.
     */
    fun safeAuxUrl(url: String): String =
        if (url.startsWith("http") && !isCredentialBearing(url)) {
            url
        } else {
            ""
        }

    /** Warning shown before a direct credential send. */
    const val DIRECT_WARNING: String =
        "Couldn't play through your phone, and this stream's " +
            "address contains your server login. Sending it " +
            "directly gives that login to the TV. Tap " +
            "\"Send anyway\" only if you trust this TV."

    /** Info shown when the relay route protects the login. */
    const val RELAY_NOTE: String =
        "Plays through your phone so your server login never " +
            "reaches the TV. Keep Streamora open while casting."
}

/**
 * Cast start / failure decisions (batch2 cast safety). Pure,
 * unit-tested.
 *
 * Start position: the old code took maxOf(player position,
 * UI position) — the FURTHEST spot ever shown. After seeking
 * back on the phone, casting jumped forward to the stale
 * furthest position instead of the spot on screen. The
 * player's actual position is the truth whenever the player
 * is ready/buffering (seek-back included, even 0); the UI
 * position and saved resume point are only fallbacks for
 * casting before the player is ready. When the same title
 * is already casting to the TV, the TV's live position
 * outranks the stopped phone player.
 *
 * Failure: the old code called play() unconditionally, so a
 * title the user had paused started playing on the phone
 * when the cast failed. Resume only if it was playing.
 */
object CastStartDecision {

    fun startPositionMs(
        tvPositionMs: Long?,
        playerReady: Boolean,
        playerPositionMs: Long,
        uiPositionMs: Long,
        resumePositionMs: Long,
    ): Long = when {
        tvPositionMs != null && tvPositionMs > 0L ->
            tvPositionMs
        playerReady -> playerPositionMs.coerceAtLeast(0L)
        uiPositionMs > 0L -> uiPositionMs
        else -> resumePositionMs.coerceAtLeast(0L)
    }

    fun resumePhoneOnFailure(wasPlaying: Boolean): Boolean =
        wasPlaying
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

    /** Exact extension (param first, else URL path) — never a
     *  substring guess; unknown stays generic (audit2 #26). */
    fun exactExt(url: String, ext: String): String {
        val fromParam = ext.lowercase().trim().trimStart('.')
        if (fromParam.isNotBlank() &&
            fromParam.all { it.isLetterOrDigit() }
        ) {
            return fromParam
        }
        val path = url.substringBefore('?').substringBefore('#')
        return path.substringAfterLast('.', "")
            .lowercase().filter { it.isLetterOrDigit() }
    }

    fun contentTypeFor(url: String, ext: String): String =
        when (exactExt(url, ext)) {
            "m3u8" -> "application/x-mpegURL"
            "mpd" -> "application/dash+xml"
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "ts" -> "video/mp2t"
            "mov" -> "video/quicktime"
            "avi" -> "video/x-msvideo"
            else -> "video/*"
        }

    fun formatWarning(url: String, ext: String): String? {
        return when {
            url.startsWith("file:") || url.startsWith("content:") ->
                "Downloaded files can't be cast — Chromecast can't reach phone storage."
            exactExt(url, ext) == "mkv" ->
                "MKV usually won't play on Chromecast's default receiver. " +
                    "Try an FHD/MP4 or HLS copy if your server has one."
            exactExt(url, ext) == "ts" ->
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
        // Audit C: only an explicit, warned user choice may
        // send a credential-bearing URL to the receiver. Every
        // other path must pass the relay token URL instead.
        allowCredentialDirect: Boolean = false,
        onResult: (Boolean, String) -> Unit,
    ) {
        if (!allowCredentialDirect &&
            CastCredentialGuard.isCredentialBearing(url)
        ) {
            onResult(false, CastCredentialGuard.DIRECT_WARNING)
            return
        }
        // Aux URLs get the same protection: a credential
        // poster/subtitle is omitted, never leaked.
        val safePosterUrl = CastCredentialGuard.safeAuxUrl(posterUrl)
        val safeSubtitleUrl =
            CastCredentialGuard.safeAuxUrl(subtitleUrl)
        val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, title)
            if (safePosterUrl.startsWith("http")) {
                addImage(WebImage(Uri.parse(safePosterUrl)))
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
                if (safeSubtitleUrl.startsWith("http")) {
                    val mime = if (safeSubtitleUrl.contains(".vtt", true)) {
                        "text/vtt"
                    } else {
                        "application/x-subrip"
                    }
                    setMediaTracks(
                        listOf(
                            MediaTrack.Builder(1L, MediaTrack.TYPE_TEXT)
                                .setContentId(safeSubtitleUrl)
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
                if (safeSubtitleUrl.startsWith("http")) {
                    setActiveTrackIds(longArrayOf(1L))
                }
            }
            .build()
        val client = session.remoteMediaClient
        if (client == null) {
            onResult(false, "No Cast session")
            return
        }
        // Audit2 #26: load success is not playback. Report
        // success only when the receiver actually plays or
        // buffers; idle-error or a 15s no-start is a failure.
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val handler = android.os.Handler(
            android.os.Looper.getMainLooper(),
        )
        lateinit var callback: RemoteMediaClient.Callback
        fun finish(ok: Boolean, message: String) {
            if (!done.compareAndSet(false, true)) return
            handler.removeCallbacksAndMessages(null)
            runCatching { client.unregisterCallback(callback) }
            onResult(ok, message)
        }
        callback = object : RemoteMediaClient.Callback() {
            override fun onStatusUpdated() {
                val status = client.mediaStatus ?: return
                when {
                    status.playerState ==
                        MediaStatus.PLAYER_STATE_PLAYING ||
                        status.playerState ==
                        MediaStatus.PLAYER_STATE_BUFFERING ->
                        finish(true, "Casting to TV")
                    status.playerState ==
                        MediaStatus.PLAYER_STATE_IDLE &&
                        status.idleReason ==
                        MediaStatus.IDLE_REASON_ERROR ->
                        finish(
                            false,
                            "TV couldn't play this format. " +
                                "Try an MP4 or HLS copy.",
                        )
                }
            }
        }
        runCatching { client.registerCallback(callback) }
        handler.postDelayed(
            {
                finish(
                    false,
                    "TV didn't start playback. " +
                        "Try an MP4 or HLS copy.",
                )
            },
            15_000L,
        )
        client.load(request).setResultCallback { result ->
            if (!result.status.isSuccess) {
                finish(
                    false,
                    "Cast load failed (${result.status.statusCode}). " +
                        "The TV may not support this format or the server " +
                        "may block TV requests (CORS/headers).",
                )
            } else {
                // Confirm from current status too (callback may
                // have fired before registration settled).
                callback.onStatusUpdated()
            }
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

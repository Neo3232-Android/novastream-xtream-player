@file:OptIn(androidx.media3.common.util.UnstableApi::class)
@file:Suppress("UnsafeOptInUsageError")

package com.neo.novastream.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.neo.novastream.ui.L10n
import com.neo.novastream.ui.R

/**
 * Background audio (Batch B, opt-in, default off).
 *
 * When the setting is on, PlayerScreen attaches its existing
 * ExoPlayer here and this MediaSessionService hosts a Media3
 * [MediaSession] around it: Android then provides the media
 * notification, lock-screen controls and Bluetooth/headset
 * transport controls, and the foreground service keeps the
 * process (and the account's single stream) alive while the app
 * is minimized or the screen is locked.
 *
 * Deliberately NOT a player-ownership refactor: the player is
 * still created/released by PlayerScreen exactly as before, so
 * the default (opt-out) path never touches this service, and
 * exiting the player still stops playback. Audio focus +
 * becoming-noisy handling are enabled on the player builder only
 * in opt-in mode (see PlayerScreen).
 *
 * Next/previous from Bluetooth/lock screen map to channel zap
 * (live) or episode navigation (series) through callbacks the
 * player screen registers; a [ForwardingPlayer] advertises those
 * commands, which a single-item ExoPlayer otherwise would not.
 */
object BackgroundAudio {

    @Volatile
    var player: ExoPlayer? = null
        private set

    @Volatile
    var onNext: (() -> Unit)? = null
        private set

    @Volatile
    var onPrevious: (() -> Unit)? = null
        private set

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingStop: Runnable? = null

    // Attach generation: with player-host reuse the SAME
    // player is attached by the new title's screen and
    // detached by the old screen's dispose, in either order.
    // Identity alone cannot tell those apart, so detach only
    // applies to its own attach generation.
    private var attachGeneration = 0L

    /**
     * Attach [player] (idempotent; a rebuilt player replaces the
     * session's player in place) and start the service. Must be
     * called while the app is in the foreground — PlayerScreen
     * composition guarantees that.
     */
    /** Returns the attach generation for [detach]. */
    fun attach(
        context: Context,
        player: ExoPlayer,
        onNext: (() -> Unit)?,
        onPrevious: (() -> Unit)?,
    ): Long {
        pendingStop?.let { mainHandler.removeCallbacks(it) }
        pendingStop = null
        this.player = player
        this.onNext = onNext
        this.onPrevious = onPrevious
        val generation = ++attachGeneration
        val intent = Intent(context, BackgroundAudioService::class.java)
            .setAction(BackgroundAudioService.ACTION_ATTACH)
        runCatching {
            ContextCompat.startForegroundService(context, intent)
        }
        return generation
    }

    /**
     * Detach [player] if it is still the attached one. The stop
     * is delayed briefly so an episode/channel transition (old
     * player disposed, new one attached a frame later) does not
     * flicker the notification or drop the foreground service.
     */
    fun detach(
        context: Context,
        player: ExoPlayer,
        generation: Long = attachGeneration,
    ) {
        if (this.player !== player) return
        // Stale detach from the previous title's screen after
        // the reused player was re-attached: ignore.
        if (generation != attachGeneration) return
        this.player = null
        onNext = null
        onPrevious = null
        val appContext = context.applicationContext
        val stop = Runnable {
            if (this.player == null) {
                runCatching {
                    appContext.stopService(
                        Intent(appContext, BackgroundAudioService::class.java),
                    )
                }
            }
        }
        pendingStop = stop
        mainHandler.postDelayed(stop, 1_500L)
    }

    /** Refresh next/previous targets without restarting anything. */
    fun updateCallbacks(
        player: ExoPlayer,
        onNext: (() -> Unit)?,
        onPrevious: (() -> Unit)?,
    ) {
        if (this.player !== player) return
        this.onNext = onNext
        this.onPrevious = onPrevious
    }
}

/** Forwarding player advertising next/previous transport commands. */
@androidx.media3.common.util.UnstableApi
private class BackgroundAudioPlayer(
    player: Player,
) : ForwardingPlayer(player) {

    override fun getAvailableCommands(): Player.Commands {
        val builder = super.getAvailableCommands().buildUpon()
        if (BackgroundAudio.onNext != null) {
            builder.add(Player.COMMAND_SEEK_TO_NEXT)
            builder.add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        }
        if (BackgroundAudio.onPrevious != null) {
            builder.add(Player.COMMAND_SEEK_TO_PREVIOUS)
            builder.add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        }
        return builder.build()
    }

    override fun seekToNext() {
        BackgroundAudio.onNext?.invoke() ?: super.seekToNext()
    }

    override fun seekToNextMediaItem() {
        BackgroundAudio.onNext?.invoke() ?: super.seekToNextMediaItem()
    }

    override fun seekToPrevious() {
        BackgroundAudio.onPrevious?.invoke() ?: super.seekToPrevious()
    }

    override fun seekToPreviousMediaItem() {
        BackgroundAudio.onPrevious?.invoke()
            ?: super.seekToPreviousMediaItem()
    }
}

@androidx.media3.common.util.UnstableApi
class BackgroundAudioService : MediaSessionService() {

    private var session: MediaSession? = null
    private var sessionPlayer: ExoPlayer? = null

    override fun onCreate() {
        super.onCreate()
        // Media3's provider builds the notification + lock-screen
        // card from the session metadata/state and foregrounds
        // the service while playing.
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider(this).apply {
                setSmallIcon(R.drawable.ic_launcher_monochrome)
            },
        )
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        super.onStartCommand(intent, flags, startId)
        // Foreground FIRST: if detach raced us and player is
        // already null, stopSelf without startForeground throws
        // ForegroundServiceDidNotStartInTimeException (API 31+).
        runCatching { startForegroundPlaceholder() }
        val player = BackgroundAudio.player
        if (player == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        ensureSession(player)
        return START_NOT_STICKY
    }

    private fun startForegroundPlaceholder() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, L10n.t("Background audio"),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = L10n.t(
                        "Playback controls while Streamora is minimized",
                    )
                    setShowBadge(false)
                },
            )
        }
        // MainActivity by class name: :feature:player must not
        // depend on :app.
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent().setClassName(packageName, "com.neo.novastream.MainActivity").apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Streamora")
            .setContentText(L10n.t("Background audio"))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureSession(player: ExoPlayer) {
        val existing = session
        if (existing != null) {
            if (sessionPlayer !== player) {
                // Player rebuilt (buffer/UA/background toggle):
                // same session + notification, new player.
                runCatching {
                    existing.setPlayer(BackgroundAudioPlayer(player))
                }
                sessionPlayer = player
            }
            return
        }
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent().setClassName(packageName, "com.neo.novastream.MainActivity").apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val created = MediaSession.Builder(
            this, BackgroundAudioPlayer(player),
        )
            .setSessionActivity(openApp)
            .build()
        session = created
        sessionPlayer = player
        addSession(created)
    }

    override fun onGetSession(
        controllerInfo: MediaSession.ControllerInfo,
    ): MediaSession? =
        // Restrict controllers: own app + system UI/Bluetooth only.
        // Any installed app must not drive background playback.
        if (isAllowedController(controllerInfo.packageName, packageName)) {
            session
        } else {
            null
        }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep playing when the task is swiped away while audio
        // is actually playing; otherwise do not linger.
        val playing = runCatching {
            BackgroundAudio.player?.isPlaying == true
        }.getOrDefault(false)
        if (!playing) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        session?.let { mediaSession ->
            runCatching { removeSession(mediaSession) }
            runCatching { mediaSession.release() }
        }
        session = null
        sessionPlayer = null
        super.onDestroy()
    }

    companion object {
        fun isAllowedController(
            controllerPackage: String,
            ownPackage: String,
        ): Boolean = controllerPackage == ownPackage ||
            controllerPackage in setOf(
                "com.android.systemui",
                "android",
                "com.android.bluetooth",
                "com.google.android.bluetooth",
            )

        const val ACTION_ATTACH =
            "com.neo.novastream.action.BACKGROUND_AUDIO_ATTACH"
        private const val CHANNEL_ID = "background_audio"
        // Media3 DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID.
        private const val NOTIFICATION_ID = 1001
    }
}

package com.neo.novastream.player

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neo.novastream.R
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.MediumLater
import com.neo.novastream.data.WatchTogetherSession
import kotlinx.coroutines.launch
import com.neo.novastream.ui.NovaColors
import kotlinx.coroutines.delay

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerMoreSheet(refs: PlayerRefs) {
    if (refs.showMoreDialog) {
        // Tidy grouped More sheet (v1.2.94): icon rows in
        // labelled glass groups, values on the right — was a
        // flat busy list of text buttons.
        PlayerSheet(
            onDismissRequest = { refs.showMoreDialog = false },
            title = {
                Column {
                    Text(
                        stringResource(R.string.player_more_options),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        refs.request.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (refs.request.type == ContentType.LIVE) {
                        MoreGroup("Live TV") {
                            if (refs.liveChannels.isNotEmpty()) {
                                MoreRow(
                                    Icons.Filled.List,
                                    "Channel list",
                                    "Logos · now/next · search",
                                ) {
                                    refs.showMoreDialog = false
                                    refs.showChannelDrawer = true
                                }
                            }
                            refs.currentLiveItem?.let { channel ->
                                if (channel.archiveDurationDays > 0) {
                                    MoreRow(
                                        Icons.Filled.History,
                                        "Catch-up",
                                        "${channel.archiveDurationDays} days archive",
                                    ) {
                                        refs.showMoreDialog = false
                                        refs.catchupChannel = channel
                                    }
                                    MoreRow(
                                        Icons.Filled.Replay,
                                        "Start Over",
                                        "Watch from the beginning",
                                    ) {
                                        refs.showMoreDialog = false
                                        if (!refs.onStartOver(
                                                channel, refs.epgPrograms,
                                            )
                                        ) {
                                            refs.gestureHint =
                                                "Start Over isn't available on this channel"
                                        }
                                    }
                                }
                            }
                            if (refs.request.isCatchup) {
                                MoreRow(
                                    Icons.Filled.LiveTv, "Go Live",
                                    "Back to the live edge",
                                ) {
                                    refs.showMoreDialog = false
                                    if (!refs.onGoLive()) {
                                        refs.gestureHint =
                                            "Couldn't go live — channel not in the catalog"
                                    }
                                }
                            }
                        }
                    }
                    MoreGroup("TV & sharing") {
                        MoreRow(
                            Icons.Filled.Cast, "Cast to TV",
                            "Samsung DLNA · Chromecast",
                        ) {
                            refs.showMoreDialog = false
                            refs.showCastDialog = true
                        }
                        MoreRow(
                            Icons.Filled.Groups, "Watch Together",
                            if (WatchTogetherSession.active) {
                                "Room ${refs.wtSession.code}"
                            } else "Watch with friends",
                        ) {
                            refs.showMoreDialog = false
                            refs.showWatchTogether = true
                        }
                        MoreRow(
                            Icons.Filled.OpenInNew, "External player",
                            "Open in another app",
                        ) {
                            refs.showMoreDialog = false
                            // Max-1: release the single
                            // connection before the other app
                            // opens the stream, or both fail.
                            if (refs.stopLocalForHandoff("the external player")) {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(
                                        Uri.parse(refs.activePlaybackUrl), "video/*",
                                    )
                                    addFlags(
                                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    )
                                }
                                runCatching {
                                    refs.context.startActivity(intent)
                                }.onFailure {
                                    // No external player: resume
                                    // here instead of a dead stop.
                                    refs.loadPlaybackUrl(
                                        refs.activePlaybackUrl, refs.handoffResumeMs,
                                    )
                                    refs.gestureHint =
                                        "No external player found — " +
                                            "resumed here"
                                }
                            }
                        }
                    }
                    if (!refs.isLive) {
                        MoreGroup("Subtitles") {
                            MoreRow(
                                Icons.Filled.Search,
                                "Search subtitles online", "Arabic & more",
                            ) {
                                refs.showMoreDialog = false
                                refs.showSubtitleSearch = true
                            }
                            MoreRow(
                                Icons.Filled.ClosedCaption,
                                "Load subtitle file", ".srt · .vtt · .ass",
                            ) {
                                refs.showMoreDialog = false
                                runCatching {
                                    refs.subtitleLauncher.launch(arrayOf("*/*"))
                                }
                            }
                        }
                    }
                    MoreGroup("Playback") {
                        MoreRow(
                            Icons.Filled.Info, "Quality",
                            refs.player.videoFormat?.let { vf ->
                                MediumLater.qualityLabel(
                                    vf.width, vf.height, vf.bitrate,
                                    vf.frameRate,
                                )
                            } ?: "Auto",
                        ) {
                            refs.showMoreDialog = false
                            refs.showQualityDialog = true
                        }
                        MoreRow(
                            Icons.Filled.Bedtime, "Sleep timer",
                            if (refs.sleepAtEpisodeEnd) {
                                "End of episode"
                            } else if (refs.sleepEndsAt > 0) {
                                val mins = ((refs.sleepEndsAt -
                                    System.currentTimeMillis()) / 60_000)
                                    .coerceAtLeast(0)
                                "${mins}m left"
                            } else "Off",
                        ) {
                            refs.showMoreDialog = false
                            refs.showSleepDialog = true
                        }
                        MoreRow(
                            Icons.Filled.GraphicEq, "Equalizer", refs.eqPreset,
                        ) {
                            refs.showMoreDialog = false
                            refs.showEqDialog = true
                        }
                        MoreRow(
                            Icons.Filled.Audiotrack, "Audio delay",
                            AudioDelayProcessor.label(refs.audioDelayMs),
                        ) {
                            refs.showMoreDialog = false
                            refs.showAudioDelayDialog = true
                        }
                        MoreRow(
                            Icons.Filled.PhotoCamera, "Screenshot",
                            "Save to gallery",
                        ) {
                            refs.showMoreDialog = false
                            refs.showControls = false
                            refs.takeScreenshot()
                        }
                        MoreRow(
                            Icons.Filled.Info, "Stats overlay",
                            if (refs.statsOn) "On" else "Off",
                        ) {
                            refs.statsOn = !refs.statsOn
                            refs.showMoreDialog = false
                        }
                        MoreRow(
                            Icons.Filled.Headphones,
                            "Background audio",
                            if (refs.settings.backgroundAudio) {
                                "On · lock-screen controls"
                            } else {
                                "Off"
                            },
                        ) {
                            refs.onToggleBackgroundAudio(
                                !refs.settings.backgroundAudio
                            )
                            refs.gestureHint = if (
                                !refs.settings.backgroundAudio
                            ) {
                                "Background audio on — minimize or lock and keep listening"
                            } else {
                                "Background audio off"
                            }
                        }
                        if (!refs.isLive) {
                            MoreRow(
                                Icons.Filled.Subtitles,
                                "Arabic subtitles on Samsung TV",
                                if (refs.settings.dlnaArabicSubtitles) {
                                    "On · sent when casting"
                                } else {
                                    "Off"
                                },
                            ) {
                                refs.onToggleDlnaArabicSubtitles(
                                    !refs.settings.dlnaArabicSubtitles
                                )
                                refs.gestureHint = if (
                                    !refs.settings.dlnaArabicSubtitles
                                ) {
                                    "Arabic TV subtitles on — cast a movie or episode"
                                } else {
                                    "Arabic TV subtitles off"
                                }
                            }
                        }
                    }
                    MoreGroup("Title") {
                        MoreRow(
                            Icons.Filled.Info, "Stream info",
                            "Format · tracks · bitrate",
                        ) {
                            refs.showMoreDialog = false
                            refs.showInfoDialog = true
                        }
                        if (!refs.isLive) {
                            MoreRow(
                                Icons.Filled.Download, "Download",
                                "Watch offline",
                            ) {
                                refs.showMoreDialog = false
                                // Max-1: downloading while
                                // streaming burns two connections
                                // and kills both. Stop local
                                // first (Play resumes here).
                                if (!refs.stopLocalForHandoff("the download")) {
                                    return@MoreRow
                                }
                                refs.onDownload(
                                    refs.request.copy(
                                        url = refs.activePlaybackUrl,
                                        fallbackUrl =
                                            PlaybackRecovery.backupTarget(
                                                refs.activePlaybackUrl,
                                                refs.request.url,
                                                refs.request.fallbackUrl,
                                            ) ?: "",
                                    )
                                )
                            }
                        }
                        if (refs.request.liveSiblings.size > 1) {
                            MoreRow(
                                Icons.Filled.Dialpad,
                                "Go to channel number", "",
                            ) {
                                refs.showMoreDialog = false
                                refs.showKeypad = true
                            }
                            MoreRow(
                                Icons.Filled.History, "Last channel", "",
                            ) {
                                refs.showMoreDialog = false
                                refs.markPendingCastNav()
                                refs.onLastChannel()
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { refs.showMoreDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }
}

package com.neo.novastream.player

import com.neo.novastream.ui.L10n

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neo.novastream.ui.R
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.ContentType
import kotlinx.coroutines.launch
import com.neo.novastream.ui.GlassCard
import com.neo.novastream.ui.NovaColors

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayerCastDialog(refs: PlayerRefs) {
    if (refs.showCastDialog) {
        // Simple cast sheet (v1.2.96): when connected, ONLY the
        // TV + controls; device search and Chromecast appear only
        // before connecting. Diagnostics collapsed behind Details.
        // The v1.2.95 sheet showed everything at once — busy.
        var rememberedTv by remember(refs.showCastDialog) {
            mutableStateOf(RememberedTvStore.load(refs.context))
        }
        var showManualTv by remember(refs.showCastDialog) {
            mutableStateOf(false)
        }
        var manualAddress by remember(refs.showCastDialog) {
            mutableStateOf("")
        }
        var manualError by remember(refs.showCastDialog) {
            mutableStateOf("")
        }
        var manualBusy by remember(refs.showCastDialog) {
            mutableStateOf(false)
        }
        var checkResult by remember(refs.showCastDialog) {
            mutableStateOf<RememberedTv.CheckResult?>(null)
        }
        var showForgetTv by remember(refs.showCastDialog) {
            mutableStateOf(false)
        }
        LaunchedEffect(refs.showCastDialog) {
            if (refs.dlnaDevices.isEmpty() && refs.dlnaDevice == null && !refs.dlnaBusy) {
                refs.dlnaBusy = true
                refs.dlnaStatus = "Searching for TVs…"
                runCatching { Dlna.discover(refs.context) }
                    .onSuccess { devices ->
                        refs.dlnaDevices = devices
                        // Discovery refreshes a remembered TV
                        // whose IP changed (same UDN).
                        RememberedTv.refreshed(
                            rememberedTv, devices,
                        )?.let { fresh ->
                            RememberedTvStore.save(refs.context, fresh)
                            rememberedTv = fresh
                        }
                        refs.dlnaStatus = if (devices.isEmpty()) {
                            "No TV found — same Wi-Fi as the TV?"
                        } else ""
                    }
                    .onFailure {
                        refs.dlnaStatus = "Search failed — tap Find TVs."
                    }
                refs.dlnaBusy = false
            }
        }
        PlayerSheet(
            onDismissRequest = { refs.showCastDialog = false },
            title = {
                Column {
                    Text(
                        L10n.t("Cast to TV"),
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
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val connected = refs.dlnaDevice
                    if (connected != null) {
                        // ---- Connected: TV + controls only ----
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                verticalArrangement =
                                    Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(
                                                NovaColors.accentGradient,
                                            ),
                                        contentAlignment =
                                            Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Filled.Cast,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            connected.name,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1,
                                            overflow =
                                                TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            if (refs.dlnaPlaying) {
                                                "Playing on TV · you can " +
                                                    "minimize the app"
                                            } else {
                                                "Paused on TV"
                                            },
                                            style = MaterialTheme
                                                .typography.bodySmall,
                                            color =
                                                NovaColors.TextSecondary,
                                            maxLines = 1,
                                            overflow =
                                                TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                CastControls(
                                    positionMs = refs.dlnaPositionMs,
                                    durationMs = refs.dlnaDurationMs,
                                    volume = refs.dlnaVolume / 100f,
                                    isPlaying = refs.dlnaPlaying,
                                    seekBusy = refs.dlnaSeekBusy,
                                    onVolume = { refs.dlnaVolume = it * 100f },
                                    onVolumeFinished = {
                                        refs.playerScope.launch {
                                            runCatching {
                                                Dlna.setVolume(
                                                    connected,
                                                    refs.dlnaVolume.toInt(),
                                                )
                                            }.onFailure {
                                                refs.dlnaStatus =
                                                    "Volume not supported " +
                                                        "by this TV"
                                            }
                                        }
                                    },
                                    onTogglePlayPause = {
                                        refs.toggleDlnaPlayPause()
                                    },
                                    onSeekBy = { delta ->
                                        refs.requestDlnaSeekBy(delta)
                                    },
                                    onSeekTo = { target ->
                                        refs.requestDlnaSeek(target)
                                    },
                                    hasPrevEpisode =
                                        refs.request.type ==
                                            ContentType.SERIES &&
                                            refs.request.episodeIndex > 0,
                                    hasNextEpisode =
                                        refs.request.type ==
                                            ContentType.SERIES &&
                                            refs.request.episodeIndex in
                                            0 until
                                            refs.request.episodes
                                                .lastIndex,
                                    onPrevEpisode = {
                                        refs.showCastDialog = false
                                        refs.navEpisode(-1)
                                    },
                                    onNextEpisode = {
                                        refs.showCastDialog = false
                                        refs.navEpisode(1)
                                    },
                                    isLive = refs.isLive,
                                    channelNames = if (refs.isLive) {
                                        refs.request.liveSiblings
                                            .map { it.name }
                                    } else {
                                        emptyList()
                                    },
                                    currentChannelIndex =
                                        refs.request.liveSiblings
                                            .indexOfFirst {
                                                it.id == refs.request.itemId
                                            },
                                    onPrevChannel = {
                                        refs.showCastDialog = false
                                        refs.navZap(-1)
                                    },
                                    onNextChannel = {
                                        refs.showCastDialog = false
                                        refs.navZap(1)
                                    },
                                    onSelectChannel = { index ->
                                        refs.showCastDialog = false
                                        refs.navZapIndex(index + 1)
                                    },
                                    onStop = {
                                        val stopToken = refs.castToken
                                        val stopMismatch =
                                            refs.dlnaTitleMismatch
                                        if (stopToken == null ||
                                            CastGate.isCurrent(stopToken)
                                        ) {
                                            DlnaRelay.markCastStopping()
                                        }
                                        refs.playerScope.launch {
                                            val (pos, dur) = runCatching {
                                                Dlna.effectivePositionInfo(
                                                    connected,
                                                )
                                            }.getOrDefault(
                                                DlnaRelay.lastPositionMs to
                                                    DlnaRelay.lastDurationMs,
                                            )
                                            if (stopToken != null &&
                                                !CastGate.isCurrent(
                                                    stopToken,
                                                )
                                            ) {
                                                // Stale stop: a newer
                                                // cast owns the TV.
                                                return@launch
                                            }
                                            runCatching {
                                                Dlna.stop(connected)
                                            }
                                            refs.releaseCast(stopToken)
                                            // Clear the UI owner
                                            // first so the progress
                                            // poll cannot also try
                                            // to resume the phone.
                                            refs.dlnaDevice = null
                                            refs.dlnaTitleMismatch = false
                                            DlnaRelay.stop(
                                                preserveEnded = true,
                                            )
                                            DlnaCastService.stop(refs.context)
                                            if (!stopMismatch &&
                                                !refs.isLive && pos > 0
                                            ) {
                                                refs.saveContinueState.value(
                                                    pos,
                                                    dur.coerceAtLeast(
                                                        refs.durationMs,
                                                    ),
                                                )
                                            }
                                            val ownPos = if (
                                                stopMismatch
                                            ) {
                                                refs.request.resumePositionMs
                                            } else {
                                                pos
                                            }
                                            refs.player.prepare()
                                            if (!refs.isLive && ownPos > 0) {
                                                refs.exactPhoneSeekTo(ownPos)
                                            }
                                            refs.player.play()
                                            refs.dlnaPositionMs = 0L
                                            refs.dlnaDurationMs = 0L
                                            refs.dlnaStatus =
                                                "Back on your phone"
                                        }
                                    },
                                )
                                if (refs.dlnaStatus.isNotBlank()) {
                                    Text(
                                        refs.dlnaStatus,
                                        style = MaterialTheme.typography
                                            .bodySmall,
                                        color = NovaColors.TextSecondary,
                                    )
                                }
                                // Battery exemption: without it
                                // Android/ColorOS can freeze the
                                // relay in the background and the
                                // TV loses its stream. One tap,
                                // only shown while not exempt.
                                val batteryExempt = remember(
                                    refs.showCastDialog,
                                ) {
                                    runCatching {
                                        refs.context.getSystemService(
                                            PowerManager::class.java,
                                        )?.isIgnoringBatteryOptimizations(
                                            refs.context.packageName,
                                        ) == true
                                    }.getOrDefault(true)
                                }
                                if (!batteryExempt) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(
                                                RoundedCornerShape(16.dp),
                                            )
                                            .background(
                                                NovaColors.InkCardSoft,
                                            )
                                            .border(
                                                1.dp,
                                                NovaColors.Cyan
                                                    .copy(alpha = 0.5f),
                                                RoundedCornerShape(16.dp),
                                            )
                                            .clickable {
                                                runCatching {
                                                    refs.context.startActivity(
                                                        Intent(
                                                            Settings
                                                                .ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                                            Uri.parse(
                                                                "package:" +
                                                                    refs.context
                                                                        .packageName,
                                                            ),
                                                        ),
                                                    )
                                                }
                                            }
                                            .padding(
                                                horizontal = 14.dp,
                                                vertical = 12.dp,
                                            ),
                                        verticalAlignment =
                                            Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    NovaColors
                                                        .accentGradient,
                                                ),
                                            contentAlignment =
                                                Alignment.Center,
                                        ) {
                                            Icon(
                                                Icons.Filled.Bolt,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier =
                                                    Modifier.size(22.dp),
                                            )
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                "Keep cast stable " +
                                                    "in background",
                                                fontWeight =
                                                    FontWeight.Bold,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                            Text(
                                                "Allow Streamora to " +
                                                    "ignore battery " +
                                                    "limits while casting",
                                                style = MaterialTheme
                                                    .typography.bodySmall,
                                                color = NovaColors
                                                    .TextSecondary,
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(
                                                    RoundedCornerShape(50),
                                                )
                                                .background(
                                                    NovaColors
                                                        .accentGradient,
                                                )
                                                .padding(
                                                    horizontal = 16.dp,
                                                    vertical = 8.dp,
                                                ),
                                            contentAlignment =
                                                Alignment.Center,
                                        ) {
                                            Text(L10n.t("Allow"),
                                                color = Color.White,
                                                fontWeight =
                                                    FontWeight.ExtraBold,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // ---- Not connected: pick a TV ----
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                verticalArrangement =
                                    Arrangement.spacedBy(8.dp),
                            ) {
                                Text(L10n.t("Samsung TV · DLNA"),
                                    style = MaterialTheme.typography
                                        .titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                                Dlna.formatWarning(
                                    refs.activePlaybackUrl,
                                    refs.request.ext, refs.isLive,
                                )?.let {
                                    Text(
                                        L10n.t(it),
                                        style = MaterialTheme.typography
                                            .bodySmall,
                                        color = NovaColors.Gold,
                                    )
                                }
                                rememberedTv?.let { remembered ->
                                    RememberedTvCard(
                                        device = remembered,
                                        enabled = !refs.dlnaBusy &&
                                            refs.castToken == null,
                                        onCast = {
                                            startDlnaCast(
                                                refs, remembered,
                                            )
                                        },
                                        onForget = {
                                            showForgetTv = true
                                        },
                                    )
                                }
                                BandLine()
                                if (refs.dlnaBusy) {
                                    SearchingTvCard(
                                        hasRemembered =
                                            rememberedTv != null,
                                    )
                                }
                                refs.dlnaDevices.filter { device ->
                                    rememberedTv?.let {
                                        !RememberedTv.isSameTv(
                                            it, device,
                                        )
                                    } ?: true
                                }.forEach { device ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(
                                                NovaColors.InkCardSoft,
                                            )
                                            .border(
                                                1.dp,
                                                NovaColors.Magenta
                                                    .copy(alpha = 0.55f),
                                                RoundedCornerShape(18.dp),
                                            )
                                            .clickable(
                                                enabled = !refs.dlnaBusy &&
                                                    refs.castToken == null,
                                            ) {
                                                startDlnaCast(refs, device)
                                            }
                                            .padding(
                                                horizontal = 16.dp,
                                                vertical = 14.dp,
                                            ),
                                        verticalAlignment =
                                            Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            Icons.Filled.Cast,
                                            contentDescription = null,
                                            tint = NovaColors.Cyan,
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Text(
                                            device.name,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow =
                                                TextOverflow.Ellipsis,
                                        )
                                        Text(L10n.t("Tap to play"),
                                            style = MaterialTheme
                                                .typography.bodySmall,
                                            color = NovaColors.Cyan,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement =
                                        Arrangement.spacedBy(12.dp),
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                ) {
                                    OutlinePillButton(
                                        text = "Search again",
                                        modifier = Modifier.weight(1f),
                                        enabled = !refs.dlnaBusy,
                                    ) {
                                        refs.dlnaBusy = true
                                        refs.dlnaStatus =
                                            "Searching for TVs…"
                                        refs.playerScope.launch {
                                            runCatching {
                                                Dlna.discover(
                                                    refs.context,
                                                )
                                            }.onSuccess { devices ->
                                                refs.dlnaDevices =
                                                    devices
                                                RememberedTv
                                                    .refreshed(
                                                        rememberedTv,
                                                        devices,
                                                    )?.let { fresh ->
                                                        RememberedTvStore
                                                            .save(
                                                                refs.context,
                                                                fresh,
                                                            )
                                                        rememberedTv =
                                                            fresh
                                                    }
                                                refs.dlnaStatus =
                                                    if (
                                                        devices.isEmpty()
                                                    ) {
                                                        "No TV found — " +
                                                            "same Wi-Fi?"
                                                    } else ""
                                            }.onFailure {
                                                refs.dlnaStatus =
                                                    "Search failed — " +
                                                        "retry."
                                            }
                                            refs.dlnaBusy = false
                                        }
                                    }
                                    GradientPillButton(
                                        text = "+ Add TV by address",
                                        modifier = Modifier.weight(ADD_TV_BUTTON_WEIGHT),
                                        enabled = !manualBusy,
                                    ) {
                                        showManualTv = true
                                        manualError = ""
                                    }
                                }
                                Text(
                                    L10n.t(
                                        "Use “Add TV by address” when search can't see your TV — different band, guest Wi-Fi, or a separate network.",
                                    ),
                                    style = MaterialTheme.typography
                                        .bodySmall,
                                    color = NovaColors.TextSecondary,
                                )
                                if (refs.dlnaStatus.isNotBlank() &&
                                    !refs.dlnaBusy
                                ) {
                                    Text(
                                        L10n.t(refs.dlnaStatus),
                                        style = MaterialTheme
                                            .typography.bodySmall,
                                        color =
                                            NovaColors.TextSecondary,
                                        modifier =
                                            Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                        if (showManualTv) {
                            ManualTvCard(
                                address = manualAddress,
                                onAddressChange = {
                                    manualAddress = it
                                    manualError = ""
                                },
                                error = manualError,
                                busy = manualBusy,
                                onCancel = {
                                    showManualTv = false
                                    manualError = ""
                                },
                                onCheck = {
                                    val host = RememberedTv
                                        .validateAddress(manualAddress)
                                    if (host == null) {
                                        manualError =
                                            "That doesn't look like a TV address. Example: 192.168.1.50"
                                    } else {
                                        manualBusy = true
                                        manualError = ""
                                        checkResult = null
                                        refs.playerScope.launch {
                                            val device = runCatching {
                                                Dlna.probeAddress(host)
                                            }.getOrNull()
                                            if (device == null) {
                                                checkResult =
                                                    RememberedTv
                                                        .checkResult(
                                                            false,
                                                            false,
                                                            false,
                                                        )
                                            } else {
                                                // Found: remember it
                                                // even if a later
                                                // check step fails,
                                                // so cast can be
                                                // tried direct.
                                                RememberedTvStore.save(
                                                    refs.context, device,
                                                )
                                                rememberedTv = device
                                                checkResult =
                                                    runCatching {
                                                        Dlna
                                                            .checkReachability(
                                                                device,
                                                            )
                                                    }.getOrDefault(
                                                        RememberedTv
                                                            .checkResult(
                                                                true,
                                                                false,
                                                                false,
                                                            ),
                                                    )
                                            }
                                            manualBusy = false
                                        }
                                    }
                                },
                            )
                        }
                        checkResult?.let { result ->
                            ConnectionCheckCard(result)
                        }
                        if (showForgetTv) {
                            rememberedTv?.let { remembered ->
                                ForgetTvCard(
                                    device = remembered,
                                    onForget = {
                                        RememberedTvStore.forget(
                                            refs.context,
                                        )
                                        rememberedTv = null
                                        showForgetTv = false
                                        checkResult = null
                                    },
                                    onKeep = {
                                        showForgetTv = false
                                    },
                                )
                            }
                        }
                        // ---- Chromecast (compact) ----
                        // Audit C: explicit consent to send a
                        // credential-bearing URL direct, armed
                        // only after the warning below was shown
                        // for THIS stream; never persisted.
                        var directConsent by remember(
                            refs.activePlaybackUrl,
                        ) { mutableStateOf(false) }
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                verticalArrangement =
                                    Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                    horizontalArrangement =
                                        Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(L10n.t("Chromecast"),
                                            style = MaterialTheme
                                                .typography.titleMedium,
                                            fontWeight =
                                                FontWeight.ExtraBold,
                                        )
                                        Text(L10n.t("For Chromecast and Google TV."),
                                            style = MaterialTheme
                                                .typography.bodySmall,
                                            color =
                                                NovaColors.TextSecondary,
                                        )
                                    }
                                    CastButton()
                                    TextButton(
                                        enabled = !refs.dlnaBusy &&
                                            refs.castToken == null,
                                        onClick = {
                                        val session = CastSupport
                                            .currentSession(refs.context)
                                        if (session == null) {
                                            refs.castStatus =
                                                "Tap the Cast icon and " +
                                                    "choose a device first."
                                        } else {
                                          refs.playerScope.launch {
                                            // Audit C: route through
                                            // the phone relay (token
                                            // URL, LAN-only) so the
                                            // credential-bearing
                                            // stream URL never
                                            // reaches the TV. Direct
                                            // only with explicit
                                            // warned consent.
                                            val credential =
                                                CastCredentialGuard
                                                    .isCredentialBearing(
                                                        refs
                                                            .activePlaybackUrl,
                                                    )
                                            // Arabic sidecar first
                                            // (subtitle APIs are not
                                            // the stream connection),
                                            // served as WebVTT via
                                            // the relay like DLNA's
                                            // SRT (audit slice 6).
                                            val arabicSrt =
                                                if (directConsent) {
                                                    null
                                                } else {
                                                    refs
                                                        .dlnaArabicSrtBytes()
                                                }
                                            val relay = if (
                                                directConsent
                                            ) {
                                                null
                                            } else {
                                                DlnaRelay.start(
                                                    context = refs.context,
                                                    upstreamUrl =
                                                        refs
                                                            .activePlaybackUrl,
                                                    ext = refs.request.ext,
                                                    userAgent = refs
                                                        .settings
                                                        .effectiveUserAgent(),
                                                    headers = refs.request
                                                        .httpHeaders,
                                                    isLive = refs.isLive,
                                                )
                                            }
                                            if (relay != null &&
                                                arabicSrt != null
                                            ) {
                                                DlnaRelay.setSubtitle(
                                                    arabicSrt,
                                                )
                                            }
                                            val route =
                                                CastCredentialGuard.route(
                                                    refs.activePlaybackUrl,
                                                    relay?.url.orEmpty(),
                                                    directConsent,
                                                )
                                            if (route ==
                                                CastCredentialGuard
                                                    .Route
                                                    .NEEDS_CONSENT ||
                                                route ==
                                                CastCredentialGuard
                                                    .Route.UNSUPPORTED
                                            ) {
                                                // Phone keeps playing
                                                // untouched; arm the
                                                // explicit choice.
                                                if (route ==
                                                    CastCredentialGuard
                                                        .Route
                                                        .NEEDS_CONSENT
                                                ) {
                                                    directConsent = true
                                                    refs.castStatus =
                                                        CastCredentialGuard
                                                            .DIRECT_WARNING
                                                } else {
                                                    DlnaRelay.stop()
                                                    refs.castStatus =
                                                        CastSupport
                                                            .formatWarning(
                                                                refs.request
                                                                    .url,
                                                                refs.request
                                                                    .ext,
                                                            ) ?: "This " +
                                                            "stream can't " +
                                                            "be cast."
                                                }
                                            } else {
                                                // One cast owner: DLNA
                                                // stops before
                                                // Chromecast starts
                                                // (max-1 too).
                                                if (CastOwnership
                                                        .mustStopOther(
                                                            CastOwnership
                                                                .Owner
                                                                .CHROMECAST,
                                                            refs.dlnaDevice !=
                                                                null,
                                                            refs.castActive,
                                                        )
                                                ) {
                                                    DlnaCastService
                                                        .stop(refs.context)
                                                    refs.dlnaDevice = null
                                                }
                                                val castClaim =
                                                    refs.claimCast(
                                                        CastOwnership.Owner
                                                            .CHROMECAST,
                                                    )
                                                // Exact resume spot,
                                                // same rule as DLNA:
                                                // the player's actual
                                                // position, never the
                                                // stale furthest UI
                                                // spot (batch2).
                                                val castStartMs =
                                                    CastStartDecision
                                                        .startPositionMs(
                                                            tvPositionMs =
                                                                null,
                                                            playerReady =
                                                                refs.player
                                                                    .playbackState ==
                                                                    androidx
                                                                        .media3
                                                                        .common
                                                                        .Player
                                                                        .STATE_READY ||
                                                                    refs.player
                                                                        .playbackState ==
                                                                    androidx
                                                                        .media3
                                                                        .common
                                                                        .Player
                                                                        .STATE_BUFFERING,
                                                            playerPositionMs =
                                                                refs.player
                                                                    .currentPosition,
                                                            uiPositionMs =
                                                                refs.positionMs,
                                                            resumePositionMs =
                                                                refs.request
                                                                    .resumePositionMs,
                                                        )
                                                val wasPlaying =
                                                    refs.player.isPlaying
                                                refs.player.pause()
                                                refs.player.stop()
                                                // Foreground service
                                                // keeps the relay
                                                // alive when the app
                                                // is minimized (audit
                                                // slice 6), exactly
                                                // like DLNA.
                                                if (relay != null) {
                                                    DlnaCastService
                                                        .start(
                                                            refs.context,
                                                            CastSupport
                                                                .deviceName(
                                                                    session,
                                                                ),
                                                            refs.request
                                                                .title,
                                                        )
                                                }
                                                val vttUrl = DlnaRelay
                                                    .subtitleVttUrl()
                                                CastSupport.load(
                                                    session = session,
                                                    url = relay?.url
                                                        ?: refs
                                                            .activePlaybackUrl,
                                                    title =
                                                        refs.request.title,
                                                    posterUrl =
                                                        refs.request.icon,
                                                    ext = refs.request.ext,
                                                    isLive = refs.isLive,
                                                    startMs = castStartMs,
                                                    subtitleUrl =
                                                        vttUrl.ifBlank {
                                                            refs
                                                                .lastSubtitleUrl
                                                        },
                                                    subtitleLanguage =
                                                        if (vttUrl
                                                                .isNotBlank()
                                                        ) {
                                                            "ar"
                                                        } else {
                                                            refs
                                                                .lastSubtitleLanguage
                                                        },
                                                    allowCredentialDirect =
                                                        directConsent &&
                                                            credential,
                                                ) { ok, message ->
                                                    if (!CastGate
                                                            .isCurrent(
                                                                castClaim,
                                                            )
                                                    ) {
                                                        return@load
                                                    }
                                                    refs.castActive = ok
                                                    if (ok) {
                                                        directConsent =
                                                            false
                                                        refs.castStatus =
                                                            message
                                                    } else {
                                                        refs.releaseCast(
                                                            castClaim,
                                                        )
                                                        DlnaRelay.stop()
                                                        DlnaCastService
                                                            .stop(
                                                                refs
                                                                    .context,
                                                            )
                                                        refs.player
                                                            .prepare()
                                                        if (!refs.isLive &&
                                                            castStartMs > 0
                                                        ) {
                                                            refs
                                                                .exactPhoneSeekTo(
                                                                    castStartMs,
                                                                )
                                                        }
                                                        if (CastStartDecision
                                                                .resumePhoneOnFailure(
                                                                    wasPlaying,
                                                                )
                                                        ) {
                                                            refs.player
                                                                .play()
                                                        }
                                                        if (relay != null &&
                                                            credential
                                                        ) {
                                                            // Receiver
                                                            // could not
                                                            // fetch the
                                                            // relay: gate
                                                            // the direct
                                                            // send behind
                                                            // the warning.
                                                            directConsent =
                                                                true
                                                            refs.castStatus =
                                                                CastCredentialGuard
                                                                    .DIRECT_WARNING
                                                        } else {
                                                            refs.castStatus =
                                                                message
                                                        }
                                                    }
                                                }
                                                refs.castStatus =
                                                    "Sending to " +
                                                        CastSupport
                                                            .deviceName(
                                                                session,
                                                            )
                                                            .ifBlank {
                                                                "TV"
                                                            } + "…"
                                            }
                                          }
                                        }
                                    }) {
                                        Text(
                                            if (directConsent) {
                                                L10n.t("Send anyway")
                                            } else {
                                                L10n.t("Send")
                                            },
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                                if (CastCredentialGuard
                                        .isCredentialBearing(
                                            refs.activePlaybackUrl,
                                        ) && !refs.castActive
                                ) {
                                    Text(
                                        L10n.t(
                                            CastCredentialGuard.RELAY_NOTE,
                                        ),
                                        style = MaterialTheme.typography
                                            .bodySmall,
                                        color = NovaColors.TextSecondary,
                                    )
                                }
                                CastSupport.formatWarning(
                                    refs.request.url, refs.request.ext,
                                )?.let {
                                    Text(
                                        L10n.t(it),
                                        style = MaterialTheme.typography
                                            .bodySmall,
                                        color = NovaColors.Gold,
                                    )
                                }
                                if (refs.castStatus.isNotBlank()) {
                                    Text(
                                        L10n.t(refs.castStatus),
                                        style = MaterialTheme.typography
                                            .bodySmall,
                                        color = NovaColors.TextSecondary,
                                    )
                                }
                                if (refs.castActive) {
                                    CastControls(
                                        positionMs = refs.positionMs,
                                        durationMs = refs.durationMs,
                                        volume = refs.castVolume,
                                        isPlaying = refs.castPlaying,
                                        seekBusy = false,
                                        isLive = refs.isLive,
                                        onVolume = { value ->
                                            refs.castVolume = value
                                            CastSupport
                                                .currentSession(refs.context)
                                                ?.let {
                                                    CastSupport.setVolume(
                                                        it,
                                                        value.toDouble(),
                                                    )
                                                }
                                        },
                                        onVolumeFinished = {},
                                        onTogglePlayPause = {
                                            refs.castPlaying = !refs.castPlaying
                                            CastSupport
                                                .currentSession(refs.context)
                                                ?.let {
                                                    if (refs.castPlaying) {
                                                        CastSupport.play(it)
                                                    } else {
                                                        CastSupport.pause(it)
                                                    }
                                                }
                                        },
                                        onSeekBy = { delta ->
                                            CastSupport
                                                .currentSession(refs.context)
                                                ?.let { session ->
                                                    CastSupport.seek(
                                                        session,
                                                        (CastSupport
                                                            .positionMs(
                                                                session,
                                                            ) + delta)
                                                            .coerceAtLeast(
                                                                0L,
                                                            ),
                                                    )
                                                }
                                        },
                                        onSeekTo = { target ->
                                            CastSupport
                                                .currentSession(refs.context)
                                                ?.let { session ->
                                                    CastSupport.seek(
                                                        session, target,
                                                    )
                                                }
                                        },
                                        onStop = {
                                            val stopToken = refs.castToken
                                            val stopMismatch =
                                                refs.castTitleMismatch
                                            if (stopToken != null &&
                                                !CastGate.isCurrent(
                                                    stopToken,
                                                )
                                            ) {
                                                refs.castActive = false
                                            } else {
                                                val session = CastSupport
                                                    .currentSession(
                                                        refs.context,
                                                    )
                                                val pos = session?.let {
                                                    CastSupport
                                                        .positionMs(it)
                                                } ?: 0L
                                                session?.let {
                                                    CastSupport.stop(it)
                                                }
                                                // Audit C: the relay
                                                // token dies with the
                                                // cast it served.
                                                DlnaRelay.stop()
                                                refs.releaseCast(stopToken)
                                                refs.castTitleMismatch = false
                                                if (!stopMismatch &&
                                                    !refs.isLive && pos > 0
                                                ) {
                                                    refs.saveContinueState
                                                        .value(
                                                            pos, refs.durationMs,
                                                        )
                                                }
                                                val ownPos = if (
                                                    stopMismatch
                                                ) {
                                                    refs.request
                                                        .resumePositionMs
                                                } else {
                                                    pos
                                                }
                                                refs.player.prepare()
                                                if (!refs.isLive &&
                                                    ownPos > 0
                                                ) {
                                                    refs.exactPhoneSeekTo(ownPos)
                                                }
                                                refs.player.play()
                                                refs.castActive = false
                                                refs.castStatus =
                                                    "Back on your phone"
                                            }
                                        },
                                    )
                                    Row(
                                        horizontalArrangement =
                                            Arrangement.spacedBy(8.dp),
                                    ) {
                                        if (
                                            refs.request.episodes.isNotEmpty() &&
                                            refs.request.episodeIndex in
                                            0 until
                                            refs.request.episodes.lastIndex
                                        ) {
                                            TextButton(onClick = {
                                                refs.showCastDialog = false
                                                refs.navEpisode(1)
                                            }) {
                                                Text(stringResource(R.string.cast_next_episode))
                                            }
                                        }
                                        TextButton(onClick = {
                                            val stopToken = refs.castToken
                                            val stopMismatch =
                                                refs.castTitleMismatch
                                            if (stopToken == null ||
                                                CastGate.isCurrent(
                                                    stopToken,
                                                )
                                            ) {
                                                val (pos, dur) =
                                                    refs.currentPersistProgress()
                                                if (!stopMismatch &&
                                                    !refs.isLive && pos > 0
                                                ) {
                                                    refs.saveContinueState
                                                        .value(pos, dur)
                                                }
                                                refs.releaseCast(stopToken)
                                                refs.castTitleMismatch = false
                                                DlnaRelay.stop()
                                                CastSupport
                                                    .disconnect(refs.context)
                                                val ownPos = if (
                                                    stopMismatch
                                                ) {
                                                    refs.request
                                                        .resumePositionMs
                                                } else {
                                                    pos
                                                }
                                                refs.player.prepare()
                                                if (!refs.isLive &&
                                                    ownPos > 0
                                                ) {
                                                    refs.exactPhoneSeekTo(ownPos)
                                                }
                                                refs.player.play()
                                            }
                                            refs.castActive = false
                                            refs.castStatus = "Disconnected"
                                        }) { Text(stringResource(R.string.disconnect)) }
                                    }
                                }
                            }
                        }
                    }
                    // ---- Diagnostics, collapsed by default ----
                    if (refs.dlnaDiagnostics.isNotBlank()) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        refs.showDlnaDiagnostics =
                                            !refs.showDlnaDiagnostics
                                    }
                                    .padding(
                                        horizontal = 8.dp, vertical = 6.dp,
                                    ),
                                verticalAlignment =
                                    Alignment.CenterVertically,
                            ) {
                                Text(
                                    L10n.t("Details"),
                                    style = MaterialTheme.typography
                                        .labelMedium,
                                    color = NovaColors.TextSecondary,
                                )
                                Icon(
                                    if (refs.showDlnaDiagnostics) {
                                        Icons.Filled.KeyboardArrowUp
                                    } else {
                                        Icons.Filled.KeyboardArrowDown
                                    },
                                    contentDescription = null,
                                    tint = NovaColors.TextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            if (refs.showDlnaDiagnostics) {
                                Text(
                                    refs.dlnaDiagnostics,
                                    style = MaterialTheme.typography
                                        .bodySmall,
                                    color = NovaColors.TextSecondary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(NovaColors.InkCardSoft)
                                        .padding(12.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { refs.showCastDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }
}


/**
 * Start DLNA cast to [device] -- the one existing working cast
 * path, shared by discovered TVs and the remembered TV (direct
 * unicast, no search). Relay token URL only; credentials never
 * reach the TV. On success the TV is remembered for next time.
 */
@androidx.media3.common.util.UnstableApi
fun startDlnaCast(refs: PlayerRefs, device: Dlna.Device) {
                                                refs.dlnaBusy = true
                                                refs.dlnaStatus =
                                                    "Sending to " +
                                                        "${device.name}…"
                                                // Exact resume spot:
                                                // live TV position if
                                                // this title was
                                                // already casting,
                                                // else the player's
                                                // spot, else the
                                                // saved resume point
                                                // (casting before the
                                                // player is ready
                                                // used to send 0 and
                                                // restart the title).
                                                val startPos =
                                                    CastStartDecision
                                                        .startPositionMs(
                                                            tvPositionMs =
                                                                if (
                                                                    DlnaRelay
                                                                        .castTitle ==
                                                                        refs.request
                                                                            .title
                                                                ) {
                                                                    DlnaRelay
                                                                        .lastPositionMs
                                                                } else {
                                                                    null
                                                                },
                                                            playerReady =
                                                                refs.player
                                                                    .playbackState ==
                                                                    androidx
                                                                        .media3
                                                                        .common
                                                                        .Player
                                                                        .STATE_READY ||
                                                                    refs.player
                                                                        .playbackState ==
                                                                    androidx
                                                                        .media3
                                                                        .common
                                                                        .Player
                                                                        .STATE_BUFFERING,
                                                            playerPositionMs =
                                                                refs.player
                                                                    .currentPosition,
                                                            uiPositionMs =
                                                                refs.positionMs,
                                                            resumePositionMs =
                                                                refs.request
                                                                    .resumePositionMs,
                                                        )
                                                val wasPlaying =
                                                    refs.player.isPlaying
                                                val castClaim =
                                                    refs.claimCast(
                                                        CastOwnership
                                                            .Owner.DLNA,
                                                    )
                                                // One cast owner:
                                                // Chromecast stops
                                                // before DLNA starts.
                                                if (CastOwnership
                                                        .mustStopOther(
                                                            CastOwnership
                                                                .Owner
                                                                .DLNA,
                                                            refs.dlnaDevice !=
                                                                null,
                                                            refs.castActive,
                                                        )
                                                ) {
                                                    CastSupport
                                                        .disconnect(
                                                            refs.context,
                                                        )
                                                    refs.castActive = false
                                                }
                                                // Free the server
                                                // connection BEFORE the
                                                // TV fetches (max-1).
                                                refs.player.pause()
                                                refs.player.stop()
                                                // DLNA live = TS:
                                                // Samsung rejects
                                                // HLS metadata.
                                                val (dlnaUrl, dlnaExt) =
                                                    Dlna.liveTarget(
                                                        refs.activePlaybackUrl,
                                                        refs.request.ext,
                                                        refs.isLive,
                                                    )
                                                val relay = DlnaRelay.start(
                                                    context = refs.context,
                                                    upstreamUrl = dlnaUrl,
                                                    ext = dlnaExt,
                                                    userAgent = refs.settings
                                                        .effectiveUserAgent(),
                                                    headers =
                                                        refs.request.httpHeaders,
                                                    isLive = refs.isLive,
                                                    tvHost = RememberedTv
                                                        .hostOf(
                                                            device
                                                                .avTransportUrl,
                                                        ),
                                                )
                                                // Foreground service
                                                // owns the cast from
                                                // here: minimizing the
                                                // app can't kill it.
                                                DlnaRelay.attachCast(
                                                    device, refs.request.title,
                                                    refs.durationMs,
                                                    ext = dlnaExt,
                                                    posterUrl =
                                                        refs.request.icon,
                                                    isLive = refs.isLive,
                                                )
                                                DlnaRelay.progressSaver =
                                                    { pos, dur ->
                                                        refs.saveContinueState
                                                            .value(pos, dur)
                                                    }
                                                DlnaCastService.start(
                                                    refs.context, device.name,
                                                    refs.request.title,
                                                )
                                                refs.dlnaDiagnostics = ""
                                                refs.playerScope.launch {
                                                    // Arabic sidecar
                                                    // (opt-in): resolve
                                                    // before the TV
                                                    // fetches; failure
                                                    // casts without it.
                                                    val srtBytes =
                                                        refs.dlnaArabicSrtBytes()
                                                    if (!CastGate
                                                            .isCurrent(
                                                                castClaim,
                                                            )
                                                    ) {
                                                        refs.dlnaBusy = false
                                                        return@launch
                                                    }
                                                    DlnaRelay.setSubtitle(
                                                        srtBytes
                                                    )
                                                    val subtitleNote = when {
                                                        srtBytes != null ->
                                                            "Arabic subtitles sent to TV — turn subtitles on with the TV remote if needed"
                                                        refs.settings.dlnaArabicSubtitles &&
                                                            !refs.isLive ->
                                                            "Casting without Arabic subtitles — none found"
                                                        else -> ""
                                                    }
                                                    runCatching {
                                                        Dlna.playOn(
                                                            device = device,
                                                            url = dlnaUrl,
                                                            relayUrl = relay
                                                                ?.url
                                                                .orEmpty(),
                                                            ext = dlnaExt,
                                                            title =
                                                                refs.request.title,
                                                            posterUrl =
                                                                refs.request.icon,
                                                            startMs = startPos,
                                                            isLive = refs.isLive,
                                                            durationMs =
                                                                refs.durationMs,
                                                            subtitleUrl =
                                                                DlnaRelay
                                                                    .subtitleUrl(),
                                                        )
                                                    }.onSuccess { resumed ->
                                                        if (!CastGate
                                                                .isCurrent(
                                                                    castClaim,
                                                                )
                                                        ) {
                                                            refs.dlnaBusy =
                                                                false
                                                            return@launch
                                                        }
                                                        DlnaRelay
                                                            .markCastLive()
                                                        refs.dlnaDiagnostics =
                                                            DlnaRelay
                                                                .diagnostics()
                                                        RememberedTvStore.save(
                                                            refs.context,
                                                            device,
                                                        )
                                                        refs.dlnaDevice = device
                                                        refs.dlnaPlaying = true
                                                        refs.dlnaPositionMs =
                                                            startPos
                                                        DlnaRelay
                                                            .lastPositionMs =
                                                            startPos
                                                        if (refs.durationMs > 0L) {
                                                            refs.dlnaDurationMs =
                                                                refs.durationMs
                                                            DlnaRelay
                                                                .lastDurationMs =
                                                                refs.durationMs
                                                        }
                                                        refs.dlnaStatus =
                                                            if (resumed) {
                                                                subtitleNote
                                                            } else {
                                                                "Started over " +
                                                                    "on TV" +
                                                                    if (subtitleNote.isNotBlank()) {
                                                                        " • $subtitleNote"
                                                                    } else {
                                                                        ""
                                                                    }
                                                            }
                                                    }.onFailure { error ->
                                                        if (!CastGate
                                                                .isCurrent(
                                                                    castClaim,
                                                                )
                                                        ) {
                                                            refs.dlnaBusy =
                                                                false
                                                            return@launch
                                                        }
                                                        refs.releaseCast(
                                                            castClaim,
                                                        )
                                                        refs.dlnaDiagnostics =
                                                            DlnaRelay
                                                                .diagnostics()
                                                        DlnaRelay.stop()
                                                        DlnaCastService
                                                            .stop(refs.context)
                                                        refs.dlnaStatus =
                                                            error.message
                                                                ?: "TV " +
                                                                "rejected " +
                                                                "the stream"
                                                        refs.player.prepare()
                                                        if (startPos > 0) {
                                                            refs.exactPhoneSeekTo(
                                                                startPos,
                                                            )
                                                        }
                                                        if (CastStartDecision
                                                                .resumePhoneOnFailure(
                                                                    wasPlaying,
                                                                )
                                                        ) {
                                                            refs.player
                                                                .play()
                                                        }
                                                    }
                                                    refs.dlnaBusy = false
                                                }
}

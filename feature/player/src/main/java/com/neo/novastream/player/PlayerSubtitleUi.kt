package com.neo.novastream.player

import com.neo.novastream.ui.L10n

import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import com.neo.novastream.ui.R
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.SubtitleSearch
import kotlinx.coroutines.launch
import com.neo.novastream.ui.GradientButton
import com.neo.novastream.ui.NovaChip
import com.neo.novastream.ui.NovaSlider
import com.neo.novastream.ui.SubtitleStylePreview
import com.neo.novastream.ui.NovaColors
import kotlinx.coroutines.delay

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayerTrackDialog(refs: PlayerRefs) {
    if (refs.showAudioDialog || refs.showSubtitleDialog) {
        val trackType = if (refs.showAudioDialog) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
        val groups = refs.tracks?.groups?.filter { it.type == trackType } ?: emptyList()
        PlayerSheet(
            onDismissRequest = { refs.showAudioDialog = false; refs.showSubtitleDialog = false },
            title = { Text(stringResource(if (refs.showAudioDialog) R.string.player_audio_track else R.string.player_subtitles)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!refs.showAudioDialog) {
                        SheetOption(
                            label = stringResource(
                                R.string.player_subtitles_off,
                            ),
                            icon = Icons.Filled.ClosedCaption,
                            selected = refs.session.subtitlesOff &&
                                !refs.externalActive,
                        ) {
                            refs.player.trackSelectionParameters = refs.player.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                            // Keep the downloaded subtitle in
                            // the selector for instant re-use.
                            refs.externalActive = false
                            refs.externalCueText = ""
                            refs.saveSession {
                                it.copy(
                                    subtitlesOff = true,
                                    autoApplySubtitles = false,
                                )
                            }
                            refs.showSubtitleDialog = false
                        }
                    }
                    if (!refs.showAudioDialog &&
                        refs.appliedSubtitleUri.isNotBlank()
                    ) {
                        // The chosen searched/local subtitle stays
                        // in the selector, marked selected — it is
                        // overlay cues, not a stream track, so it
                        // used to disappear from here once picked.
                        SheetOption(
                            label = refs.appliedSubtitleLabel.ifBlank {
                                "Downloaded subtitle"
                            },
                            subtitle = listOf(
                                refs.appliedSubtitleSource,
                                if (refs.externalActive) {
                                    "Selected · now showing"
                                } else {
                                    "Tap to show again"
                                },
                            ).filter { it.isNotBlank() }
                                .joinToString(" · "),
                            icon = Icons.Filled.ClosedCaption,
                            selected = refs.externalActive,
                        ) {
                            if (!refs.externalActive) {
                                refs.externalActive = true
                                refs.player.trackSelectionParameters =
                                    refs.player.trackSelectionParameters
                                        .buildUpon()
                                        .setTrackTypeDisabled(
                                            C.TRACK_TYPE_TEXT, true,
                                        )
                                        .build()
                                refs.saveSession {
                                    it.copy(
                                        subtitlesOff = false,
                                        autoApplySubtitles =
                                            refs.appliedSubtitleSource ==
                                                "Online subtitle",
                                    )
                                }
                            }
                            // Keep the sheet open so the look
                            // controls below can be adjusted
                            // against the live preview.
                        }
                    }
                    if (groups.isEmpty() &&
                        (refs.showAudioDialog ||
                            refs.appliedSubtitleUri.isBlank())
                    ) {
                        Text(
                            "No ${if (refs.showAudioDialog) "audio" else "subtitle"} tracks in this stream.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaColors.TextSecondary,
                        )
                    }
                    groups.forEach { group ->
                        for (i in 0 until group.length) {
                            val format = group.getTrackFormat(i)
                            val supported = group.isTrackSupported(i)
                            val languageDisplay = format.language
                                ?.takeIf {
                                    it.isNotBlank() &&
                                        !it.equals("und", true)
                                }
                                ?.let { code ->
                                    java.util.Locale
                                        .forLanguageTag(code)
                                        .getDisplayLanguage(
                                            java.util.Locale.ENGLISH
                                        )
                                        .replaceFirstChar {
                                            it.uppercase()
                                        }
                                }
                                .orEmpty()
                            val label = PlaybackRecovery.trackLabel(
                                label = format.label,
                                languageDisplay = languageDisplay,
                                languageCode = format.language,
                                codecs = format.codecs
                                    ?: format.sampleMimeType,
                                channelCount = if (refs.showAudioDialog) {
                                    format.channelCount
                                } else {
                                    0
                                },
                                bitrate = format.bitrate,
                                index = i,
                            )
                            SheetOption(
                                label = label,
                                subtitle = if (!supported) {
                                    "Unsupported on this device"
                                } else if (
                                    format.selectionFlags and
                                    C.SELECTION_FLAG_FORCED != 0
                                ) {
                                    "Forced"
                                } else {
                                    ""
                                },
                                selected = group.isTrackSelected(i) &&
                                    (refs.showAudioDialog || !refs.externalActive),
                                // Unsupported tracks render grey
                                // and cannot be selected — picking
                                // one used to silence the title.
                                enabled = supported,
                                icon = if (refs.showAudioDialog) {
                                    Icons.Filled.Audiotrack
                                } else {
                                    Icons.Filled.ClosedCaption
                                },
                            ) {
                                refs.player.trackSelectionParameters = refs.player.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(trackType, false)
                                    .setOverrideForType(
                                        TrackSelectionOverride(group.mediaTrackGroup, i)
                                    )
                                    .build()
                                // Remember by language for the next
                                // episode (index order may differ).
                                val chosenLanguage = format.language.orEmpty()
                                if (!refs.showAudioDialog) {
                                    // Embedded choice replaces any
                                    // online auto-apply intent; the
                                    // downloaded subtitle stays in
                                    // the selector for instant reuse.
                                    refs.externalActive = false
                                    refs.externalCueText = ""
                                }
                                refs.saveSession {
                                    if (refs.showAudioDialog) {
                                        if (chosenLanguage.isNotBlank()) {
                                            it.copy(
                                                audioTrackLanguage = chosenLanguage,
                                            )
                                        } else {
                                            it
                                        }
                                    } else {
                                        it.copy(
                                            subtitleTrackLanguage =
                                                chosenLanguage.ifBlank {
                                                    it.subtitleTrackLanguage
                                                },
                                            subtitlesOff = false,
                                            autoApplySubtitles = false,
                                        )
                                    }
                                }
                                refs.showAudioDialog = false
                                refs.showSubtitleDialog = false
                            }
                        }
                    }
                    if (!refs.showAudioDialog) {
                        // Subtitle look editor with LIVE preview
                        // (v1.2.156): every change re-renders the
                        // preview stage instantly and applies to
                        // the real subtitle (overlay + embedded)
                        // at the same time. Persisted per viewer.
                        Spacer(Modifier.height(6.dp))
                        Text(L10n.t("Subtitle look"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        SubtitleStylePreview(
                            sizeSp = refs.subtitleSizeSp,
                            colorName = refs.subtitleColorName,
                            background = refs.subtitleBackgroundOn,
                            bold = refs.subtitleBoldOn,
                            outline = refs.subtitleOutlineOn,
                            previewText = refs.externalCueText,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement =
                                Arrangement.spacedBy(10.dp),
                        ) {
                            Text(L10n.t("Size ${refs.subtitleSizeSp}sp"),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            NovaSlider(
                                value = refs.subtitleSizeSp.toFloat(),
                                onValueChange = { v ->
                                    refs.subtitleSizeSp = v.toInt()
                                        .coerceIn(12, 32)
                                },
                                onValueChangeFinished = {
                                    refs.saveSession {
                                        it.copy(
                                            subtitleSizeSp =
                                                refs.subtitleSizeSp,
                                        )
                                    }
                                    refs.persistSubtitleStyle()
                                },
                                valueRange = 12f..32f,
                                steps = 19,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AppSettings.SUBTITLE_COLORS.forEach { color ->
                                NovaChip(
                                    label = color,
                                    selected = refs.subtitleColorName == color,
                                    modifier = Modifier.weight(1f),
                                    fillWidth = true,
                                ) {
                                    refs.subtitleColorName = color
                                    refs.persistSubtitleStyle()
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            NovaChip(
                                label = L10n.t("Background"),
                                selected = refs.subtitleBackgroundOn,
                                modifier = Modifier.weight(1f),
                                fillWidth = true,
                            ) {
                                refs.subtitleBackgroundOn =
                                    !refs.subtitleBackgroundOn
                                refs.persistSubtitleStyle()
                            }
                            NovaChip(
                                label = L10n.t("Bold"),
                                selected = refs.subtitleBoldOn,
                                modifier = Modifier.weight(1f),
                                fillWidth = true,
                            ) {
                                refs.subtitleBoldOn = !refs.subtitleBoldOn
                                refs.persistSubtitleStyle()
                            }
                            NovaChip(
                                label = L10n.t("Outline"),
                                selected = refs.subtitleOutlineOn,
                                modifier = Modifier.weight(1f),
                                fillWidth = true,
                            ) {
                                refs.subtitleOutlineOn = !refs.subtitleOutlineOn
                                refs.persistSubtitleStyle()
                            }
                        }
                        Text(
                            "Delay: " +
                                PlaybackRecovery.subtitleDelayLabel(
                                    refs.subtitleDelayMs
                                ) +
                                if (refs.subtitleDelayMs > 0) {
                                    " (later)"
                                } else if (refs.subtitleDelayMs < 0) {
                                    " (earlier)"
                                } else {
                                    ""
                                },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NovaChip(
                                label = "Delay -", selected = false,
                                modifier = Modifier.weight(1f),
                                fillWidth = true,
                            ) {
                                refs.setSubtitleDelay(refs.subtitleDelayMs - 250L)
                            }
                            NovaChip(
                                label = "Delay +", selected = false,
                                modifier = Modifier.weight(1f),
                                fillWidth = true,
                            ) {
                                refs.setSubtitleDelay(refs.subtitleDelayMs + 250L)
                            }
                            if (refs.subtitleDelayMs != 0L) {
                                NovaChip(
                                    label = L10n.t("Reset"), selected = false,
                                    modifier = Modifier.weight(1f),
                                    fillWidth = true,
                                ) { refs.setSubtitleDelay(0L) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    refs.showAudioDialog = false; refs.showSubtitleDialog = false
                }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayerSubtitleSearchDialog(refs: PlayerRefs) {
    if (refs.showSubtitleSearch) {
        PlayerSheet(
            onDismissRequest = { refs.showSubtitleSearch = false },
            title = { Text(stringResource(R.string.search_subtitles_online)) },
            text = {
                Column(
                    modifier = Modifier
                        .height(460.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        "Free search via TheSubtitleDB, no account. " +
                            "Tap a result to download and apply it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    SubtitleSearch.LANGUAGES.chunked(4)
                        .forEach { row ->
                            Row(
                                horizontalArrangement =
                                    Arrangement.spacedBy(6.dp),
                            ) {
                                row.forEach { (code, name) ->
                                    NovaChip(
                                        label = name,
                                        selected =
                                            refs.subtitleLanguage == code,
                                        modifier = Modifier.weight(1f),
                                        fillWidth = true,
                                    ) {
                                        refs.subtitleLanguage = code
                                        refs.saveSession {
                                            it.copy(
                                                subtitleLanguage = code,
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    Text(
                        "Subtitle size: ${refs.subtitleSizeSp}sp · " +
                            "delay: " +
                            PlaybackRecovery.subtitleDelayLabel(
                                refs.subtitleDelayMs
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NovaChip(
                            label = "Size -", selected = false,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        ) {
                            refs.subtitleSizeSp = (refs.subtitleSizeSp - 2).coerceAtLeast(12)
                            refs.saveSession { it.copy(subtitleSizeSp = refs.subtitleSizeSp) }
                        }
                        NovaChip(
                            label = "Size +", selected = false,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        ) {
                            refs.subtitleSizeSp = (refs.subtitleSizeSp + 2).coerceAtMost(32)
                            refs.saveSession { it.copy(subtitleSizeSp = refs.subtitleSizeSp) }
                        }
                        NovaChip(
                            label = "Delay -", selected = false,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        ) {
                            refs.setSubtitleDelay(refs.subtitleDelayMs - 250L)
                        }
                        NovaChip(
                            label = "Delay +", selected = false,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        ) {
                            refs.setSubtitleDelay(refs.subtitleDelayMs + 250L)
                        }
                    }
                    GradientButton(
                        text = if (refs.subtitleBusy) {
                            "Searching…"
                        } else {
                            "Search subtitles"
                        },
                        icon = Icons.Filled.Search,
                        enabled = !refs.subtitleBusy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            refs.subtitleBusy = true
                            refs.subtitleStatus = "Searching…"
                            refs.subtitleResults = emptyList()
                            refs.playerScope.launch {
                                runCatching {
                                    val episode = refs.request.episodes
                                        .getOrNull(refs.request.episodeIndex)
                                    val item = StreamItem(
                                        id = refs.request.seriesId.ifBlank {
                                            refs.request.itemId
                                        },
                                        name = refs.request.seriesName.ifBlank {
                                            refs.request.title.substringBefore(" —")
                                        },
                                        icon = refs.request.icon,
                                        type = refs.request.type,
                                        releaseDate = refs.request.seriesReleaseDate,
                                    )
                                    val imdbId = runCatching {
                                        ImdbRatings.ensureImdbId(item)
                                    }.getOrNull()
                                    SubtitleSearch.search(
                                        title = item.name,
                                        language = refs.subtitleLanguage,
                                        imdbId = imdbId,
                                        season = episode?.season,
                                        episode = episode?.episodeNum,
                                        year = com.neo.novastream
                                            .data.CatalogQuery
                                            .yearOf(item),
                                    )
                                }.onSuccess { results ->
                                    refs.subtitleResults = results
                                    refs.subtitleStatus = if (results.isEmpty()) {
                                        "No subtitles found for this title/language."
                                    } else {
                                        "${results.size} subtitles found"
                                    }
                                }.onFailure { error ->
                                    refs.subtitleStatus =
                                        "Search failed: ${error.message ?: "network"}"
                                }
                                refs.subtitleBusy = false
                            }
                        },
                    )
                    if (refs.subtitleStatus.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            refs.subtitleStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = NovaColors.TextSecondary,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    refs.subtitleResults.forEach { result ->
                        val isApplied = refs.externalActive &&
                            refs.appliedSubtitleUri.isNotBlank() &&
                                result.downloadUrl == refs.lastSubtitleUrl
                        val isRetained = !refs.externalActive &&
                            refs.appliedSubtitleUri.isNotBlank() &&
                            result.downloadUrl == refs.lastSubtitleUrl
                        SheetOption(
                            label = result.label,
                            subtitle = when {
                                isApplied -> "Selected · now showing"
                                isRetained ->
                                    "Downloaded · tap to show again"
                                else -> ""
                            },
                            icon = Icons.Filled.ClosedCaption,
                            selected = isApplied,
                            enabled = !refs.subtitleBusy,
                        ) {
                            refs.subtitleBusy = true
                            refs.subtitleStatus = "Downloading…"
                            refs.playerScope.launch {
                                val applied = refs.applyOnlineSubtitle(result)
                                if (applied) {
                                    refs.gestureHint = "Subtitle applied"
                                    refs.showSubtitleSearch = false
                                } else {
                                    refs.subtitleStatus =
                                        "Download failed — check " +
                                            "your connection and retry"
                                }
                                refs.subtitleBusy = false
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { refs.showSubtitleSearch = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }
}

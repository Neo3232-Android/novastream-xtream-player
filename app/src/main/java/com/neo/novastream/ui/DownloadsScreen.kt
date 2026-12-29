package com.neo.novastream.ui

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.material.icons.filled.Description
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neo.novastream.R
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.ArtSlot
import com.neo.novastream.data.MediaDownloads
import com.neo.novastream.data.BackupPreview
import com.neo.novastream.data.DownloadStorage
import com.neo.novastream.data.NetworkGate
import com.neo.novastream.data.CastMember
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.Catchup
import com.neo.novastream.data.Visibility
import com.neo.novastream.data.BufferProfile
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.DownloadGroups
import com.neo.novastream.data.DownloadPacks
import com.neo.novastream.data.Episode
import com.neo.novastream.data.EpisodeTitles
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.Profile
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.SeriesPlay
import com.neo.novastream.data.StartSection
import com.neo.novastream.data.StreamFormat
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.LoginDiagnostic
import com.neo.novastream.data.LoginDiagnostics
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.MediumLater
import com.neo.novastream.data.Taste
import com.neo.novastream.data.LoginHtmlException
import com.neo.novastream.data.TmdbCast
import com.neo.novastream.data.TmdbRatings
import com.neo.novastream.data.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- Detail

/** Exact offline-resume clock for the compact download cards. */
internal fun downloadResumeLabel(entry: DownloadEntry): String {
    val pos = entry.resumePositionMs
    if (pos <= 0L) return ""
    if (entry.resumeDurationMs > 0 &&
        pos > entry.resumeDurationMs * 0.95
    ) {
        return ""
    }
    val totalSeconds = pos / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

/**
 * Downloaded episode card, variant A "Play circle only"
 * (Mohammed approved 2026-12-20): same pieces as the detail
 * EpisodeRow — 104x64 thumb, E badge + full gradient title,
 * gradient meta pill, description slot — with a Play circle
 * only on the right (no download icon) and Share / Export /
 * Delete pills below. Watched check shows only when the episode
 * is really watched. States: downloading progress + Pause,
 * paused Resume, failed Retry, missing file Delete only.
 */
/**
 * 48dp touch target around the unchanged 40dp gradient
 * circle (audit1 #43), with button role + label.
 */
@Composable
private fun DownloadCircleButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .semantics {
                contentDescription = label
                role = Role.Button
            }
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    NovaColors.accentGradientDiagonalContrastSafe,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = Color.White,
            )
        }
    }
}

@Composable
internal fun DownloadedEpisodeCard(
    entry: DownloadEntry,
    fallbackPoster: String,
    cachedEpisode: Episode?,
    watched: Boolean,
    status: Int,
    progress: Int,
    detail: String,
    playable: Boolean,
    missing: Boolean,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    // Bundled-subtitle retry (integration K): shown only
    // when the configured subtitle language is missing.
    subtitleMissing: Boolean = false,
    subtitleRetrying: Boolean = false,
    onRetrySubtitle: () -> Unit = {},
) {
    val (season, episodeNum) = DownloadGroups.seasonEpisode(entry)
    val downloading = status == DownloadManager.STATUS_RUNNING ||
        status == DownloadManager.STATUS_PENDING
    val paused = status == DownloadManager.STATUS_PAUSED
    val failed = status == DownloadManager.STATUS_FAILED
    val meta = remember(
        season, status, progress, detail, entry.createdAt, missing,
    ) {
        listOf(
            if (season > 0) "S$season" else "",
            when {
                missing -> L10n.t("File missing")
                playable -> L10n.t("Downloaded")
                downloading -> L10n.t("Downloading $progress%")
                paused -> L10n.t("Paused")
                failed -> L10n.t("Failed")
                else -> L10n.t("Download")
            },
            detail,
            if (entry.createdAt > 0) {
L10n.date(entry.createdAt)
            } else "",
        ).filter { it.isNotBlank() }.joinToString(" · ")
    }
    GlassCard(
        onClick = if (playable) onPlay else null,
        pressScale = 0.955f,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(10.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.Top) {
                Box {
                    // Batch 4/6: same one-URL still decision
                    // as detail episodes (own still, else
                    // series-record backdrop/poster).
                    EpisodeStillImage(
                        seriesItem =
                            com.neo.novastream.data.StreamItem(
                                id = entry.itemId,
                                name = entry.title,
                                icon = entry.poster
                                    .ifBlank { fallbackPoster },
                                type = ContentType.SERIES,
                                canonicalId = entry.canonicalId,
                                releaseDate =
                                    if (entry.releaseYear > 0) {
                                        entry.releaseYear.toString()
                                    } else "",
                            ),
                        episodeIcon = cachedEpisode?.icon.orEmpty(),
                        season = season,
                        episodeNum = episodeNum,
                        title = entry.title,
                        modifier = Modifier
                            .size(width = 104.dp, height = 64.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                    if (watched) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(4.dp)
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(NovaColors.accentGradient)
                                .semantics {
                                    contentDescription = L10n.t("Watched")
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    // Arabic-subtitle + exact-resume pills ride
                    // on the thumb (same black pill as the grid
                    // badge) so the compact card never grows.
                    val resumeLabel = downloadResumeLabel(entry)
                    val hasArabic = entry.subtitles.any {
                        it.language.equals("ar", ignoreCase = true)
                    }
                    if (resumeLabel.isNotBlank() || hasArabic) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(4.dp),
                            horizontalArrangement =
                                Arrangement.spacedBy(4.dp),
                        ) {
                            if (resumeLabel.isNotBlank()) {
                                Text(
                                    resumeLabel,
                                    color = Color.White,
                                    style = MaterialTheme.typography
                                        .labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            Color.Black.copy(alpha = 0.55f),
                                        )
                                        .semantics {
                                            contentDescription =
                                                L10n.t("Exact resume") +
                                                    " " + resumeLabel
                                        }
                                        .padding(
                                            horizontal = 6.dp,
                                            vertical = 2.dp,
                                        ),
                                )
                            }
                            if (hasArabic) {
                                Text(L10n.t("AR"),
                                    color = Color.White,
                                    style = MaterialTheme.typography
                                        .labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            Color.Black.copy(alpha = 0.55f),
                                        )
                                        .semantics {
                                            contentDescription =
                                                L10n.t("Arabic subtitles")
                                        }
                                        .padding(
                                            horizontal = 6.dp,
                                            vertical = 2.dp,
                                        ),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    if (episodeNum > 0) {
                        EpisodeTitleText(
                            DownloadGroups.episodeName(entry),
                            episodeNum,
                        )
                    } else {
                        Text(
                            DownloadGroups.episodeName(entry),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .wrapContentWidth()
                            .clip(RoundedCornerShape(50))
                            .border(
                                width = 1.dp,
                                brush = Brush.horizontalGradient(
                                    listOf(
                                        Color(0xFFFF5CA8),
                                        Color(0xFFB388FF),
                                        Color(0xFF4DD8FF),
                                    ),
                                ),
                                shape = RoundedCornerShape(50),
                            )
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            meta,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                brush = Brush.horizontalGradient(
                                    listOf(
                                        Color(0xFFFF5CA8),
                                        Color(0xFFB388FF),
                                        Color(0xFF4DD8FF),
                                    ),
                                ),
                            ),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Visible,
                            textAlign = androidx.compose.ui.text
                                .style.TextAlign.Center,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                when {
                    playable -> DownloadCircleButton(
                        label = L10n.t("Play episode"),
                        icon = Icons.Filled.PlayArrow,
                        onClick = onPlay,
                    )
                    downloading -> Box(
                        modifier = Modifier.size(40.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            progress = { progress / 100f },
                            modifier = Modifier.size(40.dp),
                            color = NovaColors.Magenta,
                            trackColor = NovaColors.Magenta
                                .copy(alpha = 0.2f),
                        )
                        Text(
                            L10n.digits(progress) +
                                if (L10n.arabic) "٪" else "%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    paused -> DownloadCircleButton(
                        label = L10n.t("Resume download"),
                        icon = Icons.Filled.PlayArrow,
                        onClick = onResume,
                    )
                    failed -> DownloadCircleButton(
                        label = L10n.t("Retry download"),
                        icon = Icons.Filled.Refresh,
                        onClick = onRetry,
                    )
                }
            }
            if (downloading) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = NovaColors.Magenta,
                )
            }
            val plot = cachedEpisode?.plot.orEmpty()
            Text(
                if (plot.isNotBlank()) {
                    remember(cachedEpisode?.id, plot) {
                        episodeSummary(plot).text
                    }
                } else if (missing) {
                    "This file is missing from your device. " +
                        "Delete it to remove this entry."
                } else {
                    "Saved on your device and ready to play " +
                        "offline, even without a connection."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    missing -> GlassButton(
                        text = L10n.t("Delete"),
                        icon = Icons.Filled.Delete,
                        small = true,
                        onClick = onDelete,
                        modifier = Modifier.weight(1f),
                    )
                    playable -> {
                        GlassButton(
                            text = L10n.t("Share"),
                            icon = Icons.Filled.Share,
                            small = true,
                            onClick = onShare,
                            modifier = Modifier.weight(1f),
                        )
                        GlassButton(
                            text = L10n.t("Export"),
                            icon = Icons.Filled.Folder,
                            small = true,
                            onClick = onExport,
                            modifier = Modifier.weight(1f),
                        )
                        GlassButton(
                            text = L10n.t("Delete"),
                            icon = Icons.Filled.Delete,
                            small = true,
                            onClick = onDelete,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    downloading -> {
                        GlassButton(
                            text = L10n.t("Pause"),
                            icon = Icons.Filled.Pause,
                            small = true,
                            onClick = onPause,
                            modifier = Modifier.weight(1f),
                        )
                        GlassButton(
                            text = L10n.t("Delete"),
                            icon = Icons.Filled.Delete,
                            small = true,
                            onClick = onDelete,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    paused -> {
                        GlassButton(
                            text = L10n.t("Resume"),
                            icon = Icons.Filled.PlayArrow,
                            small = true,
                            onClick = onResume,
                            modifier = Modifier.weight(1f),
                        )
                        GlassButton(
                            text = L10n.t("Delete"),
                            icon = Icons.Filled.Delete,
                            small = true,
                            onClick = onDelete,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    failed -> {
                        GlassButton(
                            text = L10n.t("Retry"),
                            icon = Icons.Filled.Refresh,
                            small = true,
                            onClick = onRetry,
                            modifier = Modifier.weight(1f),
                        )
                        GlassButton(
                            text = L10n.t("Delete"),
                            icon = Icons.Filled.Delete,
                            small = true,
                            onClick = onDelete,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    else -> GlassButton(
                        text = L10n.t("Delete"),
                        icon = Icons.Filled.Delete,
                        small = true,
                        onClick = onDelete,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (subtitleMissing && playable) {
                Spacer(Modifier.height(8.dp))
                GlassButton(
                    text = if (subtitleRetrying) {
                        L10n.t("Searching subtitles…")
                    } else {
                        L10n.t("Retry subtitles")
                    },
                    icon = Icons.Filled.Refresh,
                    small = true,
                    compact = true,
                    enabled = !subtitleRetrying,
                    onClick = onRetrySubtitle,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
fun DownloadsScreen(vm: AppViewModel, state: DownloadsSlice, filterType: ContentType? = null, onPlay: (PlayRequest) -> Unit = {}) {
    val context = LocalContext.current
    // Hot downloads slice collected at this leaf only.
    val downloadsState by vm.downloadsState.collectAsStateWithLifecycle()
    val progressState by vm.progressState.collectAsStateWithLifecycle()
    // downloadId -> (status, progress%, speedText)
    var statuses by remember {
        mutableStateOf<Map<Long, Triple<Int, Int, String>>>(emptyMap())
    }
    // Playable ids computed in the IO poll (v1.2.217):
    // vm.downloadFile() in composition did file stat +
    // DownloadManager IPC per visible entry per recomposition.
    var playableIds by remember {
        mutableStateOf<Set<Long>>(emptySet())
    }
    val downloadsListState =
        androidx.compose.foundation.lazy.rememberLazyListState()
    val downloadsGridState = androidx.compose.foundation.lazy
        .grid.rememberLazyGridState()
    LaunchedEffect(downloadsListState, downloadsGridState) {
        androidx.compose.runtime.snapshotFlow {
            downloadsListState.isScrollInProgress ||
                downloadsGridState.isScrollInProgress
        }.collect { ScrollGate.setSource("downloads", it) }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { ScrollGate.setSource("downloads", false) }
    }
    val prevSamples = remember { mutableMapOf<Long, Pair<Long, Long>>() }
    // Status polling runs only while a download is active (see
    // below); tapping Retry on a failed entry reuses its id, so
    // visibleDownloads may not change when it restarts. This
    // deadline wakes the poller and keeps it polling briefly
    // until the restarted download registers as active (the
    // retry first re-fetches the title/episode async).
    var retryPollUntil by remember { mutableStateOf(0L) }
    var pendingDelete by remember { mutableStateOf<DownloadEntry?>(null) }
    var subtitleRetryingIds by remember {
        mutableStateOf<Set<Long>>(emptySet())
    }
    fun retrySubtitle(entry: DownloadEntry) {
        if (entry.downloadId in subtitleRetryingIds) return
        subtitleRetryingIds = subtitleRetryingIds + entry.downloadId
        vm.retryDownloadSubtitle(entry) { ok ->
            subtitleRetryingIds =
                subtitleRetryingIds - entry.downloadId
            NovaToast.makeText(
                context,
                if (ok) {
                    L10n.t("Subtitles added")
                } else {
                    L10n.t("No subtitles found")
                },
                NovaToast.LENGTH_SHORT,
            ).show()
        }
    }
    // Bulk actions awaiting confirmation: entries + scope label.
    var pendingStopAll by remember {
        mutableStateOf<Pair<List<DownloadEntry>, String>?>(null)
    }
    var pendingDeleteAll by remember {
        mutableStateOf<Pair<List<DownloadEntry>, String>?>(null)
    }
    val visibleDownloads = remember(
        downloadsState.downloads, state.activeProfileId, state.itemIndex,
        state.settings.parentalEnabled, state.adultUnlocked,
        state.hiddenCategories, state.activeViewerId,
        state.viewerProfiles, filterType,
    ) {
        Visibility.visibleDownloads(
            downloadsState.downloads, state.activeProfileId, state.itemIndex,
            adultHidden(state), hiddenKeys(state),
        ).filter { filterType == null || it.type == filterType }
    }
    // Batch D storage summary (total / free / orphans), scanned
    // off-main whenever the download list changes.
    val downloadsScope = rememberCoroutineScope()
    var storageSummary by remember {
        mutableStateOf<DownloadStorage.StorageSummary?>(null)
    }
    LaunchedEffect(downloadsState.downloads) {
        storageSummary = vm.downloadStorageSummary()
    }
    var pendingExport by remember { mutableStateOf<DownloadEntry?>(null) }
    val exportDownloadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("video/*")
    ) { uri ->
        val entry = pendingExport
        pendingExport = null
        if (uri != null && entry != null) {
            downloadsScope.launch {
                val ok = vm.exportDownload(entry, uri)
                NovaToast.makeText(
                    context,
                    if (ok) "Download exported" else "Export failed",
                    NovaToast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    LaunchedEffect(visibleDownloads, retryPollUntil) {
        var firstPoll = true
        while (true) {
            val polled = withContext(Dispatchers.IO) {
                val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                visibleDownloads.associate { entry ->
                    if (entry.downloadId < 0) {
                        // In-app segmented download (negative id).
                        val own = MediaDownloads.progress.value[entry.downloadId]
                        val file = vm.downloadFile(entry)
                        // SAF-folder downloads have no app file;
                        // their known size proves completion.
                        val knownSize = vm.downloadSizeBytes(entry)
                        val status = when {
                            own?.state == "paused" ->
                                DownloadManager.STATUS_PAUSED
                            own?.state == "queued" ||
                                own?.state == "waiting" ->
                                DownloadManager.STATUS_PENDING
                            own?.state == "running" ->
                                DownloadManager.STATUS_RUNNING
                            own?.state == "done" || file != null ||
                                (entry.storageUri.isNotBlank() &&
                                    knownSize > 0) ->
                                DownloadManager.STATUS_SUCCESSFUL
                            // "stopped" (Stop all) and "failed" both
                            // surface as failed so Retry shows.
                            else -> DownloadManager.STATUS_FAILED
                        }
                        val total = own?.totalBytes?.takeIf { it > 0 }
                            ?: knownSize
                        val doneBytes = own?.doneBytes?.takeIf { it > 0 }
                            ?: knownSize
                        val progress = if (total > 0) {
                            ((doneBytes * 100) / total).toInt()
                        } else 0
                        val now = System.currentTimeMillis()
                        val prev = prevSamples[entry.downloadId]
                        val speed = if (prev != null) {
                            CatalogQuery.downloadSpeedBps(
                                prev.first, prev.second, doneBytes, now,
                            )
                        } else 0L
                        prevSamples[entry.downloadId] = doneBytes to now
                        fun mb(bytes: Long) = "%.1f MB".format(
                            java.util.Locale.US, bytes / 1_048_576.0
                        )
                        val detail = when {
                            status == DownloadManager.STATUS_RUNNING &&
                                total > 0 ->
                                "${mb(doneBytes)} / ${mb(total)}" +
                                    if (speed > 0) {
                                        " · %.1f MB/s".format(
                                            java.util.Locale.US,
                                            speed / 1_048_576.0,
                                        )
                                    } else ""
                            status == DownloadManager.STATUS_SUCCESSFUL &&
                                total > 0 -> mb(total)
                            else -> ""
                        }
                        return@associate entry.downloadId to
                            Triple(status, progress, detail)
                    }
                    val cursor = runCatching {
                        dm.query(
                            DownloadManager.Query().setFilterById(entry.downloadId)
                        )
                    }.getOrNull()
                    var status = -1
                    var progress = 0
                    var detail = ""
                    cursor?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        status = cursor.getInt(
                            cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                        )
                        val total = cursor.getLong(
                            cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                        )
                        val done = cursor.getLong(
                            cursor.getColumnIndexOrThrow(
                                DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR
                            )
                        )
                        progress = if (total > 0) ((done * 100) / total).toInt() else 0
                        val now = System.currentTimeMillis()
                        val prev = prevSamples[entry.downloadId]
                        val speed = if (prev != null) {
                            CatalogQuery.downloadSpeedBps(prev.first, prev.second, done, now)
                        } else 0L
                        prevSamples[entry.downloadId] = done to now
                        fun mb(bytes: Long) = "%.1f MB".format(
                            java.util.Locale.US, bytes / 1_048_576.0
                        )
                        detail = when {
                            status == DownloadManager.STATUS_RUNNING && total > 0 ->
                                "${mb(done)} / ${mb(total)}" +
                                    if (speed > 0) {
                                        " · %.1f MB/s".format(
                                            java.util.Locale.US, speed / 1_048_576.0
                                        )
                                    } else ""
                            status == DownloadManager.STATUS_SUCCESSFUL && total > 0 ->
                                mb(total)
                            else -> ""
                        }
                    }
                    }
                    entry.downloadId to Triple(status, progress, detail)
                }
            }
            // Batch 4 (audit #16): the playable-file stat
            // sweep ran on every 1.5s poll. It only matters
            // when an entry first reaches SUCCESSFUL (or on
            // the first poll / list change, which restarts
            // this effect): stat then, not every tick. The
            // progress poll itself already stops when
            // nothing is active and state writes are
            // change-gated.
            val newlySuccessful = polled.any { (id, triple) ->
                triple.first == DownloadManager.STATUS_SUCCESSFUL &&
                    statuses[id]?.first !=
                    DownloadManager.STATUS_SUCCESSFUL
            }
            if (statuses != polled) statuses = polled
            if (newlySuccessful || firstPoll) {
                val playable = withContext(Dispatchers.IO) {
                    visibleDownloads.filter { entry ->
                        entry.storageUri.isNotBlank() ||
                            vm.downloadFile(entry) != null
                    }.map { it.downloadId }.toSet()
                }
                if (playableIds != playable) playableIds = playable
            }
            firstPoll = false
            // Poll only while something is actually downloading
            // (perf pass): this loop used to query DownloadManager
            // + stat files every 1.5s for as long as the screen
            // was open, even with every download finished/failed
            // or none at all. One poll always runs on entry (and
            // whenever the entry list changes, e.g. a new or
            // completed download), then it stops until the list
            // changes or Retry wakes it. Paused counts as active
            // so Resume — here or from the notification — is
            // picked up without leaving the screen.
            val anyActive = polled.values.any { (status, _, _) ->
                status == DownloadManager.STATUS_RUNNING ||
                    status == DownloadManager.STATUS_PENDING ||
                    status == DownloadManager.STATUS_PAUSED
            } || visibleDownloads.any { entry ->
                entry.downloadId < 0 &&
                    MediaDownloads.isActive(entry.downloadId)
            }
            if (!anyActive &&
                System.currentTimeMillis() >= retryPollUntil
            ) {
                break
            }
            delay(1500)
        }
    }

    // Grouped by title (v1.2.23): poster cards like Movies/Series;
    // tap opens a title-details style page to pick an episode.
    val groups = remember(visibleDownloads, state.itemIndex) {
        DownloadGroups.group(visibleDownloads) { entry ->
            state.itemIndex["${entry.type}_${entry.itemId}"]?.icon.orEmpty()
        }
    }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    val selected = groups.firstOrNull { it.key == selectedKey }
    BackHandler(enabled = selected != null) { selectedKey = null }

    fun statusText(entry: DownloadEntry): String {
        val (status, progress, detail) =
            statuses[entry.downloadId] ?: Triple(-1, 0, "")
        val missing = status == DownloadManager.STATUS_SUCCESSFUL &&
            entry.downloadId !in playableIds
        val ownMessage = MediaDownloads.progress.value[entry.downloadId]
            ?.message?.ifBlank { null }
        val base = when (status) {
            DownloadManager.STATUS_SUCCESSFUL ->
                (if (missing) L10n.t("File missing — delete to remove")
                else L10n.t("Downloaded — tap to play offline")) +
                    if (detail.isNotBlank()) " · $detail" else ""
            DownloadManager.STATUS_RUNNING ->
                L10n.t("Downloading… $progress%") +
                    if (detail.isNotBlank()) " · $detail" else ""
            DownloadManager.STATUS_PENDING ->
                ownMessage?.let { L10n.t(it) } ?: L10n.t("Waiting…")
            DownloadManager.STATUS_PAUSED ->
                ownMessage?.let { L10n.t(it) } ?: L10n.t("Paused")
            DownloadManager.STATUS_FAILED ->
                MediaDownloads.progress.value[entry.downloadId]
                    ?.message?.ifBlank { null }?.let { L10n.t(it) }
                    ?: L10n.t("Failed — tap Retry to resume")
            else -> L10n.t("Unknown status")
        }
        val resumeLabel = downloadResumeLabel(entry)
        return base +
            if (entry.subtitles.any {
                    it.language.equals("ar", ignoreCase = true)
                }
            ) {
                " \u00b7 " + L10n.t("Arabic subtitles")
            } else {
                ""
            } + if (resumeLabel.isNotBlank()) {
                " \u00b7 " + L10n.t("Exact resume") +
                    " " + resumeLabel
            } else {
                ""
            }
    }

    // Queued/active entries in a scope, for Stop-all counts.
    // MediaDownloads is checked directly so the button is right
    // even before the first status poll lands.
    fun activeEntries(entries: List<DownloadEntry>): List<DownloadEntry> =
        entries.filter { entry ->
            if (entry.downloadId < 0) {
                MediaDownloads.isActive(entry.downloadId)
            } else {
                statuses[entry.downloadId]?.first in setOf(
                    DownloadManager.STATUS_PENDING,
                    DownloadManager.STATUS_RUNNING,
                    DownloadManager.STATUS_PAUSED,
                )
            }
        }

    if (selected != null) {
        val catalogItem = state.itemIndex["${selected.type}_${selected.itemId}"]
        val heroItem = catalogItem ?: StreamItem(
            id = selected.itemId,
            name = selected.title,
            type = selected.type,
            icon = selected.poster,
        )
        val watchedEpisodeSet = remember(
            progressState.history, state.activeProfileId,
            selected.itemId,
        ) {
            MediumLater.watchedEpisodes(
                progressState.history,
                state.activeProfileId,
                selected.itemId,
            )
        }
        val cachedEpisodeByKey = remember(selected.key, heroItem.id) {
            val episodes = vm.cachedSeriesDetail(heroItem)
                ?.episodes.orEmpty()
            episodes.associateBy { it.id } to
                episodes.associateBy { it.season to it.episodeNum }
        }
        LazyColumn(
            state = downloadsListState,
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "__dl_hero", contentType = "hero") {
                DetailHero(detail = heroItem, onBack = { selectedKey = null })
            }
            item {
                Text(
                    if (selected.type == ContentType.SERIES) {
                        "${selected.entries.size} downloaded episode" +
                            if (selected.entries.size == 1) "" else "s"
                    } else {
                        "Downloaded movie"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            item {
                val active = activeEntries(selected.entries)
                val isSeries = selected.type == ContentType.SERIES
                DownloadBulkActions(
                    stopLabel = if (active.isNotEmpty()) {
                        if (isSeries) {
                            "Stop all eps (${active.size})"
                        } else {
                            "Stop download"
                        }
                    } else {
                        null
                    },
                    deleteLabel = if (selected.entries.isNotEmpty()) {
                        if (isSeries) {
                            "Delete all eps (${selected.entries.size})"
                        } else {
                            "Delete download"
                        }
                    } else {
                        null
                    },
                    onStopAll = {
                        pendingStopAll = active to
                            if (isSeries) {
                                "${active.size} episode download" +
                                    if (active.size == 1) "" else "s"
                            } else {
                                "this download"
                            }
                    },
                    onDeleteAll = {
                        pendingDeleteAll = selected.entries to
                            if (isSeries) {
                                "all ${selected.entries.size} downloaded " +
                                    "episode" +
                                    if (selected.entries.size == 1) "" else "s"
                            } else {
                                "this downloaded movie"
                            }
                    },
                    modifier = Modifier.padding(
                        horizontal = 20.dp, vertical = 8.dp,
                    ),
                )
            }
            // Episode-pack progress + pause/resume (v1.2.226):
            // one compact row per unfinished pack, above the
            // episode cards; finished packs show nothing.
            val packs = selected.entries
                .filter { it.packId.isNotBlank() }
                .groupBy { it.packId }
                .values
                .filter { pack ->
                    DownloadPacks.packProgress(pack, playableIds)
                        .let { (done, total) -> done < total }
                }
            items(
                packs,
                key = { "pack_" + it.first().packId },
                contentType = { "pack" },
            ) { pack ->
                val packId = pack.first().packId
                val (done, total) =
                    DownloadPacks.packProgress(pack, playableIds)
                val packActive = pack.any { entry ->
                    statuses[entry.downloadId]?.first in setOf(
                        DownloadManager.STATUS_RUNNING,
                        DownloadManager.STATUS_PENDING,
                    ) || (entry.downloadId < 0 &&
                        MediaDownloads.isActive(entry.downloadId) &&
                        !entry.paused)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            L10n.t("Download pack") +
                                " \u00b7 $done/$total",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = {
                                if (total > 0) {
                                    done.toFloat() / total
                                } else {
                                    0f
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            color = NovaColors.Magenta,
                        )
                    }
                    if (packActive) {
                        GlassButton(
                            text = L10n.t("Pause"),
                            icon = Icons.Filled.Pause,
                            small = true,
                            compact = true,
                            onClick = { vm.pauseDownloadPack(packId) },
                        )
                    } else {
                        GlassButton(
                            text = L10n.t("Resume"),
                            icon = Icons.Filled.PlayArrow,
                            small = true,
                            compact = true,
                            onClick = {
                                retryPollUntil =
                                    System.currentTimeMillis() + 30_000
                                vm.resumeDownloadPack(packId)
                            },
                        )
                    }
                }
            }
            items(selected.entries, key = { it.downloadId }, contentType = { "download" }) { entry ->
                val (status, progress, detail) =
                    statuses[entry.downloadId] ?: Triple(-1, 0, "")
                val playable = status == DownloadManager.STATUS_SUCCESSFUL &&
                    entry.downloadId in playableIds
                if (selected.type == ContentType.SERIES) {
                    val cachedEpisode =
                        cachedEpisodeByKey.first[entry.episodeId]
                            ?: cachedEpisodeByKey.second[
                                DownloadGroups.seasonEpisode(entry)
                            ]
                    val watched =
                        DownloadGroups.seasonEpisode(entry) in
                            watchedEpisodeSet
                    DownloadedEpisodeCard(
                        entry = entry,
                        fallbackPoster = selected.poster,
                        cachedEpisode = cachedEpisode,
                        watched = watched,
                        status = status,
                        progress = progress,
                        detail = detail,
                        playable = playable,
                        missing = status ==
                            DownloadManager.STATUS_SUCCESSFUL &&
                            !playable,
                        onPlay = {
                            vm.downloadPlayRequest(
                                entry, selected.entries,
                            )?.let(onPlay)
                        },
                        onShare = {
                            if (!vm.shareDownload(entry)) {
                                NovaToast.makeText(
                                    context,
                                    "Couldn't share this download",
                                    NovaToast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        onExport = {
                            pendingExport = entry
                            exportDownloadLauncher.launch(entry.fileName)
                        },
                        onDelete = { pendingDelete = entry },
                        onPause = { vm.pauseDownload(entry) },
                        onResume = { vm.resumeDownload(entry) },
                        onRetry = {
                            retryPollUntil =
                                System.currentTimeMillis() + 30_000
                            vm.retryDownload(entry) { started ->
                                NovaToast.makeText(
                                    context,
                                    if (started) {
                                        "Resuming download…"
                                    } else {
                                        "Couldn't resume — title " +
                                            "not in your catalog"
                                    },
                                    NovaToast.LENGTH_LONG,
                                ).show()
                            }
                        },
                        subtitleMissing = DownloadsViewModel
                            .needsSubtitle(
                                entry,
                                state.settings
                                    .downloadSubtitleLanguage,
                            ),
                        subtitleRetrying = entry.downloadId in
                            subtitleRetryingIds,
                        onRetrySubtitle = { retrySubtitle(entry) },
                    )
                } else GlassCard(
                    onClick = {
                        if (playable) vm.downloadPlayRequest(entry, selected.entries)?.let(onPlay)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    cornerRadius = 20.dp,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Batch 3/6: record art, reserved
                        // 2:3 thumb at the same 64dp width.
                        ArtImage(
                            item = heroItem.copy(
                                name = entry.title,
                                icon = entry.poster
                                    .ifBlank { selected.poster },
                                type = entry.type,
                            ),
                            slot = ArtSlot.POSTER_THUMB,
                            title = entry.title,
                            compact = true,
                            modifier = Modifier
                                .width(64.dp)
                                .clip(RoundedCornerShape(14.dp)),
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                listOfNotNull(
                                    DownloadGroups.episodeLabel(entry),
                                    DownloadGroups.episodeName(entry),
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                statusText(entry),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (entry.createdAt > 0) {
                                Text(
L10n.date(entry.createdAt),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (status == DownloadManager.STATUS_RUNNING) {
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { progress / 100f },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        if (status == DownloadManager.STATUS_FAILED) {
                            GlassButton(text = L10n.t("Retry"), small = true, compact = true, onClick = {
                                retryPollUntil =
                                    System.currentTimeMillis() + 30_000
                                vm.retryDownload(entry) { started ->
                                    NovaToast.makeText(
                                        context,
                                        if (started) {
                                            "Resuming download…"
                                        } else {
                                            "Couldn't resume — title " +
                                                "not in your catalog"
                                        },
                                        NovaToast.LENGTH_LONG,
                                    ).show()
                                }
                            })
                        }
                        // Batch D: pause/resume in place; share /
                        // export finished files.
                        if (entry.downloadId < 0 &&
                            (status == DownloadManager.STATUS_RUNNING ||
                                status == DownloadManager.STATUS_PENDING ||
                                status == DownloadManager.STATUS_PAUSED)
                        ) {
                            val paused =
                                status == DownloadManager.STATUS_PAUSED
                            IconButton(onClick = {
                                if (paused) {
                                    vm.resumeDownload(entry)
                                } else {
                                    vm.pauseDownload(entry)
                                }
                            }) {
                                Icon(
                                    if (paused) {
                                        Icons.Filled.PlayArrow
                                    } else {
                                        Icons.Filled.Pause
                                    },
                                    contentDescription = if (paused) {
                                        L10n.t("Resume download")
                                    } else {
                                        L10n.t("Pause download")
                                    },
                                )
                            }
                        }
                        if (playable &&
                            DownloadsViewModel.needsSubtitle(
                                entry,
                                state.settings
                                    .downloadSubtitleLanguage,
                            )
                        ) {
                            IconButton(
                                onClick = { retrySubtitle(entry) },
                                enabled = entry.downloadId !in
                                    subtitleRetryingIds,
                            ) {
                                Icon(
                                    Icons.Filled.Refresh,
                                    contentDescription =
                                        L10n.t("Retry subtitles"),
                                )
                            }
                        }
                        if (playable) {
                            IconButton(onClick = {
                                if (!vm.shareDownload(entry)) {
                                    NovaToast.makeText(
                                        context, "Couldn't share this download",
                                        NovaToast.LENGTH_SHORT,
                                    ).show()
                                }
                            }) {
                                Icon(
                                    Icons.Filled.Share,
                                    contentDescription = L10n.t("Share download"),
                                )
                            }
                            IconButton(onClick = {
                                pendingExport = entry
                                exportDownloadLauncher.launch(entry.fileName)
                            }) {
                                Icon(
                                    Icons.Filled.Folder,
                                    contentDescription = L10n.t("Export download"),
                                )
                            }
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = L10n.t("Play"),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(onClick = { pendingDelete = entry }) {
                            Icon(Icons.Filled.Delete, contentDescription = L10n.t("Delete download"))
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                when (filterType) {
                    ContentType.VOD -> "Movie downloads"
                    ContentType.SERIES -> "Series downloads"
                    else -> "Downloads"
                },
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp),
            )
            // Batch D storage total: finished + partial, free
            // space, chosen folder, orphan cleanup.
            storageSummary?.let { summary ->
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    cornerRadius = 20.dp,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Storage · " +
                                DownloadStorage.formatBytes(summary.totalBytes) +
                                " used by " + summary.downloadCount +
                                if (summary.downloadCount == 1) {
                                    " download"
                                } else {
                                    " downloads"
                                },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        // Storage bar: downloads vs free space.
                        if (summary.freeBytes > 0) {
                            val usedFraction = (
                                summary.totalBytes.toFloat() /
                                    (summary.totalBytes +
                                        summary.freeBytes)
                                        .coerceAtLeast(1L)
                                ).coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        NovaColors.InkCardSoft,
                                    ),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(
                                            usedFraction
                                                .coerceAtLeast(0.02f),
                                        )
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            NovaColors.accentGradient,
                                        ),
                                )
                            }
                        }
                        Text(
                            buildString {
                                append(
                                    DownloadStorage.formatBytes(
                                        summary.finishedBytes,
                                    ) + " finished",
                                )
                                if (summary.partialBytes > 0) {
                                    append(
                                        " · " + DownloadStorage
                                            .formatBytes(
                                                summary.partialBytes,
                                            ) + " partial",
                                    )
                                }
                                if (summary.freeBytes >= 0) {
                                    append(
                                        " · " + DownloadStorage
                                            .formatBytes(summary.freeBytes) +
                                            " free",
                                    )
                                }
                                append(
                                    " · " + state.settings
                                        .downloadFolderName
                                        .ifBlank { "App folder" },
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                        // Approved preview (v1.2.169): Clean up
                        // and Delete all side by side inside the
                        // storage card as low full-row pills —
                        // no giant standalone Delete all bar, no
                        // empty side gaps. Stop all takes the
                        // same equal slot while downloads are
                        // active; a single pill fills the row.
                        val active = activeEntries(visibleDownloads)
                        DownloadBulkActions(
                            cleanupLabel =
                                if (summary.orphanCount > 0) {
                                    "Clean up " +
                                        summary.orphanCount +
                                        " file" +
                                        if (summary.orphanCount == 1) {
                                            ""
                                        } else {
                                            "s"
                                        }
                                } else {
                                    null
                                },
                            onCleanup = {
                                downloadsScope.launch {
                                    val freed = vm.cleanUpOrphans()
                                    storageSummary =
                                        vm.downloadStorageSummary()
                                    NovaToast.makeText(
                                        context,
                                        "Freed " + DownloadStorage
                                            .formatBytes(freed),
                                        NovaToast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            stopLabel = if (active.isNotEmpty()) {
                                "Stop all (${active.size})"
                            } else {
                                null
                            },
                            deleteLabel =
                                if (visibleDownloads.isNotEmpty()) {
                                    "Delete all " +
                                        "(${visibleDownloads.size})"
                                } else {
                                    null
                                },
                            onStopAll = {
                                pendingStopAll = active to
                                    "${active.size} download" +
                                    if (active.size == 1) {
                                        ""
                                    } else {
                                        "s"
                                    }
                            },
                            onDeleteAll = {
                                pendingDeleteAll =
                                    visibleDownloads to
                                        "all ${visibleDownloads.size} " +
                                        "download" +
                                        if (visibleDownloads.size == 1) {
                                            ""
                                        } else {
                                            "s"
                                        }
                            },
                            lowHeight = true,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
            // Storage summary still loading: keep Stop/Delete
            // reachable in the same low row until the card (and
            // its integrated row) appears.
            if (storageSummary == null &&
                visibleDownloads.isNotEmpty()
            ) {
                val active = activeEntries(visibleDownloads)
                DownloadBulkActions(
                    stopLabel = if (active.isNotEmpty()) {
                        "Stop all (${active.size})"
                    } else {
                        null
                    },
                    deleteLabel = "Delete all (${visibleDownloads.size})",
                    onStopAll = {
                        pendingStopAll = active to
                            "${active.size} download" +
                            if (active.size == 1) "" else "s"
                    },
                    onDeleteAll = {
                        pendingDeleteAll = visibleDownloads to
                            "all ${visibleDownloads.size} download" +
                            if (visibleDownloads.size == 1) "" else "s"
                    },
                    lowHeight = true,
                    modifier = Modifier.padding(
                        horizontal = 20.dp, vertical = 4.dp,
                    ),
                )
            }
            if (groups.isEmpty()) {
                EmptyState(
                    "No downloads yet. Use the download button on a movie or episode."
                )
            } else {
                // Entrance gate + cache window (v1.2.308):
                // same Browse pattern; group keys already
                // match card motion keys (type_itemId).
                val downloadsVisibleKeys = remember {
                    mutableStateOf<Set<String>>(emptySet())
                }
                LaunchedEffect(downloadsGridState) {
                    // Key SET, not index range (in-window
                    // insertion would starve entrance gate).
                    androidx.compose.runtime.snapshotFlow {
                        downloadsGridState.layoutInfo
                            .visibleItemsInfo
                            .mapNotNull { it.key as? String }
                            .toSet()
                    }.collect { downloadsVisibleKeys.value = it }
                }
                ColourListEffect(
                    "downloads|" +
                        state.settings.gridColumns,
                    groups.map {
                        "${it.type}|${it.itemId}"
                    },
                    state.settings.gridColumns
                        .coerceIn(2, 6),
                )
                ColourGridGeometryEffect(
                    downloadsGridState,
                    state.settings.gridColumns,
                ) { _, layoutIndex ->
                    ColourGeometryTarget(
                        "downloads|" +
                            state.settings.gridColumns,
                        layoutIndex,
                        state.settings.gridColumns
                            .coerceIn(2, 6),
                    )
                }
                CompositionLocalProvider(
                    com.neo.novastream.ui
                        .LocalEntranceVisibleKeys provides
                        downloadsVisibleKeys,
                ) {
                LazyVerticalGrid(
                    state = downloadsGridState,
                    cacheWindow = androidx.compose.foundation
                        .lazy.layout.LazyLayoutCacheWindow(
                            aheadFraction = 0.5f,
                            behindFraction = 0.25f,
                        ),
                    columns = GridCells.Fixed(
                        state.settings.gridColumns.coerceIn(2, 6)
                    ),
                    contentPadding = PaddingValues(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    gridItemsIndexed(groups, key = { _, it -> it.key }, contentType = { _, _ -> "card" }) { index, group ->
                        val catalogItem =
                            state.itemIndex["${group.type}_${group.itemId}"]
                        val cardItem = catalogItem ?: StreamItem(
                            id = group.itemId,
                            name = group.title,
                            type = group.type,
                            icon = group.poster,
                        )
                        val downloading = group.entries.any {
                            statuses[it.downloadId]?.first ==
                                DownloadManager.STATUS_RUNNING
                        }
                        Box {
                            ItemGridCard(
                                // Batch 3/6: record art.
                                useArtRecord = true,
                                index = index,
                                colorIndex = index,
                                colorSession = "downloads|" +
                                    state.settings.gridColumns,
                                gridColumns = state.settings.gridColumns.coerceIn(2, 6),
                                item = remember(group.key, group.title, group.poster, cardItem) {
                                    cardItem.copy(
                                        name = group.title,
                                        icon = group.poster.ifBlank { cardItem.icon },
                                    )
                                },
                                isFavorite = false,
                                onClick = { selectedKey = group.key },
                                onToggleFavorite = { selectedKey = group.key },
                            )
                            val packBadge = group.entries
                                .filter { it.packId.isNotBlank() }
                                .groupBy { it.packId }
                                .values
                                .firstNotNullOfOrNull { pack ->
                                    DownloadPacks.packProgress(
                                        pack, playableIds,
                                    ).takeIf { (done, total) ->
                                        done < total
                                    }
                                }
                            Text(
                                when {
                                    packBadge != null ->
                                        L10n.t("Download pack") +
                                            " ${packBadge.first}/" +
                                            "${packBadge.second}"
                                    downloading -> L10n.t("Downloading…")
                                    group.type == ContentType.SERIES ->
                                        L10n.episodes(group.entries.size)
                                    else -> L10n.t("Movie")
                                },
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                }
            }
        }
    }
    pendingDelete?.let { entry ->
        NovaDialog(
            onDismissRequest = { pendingDelete = null },
            icon = Icons.Filled.Delete,
            title = "Delete download?",
            subtitle = L10n.t("Downloads"),
            danger = true,
            buttons = {
                GlassButton(
                    text = L10n.t("Cancel"),
                    onClick = { pendingDelete = null },
                    modifier = Modifier.weight(1f), compact = true,
                )
                DangerButton(
                    text = L10n.t("Delete"),
                    icon = Icons.Filled.Delete,
                    onClick = {
                        vm.removeDownload(entry)
                        pendingDelete = null
                    },
                    modifier = Modifier.weight(1.15f),
                )
            },
        ) {
            NovaDialogText(
                "\"${entry.title}\" will be deleted from this device" +
                    " and its space freed."
            )
        }
    }
    pendingStopAll?.let { (entries, scopeLabel) ->
        NovaDialog(
            onDismissRequest = { pendingStopAll = null },
            icon = Icons.Filled.Stop,
            title = "Stop all downloads?",
            subtitle = L10n.t("Downloads"),
            buttons = {
                GlassButton(
                    text = "Keep downloading",
                    onClick = { pendingStopAll = null },
                    modifier = Modifier.weight(1.25f), compact = true,
                )
                GradientButton(
                    text = L10n.t("Stop all"),
                    icon = Icons.Filled.Stop,
                    fitText = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val stopped = vm.stopDownloads(entries)
                        pendingStopAll = null
                        NovaToast.makeText(
                            context,
                            if (stopped > 0) {
                                "Stopped $stopped download" +
                                    if (stopped == 1) "" else "s"
                            } else {
                                "Nothing was downloading"
                            },
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
            },
        ) {
            NovaDialogText(
                "This stops $scopeLabel, including episodes " +
                    "still waiting in the queue. Completed " +
                    "downloads stay, and stopped ones keep " +
                    "their progress — tap Retry to resume."
            )
        }
    }
    pendingDeleteAll?.let { (entries, scopeLabel) ->
        NovaDialog(
            onDismissRequest = { pendingDeleteAll = null },
            icon = Icons.Filled.Delete,
            title = "Delete all downloads?",
            subtitle = "Downloads · frees space",
            danger = true,
            buttons = {
                GlassButton(
                    text = L10n.t("Cancel"),
                    onClick = { pendingDeleteAll = null },
                    modifier = Modifier.weight(1f), compact = true,
                )
                DangerButton(
                    text = L10n.t("Delete all"),
                    icon = Icons.Filled.Delete,
                    modifier = Modifier.weight(1.15f),
                    onClick = {
                        val deleted = vm.deleteDownloads(entries)
                        pendingDeleteAll = null
                        NovaToast.makeText(
                            context,
                            "Deleted $deleted download" +
                                if (deleted == 1) "" else "s",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                )
            },
        ) {
            NovaDialogText(
                "This permanently deletes $scopeLabel from " +
                    "this device and frees the space. Active " +
                    "downloads are stopped first. This can't " +
                    "be undone."
            )
        }
    }
}

// ---------------------------------------------------------------- Settings


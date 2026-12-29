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
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import com.neo.novastream.data.ConnectionBudget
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

@androidx.media3.common.util.UnstableApi
@Composable
fun ItemDetailScreen(
    vm: AppViewModel,
    slice: DetailSlice,
    item: StreamItem,
    siblings: List<StreamItem>,
    onBack: () -> Unit,
    onPlay: (PlayRequest) -> Unit,
    onSearch: (String) -> Unit = {},
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit = { _, _ -> },
    onOpenActor: (CastMember) -> Unit = {},
) {
    val context = LocalContext.current
    // Stable card callbacks (v1.2.135): fresh lambdas per episode/
    // cast/similar card made them non-skippable, so every
    // enrichment state update (photos, cast, episodes landing)
    // recomposed every visible card mid-scroll.
    val onPlayState = androidx.compose.runtime.rememberUpdatedState(onPlay)
    val onOpenActorState =
        androidx.compose.runtime.rememberUpdatedState(onOpenActor)
    val onOpenItemState =
        androidx.compose.runtime.rememberUpdatedState(onOpenItem)
    // Profile+type+id: numeric ids collide across VOD/SERIES and
    // profiles; id-only remembers reused stale detail/episodes.
    val detailStateKey = "${slice.activeProfileId}_${item.type}_${item.id}"
    // Instant description: cached detail (prefetched / previously
    // opened) or catalog plot shows on first frame, no "Loading".
    var detail by remember(detailStateKey) { mutableStateOf(vm.cachedDetail(item) ?: item) }
    var seriesDetail by remember(detailStateKey) { mutableStateOf(vm.cachedSeriesDetail(item)) }
    var seriesError by remember(detailStateKey) { mutableStateOf<String?>(null) }
    var loadingDetail by remember(detailStateKey) {
        mutableStateOf(
            item.type != ContentType.LIVE && detail.plot.isBlank() &&
                vm.cachedSeriesDetail(item) == null
        )
    }
    var similar by remember(detailStateKey) {
        mutableStateOf(vm.cachedSimilar(detail))
    }
    // Cached episodes paint on the first frame, season included
    // (v1.2.133): no waiting for the fetch to pick a season.
    var selectedSeason by remember(detailStateKey) {
        mutableStateOf(seriesDetail?.seasons?.firstOrNull())
    }
    var playPending by remember(detailStateKey) { mutableStateOf(false) }
    val detailScope = rememberCoroutineScope()
    var shortEpg by remember(detailStateKey) { mutableStateOf<List<EpgProgram>>(emptyList()) }
    var fullEpg by remember(detailStateKey) { mutableStateOf<List<EpgProgram>?>(null) }
    var loadingGuide by remember(detailStateKey) { mutableStateOf(false) }
    val isFavorite = vm.isFavorite(detail)
    var showGroups by remember { mutableStateOf(false) }
    var showMoreActions by remember(detailStateKey) { mutableStateOf(false) }
    var showVersions by remember(detailStateKey) { mutableStateOf(false) }
    var showTrailer by remember(detailStateKey) { mutableStateOf(false) }
    var showDownloadPack by remember(detailStateKey) { mutableStateOf(false) }
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    // Batch C: recompute only when taste signals change (a tap on
    // Like/Not for me/Hide), never on enrichment landing.
    LaunchedEffect(detailStateKey, slice.tasteByKey) {
        // More Like This computes ONCE per title (v1.2.133 stutter
        // fix): keying on detail.genre/cast re-ran the matcher over
        // the whole series pool the moment enrichment landed, mid
        // entrance, and swapped the row under the user's scroll.
        // The catalog copy already carries genre/cast for matching.
        // Instant on entry: warmed on card press + idle
        // precompute for Home-visible titles; cache miss computes
        // off-main immediately (never visibly deferred).
        similar = vm.similarFor(detail)
    }
    // NEW EP poster badge clears on entering the detail; exact
    // episode badges inside stay until played.
    LaunchedEffect(detailStateKey) {
        vm.acknowledgeNewEpisodePoster(item)
    }
    LaunchedEffect(item.id) {
        // Description fetch starts immediately (v1.2.34) — no
        // entrance delay. Only cast/preconnect wait for the
        // entrance to settle (v1.2.33 hiccup fix).
        // Preconnect immediately (async HEAD to origin only);
        // cast still waits for the entrance to settle.
        vm.preconnectPlayback(item)
        launch { delay(420); vm.loadTmdbCast(item) }
        // Warm official trailer in background (v1.2.102), but
        // only once entry/scroll/posters settle (v1.2.135): it
        // downloads ~4 MiB of segments and starting 150ms after
        // open competed with episodes/cast/posters for network
        // and CPU during the entrance. Tapping Trailer earlier
        // still resolves on demand exactly as before.
        launch {
            delay(2_500)
            while (ScrollGate.scrolling ||
                com.neo.novastream.data.PosterLoads.shouldYieldNow()
            ) delay(200)
            vm.preloadTrailer(item)
        }
        when (item.type) {
            ContentType.VOD -> {
                detail = vm.fetchVodDetail(item)
                loadingDetail = false
            }
            ContentType.SERIES -> {
                // Instant cached detail first; refreshed/enriched
                // detail swaps in behind it when it lands.
                vm.fetchSeriesDetail(item, onRefreshed = { refreshed ->
                    seriesDetail = refreshed
                    detail = refreshed.item
                    if (selectedSeason == null ||
                        selectedSeason !in refreshed.seasons
                    ) {
                        selectedSeason = refreshed.seasons.firstOrNull()
                    }
                })
                    .onSuccess {
                        seriesDetail = it
                        detail = it.item
                        if (selectedSeason == null ||
                            selectedSeason !in it.seasons
                        ) {
                            selectedSeason = it.seasons.firstOrNull()
                        }
                    }
                    .onFailure {
                        if (seriesDetail == null) {
                            seriesError =
                                it.message ?: "Could not load series"
                        }
                    }
                loadingDetail = false
            }
            ContentType.LIVE -> {
                // No EPG signal in the catalog: don't spend a
                // request proving the guide is empty.
                if (ConnectionBudget.hasEpgData(slice.catalog)) {
                    shortEpg = vm.fetchShortEpg(item.id)
                }
            }
        }
    }

    // Memoized derivations (v1.2.52): recomputing cast/director
    // merges on every recomposition fed detail scroll jank.
    // Hot metadata slice collected at this leaf only.
    val metadata by vm.metadataState.collectAsStateWithLifecycle()
    val progress by vm.progressState.collectAsStateWithLifecycle()
    val tmdbCast = metadata.tmdbCast["${detail.type}_${detail.id}"].orEmpty()
    val castMembers = remember(detail.castMembers, detail.cast, tmdbCast) {
        TmdbCast.mergeCast(
            CatalogQuery.mergeCastMembers(
                detail.castMembers,
                CatalogQuery.parseCastNames(detail.cast).map { CastMember(it) },
            ),
            tmdbCast,
        )
    }
    val directors = remember(detail.director) {
        CatalogQuery.parseCastNames(detail.director)
    }
    // Photo lookups precomputed once per change (v1.2.58):
    // personKey() + a linear castIndex scan ran per cast/
    // director item on every recomposition while scrolling.
    val castPhotoByKey = remember(castMembers, metadata.personPhotos) {
        castMembers.associate { member ->
            val key = CatalogQuery.personKey(member.name)
            key to member.photoUrl.ifBlank {
                metadata.personPhotos[key]
                    ?.takeUnless { it.startsWith("!") || it.startsWith("~") }.orEmpty()
            }
        }
    }
    // Index photos scanned only when the cast index itself changes
    // (v1.2.133 stutter fix): this filter+associate over the whole
    // index used to re-run on EVERY person-photo resolution.
    // Only the directors on screen are needed, computed off-main
    // (v1.2.135): filtering+associating the whole 6,000-entry
    // cast index ran in composition on every index change.
    val directorKeys = remember(directors) {
        directors.map { CatalogQuery.personKey(it) }.toSet()
    }
    val indexPhotos by androidx.compose.runtime.produceState(
        initialValue = emptyMap<String, String>(),
        metadata.castIndex, directorKeys,
    ) {
        value = if (directorKeys.isEmpty()) emptyMap()
        else kotlinx.coroutines.withContext(
            kotlinx.coroutines.Dispatchers.Default,
        ) {
            val out = HashMap<String, String>()
            for (entry in metadata.castIndex) {
                if (entry.personKey in directorKeys &&
                    entry.photoUrl.isNotBlank() &&
                    entry.personKey !in out
                ) out[entry.personKey] = entry.photoUrl
            }
            out
        }
    }
    val directorPhotoByKey = remember(directors, tmdbCast, metadata.personPhotos, indexPhotos) {
        directors.associate { director ->
            val key = CatalogQuery.personKey(director)
            key to TmdbCast.photoFor(director, tmdbCast).ifBlank {
                metadata.personPhotos[key]
                    ?.takeUnless { it.startsWith("!") || it.startsWith("~") }.orEmpty()
                    .ifBlank { indexPhotos[key].orEmpty() }
            }
        }
    }
    // Resolve missing photos once per cast/director list, not
    // from inside LazyColumn items (effects there relaunched
    // every time the row scrolled back into composition).
    LaunchedEffect(castMembers) {
        // v1.2.318: cap + gate cast-photo herd; rest resolve
        // on actor open / later titles. Ungated per-name
        // launches + 300ms publishes recomposed whole detail.
        ScrollGate.awaitSettled(600L)
        castMembers.filter { it.photoUrl.isBlank() }.take(8)
            .forEach { vm.resolvePersonPhoto(it.name) }
    }
    LaunchedEffect(directors) {
        ScrollGate.awaitSettled(900L)
        directors.take(4).forEach { vm.resolvePersonPhoto(it) }
    }

    // Plot text inputs memoized (audit v1.2.83): rtlSafe/isRtlText
    // rescanned the whole plot and rebuilt the style on every
    // recomposition, including the frame the enriched plot landed.
    val plotRtl = remember(detail.plot) { detail.plot.isRtlText() }
    val plotBaseStyle = MaterialTheme.typography.bodyMedium
    // Reserved plot height: five lines at the (font-scaled) plot
    // line height, so the slot is stable at any font scale.
    val plotReserve = remember(plotBaseStyle) {
        (plotBaseStyle.fontSize.value * 1.45f * 5f).dp
    }
    val plotStyle = remember(plotBaseStyle, plotRtl) {
        // Same result as bodyMedium.copy(lineHeight=1.45x).rtlSafe(plot)
        // without rescanning the plot text.
        plotBaseStyle.copy(
            lineHeight = plotBaseStyle.fontSize * 1.45f,
            letterSpacing = if (plotRtl) {
                0.sp
            } else {
                plotBaseStyle.letterSpacing
            },
        )
    }

    // Derivations computed once per input change, NOT inside the
    // LazyColumn content lambda (v1.2.133 stutter fix): that lambda
    // re-executes on every recomposition, so genre merging and
    // episode grouping/filtering over the full episode list ran on
    // the main thread for every photo/rating state update.
    val mergedGenre = rememberMergedGenre(detail)
    val episodeCounts = remember(seriesDetail) {
        seriesDetail?.episodes?.groupingBy { it.season }?.eachCount()
            .orEmpty()
    }
    val seasonEpisodes = remember(seriesDetail, selectedSeason) {
        seriesDetail?.episodes?.filter { it.season == selectedSeason }
            .orEmpty()
    }
    val watchedEpisodeSet = remember(
        progress.history, slice.activeProfileId, detail.id,
    ) {
        MediumLater.watchedEpisodes(
            progress.history, slice.activeProfileId, detail.id,
        )
    }
    // Batch C NEW episode badges: exact ids from detail refresh;
    // for a stamp-updated series with no exact set yet, badge the
    // latest episode only.
    val newEpisodeIdSet = remember(
        slice.newEpisodeIds, slice.catalogDiff, slice.activeProfileId,
        detail.id, seriesDetail,
    ) {
        val exact = slice.newEpisodeIds[
            "${slice.activeProfileId}_${detail.type}_${detail.id}"
        ].orEmpty()
        if (exact.isNotEmpty()) {
            exact
        } else if (Taste.itemKey(detail) in
            slice.catalogDiff.newEpisodeSeriesKeys
        ) {
            seriesDetail?.episodes
                ?.maxWithOrNull(
                    compareBy<Episode> { it.season }
                        .thenBy { it.episodeNum },
                )
                ?.let { setOf(it.id) } ?: emptySet()
        } else {
            emptySet()
        }
    }

    // Franchise row (v1.2.143): complete same-franchise titles
    // from the whole catalog (it used to filter only the similar
    // list, so Fast X showed one entry). Cached rows paint on
    // the first frame; a miss computes once off-main. Re-runs
    // when cast lands, since cast confirms siblings like F9.
    var franchise by remember(detailStateKey) {
        mutableStateOf(vm.cachedFranchise(detail) ?: emptyList())
    }
    LaunchedEffect(item.id, detail.cast.isNotBlank()) {
        val cached = vm.cachedFranchise(detail)
        if (cached != null) {
            franchise = cached
        } else {
            // Below-fold row: never compete with entry scroll.
            ScrollGate.awaitSettled(800L)
            franchise = vm.franchiseFor(detail)
        }
    }

    // Report detail scrolling to the same gate browse/Home use
    // (v1.2.135), so rating/trailer/dwell background work yields
    // while title details scroll too, not only poster grids.
    val detailListState =
        androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(detailListState) {
        androidx.compose.runtime.snapshotFlow {
            detailListState.isScrollInProgress
        }.collect { ScrollGate.setSource("detail", it) }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            ScrollGate.setSource("detail", false)
            // v1.2.318: trailer warm (~4MiB) must not keep
            // downloading through back-return Browse scroll.
            vm.cancelTrailerPreloads()
        }
    }
    // Polish v1.2.320: episode callbacks read fresh detail/
    // episodes via these (was rememberUpdatedState per row
    // inside itemsIndexed); resolve episode by id at tap.
    val detailState =
        androidx.compose.runtime.rememberUpdatedState(detail)
    val episodesState = androidx.compose.runtime
        .rememberUpdatedState(seriesDetail?.episodes.orEmpty())
    LazyColumn(state = detailListState, modifier = Modifier.fillMaxSize()) {
        item(key = "hero", contentType = "hero") {
            DetailHero(
                detail = detail,
                onBack = onBack,
                providerArtTrusted = seriesDetail
                    ?.episodesBlockedReason !=
                    CatalogQuery.EPISODES_BLOCKED_MOVIE_FRANCHISE,
            )
        }

        item(key = "actions", contentType = "actions") {
            // Glass action layout (v1.2.164, Mohammed-approved
            // preview on his Home Alone screenshot): Play keeps
            // its CURRENT shape/icon/colours exactly (only the
            // label becomes Resume when resuming) beside the
            // original Trailer pill; Favorite / Download /
            // Together / More sit in ONE labelled glass bar
            // below instead of seven separate buttons crowding
            // two rows. Mark watched + Add to group live inside
            // More. Live adjusts: Watch live takes the row and
            // the bar drops Download (no Trailer either).
            val seriesTarget = if (detail.type == ContentType.SERIES) {
                remember(
                    seriesDetail, detail.id, slice.activeProfileId,
                    progress.continueWatching, progress.history,
                ) {
                    seriesDetail?.let { sd ->
                        SeriesPlay.target(
                            seriesId = detail.id,
                            profileId = slice.activeProfileId,
                            episodes = sd.episodes,
                            continueWatching = progress.continueWatching,
                            history = progress.history,
                        )
                    }
                }
            } else {
                null
            }
            // Movie Resume label: same continue-watching row
            // playRequestFor resumes from, so the word always
            // matches what tapping actually does.
            val movieResuming = detail.type == ContentType.VOD &&
                progress.continueWatching.any {
                    it.profileId == slice.activeProfileId &&
                        it.type == detail.type &&
                        it.itemId == detail.id &&
                        it.positionMs > 0L
                }
            val playSeries: (Boolean) -> Unit = { watchTogether ->
                val sd = seriesDetail
                val target = seriesTarget
                if (target != null && sd != null) {
                    val request = vm.playRequestForEpisode(
                        detail, target.episode, sd.episodes,
                        target.resumePositionMs,
                    )
                    onPlay(
                        if (watchTogether) {
                            request.copy(openWatchTogether = true)
                        } else {
                            request
                        }
                    )
                } else if (!playPending) {
                    // Play is ALWAYS full-colour and tappable
                    // (v1.2.133): tapping before episodes land
                    // queues playback the moment they arrive.
                    playPending = true
                    detailScope.launch {
                        val loaded = vm.fetchSeriesDetail(item).getOrNull()
                        playPending = false
                        val loadedTarget = loaded?.let {
                            SeriesPlay.target(
                                seriesId = detail.id,
                                profileId = slice.activeProfileId,
                                episodes = it.episodes,
                                continueWatching = progress.continueWatching,
                                history = progress.history,
                            )
                        }
                        if (loaded != null && loadedTarget != null) {
                            seriesDetail = loaded
                            val request = vm.playRequestForEpisode(
                                detail, loadedTarget.episode,
                                loaded.episodes,
                                loadedTarget.resumePositionMs,
                            )
                            onPlay(
                                if (watchTogether) {
                                    request.copy(openWatchTogether = true)
                                } else {
                                    request
                                }
                            )
                        } else {
                            NovaToast.makeText(
                                context,
                                if (loaded?.episodesBlockedReason
                                        ?.isNotBlank() == true
                                ) {
                                    L10n.t("Real episodes aren't available from your server for this title yet.")
                                } else {
                                    "Episodes still loading\u2026"
                                },
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .bouncyEntrance(2)
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (detail.type == ContentType.SERIES) {
                        GradientButton(
                            text = seriesTarget?.label() ?: "Play",
                            onClick = { playSeries(false) },
                            icon = Icons.Filled.PlayArrow,
                            enabled = true,
                            fitText = true,
                            glowingIcon = true,
                            deepGradient = true,
                            modifier = Modifier.weight(1.3f),
                        )
                    } else {
                        GradientButton(
                            text = when {
                                detail.type == ContentType.LIVE -> "Watch live"
                                movieResuming -> "Resume"
                                else -> "Play"
                            },
                            onClick = {
                                vm.playItem(detail, siblings, onPlay = onPlay)
                            },
                            icon = Icons.Filled.PlayArrow,
                            fitText = true,
                            glowingIcon = true,
                            deepGradient = true,
                            modifier = Modifier.weight(1.3f),
                        )
                    }
                    if (detail.type != ContentType.LIVE) {
                        // Trailer as it was: original translucent
                        // glass pill, neon glow, white word.
                        GlassButton(
                            text = L10n.t("Trailer"),
                            onClick = { showTrailer = true },
                            neonGlow = true,
                            horizontalPadding = 10.dp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(26.dp))
                        .background(Color(0xFF14132E).copy(alpha = 0.72f))
                        .border(1.dp, NovaColors.auroraRim, RoundedCornerShape(26.dp))
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DetailGlassAction(
                        label = L10n.t("Favorite"),
                        description = if (isFavorite) {
                            "Remove from favorites"
                        } else {
                            "Add to favorites"
                        },
                        onClick = { vm.toggleFavorite(detail) },
                        modifier = Modifier.weight(1f),
                    ) {
                        FavoriteHeart(isFavorite, modifier = Modifier.size(26.dp))
                    }
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(38.dp)
                            .background(Color.White.copy(alpha = 0.16f))
                    )
                    if (detail.type != ContentType.LIVE) {
                        DetailGlassAction(
                            label = L10n.t("Download"),
                            description = "Download",
                            onClick = {
                                val sd = seriesDetail
                                val message = when {
                                    detail.type == ContentType.VOD ->
                                        if (vm.download(vm.playRequestFor(detail))) {
                                            "Download started"
                                        } else {
                                            "This stream can't be downloaded"
                                        }
                                    sd == null -> "Episodes still loading\u2026"
                                    sd.episodes.isEmpty() ->
                                        L10n.t("Real episodes aren't available from your server for this title yet.")
                                    else -> {
                                        showDownloadPack = true
                                        ""
                                    }
                                }
                                if (message.isNotBlank()) {
                                    NovaToast.makeText(
                                        context, message,
                                        NovaToast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                Icons.Filled.Download,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Box(
                            Modifier
                                .width(1.dp)
                                .height(38.dp)
                                .background(Color.White.copy(alpha = 0.16f))
                        )
                    }
                    DetailGlassAction(
                        label = L10n.t("Together"),
                        description = "Watch Together",
                        onClick = {
                            if (detail.type == ContentType.SERIES) {
                                playSeries(true)
                            } else {
                                vm.playItem(detail, siblings) {
                                    onPlay(
                                        it.copy(
                                            openWatchTogether = true,
                                        ),
                                    )
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            Icons.Filled.Groups,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(38.dp)
                            .background(Color.White.copy(alpha = 0.16f))
                    )
                    DetailGlassAction(
                        label = L10n.t("More"),
                        description = "More actions",
                        onClick = { showMoreActions = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            Icons.Filled.MoreHoriz,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }
        }

        // Batch C taste signals + Versions. Movies/Series only;
        // Live keeps its exact current layout.
        if (detail.type != ContentType.LIVE) {
            item(key = "taste", contentType = "actions") {
                Column(
                    modifier = Modifier.padding(
                        start = 20.dp, end = 20.dp, top = 10.dp,
                    ),
                ) {
                    TasteSignalRow(
                        current = slice.tasteByKey[Taste.itemKey(detail)],
                        onSignal = { signal ->
                            vm.setTasteSignal(detail, signal)
                        },
                    )
                    val versions = slice.versionsByItemKey[
                        Taste.itemKey(detail)
                    ].orEmpty()
                    if (versions.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        QualityPickerButton(
                            currentQuality =
                                Discovery.qualityLabel(detail),
                            copies = versions.size,
                            onClick = { showVersions = true },
                        )
                    }
                }
            }
        }

        // Description slot: dynamic height (v1.2.107, short plot =
        // short box) but NO layout animation (v1.2.108 stutter fix,
        // see plotAlpha below). Originally (v1.2.83) ONE stable item whose
        // height is reserved from the first frame. Before, a 52dp
        // "Loading details…" row was swapped for a variable-height
        // plot card when enrichment landed, shoving genres/cast/
        // episodes down in a visible pop (worst on the first,
        // uncached title; titles with no description never grew,
        // so they felt smooth). Now the slot reserves five plot
        // lines with a static skeleton while loading, the plot
        // fills the same space (short plots keep the reserved
        // height, long ones grow only by the excess), and a title
        // with no description keeps the slot with a muted note
        // instead of collapsing. No animation added or changed.
        if (detail.type != ContentType.LIVE) {
            item(key = "plot", contentType = "plot") {
                // v1.2.108 stutter fix: NO layout animation here.
                // animateContentSize (v1.2.107) re-measured/re-laid
                // out every LazyColumn item below the plot on every
                // frame for 300ms during entry = the stutter.
                // Height is dynamic but set instantly in ONE frame;
                // only the text fades, via graphicsLayer alpha
                // (draw phase, zero relayout). Cached plot = alpha
                // starts at 1, no fade, no height change at all.
                val plotAlpha = remember(detailStateKey) {
                    Animatable(if (detail.plot.isNotBlank()) 1f else 0f)
                }
                LaunchedEffect(detail.plot.isNotBlank()) {
                    if (detail.plot.isNotBlank()) {
                        plotAlpha.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
                    }
                }
                val plotContent: @Composable () -> Unit = {
                    when {
                        detail.plot.isNotBlank() -> Text(
                            detail.plot,
                            style = plotStyle,
                            textAlign = if (plotRtl) {
                                androidx.compose.ui.text.style.TextAlign.Right
                            } else {
                                androidx.compose.ui.text.style.TextAlign.Start
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { alpha = plotAlpha.value },
                        )
                        loadingDetail -> Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = plotReserve * 0.6f),
                            verticalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            // Static skeleton bars (no shimmer):
                            // five lines at plot line-height.
                            listOf(0.96f, 0.92f, 0.55f)
                                .forEach { fraction ->
                                    Box(
                                        Modifier
                                            .fillMaxWidth(fraction)
                                            .height(13.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                MaterialTheme.colorScheme
                                                    .onSurface
                                                    .copy(alpha = 0.08f)
                                            )
                                    )
                                }
                        }
                        else -> Text(
                            L10n.t("No description available for this title."),
                            style = plotStyle,
                            color = MaterialTheme.colorScheme.onSurface
                                .copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (DesignPrefs.aurora) {
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 14.dp),
                        cornerRadius = 20.dp,
                    ) { plotContent() }
                } else {
                    Box(
                        Modifier.padding(
                            start = 20.dp, end = 20.dp, top = 14.dp,
                        )
                    ) { plotContent() }
                }
            }
        }
        if (mergedGenre.isNotBlank()) {
            item(key = "genres", contentType = "genres") {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    remember(mergedGenre) {
                        com.neo.novastream.data.CatalogQuery
                            .splitGenres(mergedGenre).take(6)
                    }.forEach { genre ->
                            NovaChip(genre, false, neonGlow = true) { onSearch(genre) }
                        }
                }
            }
        }
        // Facts card: type/year/runtime/genre/director/seasons/
        // rating/category/quality/added — only known values show.
        if (detail.type != ContentType.LIVE) {
            item(key = "facts", contentType = "facts") {
                val categoryName = remember(
                    slice.catalog, detail.categoryId, detail.type,
                ) {
                    val catalog = slice.catalog
                    val categories = when (detail.type) {
                        ContentType.VOD -> catalog?.vodCategories
                        ContentType.SERIES -> catalog?.seriesCategories
                        ContentType.LIVE -> catalog?.liveCategories
                    }.orEmpty()
                    categories.firstOrNull {
                        it.id == detail.categoryId
                    }?.name.orEmpty()
                }
                val facts = remember(
                    detail, mergedGenre, categoryName, seriesDetail,
                ) {
                    MediumLater.detailFacts(
                        item = detail,
                        genre = mergedGenre,
                        categoryName = categoryName,
                        seasonCount = seriesDetail?.seasons?.size ?: 0,
                        episodeCount = seriesDetail?.episodes?.size ?: 0,
                        ratingLabel = ImdbRatings.ratingFor(detail)
                            ?.let {
                                "IMDb %.1f".format(
                                    java.util.Locale.US, it,
                                )
                            } ?: TmdbRatings.ratingFor(detail)?.let {
                                "TMDB %.1f".format(
                                    java.util.Locale.US, it,
                                )
                            } ?: "",
                    )
                }
                if (facts.isNotEmpty()) {
                    // Stylish collapsible Facts (v1.2.140 compact;
                    // v1.2.144 Mohammed: more stylish, NO words cut
                    // off). Collapsed: aurora tick + Facts + a
                    // summary that wraps instead of ellipsizing.
                    // Expanded: two-column cells with the label
                    // above the value, so long genre / director /
                    // category values wrap in full — never "…".
                    // Same spring as the season picker; animation
                    // v2 definitions untouched.
                    var factsExpanded by remember(detail.id) {
                        mutableStateOf(false)
                    }
                    val factsChevron by animateFloatAsState(
                        targetValue = if (factsExpanded) 180f else 0f,
                        animationSpec = spring(
                            dampingRatio = 0.72f, stiffness = 400f,
                        ),
                        label = "factsChevron",
                    )
                    val factsSummary = remember(facts) {
                        listOf("Year", "Runtime", "Seasons", "Genre")
                            .mapNotNull { label ->
                                facts.firstOrNull {
                                    it.first == label
                                }?.second?.let { value ->
                                    if (label == "Seasons") {
                                        "$value seasons"
                                    } else {
                                        value
                                    }
                                }
                            }
                            .take(3)
                            .joinToString(" · ")
                    }
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 12.dp),
                        cornerRadius = 20.dp,
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .clickable {
                                        factsExpanded = !factsExpanded
                                    }
                                    .padding(
                                        horizontal = 16.dp,
                                        vertical = 10.dp,
                                    ),
                                verticalAlignment =
                                    Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .width(4.dp)
                                        .height(24.dp)
                                        .clip(RoundedCornerShape(50))
                                        // Shared token: every
                                        // section tick matches
                                        // this Facts line.
                                        .background(
                                            NovaColors.accentGradientVertical,
                                        ),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    L10n.t("Facts"),
                                    style = MaterialTheme.typography
                                        .titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme
                                        .onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                if (!factsExpanded &&
                                    factsSummary.isNotBlank()
                                ) {
                                    Text(
                                        factsSummary,
                                        style = MaterialTheme.typography
                                            .bodyMedium,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(start = 14.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                } else {
                                    Spacer(Modifier.weight(1f))
                                }
                                Box(
                                    Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(
                                            MaterialTheme.colorScheme
                                                .onSurface
                                                .copy(alpha = 0.07f),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.KeyboardArrowDown,
                                        contentDescription = if (factsExpanded) {
                                            L10n.t("Collapse facts")
                                        } else {
                                            L10n.t("Expand facts")
                                        },
                                        tint = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .graphicsLayer {
                                                rotationZ = factsChevron
                                            },
                                    )
                                }
                            }
                            ClippedExpand(visible = factsExpanded) {
                                Column(
                                    modifier = Modifier.padding(
                                        start = 14.dp, end = 14.dp,
                                        bottom = 14.dp,
                                    ),
                                    verticalArrangement =
                                        Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(1.dp)
                                            .background(
                                                Brush.horizontalGradient(
                                                    listOf(
                                                        NovaColors.Violet
                                                            .copy(alpha = 0.55f),
                                                        NovaColors.Magenta
                                                            .copy(alpha = 0.4f),
                                                        NovaColors.Cyan
                                                            .copy(alpha = 0.55f),
                                                    ),
                                                ),
                                            ),
                                    )
                                    // Smart stack (Mohammed: no wasted
                                    // space, no cutoff): two masonry
                                    // columns balanced by estimated
                                    // cell height, each cell natural
                                    // height — a short fact (Year)
                                    // never leaves a tall empty gap
                                    // beside a long one (Genre /
                                    // Category), and values wrap in
                                    // full, never ellipsized.
                                    val factColumns = remember(facts) {
                                        val columns = listOf(
                                            ArrayList<Pair<String, String>>(),
                                            ArrayList<Pair<String, String>>(),
                                        )
                                        val heights = intArrayOf(0, 0)
                                        for (fact in facts) {
                                            // ~17 chars/line at half
                                            // width; label + padding
                                            // count as 2 units.
                                            val lines = maxOf(
                                                1,
                                                (fact.second.length + 16) / 17,
                                            )
                                            val target =
                                                if (heights[0] <= heights[1]) {
                                                    0
                                                } else {
                                                    1
                                                }
                                            columns[target] += fact
                                            heights[target] += lines + 2
                                        }
                                        columns
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement =
                                            Arrangement.spacedBy(8.dp),
                                        verticalAlignment =
                                            Alignment.Top,
                                    ) {
                                        factColumns.forEach { columnFacts ->
                                            Column(
                                                modifier =
                                                    Modifier.weight(1f),
                                                verticalArrangement =
                                                    Arrangement.spacedBy(8.dp),
                                            ) {
                                                columnFacts.forEach {
                                                    (label, value) ->
                                                    Column(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(
                                                                RoundedCornerShape(
                                                                    14.dp,
                                                                ),
                                                            )
                                                            .background(
                                                                MaterialTheme
                                                                    .colorScheme
                                                                    .onSurface
                                                                    .copy(
                                                                        alpha =
                                                                            0.045f,
                                                                    ),
                                                            )
                                                            .border(
                                                                0.75.dp,
                                                                MaterialTheme
                                                                    .colorScheme
                                                                    .outlineVariant
                                                                    .copy(
                                                                        alpha =
                                                                            0.45f,
                                                                    ),
                                                                RoundedCornerShape(
                                                                    14.dp,
                                                                ),
                                                            )
                                                            .padding(
                                                                horizontal =
                                                                    12.dp,
                                                                vertical =
                                                                    9.dp,
                                                            ),
                                                    ) {
                                                        Text(
                                                            if (L10n.arabic) label else label.uppercase(),
                                                            style =
                                                                MaterialTheme
                                                                    .typography
                                                                    .labelSmall,
                                                            fontWeight =
                                                                FontWeight
                                                                    .Bold,
                                                            color = NovaColors
                                                                .Magenta
                                                                .copy(
                                                                    alpha =
                                                                        0.9f,
                                                                ),
                                                            letterSpacing =
                                                                if (L10n.arabic) 0.sp else 0.8.sp,
                                                        )
                                                        Spacer(
                                                            Modifier
                                                                .height(3.dp),
                                                        )
                                                        Text(
                                                            value,
                                                            style =
                                                                MaterialTheme
                                                                    .typography
                                                                    .bodyMedium,
                                                            fontWeight =
                                                                FontWeight
                                                                    .SemiBold,
                                                            color =
                                                                MaterialTheme
                                                                    .colorScheme
                                                                    .onSurface,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // Cast row: photo (or initial avatar), name, character. Tap a
        // person to see their other titles on this server.
        // TMDB cast photos: one request per title (IMDb-ID meta, else
        // TMDB title search). Server photos win; per-person fallback
        // (TVmaze/Wikidata/Openverse) fills the rest.
        if (castMembers.isNotEmpty()) {
            item(key = "castHeader", contentType = "header") {
                SectionHeader(L10n.t("Cast"))
            }
            item(key = "castRow", contentType = "row") {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(castMembers, key = { CatalogQuery.personKey(it.name) }, contentType = { "cast" }) { member ->
                        Column(
                            modifier = Modifier
                                // Every cast card is the SAME width so
                                // avatar spacing stays consistent; the
                                // character pill is one row — full name
                                // when it fits, first name only when
                                // the full name would wrap.
                                .width(102.dp)
                                .clickable { onOpenActorState.value(member) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            PersonAvatar(
                                name = CatalogQuery.canonicalPersonName(member.name),
                                photoUrl = castPhotoByKey[
                                    CatalogQuery.personKey(member.name)
                                ].orEmpty(),
                                size = 76.dp,
                            )
                            Spacer(Modifier.height(8.dp))
                            // Fixed TOTAL text height: actor name is
                            // max two names on one row and the
                            // character pill is one row directly
                            // under it, so the row height never
                            // changes and Director is never pushed.
                            Column(
                                modifier = Modifier.height(46.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                PersonDisplayName(member.name, maxWidth = 102.dp)
                                if (member.character.isNotBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    CharacterPill(member.character)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (directors.isNotEmpty()) {
            item(key = "directorHeader", contentType = "header") {
                // Cast and Director are one people block: keep them
                // close when Cast is present. The cast row above has
                // a fixed height, so this cannot move with cast names.
                SectionHeader(
                    L10n.t("Director"),
                    topPadding = if (castMembers.isNotEmpty()) 2.dp else 18.dp,
                )
            }
            item(key = "directorRow", contentType = "row") {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(directors, key = { CatalogQuery.personKey(it) }, contentType = { "cast" }) { director ->
                        val knownPhoto = directorPhotoByKey[
                            CatalogQuery.personKey(director)
                        ].orEmpty()
                        Column(
                            modifier = Modifier
                                .width(92.dp)
                                .clickable {
                                    onOpenActorState.value(
                                        CastMember(director, photoUrl = knownPhoto)
                                    )
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            PersonAvatar(
                                name = CatalogQuery.canonicalPersonName(director),
                                photoUrl = knownPhoto,
                                size = 64.dp,
                            )
                            Spacer(Modifier.height(8.dp))
                            // Max two names, one row, fixed-height
                            // slot so the section below never moves.
                            Box(modifier = Modifier.height(24.dp), contentAlignment = Alignment.TopCenter) {
                                PersonDisplayName(director, maxWidth = 92.dp)
                            }
                        }
                    }
                }
            }
        }

        // Live EPG (hidden entirely when the provider has
        // no EPG data and nothing came back for this channel)
        if (detail.type == ContentType.LIVE &&
            (shortEpg.isNotEmpty() ||
                ConnectionBudget.hasEpgData(slice.catalog))
        ) {
            if (shortEpg.isNotEmpty()) {
                item(key = "epgHeader", contentType = "header") { SectionHeader(L10n.t("Now & next")) }
                items(shortEpg.take(4), key = { "epg_${it.start}_${it.title}" }, contentType = { "epg" }) { program ->
                    EpgRow(
                        program = program,
                        canCatchup = Catchup.canBuildUrl(detail) &&
                            Catchup.programmeState(
                                detail, program,
                                System.currentTimeMillis() / 1000,
                            ) in setOf(
                                Catchup.ProgrammeState.PAST_PLAYABLE,
                                Catchup.ProgrammeState.NOW,
                            ),
                        onCatchup = {
                            vm.catchupRequest(detail, program)?.let(onPlay)
                        },
                        onRemind = if (program.start > System.currentTimeMillis() / 1000) {
                            {
                                if (android.os.Build.VERSION.SDK_INT < 33) {
                            NovaToast.makeText(
                                context,
                                "App language needs Android 13+",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        }
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                                    notifPermission.launch(
                                        android.Manifest.permission.POST_NOTIFICATIONS
                                    )
                                }
                                val ok = vm.addReminder(detail, program)
                                NovaToast.makeText(
                                    context,
                                    if (ok) "Reminder set for ${program.title}"
                                    else "Too late for a reminder",
                                    NovaToast.LENGTH_SHORT,
                                ).show()
                            }
                        } else null,
                    )
                }
            } else {
                item {
                    Text(L10n.t("No programme guide available for this channel."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    )
                }
            }
            item {
                val scope = rememberCoroutineScope()
                GlassButton(
                    text = if (fullEpg == null) {
                        "Full programme guide"
                    } else {
                        "Hide guide"
                    },
                    onClick = {
                        if (fullEpg == null) {
                            loadingGuide = true
                            scope.launch {
                                fullEpg = vm.fetchFullEpg(detail.id)
                                loadingGuide = false
                            }
                        } else {
                            fullEpg = null
                        }
                    },
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                if (loadingGuide) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    )
                }
            }
            fullEpg?.let { guide ->
                if (guide.isEmpty()) {
                    item {
                        Text(L10n.t("The full guide is empty for this channel."),
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        )
                    }
                } else {
                    items(guide, key = { "guide_${it.start}_${it.title}" }, contentType = { "epg" }) { program ->
                        EpgRow(
                            program = program,
                            canCatchup = Catchup.canBuildUrl(detail) &&
                                Catchup.programmeState(
                                    detail, program,
                                    System.currentTimeMillis() / 1000,
                                ) in setOf(
                                    Catchup.ProgrammeState.PAST_PLAYABLE,
                                    Catchup.ProgrammeState.NOW,
                                ),
                            onCatchup = {
                                vm.catchupRequest(detail, program)?.let(onPlay)
                            },
                        )
                    }
                }
            }
        }

        // Series seasons & episodes
        if (detail.type == ContentType.SERIES) {
            seriesError?.let { error ->
                item {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                        Text(error, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            seriesDetail?.let { sd ->
                if (sd.episodesBlockedReason.isNotBlank()) {
                    item {
                        GlassCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = 20.dp, end = 20.dp,
                                    top = 12.dp, bottom = 12.dp,
                                ),
                            cornerRadius = 20.dp,
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement =
                                    Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    L10n.t("Episodes not available yet"),
                                    color = MaterialTheme
                                        .colorScheme.onSurface,
                                    style = MaterialTheme
                                        .typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    L10n.t("Your server grouped the movies here, so they aren't shown as episodes. Real episodes aren't available from this copy yet."),
                                    color = MaterialTheme
                                        .colorScheme.onSurfaceVariant,
                                    style = MaterialTheme
                                        .typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
                item {
                    // Connected expand/collapse season picker (Mohammed,
                    // 2026-12-14): header + season list are ONE box.
                    if (sd.seasons.isNotEmpty()) SeasonPicker(
                        seasons = sd.seasons,
                        selectedSeason = selectedSeason,
                        episodeCounts = episodeCounts,
                        onSelect = { selectedSeason = it },
                    )
                }
                val episodes = seasonEpisodes
                if (episodes.isNotEmpty()) {
                    item {
                        GlassButton(
                            text = L10n.t("Download pack") +
                                " \u00b7 " + L10n.t("Season") +
                                " $selectedSeason " +
                                "(${episodes.size} " +
                                L10n.t("Episodes") + ")",
                            icon = Icons.Filled.Download,
                            onClick = { showDownloadPack = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
                        )
                    }
                }
                if (episodes.isEmpty() && !loadingDetail &&
                    sd.episodesBlockedReason.isBlank()
                ) {
                    item {
                        Text(
                            L10n.t("No episodes found for this season."),
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        )
                    }
                }
                itemsIndexed(
                    episodes,
                    key = { _, episode -> episode.id },
                    contentType = { _, _ -> "episode" },
                ) { index, episode ->
                    val episodeId = episode.id
                    EpisodeRow(
                        episode = episode,
                        seriesItem = detail,
                        index = index,
                        onPlay = remember(episode.id) {
                            {
                                onPlayState.value(
                                    vm.playRequestForEpisode(
                                        detailState.value,
                                        episodesState.value
                                            .firstOrNull {
                                                it.id == episodeId
                                            } ?: episode,
                                        episodesState.value,
                                    )
                                )
                            }
                        },
                        onDownload = remember(episode.id) {
                            {
                                val ok = vm.download(
                                    vm.playRequestForEpisode(
                                        detailState.value,
                                        episodesState.value
                                            .firstOrNull {
                                                it.id == episodeId
                                            } ?: episode,
                                        episodesState.value,
                                    )
                                )
                                NovaToast.makeText(
                                    context,
                                    if (ok) "Download started" else "This stream can't be downloaded",
                                    NovaToast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        watched = (episode.season to episode.episodeNum) in
                            watchedEpisodeSet,
                        onToggleWatched = remember(episode.id) {
                            {
                                vm.toggleEpisodeWatched(
                                    detailState.value, episode,
                                )
                            }
                        },
                        isNew = episode.id in newEpisodeIdSet,
                    )
                }
            }
        }

        // Franchise: complete sequels/prequels/spin-offs from
        // the whole catalog, in release order (v1.2.143).
        if (detail.type != ContentType.LIVE && franchise.isNotEmpty()) {
            item(key = "franchiseHeader", contentType = "header") {
                SectionHeader(L10n.t("Franchise"))
            }
            item(key = "franchiseRow", contentType = "row") {
                val franchiseRowState =
                    androidx.compose.foundation.lazy
                        .rememberLazyListState()
                ColourListEffect(
                    "detail|franchise|" + detail.type +
                        "|" + detail.id,
                    franchise.map {
                        "${it.type}|${it.id}"
                    },
                    64,
                )
                ColourListGeometryEffect(
                    franchiseRowState, detail.id,
                ) { _, layoutIndex ->
                    ColourGeometryTarget(
                        "detail|franchise|" + detail.type +
                            "|" + detail.id,
                        layoutIndex, 64,
                    )
                }
                androidx.compose.foundation.lazy.LazyRow(
                    state = franchiseRowState,
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(
                        franchise,
                        key = { _, it -> "fr_${it.type}_${it.id}" },
                        contentType = { _, _ -> "card" },
                    ) { colorIndex, entry ->
                        val entryKey = "${entry.type}_${entry.id}"
                        ItemGridCard(
                            item = entry,
                            colorIndex = colorIndex,
                            gridColumns = 64,
                            colorSession = "detail|franchise|" +
                                detail.type + "|" + detail.id,
                            // Batch 4/6: detail Franchise row
                            // paints the ArtRecord like Home.
                            useArtRecord = true,
                            isFavorite = entryKey in slice.favoriteKeys,
                            onClick = {
                                onOpenItemState.value(entry, franchise)
                            },
                            onToggleFavorite = { vm.toggleFavorite(entry) },
                            modifier = Modifier.width(130.dp),
                            watched = entryKey in slice.watchedKeys,
                            badgeLabel = browseBadgeLabel(slice, entry),
                        )
                    }
                }
            }
        }

        // More Like This (v1.2.52, revived Batch C): computed once
        // at open off-main and cached in the VM, with fallbacks so
        // it fills and a reason under every card; this row only
        // renders the result, never triggers work on scroll.
        if (detail.type != ContentType.LIVE) {
            item(key = "similarHeader", contentType = "header") { SectionHeader(L10n.t("More Like This")) }
            item(key = "similarRow", contentType = "row") {
                val similarList = similar
                if (similarList == null) {
                    Box(Modifier.heightIn(min = 240.dp)) {
                        Text(L10n.t("Finding similar titles…"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                } else if (similarList.isEmpty()) {
                    Box(Modifier.heightIn(min = 240.dp)) {
                        Text(L10n.t("No similar titles found on your server."),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                } else {
                    val similarRowState =
                        androidx.compose.foundation.lazy
                            .rememberLazyListState()
                    ColourListEffect(
                        "detail|similar|" + detail.type +
                            "|" + detail.id,
                        similarList.map {
                            "${it.item.type}|${it.item.id}"
                        },
                        64,
                    )
                    ColourListGeometryEffect(
                        similarRowState, detail.id,
                    ) { _, layoutIndex ->
                        ColourGeometryTarget(
                            "detail|similar|" + detail.type +
                                "|" + detail.id,
                            layoutIndex, 64,
                        )
                    }
                    androidx.compose.foundation.lazy.LazyRow(
                        state = similarRowState,
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(similarList, key = { _, it -> "sim_${it.item.type}_${it.item.id}" }, contentType = { _, _ -> "card" }) { colorIndex, explained ->
                            val sim = explained.item
                            val simKey = "${sim.type}_${sim.id}"
                            val similarState =
                                androidx.compose.runtime.rememberUpdatedState(similarList)
                            Column(modifier = Modifier.width(130.dp)) {
                                ItemGridCard(
                                    item = sim,
                                    colorIndex = colorIndex,
                                    gridColumns = 64,
                                    colorSession = "detail|similar|" +
                                        detail.type + "|" + detail.id,
                                    // Batch 4/6: More Like This
                                    // paints the ArtRecord.
                                    useArtRecord = true,
                                    isFavorite = simKey in slice.favoriteKeys,
                                    onClick = remember(simKey) {
                                        {
                                            onOpenItemState.value(
                                                sim,
                                                similarState.value
                                                    .map { it.item },
                                            )
                                        }
                                    },
                                    onToggleFavorite = remember(simKey) {
                                        { vm.toggleFavorite(sim) }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    watched = simKey in slice.watchedKeys,
                                    badgeLabel = browseBadgeLabel(slice, sim),
                                    versionsCount = slice
                                        .versionsByItemKey[simKey]?.size ?: 0,
                                )
                                ReasonText(explained.reason)
                            }
                        }
                    }
                }
            }
        }

        item(key = "bottomSpacer", contentType = "spacer") { Spacer(Modifier.height(32.dp)) }
    }
    if (showMoreActions) {
        // Mark watched + Add to group moved here from the old
        // second chip row (v1.2.164 glass action layout).
        NovaDialog(
            onDismissRequest = { showMoreActions = false },
            icon = Icons.Filled.MoreHoriz,
            title = L10n.t("More actions"),
            subtitle = detail.name,
            buttons = {
                GlassButton(
                    text = L10n.t("Close"),
                    onClick = { showMoreActions = false },
                    modifier = Modifier.weight(1f),
                )
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(
                    text = if (vm.isWatched(detail)) {
                        "Watched \u2713"
                    } else {
                        "Mark watched"
                    },
                    icon = Icons.Filled.Check,
                    neonGlow = true,
                    onClick = {
                        vm.toggleWatched(detail)
                        showMoreActions = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                GlassButton(
                    text = L10n.t("Add to group"),
                    icon = Icons.Filled.Add,
                    neonGlow = true,
                    onClick = {
                        showMoreActions = false
                        showGroups = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    val packSeriesDetail = seriesDetail
    if (showDownloadPack && packSeriesDetail != null &&
        seasonEpisodes.isNotEmpty()
    ) {
        val sd = packSeriesDetail
            // Current = last watched episode in this season, so
            // Next 3/5 start right after it and Rest includes it.
            val watchedIds = seasonEpisodes
                .filter {
                    (it.season to it.episodeNum) in watchedEpisodeSet
                }
                .map { it.id }
                .toSet()
            val currentIndex = seasonEpisodes.indexOfLast {
                it.id in watchedIds
            }
            NovaDialog(
                onDismissRequest = { showDownloadPack = false },
                icon = Icons.Filled.Download,
                title = L10n.t("Download pack"),
                subtitle = detail.name + " \u00b7 " +
                    L10n.t("Season") + " $selectedSeason",
                buttons = {
                    GlassButton(
                        text = L10n.t("Close"),
                        onClick = { showDownloadPack = false },
                        modifier = Modifier.weight(1f),
                    )
                },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(
                        DownloadPacks.Kind.NEXT_3 to
                            L10n.t("Next 3 episodes"),
                        DownloadPacks.Kind.NEXT_5 to
                            L10n.t("Next 5 episodes"),
                        DownloadPacks.Kind.REST_OF_SEASON to
                            L10n.t("Rest of season"),
                        DownloadPacks.Kind.UNWATCHED to
                            L10n.t("Unwatched episodes"),
                        DownloadPacks.Kind.WHOLE_SEASON to
                            L10n.t("Whole season"),
                    ).forEach { (kind, label) ->
                        val pack = DownloadPacks.select(
                            kind, seasonEpisodes,
                            currentIndex, watchedIds,
                        )
                        GlassButton(
                            text = "$label (${pack.size})",
                            icon = Icons.Filled.Download,
                            neonGlow = true,
                            enabled = pack.isNotEmpty(),
                            onClick = {
                                val started = vm.downloadPack(
                                    pack.map { episode ->
                                        vm.playRequestForEpisode(
                                            detail, episode, sd.episodes,
                                        )
                                    },
                                )
                                showDownloadPack = false
                                NovaToast.makeText(
                                    context,
                                    when {
                                        started > 0 ->
                                            "Downloading $started " +
                                                "episodes one at a time"
                                        else ->
                                            "Already downloaded or " +
                                                "can't be downloaded"
                                    },
                                    NovaToast.LENGTH_SHORT,
                                ).show()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
    }
    if (showGroups) {
        FavGroupsDialog(vm, slice.favGroups, slice.activeProfileId, item = detail, onDismiss = { showGroups = false })
    }
    if (showVersions) {
        val versions = slice.versionsByItemKey[
            Taste.itemKey(detail)
        ].orEmpty().ifEmpty { listOf(detail) }
        VersionsDialog(
            title = detail.name,
            versions = versions,
            currentItemId = detail.id,
            onWarm = { vm.warmVersions(detail, versions) },
            categoryNames = remember(slice.catalog, detail.type) {
                val cats = when (detail.type) {
                    ContentType.VOD -> slice.catalog?.vodCategories
                    ContentType.SERIES -> slice.catalog?.seriesCategories
                    ContentType.LIVE -> slice.catalog?.liveCategories
                }.orEmpty()
                cats.associate { it.id to it.name }
            },
            onPick = { version ->
                showVersions = false
                if (version.id != detail.id) {
                    onOpenItemState.value(version, versions)
                }
            },
            onDismiss = { showVersions = false },
        )
    }
    if (showTrailer) {
        Box(modifier = Modifier.fillMaxSize()) {
            TrailerScreen(vm = vm, item = detail, onBack = { showTrailer = false })
        }
    }
}


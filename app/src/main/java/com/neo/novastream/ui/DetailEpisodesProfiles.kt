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
import androidx.compose.material3.minimumInteractiveComponentSize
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
import com.neo.novastream.ui.R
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
import com.neo.novastream.data.CleartextLoginRisk
import com.neo.novastream.data.ThemeMode
import com.neo.novastream.data.XtreamApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- Detail

@Composable
internal fun EpgRow(
    program: EpgProgram,
    canCatchup: Boolean,
    onCatchup: () -> Unit,
    onRemind: (() -> Unit)? = null,
) {
    val now = System.currentTimeMillis() / 1000
    val isNow = program.start <= now && now < program.end
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp),
        cornerRadius = 18.dp,
        onClick = if (canCatchup) onCatchup else null,
        contentPadding = PaddingValues(14.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${formatEpochTime(program.start)} – ${formatEpochTime(program.end)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (isNow) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        L10n.t("ON NOW"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (canCatchup) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        L10n.t(
                            if (isNow) {
                                "Tap to start over"
                            } else {
                                "Tap to watch catch-up"
                            },
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    program.title,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                if (onRemind != null) {
                    IconButton(onClick = onRemind, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.Filled.Notifications,
                            contentDescription = L10n.t("Remind me 5 minutes before"),
                        )
                    }
                }
            }
            if (program.description.isNotBlank()) {
                Text(
                    program.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isNow && program.end > program.start) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = {
                        ((now - program.start).toFloat() /
                            (program.end - program.start).toFloat()).coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
internal fun SeasonPicker(
    seasons: List<Int>,
    selectedSeason: Int?,
    episodeCounts: Map<Int, Int>,
    onSelect: (Int) -> Unit,
) {
    var expanded by remember(seasons) { mutableStateOf(false) }
    val chevron by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f),
        label = "seasonChevron",
    )
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 10.dp),
        cornerRadius = 20.dp,
        contentPadding = PaddingValues(0.dp),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    // No number badge beside the label (Mohammed,
                    // 2026-12-17): the circle repeated the season
                    // number already in "Season 4". The label uses
                    // the cast-name gradient (white -> pink -> cyan).
                    Text(
                        "Season ${selectedSeason ?: seasons.firstOrNull() ?: ""}",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            brush = Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.onSurface,
                                    Color(0xFFFFB3C7),
                                    Color(0xFF9BE7FF),
                                ),
                            ),
                        ),
                    )
                    val count = episodeCounts[selectedSeason] ?: 0
                    Text(
                        "$count episodes · tap to ${if (expanded) "collapse" else "expand"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) L10n.t("Collapse seasons") else L10n.t("Expand seasons"),
                    modifier = Modifier.graphicsLayer { rotationZ = chevron },
                )
            }
            ClippedExpand(visible = expanded) {
                Column(modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
                    Box(
                        Modifier.fillMaxWidth().height(1.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    )
                    seasons.forEach { season ->
                        val selected = season == selectedSeason
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .then(
                                    if (selected) Modifier.background(NovaColors.accentGradient)
                                    else Modifier
                                )
                                .clickable {
                                    onSelect(season)
                                    expanded = false
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Same duplicate-number removal as the
                            // header: no circle badge, gradient label
                            // like cast names (white on the selected
                            // gradient row for contrast).
                            Text(L10n.t("Season $season"),
                                style = if (selected) {
                                    MaterialTheme.typography.bodyLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                    )
                                } else {
                                    MaterialTheme.typography.bodyLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        brush = Brush.horizontalGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.onSurface,
                                                Color(0xFFFFB3C7),
                                                Color(0xFF9BE7FF),
                                            ),
                                        ),
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = L10n.t("Selected season"),
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                "${episodeCounts[season] ?: 0} eps",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!selected && season != seasons.lastOrNull()) {
                            Box(
                                Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp).height(1.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Shared episode gradient (v1.2.308): was allocated
 *  fresh per episode row composition x3. Same colours. */
private val episodeGradientBrush = Brush.horizontalGradient(
    listOf(
        Color(0xFFFF5CA8),
        Color(0xFFB388FF),
        Color(0xFF4DD8FF),
    ),
)

/** Bounded episode-title layout cache (v1.2.308): the
 *  multi-scale measured fit was remembered only while
 *  composed, so scrolling back re-measured every title.
 *  Keyed by title/badge/width/fontScale; same layout. */
private object EpisodeTitleLayoutCache {
    private val cache = object :
        LinkedHashMap<String, Pair<Float, List<String>>>(
            64, 0.75f, true,
        ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<
                String, Pair<Float, List<String>>>,
        ): Boolean = size > 256
    }
    @Synchronized fun get(key: String) = cache[key]
    @Synchronized fun put(
        key: String,
        value: Pair<Float, List<String>>,
    ) { cache[key] = value }
}

/**
 * Episode title with the E badge beside its first line and any
 * following lines flowing full width UNDER the badge (Mohammed,
 * 2026-12-17): never cut off, never stacked narrow, never behind
 * Play. Plain Row/Column of normal Texts only -- no inline
 * placeholders -- so layout height is always real and nothing can
 * overlap. Split/scale measured once per title/width and
 * remembered.
 *
 * Long dotted filename titles ("The.Lord.of.the.Rings...") are one
 * unbreakable token: the old word-split forced the whole token onto
 * the first line with softWrap off, so it ran cut off behind the
 * Play button (2026-12-18 screenshot). Now separators become spaces
 * for display and any still-too-long token is split by measured
 * characters, so every line provably fits its width.
 */
@Composable
internal fun EpisodeTitleText(title: String, episodeNum: Int) {
    // Remembered style (v1.2.133 stutter fix): a fresh copy() +
    // brush every recomposition invalidated the measured-layout
    // remember below, so EVERY visible episode card re-ran its
    // multi-scale text measurement on every state update during
    // entry/scroll. Animation untouched; layout identical.
    val bodyLarge = MaterialTheme.typography.bodyLarge
    val baseStyle = remember(bodyLarge) {
        bodyLarge.copy(
            fontSize = 15.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Bold,
            brush = episodeGradientBrush,
        )
    }
    val badgeLabel = "E$episodeNum"
    val badgeWidth = 34 + (badgeLabel.length - 2).coerceAtLeast(0) * 8
    val display = remember(title) { EpisodeTitles.displayTitle(title) }
    androidx.compose.foundation.layout.BoxWithConstraints {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val fullPx = with(density) { maxWidth.toPx() }.toInt()
        val firstPx = (fullPx -
            with(density) { (badgeWidth + 6).dp.toPx() }.toInt())
            .coerceAtLeast(1)
        // (scale, lines): first line beside the badge, the rest
        // full width under it. Prefer the largest scale that keeps
        // the title to two lines; a freak-long title wraps to more
        // lines at the smallest scale instead of cutting off.
        val layout = remember(display, baseStyle, fullPx, density.fontScale) {
            val cacheKey = "$display|$episodeNum|$fullPx|" +
                "${density.fontScale}|${baseStyle.fontSize}"
            EpisodeTitleLayoutCache.get(cacheKey)?.let {
                return@remember it
            }
            val words = display.split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .ifEmpty { listOf(display) }
            var chosen: Pair<Float, List<String>> =
                0.68f to listOf(display)
            for (candidate in listOf(1f, 0.93f, 0.86f, 0.79f, 0.72f, 0.68f)) {
                val style = baseStyle.copy(
                    fontSize = baseStyle.fontSize * candidate,
                    lineHeight = baseStyle.lineHeight * candidate,
                )
                fun fits(text: String, widthPx: Int): Boolean =
                    text.isEmpty() || !measurer.measure(
                        text = text,
                        style = style,
                        maxLines = 1,
                        constraints = Constraints(maxWidth = widthPx),
                    ).hasVisualOverflow
                // Longest prefix of [word] that fits [widthPx]
                // (at least one character, so progress is certain).
                fun splitWord(word: String, widthPx: Int): Pair<String, String> {
                    if (fits(word, widthPx)) return word to ""
                    var lo = 1
                    var hi = word.length
                    while (lo < hi) {
                        val mid = (lo + hi + 1) / 2
                        if (fits(word.substring(0, mid), widthPx)) lo = mid
                        else hi = mid - 1
                    }
                    return word.substring(0, lo) to word.substring(lo)
                }
                // Greedy measured lines: first beside the badge,
                // then full width under it. A token wider than its
                // line is character-split, never overflowed.
                val queue = ArrayDeque(words)
                val lines = mutableListOf<String>()
                var widthPx = firstPx
                while (queue.isNotEmpty()) {
                    var line = ""
                    while (queue.isNotEmpty()) {
                        val word = queue.first()
                        val joined =
                            if (line.isEmpty()) word else "$line $word"
                        when {
                            fits(joined, widthPx) -> {
                                line = joined
                                queue.removeFirst()
                            }
                            line.isEmpty() -> {
                                val (head, tail) = splitWord(word, widthPx)
                                line = head
                                queue.removeFirst()
                                if (tail.isNotEmpty()) queue.addFirst(tail)
                                break
                            }
                            else -> break
                        }
                    }
                    if (line.isNotEmpty()) lines.add(line)
                    widthPx = fullPx.coerceAtLeast(1)
                }
                chosen = candidate to lines.ifEmpty { listOf(display) }
                if (lines.size <= 2) break
            }
            EpisodeTitleLayoutCache.put(cacheKey, chosen)
            chosen
        }
        val (scale, lines) = layout
        val style = baseStyle.copy(
            fontSize = baseStyle.fontSize * scale,
            lineHeight = baseStyle.lineHeight * scale,
        )
        Column {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .height(22.dp)
                        .width(badgeWidth.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(NovaColors.accentGradientDiagonal),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        badgeLabel,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                        ),
                        maxLines = 1,
                        softWrap = false,
                        textAlign =
                            androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    lines.first(),
                    style = style,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.weight(1f),
                )
            }
            lines.drop(1).forEach { line ->
                Text(
                    line,
                    style = style,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    }
}
@Composable
internal fun EpisodeRow(
    episode: Episode,
    seriesItem: com.neo.novastream.data.StreamItem? = null,
    index: Int,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    watched: Boolean = false,
    onToggleWatched: () -> Unit = {},
    isNew: Boolean = false,
) {
    // Approved episode preview (Mohammed, 2026-12-17): thumbnail
    // left; E badge beside the full flowing gradient title; the
    // time/date in a centred gradient pill below the title (no
    // clock icon, clear gap, never overlapping); Play stacked
    // above download with a small balanced gap; then the smaller
    // complete-sentence description with gradient Read more.
    // Static layout only, summary/title scale remembered, so
    // episode scrolling stays stutter-free.
    GlassCard(
        onClick = onPlay,
        pressScale = 0.955f,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .bouncyEntrance(index, key = episode.id),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(10.dp),
    ) {
        Column {
        Row(
            verticalAlignment = Alignment.Top,
        ) {
            Box {
                // Batch 4/6: one still URL decided in :data
                // (own still, else series-record backdrop —
                // E1 with no still paints the same record
                // picture as the hero). Stylish titled
                // monogram if no art exists anywhere — never
                // the plain green TV placeholder.
                if (seriesItem != null) {
                    EpisodeStillImage(
                        seriesItem = seriesItem,
                        episodeIcon = episode.icon,
                        season = episode.season,
                        episodeNum = episode.episodeNum,
                        title = episode.title,
                        modifier = Modifier
                            .size(width = 104.dp, height = 64.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                } else {
                    PosterImage(
                        url = episode.icon,
                        type = ContentType.SERIES,
                        title = episode.title,
                        thumb = true,
                        modifier = Modifier
                            .size(width = 104.dp, height = 64.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                }
                // Watched toggle on the thumbnail corner: same card
                // height/layout as the approved episode design.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(
                            if (watched) {
                                NovaColors.accentGradient
                            } else {
                                Brush.linearGradient(
                                    listOf(
                                        Color.Black.copy(alpha = 0.55f),
                                        Color.Black.copy(alpha = 0.55f),
                                    )
                                )
                            }
                        )
                        .clickable { onToggleWatched() }
                        .semantics {
                            contentDescription = if (watched) {
                                L10n.t("Watched. Tap to mark unwatched")
                            } else {
                                L10n.t("Mark episode watched")
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = Color.White.copy(
                            alpha = if (watched) 1f else 0.65f
                        ),
                        modifier = Modifier.size(16.dp),
                    )
                }
                if (isNew) {
                    NewBadge(
                        "NEW",
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(4.dp),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                    EpisodeTitleText(episode.title, episode.episodeNum)
                    val meta = remember(
                        episode.durationSecs, episode.releaseDate,
                    ) {
                        listOf(
                            formatDuration(episode.durationSecs),
                            episode.releaseDate.take(10),
                        ).filter { it.isNotBlank() }.joinToString(" · ")
                    }
                    if (meta.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .wrapContentWidth()
                                .clip(RoundedCornerShape(50))
                                .border(
                                    width = 1.dp,
                                    brush = episodeGradientBrush,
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
                                    brush = episodeGradientBrush,
                                ),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Visible,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
            }
            Spacer(Modifier.width(8.dp))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(NovaColors.accentGradientDiagonal),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = L10n.t("Play episode"),
                        tint = Color.White,
                    )
                }
                Spacer(Modifier.height(4.dp))
                // 48dp minimum touch target (Phase 7
                // accessibility): was 36dp, below the
                // Material minimum; icon visual unchanged.
                IconButton(
                    onClick = onDownload,
                    modifier = Modifier
                        .minimumInteractiveComponentSize(),
                ) {
                    Icon(
                        Icons.Filled.Download,
                        contentDescription = L10n.t("Download episode"),
                    )
                }
            }
        }
        if (episode.plot.isNotBlank()) {
            val summary = remember(episode.id, episode.plot) {
                episodeSummary(episode.plot)
            }
            var showFullPlot by remember(episode.id) { mutableStateOf(false) }
            val plotInteraction = remember(episode.id) {
                MutableInteractionSource()
            }
            val plotText = remember(summary) {
                if (!summary.trimmed) {
                    AnnotatedString(summary.text)
                } else {
                    buildAnnotatedString {
                        append(summary.text)
                        append("  ")
                        withStyle(
                            SpanStyle(
                                brush = episodeGradientBrush,
                                fontWeight = FontWeight.Bold,
                            ),
                        ) { append(L10n.t("Read more")) }
                    }
                }
            }
            Text(
                plotText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // Compact card: at most four lines, static height
                // from the first frame (no layout animation).
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .then(
                        if (summary.trimmed) {
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(
                                    interactionSource = plotInteraction,
                                    indication = null,
                                ) { showFullPlot = true }
                                .semantics {
                                    contentDescription =
                                        L10n.t("Read full episode description")
                                }
                        } else {
                            Modifier
                        },
                    ),
            )
            if (showFullPlot) {
                val meta = listOf(
                    "E${episode.episodeNum}",
                    formatDuration(episode.durationSecs),
                    episode.releaseDate.take(10),
                ).filter { it.isNotBlank() }.joinToString(" · ")
                NovaDialog(
                    onDismissRequest = { showFullPlot = false },
                    icon = Icons.Filled.Description,
                    title = episode.title,
                    subtitle = meta,
                    buttons = {
                        GlassButton(
                            text = L10n.t("Close"),
                            onClick = { showFullPlot = false },
                            modifier = Modifier.weight(1f), compact = true,
                        )
                        GradientButton(
                            text = L10n.t("Play"), fitText = true,
                            modifier = Modifier.weight(1.15f),
                            onClick = {
                                showFullPlot = false
                                onPlay()
                            },
                        )
                    },
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        NovaDialogText(episode.plot.trim())
                    }
                }
            }
        }
        }
    }
}

// ---------------------------------------------------------------- Profiles

/** System back / swipe-back on Manage profiles returns to the
 *  underlying section (Settings or Home) instead of quitting the
 *  app. Disabled while a dialog is open — dialogs handle their
 *  own back — and on first run (no profiles yet, nowhere to go). */
internal fun profilesBackEnabled(
    canGoBack: Boolean,
    showEditor: Boolean,
    confirmDelete: Boolean,
): Boolean = canGoBack && !showEditor && !confirmDelete

@Composable
fun ProfilesScreen(
    vm: AppViewModel,
    state: UiState,
    canGoBack: Boolean,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    var editing by remember { mutableStateOf<Profile?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Profile?>(null) }

    BackHandler(
        enabled = profilesBackEnabled(canGoBack, showEditor, confirmDelete != null),
    ) { onBack() }

    Box(modifier = Modifier.fillMaxSize()) {
        AmbientBackdrop(modifier = Modifier.fillMaxSize())
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canGoBack) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = L10n.t("Back"))
                }
            }
            NovaLogo(size = 52.dp)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(L10n.t("Streamora"),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    "Player only — add your own Xtream Codes account or M3U playlist. " +
                        "No content or servers are included.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            itemsIndexed(state.profiles, key = { _, item -> item.id }, contentType = { _, _ -> "profile" }) { profileIndex, profile ->
                val isActive = profile.id == state.activeProfileId
                GlassCard(
                    onClick = {
                        vm.switchProfile(profile.id)
                        onDone()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    profile.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                if (isActive) {
                                    Spacer(Modifier.width(8.dp))
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = L10n.t("Active"),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Text(
                                when (profile.type) {
                                    ProfileType.XTREAM ->
                                        "${profile.server} · ${profile.username}"
                                    ProfileType.M3U -> "M3U playlist"
                                    ProfileType.STALKER ->
                                        "MAG Portal · " +
                                            StalkerIntegration
                                                .maskedMacFor(profile)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // Reorder: persisted list order is the
                        // display/switch order everywhere.
                        // Named actions, not bare arrows
                        // (audit2 #45).
                        IconButton(
                            onClick = { vm.moveProfile(profile.id, -1) },
                            enabled = profileIndex > 0,
                            modifier = Modifier.semantics(
                                mergeDescendants = true,
                            ) {
                                contentDescription = L10n.t(
                                    "Move ${profile.name} up",
                                )
                            },
                        ) {
                            Text("↑", style = MaterialTheme.typography.titleMedium)
                        }
                        IconButton(
                            onClick = { vm.moveProfile(profile.id, 1) },
                            enabled = profileIndex < state.profiles.lastIndex,
                            modifier = Modifier.semantics(
                                mergeDescendants = true,
                            ) {
                                contentDescription = L10n.t(
                                    "Move ${profile.name} down",
                                )
                            },
                        ) {
                            Text("↓", style = MaterialTheme.typography.titleMedium)
                        }
                        IconButton(onClick = {
                            editing = profile
                            showEditor = true
                        }) {
                            Icon(Icons.Filled.Edit, contentDescription = L10n.t("Edit profile"))
                        }
                        IconButton(onClick = { confirmDelete = profile }) {
                            Icon(Icons.Filled.Delete, contentDescription = L10n.t("Delete profile"))
                        }
                    }
                }
            }
            item {
                GradientButton(
                    text = L10n.t("Add profile"),
                    onClick = {
                        editing = null
                        showEditor = true
                    },
                    icon = Icons.Filled.Add,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        }
    }

    if (showEditor) {
        ProfileEditorDialog(
            vm = vm,
            existing = editing,
            onDismiss = { showEditor = false },
            onSaved = {
                showEditor = false
                onDone()
            },
        )
    }

    confirmDelete?.let { profile ->
        NovaDialog(
            onDismissRequest = { confirmDelete = null },
            icon = Icons.Filled.Delete,
            title = "Delete profile?",
            subtitle = "Profile",
            danger = true,
            buttons = {
                GlassButton(
                    text = L10n.t("Cancel"),
                    onClick = { confirmDelete = null },
                    modifier = Modifier.weight(1f), compact = true,
                )
                DangerButton(
                    text = L10n.t("Delete"),
                    icon = Icons.Filled.Delete,
                    onClick = {
                        vm.deleteProfile(profile.id)
                        confirmDelete = null
                    },
                    modifier = Modifier.weight(1.15f),
                )
            },
        ) {
            NovaDialogText(
                "\"${profile.name}\" and its saved login will be removed."
            )
        }
    }
}

/**
 * Cleartext-login warning (audit F): XtreamApi classifies the
 * entered server — scheme-less "host:8080" normalizes to http
 * and must warn too (the old check only matched an explicit
 * "http://" prefix). Local-network servers get softer
 * wording; https/blank warn about nothing. Same error-text
 * design as the previous warning.
 */
@Composable
private fun CleartextLoginWarning(rawServer: String) {
    val text = when (XtreamApi.cleartextLoginRisk(rawServer)) {
        CleartextLoginRisk.PUBLIC ->
            "HTTP server: login details travel unencrypted. " +
                "Use HTTPS if your provider offers it."
        CleartextLoginRisk.LOCAL_NETWORK ->
            "HTTP server on your local network: login details " +
                "travel unencrypted on this network."
        CleartextLoginRisk.NONE -> null
    } ?: return
    Text(
        text,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
internal fun ProfileEditorDialog(
    vm: AppViewModel,
    existing: Profile?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var type by remember { mutableStateOf(existing?.type ?: ProfileType.XTREAM) }
    var server by remember { mutableStateOf(existing?.server ?: "") }
    var username by remember { mutableStateOf(existing?.username ?: "") }
    var password by remember {
        mutableStateOf(existing?.let { vm.passwordFor(it) } ?: "")
    }
    var m3uUrl by remember { mutableStateOf(existing?.m3uUrl ?: "") }
    var mac by remember {
        mutableStateOf(
            existing?.takeIf { it.type == ProfileType.STALKER }
                ?.let { StalkerIntegration.macFor(it) } ?: "",
        )
    }
    var backupServer by remember { mutableStateOf(existing?.backupServer ?: "") }
    var showPassword by remember(existing?.id) { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testOk by remember { mutableStateOf<Boolean?>(null) }
    var testDiagnostic by remember { mutableStateOf<LoginDiagnostic?>(null) }
    var alternatePreset by remember { mutableStateOf<String?>(null) }
    var workedPreset by remember { mutableStateOf<String?>(null) }
    var accountLink by remember { mutableStateOf("") }
    var linkMessage by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    fun applyAccountLink(raw: String) {
        val parsed = MediumLater.parseAccountLink(raw)
        if (parsed == null) {
            linkMessage = "That link was not recognised. Paste an " +
                "Xtream get.php link, an M3U playlist URL, or " +
                "\"server username password\"."
            return
        }
        type = parsed.type
        if (parsed.type == ProfileType.XTREAM) {
            server = parsed.server
            username = parsed.username
            if (parsed.password.isNotBlank()) password = parsed.password
        } else {
            m3uUrl = parsed.m3uUrl
        }
        if (name.isBlank() && parsed.name.isNotBlank()) {
            name = parsed.name
        }
        linkMessage = "Link applied — check the fields, then Save."
    }

    // QR scan via an installed scanner app (ZXing intent). No
    // camera permission or scanner library is bundled; without a
    // scanner app the paste field above takes the QR payload text.
    val qrLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val scanned = result.data?.getStringExtra("SCAN_RESULT")
        if (!scanned.isNullOrBlank()) {
            accountLink = scanned
            applyAccountLink(scanned)
        }
    }
    // M3U file import: copy into app storage so the profile keeps
    // working after the picked file moves; validate by parsing.
    val m3uFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = readImportTextCapped(
                            context.contentResolver
                                .openInputStream(uri),
                            MAX_M3U_IMPORT_BYTES,
                        )
                        val catalog = com.neo.novastream.data.XtreamApi(
                            AppSettings.DEFAULT_UA
                        ).parseM3u(text)
                        val dir = java.io.File(context.filesDir, "m3u")
                            .apply { mkdirs() }
                        val file = java.io.File(
                            dir,
                            "playlist_" + System.currentTimeMillis() +
                                ".m3u",
                        )
                        file.writeText(text)
                        val count = catalog.live.size +
                            catalog.vod.size + catalog.series.size
                        "file://${file.absolutePath}" to count
                    }
                }
                outcome.onSuccess { (fileUrl, count) ->
                    type = ProfileType.M3U
                    m3uUrl = fileUrl
                    if (name.isBlank()) name = "Imported playlist"
                    linkMessage = "Playlist file imported " +
                        "($count entries). Tap Save."
                }.onFailure {
                    linkMessage = "That file is not a readable " +
                        "M3U playlist."
                }
            }
        }
    }

    fun buildProfile(): Profile = Profile(
        id = existing?.id ?: vm.newProfileId(),
        name = name.ifBlank { "My profile" },
        type = type,
        server = server.trim(),
        username = username.trim(),
        passwordEnc = existing?.passwordEnc ?: "",
        m3uUrl = m3uUrl.trim(),
        backupServer = backupServer.trim(),
        // Never drop identity/secret fields on edit
        // (integration K): sync UUID and the encrypted MAC
        // survive; saveProfile re-encrypts a changed MAC.
        stalkerMacEnc = existing?.stalkerMacEnc ?: "",
        syncId = existing?.syncId ?: "",
    )

    val valid = when (type) {
        ProfileType.XTREAM -> server.isNotBlank() && username.isNotBlank() && password.isNotBlank()
        ProfileType.M3U -> m3uUrl.isNotBlank()
        ProfileType.STALKER -> server.isNotBlank() &&
            com.neo.novastream.data.StalkerPortal.isValidMac(mac)
    }
    // The secret handed to test/save: password, or MAC for MAG.
    val secret = if (type == ProfileType.STALKER) mac else password

    NovaDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Filled.Person,
        title = if (existing == null) "Add profile" else "Edit profile",
        subtitle = L10n.t("Your server login"),
        buttons = {
            GlassButton(
                text = L10n.t("Cancel"), onClick = onDismiss,
                modifier = Modifier.weight(1f), compact = true,
            )
            GradientButton(
                text = if (existing == null) "Add profile" else "Save changes", fitText = true,
                modifier = Modifier.weight(1.15f),
                enabled = valid,
                onClick = {
                    vm.saveProfile(buildProfile(), secret, makeActive = true)
                    onSaved()
                },
            )
        },
    ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // Cap the form, not the whole dialog: without this
                    // the tall editor pushed Cancel/Add below the
                    // screen, so a successful test looked like there
                    // was no way to save the new server.
                    .heightIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NovaChip(label = L10n.t("Xtream Codes"), selected = type == ProfileType.XTREAM, onClick = { type = ProfileType.XTREAM })
                    NovaChip(label = L10n.t("M3U playlist"), selected = type == ProfileType.M3U, onClick = { type = ProfileType.M3U })
                    NovaChip(label = L10n.t("MAG Portal"), selected = type == ProfileType.STALKER, onClick = { type = ProfileType.STALKER })
                }
                // Paste an account link / QR payload, scan a QR with
                // an installed scanner, or import an M3U file.
                OutlinedTextField(
                    value = accountLink,
                    onValueChange = { accountLink = it },
                    label = { Text(L10n.t("Paste account link or QR text")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = novaFieldColors(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(
                        text = L10n.t("Apply link"), small = true, compact = true,
                        enabled = accountLink.isNotBlank(),
                        onClick = { applyAccountLink(accountLink) },
                    )
                    GlassButton(
                        text = L10n.t("Scan QR"), small = true, compact = true,
                        onClick = {
                            val intent = Intent(
                                "com.google.zxing.client.android.SCAN"
                            ).apply {
                                putExtra("SCAN_MODE", "QR_CODE_MODE")
                            }
                            runCatching { qrLauncher.launch(intent) }
                                .onFailure {
                                    linkMessage = "No QR scanner app " +
                                        "found — paste the QR text " +
                                        "above instead."
                                }
                        },
                    )
                    GlassButton(
                        text = L10n.t("Import M3U file"), small = true,
                        compact = true,
                        onClick = {
                            runCatching {
                                m3uFileLauncher.launch(arrayOf("*/*"))
                            }
                        },
                    )
                }
                linkMessage?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.profile_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = novaFieldColors(),
                )
                if (type == ProfileType.XTREAM) {
                    OutlinedTextField(
                        value = server,
                        onValueChange = { server = it },
                        label = { Text(L10n.t("Server (http://host:port)")) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                    )
                    CleartextLoginWarning(server)
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text(stringResource(R.string.username)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(stringResource(R.string.password)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                        ),
                        visualTransformation = if (showPassword) VisualTransformation.None
                        else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Filled.VisibilityOff
                                    else Icons.Filled.Visibility,
                                    contentDescription = if (showPassword) L10n.t("Hide password") else L10n.t("Show password"),
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                    )
                    LoginDiagnostics.passwordWhitespaceWarning(password)?.let { warning ->
                        Text(
                            warning,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    OutlinedTextField(
                        value = backupServer,
                        onValueChange = { backupServer = it },
                        label = { Text(L10n.t("Backup server (optional, auto-failover)")) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                    )
                    CleartextLoginWarning(backupServer)
                } else if (type == ProfileType.STALKER) {
                    OutlinedTextField(
                        value = server,
                        onValueChange = { server = it },
                        label = { Text(L10n.t("Portal address")) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                    )
                    CleartextLoginWarning(server)
                    OutlinedTextField(
                        value = mac,
                        onValueChange = { mac = it },
                        label = { Text(L10n.t("MAC address")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                    )
                } else {
                    OutlinedTextField(
                        value = if (m3uUrl.startsWith("file://")) {
                            "Imported playlist file"
                        } else m3uUrl,
                        onValueChange = { m3uUrl = it },
                        label = { Text(L10n.t("M3U playlist URL or imported file")) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                    )
                    // Playlist URLs often embed the login too.
                    if (!m3uUrl.startsWith("file://")) {
                        CleartextLoginWarning(m3uUrl)
                    }
                }
                fun runTest(alternate: String? = null) {
                    testing = true
                    testResult = null
                    testDiagnostic = null
                    workedPreset = null
                    scope.launch {
                        vm.testProfile(buildProfile(), secret, alternate)
                            .onSuccess { result ->
                                testOk = true
                                alternatePreset = null
                                if (alternate != null) workedPreset = alternate
                                val account = result.account
                                testResult = buildString {
                                    if (account != null) {
                                        append("Connected")
                                        if (result.viaBackup) append(" via backup server")
                                        append(". Status: ").append(account.status)
                                        if (account.expDate > 0) {
                                            append(", expires ")
                                            append(formatEpochDate(account.expDate))
                                        }
                                        append('.')
                                    } else if (type == ProfileType.STALKER) {
                                        append("Portal accepted the MAC address.")
                                    } else {
                                        append("Playlist loaded successfully.")
                                    }
                                    if (alternate != null) {
                                        append(" The ").append(alternate)
                                        append(" user-agent worked on the same server.")
                                    }
                                    if (result.viaBackup && result.primaryErrorMessage != null) {
                                        append(" Primary failed: ")
                                        append(result.primaryErrorMessage)
                                    }
                                }
                            }
                            .onFailure { error ->
                                testOk = false
                                testResult = error.message ?: "Connection failed"
                                val htmlError = generateSequence(error) { it.cause }
                                    .filterIsInstance<LoginHtmlException>()
                                    .firstOrNull()
                                testDiagnostic = htmlError?.diagnostic
                                alternatePreset = if (htmlError != null && type == ProfileType.XTREAM) {
                                    LoginDiagnostics.alternatePreset(
                                        alternate ?: vm.currentUserAgentPreset()
                                    )
                                } else null
                            }
                        testing = false
                    }
                }
                GlassButton(
                    text = if (testing) "Testing…" else "Test connection",
                    onClick = { runTest() },
                    enabled = valid && !testing,
                    modifier = Modifier.fillMaxWidth(),
                )
                testResult?.let { result ->
                    Text(
                        result,
                        color = if (testOk == true) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                alternatePreset?.let { preset ->
                    GlassButton(
                        text = "Retry with $preset user agent",
                        onClick = { runTest(preset) },
                        enabled = valid && !testing,
                        modifier = Modifier.fillMaxWidth(),
                        compact = true,
                    )
                }
                workedPreset?.let { preset ->
                    GlassButton(
                        text = "Use $preset user agent",
                        onClick = {
                            vm.applyUserAgentPreset(preset)
                            NovaToast.makeText(
                                context,
                                "$preset user agent saved",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        compact = true,
                    )
                }
                testDiagnostic?.let { diagnostic ->
                    GlassButton(
                        text = "Copy error details",
                        onClick = {
                            val version = runCatching {
                                context.packageManager
                                    .getPackageInfo(context.packageName, 0)
                                    .versionName
                            }.getOrNull().orEmpty()
                            clipboard.setText(
                                AnnotatedString(
                                    diagnostic.copyableDetails(
                                        appVersion = version,
                                        userAgentPreset = vm.currentUserAgentPreset(),
                                    )
                                )
                            )
                            NovaToast.makeText(
                                context,
                                "Error details copied (no credentials)",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        compact = true,
                    )
                }
                // The action Mohammed asked for, right where the
                // test result lands: no hunting for a footer that
                // used to sit below the screen. Same save path as
                // the dialog footer.
                GradientButton(
                    text = if (existing == null) "Add profile"
                    else "Save changes",
                    icon = Icons.Filled.Check,
                    onClick = {
                        vm.saveProfile(
                            buildProfile(), secret,
                            makeActive = true,
                        )
                        onSaved()
                    },
                    enabled = valid && !testing,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!valid) {
                    Text(
                        when (type) {
                            ProfileType.XTREAM ->
                                "Fill server, username and password to add it."
                            ProfileType.M3U ->
                                "Add a playlist URL or file to add it."
                            ProfileType.STALKER ->
                                "Add the portal address and a valid MAC address."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
    }
}

// ---------------------------------------------------------------- Downloads

/**
 * Stylish bulk download actions (v1.2.100): gradient Stop-all
 * pill beside a destructive magenta Delete-all pill. Either can
 * be hidden by passing a null label (e.g. nothing downloading).
 *
 * v1.2.169 (Mohammed-approved preview): on the Downloads page
 * the orphan Clean up pill joins this row inside the storage
 * card — every present pill takes an equal weight(1f) slot so
 * the row fills the card width with no empty side gaps, at the
 * approved low 36dp height. A single remaining pill fills the
 * whole row. The title-page caller keeps the default 50dp.
 */
@Composable
internal fun DownloadBulkActions(
    stopLabel: String?,
    deleteLabel: String?,
    onStopAll: () -> Unit,
    onDeleteAll: () -> Unit,
    modifier: Modifier = Modifier,
    cleanupLabel: String? = null,
    onCleanup: () -> Unit = {},
    lowHeight: Boolean = false,
) {
    if (cleanupLabel == null && stopLabel == null &&
        deleteLabel == null
    ) {
        return
    }
    val pillHeight = if (lowHeight) 36.dp else 50.dp
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(
            if (lowHeight) 7.dp else 10.dp,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (cleanupLabel != null) {
            GradientButton(
                text = cleanupLabel,
                onClick = onCleanup,
                icon = Icons.Filled.Delete,
                fitText = true,
                minHeight = pillHeight,
                modifier = Modifier.weight(1f),
            )
        }
        if (stopLabel != null) {
            GradientButton(
                text = stopLabel,
                onClick = onStopAll,
                icon = Icons.Filled.Stop,
                fitText = true,
                minHeight = pillHeight,
                modifier = Modifier.weight(1f),
            )
        }
        if (deleteLabel != null) {
            val interaction = remember { MutableInteractionSource() }
            val shape = RoundedCornerShape(50)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .pressBounce(interaction, 0.96f)
                    .clip(shape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF8E2DE2), Color(0xFFFF416C)),
                        ),
                    )
                    .border(
                        0.75.dp,
                        Brush.horizontalGradient(
                            listOf(
                                Color(0xFFFFB3C7).copy(alpha = 0.8f),
                                Color(0xFFFF416C).copy(alpha = 0.45f),
                                Color(0xFFFFB3C7).copy(alpha = 0.8f),
                            ),
                        ),
                        shape,
                    )
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                    ) { onDeleteAll() }
                    .heightIn(min = pillHeight)
                    .padding(
                        horizontal = 10.dp,
                        vertical = if (lowHeight) 4.dp else 8.dp,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                // Shrink-to-fit like GradientButton's fitText:
                // with Clean up + Stop all + Delete all sharing
                // the row, the label scales down instead of
                // clipping at the pill edge.
                androidx.compose.foundation.layout.BoxWithConstraints(
                    contentAlignment = Alignment.Center,
                ) {
                    val measurer = rememberTextMeasurer()
                    val density = LocalDensity.current
                    val baseStyle =
                        MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                        )
                    val iconSpace = if (lowHeight) 24.dp else 26.dp
                    val availablePx = with(density) {
                        (maxWidth - iconSpace).toPx()
                    }
                    val measuredPx = remember(
                        deleteLabel, baseStyle, density.fontScale,
                    ) {
                        measurer.measure(
                            deleteLabel, baseStyle,
                            maxLines = 1, softWrap = false,
                        ).size.width
                    }
                    val scale = if (measuredPx > 0 &&
                        availablePx > 0
                    ) {
                        (availablePx * 0.98f / measuredPx)
                            .coerceIn(0.50f, 1f)
                    } else {
                        1f
                    }
                    Row(
                        verticalAlignment =
                            Alignment.CenterVertically,
                        horizontalArrangement =
                            Arrangement.Center,
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(
                                if (lowHeight) 17.dp else 19.dp,
                            ),
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            deleteLabel,
                            color = Color.White,
                            style = baseStyle.copy(
                                fontSize =
                                    baseStyle.fontSize * scale,
                            ),
                            textAlign = androidx.compose.ui.text
                                .style.TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}


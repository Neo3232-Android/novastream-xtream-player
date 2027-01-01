package com.neo.novastream.player

import com.neo.novastream.ui.L10n

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neo.novastream.data.Catchup
import com.neo.novastream.data.Category
import com.neo.novastream.data.ChannelDrawer
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.StreamItem
import com.neo.novastream.ui.GlassIconButton
import com.neo.novastream.ui.LiveBadge
import com.neo.novastream.ui.NovaChip
import com.neo.novastream.ui.NovaColors
import com.neo.novastream.ui.NovaSearchField
import com.neo.novastream.ui.PosterImage
import com.neo.novastream.ui.popEntrance
import java.text.SimpleDateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * In-player live panels (Batch B): the channel drawer and the
 * catch-up browser, in the player's existing premium glass style.
 *
 * Performance rules (no stutter while video plays):
 *  - filtering/search/category counts run on Dispatchers.Default,
 *    debounced, and the rendered list is capped;
 *  - rows are fixed-height LazyColumn items with lazy logos, so
 *    scrolling never relayouts neighbours;
 *  - now/next EPG is fetched only for rows that stay visible for
 *    a beat, then cached for the drawer session (the ViewModel
 *    cache + shared M3U guide sit behind [onFetchEpg]);
 *  - no per-row entrance animation is added — animation v2 is
 *    untouched; only the panel itself slides/fades with the
 *    existing spring specs (wired by the caller).
 */

@Composable
fun ChannelDrawerPanel(
    channels: List<StreamItem>,
    categories: List<Category>,
    currentChannelId: String,
    favoriteIds: Set<String>,
    recentIds: List<String>,
    onFetchEpg: suspend (String) -> List<EpgProgram>,
    onSelect: (StreamItem) -> Unit,
    onToggleFavorite: (StreamItem) -> Unit,
    onCatchup: (StreamItem) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by remember { mutableStateOf(ChannelDrawer.Tab.ALL) }
    var categoryId by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }

    val categoryCounts by produceState(
        initialValue = emptyList<Pair<Category, Int>>(),
        channels, categories,
    ) {
        value = withContext(Dispatchers.Default) {
            ChannelDrawer.categoriesWithCounts(channels, categories)
        }
    }
    val result by produceState(
        initialValue = ChannelDrawer.Result(emptyList(), 0),
        channels, tab, categoryId, query, favoriteIds, recentIds,
    ) {
        // Debounce keystrokes; the scan itself is off-main and
        // cancellable, so typing never competes with playback.
        if (query.isNotBlank()) delay(180L)
        value = withContext(Dispatchers.Default) {
            ChannelDrawer.filter(
                channels = channels,
                tab = tab,
                categoryId = categoryId,
                query = query,
                favoriteIds = favoriteIds,
                recentIds = recentIds,
            )
        }
    }

    // Now/next per channel, drawer-session cache. Only visible
    // rows request (after a short settle), so a fast fling does
    // not fire an EPG request per channel passed.
    val epgByChannel = remember {
        mutableStateMapOf<String, List<EpgProgram>>()
    }
    val nowSec = System.currentTimeMillis() / 1000

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable { onDismiss() },
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(0.92f)
                .widthIn(max = 430.dp)
                .background(NovaColors.InkRaised)
                .border(
                    1.dp, NovaColors.glassBorderSoft,
                    RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
                )
                // Consume taps so touching the panel never
                // dismisses it through the scrim behind.
                .clickable(
                    interactionSource = remember {
                        MutableInteractionSource()
                    },
                    indication = null,
                ) {}
                .windowInsetsPadding(
                    WindowInsets.displayCutout
                        .union(WindowInsets.statusBars)
                        .union(WindowInsets.navigationBars),
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(NovaColors.accentGradientDiagonal),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.LiveTv,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(L10n.t("Channels"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = NovaColors.TextPrimary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    Text(
                        "${result.totalMatches} channels",
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
                GlassIconButton(
                    icon = Icons.Filled.Close,
                    contentDescription = L10n.t("Close channel list"),
                    onClick = onDismiss,
                    size = 42.dp,
                    iconSize = 20.dp,
                )
            }
            Spacer(Modifier.height(12.dp))
            NovaSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search channels",
                modifier = Modifier.fillMaxWidth(),
                gradientBorder = true,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NovaChip(
                    label = L10n.t("All"),
                    selected = tab == ChannelDrawer.Tab.ALL,
                    modifier = Modifier.weight(1f),
                    fillWidth = true,
                ) { tab = ChannelDrawer.Tab.ALL }
                NovaChip(
                    label = "Favorites",
                    selected = tab == ChannelDrawer.Tab.FAVORITES,
                    modifier = Modifier.weight(1f),
                    fillWidth = true,
                ) { tab = ChannelDrawer.Tab.FAVORITES }
                NovaChip(
                    label = L10n.t("Recent"),
                    selected = tab == ChannelDrawer.Tab.RECENT,
                    modifier = Modifier.weight(1f),
                    fillWidth = true,
                ) { tab = ChannelDrawer.Tab.RECENT }
            }
            if (categoryCounts.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 4.dp),
                ) {
                    item(key = "all_categories") {
                        NovaChip(
                            label = "All categories",
                            selected = categoryId == null,
                        ) { categoryId = null }
                    }
                    items(
                        categoryCounts,
                        key = { "cat_${it.first.id}" },
                    ) { (category, count) ->
                        NovaChip(
                            label = "${category.name} · $count",
                            selected = categoryId == category.id,
                        ) {
                            categoryId =
                                if (categoryId == category.id) {
                                    null
                                } else {
                                    category.id
                                }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            if (result.channels.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        L10n.t(when {
                            channels.isEmpty() ->
                                "No channels available"
                            tab == ChannelDrawer.Tab.FAVORITES &&
                                query.isBlank() ->
                                "No favorite channels yet — tap the " +
                                    "heart on a channel"
                            tab == ChannelDrawer.Tab.RECENT &&
                                query.isBlank() ->
                                "Channels you watch will appear here"
                            else -> "No channels match"
                        }),
                        color = NovaColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(
                        result.channels,
                        key = { "ch_${it.id}" },
                        contentType = { "channel" },
                    ) { channel ->
                        val programs = epgByChannel[channel.id]
                        LaunchedEffect(channel.id) {
                            if (epgByChannel[channel.id] == null) {
                                delay(350L)
                                val fetched = runCatching {
                                    onFetchEpg(channel.id)
                                }.getOrDefault(emptyList())
                                epgByChannel[channel.id] = fetched
                            }
                        }
                        ChannelDrawerRow(
                            channel = channel,
                            isCurrent = channel.id == currentChannelId,
                            isFavorite = channel.id in favoriteIds,
                            nowProgram = programs?.let {
                                Catchup.nowProgramme(it, nowSec)
                            },
                            nextProgram = programs?.let {
                                Catchup.nextProgramme(it, nowSec)
                            },
                            epgLoaded = programs != null,
                            onSelect = { onSelect(channel) },
                            onToggleFavorite = {
                                onToggleFavorite(channel)
                            },
                            onCatchup = if (channel.tvArchive) {
                                { onCatchup(channel) }
                            } else {
                                null
                            },
                        )
                    }
                    if (result.totalMatches > result.channels.size) {
                        item(key = "more_hint") {
                            Text(
                                "Showing ${result.channels.size} of " +
                                    "${result.totalMatches} — search or " +
                                    "pick a category to narrow it down",
                                color = NovaColors.TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelDrawerRow(
    channel: StreamItem,
    isCurrent: Boolean,
    isFavorite: Boolean,
    nowProgram: EpgProgram?,
    nextProgram: EpgProgram?,
    epgLoaded: Boolean,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    onCatchup: (() -> Unit)?,
) {
    // Fixed height: now/next arriving late must never push the
    // rows below it (reserved two-line programme slot).
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(82.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                if (isCurrent) {
                    NovaColors.InkHighest
                } else {
                    NovaColors.InkCardSoft
                },
            )
            .border(
                1.dp,
                if (isCurrent) {
                    NovaColors.Magenta.copy(alpha = 0.7f)
                } else {
                    NovaColors.glassBorderSoft
                },
                RoundedCornerShape(20.dp),
            )
            .clickable { onSelect() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PosterImage(
            url = channel.icon,
            type = ContentType.LIVE,
            title = channel.name,
            fitLogo = true,
            thumb = true,
            modifier = Modifier
                .size(width = 68.dp, height = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.06f)),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    channel.name,
                    color = NovaColors.TextPrimary,
                    fontWeight = if (isCurrent) {
                        FontWeight.ExtraBold
                    } else {
                        FontWeight.Bold
                    },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isCurrent) {
                    Spacer(Modifier.width(8.dp))
                    LiveBadge()
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                L10n.t(when {
                    nowProgram != null -> "Now: ${nowProgram.title}"
                    epgLoaded -> "No programme guide"
                    else -> "Loading guide…"
                }),
                color = NovaColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                nextProgram?.let { "Next: ${it.title}" } ?: " ",
                color = NovaColors.TextSecondary.copy(alpha = 0.75f),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onCatchup != null) {
            IconButton(onClick = onCatchup, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Filled.History,
                    contentDescription = L10n.t("Catch-up for ${channel.name}"),
                    tint = NovaColors.Cyan,
                )
            }
        }
        IconButton(
            onClick = onToggleFavorite,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                if (isFavorite) {
                    Icons.Filled.Favorite
                } else {
                    Icons.Filled.FavoriteBorder
                },
                contentDescription = if (isFavorite) {
                    L10n.t("Remove ${channel.name} from favorites")
                } else {
                    L10n.t("Add ${channel.name} to favorites")
                },
                tint = if (isFavorite) {
                    NovaColors.Magenta
                } else {
                    NovaColors.TextSecondary
                },
            )
        }
    }
}

/**
 * Catch-up browser: day chips + programme list for one archive
 * channel, with Start Over (on-air programme) and Go Live (when
 * the current playback is catch-up) in the header.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatchupSheet(
    channel: StreamItem,
    programs: List<EpgProgram>?,
    isCurrentCatchup: Boolean,
    onPlayProgram: (EpgProgram) -> Unit,
    onStartOver: () -> Unit,
    onGoLive: () -> Unit,
    onDismiss: () -> Unit,
) {
    val nowSec = System.currentTimeMillis() / 1000
    val days = remember(programs, channel.id) {
        if (programs == null) {
            emptyList()
        } else {
            Catchup.groupByDay(
                programs, nowSec, channel.archiveDurationDays,
            )
        }
    }
    var selectedDay by remember(channel.id, days.size) {
        mutableStateOf(days.lastOrNull()?.first)
    }
    val dayPrograms = days.firstOrNull { it.first == selectedDay }
        ?.second.orEmpty()
    val nowProgram = programs?.let { Catchup.nowProgramme(it, nowSec) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
        ),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = NovaColors.InkRaised,
        contentColor = NovaColors.TextPrimary,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 2.dp)
                    .size(width = 44.dp, height = 5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(NovaColors.accentGradient),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .popEntrance(50L)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 22.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PosterImage(
                    url = channel.icon,
                    type = ContentType.LIVE,
                    title = channel.name,
                    fitLogo = true,
                    thumb = true,
                    modifier = Modifier
                        .size(width = 64.dp, height = 46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.06f)),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        channel.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = NovaColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        L10n.t("Catch-up · last " +
                            "${channel.archiveDurationDays.coerceAtLeast(1)} " +
                            if (channel.archiveDurationDays == 1) {
                                "day"
                            } else {
                                "days"
                            }),
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.TextSecondary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CatchupActionPill(
                    label = L10n.t("Start Over"),
                    icon = { tint ->
                        Icon(
                            Icons.Filled.Replay,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(19.dp),
                        )
                    },
                    primary = !isCurrentCatchup,
                    modifier = Modifier.weight(1f),
                    onClick = onStartOver,
                )
                CatchupActionPill(
                    label = L10n.t("Go Live"),
                    icon = { tint ->
                        Icon(
                            Icons.Filled.LiveTv,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(19.dp),
                        )
                    },
                    primary = isCurrentCatchup,
                    modifier = Modifier.weight(1f),
                    onClick = onGoLive,
                )
            }
            if (nowProgram != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    L10n.t(
                        "On now: ${nowProgram.title} · " +
                            "${formatClock(nowProgram.start)} – " +
                            formatClock(nowProgram.end),
                    ),
                    color = NovaColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(14.dp))
            when {
                programs == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment =
                                Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator(
                                color = NovaColors.Magenta,
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(L10n.t("Loading programme guide…"),
                                color = NovaColors.TextSecondary,
                            )
                        }
                    }
                }
                days.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "No programme guide for this channel, so " +
                                "past programmes can't be listed. " +
                                "Start Over still replays the last " +
                                "two hours.",
                            color = NovaColors.TextSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
                else -> {
                    LazyRow(
                        horizontalArrangement =
                            Arrangement.spacedBy(8.dp),
                    ) {
                        items(days, key = { "day_${it.first}" }) { (day, _) ->
                            NovaChip(
                                label = dayLabel(day, nowSec),
                                selected = day == selectedDay,
                            ) { selectedDay = day }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 8.dp),
                    ) {
                        items(
                            dayPrograms,
                            key = { "prog_${it.start}_${it.title}" },
                            contentType = { "programme" },
                        ) { program ->
                            CatchupProgrammeRow(
                                channel = channel,
                                program = program,
                                nowSec = nowSec,
                                onPlay = { onPlayProgram(program) },
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text(L10n.t("Close")) }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun CatchupActionPill(
    label: String,
    icon: @Composable (Color) -> Unit,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(50))
            .background(
                if (primary) {
                    NovaColors.accentGradientDiagonal
                } else {
                    androidx.compose.ui.graphics.Brush.horizontalGradient(
                        listOf(
                            NovaColors.InkCardSoft,
                            NovaColors.InkCardSoft,
                        ),
                    )
                },
            )
            .border(
                1.dp,
                if (primary) {
                    Color.White.copy(alpha = 0.4f)
                } else {
                    NovaColors.glassBorderSoft
                },
                RoundedCornerShape(50),
            )
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon(if (primary) Color.White else NovaColors.Cyan)
        Spacer(Modifier.width(8.dp))
        Text(
            label,
            color = if (primary) Color.White else NovaColors.TextPrimary,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CatchupProgrammeRow(
    channel: StreamItem,
    program: EpgProgram,
    nowSec: Long,
    onPlay: () -> Unit,
) {
    val state = Catchup.programmeState(channel, program, nowSec)
    val playable = state == Catchup.ProgrammeState.PAST_PLAYABLE ||
        state == Catchup.ProgrammeState.NOW
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                if (state == Catchup.ProgrammeState.NOW) {
                    NovaColors.InkHighest
                } else {
                    NovaColors.InkCardSoft
                },
            )
            .border(
                1.dp,
                if (state == Catchup.ProgrammeState.NOW) {
                    NovaColors.Magenta.copy(alpha = 0.65f)
                } else {
                    NovaColors.glassBorderSoft
                },
                RoundedCornerShape(20.dp),
            )
            .clickable(enabled = playable) { onPlay() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.width(86.dp)) {
            Text(
                formatClock(program.start),
                color = NovaColors.TextPrimary,
                fontWeight = FontWeight.ExtraBold,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                "– ${formatClock(program.end)}",
                color = NovaColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                softWrap = false,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                program.title,
                color = NovaColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (program.description.isNotBlank()) {
                Text(
                    program.description,
                    color = NovaColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        when (state) {
            Catchup.ProgrammeState.PAST_PLAYABLE -> Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(NovaColors.accentGradientDiagonal),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = L10n.t("Play ${program.title}"),
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
            Catchup.ProgrammeState.NOW -> LiveBadge()
            Catchup.ProgrammeState.FUTURE -> Text(
                L10n.t("Later"),
                color = NovaColors.TextSecondary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
            else -> Text(
                L10n.t("Expired"),
                color = NovaColors.TextSecondary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private fun formatClock(epochSec: Long): String =
    // App language, not system locale (audit2 #44).
    SimpleDateFormat("HH:mm", L10n.locale())
        .format(Date(epochSec * 1000L))

private fun dayLabel(dayEpochSec: Long, nowEpochSec: Long): String {
    val today = Catchup.localMidnight(
        nowEpochSec, java.util.TimeZone.getDefault(),
    )
    return when (dayEpochSec) {
        today -> L10n.t("Today")
        today - 86_400L -> L10n.t("Yesterday")
        else -> SimpleDateFormat("EEE d MMM", L10n.locale())
            .format(Date(dayEpochSec * 1000L))
    }
}

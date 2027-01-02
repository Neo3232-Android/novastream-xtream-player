package com.neo.novastream.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed as staggeredItemsIndexed
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.isActive
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import com.neo.novastream.ui.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import com.neo.novastream.data.BrowseSnapshotLogic
import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.CatalogReconcile
import com.neo.novastream.data.ComputeOutcome
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.HomeDiscoveryCache
import com.neo.novastream.data.PosterDecodeSize
import com.neo.novastream.data.ArtPrefetch
import com.neo.novastream.data.BrowseWindow
import com.neo.novastream.data.SharedCompute
import com.neo.novastream.data.ExplainedItem
import com.neo.novastream.data.MediumLater
import com.neo.novastream.data.Taste
import com.neo.novastream.data.TasteSeed
import com.neo.novastream.data.TasteSignal
import com.neo.novastream.data.Visibility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neo.novastream.data.AdultFilter
import com.neo.novastream.data.ArtSlot
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.FeaturedCardStyle
import com.neo.novastream.data.CastMember
import com.neo.novastream.data.Category
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.StartSection
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.SmartCollections
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.WatchTogetherSession
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.FiberManualRecord
import com.neo.novastream.player.PlayerHost
import com.neo.novastream.player.PlaybackIntelligence
import com.neo.novastream.player.PlayerScreen
import coil3.request.allowHardware



// Floating nav/rail, hero carousel, Live Now row, update dialog (integration K god split, verbatim from Screens.kt, same package).
/**
 * Leaf collectors for the split UpdateState (structural phase 3):
 * the nav badge and dialog observe update ticks here so percent
 * changes never recompose NovaApp. Visuals unchanged.
 */
@Composable
fun UpdateAwareFloatingGlassNav(
    vm: AppViewModel,
    current: Section,
    onSelect: (Section) -> Unit,
) {
    val update by vm.updateState.collectAsStateWithLifecycle()
    FloatingGlassNav(
        current = current,
        onSelect = onSelect,
        updateAvailable = update.updateAvailable,
    )
}

@Composable
fun UpdateAwareGlassRail(
    vm: AppViewModel,
    current: Section,
    onSelect: (Section) -> Unit,
) {
    val update by vm.updateState.collectAsStateWithLifecycle()
    GlassRail(
        current = current,
        onSelect = onSelect,
        updateAvailable = update.updateAvailable,
    )
}

@Composable
fun UpdateDialogHost(vm: AppViewModel) {
    val update by vm.updateState.collectAsStateWithLifecycle()
    if (update.showUpdateDialog && update.availableUpdates.isNotEmpty()) {
        UpdateDialog(vm = vm, state = update)
    }
}

/** Floating glass bottom navigation with a springy gradient pill. */
@Composable
fun FloatingGlassNav(
    current: Section,
    onSelect: (Section) -> Unit,
    updateAvailable: Boolean = false,
) {
    val dark = LocalNovaDark.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .navigationBarsPadding()
            .shadow(10.dp, RoundedCornerShape(30.dp), clip = false)
            .clip(RoundedCornerShape(30.dp))
            .background(
                if (dark) Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                        MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.95f),
                    )
                ) else Brush.verticalGradient(listOf(NovaColors.lightSurface, NovaColors.lightSurfaceVariant))
            )
            .border(
                1.dp,
                if (dark) NovaColors.glassBorder else NovaColors.lightOutlineVariant,
                RoundedCornerShape(30.dp),
            )
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        // Audit1 #42: unselected tabs were 38dp wide.
        // Touch width is now 48dp wherever the bar fits it
        // (GT 6 and most phones), stepping down only on
        // narrow screens where 6x48 + the selected label
        // physically cannot fit. The visual pill is
        // unchanged: unselected pills are transparent, and
        // the selected pill keeps its exact label width.
        val touchWidth = when {
            androidx.compose.ui.platform.LocalConfiguration
                .current.screenWidthDp >= 390 -> 48.dp
            androidx.compose.ui.platform.LocalConfiguration
                .current.screenWidthDp >= 360 -> 44.dp
            else -> 40.dp
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Section.entries.filter { it != Section.DOWNLOADS }.forEach { s ->
                key(s) {
                val selected = current == s
                val tabLabel = stringResource(s.labelRes)
                val interaction = remember { MutableInteractionSource() }
                // Layout/draw-phase pill morph (v1.2.180): label is
                // always composed; progress is read only in layout
                // + draw, so switching never recomposes the row or
                // remeasures siblings.
                val progress = animateFloatAsState(
                    targetValue = if (selected) 1f else 0f,
                    animationSpec = AnimationPrefs.springSpec(),
                    label = "navPill",
                )
                Row(
                    modifier = Modifier
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(
                                constraints.copy(
                                    minWidth = 0,
                                    maxWidth = Int.MAX_VALUE,
                                )
                            )
                            val visualOnly = 38.dp.roundToPx()
                            val touchOnly = touchWidth.roundToPx()
                            val extra = (placeable.width - visualOnly)
                                .coerceAtLeast(0)
                            val visualW = visualOnly + (extra *
                                progress.value.coerceIn(0f, 1.08f))
                                .toInt()
                            val w = maxOf(touchOnly, visualW)
                            layout(w, placeable.height) {
                                // Centre the visual pill in
                                // the wider touch bounds.
                                placeable.placeRelative(
                                    (w - visualW) / 2, 0,
                                )
                            }
                        }
                        .pressBounce(interaction, 0.88f)
                        .clip(RoundedCornerShape(50))
                        .drawBehind {
                            val a = progress.value.coerceIn(0f, 1f)
                            if (a > 0.01f) {
                                // Contrast-safe stops: white
                                // label/icon sit on this pill.
                                // Inset by the touch expansion
                                // while morphing so the visual
                                // pill width is exactly as
                                // before at every progress.
                                val inset = (touchWidth - 38.dp)
                                    .toPx() * (1f - a) / 2f
                                drawRoundRect(
                                    brush = NovaColors
                                        .accentGradientContrastSafe,
                                    topLeft = androidx.compose.ui
                                        .geometry.Offset(inset, 0f),
                                    size = androidx.compose.ui
                                        .geometry.Size(
                                            size.width - inset * 2f,
                                            size.height,
                                        ),
                                    cornerRadius = androidx.compose.ui.geometry
                                        .CornerRadius(size.height / 2f),
                                    alpha = a,
                                )
                            }
                        }
                        // One TalkBack node per tab (audit1
                        // #42): icon + label used to read the
                        // name twice.
                        .semantics(mergeDescendants = true) {
                            role = Role.Tab
                            this.selected = selected
                            contentDescription =
                                tabLabel
                        }
                        .clickable(interactionSource = interaction, indication = null) {
                            onSelect(s)
                        }
                        .padding(horizontal = 8.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        val iconPop = animateFloatAsState(
                            targetValue = if (selected) 1.24f else 1f,
                            animationSpec = AnimationPrefs.popSpec(),
                            label = "navIconPop",
                        )
                        Icon(
                            s.icon,
                            contentDescription = null,
                            tint = if (selected) Color.White
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(22.dp)
                                .graphicsLayer {
                                    scaleX = iconPop.value
                                    scaleY = iconPop.value
                                    translationY = (1f - iconPop.value) * 34f
                                    rotationZ = (iconPop.value - 1f) *
                                        (1.24f - iconPop.value) * 260f
                                },
                        )
                        if (s == Section.SETTINGS && updateAvailable) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(NovaColors.Magenta)
                                    .border(1.5.dp, Color.White, CircleShape)
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(s.labelRes),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        // Arabic/large-font cap: the label
                        // ellipsizes instead of pushing the
                        // bar off-screen (audit1 #42).
                        overflow = androidx.compose.ui.text.style
                            .TextOverflow.Ellipsis,
                        modifier = Modifier
                            .widthIn(max = 96.dp)
                            .graphicsLayer {
                            alpha = progress.value.coerceIn(0f, 1f)
                            translationX = (1f - progress.value) * -10f
                        },
                    )
                }
                }
            }
        }
    }
}

/** Glass navigation rail for wide / TV layouts. */
@Composable
fun GlassRail(
    current: Section,
    onSelect: (Section) -> Unit,
    updateAvailable: Boolean = false,
) {
    val dark = LocalNovaDark.current
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .padding(12.dp)
            .width(92.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(
                if (dark) NovaColors.glassFill
                else Brush.verticalGradient(listOf(NovaColors.lightSurface, NovaColors.lightSurfaceVariant))
            )
            .border(
                1.dp,
                if (dark) NovaColors.glassBorderSoft else NovaColors.lightOutlineVariant,
                RoundedCornerShape(28.dp),
            )
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        NovaLogo(size = 46.dp)
        Spacer(Modifier.height(14.dp))
        Section.entries.filter { it != Section.DOWNLOADS }.forEach { s ->
            val selected = current == s
            val tabLabel = stringResource(s.labelRes)
            val interaction = remember { MutableInteractionSource() }
            Column(
                modifier = Modifier
                    .pressBounce(interaction, 0.9f)
                    .heightIn(min = 48.dp)
                    .semantics(mergeDescendants = true) {
                        role = Role.Tab
                        this.selected = selected
                        contentDescription =
                            tabLabel
                    }
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (selected) {
                            NovaColors.accentGradientContrastSafe
                        } else {
                            Brush.horizontalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color.Transparent,
                                ),
                            )
                        }
                    )
                    .clickable(interactionSource = interaction, indication = null) {
                        onSelect(s)
                    }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box {
                    val railPop = animateFloatAsState(
                        targetValue = if (selected) 1.24f else 1f,
                        animationSpec = AnimationPrefs.popSpec(),
                        label = "railIconPop",
                    )
                    Icon(
                        s.icon,
                        contentDescription = null,
                        tint = if (selected) Color.White
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(24.dp)
                            .graphicsLayer {
                                scaleX = railPop.value
                                scaleY = railPop.value
                                translationY = (1f - railPop.value) * 34f
                                rotationZ = (railPop.value - 1f) *
                                    (1.24f - railPop.value) * 260f
                            },
                    )
                    if (s == Section.SETTINGS && updateAvailable) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(NovaColors.Magenta)
                                .border(1.5.dp, Color.White, CircleShape)
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    stringResource(s.labelRes),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (selected) Color.White
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style
                        .TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Distinct dynamic colours (Mohammed approved previews
 * 2026-12-27): sample the artwork hue, anchor the card
 * in ITS family (crimson / magenta / violet / blue /
 * cyan / teal stay genuinely different per title), and
 * remap only banned tones — brown/olive/yellow-green/
 * muted (red-brown -> crimson, warm amber -> magenta,
 * yellow/gold -> violet, olive -> teal, grey excluded).
 * The gradient walks inside the family (~42 degrees,
 * never the old ~98-degree walk that made every card
 * end purple, and never far enough to land on another
 * poster's unique assigned colour. Saturation boosted, lightness capped
 * deep: vivid but soft, never eye-hurting.
 * Returns info stops, gradient-text accents and deep
 * gradient-outline accents.
 */
/** Raw hue + saturation of a sampled artwork colour. */
private fun featuredHueSat(color: Color): Pair<Float, Float> {
    val r = color.red
    val g = color.green
    val b = color.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val hue = when {
        delta <= 0.001f -> 285f
        max == r -> ((g - b) / delta + 6f) % 6f * 60f
        max == g -> ((b - r) / delta + 2f) * 60f
        else -> ((r - g) / delta + 4f) * 60f
    }
    // True HSL saturation (not HSV): feeding HSV sat
    // into Color.hsl saturated slate up (v3 look).
    val lightness = (max + min) / 2f
    val denom = 1f - kotlin.math.abs(2f * lightness - 1f)
    val saturation = if (delta <= 0.001f || denom <= 0.001f) {
        0f
    } else {
        (delta / denom).coerceIn(0f, 1f)
    }
    return hue to saturation
}

/**
 * The art's own hue, unchanged (Mohammed 2026-12-28:
 * extract the colour from the art; no invented family).
 * Banned tones are excluded during sampling; allowed
 * colours keep their exact hue and saturation.
 */
internal fun featuredArtHue(color: Color): Float =
    featuredHueSat(color).first

private fun featuredHueDistance(a: Float, b: Float): Float {
    val d = kotlin.math.abs(a - b)
    return minOf(d, 360f - d)
}

/**
 * Whole-list unique Featured colour assignment
 * (Mohammed: NO same-colour Featured poster anywhere,
 * and the colour comes from the art). Every title
 * offers ranked colours from its OWN artwork; a global
 * search prefers each poster's dominant colour and
 * spends a next-best REAL art colour only to keep every
 * card different. Hues are never steered, remapped or
 * shade-separated.
 * Deterministic for the list; swipe-back never recolours.
 */
internal fun featuredUniqueAssignment(
    candidates: List<List<FeaturedColorCandidate>>,
    // Pinned choices (Mohammed 2026-12-29): a shown
    // card never recolours when a new title inserts
    // or another palette samples; only unpinned
    // titles search around the pinned colours.
    forced: List<Int?> = emptyList(),
): Pair<List<Int>, List<Float>> {
    val n = candidates.size
    if (n == 0) return emptyList<Int>() to emptyList()
    val hues = candidates.map { options ->
        options.map { featuredArtHue(it.color) }
    }
    if (n == 1) {
        val only = forced.getOrNull(0)
            ?.coerceIn(0, candidates[0].lastIndex) ?: 0
        return listOf(only) to listOf(hues[0][only])
    }
    // Full circle now (red/orange/olive are real hues):
    // 30 degrees separates a typical six-title list.
    val separation = minOf(30f, 330f / n)
    fun rankCost(i: Int, choice: Int): Float {
        val weight = candidates[i][choice].weight.coerceIn(0f, 1f)
        return if (weight >= 0.99f) 0f
        else 14f + 42f * (1f - weight)
    }
    fun pairCost(a: Float, b: Float): Float {
        val dist = featuredHueDistance(a, b)
        var cost = 0f
        if (dist < separation) {
            cost += 1000f + (separation - dist) * 24f
        }
        if (dist < 55f) cost += (55f - dist) * 0.6f
        return cost
    }
    var bestChoices = List(n) { 0 }
    var bestCost = Float.MAX_VALUE
    val current = IntArray(n)
    var nodes = 0
    fun search(i: Int, costSoFar: Float) {
        if (costSoFar >= bestCost || nodes > 250_000) return
        nodes++
        if (i == n) {
            bestCost = costSoFar
            bestChoices = current.toList()
            return
        }
        val pinnedChoice = forced.getOrNull(i)
            ?.takeIf { it in candidates[i].indices }
        val order = (
            if (pinnedChoice != null) {
                listOf(pinnedChoice)
            } else {
                candidates[i].indices.toList()
            }
            ).sortedBy { choice ->
            rankCost(i, choice) + (0 until i).sumOf { j ->
                pairCost(hues[j][current[j]], hues[i][choice])
                    .toDouble()
            }.toFloat()
        }
        for (choice in order) {
            var added = rankCost(i, choice)
            for (j in 0 until i) {
                added += pairCost(
                    hues[j][current[j]], hues[i][choice],
                )
            }
            current[i] = choice
            search(i + 1, costSoFar + added)
        }
    }
    search(0, 0f)
    return bestChoices to bestChoices.mapIndexed { i, choice ->
        hues[i][choice]
    }
}

/**
 * Assign one palette per Featured title with a unique
 * dynamic colour across the WHOLE list. Titles whose
 * art has not sampled yet (and Live) offer soft vivid
 * fallback hues; once their real palette lands the
 * assignment recomputes from poster colours and
 * crossfades. The harmony/secondary colour must also
 * avoid every other title's assigned colour, so the
 * gradient end stop cannot repeat another poster.
 */
internal fun featuredSequencePalettes(
    items: List<StreamItem>,
    sampled: Map<String, FeaturedPalette>,
    pins: Map<String, Color> = emptyMap(),
): List<FeaturedPalette> {
    if (items.isEmpty()) return emptyList()
    // Unsampled/Live: honest neutral charcoal until the
    // real art colour lands. Never an invented hue
    // (the old fallback list painted red art teal).
    val charcoal = Color.hsl(0f, 0f, 0.13f)
    val candidates = items.map { item ->
        val palette = sampled["${item.type}_${item.id}"]
        val clean = palette?.candidates?.let {
            FeaturedColorTool.sanitize(it)
        }
        if (!clean.isNullOrEmpty()) {
            clean
        } else {
            listOf(FeaturedColorCandidate(charcoal, 0.45f))
        }
    }
    val forced = items.indices.map { i ->
        val pin = pins["${items[i].type}_${items[i].id}"]
            ?: return@map null
        candidates[i].indexOfFirst { candidate ->
            candidate.color == pin ||
                featuredHueDistance(
                    featuredArtHue(candidate.color),
                    featuredArtHue(pin),
                ) < 1f
        }.takeIf { it >= 0 }
    }
    val (choices, chosenHues) =
        featuredUniqueAssignment(candidates, forced)
    return items.indices.map { i ->
        val chosen = candidates[i][choices[i]]
        val chosenHue = chosenHues[i]
        val primary = chosen.color
        val harmony = candidates[i]
            .filterIndexed { index, _ -> index != choices[i] }
            .filter { candidate ->
                FeaturedColorTool.isAllowedCandidate(
                    candidate.color,
                ) &&
                    run {
                        val hue =
                            featuredArtHue(candidate.color)
                featuredHueDistance(hue, chosenHue) in
                    40f..170f &&
                    chosenHues.indices.all { j ->
                        j == i ||
                            featuredHueDistance(
                                hue, chosenHues[j],
                            ) >= 28f
                    }
                    }
            }
            .maxByOrNull { it.weight }
        FeaturedPalette(
            primary = primary,
            secondary = harmony?.color,
            candidates = candidates[i],
        )
    }
}

private fun featuredAuroraColors(
    sampled: Color,
    secondary: Color? = null,
): Triple<List<Color>, Pair<Color, Color>, List<Color>> {
    // FeaturedColorTool renders the panel: same art
    // hue, saturation preserved (slate stays slate, red
    // stays red); warm amber panel is deep plum
    // companion (dark warm=brown, lifted=mustard).
    // Secondary must pass the same classifier.
    val saturation = featuredHueSat(sampled).second
    val hue = featuredArtHue(sampled)
    val cleanSecondary = secondary?.takeIf {
        FeaturedColorTool.isAllowedCandidate(it)
    }
    val secondaryHue = cleanSecondary
        ?.let { featuredArtHue(it) }
        ?.takeIf { sh ->
            val d = kotlin.math.abs(sh - hue)
            minOf(d, 360f - d) in 40f..170f
        }
    val secondarySat = cleanSecondary
        ?.let { featuredHueSat(it).second } ?: saturation
    fun stop(h: Float, lightness: Float, sat: Float) =
        Color.hsl((h + 360f) % 360f, sat, lightness)
    val panel = FeaturedColorTool.panelStops(sampled)
    val infoStops = listOf(
        panel[0],
        panel[1],
        if (secondaryHue != null && cleanSecondary != null) {
            FeaturedColorTool.panelStops(cleanSecondary)[1]
        } else {
            panel[2]
        },
    )
    val textSat = saturation.coerceIn(0.35f, 0.74f)
    val textAccents = stop(hue, 0.80f, textSat) to
        if (secondaryHue != null) {
            stop(
                secondaryHue, 0.74f,
                secondarySat.coerceIn(0.35f, 0.74f),
            )
        } else {
            stop(hue, 0.74f, textSat)
        }
    val outlineSat = saturation.coerceIn(0.40f, 0.88f)
    // Art Bleed Seam: warm words stay flat vivid art
    // gradient; their outline is the deep plum panel
    // companion, never a brown/mustard stroke.
    val warm = hue in 10f..58f && saturation >= 0.07f
    val outlineHue = if (warm) {
        FeaturedColorTool.warmPanelHue(hue)
    } else {
        hue
    }
    val outlineStops = listOf(
        stop(
            outlineHue,
            if (warm) 0.20f else 0.30f,
            if (warm) 0.58f else outlineSat,
        ),
        stop(
            outlineHue,
            if (warm) 0.16f else 0.26f,
            if (warm) 0.58f else outlineSat,
        ),
        if (secondaryHue != null) {
            val secWarm = secondaryHue in 10f..58f
            stop(
                if (secWarm) {
                    FeaturedColorTool
                        .warmPanelHue(secondaryHue)
                } else {
                    secondaryHue
                },
                if (secWarm) 0.20f else 0.32f,
                if (secWarm) {
                    0.58f
                } else {
                    secondarySat.coerceIn(0.40f, 0.88f)
                },
            )
        } else {
            stop(
                outlineHue,
                if (warm) 0.22f else 0.32f,
                if (warm) 0.58f else outlineSat,
            )
        },
    )
    return Triple(infoStops, textAccents, outlineStops)
}

/** Gradient fill text with a gradient outline layer. */
@Composable
private fun FeaturedGradientText(
    text: String,
    style: androidx.compose.ui.text.TextStyle,
    fillBrush: Brush,
    outlineBrush: Brush,
    fontWeight: FontWeight,
    letterSpacing: androidx.compose.ui.unit.TextUnit =
        androidx.compose.ui.unit.TextUnit.Unspecified,
) {
    // Arabic tracking breaks joining (audit #38), whatever
    // the caller passed.
    val safeSpacing = if (L10n.arabic || text.isRtlText()) {
        0.sp
    } else {
        letterSpacing
    }
    // Outline + fill are the same words twice: one
    // TalkBack read (audit1 #41), pixels unchanged.
    Box(
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = text
        },
    ) {
        Text(
            text,
            color = Color.Unspecified,
            style = style.copy(
                brush = outlineBrush,
                drawStyle = Stroke(width = 3f, join = StrokeJoin.Round),
            ),
            fontWeight = fontWeight,
            letterSpacing = safeSpacing,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text,
            color = Color.Unspecified,
            style = style.copy(brush = fillBrush),
            fontWeight = fontWeight,
            letterSpacing = safeSpacing,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Process-level Featured colour cache (Mohammed video
 * 2026-12-27): Home is a lazy list, so scrolling down
 * disposes HeroCarousel and its remember()ed sampled /
 * assigned palettes; scrolling back repainted the cheap
 * fallback colours, then snapped/crossfaded to the real
 * assignment once art re-sampled. Keeping sampled
 * palettes + the unique assignment here, keyed by the
 * Featured identity list, makes return paint the exact
 * same colours on the first frame — no fallback repaint,
 * no snap. Bounded to a few lists; main-thread access
 * only (assignment search itself stays on Default).
 */
private object FeaturedColorCache {
    class Entry(
        val sampled: MutableMap<String, FeaturedPalette> =
            mutableMapOf(),
        var assigned: List<FeaturedPalette>? = null,
        // Sampled set the assignment was computed from;
        // return skips recompute only when it still matches.
        var assignedSampled: Map<String, FeaturedPalette>? = null,
    )

    private val entries =
        object : LinkedHashMap<String, Entry>(4, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, Entry>?,
            ): Boolean = size > 4
        }

    fun entry(itemsKey: String): Entry =
        entries.getOrPut(itemsKey) { Entry() }
}

/**
 * Pinned Featured colours per title identity
 * (Mohammed 2026-12-29): assigned once, never
 * reshuffled by insertion/refresh/sample landing.
 * Bounded; main-thread access only.
 */
internal object FeaturedAssignmentPins {
    private val pins =
        object : LinkedHashMap<String, Color>(64, 0.75f, true) {
            override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String, Color>,
            ) = size > 256
        }

    fun snapshot(): Map<String, Color> = pins.toMap()

    fun pin(identity: String, color: Color) {
        if (FeaturedColorTool.hslOf(color).saturation >=
            0.07f
        ) {
            pins.putIfAbsent(identity, color)
        }
    }

    fun clearForTest() = pins.clear()
}

/**
 * Process-level Featured page restore (Mohammed
 * 2026-12-28): opening detail disposes Home under a
 * different screen key, so rememberSaveable alone loses
 * the pager page and back reset to startPage. Remember
 * selected identity + virtual page here, keyed by
 * profile|viewer; if the list changed while away,
 * restore that identity at the nearest virtual page.
 * Main-thread access only.
 */
internal object FeaturedPageCache {
    // Keyed by profile|viewer (v1.2.316): one global slot
    // restored another profile/viewer's Featured title
    // after a switch. Bounded to the last few owners.
    private class Entry(var identity: String, var page: Int)

    private val entries =
        object : LinkedHashMap<String, Entry>(4, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, Entry>?,
            ): Boolean = size > 4
        }

    fun identityFor(ownerKey: String): String? =
        entries[ownerKey]?.identity

    fun pageFor(ownerKey: String): Int? =
        entries[ownerKey]?.page

    fun restorePage(
        ownerKey: String,
        identities: List<String>,
        startPage: Int,
        virtualCount: Int,
    ): Int {
        if (identities.isEmpty() || virtualCount <= 0) return 0
        val entry = entries[ownerKey]
            ?: return startPage.coerceIn(0, virtualCount - 1)
        val index = identities.indexOf(entry.identity)
        if (index < 0) {
            return startPage.coerceIn(0, virtualCount - 1)
        }
        val size = identities.size
        val cycleBase = (entry.page / size) * size
        val candidates = listOf(
            cycleBase - size + index,
            cycleBase + index,
            cycleBase + size + index,
        ).filter { it in 0 until virtualCount }
        return candidates.minByOrNull {
            kotlin.math.abs(it - entry.page)
        } ?: startPage.coerceIn(0, virtualCount - 1)
    }

    fun record(ownerKey: String, identity: String, page: Int) {
        val entry = entries[ownerKey]
        if (entry == null) {
            entries[ownerKey] = Entry(identity, page)
        } else {
            entry.identity = identity
            entry.page = page
        }
    }
}

/**
 * Featured auto-advance decision (batch1-featured-pause):
 * advance ONLY while Home Featured is the visible surface
 * (active = featuredActive && See All closed, set by
 * HomeScreen), the app is RESUMED, more than one title is
 * featured, the user is not scrolling, and data-saver /
 * animation settings allow it. Pure so the pause behaviour
 * is unit-tested on this exact decision, not a proxy.
 */
internal object FeaturedPauseDecision {
    fun shouldAutoAdvance(
        active: Boolean,
        resumed: Boolean,
        itemCount: Int,
        scrolling: Boolean,
        dataSaverEnabled: Boolean,
        bouncyEnabled: Boolean,
    ): Boolean =
        active && resumed && itemCount > 1 && !scrolling &&
            !dataSaverEnabled && bouncyEnabled
}

/** Home hero carousel with auto-advance, gradient scrim and dots. */
/** Idle Featured dot: one shared brush, no per-dot allocation. */
private val heroDotIdleBrush: Brush = Brush.horizontalGradient(
    listOf(
        Color.White.copy(alpha = 0.25f),
        Color.White.copy(alpha = 0.25f),
    ),
)

/**
 * Trace v1.2.407 (Mohammed GT 6): Home first entry drew
 * 149ms + 153ms frames -- header, quick chips and THREE
 * Featured pages (centre + both ghosts, each with art,
 * glow shader ring, gradient text, shadowed buttons)
 * recorded in one frame. Ghost pages compose two frames
 * after entry instead: same peek, same glow, entry draw
 * spread across frames. Pure for tests.
 */
object TraceHomePerf {
    fun featuredGhostPageCount(entryFramesElapsed: Int): Int =
        if (entryFramesElapsed >= 2) 1 else 0

    /**
     * Trace v1.2.408: ghost deferral alone did not cut
     * Home entry (136ms draw85 + 147ms unknown100) --
     * header + quick chips + centre Featured + first
     * row below still recorded in ONE frame on return
     * from Settings (section switch disposes Home).
     * Entry spreads: header + Featured first frame,
     * chips + rows two frames later, only when Home
     * opens at the top (mid-scroll restore paints
     * everything immediately, never a blank list).
     */
    fun homeEntryRowsReady(
        entryFramesElapsed: Int,
        atTop: Boolean,
    ): Boolean = !atTop || entryFramesElapsed >= 2

    /**
     * Trace v1.2.411 ROLLBACK: keeping Home composed
     * in a full-screen alpha layer (v1.2.410) made
     * every frame pay an offscreen compositing pass
     * on Home AND Browse: p50 15->26ms, p95 28->48ms,
     * >16ms 372/1042 -> 552/698, unknown avg 1->5ms.
     * Home returns to the v1.2.409 dispose-on-switch
     * path; entry spread + glow-clock pause remain.
     */
    /** Glow clock runs only while Featured is visible. */
    fun glowClockRuns(featuredActive: Boolean): Boolean =
        featuredActive

    /**
     * Startup reveal (Mohammed 2027-01-02): Home stays
     * under splash until centre+ghost art decoded,
     * real palettes assigned and ghosts composed, so
     * first visible frame is final Featured. Bounded
     * by caller timeout; never a placeholder swap.
     * Centre/ghost inputs are PROPER-art loaded only
     * (Mohammed v1.2.416): any-art-loaded revealed the
     * wrong/low provider picture, then proper art
     * swapped in. ArtImage only reports proper art.
     */
    fun featuredFirstFrameReady(
        entryFramesElapsed: Int,
        centreArtLoaded: Boolean,
        ghostArtLoaded: Boolean,
        palettesAssigned: Boolean,
    ): Boolean = entryFramesElapsed >= 2 &&
        centreArtLoaded && ghostArtLoaded &&
        palettesAssigned

    /**
     * Palettes reveal-ready: every non-Live title either
     * sampled its PROPER art this entry (genuine charcoal
     * counts — it is the real colour, not a placeholder)
     * or restored a real assigned palette. Live titles
     * never sample (logo art) and must not block reveal
     * forever on their charcoal fallback.
     */
    fun featuredPalettesReady(
        live: List<Boolean>,
        sampled: List<Boolean>,
        assignedReal: List<Boolean>,
    ): Boolean = live.isNotEmpty() &&
        live.size == sampled.size &&
        live.size == assignedReal.size &&
        live.indices.all { i ->
            live[i] || sampled[i] || assignedReal[i]
        }
}

/**
 * Persisted Featured bundle bits (Mohammed 2027-01-02):
 * assigned palettes + selected identity/page survive
 * force-stop, so cold start paints correct colours/glow
 * and exact last title on first frame, not charcoal /
 * page zero. Keyed by owner + identity list.
 * Palette key pal2 (Mohammed v1.2.416): palettes saved
 * under the old key could be sampled from wrong/low
 * provider art; they are discarded, and pal2 entries
 * are only ever assigned from proper-art samples.
 */
internal object FeaturedBundlePrefs {
    private fun prefs(context: android.content.Context) =
        context.getSharedPreferences(
            "featured_bundle", android.content.Context.MODE_PRIVATE,
        )

    fun palettes(
        context: android.content.Context,
        ownerKey: String,
        itemsKey: String,
        count: Int,
    ): List<FeaturedPalette>? {
        val raw = prefs(context).getString(
            "pal2|$ownerKey|$itemsKey", null,
        ) ?: return null
        val parts = raw.split(";")
        if (parts.size != count) return null
        return runCatching {
            parts.map { part ->
                val rgb = part.split(",")
                FeaturedPalette(
                    primary = Color(rgb[0].toLong(16).toInt()),
                    secondary = rgb.getOrNull(1)
                        ?.takeIf { it.isNotBlank() }
                        ?.let { Color(it.toLong(16).toInt()) },
                )
            }
        }.getOrNull()
    }

    fun savePalettes(
        context: android.content.Context,
        ownerKey: String,
        itemsKey: String,
        palettes: List<FeaturedPalette>,
    ) {
        fun hex(c: Color): String =
            "%08x".format(
                android.graphics.Color.argb(
                    (c.alpha * 255).toInt(),
                    (c.red * 255).toInt(),
                    (c.green * 255).toInt(),
                    (c.blue * 255).toInt(),
                ),
            )
        prefs(context).edit().putString(
            "pal2|$ownerKey|$itemsKey",
            palettes.joinToString(";") {
                hex(it.primary) + "," +
                    (it.secondary?.let(::hex) ?: "")
            },
        ).apply()
    }

    fun page(
        context: android.content.Context,
        ownerKey: String,
    ): Pair<String, Int>? {
        val raw = prefs(context).getString(
            "page|$ownerKey", null,
        ) ?: return null
        val i = raw.lastIndexOf('|')
        if (i <= 0) return null
        val page = raw.substring(i + 1).toIntOrNull()
            ?: return null
        return raw.substring(0, i) to page
    }

    fun savePage(
        context: android.content.Context,
        ownerKey: String,
        identity: String,
        page: Int,
    ) {
        prefs(context).edit()
            .putString("page|$ownerKey", "$identity|$page")
            .apply()
    }
}

@Composable
fun HeroCarousel(
    items: List<StreamItem>,
    onOpen: (StreamItem) -> Unit,
    onPlay: (StreamItem) -> Unit,
    isInMyList: (StreamItem) -> Boolean = { false },
    onToggleMyList: (StreamItem) -> Unit = {},
    // False while detail/player/overlay covers Home:
    // auto-advance pauses, so returning lands on the
    // exact same Featured title (Mohammed 2026-12-27).
    active: Boolean = true,
    // profile|viewer: Featured restore never crosses
    // owners (v1.2.316).
    ownerKey: String = "",
    cardStyle: FeaturedCardStyle = FeaturedCardStyle.CLASSIC,
    onFirstFrameReady: () -> Unit = {},
) {
    val classic = cardStyle == FeaturedCardStyle.CLASSIC
    val bundleContext =
        androidx.compose.ui.platform.LocalContext.current
    val loadedArtPages = remember {
        androidx.compose.runtime.mutableStateMapOf<Int, Boolean>()
    }
    // Trace v1.2.409: Home stays composed while another
    // section shows; the shared glow clock must pause
    // then (and under See All/detail) instead of
    // invalidating hidden Featured draw at ~20Hz.
    // B vivid glow itself is unchanged when visible.
    androidx.compose.runtime.DisposableEffect(active) {
        com.neo.novastream.ui.effects.SharedEffectClock
            .visible = TraceHomePerf.glowClockRuns(active)
        onDispose {
            if (!active) {
                com.neo.novastream.ui.effects
                    .SharedEffectClock.visible = false
            }
        }
    }
    // Ghost deferral (trace fix above): centre page first
    // frame, ghosts two frames later.
    var entryFrames by remember {
        androidx.compose.runtime.mutableIntStateOf(0)
    }
    LaunchedEffect(Unit) {
        // Trace v1.2.408: writing entryFrames every frame
        // recomposed the whole carousel on entry frames
        // 1-2. Wait two frames silently, flip once.
        repeat(2) {
            androidx.compose.runtime.withFrameNanos { }
        }
        entryFrames = 2
    }
    // Infinite Featured loop (Mohammed 2026-12-27): start in
    // the middle of a large virtual pager so ghost neighbours
    // peek BOTH left and right from the very first frame and
    // swiping wraps forever in either direction. Real item =
    // floorMod(virtual page, size); dots/prefetch/dwell use
    // the real index, auto-advance always moves +1 (never a
    // wrap jump back to page 0).
    val loopCycles = if (items.size > 1) 1000 else 1
    val virtualCount = items.size * loopCycles
    val startPage = if (items.size > 1) {
        (virtualCount / 2 / items.size) * items.size
    } else {
        0
    }
    fun realIndex(page: Int): Int =
        if (items.isEmpty()) 0 else Math.floorMod(page, items.size)
    // Exact-page preservation: the VIRTUAL page is
    // saveable keyed by the Featured identity list, so
    // entering a title and going back (Home recomposed,
    // AnimatedContent re-entered) restores the same
    // virtual page — same title, same ghosts, no reset
    // to startPage and no jump.
    val itemsKey = remember(items) {
        items.joinToString("|") { "${it.type}_${it.id}" }
    }
    val identities = remember(items) {
        items.map { "${it.type}_${it.id}" }
    }
    // Process-death saveable mirror (v1.2.316): the
    // process cache dies with the process; saveable
    // identity+page survive recreation and re-seed it.
    var savedIdentity by rememberSaveable(ownerKey) {
        mutableStateOf(FeaturedPageCache.identityFor(ownerKey))
    }
    var savedPage by rememberSaveable(ownerKey) {
        mutableIntStateOf(
            FeaturedPageCache.pageFor(ownerKey) ?: -1,
        )
    }
    fun recordFeatured(identity: String, page: Int) {
        FeaturedPageCache.record(ownerKey, identity, page)
        FeaturedBundlePrefs.savePage(
            bundleContext, ownerKey, identity, page,
        )
        if (savedIdentity != identity) savedIdentity = identity
        if (savedPage != page) savedPage = page
    }
    val restoredPage = remember(itemsKey, ownerKey) {
        // Re-seed from persisted bundle after force-stop,
        // then saveable after process death.
        if (FeaturedPageCache.identityFor(ownerKey) == null) {
            FeaturedBundlePrefs.page(bundleContext, ownerKey)
                ?.let { (identity, page) ->
                    FeaturedPageCache.record(
                        ownerKey, identity, page,
                    )
                }
        }
        if (FeaturedPageCache.identityFor(ownerKey) == null &&
            savedIdentity != null && savedPage >= 0
        ) {
            FeaturedPageCache.record(
                ownerKey, savedIdentity!!, savedPage,
            )
        }
        FeaturedPageCache.restorePage(
            ownerKey, identities, startPage, virtualCount,
        )
    }
    val pagerState = rememberPagerState(
        initialPage = restoredPage,
        pageCount = { virtualCount },
    )
    // Republish race (v1.2.316, Home Alone root): when
    // items republish, the record effect restarted with
    // the NEW identities and immediately recorded the
    // OLD page index under the new list — overwriting
    // the exact saved title before re-anchor could read
    // it. Recording is suppressed until re-anchor for
    // this exact itemsKey has run.
    var anchoredKey by remember(ownerKey) {
        mutableStateOf<String?>(null)
    }
    LaunchedEffect(pagerState, identities, ownerKey) {
        snapshotFlow { pagerState.currentPage }
            .collect { page ->
                if (anchoredKey == itemsKey) {
                    identities.getOrNull(realIndex(page))?.let {
                        recordFeatured(it, page)
                    }
                }
            }
    }
    // List republish while Home is composed must not move
    // the selected title either: re-anchor by identity,
    // then record the settled exact title once.
    LaunchedEffect(itemsKey, ownerKey) {
        val target = FeaturedPageCache.restorePage(
            ownerKey, identities, startPage, virtualCount,
        )
        if (target != pagerState.currentPage &&
            identities.getOrNull(realIndex(target)) ==
            FeaturedPageCache.identityFor(ownerKey)
        ) {
            pagerState.scrollToPage(target)
        }
        anchoredKey = itemsKey
        identities.getOrNull(
            realIndex(pagerState.currentPage),
        )?.let { recordFeatured(it, pagerState.currentPage) }
    }
    // Home-perf batch 2: Featured swipes/auto-advance also
    // count as scrolling, so background queues yield during
    // the swipe instead of competing with it. The glow light
    // itself never fades (no scroll input in the effect).
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress }
            .collect { ScrollGate.setSource("featured", it) }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { ScrollGate.setSource("featured", false) }
    }
    // Batch 6/6 Featured tier: exact BACKDROP_FEATURED
    // request for current + next page, enqueued on page
    // change (beyondViewportPageCount already composes the
    // next page; this warms it before composition and the
    // page after an auto-advance/swipe, memory-hit skipped).
    val featuredContext =
        androidx.compose.ui.platform.LocalContext.current
    // snapshotFlow, not effect keys (v1.2.308): reading
    // currentPage/isScrollInProgress as LaunchedEffect keys
    // recomposed the whole carousel (3 pages, gradient
    // text, glow) on every swipe settle.
    LaunchedEffect(pagerState, items, active) {
        if (!active) return@LaunchedEffect
        snapshotFlow { pagerState.currentPage }.collect { page ->
            prefetchArt(
                featuredContext,
                ArtPrefetch.featuredTier(items, realIndex(page)),
                ArtSlot.BACKDROP_FEATURED,
            )
        }
    }
    // Featured dwell warm (v1.2.134 episodes; batch 6/6 also
    // detail hero for movies): the hero does not use
    // cardMotion, so it needs its own hook.
    LaunchedEffect(pagerState, items, active) {
        if (!active) return@LaunchedEffect
        snapshotFlow { pagerState.currentPage }
            .collectLatest { page ->
                val item = items.getOrNull(realIndex(page))
                if (item != null && item.type != ContentType.LIVE) {
                    kotlinx.coroutines.delay(500)
                    DetailPrefetcher.handler?.invoke(item, false)
                }
            }
    }
    // Auto-switch every 8s; manual swipe changes currentPage and
    // restarts this effect, resetting the timer. Leaving Home (detail
    // open / section switch) cancels it, so it pauses when not visible.
    // Lifecycle gate (v1.2.316): minimizing kept the
    // composition (and its 8s delay) alive, so Featured
    // auto-advanced in the background and return landed
    // on a different title. Only RESUMED advances.
    val lifecycleOwner =
        androidx.lifecycle.compose.LocalLifecycleOwner.current
    var resumed by remember(lifecycleOwner) {
        mutableStateOf(
            lifecycleOwner.lifecycle.currentState.isAtLeast(
                androidx.lifecycle.Lifecycle.State.RESUMED,
            ),
        )
    }
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer =
            androidx.lifecycle.LifecycleEventObserver { _, event ->
                when (event) {
                    androidx.lifecycle.Lifecycle.Event.ON_RESUME ->
                        resumed = true
                    androidx.lifecycle.Lifecycle.Event.ON_PAUSE ->
                        resumed = false
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    LaunchedEffect(pagerState, itemsKey, active, resumed) {
        snapshotFlow {
            pagerState.currentPage to
                pagerState.isScrollInProgress
        }.collectLatest { (_, scrolling) ->
            if (FeaturedPauseDecision.shouldAutoAdvance(
                    active = active,
                    resumed = resumed,
                    itemCount = items.size,
                    scrolling = scrolling,
                    dataSaverEnabled = DataSaverPrefs.enabled,
                    bouncyEnabled = AnimationPrefs.bouncy,
                )
            ) {
                kotlinx.coroutines.delay(8_000)
                // Never auto-advance into a Home fling
                // (v1.2.217).
                while (ScrollGate.scrolling) {
                    kotlinx.coroutines.delay(400)
                }
                if (!FeaturedPauseDecision.shouldAutoAdvance(
                        active = active,
                        resumed = resumed,
                        itemCount = items.size,
                        scrolling = pagerState.isScrollInProgress,
                        dataSaverEnabled = DataSaverPrefs.enabled,
                        bouncyEnabled = AnimationPrefs.bouncy,
                    )
                ) return@collectLatest
                val next = pagerState.currentPage + 1
                runCatching {
                    pagerState.animateScrollToPage(
                        next,
                        animationSpec =
                            AnimationPrefs.springSpec(),
                    )
                }
            }
        }
    }
    // Every Featured page must measure EXACTLY the same height, or
    // the Account card below jumps up/down as pages change
    // (Mohammed, v1.2.108: one title pushed Account down). Art is
    // locked 16:9 and buttons are fixed-height, so the text block
    // below is the only variable part — title lines, meta/rating
    // row presence, and the Live badge are all pinned below.
    val anyLive = items.any { it.type == ContentType.LIVE }
    // Sequence-aware smart picker (Mohammed 2026-12-27):
    // sampled palettes for the whole Featured list live
    // here, not per page, so colour assignment can see
    // neighbours and stop three visible cards repeating
    // the same family. Assignment is deterministic for
    // the list; a newly sampled palette crossfades in.
    // Restored from the process cache on return, so the
    // first frame back already has the real palettes.
    val colorCache = remember(itemsKey) {
        FeaturedColorCache.entry(itemsKey)
    }
    val sampledPalettes = remember(itemsKey) {
        mutableStateMapOf<String, FeaturedPalette>().apply {
            putAll(colorCache.sampled)
        }
    }
    // Home-stutter fix (Mohammed 2026-12-27, v1.2.299):
    // assignment used to run in composition on Main —
    // sampledPalettes.toMap() read the whole snapshot map
    // here, so every palette landing recomposed the whole
    // carousel AND reran the branch-and-bound unique-colour
    // search (up to 250k nodes) on the composition thread,
    // restarting every page's 450ms colour crossfade.
    // Now: cheap distinct fallbacks for first frame, then
    // landings are coalesced (90ms) and the search runs on
    // Dispatchers.Default; the previous assignment stays
    // painted until the new one is ready, then crossfades
    // once. Same colours, same design, no Main-thread work.
    var assignedPalettes by remember(itemsKey) {
        mutableStateOf(
            // Exact previous assignment on return — never
            // a fallback repaint. Fallbacks only for a
            // genuinely first entry with nothing sampled.
            colorCache.assigned?.takeIf { cached ->
                cached.size == items.size &&
                    cached.all { palette ->
                        FeaturedColorTool
                            .isAllowedCandidate(
                                palette.primary,
                            ) ||
                            FeaturedColorTool.hslOf(
                                palette.primary,
                            ).saturation < 0.07f
                    }
            }
                ?: FeaturedBundlePrefs.palettes(
                    bundleContext, ownerKey, itemsKey,
                    items.size,
                )?.also { colorCache.assigned = it }
                ?: items.indices.map {
                    // Neutral charcoal until real art colours
                    // land; never an invented hue.
                    FeaturedPalette(
                        primary = Color.hsl(0f, 0f, 0.13f),
                        secondary = null,
                    )
                },
        )
    }
    // Classic samples too (Mohammed 2026-12-28): its
    // info background, words and buttons now extract
    // the art colour exactly like Tilted.
    LaunchedEffect(itemsKey) {
        snapshotFlow { sampledPalettes.toMap() }
            .collectLatest { sampled ->
                if (sampled.isEmpty()) return@collectLatest
                // Restored state: sampled set already matches
                // the cached assignment, so recomputing would
                // only restart crossfades for identical
                // colours. Crossfade only on a real change.
                if (sampled == colorCache.assignedSampled &&
                    colorCache.assigned != null
                ) {
                    return@collectLatest
                }
                kotlinx.coroutines.delay(90)
                val pins = FeaturedAssignmentPins.snapshot()
                val next = kotlinx.coroutines.withContext(
                    kotlinx.coroutines.Dispatchers.Default,
                ) {
                    featuredSequencePalettes(items, sampled, pins)
                }
                // Pin every sampled title's assigned colour
                // once; later insertions search around it.
                // Genuine charcoal never pins (hue 0 would
                // force a red candidate on a later list).
                items.forEachIndexed { index, item ->
                    val key = "${item.type}_${item.id}"
                    if (sampled.containsKey(key) &&
                        next[index].primary !=
                        Color.hsl(0f, 0f, 0.13f)
                    ) {
                        FeaturedAssignmentPins.pin(
                            key, next[index].primary,
                        )
                    }
                }
                colorCache.assignedSampled = sampled
                colorCache.assigned = next
                FeaturedBundlePrefs.savePalettes(
                    bundleContext, ownerKey, itemsKey, next,
                )
                if (next != assignedPalettes) {
                    assignedPalettes = next
                }
            }
    }
    // Reveal-ready: centre+ghost PROPER art decoded
    // (loadedArtPages only ever set by proper art),
    // palettes sampled from proper art or restored real
    // (genuine charcoal / Live never block), ghosts
    // composed.
    val palettesReady = TraceHomePerf.featuredPalettesReady(
        live = items.map { it.type == ContentType.LIVE },
        // Plain-map read, no snapshot subscription:
        // recomposition arrives with the assignment
        // landing, which is when this can flip true.
        // (Reading sampledPalettes here would recompose
        // the whole carousel on every sample landing.)
        sampled = items.map {
            colorCache.assignedSampled
                ?.containsKey("${it.type}_${it.id}") == true
        },
        assignedReal = items.indices.map { i ->
            assignedPalettes.getOrNull(i)?.let {
                FeaturedColorTool.hslOf(it.primary)
                    .saturation >= 0.07f ||
                    it.primary != Color.hsl(0f, 0f, 0.13f)
            } == true
        },
    )
    LaunchedEffect(
        entryFrames, loadedArtPages.toMap(),
        palettesReady, pagerState.currentPage,
    ) {
        val centre = pagerState.currentPage
        fun pageReady(page: Int): Boolean =
            loadedArtPages[page] == true ||
                items.getOrNull(realIndex(page))
                    ?.type == ContentType.LIVE
        val ghostReady = items.size <= 1 ||
            pageReady(centre - 1) || pageReady(centre + 1)
        if (TraceHomePerf.featuredFirstFrameReady(
                entryFrames,
                pageReady(centre),
                ghostReady,
                palettesReady,
            )
        ) {
            onFirstFrameReady()
        }
    }
    Column(modifier = Modifier.padding(top = 6.dp)) {
        HorizontalPager(
            state = pagerState,
            // Ghost neighbours (Mohammed 2026-12-27): the
            // 42dp padding peek was eaten by the cover-flow
            // scale/rotation, so neighbours never showed.
            // 54dp padding + 6dp spacing leaves a ~48dp
            // peek; gentler transform below keeps ~33dp of
            // dim ghost card visible each side, as preview.
            contentPadding = PaddingValues(
                horizontal = if (classic) 20.dp else 56.dp,
            ),
            pageSpacing = if (classic) 20.dp else 6.dp,
            // Precompose the next page so its art decodes before the
            // swipe/auto-advance animation, not during it (v1.2.28).
            beyondViewportPageCount =
                TraceHomePerf.featuredGhostPageCount(entryFrames),
            // Virtual page is the key: the same item repeats
            // every cycle, so item id alone would collide.
            key = { page -> page },
        ) { page ->
            val item = items[realIndex(page)]
            val interaction = remember { MutableInteractionSource() }
            // derivedStateOf: settledPage changes recompose
            // only the two pages whose settled-ness flips,
            // not all three composed pages (v1.2.308).
            val isSettledPage by remember(page, pagerState) {
                androidx.compose.runtime.derivedStateOf {
                    page == pagerState.settledPage
                }
            }
            // Dynamic info colour (Mohammed approved preview
            // 2026-12-27): sequence-assigned from this
            // title's ranked poster colours, crossfaded in;
            // distinct soft fallback until the sample lands
            // (and for Live logos).
            val artPalette = assignedPalettes[realIndex(page)]
            // Home-stutter fix: the animated colour is read
            // ONLY in drawBehind below, never in composition.
            // Reading it here recomposed the whole page (art,
            // glow, gradient-stroke texts, buttons) every
            // frame of every 450ms crossfade on all three
            // composed pages. Text brushes use the target
            // palette directly; the panel gradient still
            // crossfades title-to-title in the draw phase.
            val infoColorState = animateColorAsState(
                targetValue = artPalette.primary,
                animationSpec = tween(450),
                label = "featuredInfoColor",
            )
            // Aurora Diagonal soft (Mohammed approved
            // previews 2026-12-27): vivid dynamic info
            // gradient + gradient info text per title,
            // luminance capped, no brown/muted, info
            // section only (art untouched, no tint).
            // Batch 4 (audit #12): brushes remembered by palette
            // instead of allocated on every page recomposition;
            // identical colours/look.
            val aurora = remember(artPalette) {
                featuredAuroraColors(
                    artPalette.primary, artPalette.secondary,
                )
            }
            val (auroraStops, auroraText, auroraOutline) = aurora
            // Words extract the art colour in BOTH styles
            // (Mohammed approved preview 2026-12-28:
            // Classic words like Tilted).
            val infoTextBrush = remember(auroraText) {
                Brush.linearGradient(
                    listOf(
                        Color.White,
                        auroraText.first,
                        auroraText.second,
                    ),
                )
            }
            val metaTextBrush = remember(auroraText) {
                Brush.linearGradient(
                    listOf(auroraText.first, auroraText.second),
                )
            }
            val outlineBrush = remember(auroraOutline) {
                Brush.linearGradient(auroraOutline)
            }
            // Buttons match the title card colour in both
            // styles: Play brighter shade, Details/My
            // List/heart deep shade + light outline.
            val buttonColors = remember(artPalette) {
                FeaturedColorTool.buttonColors(
                    artPalette.primary,
                )
            }
            val playButtonBrush = remember(buttonColors) {
                Brush.horizontalGradient(buttonColors.play)
            }
            val deepButtonBrush = remember(buttonColors) {
                Brush.horizontalGradient(buttonColors.deep)
            }
            val buttonBorderBrush = remember(buttonColors) {
                Brush.horizontalGradient(
                    listOf(
                        buttonColors.outline,
                        buttonColors.outline,
                    ),
                )
            }
            // Art Bleed Seam (Mohammed chose B
            // 2026-12-28; glow from poster art added
            // 2026-12-29, static, no 3D/motion): glow
            // behind the card extracted from this
            // poster's art, art-bottom fade into the
            // panel, no seam line. Coloured
            // shadow deliberately NOT in this piece
            // (main v1.2.348 crash suspect, returns last
            // alone). Classic and Tilted share it.
            val bleedColors = remember(artPalette) {
                FeaturedColorTool.bleedColors(
                    artPalette.primary,
                    artPalette.secondary,
                )
            }
            // Outline follows Featured card/poster colour,
            // never app accent (Mohammed 2026-12-29).
            // Tilted ghosts softer alpha than Classic.
            val rimColors = remember(artPalette) {
                FeaturedColorTool.rimColors(
                    artPalette.primary,
                    artPalette.secondary,
                )
            }
            val borderBrush = remember(rimColors, classic) {
                val alpha = if (classic) 0.92f else 0.72f
                Brush.linearGradient(
                    rimColors.map { it.copy(alpha = alpha) },
                )
            }
            // One cached panel brush shared by the outer card
            // and the info box (same gradient): rebuilt only
            // while the 450ms colour crossfade is actually
            // moving, never per draw at rest.
            val panelBrushCache = remember {
                object {
                    var primary: Color? = null
                    var secondary: Color? = null
                    var brush: Brush? = null
                }
            }
            fun panelBrush(): Brush {
                // Classic info background extracts the art
                // colour like Tilted (Mohammed 2026-12-28);
                // the old fixed navy panel is gone.
                val primary = infoColorState.value
                val secondary = artPalette.secondary
                val cached = panelBrushCache.brush
                if (cached != null &&
                    panelBrushCache.primary == primary &&
                    panelBrushCache.secondary == secondary
                ) {
                    return cached
                }
                val next = Brush.linearGradient(
                    featuredAuroraColors(primary, secondary).first,
                )
                panelBrushCache.primary = primary
                panelBrushCache.secondary = secondary
                panelBrushCache.brush = next
                return next
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        // Cover-flow feel, draw-phase only, no alpha
                        // (alpha forces an offscreen layer per page).
                        val pageOffset = runCatching {
                            pagerState.getOffsetDistanceInPages(page)
                        }.getOrDefault(0f)
                        val distance = kotlin.math.abs(pageOffset).coerceIn(0f, 1f)
                        // Orbit cover-flow: neighbours shrink,
                        // turn and sink slightly as they leave
                        // centre, incoming card rises/flattens
                        // into place — continuous with swipe
                        // offset, settles exactly flat at centre.
                        // Orbit arc: neighbours swing back,
                        // turn toward centre, tilt and drop
                        // along a curve; incoming card rises,
                        // untilts and lands flat exactly at
                        // centre. All draw-phase, 120Hz-safe.
                        val signed = pageOffset.coerceIn(-1f, 1f)
                        // Impressive orbit swipe (Mohammed:
                        // still meh): neighbours swing deep
                        // back on an arc — stronger turn,
                        // tilt, drop and pull toward centre
                        // — while the incoming card rises,
                        // untilts and lands flat exactly at
                        // centre. Eased by distance^1.5 so
                        // motion is gentle near centre and
                        // dramatic at the edges. Draw-phase
                        // only, 120Hz-safe.
                        val eased = if (classic) {
                            0f
                        } else {
                            distance * kotlin.math.sqrt(distance)
                        }
                        // Ghosts more visible, tilted
                        // OUTWARD (Mohammed 2026-12-27):
                        // left ghost tilts left, right
                        // ghost tilts right (rotationZ sign
                        // follows page side), wider peek,
                        // gentler shrink/turn so artwork
                        // reads as a real card each side.
                        scaleX = 1f - eased * 0.06f
                        scaleY = 1f - eased * 0.06f
                        rotationY = if (classic) 0f else signed * -18f
                        rotationZ = if (classic) 0f else signed * 7f
                        translationY = eased * 30f
                        translationX = if (classic) 0f else signed * -14f
                        cameraDistance = 11f * density
                    }
                    .pressBounce(interaction, 0.98f)
                    // Ambient rays on the effects engine
                    // (v1.2.257, Mohammed): shader light shaped
                    // to the card, lively idle, touch-reactive,
                    // no scroll fade, neighbours protected.
                    // INSIDE the cover-flow + press layers
                    // (2026-12-26): the glow used to sit outside
                    // them, so mid-swipe the card scaled/rotated
                    // away from its own untransformed glow and
                    // the leftover ring showed as a hard
                    // rectangular frame/band around the card.
                    // Now the light transforms exactly with the
                    // card, and the signed page offset drives
                    // the swipe-direction lean in the engine.
                    .featuredAmbientGlow(bleedColors) {
                        runCatching {
                            pagerState.getOffsetDistanceInPages(page)
                        }.getOrDefault(0f)
                    }
                    .shadow(3.dp, RoundedCornerShape(36.dp), clip = false)
                    .clip(RoundedCornerShape(36.dp))
                    .border(
                        1.2.dp,
                        borderBrush,
                        RoundedCornerShape(36.dp),
                    )
                    // Trace v1.2.408: no outer panelBrush
                    // draw here -- the info box below paints
                    // the identical panel gradient and the
                    // art covers the top, so this was a
                    // full-card gradient recorded + rastered
                    // under opaque content every entry/idle
                    // glow frame. Visible pixels identical.
                    .drawWithContent {
                        drawContent()
                        val distance = kotlin.math.abs(
                            runCatching {
                                pagerState.getOffsetDistanceInPages(page)
                            }.getOrDefault(0f),
                        ).coerceIn(0f, 1f)
                        if (!classic && distance > 0.01f) {
                            drawRect(
                                Color.Black.copy(alpha = distance * 0.18f),
                            )
                        }
                    }
                    .clickable(interactionSource = interaction, indication = null) {
                        recordFeatured(
                            "${item.type}_${item.id}", page,
                        )
                        onOpen(item)
                    }
                    // Ghost neighbours (audit1 #41): peeking
                    // pages stay tappable/swipeable, but
                    // TalkBack must not focus their title,
                    // Play/Details/heart as if they were the
                    // current card. Only the settled page
                    // exposes semantics.
                    .then(
                        if (!isSettledPage) {
                            Modifier.clearAndSetSemantics { }
                        } else {
                            Modifier
                        },
                    )
            ) {
                // Orbit Editorial Rail (Mohammed approved
                // preview 2026-12-27): narrower centre card,
                // dim ghost neighbours, orbit light behind,
                // side rail + distinguishable info hierarchy.
                // Bigger art, full-bleed, NO bars (Mohammed
                // screenshot 2026-12-27): the 2.35:1 box +
                // Fit left black bars left/right whenever
                // art was a portrait poster fallback or a
                // 16:9 backdrop. Art is back to a bigger
                // 16:9 box and Crop fills it edge-to-edge;
                // the card stays shorter via the smaller
                // title/tighter info below. Parallax moves
                // a 1.18x-scaled art INSIDE the clipped box,
                // so no edge gap ever opens mid-swipe.
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Taller clean art (Mohammed 2026-12-27):
                    // no tint, no gradient, no info over it.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f),
                    ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val pageOffset = runCatching {
                                    pagerState
                                        .getOffsetDistanceInPages(page)
                                }.getOrDefault(0f)
                                val signed =
                                    pageOffset.coerceIn(-1f, 1f)
                                scaleX = if (classic) 1f else 1.12f
                                scaleY = if (classic) 1f else 1.12f
                                translationX =
                                    if (classic) 0f else signed * -36f
                            },
                    ) {
                        if (item.type == ContentType.LIVE) {
                            PosterImage(
                                url = item.icon,
                                type = item.type,
                                title = item.name,
                                fitLogo = true,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            ArtImage(
                                item = item,
                                slot = ArtSlot.BACKDROP_FEATURED,
                                modifier = Modifier.fillMaxSize(),
                                reserveAspect = false,
                                cropArt = true,
                                // Proper art only (ArtImage
                                // gate): provider fallback
                                // never marks reveal-ready.
                                onArtLoaded = {
                                    loadedArtPages[page] = true
                                },
                                // Genuine grey proper art:
                                // charcoal is its real
                                // palette, sampled-final so
                                // reveal never waits on it.
                                onArtNoColour = {
                                    val key =
                                        "${item.type}_${item.id}"
                                    val charcoal = FeaturedPalette(
                                        primary = Color.hsl(
                                            0f, 0f, 0.13f,
                                        ),
                                        secondary = null,
                                    )
                                    if (sampledPalettes[key] !=
                                        charcoal
                                    ) {
                                        sampledPalettes[key] =
                                            charcoal
                                        colorCache.sampled[key] =
                                            charcoal
                                    }
                                },
                                onArtColor = { palette, _ ->
                                    val key = "${item.type}_${item.id}"
                                    if (sampledPalettes[key] != palette) {
                                        sampledPalettes[key] = palette
                                        // Write through so disposal
                                        // before assignment lands
                                        // still keeps the sample.
                                        colorCache.sampled[key] = palette
                                    }
                                },
                            )
                        }
                    }
                    // No FEATURED label on the art
                    // (Mohammed 2026-12-27): clean artwork.
                    // Live keeps its badge only.
                    if (item.type == ContentType.LIVE) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(14.dp),
                        ) { LiveBadge() }
                    }
                    // Art Bleed Seam fade: only the art
                    // bottom melts into the info panel
                    // colour; the rest of the art stays
                    // clean and untinted.
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(54.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Transparent,
                                        auroraStops[0].copy(
                                            alpha = 0.55f,
                                        ),
                                        auroraStops[0],
                                    ),
                                ),
                            ),
                    )
                    // No seam line (Mohammed removed it
                    // 2026-12-29): fade only, no visible
                    // line at the art/info join.
                    }
                // Info sits BELOW the art, never over it;
                // dynamic colour lives in the panel, words,
                // buttons and glow (Art Bleed).
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            drawRect(panelBrush())
                        },
                ) {
                // No IntrinsicSize.Min here (v1.2.286 crash fix,
                // same class as v1.2.192 Settings crash): intrinsic
                // measurement reaches GradientButton(fitText=true),
                // whose BoxWithConstraints cannot answer intrinsic
                // queries and crashes composition — Home opens
                // straight into Featured, so the app crashed on
                // open. The editorial rail is an overlay matched
                // to the measured info column instead.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 20.dp, end = 20.dp,
                            top = 12.dp,
                            bottom = if (classic) 20.dp else 16.dp,
                        ),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        FeaturedGradientText(
                            L10n.t(
                                when (item.type) {
                                    ContentType.LIVE -> "Live"
                                    ContentType.SERIES -> "Series"
                                    else -> "Movie"
                                },
                            ).uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            fillBrush = metaTextBrush,
                            outlineBrush = outlineBrush,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = if (L10n.arabic) 0.sp else 1.2.sp,
                        )
                        Spacer(Modifier.height(2.dp))
                        // One-line smaller title (Mohammed:
                        // no reserved second line): shrink-to-
                        // fit, never wraps, card stays short.
                        OneRowShrinkText(
                            item.name,
                            color = Color.White,
                            style = (
                                if (classic) {
                                    MaterialTheme.typography.headlineMedium
                                } else {
                                    MaterialTheme.typography.headlineSmall
                                }
                            ).copy(
                                fontWeight = FontWeight.ExtraBold,
                                lineHeight = (
                                    if (classic) {
                                        MaterialTheme.typography
                                            .headlineMedium
                                    } else {
                                        MaterialTheme.typography
                                            .headlineSmall
                                    }
                                ).fontSize,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            brush = infoTextBrush,
                            outlineBrush = outlineBrush,
                            outlineWidth = 4f,
                        )
                        Spacer(Modifier.height(if (classic) 6.dp else 4.dp))
                        Row(
                            modifier = Modifier.heightIn(min = 22.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            ImdbRatingBadge(item)
                            val year = item.releaseDate.take(4)
                            if (!classic && year.isNotBlank()) {
                                FeaturedGradientText(
                                    year,
                                    style = MaterialTheme.typography.labelLarge,
                                    fillBrush = metaTextBrush,
                                    outlineBrush = outlineBrush,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            val duration =
                                formatDuration(item.durationSecs)
                            if (!classic && duration.isNotBlank()) {
                                FeaturedGradientText(
                                    duration,
                                    style = MaterialTheme.typography.labelLarge,
                                    fillBrush = metaTextBrush,
                                    outlineBrush = outlineBrush,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            // Memoized like Detail (v1.2.386):
                            // mergedGenre re-normalized the
                            // title and re-split three genre
                            // sources on every recomposition
                            // of every Featured page, and its
                            // snapshot read was the v1.2.385
                            // crash site. rememberMergedGenre
                            // subscribes to this title's raw
                            // entries only and recomputes when
                            // they actually change.
                            val mergedGenre =
                                rememberMergedGenre(item)
                            val genres = remember(
                                mergedGenre, classic,
                            ) {
                                mergedGenre
                                    .split('/', ',', '·')
                                    .map { it.trim() }
                                    .filter { it.isNotBlank() }
                                    .take(if (classic) 4 else 3)
                                    .joinToString(
                                        if (classic) {
                                            " / "
                                        } else {
                                            " · "
                                        },
                                    ) {
                                        it.uppercase()
                                    }
                            }
                            if (genres.isNotBlank()) {
                                OneRowShrinkText(
                                    genres,
                                    color = Color.White.copy(alpha = 0.92f),
                                    style = MaterialTheme.typography
                                        .labelLarge.copy(
                                            fontWeight =
                                                FontWeight.Bold,
                                            letterSpacing =
                                                if (L10n.arabic) {
                                                    0.sp
                                                } else {
                                                    0.4.sp
                                                },
                                        ),
                                    modifier = Modifier.weight(1f),
                                    brush = metaTextBrush,
                                    outlineBrush = outlineBrush,
                                    outlineWidth = 3f,
                                )
                            }
                        }
                        Spacer(Modifier.height(if (classic) 10.dp else 8.dp))
                        // Equal spacing + equal heights:
                        // Play/Details share weight, heart is
                        // the same 48dp height, 10dp gaps.
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            GradientButton(
                                text = if (item.type == ContentType.LIVE) {
                                    "Watch live"
                                } else {
                                    "Play"
                                },
                                onClick = {
                                    recordFeatured(
                                        "${item.type}_${item.id}", page,
                                    )
                                    onPlay(item)
                                },
                                icon = Icons.Filled.PlayArrow,
                                modifier = Modifier.weight(1f),
                                compact = true,
                                fitText = true,
                                glowingIcon = true,
                                glowingIconScale = 0.56f,
                                minHeight = if (classic) 52.dp else 48.dp,
                                fillBrush = playButtonBrush,
                                borderBrush = buttonBorderBrush,
                            )
                            GlassButton(
                                text = L10n.t("Details"),
                                onClick = {
                                    recordFeatured(
                                        "${item.type}_${item.id}", page,
                                    )
                                    onOpen(item)
                                },
                                modifier = Modifier.weight(1f),
                                compact = true,
                                minHeight = if (classic) 52.dp else 48.dp,
                                fillBrush = deepButtonBrush,
                                borderBrush = buttonBorderBrush,
                                contentColor = Color.White,
                            )
                            if (classic) {
                                GlassButton(
                                    text = L10n.t("My List"),
                                    onClick = { onToggleMyList(item) },
                                    icon = if (isInMyList(item)) {
                                        Icons.Filled.Favorite
                                    } else {
                                        Icons.Filled.FavoriteBorder
                                    },
                                    modifier = Modifier.weight(1.15f),
                                    compact = true,
                                    minHeight = 52.dp,
                                    fillBrush = deepButtonBrush,
                                    borderBrush = buttonBorderBrush,
                                    contentColor = Color.White,
                                )
                            } else {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(deepButtonBrush)
                                    .border(
                                        1.dp,
                                        buttonBorderBrush,
                                        CircleShape,
                                    )
                                    .semantics {
                                        role = Role.Button
                                        contentDescription = L10n.t("My List")
                                    }
                                    .clickable { onToggleMyList(item) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (isInMyList(item)) {
                                        Icons.Filled.Favorite
                                    } else {
                                        Icons.Filled.FavoriteBorder
                                    },
                                    contentDescription = null,
                                    tint = if (isInMyList(item)) {
                                        buttonColors.outline
                                    } else {
                                        Color.White
                                    },
                                    modifier = Modifier.size(24.dp),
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
        if (items.size > 1) {
            FeaturedDots(
                pagerState = pagerState,
                count = items.size,
                realIndex = { realIndex(it) },
            )
        }
    }
}

/** Dots leaf (v1.2.308): currentPage is read HERE only, so
 *  a swipe recomposes the dots row, not the carousel. */
@Composable
private fun FeaturedDots(
    pagerState: androidx.compose.foundation.pager.PagerState,
    count: Int,
    realIndex: (Int) -> Int,
) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                (0 until count).forEach { i ->
                    val selected = realIndex(pagerState.currentPage) == i
                    val dotPop = animateFloatAsState(
                        targetValue = if (selected) 1.3f else 1f,
                        animationSpec = AnimationPrefs.popSpec(),
                        label = "heroDotPop",
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .graphicsLayer {
                                scaleX = dotPop.value
                                scaleY = dotPop.value
                            }
                            .animateContentSize(animationSpec = AnimationPrefs.springSpec())
                            .width(if (selected) 22.dp else 7.dp)
                            .height(7.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (selected) NovaColors.accentGradient
                                else heroDotIdleBrush
                            )
                    )
                }
            }
}


/** Shimmer placeholder rows while derived home data is computed off-main. */
@Composable
internal fun HomeShimmerRows(dataSaver: Boolean) {
    // Alpha read in graphicsLayer (draw phase), never
    // composition: shimmer rows must not recompose per frame.
    val alphaState = if (dataSaver || !AnimationPrefs.bouncy) {
        remember { mutableStateOf(0.5f) }
    } else {
        val transition = rememberInfiniteTransition(label = "homeShimmer")
        transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.75f,
            animationSpec = infiniteRepeatable(
                tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse,
            ),
            label = "shimmerAlpha",
        )
    }
    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        repeat(2) {
            Box(
                modifier = Modifier
                    .width(160.dp)
                    .height(22.dp)
                    .graphicsLayer { this.alpha = alphaState.value }
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f))
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .width(130.dp)
                            .height(190.dp)
                            .graphicsLayer { this.alpha = alphaState.value }
                            .clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * Live Now: favorite + recently watched channels (windowed to 20) with
 * EPG now-playing for the first few. EPG fetches are small, parallel,
 * and only run when this row is composed.
 */
@Composable
internal fun LiveNowRow(
    vm: AppViewModel,
    state: HomeSlice,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
    onPlay: (PlayRequest) -> Unit,
    undoSnackbar: (String, () -> Unit) -> Unit,
) {
    val progress by vm.progressState.collectAsStateWithLifecycle()
    val channels = remember(
        state.favorites, progress.history, state.itemIndex, state.activeProfileId,
        state.settings.parentalEnabled, state.adultUnlocked,
        state.hiddenCategories, state.settings.liveNowDismissedKeys,
    ) {
        // Channels dismissed with the card X (per viewer +
        // server profile) never enter the row, so the next
        // channels fill their slots instead of leaving gaps.
        val dismissed = state.settings.liveNowDismissedKeys.toSet()
        val seen = LinkedHashSet<String>()
        val out = ArrayList<StreamItem>()
        fun add(item: StreamItem?) {
            if (item != null && item.type == ContentType.LIVE &&
                Visibility.isVisible(item, adultHidden(state), hiddenKeys(state)) &&
                com.neo.novastream.data.LiveNowDismissals.key(
                    state.activeProfileId, item.id,
                ) !in dismissed &&
                seen.add(item.id)
            ) {
                out.add(item)
            }
        }
        state.favorites
            .filter { it.profileId == state.activeProfileId && it.type == ContentType.LIVE }
            .forEach { add(state.itemIndex["${it.type}_${it.itemId}"]) }
        progress.history
            .filter { it.profileId == state.activeProfileId && it.type == ContentType.LIVE }
            .forEach { add(state.itemIndex["${it.type}_${it.itemId}"]) }
        out.take(20)
    }
    if (channels.isEmpty()) return

    val epgByChannel by produceState<Map<String, com.neo.novastream.data.EpgProgram>>(
        initialValue = emptyMap(), channels,
    ) {
        value = withContext(Dispatchers.IO) {
            coroutineScope {
                channels.take(8).map { channel ->
                    async {
                        val nowSec = System.currentTimeMillis() / 1000
                        val program = vm.fetchShortEpg(channel.id)
                            .firstOrNull { nowSec in it.start until it.end }
                        if (program != null) channel.id to program else null
                    }
                }.awaitAll().filterNotNull().toMap()
            }
        }
    }

    SectionHeader(L10n.t("Live Now"))
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.bouncyEntrance(2),
    ) {
        items(channels, key = { "ln_${it.id}" }, contentType = { "channel" }) { channel ->
            val program = epgByChannel[channel.id]
            GlassCard(
                onClick = { vm.playItem(channel, channels, onPlay = onPlay) },
                // Same width as the rest of the Home cards
                // (130dp ItemGridCard rows); the exact Live Now
                // design is unchanged, just no longer oversized.
                // The 96dp logo area is the live grid card's
                // 4:3 poster height at this width.
                modifier = Modifier.width(130.dp),
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(0.dp),
            ) {
                Column {
                    Box {
                        PosterImage(
                            url = channel.icon,
                            type = ContentType.LIVE,
                            title = channel.name,
                            fitLogo = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(96.dp),
                        )
                        Box(modifier = Modifier.padding(8.dp)) { LiveBadge() }
                        // Exact Continue Watching dismiss X
                        // (shared DismissXButton, same corner
                        // inset), opposite the LIVE badge so
                        // nothing overlaps or is cut off at
                        // 130dp: badge ends ~53dp in, the X
                        // visual starts ~82dp in.
                        DismissXButton(
                            contentDescription =
                                L10n.t("Remove from Live Now"),
                            onClick = {
                                vm.dismissLiveNow(channel)
                                undoSnackbar(
                                    "Removed from Live Now",
                                ) { vm.restoreLiveNow(channel) }
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .padding(12.dp)
                            // heightIn(min): identical at
                            // 100%, no clip at large font
                            // (audit #6).
                            .heightIn(min = 72.dp),
                    ) {
                        Text(
                            // Same readable-name cleaning as the
                            // live grid cards: provider decoration
                            // must not eat the narrower card.
                            cleanLiveChannelName(channel.name),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            program?.title ?: "Tap to watch",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (program != null && program.end > program.start) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = {
                                    CatalogQuery.liveProgramFraction(
                                        System.currentTimeMillis() / 1000,
                                        program.start, program.end,
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(50)),
                                color = NovaColors.Magenta,
                                trackColor = Color.White.copy(alpha = 0.15f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Download/staging progress + status, exact dialog design;
 *  extracted so UpdateDialog stays under detekt complexity. */
@Suppress("FunctionNaming") // Compose PascalCase, as elsewhere
@Composable
private fun UpdateProgressSection(state: UpdateState) {
    val installing = state.updateInstalling
    val busy = installing || state.updateProgress >= 0
    if (busy) {
        Spacer(Modifier.height(14.dp))
        // Stylish gradient progress bar (download,
        // then staging progress
        // before the Android installer pops up).
        val animatedFraction by animateFloatAsState(
            targetValue = state.updateProgressFraction
                .coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 250),
            label = "updateProgress",
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(9.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                // TalkBack progress (audit2 #45): the bar
                // was a plain Box with no range info.
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = state.updateProgress
                            .coerceIn(0, 100).toFloat(),
                        range = 0f..100f,
                    )
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedFraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(NovaColors.accentGradient)
            )
        }
        Spacer(Modifier.height(7.dp))
        Text(
            L10n.t(
                (if (installing) {
                    "Installing update… "
                } else {
                    "Downloading update… "
                }) + state.updateProgress
                    .coerceIn(0, 100) + "%",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
            },
        )
        if (installing &&
            state.updateStatus.isNotBlank()
        ) {
            Spacer(Modifier.height(4.dp))
            Text(
                L10n.t(state.updateStatus),
                style = MaterialTheme.typography
                    .bodySmall,
                color = NovaColors.Gold,
                fontWeight = FontWeight.SemiBold,
            )
        }
    } else if (state.updateStatus.isNotBlank() &&
        !state.updateStatus.startsWith("Update available")
    ) {
        Spacer(Modifier.height(10.dp))
        Text(
            L10n.t(state.updateStatus),
            style = MaterialTheme.typography.bodySmall,
            color = NovaColors.Gold,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * Premium in-app update dialog with smart patch notes: every version
 * newer than installed (skipped ones included), grouped newest-first.
 * One tap downloads in-app with progress, verifies, then installs.
 *
 * v1.2.45: stylish glass/gradient design and DYNAMIC height — the
 * dialog wraps short notes with no huge empty space, grows with the
 * notes, stops at a max height, and long notes scroll inside.
 */
@Composable
fun UpdateDialog(vm: AppViewModel, state: UpdateState) {
    val latest = state.availableUpdates.firstOrNull() ?: return
    val busy = state.updateInstalling ||
        state.updateProgress >= 0
    val actionText = when {
        state.updateInstalling -> "Installing…"
        busy -> "Downloading…"
        else -> "Update now"
    }
    val shape = RoundedCornerShape(28.dp)
    Dialog(
        onDismissRequest = { vm.dismissUpdate() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .popEntrance()
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .shadow(18.dp, shape, clip = false)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF15132B),
                            NovaColors.InkRaised,
                            Color(0xFF070A18),
                        )
                    )
                )
                .border(1.2.dp, NovaColors.auroraRim, shape)
                .padding(20.dp),
        ) {
            Column {
                // Header: orb + title + version pill.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NovaLogo(size = 46.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            L10n.t("Update available"),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                        )
                        Text(
                            L10n.t("A new Streamora is ready"),
                            style = MaterialTheme.typography.bodySmall,
                            color = NovaColors.TextSecondary,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                NovaColors
                                    .accentGradientContrastSafe,
                            )
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    ) {
                        Text(
                            "v" + latest.versionName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                        )
                    }
                }
                if (state.availableUpdates.size > 1) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        L10n.t(
                            "Includes " +
                                state.availableUpdates.size +
                                " updates you missed",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.Magenta,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(14.dp))
                // Gradient hairline.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.accentGradient)
                )
                Spacer(Modifier.height(12.dp))
                // Notes: wrap-content height (dynamic), capped, then
                // scrolls inside — never a fixed tall empty box.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp)
                        .verticalScroll(rememberScrollState())
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.045f))
                        .border(
                            1.dp,
                            Color.White.copy(alpha = 0.08f),
                            RoundedCornerShape(18.dp),
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    state.availableUpdates.forEachIndexed { index, release ->
                        if (index > 0) Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(NovaColors.accentGradient)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "v" + release.versionName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        val lines = com.neo.novastream.data.Updater
                            .cleanNotes(release.notes)
                        if (lines.isEmpty()) {
                            Text(
                                L10n.t("Bug fixes and improvements."),
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaColors.TextSecondary,
                            )
                        } else {
                            lines.forEach { line ->
                                Text(
                                    line,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = NovaColors.TextSecondary,
                                    modifier = Modifier.padding(
                                        start = 15.dp, bottom = 3.dp
                                    ),
                                )
                            }
                        }
                    }
                }
                UpdateProgressSection(state)
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassButton(
                        text = L10n.t("Later"),
                        onClick = { vm.dismissUpdate() },
                        modifier = Modifier.weight(1f),
                        compact = true,
                    )
                    GradientButton(
                        text = actionText,
                        onClick = { vm.downloadAndInstallUpdate() },
                        modifier = Modifier.weight(1.35f),
                        compact = true,
                        enabled = !busy,
                    )
                }
            }
        }
    }
}

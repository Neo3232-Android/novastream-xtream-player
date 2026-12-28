package com.neo.novastream.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TasteSignal

/**
 * Batch C UI pieces, built only from the existing premium components
 * (NovaChip / NovaDialog / NovaOptionRow / GlassButton /
 * GradientButton) so they match Streamora exactly. Design preview
 * still to come — layout here is deliberately plain-row/column with
 * centred text and reserved heights, and no new animation at all.
 */

/**
 * Calm taste row (v1.2.140, Mohammed: the three glowing chips
 * looked busy under Play; v1.2.144: more stylish, still calm).
 * One quiet segmented pill with an aurora tick label, a subtle
 * aurora rim and small icons; only the chosen segment lights up
 * with the gradient, the rest stay muted glass. Tap again to
 * clear. Existing pressBounce only — animation v2 untouched.
 */
@Composable
fun TasteSignalRow(
    current: TasteSignal?,
    onSignal: (TasteSignal) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        // Section-style label (Mohammed: vertical line like the
        // other sections): same 4x20 aurora tick as SectionHeader,
        // aligned with the pill below, no glow.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 2.dp, bottom = 7.dp),
        ) {
            Box(
                Modifier
                    .width(4.dp)
                    .height(20.dp)
                    .clip(RoundedCornerShape(50))
                    // Same vertical gradient as the Facts tick.
                    .background(NovaColors.accentGradientVertical),
            )
            Spacer(Modifier.width(10.dp))
            Text(L10n.t("Tune recommendations"),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
                    .copy(alpha = 0.88f),
            )
        }
        val shape = RoundedCornerShape(50)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color(0xFF17173A).copy(alpha = 0.92f),
                            Color(0xFF10142E).copy(alpha = 0.92f),
                            Color(0xFF0C2233).copy(alpha = 0.92f),
                        ),
                    ),
                )
                .border(
                    1.dp,
                    Brush.horizontalGradient(
                        listOf(
                            NovaColors.Violet.copy(alpha = 0.45f),
                            NovaColors.Magenta.copy(alpha = 0.28f),
                            NovaColors.Cyan.copy(alpha = 0.45f),
                        ),
                    ),
                    shape,
                )
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TasteSegment(
                label = "Like",
                icon = Icons.Filled.ThumbUp,
                selected = current == TasteSignal.LIKE,
                modifier = Modifier.weight(1f),
            ) { onSignal(TasteSignal.LIKE) }
            TasteDivider()
            TasteSegment(
                label = "Not for me",
                icon = Icons.Filled.ThumbDown,
                selected = current == TasteSignal.NOT_FOR_ME,
                modifier = Modifier.weight(1.35f),
            ) { onSignal(TasteSignal.NOT_FOR_ME) }
            TasteDivider()
            TasteSegment(
                label = "Hide",
                icon = Icons.Filled.VisibilityOff,
                selected = current == TasteSignal.HIDDEN,
                modifier = Modifier.weight(1f),
            ) { onSignal(TasteSignal.HIDDEN) }
        }
    }
}

@Composable
private fun TasteDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(24.dp)
            .background(Color.White.copy(alpha = 0.08f)),
    )
}

@Composable
private fun TasteSegment(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    // Cool one-shot tap pop (Mohammed): when this segment
    // becomes the chosen one it springs up once and settles —
    // never constant animation, animation v2 untouched
    // elsewhere. No pop on first composition.
    val pop = remember { Animatable(1f) }
    var wasSelected by remember { mutableStateOf(selected) }
    LaunchedEffect(selected) {
        if (selected && !wasSelected) {
            pop.snapTo(0.92f)
            pop.animateTo(
                1f,
                spring(dampingRatio = 0.42f, stiffness = 520f),
            )
        }
        wasSelected = selected
    }
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            }
            .pressBounce(interaction, 0.96f)
            .clip(shape)
            .then(
                if (selected) {
                    Modifier.background(NovaColors.accentGradient)
                } else {
                    Modifier
                },
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
            ) { onClick() }
            .padding(horizontal = 8.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (selected) {
                    Color.White
                } else {
                    MaterialTheme.colorScheme.onSurface
                        .copy(alpha = 0.62f)
                },
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                L10n.t(label),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) {
                    FontWeight.Bold
                } else {
                    FontWeight.SemiBold
                },
                color = if (selected) {
                    Color.White
                } else {
                    MaterialTheme.colorScheme.onSurface
                        .copy(alpha = 0.82f)
                },
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Reason line under a recommendation / similar card. Height is
 * reserved (two lines) so cards in a row never jump when reasons
 * differ in length.
 */
@Composable
fun ReasonText(reason: String, modifier: Modifier = Modifier) {
    Text(
        reason,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 34.dp)
            .padding(top = 6.dp, start = 2.dp, end = 2.dp),
    )
}

/**
 * Versions picker: every quality copy of one title, best first
 * (FHD before 4K). Tapping a copy opens that exact copy.
 */
@Composable
fun VersionsDialog(
    title: String,
    versions: List<StreamItem>,
    currentItemId: String? = null,
    categoryNames: Map<String, String> = emptyMap(),
    onWarm: () -> Unit = {},
    onPick: (StreamItem) -> Unit,
    onDismiss: () -> Unit,
) {
    // Warm every other copy while the picker is open (detail,
    // episodes, cast, similar) so switching is not a cold open.
    LaunchedEffect(versions) { onWarm() }
    NovaDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Filled.Layers,
        title = "Versions",
        subtitle = Discovery.cleanTitle(title),
        buttons = {
            GlassButton(
                text = L10n.t("Close"),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                compact = true,
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NovaDialogText(
                "One card per title — pick the exact copy to open. " +
                    "FHD is recommended; 4K is heaviest.",
            )
            LazyColumn(
                modifier = Modifier.heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(versions, key = { "${it.type}_${it.id}" }) { version ->
                    val year = CatalogQuery.yearOf(version)
                    val category = categoryNames[version.categoryId]
                        ?.trim().orEmpty()
                    val subtitle = listOf(
                        year?.toString().orEmpty(),
                        category,
                        version.ext.uppercase(),
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                    NovaOptionRow(
                        label = "${Discovery.qualityLabel(version)} — " +
                            Discovery.cleanTitle(version.name),
                        subtitle = subtitle,
                        selected = version.id == currentItemId,
                    ) {
                        if (version.id == currentItemId) {
                            onDismiss()
                        } else {
                            // Pick FIRST, then dismiss. The old
                            // dismiss-then-yield-a-frame coroutine
                            // lived in this dialog's composition:
                            // dismissing removed the dialog, which
                            // cancelled the scope before onPick ever
                            // ran, so switching copies did nothing
                            // (v1.2.142 regression). Copies are
                            // warmed while the picker is open, so
                            // the synchronous switch stays smooth.
                            onPick(version)
                            onDismiss()
                        }
                    }
                }
            }
        }
    }
}

/**
 * One expand/collapse Filters section (v1.2.140, Mohammed: even
 * the calm chips were still busy all open at once). Collapsed it
 * is one quiet row — name, current value, chevron — and only one
 * section opens at a time, so the sheet reads as eight calm rows.
 * Expand/collapse uses the same spring as the season picker;
 * animation v2 definitions untouched.
 */
@Composable
private fun FilterSection(
    title: String,
    summary: String,
    active: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    val chevron by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f),
        label = "filterChevron",
    )
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFF181A38).copy(alpha = 0.72f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable { onToggle() }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                L10n.t(title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                softWrap = false,
            )
            Text(
                L10n.t(summary),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (active) {
                    FontWeight.Bold
                } else {
                    FontWeight.Normal
                },
                color = if (active) {
                    Color(0xFFF472B6)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.End,
            )
            Spacer(Modifier.width(6.dp))
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = if (expanded) {
                    L10n.t("Collapse $title")
                } else {
                    L10n.t("Expand $title")
                },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer { rotationZ = chevron },
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(
                spring(dampingRatio = 0.85f, stiffness = 380f),
            ) + fadeIn(tween(160)),
            exit = shrinkVertically(
                spring(dampingRatio = 0.9f, stiffness = 420f),
            ) + fadeOut(tween(120)),
        ) {
            Column(
                modifier = Modifier.padding(
                    start = 14.dp, end = 14.dp, bottom = 14.dp,
                ),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color.White.copy(alpha = 0.10f)),
                )
                Spacer(Modifier.height(12.dp))
                content()
            }
        }
    }
}

/**
 * Calm filter chip (v1.2.139, Mohammed's screenshot: the old
 * full-size NovaChips in horizontal-scroll rows looked busy and
 * clipped at the dialog edge). Smaller pill, gradient only when
 * selected, quiet glass otherwise, label always fully visible.
 * Existing pressBounce only — animation v2 definitions untouched.
 */
@Composable
private fun FilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .pressBounce(interaction, 0.94f)
            .clip(shape)
            .then(
                if (selected) {
                    Modifier.background(NovaColors.accentGradient)
                } else {
                    Modifier
                        .background(Color(0xFF1C1E3E).copy(alpha = 0.72f))
                        .border(
                            1.dp,
                            Color.White.copy(alpha = 0.14f),
                            shape,
                        )
                },
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
            ) { onClick() }
            .padding(horizontal = 15.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            L10n.t(label),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) {
                FontWeight.Bold
            } else {
                FontWeight.SemiBold
            },
            color = if (selected) {
                Color.White
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
            },
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
        )
    }
}

/** Wrapping chip flow — nothing ever clips at the dialog edge. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipFlow(content: @Composable () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/**
 * Browse filters for Movies/Series: sort (incl. A-Z), genre, year
 * range, decade, minimum rating, quality, watched/downloaded and
 * the one-card-per-title dedupe toggle. Every change applies live
 * behind the dialog (off-main, previous list stays painted).
 * Layout v1.2.140: expand/collapse accordion — eight calm rows
 * with current-value summaries, one section open at a time.
 */
@Composable
fun BrowseFilterDialog(
    filters: Discovery.BrowseFilters,
    sort: SortMode,
    onFilters: (Discovery.BrowseFilters) -> Unit,
    onSort: (SortMode) -> Unit,
    onDismiss: () -> Unit,
) {
    NovaDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Filled.Tune,
        title = L10n.t("Filters"),
        subtitle = if (filters.activeCount == 0) {
            "Showing everything"
        } else {
            "${filters.activeCount} active"
        },
        buttons = {
            GlassButton(
                text = "Clear all",
                onClick = {
                    onFilters(
                        Discovery.BrowseFilters(dedupe = filters.dedupe),
                    )
                },
                modifier = Modifier.weight(1f),
                compact = true,
            )
            GradientButton(
                text = L10n.t("Done"),
                fitText = true,
                onClick = onDismiss,
                modifier = Modifier.weight(1.15f),
            )
        },
    ) {
        var openSection by remember { mutableStateOf<String?>(null) }
        fun toggle(name: String) {
            openSection = if (openSection == name) null else name
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FilterSection(
                title = L10n.t("Sort"),
                summary = when (sort) {
                    SortMode.NAME -> "A–Z"
                    SortMode.RECENT -> "Recently added"
                    SortMode.RATING -> "Rating"
                },
                active = sort != SortMode.RECENT,
                expanded = openSection == "Sort",
                onToggle = { toggle("Sort") },
            ) {
            ChipFlow {
                FilterChip("A–Z", sort == SortMode.NAME) {
                    onSort(SortMode.NAME)
                }
                FilterChip("Recently added", sort == SortMode.RECENT) {
                    onSort(SortMode.RECENT)
                }
                FilterChip("Rating", sort == SortMode.RATING) {
                    onSort(SortMode.RATING)
                }
            }
            }

            FilterSection(
                title = "Copies",
                summary = if (filters.dedupe) "Grouped" else "Every copy",
                active = !filters.dedupe,
                expanded = openSection == "Copies",
                onToggle = { toggle("Copies") },
            ) {
            ChipFlow {
                FilterChip("Grouped", filters.dedupe) {
                    onFilters(filters.copy(dedupe = true))
                }
                FilterChip("Every copy", !filters.dedupe) {
                    onFilters(filters.copy(dedupe = false))
                }
            }
            Text(
                L10n.t(
                    "Grouped shows one card per title; versions stay " +
                        "pickable on the title page.",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            }

            FilterSection(
                title = L10n.t("Genre"),
                summary = when {
                    filters.genre.isBlank() -> "Any"
                    filters.genre == "Science Fiction" -> "Sci-Fi"
                    else -> filters.genre
                },
                active = filters.genre.isNotBlank(),
                expanded = openSection == "Genre",
                onToggle = { toggle("Genre") },
            ) {
            ChipFlow {
                FilterChip("Any", filters.genre.isBlank()) {
                    onFilters(filters.copy(genre = ""))
                }
                Discovery.COMMON_GENRES.forEach { genre ->
                    FilterChip(
                        if (genre == "Science Fiction") {
                            "Sci-Fi"
                        } else {
                            genre
                        },
                        filters.genre == genre,
                    ) {
                        onFilters(
                            filters.copy(
                                genre = if (filters.genre == genre) {
                                    ""
                                } else {
                                    genre
                                },
                            ),
                        )
                    }
                }
            }
            }

            FilterSection(
                title = "Year",
                summary = when {
                    filters.yearFrom != null && filters.yearTo != null ->
                        "${filters.yearFrom}–${filters.yearTo}"
                    filters.yearFrom != null -> "From ${filters.yearFrom}"
                    filters.yearTo != null -> "To ${filters.yearTo}"
                    else -> "Any"
                },
                active = filters.yearFrom != null ||
                    filters.yearTo != null,
                expanded = openSection == "Year",
                onToggle = { toggle("Year") },
            ) {
            val currentYear = java.util.Calendar.getInstance()
                .get(java.util.Calendar.YEAR)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                YearStepper(
                    label = "From",
                    year = filters.yearFrom,
                    fallback = 1990,
                ) { year ->
                    onFilters(
                        filters.copy(
                            yearFrom = year,
                            yearTo = filters.yearTo?.let { to ->
                                if (year != null && to < year) year else to
                            },
                        ),
                    )
                }
                YearStepper(
                    label = "To",
                    year = filters.yearTo,
                    fallback = currentYear,
                ) { year ->
                    onFilters(
                        filters.copy(
                            yearTo = year,
                            yearFrom = filters.yearFrom?.let { from ->
                                if (year != null && from > year) year else from
                            },
                        ),
                    )
                }
            }
            if (filters.yearFrom != null || filters.yearTo != null) {
                Spacer(Modifier.height(8.dp))
                ChipFlow {
                    FilterChip("Any year", false) {
                        onFilters(
                            filters.copy(yearFrom = null, yearTo = null),
                        )
                    }
                }
            }

            }

            FilterSection(
                title = "Decade",
                summary = when (filters.decade) {
                    null -> "Any"
                    1960 -> "Older"
                    else -> "${filters.decade}s"
                },
                active = filters.decade != null,
                expanded = openSection == "Decade",
                onToggle = { toggle("Decade") },
            ) {
            ChipFlow {
                FilterChip("Any", filters.decade == null) {
                    onFilters(filters.copy(decade = null))
                }
                listOf(2020, 2010, 2000, 1990, 1980, 1970, 1960)
                    .forEach { decade ->
                        FilterChip(
                            if (decade == 1960) {
                                "Older"
                            } else {
                                "${decade}s"
                            },
                            filters.decade == decade,
                        ) {
                            onFilters(
                                filters.copy(
                                    decade = if (filters.decade == decade) {
                                        null
                                    } else {
                                        decade
                                    },
                                ),
                            )
                        }
                    }
            }

            }

            FilterSection(
                title = "Rating",
                summary = if (filters.minRating > 0.0) {
                    "${filters.minRating.toInt()}+"
                } else {
                    "Any"
                },
                active = filters.minRating > 0.0,
                expanded = openSection == "Rating",
                onToggle = { toggle("Rating") },
            ) {
            ChipFlow {
                FilterChip("Any", filters.minRating <= 0.0) {
                    onFilters(filters.copy(minRating = 0.0))
                }
                listOf(6.0, 7.0, 8.0, 9.0).forEach { rating ->
                    FilterChip(
                        "${rating.toInt()}+",
                        filters.minRating == rating,
                    ) {
                        onFilters(filters.copy(minRating = rating))
                    }
                }
            }
            Text(
                L10n.t(
                    "Real IMDb/TMDB ratings — titles with no known " +
                        "rating yet hide while a minimum is set.",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            }

            FilterSection(
                title = L10n.t("Quality"),
                summary = when (filters.quality) {
                    Discovery.QualityFilter.ANY -> "Any"
                    Discovery.QualityFilter.FHD -> "FHD"
                    Discovery.QualityFilter.HD -> "HD"
                    Discovery.QualityFilter.SD -> "SD"
                    Discovery.QualityFilter.UHD_4K -> "4K"
                    Discovery.QualityFilter.STANDARD -> "No tag"
                },
                active = filters.quality !=
                    Discovery.QualityFilter.ANY,
                expanded = openSection == "Quality",
                onToggle = { toggle("Quality") },
            ) {
            ChipFlow {
                listOf(
                    Discovery.QualityFilter.ANY to "Any",
                    Discovery.QualityFilter.FHD to "FHD",
                    Discovery.QualityFilter.HD to "HD",
                    Discovery.QualityFilter.SD to "SD",
                    Discovery.QualityFilter.UHD_4K to "4K",
                    Discovery.QualityFilter.STANDARD to "No tag",
                ).forEach { (quality, label) ->
                    FilterChip(label, filters.quality == quality) {
                        onFilters(filters.copy(quality = quality))
                    }
                }
            }

            }

            FilterSection(
                title = L10n.t("Library"),
                summary = listOfNotNull(
                    when (filters.watched) {
                        Discovery.WatchedFilter.ANY -> null
                        Discovery.WatchedFilter.WATCHED -> "Watched"
                        Discovery.WatchedFilter.UNWATCHED -> "Unwatched"
                    },
                    if (filters.downloadedOnly) "Downloaded" else null,
                ).joinToString(" · ").ifBlank { "All" },
                active = filters.watched !=
                    Discovery.WatchedFilter.ANY || filters.downloadedOnly,
                expanded = openSection == "Library",
                onToggle = { toggle("Library") },
            ) {
            ChipFlow {
                FilterChip(
                    "All",
                    filters.watched == Discovery.WatchedFilter.ANY &&
                        !filters.downloadedOnly,
                ) {
                    onFilters(
                        filters.copy(
                            watched = Discovery.WatchedFilter.ANY,
                            downloadedOnly = false,
                        ),
                    )
                }
                FilterChip(
                    "Watched",
                    filters.watched == Discovery.WatchedFilter.WATCHED,
                ) {
                    onFilters(
                        filters.copy(
                            watched = if (
                                filters.watched ==
                                Discovery.WatchedFilter.WATCHED
                            ) {
                                Discovery.WatchedFilter.ANY
                            } else {
                                Discovery.WatchedFilter.WATCHED
                            },
                        ),
                    )
                }
                FilterChip(
                    "Unwatched",
                    filters.watched == Discovery.WatchedFilter.UNWATCHED,
                ) {
                    onFilters(
                        filters.copy(
                            watched = if (
                                filters.watched ==
                                Discovery.WatchedFilter.UNWATCHED
                            ) {
                                Discovery.WatchedFilter.ANY
                            } else {
                                Discovery.WatchedFilter.UNWATCHED
                            },
                        ),
                    )
                }
                FilterChip("Downloaded", filters.downloadedOnly) {
                    onFilters(
                        filters.copy(
                            downloadedOnly = !filters.downloadedOnly,
                        ),
                    )
                }
            }
            }
        }
    }
}

@Composable
private fun YearStepper(
    label: String,
    year: Int?,
    fallback: Int,
    modifier: Modifier = Modifier,
    onYear: (Int?) -> Unit,
) {
    // Compact full-width row (polish pass): the old side-by-side
    // cards squeezed two 44dp buttons + "Any" into half the sheet,
    // so the plus collapsed into an oval and the minus looked
    // oversized. Label left, one calm pill right, equal circles.
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            L10n.t(label),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(44.dp),
            maxLines = 1,
            softWrap = false,
        )
        val shape = RoundedCornerShape(50)
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(shape)
                .background(Color(0xFF121430).copy(alpha = 0.82f))
                .border(1.dp, Color.White.copy(alpha = 0.12f), shape)
                .padding(horizontal = 5.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            YearButton("−", "Decrease $label year") {
                onYear(((year ?: fallback) - 1).coerceIn(1900, 2100))
            }
            Text(
                year?.let { L10n.digits(it) } ?: L10n.t("Any"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.weight(1f),
            )
            YearButton("+", "Increase $label year") {
                onYear(((year ?: fallback) + 1).coerceIn(1900, 2100))
            }
        }
    }
}

/**
 * Equal year button: 44dp touch target, 36dp visual circle, so
 * minus and plus always match and never squeeze into ovals.
 */
@Composable
private fun YearButton(
    symbol: String,
    description: String,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(44.dp)
            .pressBounce(interaction, 0.92f)
            .semantics {
                role = Role.Button
                contentDescription = description
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
            ) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color(0xFF26284F).copy(alpha = 0.92f))
                .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                symbol,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

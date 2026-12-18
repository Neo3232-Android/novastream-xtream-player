package com.neo.novastream.ui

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
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

/** Like / Not for me / Hide row for title details. Tap again to clear. */
@Composable
fun TasteSignalRow(
    current: TasteSignal?,
    onSignal: (TasteSignal) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        NovaChip(
            label = if (current == TasteSignal.LIKE) "Liked ✓" else "Like",
            selected = current == TasteSignal.LIKE,
            modifier = Modifier.weight(1f),
            neonGlow = true,
            fillWidth = true,
        ) { onSignal(TasteSignal.LIKE) }
        NovaChip(
            label = if (current == TasteSignal.NOT_FOR_ME) {
                "Not for me ✓"
            } else {
                "Not for me"
            },
            selected = current == TasteSignal.NOT_FOR_ME,
            modifier = Modifier.weight(1.35f),
            neonGlow = true,
            fillWidth = true,
        ) { onSignal(TasteSignal.NOT_FOR_ME) }
        NovaChip(
            label = if (current == TasteSignal.HIDDEN) "Hidden ✓" else "Hide",
            selected = current == TasteSignal.HIDDEN,
            modifier = Modifier.weight(1f),
            neonGlow = true,
            fillWidth = true,
        ) { onSignal(TasteSignal.HIDDEN) }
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
    onPick: (StreamItem) -> Unit,
    onDismiss: () -> Unit,
) {
    NovaDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Filled.Layers,
        title = "Versions",
        subtitle = Discovery.cleanTitle(title),
        buttons = {
            GlassButton(
                text = "Close",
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
                    ) { onPick(version) }
                }
            }
        }
    }
}

@Composable
private fun FilterSectionTitle(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
    )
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
            label,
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
 * Layout v1.2.139: calm wrapping chips, short labels, proper round
 * year buttons — no horizontal scrolling, no clipped chips.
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
        title = "Filters",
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
                text = "Done",
                fitText = true,
                onClick = onDismiss,
                modifier = Modifier.weight(1.15f),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            FilterSectionTitle("Sort")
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

            FilterSectionTitle("Copies")
            ChipFlow {
                FilterChip("Grouped", filters.dedupe) {
                    onFilters(filters.copy(dedupe = true))
                }
                FilterChip("Every copy", !filters.dedupe) {
                    onFilters(filters.copy(dedupe = false))
                }
            }
            Text(
                "Grouped shows one card per title; versions stay " +
                    "pickable on the title page.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )

            FilterSectionTitle("Genre")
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

            FilterSectionTitle("Year")
            val currentYear = java.util.Calendar.getInstance()
                .get(java.util.Calendar.YEAR)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                YearStepper(
                    label = "From",
                    year = filters.yearFrom,
                    fallback = 1990,
                    modifier = Modifier.weight(1f),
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
                    modifier = Modifier.weight(1f),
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

            FilterSectionTitle("Decade")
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

            FilterSectionTitle("Rating")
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
                "Real IMDb/TMDB ratings — titles with no known " +
                    "rating yet hide while a minimum is set.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )

            FilterSectionTitle("Quality")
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

            FilterSectionTitle("Library")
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
            Spacer(Modifier.height(10.dp))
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
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Color(0xFF181A38).copy(alpha = 0.72f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            YearButton("−") {
                onYear(((year ?: fallback) - 1).coerceIn(1900, 2100))
            }
            Text(
                year?.toString() ?: "Any",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
            )
            YearButton("+") {
                onYear(((year ?: fallback) + 1).coerceIn(1900, 2100))
            }
        }
    }
}

/** Proper round year button — never a squeezed oval chip. */
@Composable
private fun YearButton(symbol: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(44.dp)
            .pressBounce(interaction, 0.9f)
            .clip(CircleShape)
            .background(Color(0xFF23244E).copy(alpha = 0.9f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
            ) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            symbol,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
    }
}

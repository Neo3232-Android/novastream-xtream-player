package com.neo.novastream.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 14.dp, bottom = 8.dp),
    )
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/**
 * Browse filters for Movies/Series: sort (incl. A-Z), genre, year
 * range, decade, minimum rating, quality, watched, downloaded and
 * the one-card-per-title dedupe toggle. Every change applies live
 * behind the dialog (off-main, previous list stays painted).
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
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            FilterSectionTitle("Sort")
            ChipRow {
                NovaChip("A–Z", sort == SortMode.NAME) {
                    onSort(SortMode.NAME)
                }
                NovaChip("Recently added", sort == SortMode.RECENT) {
                    onSort(SortMode.RECENT)
                }
                NovaChip("Rating", sort == SortMode.RATING) {
                    onSort(SortMode.RATING)
                }
            }

            FilterSectionTitle("One card per title")
            ChipRow {
                NovaChip("On · versions grouped", filters.dedupe) {
                    onFilters(filters.copy(dedupe = true))
                }
                NovaChip("Off · every copy", !filters.dedupe) {
                    onFilters(filters.copy(dedupe = false))
                }
            }

            FilterSectionTitle("Genre")
            ChipRow {
                NovaChip("Any genre", filters.genre.isBlank()) {
                    onFilters(filters.copy(genre = ""))
                }
                Discovery.COMMON_GENRES.forEach { genre ->
                    NovaChip(genre, filters.genre == genre) {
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

            FilterSectionTitle("Year range")
            val currentYear = java.util.Calendar.getInstance()
                .get(java.util.Calendar.YEAR)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                ChipRow {
                    NovaChip("Any year", false) {
                        onFilters(
                            filters.copy(yearFrom = null, yearTo = null),
                        )
                    }
                }
            }

            FilterSectionTitle("Decade")
            ChipRow {
                NovaChip("Any decade", filters.decade == null) {
                    onFilters(filters.copy(decade = null))
                }
                listOf(2020, 2010, 2000, 1990, 1980, 1970, 1960)
                    .forEach { decade ->
                        NovaChip(
                            if (decade == 1960) {
                                "1960s & older"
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

            FilterSectionTitle("Minimum rating")
            ChipRow {
                NovaChip("Any rating", filters.minRating <= 0.0) {
                    onFilters(filters.copy(minRating = 0.0))
                }
                listOf(6.0, 7.0, 8.0, 9.0).forEach { rating ->
                    NovaChip(
                        "${rating.toInt()}+",
                        filters.minRating == rating,
                    ) {
                        onFilters(filters.copy(minRating = rating))
                    }
                }
            }
            Text(
                "Uses real IMDb/TMDB ratings — titles with no known " +
                    "rating yet are hidden while a minimum is set.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )

            FilterSectionTitle("Quality")
            ChipRow {
                listOf(
                    Discovery.QualityFilter.ANY to "Any quality",
                    Discovery.QualityFilter.FHD to "FHD",
                    Discovery.QualityFilter.HD to "HD",
                    Discovery.QualityFilter.SD to "SD",
                    Discovery.QualityFilter.UHD_4K to "4K",
                    Discovery.QualityFilter.STANDARD to "No tag",
                ).forEach { (quality, label) ->
                    NovaChip(label, filters.quality == quality) {
                        onFilters(filters.copy(quality = quality))
                    }
                }
            }

            FilterSectionTitle("Watched")
            ChipRow {
                NovaChip(
                    "All",
                    filters.watched == Discovery.WatchedFilter.ANY,
                ) {
                    onFilters(
                        filters.copy(
                            watched = Discovery.WatchedFilter.ANY,
                        ),
                    )
                }
                NovaChip(
                    "Watched",
                    filters.watched == Discovery.WatchedFilter.WATCHED,
                ) {
                    onFilters(
                        filters.copy(
                            watched = Discovery.WatchedFilter.WATCHED,
                        ),
                    )
                }
                NovaChip(
                    "Unwatched",
                    filters.watched == Discovery.WatchedFilter.UNWATCHED,
                ) {
                    onFilters(
                        filters.copy(
                            watched = Discovery.WatchedFilter.UNWATCHED,
                        ),
                    )
                }
            }

            FilterSectionTitle("Downloaded")
            ChipRow {
                NovaChip("All titles", !filters.downloadedOnly) {
                    onFilters(filters.copy(downloadedOnly = false))
                }
                NovaChip("Downloaded only", filters.downloadedOnly) {
                    onFilters(filters.copy(downloadedOnly = true))
                }
            }
            Spacer(Modifier.height(6.dp))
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
    Column(
        modifier = modifier,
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
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NovaChip("−", false) {
                onYear(((year ?: fallback) - 1).coerceIn(1900, 2100))
            }
            Text(
                year?.toString() ?: "Any",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(52.dp),
            )
            NovaChip("+", false) {
                onYear(((year ?: fallback) + 1).coerceIn(1900, 2100))
            }
        }
    }
}

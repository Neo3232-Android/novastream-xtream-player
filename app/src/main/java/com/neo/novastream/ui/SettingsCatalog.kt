package com.neo.novastream.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.CatalogQuery
import kotlinx.coroutines.launch

@Composable
internal fun SettingsCatalogGroup(vm: AppViewModel, slice: SettingsSlice, settings: AppSettings, refs: SettingsRefs) {
    // Catalog, cleaned up (v1.2.161): frequency is a
    // stylish picker shape (not chips), status is one
    // pill line, refresh is primary, health is a flat
    // row with its result inline.
    Column(
        modifier = Modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        var frequencyExpanded by remember { mutableStateOf(false) }
        val frequencyInteraction =
            remember { MutableInteractionSource() }
        val frequencyChevron by animateFloatAsState(
            targetValue = if (frequencyExpanded) 180f else 0f,
            animationSpec = spring(
                dampingRatio = 0.72f, stiffness = 380f,
            ),
            label = "frequencyChevron",
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(
                    1.dp,
                    NovaColors.Violet.copy(alpha = 0.30f),
                    RoundedCornerShape(22.dp),
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = NovaTokens.TouchTarget)
                    .pressBounce(frequencyInteraction, 0.985f)
                    .novaFocusRing(RoundedCornerShape(22.dp))
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        contentDescription =
                            L10n.t("Change refresh frequency")
                    }
                    .clickable(
                        interactionSource = frequencyInteraction,
                        indication = null,
                    ) { frequencyExpanded = !frequencyExpanded }
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        L10n.t("Automatic refresh"),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        L10n.t("On app open when due, never mid-session"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    L10n.t(settings.autoRefresh),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (LocalNovaDark.current) NovaColors.Cyan else Color(0xFF0E7490),
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = NovaColors.TextSecondary,
                    modifier = Modifier
                        .size(24.dp)
                        .graphicsLayer {
                            rotationZ = frequencyChevron
                        },
                )
            }
            ClippedExpand(visible = frequencyExpanded) {
                Column(
                    modifier = Modifier.padding(
                        start = 10.dp, end = 10.dp, bottom = 10.dp,
                    ),
                ) {
                    AppSettings.AUTO_REFRESH_OPTIONS
                        .forEach { option ->
                            val selected =
                                settings.autoRefresh == option
                            val optionInteraction = remember(option) {
                                MutableInteractionSource()
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .then(
                                        if (selected) {
                                            Modifier.background(
                                                NovaColors
                                                    .accentGradient,
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .pressBounce(
                                        optionInteraction, 0.98f,
                                    )
                                    .novaFocusRing(RoundedCornerShape(14.dp))
                                    .semantics(mergeDescendants = true) {
                                        role = Role.RadioButton
                                        this.selected = selected
                                    }
                                    .clickable(
                                        interactionSource =
                                            optionInteraction,
                                        indication = null,
                                    ) {
                                        vm.updateSettings {
                                            it.copy(
                                                autoRefresh = option,
                                            )
                                        }
                                        frequencyExpanded = false
                                    }
                                    .padding(
                                        horizontal = 14.dp,
                                        vertical = 11.dp,
                                    ),
                                verticalAlignment =
                                    Alignment.CenterVertically,
                            ) {
                                Text(
                                    L10n.t(option),
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme
                                        .typography.bodyLarge,
                                    fontWeight = if (selected) {
                                        FontWeight.Bold
                                    } else {
                                        FontWeight.Normal
                                    },
                                    color = if (selected) {
                                        Color.White
                                    } else {
                                        NovaColors.TextPrimary
                                    },
                                )
                                if (selected) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                }
            }
        }
        val fetchedAt = slice.catalogFetchedAt
        if (fetchedAt > 0) {
            val nextAuto = CatalogQuery.nextAutoRefreshAt(
                settings.autoRefresh, fetchedAt,
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .border(
                        1.dp,
                        NovaColors.Violet.copy(alpha = 0.35f),
                        RoundedCornerShape(50),
                    )
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF34D399)),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    L10n.t("Updated " +
                        formatCatalogTimestamp(fetchedAt) +
                        if (nextAuto != null) {
                            " · Next " +
                                formatCatalogTimestamp(nextAuto)
                        } else {
                            " · Manual only"
                        }),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        GradientButton(
            text = "Refresh catalog now",
            onClick = { vm.refreshCatalog() },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            L10n.t("Live TV, then Movies, then Series"),
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodySmall,
            color = if (LocalNovaDark.current) NovaColors.TextTertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        HorizontalDivider(
            color = NovaColors.Violet.copy(alpha = 0.22f),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    L10n.t("Server health"),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    L10n.t(
                        refs.healthResult
                            ?: "Ping server, check account",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GlassButton(
                text = if (refs.healthChecking) "Checking…" else "Check",
                small = true,
                compact = true,
                onClick = {
                    if (!refs.healthChecking) {
                        refs.healthChecking = true
                        refs.healthResult = "Checking…"
                        refs.settingsScope.launch {
                            vm.serverHealth()
                                .onSuccess { refs.healthResult = it }
                                .onFailure {
                                    refs.healthResult = it.message
                                        ?: "Server unreachable"
                                }
                            refs.healthChecking = false
                        }
                    }
                },
            )
        }
    }
}

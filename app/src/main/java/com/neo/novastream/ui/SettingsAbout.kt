package com.neo.novastream.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun SettingsAboutGroup(vm: AppViewModel, refs: SettingsRefs) {
    // About, cleaned up (v1.2.161): name + version pill on
    // one line, one short description, update as the
    // primary action, licenses as a flat row -- no card
    // nested inside the group card.
    Column(
        modifier = Modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(L10n.t("Streamora"),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
            )
            val versionName = remember {
                runCatching {
                    refs.context.packageManager
                        .getPackageInfo(refs.context.packageName, 0)
                        .versionName
                }.getOrNull() ?: ""
            }
            if (versionName.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(
                            1.dp, NovaColors.accentGradient,
                            RoundedCornerShape(50),
                        )
                        .padding(
                            horizontal = 12.dp, vertical = 5.dp,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "v$versionName",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (LocalNovaDark.current) NovaColors.Cyan else Color(0xFF0E7490),
                    )
                }
            }
        }
        Text(
            L10n.t(
                "IPTV player for your own Xtream / M3U " +
                    "subscription. No content included.",
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        UpdateSettingsRow(vm = vm)
        val licensesInteraction =
            remember { MutableInteractionSource() }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .pressBounce(licensesInteraction, 0.985f)
                .novaFocusRing(RoundedCornerShape(14.dp))
                .semantics(mergeDescendants = true) { role = Role.Button }
                .clickable(
                    interactionSource = licensesInteraction,
                    indication = null,
                ) { refs.showLicenses = true }
                .padding(horizontal = 4.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    L10n.t("Open-source licenses"),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    L10n.t("FFmpeg audio decoder (LGPL)"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme
                        .onSurfaceVariant,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

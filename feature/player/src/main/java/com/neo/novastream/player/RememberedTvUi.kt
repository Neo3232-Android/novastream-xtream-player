package com.neo.novastream.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neo.novastream.ui.GlassCard
import com.neo.novastream.ui.L10n
import com.neo.novastream.ui.NovaColors

/**
 * Remembered TV picker pieces, built exactly from Mohammed's
 * approved preview (2026-12-25) in the existing cast design:
 * gradient medallion, REMEMBERED chip, separate Forget pill,
 * band line, searching card, manual address + plain 3-step
 * check, forget confirm. Text centred in every pill, fitted
 * heights, nothing clipped at large text / Arabic RTL.
 */

private val GreenOk = Color(0xFF34D399)
private val AmberWarn = Color(0xFFFBBF24)
const val ADD_TV_BUTTON_WEIGHT = 1.25f
private const val CHECK_BUTTON_WEIGHT = 1.2f

@Composable
fun GradientPillButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(
                if (enabled) {
                    NovaColors.accentGradient
                } else {
                    Brush.horizontalGradient(
                        listOf(NovaColors.InkHighest, NovaColors.InkHighest),
                    )
                },
            )
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            L10n.t(text),
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun OutlinePillButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textColor: Color = Color.White,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .border(1.dp, NovaColors.accentGradient, CircleShape)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            L10n.t(text),
            color = textColor,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun RememberedTvCard(
    device: Dlna.Device,
    enabled: Boolean,
    onCast: () -> Unit,
    onForget: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(NovaColors.InkCardSoft)
            .border(
                1.dp,
                NovaColors.Magenta.copy(alpha = 0.55f),
                RoundedCornerShape(18.dp),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(enabled = enabled) { onCast() }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(NovaColors.accentGradient),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Cast,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(26.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    device.name,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    L10n.t("Tap to play · direct, no search needed"),
                    style = MaterialTheme.typography.bodySmall,
                    color = NovaColors.Cyan,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(NovaColors.accentGradient)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    L10n.t("REMEMBERED"),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Box(
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .clip(CircleShape)
                    .border(
                        1.dp,
                        NovaColors.accentGradient,
                        CircleShape,
                    )
                    .clickable { onForget() }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    L10n.t("Forget"),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
fun BandLine() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(NovaColors.accentGradient),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Wifi,
                contentDescription = null,
                tint = NovaColors.Cyan,
                modifier = Modifier.size(30.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    L10n.t("2.4GHz or 5GHz — either way works"),
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    L10n.t(
                        "Phone and TV can be on different bands.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = NovaColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun SearchingTvCard(hasRemembered: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(NovaColors.InkCardSoft)
            .border(
                1.dp,
                NovaColors.Violet.copy(alpha = 0.55f),
                RoundedCornerShape(18.dp),
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(30.dp),
            strokeWidth = 3.dp,
            color = NovaColors.Cyan,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                L10n.t("Searching for TVs…"),
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                L10n.t(
                    if (hasRemembered) {
                        "Remembered TV stays above, even if " +
                            "search finds nothing."
                    } else {
                        "Make sure the TV is on."
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ManualTvCard(
    address: String,
    onAddressChange: (String) -> Unit,
    error: String,
    busy: Boolean,
    onCheck: () -> Unit,
    onCancel: () -> Unit,
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                L10n.t("Add TV by address"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                L10n.t("TV address"),
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextSecondary,
            )
            OutlinedTextField(
                value = address,
                onValueChange = onAddressChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = L10n.t("TV address")
                    },
                placeholder = {
                    Text(
                        L10n.t("Example: 192.168.1.50"),
                        color = NovaColors.TextTertiary,
                        maxLines = 1,
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                ),
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NovaColors.Cyan,
                    unfocusedBorderColor = NovaColors.Violet
                        .copy(alpha = 0.6f),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = NovaColors.Cyan,
                ),
            )
            Text(
                L10n.t(
                    "Find it on the TV: Settings > Network > IP address. Type it once — Streamora remembers it.",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextSecondary,
            )
            if (error.isNotBlank()) {
                Text(
                    L10n.t(error),
                    style = MaterialTheme.typography.bodySmall,
                    color = AmberWarn,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GradientPillButton(
                    text = "Check connection",
                    modifier = Modifier.weight(CHECK_BUTTON_WEIGHT),
                    enabled = !busy,
                    onClick = onCheck,
                )
                OutlinePillButton(
                    text = "Cancel",
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                    onClick = onCancel,
                )
            }
        }
    }
}

@Composable
private fun CheckStep(
    ok: Boolean,
    title: String,
    subtitle: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .border(
                    2.dp,
                    if (ok) GreenOk else AmberWarn,
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (ok) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = GreenOk,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                Text(
                    "!",
                    color = AmberWarn,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                L10n.t(title),
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                L10n.t(subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = NovaColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ConnectionCheckCard(result: RememberedTv.CheckResult) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    L10n.t("Connection check"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(NovaColors.accentGradient)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        L10n.t("PLAIN RESULT"),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            CheckStep(
                ok = result.found,
                title = if (result.found) {
                    "Found your TV"
                } else {
                    "Can't find your TV"
                },
                subtitle = if (result.found) {
                    "Address answered — TV is reachable."
                } else {
                    "That address did not answer."
                },
            )
            CheckStep(
                ok = result.commands,
                title = if (result.commands) {
                    "TV accepts commands"
                } else {
                    "TV can't accept commands"
                },
                subtitle = if (result.commands) {
                    "Play / pause / stop can reach the TV."
                } else {
                    "Commands can't reach the TV."
                },
            )
            CheckStep(
                ok = result.fetch,
                title = if (result.fetch) {
                    "TV can fetch video from phone"
                } else {
                    "TV can't fetch video from phone"
                },
                subtitle = if (result.fetch) {
                    "Video can come back from the phone."
                } else {
                    "Commands work, but video can't come back."
                },
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (result.allGood) {
                            GreenOk.copy(alpha = 0.14f)
                        } else {
                            AmberWarn.copy(alpha = 0.12f)
                        },
                    )
                    .border(
                        1.dp,
                        if (result.allGood) GreenOk else AmberWarn,
                        RoundedCornerShape(16.dp),
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Text(
                    L10n.t(result.guidance()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (result.allGood) {
                        GreenOk
                    } else {
                        Color(0xFFFDE68A)
                    },
                )
            }
        }
    }
}

@Composable
fun ForgetTvCard(
    device: Dlna.Device,
    onForget: () -> Unit,
    onKeep: () -> Unit,
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                L10n.t("Forget this TV?"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                device.name + " " + L10n.t(
                    "will be removed. Next time, Streamora " +
                        "searches for it again.",
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = NovaColors.TextSecondary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinePillButton(
                    text = "Forget TV",
                    modifier = Modifier.weight(1f),
                    textColor = NovaColors.Magenta,
                    onClick = onForget,
                )
                GradientPillButton(
                    text = "Keep TV",
                    modifier = Modifier.weight(1f),
                    onClick = onKeep,
                )
            }
        }
    }
}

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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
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
import androidx.compose.ui.platform.LocalContext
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
import com.neo.novastream.data.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- Detail

/**
 * Sensitive clipboard copy (audit D): pairing code is a
 * password-equivalent, so mark the clip sensitive on
 * Android 13+ (hides it from clipboard preview/history UI).
 */
internal fun copySensitiveText(
    context: android.content.Context,
    label: String,
    text: String,
) {
    val manager = context.getSystemService(
        android.content.Context.CLIPBOARD_SERVICE,
    ) as android.content.ClipboardManager
    val clip = android.content.ClipData.newPlainText(label, text)
    if (android.os.Build.VERSION.SDK_INT >= 33) {
        clip.description.extras = android.os.PersistableBundle().apply {
            putBoolean(
                android.content.ClipDescription.EXTRA_IS_SENSITIVE, true,
            )
        }
    }
    manager.setPrimaryClip(clip)
}

/**
 * FLAG_SECURE while sensitive Settings UI is visible
 * (passphrase dialogs, pairing code): blocks screenshots /
 * screen recording / recents thumbnail for that window only,
 * restoring the previous flag state on dispose.
 */
@Composable
internal fun SecureWindowEffect(enabled: Boolean) {
    val context = LocalContext.current
    androidx.compose.runtime.DisposableEffect(enabled) {
        val window = (context as? android.app.Activity)?.window
        val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
        val wasSet = window != null &&
            (window.attributes.flags and flag) != 0
        if (enabled) window?.addFlags(flag)
        onDispose {
            if (enabled && !wasSet) window?.clearFlags(flag)
        }
    }
}

/**
 * Streamora Sync group (v1.2.190, expandable like every other
 * Settings group since v1.2.193): collapsed summary header,
 * expanded Nebula controls with vertical accent-gradient line,
 * gradient toggle, pairing-code box with Copy pill, Last synced
 * / Devices / Debug export rows. Opt-in only; the pairing code
 * never leaves this phone except by Mohammed copying it himself.
 */
@Composable
internal fun SyncBridgeCard(
    vm: AppViewModel,
    expanded: Boolean = false,
    onToggle: () -> Unit = {},
    onDebugExport: () -> Unit,
) {
    // Collect here, not in SettingsScreen: Bridge status ticks must
    // recompose only this card, never the whole Settings list.
    val bridge by vm.bridgeUiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Pairing code visible while expanded: secure window.
    SecureWindowEffect(expanded)
    var showJoin by remember { mutableStateOf(false) }
    var showNewCode by remember { mutableStateOf(false) }
    val summary = when {
        bridge.syncing || bridge.status == "syncing" ->
            "Syncing… • Favorites, Continue, resume every device"
        bridge.status == "error" ->
            "Sync problem • Tap to check"
        bridge.enabled && bridge.lastSyncedAtMs > 0L ->
            "On • Synced ${bridgeLastSyncedText(bridge).substringBefore(" ·").lowercase()}"
        bridge.enabled -> "On • Favorites, Continue, resume every device"
        else -> "Off • Favorites, Continue, resume every device"
    }
    SettingsGroupCard(
        title = L10n.t("Streamora Sync"),
        subtitle = summary,
        icon = "sync",
        expanded = expanded,
        onToggle = onToggle,
    ) {
    // No IntrinsicSize.Min here (v1.2.192 crash fix): intrinsic
    // measurement reaches GradientButton(fitText=true), whose
    // BoxWithConstraints cannot answer intrinsic queries and
    // crashes composition on entering Settings. The accent line
    // is an overlay matched to the measured content instead.
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .padding(top = 2.dp, bottom = 2.dp)
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(50))
                .background(NovaColors.accentGradientVertical),
        )
        Column(Modifier.padding(start = 16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        L10n.t("Streamora Sync"),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = if (
                            LocalEffectiveFontScale.current >= 1.3f
                        ) {
                            2
                        } else {
                            1
                        },
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        L10n.t("Favorites, Continue, resume every device"),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 13.sp, lineHeight = 17.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
                BridgeToggle(
                    checked = bridge.enabled,
                    onCheckedChange = { vm.setBridgeEnabled(it) },
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                L10n.t(
                    "Encrypted on this phone before it leaves. " +
                        "Streamora Sync only ever stores scrambled data.",
                ),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp, lineHeight = 20.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (bridge.pairingCode.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            MaterialTheme.colorScheme
                                .surfaceContainerHighest.copy(alpha = 0.72f),
                        )
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(18.dp),
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            L10n.t("Pairing code"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                        Text(
                            bridge.pairingCode,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 20.sp, lineHeight = 24.sp,
                                letterSpacing = 1.sp,
                            ),
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    GradientButton(
                        text = "Copy",
                        fitText = true,
                        minHeight = 42.dp,
                        onClick = {
                            copySensitiveText(
                                context, L10n.t("Pairing code"),
                                bridge.pairingCode,
                            )
                            NovaToast.makeText(
                                context,
                                "Pairing code copied — keep it private",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            BridgeRow(
                label = "Last synced",
                value = bridgeLastSyncedText(bridge),
            )
            BridgeDivider()
            BridgeRow(
                label = "Devices",
                value = bridgeDevicesText(bridge),
            )
            BridgeDivider()
            BridgeRow(
                label = "Debug export",
                value = "Share a safe report",
                onClick = onDebugExport,
            )
            val statusText = when {
                bridge.syncing || bridge.status == "syncing" ->
                    "Syncing…"
                bridge.status == "waiting" ->
                    "Will sync after playback"
                bridge.status == "error" && bridge.error.isNotBlank() ->
                    bridge.error
                !bridge.enabled && bridge.pairingCode.isNotBlank() ->
                    "Sync is off — your data stays on this phone"
                else -> ""
            }
            if (statusText.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    L10n.t(statusText),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp, lineHeight = 17.sp,
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = if (bridge.status == "error") {
                        NovaColors.Magenta
                    } else {
                        NovaColors.Cyan
                    },
                )
            }
            Spacer(Modifier.height(14.dp))
            if (bridge.pairingCode.isBlank()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GradientButton(
                        text = "Create code",
                        fitText = true,
                        minHeight = 46.dp,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (vm.generateBridgeCode()) {
                                NovaToast.makeText(
                                    context,
                                    "Streamora Sync on — copy the code to " +
                                        "your other device",
                                    NovaToast.LENGTH_LONG,
                                ).show()
                            }
                        },
                    )
                    GlassButton(
                        text = L10n.t("Join with code"),
                        small = true,
                        compact = true,
                        modifier = Modifier.weight(1f),
                        onClick = { showJoin = true },
                    )
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassButton(
                        text = L10n.t("Sync now"),
                        icon = Icons.Filled.Refresh,
                        small = true,
                        compact = true,
                        enabled = bridge.enabled && !bridge.syncing,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.syncBridgeNow() },
                    )
                    GlassButton(
                        text = "Join code",
                        small = true,
                        compact = true,
                        modifier = Modifier.weight(1f),
                        onClick = { showJoin = true },
                    )
                    GlassButton(
                        text = L10n.t("New code"),
                        small = true,
                        compact = true,
                        modifier = Modifier.weight(1f),
                        onClick = { showNewCode = true },
                    )
                }
            }
        }
    }
    }

    if (showJoin) {
        var codeInput by remember { mutableStateOf("") }
        var joinError by remember { mutableStateOf("") }
        NovaDialog(
            onDismissRequest = { showJoin = false },
            icon = Icons.Filled.Sync,
            title = L10n.t("Join with code"),
            subtitle = L10n.t("Streamora Sync"),
            buttons = {
                GlassButton(
                    text = L10n.t("Cancel"),
                    onClick = { showJoin = false },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = "Join",
                    fitText = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (vm.joinBridge(codeInput)) {
                            showJoin = false
                            NovaToast.makeText(
                                context,
                                "Joining Streamora Sync…",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        } else {
                            joinError = "That code doesn't look " +
                                "complete — check it and try again."
                        }
                    },
                )
            },
        ) {
            NovaDialogText(
                L10n.t(
                    "Enter the pairing code from your other device. " +
                        "This phone joins that vault and pulls its " +
                        "favorites, Continue, resume, history, " +
                        "settings. Treat the code " +
                        "like a password — anyone with it can join.",
                ),
            )
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = codeInput,
                onValueChange = {
                    codeInput = it.uppercase().take(16)
                    joinError = ""
                },
                label = { Text(stringResource(R.string.pairing_code)) },
                placeholder = { Text(L10n.t("XXXX-XXXX-XXXX")) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                colors = novaFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            if (joinError.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    L10n.t(joinError),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = NovaColors.Magenta,
                )
            }
        }
    }

    if (showNewCode) {
        NovaDialog(
            onDismissRequest = { showNewCode = false },
            icon = Icons.Filled.Refresh,
            title = L10n.t("Create a new code?"),
            subtitle = L10n.t("Streamora Sync"),
            danger = true,
            buttons = {
                GlassButton(
                    text = "Keep mine",
                    onClick = { showNewCode = false },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = L10n.t("New code"),
                    fitText = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        showNewCode = false
                        if (vm.generateBridgeCode()) {
                            NovaToast.makeText(
                                context,
                                "New code created — other devices " +
                                    "need it to keep syncing",
                                NovaToast.LENGTH_LONG,
                            ).show()
                        }
                    },
                )
            },
        ) {
            NovaDialogText(
                L10n.t(
                    "This phone starts a fresh vault with a new " +
                        "pairing code. Your other devices keep the " +
                        "old code and stop syncing with this phone " +
                        "until you enter the new code on them. " +
                        "Nothing on this phone is deleted.",
                ),
            )
        }
    }
}

@Composable
internal fun BridgeToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val thumbOffset by animateFloatAsState(
        targetValue = if (checked) 24f else 0f,
        animationSpec = if (AnimationPrefs.bouncy) {
            spring(dampingRatio = 0.62f, stiffness = 420f)
        } else {
            tween(durationMillis = 220, easing = FastOutSlowInEasing)
        },
        label = "bridgeToggle",
    )
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        modifier = Modifier
            .size(width = 56.dp, height = NovaTokens.TouchTarget)
            .pressBounce(interaction, 0.94f)
            .novaFocusRing(RoundedCornerShape(50))
            .semantics(mergeDescendants = true) {
                contentDescription = L10n.t("Streamora Sync")
            }
            // toggleable: one TalkBack switch node with
            // on/off state (was clickable + role only).
            .toggleable(
                value = checked,
                interactionSource = interaction,
                indication = null,
                role = Role.Switch,
            ) { onCheckedChange(it) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 56.dp, height = 32.dp)
                .clip(RoundedCornerShape(50))
                .then(
                    if (checked) {
                        Modifier.background(NovaColors.accentGradient)
                    } else {
                        Modifier.background(
                            MaterialTheme.colorScheme
                                .surfaceContainerHighest,
                        ).border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(50),
                        )
                    },
                )
                .padding(3.dp),
        ) {
            Box(
                Modifier
                    .size(26.dp)
                    .graphicsLayer {
                        // Mirrored in RTL: thumb travels toward
                        // the end edge, like Material Switch.
                        translationX = thumbOffset.dp.toPx() *
                            if (rtl) -1f else 1f
                    }
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
    }
}

@Composable
internal fun BridgeRow(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val largeFont = rememberLargeFont()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = NovaTokens.TouchTarget)
            .then(
                if (onClick != null) {
                    Modifier
                        .pressBounce(interaction, 0.98f)
                        .novaFocusRing(RoundedCornerShape(18.dp))
                        .semantics(mergeDescendants = true) {
                            role = Role.Button
                        }
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = onClick,
                        )
                } else {
                    Modifier
                },
            )
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            L10n.t(label),
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 16.sp, lineHeight = 20.sp,
            ),
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
            maxLines = if (largeFont) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            L10n.t(value),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp, lineHeight = 18.sp,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun BridgeDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    )
}

internal fun bridgeLastSyncedText(
    bridge: BridgeUiState,
    nowMs: Long = System.currentTimeMillis(),
): String {
    if (bridge.syncing || bridge.status == "syncing") return "Syncing…"
    if (bridge.lastSyncedAtMs <= 0L) return "Never"
    val ageMs = nowMs - bridge.lastSyncedAtMs
    val whenText = when {
        ageMs < 90_000L -> "Just now"
        ageMs < 3_600_000L -> "${ageMs / 60_000L}m ago"
        ageMs < 86_400_000L -> "${ageMs / 3_600_000L}h ago"
        else -> java.text.SimpleDateFormat(
            "d MMM, HH:mm", L10n.locale(),
        ).format(java.util.Date(bridge.lastSyncedAtMs))
    }
    val device = bridge.deviceName
        .removePrefix("realme ").removePrefix("samsung ")
        .ifBlank { "This phone" }
    return "$whenText · $device"
}

internal fun bridgeDevicesText(bridge: BridgeUiState): String {
    val names = bridge.deviceNames.filter { it.isNotBlank() }
    if (names.isEmpty()) return "This phone"
    if (names.size == 1 && names.first() == bridge.deviceName) {
        return "This phone"
    }
    val shown = names.take(2).joinToString(" · ")
    return if (names.size > 2) "$shown +${names.size - 2}" else shown
}

internal val SETTINGS_KEYWORDS: Map<String, String> = mapOf(
    "appearance" to "Appearance Theme • accent • animations featured card style classic tilted title card style accent cards art colour cards classic cards calm panels follow your accent poster colours no glow بطاقات بلون التمييز لوحات هادئة تتبع لون التمييز بطاقات بألوان الملصق البطاقات الكلاسيكية old current design theme nebula silk aurora classic bouncy animations accent color deep ocean glow توهج المحيط العميق المحيط العميق dynamic color material you display refresh rate hz theme pack amoled pure black data saver metered mobile data font size grid columns start section dark light wallpaper download cast chromecast brightness language arabic english reduce motion contrast accessibility المظهر الثيم اللون اللغة العربية الانجليزية الحركة التباين",
    "playback" to "Playback Buffer • format • user agent live stream format hls mpeg ts buffer profile user agent custom auto picture in picture pip keep screen on background audio lock screen bluetooth notification cast chromecast brightness volume التشغيل التخزين المؤقت الصيغة البث",
    "sync" to "Streamora Sync Favorites, Continue, resume every device sync bridge pairing code copy generate join encrypted favorites continue resume history settings devices debug export safe report المزامنة المفضلة المتابعة الأجهزة",
    "catalog" to "Catalog refresh Auto-refresh • server health automatic refresh manual catalog updated refresh catalog now server health check ping account الكتالوج التحديث الخادم الصحة",
    "downloads" to "Downloads & storage Folder • Wi-Fi only • schedule • speed download folder storage wifi wi-fi only schedule hours night speed limit kbps mbps pause resume share export orphan cleanup free space total metered data saver التنزيلات التخزين الترجمة العربية الحد حذف المشاهدة الحزمة الحلقات",
    "extras" to "Player extras Subtitles • audio • Skip Intro auto play next episode skip intro playback stats overlay resume last live channel arabic subtitles samsung tv dlna caption subtitle size color background preferred audio language preferred subtitle language الترجمة الصوت تخطي المقدمة العربية",
    "security" to "Security & kids PIN • parental • kids mode app lock pin fingerprint face kids mode parental control adult categories hide unlock الأمان الأطفال القفل الرقم السري",
    "data" to "Data & backup Cache • history • export / import clear catalog cache watch history favorites continue watching export backup import restore passwords encrypted passphrase preview complete download downloads diagnostics report jank frames updater cast support log البيانات النسخ الاحتياطي التشخيصات تقرير التشخيصات التقطيع الإطارات المحدّث البث للتلفاز السجل الخصوصية",
    "about" to "About Version • check for updates update available check updates version streamora iptv player xtream m3u licenses ffmpeg open source lgpl"
).mapValues { it.value.lowercase() }

private val settingsWhitespace = Regex("\\s+")

internal fun settingsGroupVisible(query: String, keywords: String): Boolean {
    val q = query.trim().lowercase()
    if (q.isBlank()) return true
    // Keywords are pre-lowercased in SETTINGS_KEYWORDS;
    // lowercasing ~11 long strings per recomposition was
    // pure scroll/search churn (v1.2.217).
    return q.split(settingsWhitespace).all { it in keywords }
}

internal fun settingsAnyVisible(query: String, profileName: String): Boolean =
    (SETTINGS_KEYWORDS.values +
        "manage profiles profile server account connected " +
        profileName.lowercase())
        .any { settingsGroupVisible(query, it) }

@Composable
internal fun SettingsSearchField(value: String, onValueChange: (String) -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f))
            .border(1.dp, NovaColors.auroraRim, shape)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            Icons.Filled.Search,
            contentDescription = null,
            tint = NovaColors.Cyan,
            modifier = Modifier.size(25.dp),
        )
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    stringResource(R.string.settings_search_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 17.sp,
                ),
                cursorBrush = SolidColor(NovaColors.Magenta),
                keyboardOptions = KeyboardOptions(
                    imeAction = androidx.compose.ui.text.input.ImeAction.Search
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isEmpty()) {
            Text(
                L10n.t("try \"buffer\""),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.settings_search_clear))
            }
        }
    }
}

@Composable
internal fun SettingsGroupCard(
    title: String,
    subtitle: String,
    icon: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    val interaction = remember { MutableInteractionSource() }
    // Smooth expand/close (v1.2.71): ONE Animatable fraction read only
    // in the layout + draw phases, so animating never recomposes the
    // card or its (heavy) content per frame. The old AnimatedVisibility
    // + slow spring + fade recomposed/redrew everything each frame and
    // felt laggy even at 120 Hz. Height is clipped in layout, so the
    // content can never overlap neighbouring cards, and cards below
    // glide with the animated height. Frame pacing follows the panel
    // (120/90/60 Hz) because the spring is time-based, not frame-count.
    val fraction = remember { Animatable(if (expanded) 1f else 0f) }
    var contentComposed by remember { mutableStateOf(expanded) }
    var settled by remember { mutableStateOf(expanded) }
    LaunchedEffect(expanded) {
        settled = false
        if (expanded) contentComposed = true
        fraction.animateTo(
            targetValue = if (expanded) 1f else 0f,
            animationSpec = if (AnimationPrefs.bouncy) {
                // Firm spring: settles in ~300 ms with a hint of bounce
                // (clipped, so overshoot never spills over other cards).
                spring(dampingRatio = 0.72f, stiffness = 420f)
            } else {
                tween(durationMillis = 240, easing = FastOutSlowInEasing)
            },
        )
        if (!expanded) contentComposed = false
        settled = expanded
    }
    // Automirrored chevron points left in RTL, so it rotates
    // -90 (to down) there instead of +90.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val chevronRotation = animateFloatAsState(
        targetValue = if (expanded) {
            if (rtl) -90f else 90f
        } else {
            0f
        },
        animationSpec = if (AnimationPrefs.bouncy) {
            spring(dampingRatio = 0.55f, stiffness = 420f)
        } else {
            tween(durationMillis = 240, easing = FastOutSlowInEasing)
        },
        label = "settingsChevron",
    )
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val cardBrush = remember(surfaceHigh, surface) {
        Brush.verticalGradient(listOf(surfaceHigh, surface))
    }
    // Silk sheen: one soft diagonal band across the right of each
    // opaque category box. Neutral white (not theme-pack mood):
    // packs must not wash tint over cards/text/icons.
    val sheenBrush = remember {
        Brush.linearGradient(
            colorStops = arrayOf(
                0f to Color.Transparent,
                0.52f to Color.Transparent,
                0.76f to Color.White.copy(alpha = 0.07f),
                0.90f to Color.White.copy(alpha = 0.03f),
                1f to Color.Transparent,
            ),
            start = Offset.Zero,
            end = Offset.Infinite,
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardBrush)
            .drawBehind {
                // Anchor sheen to header height so it doesn't migrate
                // or pool at the bottom of an expanded card.
                drawRect(
                    brush = sheenBrush,
                    size = Size(size.width, minOf(size.height, 110.dp.toPx())),
                )
            }
            .border(1.dp, NovaColors.auroraRim, shape),
    ) {
        val largeFont = rememberLargeFont()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = NovaTokens.TouchTarget)
                .pressBounce(interaction, 0.98f)
                .novaFocusRing(shape)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = L10n.t(title) +
                        if (subtitle.isNotBlank()) {
                            ", " + L10n.t(subtitle)
                        } else {
                            ""
                        }
                    stateDescription = L10n.t(
                        if (expanded) "Expanded" else "Collapsed",
                    )
                }
                .clickable(interactionSource = interaction, indication = null, onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsGroupIcon(icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    L10n.t(title),
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 23.sp),
                    fontWeight = FontWeight.Bold,
                    maxLines = if (largeFont) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    L10n.t(subtitle),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (largeFont) 3 else 2,
                    softWrap = true,
                )
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier
                        .size(22.dp)
                        // Draw-phase read: rotation never recomposes.
                        .graphicsLayer { rotationZ = chevronRotation.value },
                )
            }
        }
        if (contentComposed) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        // 120Hz: no screen-height layer at rest.
                        if (settled) Modifier else Modifier.graphicsLayer {
                            val f = fraction.value.coerceIn(0f, 1f)
                            translationY = (1f - f) * -42f
                            scaleX = 0.97f + f * 0.03f
                            scaleY = 0.97f + f * 0.03f
                            transformOrigin =
                                androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                        }
                    )
                    .padding(horizontal = 16.dp)
                    // Animated clipped height, layout-phase only: measure
                    // the content at full height once, report
                    // fraction * height, clip the rest. No per-frame
                    // recomposition, no overlap, cheap at any refresh rate.
                    // Hard clip to the animated height (no fade layer:
                    // alpha forced a full redraw of heavy content).
                    .drawWithContent {
                        clipRect(0f, 0f, size.width, size.height) { this@drawWithContent.drawContent() }
                    }
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(
                            constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
                        )
                        val animatedHeight =
                            (placeable.height * fraction.value.coerceIn(0f, 1f)).toInt()
                        layout(placeable.width, animatedHeight) {
                            placeable.placeRelative(0, 0)
                        }
                    },
            ) {
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(NovaColors.accentGradient)
                )
                Spacer(Modifier.height(14.dp))
                content()
                // Bottom inset (screenshot: Start-section chips
                // clipped against the card's bottom corner).
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
internal fun SettingsGroupIcon(kind: String) {
    val fg = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.78f))
            .border(1.dp, NovaColors.auroraRim, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(when (kind) { "appearance" -> 42.dp; "profile" -> 34.dp; else -> 27.dp })) {
            val w = size.width
            val h = size.height
            val stroke = Stroke(width = w * 0.075f, cap = StrokeCap.Round)
            when (kind) {
                "profile" -> {
                    // Option D (approved preview): simple thin white
                    // outline person, nothing else — quieter than the
                    // other Settings icons, clean at row size.
                    val thin = Stroke(width = w * 0.055f, cap = StrokeCap.Round)
                    drawCircle(fg, w * 0.145f, Offset(w * 0.5f, h * 0.335f), style = thin)
                    drawArc(
                        fg, 180f, 180f, false,
                        topLeft = Offset(w * 0.20f, h * 0.50f),
                        size = Size(w * 0.60f, h * 0.52f), style = thin,
                    )
                }
                "appearance" -> {
                    // Option C sun & moon yin (geometry refit v1.2.72):
                    // larger yin centre and larger, lobe-centred white
                    // sun/moon so both shapes read cleanly at the real
                    // 46dp Settings row size. The moon is a thick proper
                    // crescent (offset cut), not a thin sliver.
                    val cols = listOf(
                        Color(0xFFEC4899), Color(0xFF2DD4BF), Color(0xFF22D3EE),
                        Color(0xFF3B82F6), Color(0xFF8B5CF6), Color(0xFFD946EF),
                    )
                    cols.forEachIndexed { i, c ->
                        drawArc(
                            c, -90f + i * 60f + 3f, 54f, false,
                            topLeft = Offset(w * 0.075f, h * 0.075f),
                            size = Size(w * 0.85f, h * 0.85f),
                            style = Stroke(width = w * 0.11f, cap = StrokeCap.Butt),
                        )
                    }
                    // Yin centre: violet disc, cyan left lobe.
                    drawCircle(Color(0xFF9333EA), w * 0.35f, center)
                    drawArc(
                        Color(0xFF06B6D4), 90f, 180f, true,
                        topLeft = Offset(w * 0.15f, h * 0.15f),
                        size = Size(w * 0.70f, h * 0.70f),
                    )
                    drawCircle(Color(0xFF06B6D4), w * 0.175f, Offset(w * 0.5f, h * 0.325f))
                    drawCircle(Color(0xFF9333EA), w * 0.175f, Offset(w * 0.5f, h * 0.675f))
                    // White sun centred in the cyan lobe, even rays
                    // rotated 22.5° so no ray fights the yin boundary.
                    val sun = Offset(w * 0.365f, h * 0.365f)
                    for (i in 0 until 8) {
                        val a = Math.toRadians((i * 45 + 22.5))
                        val dx = kotlin.math.cos(a).toFloat()
                        val dy = kotlin.math.sin(a).toFloat()
                        drawLine(
                            Color(0xFFFFFBEB),
                            Offset(sun.x + dx * w * 0.095f, sun.y + dy * h * 0.095f),
                            Offset(sun.x + dx * w * 0.132f, sun.y + dy * h * 0.132f),
                            w * 0.032f, StrokeCap.Round,
                        )
                    }
                    drawCircle(Color(0xFFFFFBEB), w * 0.070f, sun)
                    // Thick ivory crescent centred in the violet lobe:
                    // full disc minus a smaller offset disc gives clean
                    // horns and a bold belly at row size.
                    val moon = Offset(w * 0.635f, h * 0.635f)
                    drawCircle(Color(0xFFFFFBEB), w * 0.105f, moon)
                    drawCircle(
                        Color(0xFF9333EA), w * 0.086f,
                        Offset(moon.x + w * 0.040f, moon.y - h * 0.040f),
                    )
                }
                "playback" -> {
                    drawRoundRect(
                        fg, Offset(w * 0.08f, h * 0.18f), Size(w * 0.84f, h * 0.64f),
                        androidx.compose.ui.geometry.CornerRadius(w * 0.12f), style = stroke,
                    )
                    val tri = Path().apply {
                        moveTo(w * 0.42f, h * 0.34f)
                        lineTo(w * 0.42f, h * 0.66f)
                        lineTo(w * 0.68f, h * 0.5f)
                        close()
                    }
                    drawPath(tri, NovaColors.Magenta)
                }
                "catalog" -> {
                    // Poster stack kept clear of the bottom-right badge
                    // (v1.2.71): stack sits top-left, badge bottom-right,
                    // neither overlaps the other nor the circle edge.
                    drawRoundRect(
                        NovaColors.Cyan, Offset(w * 0.26f, h * 0.04f),
                        Size(w * 0.46f, h * 0.60f),
                        androidx.compose.ui.geometry.CornerRadius(w * 0.09f), style = stroke,
                    )
                    drawRoundRect(
                        fg, Offset(w * 0.06f, h * 0.14f), Size(w * 0.48f, h * 0.64f),
                        androidx.compose.ui.geometry.CornerRadius(w * 0.09f), style = stroke,
                    )
                    val tri = Path().apply {
                        moveTo(w * 0.24f, h * 0.32f)
                        lineTo(w * 0.24f, h * 0.60f)
                        lineTo(w * 0.44f, h * 0.46f)
                        close()
                    }
                    drawPath(tri, NovaColors.Magenta)
                }
                "sync" -> {
                    // Option B Devices (approved preview): thin white
                    // TV with pink play, slightly darker cyan phone
                    // overlapping at the lower right — same
                    // stroke/circle as the other Settings group icons.
                    drawRoundRect(
                        fg, Offset(w * 0.04f, h * 0.16f), Size(w * 0.72f, h * 0.56f),
                        androidx.compose.ui.geometry.CornerRadius(w * 0.10f), style = stroke,
                    )
                    val tri = Path().apply {
                        moveTo(w * 0.34f, h * 0.32f)
                        lineTo(w * 0.34f, h * 0.56f)
                        lineTo(w * 0.54f, h * 0.44f)
                        close()
                    }
                    drawPath(tri, NovaColors.Magenta)
                    drawLine(fg, Offset(w * 0.28f, h * 0.84f), Offset(w * 0.52f, h * 0.84f), w * 0.075f, StrokeCap.Round)
                    drawRoundRect(
                        Color(0xFF0FB6D9), Offset(w * 0.62f, h * 0.42f), Size(w * 0.32f, h * 0.52f),
                        androidx.compose.ui.geometry.CornerRadius(w * 0.08f), style = stroke,
                    )
                    drawLine(Color(0xFF0FB6D9), Offset(w * 0.74f, h * 0.86f), Offset(w * 0.82f, h * 0.86f), w * 0.06f, StrokeCap.Round)
                }
                "extras" -> {
                    listOf(0.28f, 0.5f, 0.72f).forEachIndexed { i, y ->
                        drawLine(muted, Offset(w * 0.12f, h * y), Offset(w * 0.88f, h * y), w * 0.07f, StrokeCap.Round)
                        val x = listOf(0.36f, 0.66f, 0.48f)[i]
                        drawCircle(NovaColors.accentColors[i % NovaColors.accentColors.size], w * 0.09f, Offset(w * x, h * y))
                        drawCircle(fg, w * 0.09f, Offset(w * x, h * y), style = stroke)
                    }
                }
                "security" -> {
                    val shield = Path().apply {
                        moveTo(w * 0.5f, h * 0.08f)
                        lineTo(w * 0.82f, h * 0.20f)
                        lineTo(w * 0.82f, h * 0.48f)
                        cubicTo(w * 0.82f, h * 0.72f, w * 0.68f, h * 0.86f, w * 0.5f, h * 0.94f)
                        cubicTo(w * 0.32f, h * 0.86f, w * 0.18f, h * 0.72f, w * 0.18f, h * 0.48f)
                        lineTo(w * 0.18f, h * 0.20f)
                        close()
                    }
                    drawPath(shield, fg, style = stroke)
                    drawLine(NovaColors.Cyan, Offset(w * 0.36f, h * 0.5f), Offset(w * 0.47f, h * 0.62f), w * 0.08f, StrokeCap.Round)
                    drawLine(NovaColors.Cyan, Offset(w * 0.47f, h * 0.62f), Offset(w * 0.66f, h * 0.38f), w * 0.08f, StrokeCap.Round)
                }
                "downloads" -> {
                    // Down arrow into a tray.
                    drawLine(fg, Offset(w * 0.5f, h * 0.14f), Offset(w * 0.5f, h * 0.58f), w * 0.09f, StrokeCap.Round)
                    drawLine(NovaColors.Cyan, Offset(w * 0.32f, h * 0.42f), Offset(w * 0.5f, h * 0.62f), w * 0.09f, StrokeCap.Round)
                    drawLine(NovaColors.Cyan, Offset(w * 0.68f, h * 0.42f), Offset(w * 0.5f, h * 0.62f), w * 0.09f, StrokeCap.Round)
                    drawLine(fg, Offset(w * 0.18f, h * 0.74f), Offset(w * 0.18f, h * 0.86f), w * 0.075f, StrokeCap.Round)
                    drawLine(fg, Offset(w * 0.18f, h * 0.86f), Offset(w * 0.82f, h * 0.86f), w * 0.075f, StrokeCap.Round)
                    drawLine(fg, Offset(w * 0.82f, h * 0.74f), Offset(w * 0.82f, h * 0.86f), w * 0.075f, StrokeCap.Round)
                }
                "data" -> {
                    drawOval(fg, Offset(w * 0.16f, h * 0.12f), Size(w * 0.68f, h * 0.28f), style = stroke)
                    drawLine(fg, Offset(w * 0.16f, h * 0.26f), Offset(w * 0.16f, h * 0.74f), w * 0.075f, StrokeCap.Round)
                    drawLine(fg, Offset(w * 0.84f, h * 0.26f), Offset(w * 0.84f, h * 0.74f), w * 0.075f, StrokeCap.Round)
                    drawArc(NovaColors.Cyan, 0f, 180f, false, Offset(w * 0.16f, h * 0.36f), Size(w * 0.68f, h * 0.28f), style = stroke)
                    drawArc(fg, 0f, 180f, false, Offset(w * 0.16f, h * 0.60f), Size(w * 0.68f, h * 0.28f), style = stroke)
                }
                else -> {
                    drawCircle(fg, w * 0.40f, center, style = stroke)
                    drawCircle(NovaColors.Cyan, w * 0.055f, Offset(w * 0.5f, h * 0.32f))
                    drawLine(fg, Offset(w * 0.5f, h * 0.46f), Offset(w * 0.5f, h * 0.70f), w * 0.085f, StrokeCap.Round)
                }
            }
        }
        if (kind == "catalog") {
            // Material Refresh glyph: correct arrow geometry at small size,
            // larger and clearer than the hand-drawn arc it replaces.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    // Fully inside the 46dp circle (centre ~12dp from
                    // card centre + 8.5dp radius < 23dp): the old 19dp
                    // badge at 4dp padding touched/clipped at the edge.
                    .padding(end = 6.dp, bottom = 6.dp)
                    .size(17.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .border(1.dp, NovaColors.Violet, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = null,
                    tint = NovaColors.Cyan,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

@Composable
internal fun SettingsRow(title: String, subtitle: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = NovaTokens.TouchTarget)
            .padding(vertical = 4.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .pressBounce(interaction, 0.98f)
            .novaFocusRing(shape)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(L10n.t(title), style = MaterialTheme.typography.titleMedium)
            if (subtitle.isNotBlank()) {
                Text(
                    L10n.t(subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
internal fun SettingsSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = NovaTokens.TouchTarget)
            .novaFocusRing(RoundedCornerShape(18.dp))
            .semantics(mergeDescendants = true) {
                contentDescription = L10n.t(title) +
                    if (subtitle.isNotBlank()) {
                        ", " + L10n.t(subtitle)
                    } else {
                        ""
                    }
            }
            // Single TalkBack node (audit D): the whole row is
            // the switch; the Material Switch below is visual
            // only (onCheckedChange = null), so TalkBack no
            // longer stops on row + switch separately.
            .toggleable(
                value = checked,
                interactionSource = interaction,
                indication = null,
                role = Role.Switch,
            ) { onChecked(it) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(L10n.t(title), style = MaterialTheme.typography.bodyLarge)
            if (subtitle.isNotBlank()) {
                Text(
                    L10n.t(subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            thumbContent = if (checked) {
                {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = NovaColors.Magenta,
                        modifier = Modifier.size(14.dp),
                    )
                }
            } else null,
            colors = SwitchDefaults.colors(
                checkedTrackColor = NovaColors.Magenta,
                checkedThumbColor = Color.White,
                checkedBorderColor = NovaColors.Cyan,
            ),
        )
    }
}


/**
 * Settings update row as a leaf collector for the split
 * UpdateState (structural phase 3): checking/progress ticks
 * recompose only this row, not the whole Settings list.
 */
@Composable
fun UpdateSettingsRow(vm: AppViewModel) {
    // Update is About's primary action (v1.2.161): full-width
    // gradient button, status as one quiet line under it.
    val update by vm.updateState.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GradientButton(
            text = when {
                update.updateChecking -> "Checking for updates…"
                update.updateAvailable ->
                    "Update available: v" +
                        update.availableUpdates.first().versionName
                else -> "Check for updates"
            },
            onClick = { vm.openUpdateDialog() },
            modifier = Modifier.fillMaxWidth(),
        )
        val status = when {
            update.updateChecking -> ""
            update.updateStatus.isNotBlank() -> update.updateStatus
            else -> "Checks automatically • patch notes included"
        }
        if (status.isNotBlank()) {
            Text(
                L10n.t(status),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Small aurora-tick section header inside Player extras. */
@Composable
internal fun ExtrasSectionHeader(title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(width = 4.dp, height = 18.dp)
                .clip(RoundedCornerShape(50))
                // Same vertical gradient as the Facts tick.
                .background(NovaColors.accentGradientVertical),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            L10n.t(title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * Horizontally scrolling chip row whose trailing edge fades
 * out (v1.2.161), so it reads as "more this way" instead of
 * chips being sliced by the card edge. The fade is a DstIn
 * mask in the draw phase -- no background-colour guessing,
 * works over any surface.
 */
@Composable
internal fun FadeEdgeChipRow(
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = 0.99f }
            .drawWithContent {
                drawContent()
                val fadeWidth = 36.dp.toPx()
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Black, Color.Transparent),
                        startX = size.width - fadeWidth,
                        endX = size.width,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            .horizontalScroll(rememberScrollState())
            .padding(end = 36.dp),
        content = content,
    )
}

/** Label-left picker row for Playback (format / buffer). */
@Composable
internal fun PlaybackPickerRow(
    label: String,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            L10n.t(label),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        content()
    }
}

/**
 * Appearance live preview (v1.2.161): a mini mock card in the
 * current accent/design so choices below preview instantly --
 * poster tile, title lines, gradient button, version pill.
 */
@Composable
internal fun AppearanceLivePreview(
    settings: com.neo.novastream.data.AppSettings,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(
                1.dp,
                NovaColors.Violet.copy(alpha = 0.30f),
                RoundedCornerShape(20.dp),
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(width = 54.dp, height = 76.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(NovaColors.accentGradientDiagonal),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(28.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                L10n.t(settings.designTheme),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .height(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.48f)
                    .height(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(NovaColors.accentGradient)
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    L10n.t("Play"),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        }
    }
}

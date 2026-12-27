package com.neo.novastream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.neo.novastream.data.ViewerAvatars
import com.neo.novastream.data.ViewerMaturity
import com.neo.novastream.data.ViewerProfile
import com.neo.novastream.data.ViewerProfiles

/**
 * Viewer-profile switcher + editor, in the same Nebula glass
 * language as every other dialog (no plain UI). Switching is
 * instant and local: the catalog/server login never reload,
 * only the viewer's lists, taste, maturity and settings
 * subset swap in. Animation v2 is untouched — the only
 * motion here is the existing dialog entrance and press
 * bounce every button already has.
 */

private fun avatarGradient(avatar: String): Brush = when (avatar) {
    "bolt" -> Brush.linearGradient(
        listOf(Color(0xFFF59E0B), Color(0xFFEC4899)),
    )
    "heart" -> Brush.linearGradient(
        listOf(Color(0xFFF43F5E), Color(0xFF8B5CF6)),
    )
    "movie" -> Brush.linearGradient(
        listOf(Color(0xFF6366F1), Color(0xFF06B6D4)),
    )
    "tv" -> Brush.linearGradient(
        listOf(Color(0xFF0EA5E9), Color(0xFF22C55E)),
    )
    "music" -> Brush.linearGradient(
        listOf(Color(0xFFA855F7), Color(0xFFEC4899)),
    )
    "sport" -> Brush.linearGradient(
        listOf(Color(0xFF22C55E), Color(0xFF84CC16)),
    )
    "moon" -> Brush.linearGradient(
        listOf(Color(0xFF312E81), Color(0xFF7C3AED)),
    )
    "kids" -> Brush.linearGradient(
        listOf(Color(0xFFFBBF24), Color(0xFFFB7185)),
    )
    "play" -> Brush.linearGradient(
        listOf(Color(0xFF06B6D4), Color(0xFF3B82F6)),
    )
    else -> Brush.linearGradient(
        listOf(Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF22D3EE)),
    )
}

private fun avatarIcon(avatar: String): ImageVector = when (avatar) {
    "bolt" -> Icons.Filled.Bolt
    "heart" -> Icons.Filled.Favorite
    "movie" -> Icons.Filled.Movie
    "tv" -> Icons.Filled.Tv
    "music" -> Icons.Filled.Headphones
    "sport" -> Icons.Filled.SportsSoccer
    "moon" -> Icons.Filled.Bedtime
    "kids" -> Icons.Filled.ChildCare
    "play" -> Icons.Filled.PlayArrow
    else -> Icons.Filled.Person
}

fun maturityLabel(maturity: ViewerMaturity): String = when (maturity) {
    ViewerMaturity.KIDS -> "Kids"
    ViewerMaturity.TEEN -> "Teen"
    ViewerMaturity.ADULT -> "Adult"
}

/** Gradient avatar disc with the viewer's symbol. */
@Composable
fun ViewerAvatar(
    viewer: ViewerProfile?,
    size: Dp = 44.dp,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .then(
                if (selected) {
                    Modifier.border(2.5.dp, NovaColors.accentGradient, CircleShape)
                        .padding(3.dp)
                } else {
                    Modifier
                },
            )
            .clip(CircleShape)
            .background(avatarGradient(viewer?.avatar ?: ViewerAvatars.DEFAULT)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            avatarIcon(viewer?.avatar ?: ViewerAvatars.DEFAULT),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size * 0.52f),
        )
    }
}

/**
 * "Who's watching?" switcher for the active server profile.
 * [onServerProfiles] jumps to the existing server-account
 * manager — viewers live under a server, never replace it.
 */
@Composable
fun ViewerSwitcherDialog(
    vm: AppViewModel,
    slice: SettingsSlice,
    onDismiss: () -> Unit,
    onServerProfiles: () -> Unit,
) {
    var manage by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ViewerProfile?>(null) }
    var creating by remember { mutableStateOf(false) }
    var pendingPinAction by remember {
        mutableStateOf<(() -> Unit)?>(null)
    }
    val parentalLocked = slice.settings.parentalEnabled &&
        !slice.adultUnlocked
    // With a parental PIN set, leaving a restricted viewer for
    // an adult one — and creating/editing/deleting viewers at
    // all — needs the PIN, so a child cannot simply switch or
    // raise their own maturity. Without a PIN, switching is
    // free (same as Netflix profiles without a PIN).
    fun guarded(needsPin: Boolean, action: () -> Unit) {
        if (parentalLocked && needsPin) {
            pendingPinAction = action
        } else {
            action()
        }
    }

    if (creating || editing != null) {
        ViewerEditorDialog(
            vm = vm,
            slice = slice,
            existing = editing,
            onDismiss = {
                creating = false
                editing = null
            },
            onSaved = {
                creating = false
                editing = null
                if (!manage) onDismiss()
            },
        )
        return
    }

    NovaDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Filled.Groups,
        title = L10n.t("Profiles"),
        subtitle = "Who's watching? • " +
            (slice.activeProfile?.name ?: "this server"),
        buttons = {
            GlassButton(
                text = L10n.t("Switch server"),
                onClick = onServerProfiles,
                modifier = Modifier.weight(1f),
                compact = true,
            )
            GradientButton(
                text = L10n.t("Done"),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                compact = true,
            )
        },
    ) {
        Column {
            Text(
                "Each viewer keeps their own My List, history, " +
                    "continue watching, taste and settings on " +
                    "this server.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp),
            ) {
                items(
                    slice.viewerProfiles,
                    key = { it.id },
                    contentType = { "viewer" },
                ) { viewer ->
                    val isActive = viewer.id == slice.activeViewerId
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .clickable {
                                if (manage) {
                                    guarded(needsPin = true) {
                                        editing = viewer
                                    }
                                } else {
                                    val leavingRestricted =
                                        slice.activeViewer?.maturity !=
                                            ViewerMaturity.ADULT &&
                                            viewer.maturity ==
                                            ViewerMaturity.ADULT
                                    guarded(leavingRestricted) {
                                        vm.switchViewer(viewer.id)
                                        onDismiss()
                                    }
                                }
                            }
                            .padding(vertical = 8.dp, horizontal = 4.dp)
                            .semantics {
                                role = Role.Button
                                selected = isActive
                                contentDescription =
                                    viewer.name + ", " +
                                    maturityLabel(viewer.maturity) +
                                    if (isActive) {
                                        ", " + L10n.t("current viewer")
                                    } else ""
                            },
                    ) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            ViewerAvatar(
                                viewer = viewer,
                                size = 68.dp,
                                selected = isActive,
                            )
                            if (manage) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(NovaColors.InkHighest)
                                        .border(
                                            1.dp,
                                            NovaColors.Magenta.copy(
                                                alpha = 0.7f,
                                            ),
                                            CircleShape,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.Edit,
                                        contentDescription = L10n.t("Edit"),
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                            } else if (isActive) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(NovaColors.accentGradient),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = L10n.t("Current"),
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(7.dp))
                        Text(
                            viewer.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isActive) {
                                FontWeight.ExtraBold
                            } else {
                                FontWeight.SemiBold
                            },
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            buildString {
                                append(maturityLabel(viewer.maturity))
                                if (viewer.isDefault) append(" • Main")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (viewer.isKids) {
                                NovaColors.Gold
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
                if (ViewerProfiles.canCreate(
                        slice.viewerProfiles, slice.activeProfileId,
                    )
                ) {
                    item(contentType = { "addViewer" }) {
                        Column(
                            horizontalAlignment =
                                Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .clickable {
                                    guarded(needsPin = true) {
                                        creating = true
                                    }
                                }
                                .padding(
                                    vertical = 8.dp, horizontal = 4.dp,
                                )
                                .semantics {
                                    role = Role.Button
                                    contentDescription = L10n.t("Add viewer")
                                },
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(68.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Color.White.copy(alpha = 0.05f),
                                    )
                                    .border(
                                        1.5.dp,
                                        NovaColors.Magenta.copy(
                                            alpha = 0.55f,
                                        ),
                                        CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Filled.Add,
                                    contentDescription = null,
                                    tint = NovaColors.Magenta,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Spacer(Modifier.height(7.dp))
                            Text(
                                L10n.t("Add viewer"),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                NovaChip(
                    label = if (manage) "Done managing" else "Manage viewers",
                    selected = manage,
                    onClick = { manage = !manage },
                )
            }
            if (parentalLocked) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Parental PIN is on: switching to an adult " +
                        "viewer or managing viewers asks for it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    pendingPinAction?.let { action ->
        PinDialog(
            title = L10n.t("Enter parental PIN"),
            onDismiss = { pendingPinAction = null },
            onSubmit = { pin ->
                val ok = vm.tryUnlockAdult(pin)
                if (ok) {
                    pendingPinAction = null
                    action()
                }
                ok
            },
            lockMessage = { vm.parentalPinLockMessage() },
        )
    }
}

/** Create/edit one viewer: name, avatar, maturity (incl. Kids). */
@Composable
private fun ViewerEditorDialog(
    vm: AppViewModel,
    slice: SettingsSlice,
    existing: ViewerProfile?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    var name by remember(existing?.id) {
        mutableStateOf(existing?.name ?: "")
    }
    var avatar by remember(existing?.id) {
        mutableStateOf(
            existing?.avatar
                ?: ViewerAvatars.suggest(slice.viewerProfiles),
        )
    }
    var maturity by remember(existing?.id) {
        mutableStateOf(existing?.maturity ?: ViewerMaturity.ADULT)
    }
    var error by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    val nameValid = ViewerProfiles.sanitizeName(name).isNotBlank() &&
        !ViewerProfiles.nameTaken(
            slice.viewerProfiles, slice.activeProfileId, name,
            exceptId = existing?.id,
        )

    if (confirmDelete && existing != null) {
        NovaDialog(
            onDismissRequest = { confirmDelete = false },
            icon = Icons.Filled.Delete,
            title = "Delete ${existing.name}?",
            subtitle = "Viewer profile",
            danger = true,
            buttons = {
                GlassButton(
                    text = L10n.t("Cancel"),
                    onClick = { confirmDelete = false },
                    modifier = Modifier.weight(1f),
                    compact = true,
                )
                DangerButton(
                    text = L10n.t("Delete"),
                    icon = Icons.Filled.Delete,
                    onClick = {
                        vm.deleteViewer(existing.id)
                        confirmDelete = false
                        onSaved()
                    },
                    modifier = Modifier.weight(1.15f),
                )
            },
        ) {
            NovaDialogText(
                "Their My List, history, continue watching, " +
                    "groups and taste on this server are deleted. " +
                    "Other viewers and downloads are not touched.",
            )
        }
        return
    }

    NovaDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Filled.Person,
        title = if (existing == null) "Add viewer" else "Edit viewer",
        subtitle = slice.activeProfile?.name ?: "Viewer profile",
        buttons = {
            GlassButton(
                text = L10n.t("Cancel"),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                compact = true,
            )
            GradientButton(
                text = if (existing == null) "Add & switch" else "Save",
                enabled = nameValid,
                onClick = {
                    val ok = if (existing == null) {
                        vm.createViewer(name, avatar, maturity)
                    } else {
                        vm.updateViewer(
                            existing.id, name, avatar, maturity,
                        )
                    }
                    if (ok) {
                        onSaved()
                    } else {
                        error = "That name is already used on " +
                            "this server, or the viewer limit " +
                            "was reached."
                    }
                },
                modifier = Modifier.weight(1.15f),
                compact = true,
            )
        },
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ViewerAvatar(
                    viewer = (existing ?: ViewerProfile(
                        id = "",
                        serverProfileId = slice.activeProfileId,
                        name = name,
                    )).copy(avatar = avatar, maturity = maturity),
                    size = 56.dp,
                    selected = true,
                )
                Spacer(Modifier.width(14.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it.take(ViewerProfiles.MAX_NAME_LENGTH)
                        error = ""
                    },
                    label = { Text(L10n.t("Name")) },
                    singleLine = true,
                    colors = novaFieldColors(),
                    modifier = Modifier.weight(1f),
                )
            }
            if (error.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = NovaColors.HeartPink,
                )
            } else if (name.isNotBlank() && !nameValid) {
                Spacer(Modifier.height(8.dp))
                Text(L10n.t("That name is already used on this server."),
                    style = MaterialTheme.typography.bodySmall,
                    color = NovaColors.HeartPink,
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                L10n.t("Avatar"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(2.dp),
            ) {
                items(ViewerAvatars.IDS, key = { it }) { id ->
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { avatar = id }
                            .semantics {
                                role = Role.RadioButton
                                selected = avatar == id
                                contentDescription = L10n.t("Avatar $id")
                            },
                    ) {
                        ViewerAvatar(
                            viewer = ViewerProfile(
                                id = "",
                                serverProfileId = "",
                                name = "",
                                avatar = id,
                            ),
                            size = 48.dp,
                            selected = avatar == id,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                L10n.t("Maturity"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ViewerMaturity.entries.forEach { level ->
                    NovaChip(
                        label = maturityLabel(level),
                        selected = maturity == level,
                        modifier = Modifier.weight(1f),
                        fillWidth = true,
                        onClick = { maturity = level },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                when (maturity) {
                    ViewerMaturity.KIDS ->
                        "Kids: adult titles and horror, thriller, " +
                            "crime and war genres are hidden " +
                            "everywhere for this viewer. Servers " +
                            "carry no age ratings, so this uses " +
                            "genre, category and title signals."
                    ViewerMaturity.TEEN ->
                        "Teen: adult titles and categories are " +
                            "hidden everywhere for this viewer."
                    ViewerMaturity.ADULT ->
                        "Adult: no maturity hiding (parental " +
                            "control still applies if you set it)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (existing != null && !existing.isDefault) {
                Spacer(Modifier.height(16.dp))
                DangerButton(
                    text = L10n.t("Delete viewer"),
                    icon = Icons.Filled.Delete,
                    onClick = { confirmDelete = true },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (existing?.isDefault == true) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "Main viewer: it owns everything saved before " +
                        "viewer profiles existed, so it can be " +
                        "renamed but not deleted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

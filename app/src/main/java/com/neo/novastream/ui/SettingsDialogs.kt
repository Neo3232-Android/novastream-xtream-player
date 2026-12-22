package com.neo.novastream.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material.icons.filled.Description
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.neo.novastream.ui.R
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch

@Composable
internal fun SettingsDialogs(vm: AppViewModel, slice: SettingsSlice, onProfiles: () -> Unit, refs: SettingsRefs) {
    // Passphrase entry: secure window (no screenshots/recents).
    SecureWindowEffect(
        refs.showExportPassphrase || refs.pendingImportText != null,
    )
    if (refs.showLicenses) {
        val clipboard = LocalClipboardManager.current
        val ffmpegSourceUrl =
            "https://repo1.maven.org/maven2/io/put/" +
                "media3-ffmpeg-decoder/1.11.1+2/" +
                "media3-ffmpeg-decoder-1.11.1+2-" +
                "ffmpeg-source.tar.xz"
        NovaDialog(
            onDismissRequest = { refs.showLicenses = false },
            icon = Icons.Filled.Description,
            title = L10n.t("Open-source licenses"),
            subtitle = L10n.t("FFmpeg • LGPL-2.1-or-later"),
            buttons = {
                GlassButton(
                    text = "Copy source link",
                    onClick = {
                        clipboard.setText(AnnotatedString(ffmpegSourceUrl))
                        NovaToast.makeText(
                            refs.context, "FFmpeg source link copied",
                            NovaToast.LENGTH_SHORT,
                        ).show()
                    },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = L10n.t("Done"),
                    fitText = true,
                    modifier = Modifier.weight(1f),
                    onClick = { refs.showLicenses = false },
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    refs.licensesText.ifBlank { L10n.t("Loading notices…") },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    // ---- Batch D backup dialogs ----
    if (refs.showExportPassphrase) {
        var passphrase by remember { mutableStateOf("") }
        var confirmPassphrase by remember { mutableStateOf("") }
        NovaDialog(
            onDismissRequest = { refs.showExportPassphrase = false },
            icon = Icons.Filled.Folder,
            title = L10n.t("Encrypted backup"),
            subtitle = L10n.t("Data & backup"),
            buttons = {
                GlassButton(
                    text = L10n.t("Cancel"),
                    onClick = { refs.showExportPassphrase = false },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = L10n.t("Export"),
                    fitText = true,
                    enabled = passphrase.length >= 8 &&
                        passphrase == confirmPassphrase,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        refs.pendingExportPassphrase = passphrase
                        refs.showExportPassphrase = false
                        refs.exportEncryptedLauncher.launch(
                            "streamora-backup-encrypted.json",
                        )
                    },
                )
            },
        ) {
            NovaDialogText(
                L10n.t(
                    "The backup is locked with this passphrase and " +
                        "includes profile passwords. Without the " +
                        "passphrase it cannot be restored — there is " +
                        "no recovery.",
                ),
            )
            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = { Text(L10n.t("Passphrase (8+ characters)")) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(18.dp),
                colors = novaFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = confirmPassphrase,
                onValueChange = { confirmPassphrase = it },
                label = { Text(stringResource(R.string.repeat_passphrase)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(18.dp),
                colors = novaFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            if (confirmPassphrase.isNotEmpty() &&
                passphrase != confirmPassphrase
            ) {
                NovaDialogText(L10n.t("Passphrases do not match yet."))
            }
        }
    }
    refs.pendingImportText?.let { importText ->
        var passphrase by remember(importText) { mutableStateOf("") }
        var unlocking by remember(importText) { mutableStateOf(false) }
        NovaDialog(
            onDismissRequest = { refs.pendingImportText = null },
            icon = Icons.Filled.Folder,
            title = L10n.t("Encrypted backup"),
            subtitle = L10n.t("Import backup"),
            buttons = {
                GlassButton(
                    text = L10n.t("Cancel"),
                    onClick = { refs.pendingImportText = null },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = if (unlocking) "Unlocking…" else "Unlock",
                    fitText = true,
                    enabled = passphrase.isNotEmpty() && !unlocking,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        unlocking = true
                        refs.settingsScope.launch {
                            vm.previewBackup(importText, passphrase)
                                .onSuccess { preview ->
                                    refs.pendingImportText = null
                                    refs.backupPreview = preview
                                }
                                .onFailure {
                                    unlocking = false
                                    NovaToast.makeText(
                                        refs.context, it.message,
                                        NovaToast.LENGTH_LONG,
                                    ).show()
                                }
                        }
                    },
                )
            },
        ) {
            NovaDialogText(
                L10n.t(
                    "This backup is encrypted. Enter its passphrase " +
                        "to preview what it contains — nothing is " +
                        "imported yet.",
                ),
            )
            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = { Text(stringResource(R.string.passphrase)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(18.dp),
                colors = novaFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    refs.backupPreview?.let { preview ->
        var importing by remember(preview) { mutableStateOf(false) }
        NovaDialog(
            onDismissRequest = { refs.backupPreview = null },
            icon = Icons.Filled.Download,
            title = L10n.t("Import this backup?"),
            subtitle = L10n.t(
                if (preview.encrypted) {
                    "Encrypted backup preview"
                } else {
                    "Backup preview"
                },
            ),
            buttons = {
                GlassButton(
                    text = L10n.t("Cancel"),
                    onClick = { refs.backupPreview = null },
                    modifier = Modifier.weight(1f), compact = true,
                )
                GradientButton(
                    text = if (importing) "Importing…" else "Import",
                    fitText = true,
                    enabled = !importing,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        importing = true
                        refs.settingsScope.launch {
                            vm.importBackup(preview)
                                .onSuccess { added ->
                                    refs.backupPreview = null
                                    NovaToast.makeText(
                                        refs.context,
                                        if (added > 0) {
                                            "Backup imported " +
                                                "($added profile(s) added)"
                                        } else {
                                            "Backup imported"
                                        } + if (
                                            preview.backup
                                                .includesPasswords
                                        ) {
                                            ". Passwords restored."
                                        } else {
                                            ". Re-enter profile " +
                                                "passwords to use them."
                                        },
                                        NovaToast.LENGTH_LONG,
                                    ).show()
                                }
                                .onFailure {
                                    importing = false
                                    NovaToast.makeText(
                                        refs.context, it.message,
                                        NovaToast.LENGTH_LONG,
                                    ).show()
                                }
                        }
                    },
                )
            },
        ) {
            if (preview.profileNames.isNotEmpty()) {
                NovaDialogText(
                    L10n.t(
                        "Profiles: " +
                            preview.profileNames.joinToString(", "),
                    ),
                )
            }
            preview.counts.forEach { (label, count) ->
                NovaDialogText(
                    L10n.t(label) + ": " + L10n.digits(count),
                )
            }
            if (preview.backup.exportedAtMs > 0) {
                NovaDialogText(
                    L10n.t(
                        "Exported " + java.text.SimpleDateFormat(
                            "dd MMM yyyy HH:mm", L10n.locale(),
                        ).format(
                        java.util.Date(preview.backup.exportedAtMs),
                        ) + if (preview.backup.appVersion.isNotBlank()) {
                            " · Streamora " + preview.backup.appVersion
                        } else {
                            ""
                        },
                    ),
                )
            }
            preview.warnings.forEach { warning ->
                NovaDialogText(L10n.t("• $warning"))
            }
        }
    }
    if (refs.showViewers) {
        ViewerSwitcherDialog(
            vm = vm,
            slice = slice,
            onDismiss = { refs.showViewers = false },
            onServerProfiles = {
                refs.showViewers = false
                onProfiles()
            },
        )
    }
    if (refs.showPinSetup) {
        PinDialog(
            title = L10n.t("Set parental PIN"),
            onDismiss = { refs.showPinSetup = false },
            onSubmit = { pin ->
                vm.setParentalPin(pin)
                refs.showPinSetup = false
                NovaToast.makeText(refs.context, "Parental control on", NovaToast.LENGTH_SHORT).show()
                true
            },
            confirmNewPin = true,
        )
    }
    if (refs.showAppLockSetup) {
        PinDialog(
            title = L10n.t("Set app lock PIN"),
            onDismiss = { refs.showAppLockSetup = false },
            onSubmit = { pin ->
                vm.setAppLockPin(pin)
                refs.showAppLockSetup = false
                NovaToast.makeText(refs.context, "App lock on", NovaToast.LENGTH_SHORT).show()
                true
            },
            confirmNewPin = true,
        )
    }
    if (refs.showAppLockDisable) {
        PinDialog(
            title = L10n.t("Enter app PIN to turn off"),
            onDismiss = { refs.showAppLockDisable = false },
            onSubmit = { pin ->
                val ok = vm.tryAppLock(pin)
                if (ok) {
                    vm.disableAppLock()
                    refs.showAppLockDisable = false
                }
                ok
            },
            lockMessage = { vm.appLockPinLockMessage() },
        )
    }
    if (refs.showPinDisable) {
        PinDialog(
            title = L10n.t("Enter PIN to turn off"),
            onDismiss = { refs.showPinDisable = false },
            onSubmit = { pin ->
                val ok = vm.tryUnlockAdult(pin)
                if (ok) {
                    vm.disableParental()
                    refs.showPinDisable = false
                }
                ok
            },
            lockMessage = { vm.parentalPinLockMessage() },
        )
    }
}

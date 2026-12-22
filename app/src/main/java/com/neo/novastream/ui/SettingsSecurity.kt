package com.neo.novastream.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.neo.novastream.ui.R
import androidx.compose.ui.res.stringResource
import com.neo.novastream.data.AppSettings

@Composable
internal fun SettingsSecurityGroup(vm: AppViewModel, settings: AppSettings, refs: SettingsRefs) {
    Column(
        modifier = Modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (settings.appLockEnabled) {
            Text(
                L10n.t("App lock is on (PIN + fingerprint/face when available)."),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(text = L10n.t("Change PIN"), small = true, compact = true, onClick = { refs.showAppLockSetup = true })
                GlassButton(text = L10n.t("Turn off"), small = true, compact = true, onClick = { refs.showAppLockDisable = true })
            }
        } else {
            GlassButton(text = L10n.t("Set app lock PIN"), small = true, compact = true, onClick = { refs.showAppLockSetup = true })
        }
        SettingsSwitch(
            title = L10n.t("Kids mode"),
            subtitle = if (settings.parentalEnabled) {
                "Only favorites are shown; exit needs the parental PIN"
            } else {
                "Set a parental PIN first (below), then enable kids mode"
            },
            checked = settings.kidsMode,
            onChecked = { v ->
                if (!v || settings.parentalEnabled) {
                    vm.updateSettings { it.copy(kidsMode = v) }
                } else {
                    NovaToast.makeText(
                        refs.context,
                        "Set a parental PIN first",
                        NovaToast.LENGTH_SHORT,
                    ).show()
                }
            },
        )
    }
        Text(stringResource(R.string.parental_control), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
    Column(
        modifier = Modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (settings.parentalEnabled) {
            Text(
                L10n.t("Adult categories are hidden behind your PIN."),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(text = L10n.t("Change PIN"), small = true, compact = true, onClick = { refs.showPinSetup = true })
                GlassButton(text = L10n.t("Turn off"), small = true, compact = true, onClick = { refs.showPinDisable = true })
            }
        } else {
            Text(
                L10n.t("Hide adult categories and channels behind a 4-digit PIN."),
                style = MaterialTheme.typography.bodyMedium,
            )
            GlassButton(text = "Set PIN and enable", small = true, compact = true, onClick = { refs.showPinSetup = true })
        }
    }
}

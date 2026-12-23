package com.neo.novastream.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast

/**
 * PackageInstaller session status (v1.2.230). The system asks
 * for user confirmation via STATUS_PENDING_USER_ACTION with
 * the confirm intent attached; failures surface a real reason
 * instead of an endless "Installing..." dialog.
 */
class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (
            intent.getIntExtra(
                PackageInstaller.EXTRA_STATUS, -1,
            )
        ) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(
                    Intent.EXTRA_INTENT,
                )
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ?.let { runCatching { context.startActivity(it) } }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> {
                val message = intent.getStringExtra(
                    PackageInstaller.EXTRA_STATUS_MESSAGE,
                )
                Toast.makeText(
                    context,
                    "Update install failed" +
                        (message?.let { ": $it" } ?: ""),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    companion object {
        const val ACTION =
            "com.neo.novastream.INSTALL_STATUS"
    }
}

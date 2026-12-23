package com.neo.novastream.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast

/**
 * PackageInstaller session status (v1.2.230, hardened
 * v1.2.234). Every status is persisted first — self-update
 * kills this process, so the next launch reports the real
 * result from InstallStatusStore. Pending-user-action IS
 * the main flow (Mohammed: system installer pops up, tap
 * Install, installing screen, Open/Done); the confirm
 * intent is launched here while the app is foreground. If
 * its launch fails the persisted record plus the
 * session-details recovery in Updater still finish it.
 */
class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE,
        )
        val sessionId = intent.getIntExtra(
            PackageInstaller.EXTRA_SESSION_ID, -1,
        )
        val message = intent.getStringExtra(
            PackageInstaller.EXTRA_STATUS_MESSAGE,
        )
        InstallStatusStore.recordStatus(
            context, status, message, sessionId,
        )
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = confirmIntent(intent)
                val launched = confirm != null && runCatching {
                    confirm.addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK,
                    )
                    context.startActivity(confirm)
                }.isSuccess
                if (!launched) {
                    Toast.makeText(
                        context,
                        "Confirm the update to finish " +
                            "installing",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> {
                val text = InstallStatusStore.read(context)
                    ?.message.orEmpty()
                if (text.isNotBlank()) {
                    Toast.makeText(
                        context, text, Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    private fun confirmIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(
                Intent.EXTRA_INTENT, Intent::class.java,
            )
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        }

    companion object {
        const val ACTION =
            "com.neo.novastream.INSTALL_STATUS"
    }
}

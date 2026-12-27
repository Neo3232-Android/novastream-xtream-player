package com.neo.novastream.data

import android.content.Context
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build

/**
 * Pure PackageInstaller policy (unit-tested, v1.2.234).
 *
 * GT 6 verdict on 231 -> 232: no installing screen, an error,
 * then the app "crashed" and reopened updated. Root causes in
 * the session flow, all fixed here/Updater/receiver:
 * 1. No USER_ACTION_NOT_REQUIRED opt-in, so the system owed a
 *    STATUS_PENDING_USER_ACTION confirmation whose launch from
 *    a broadcast receiver ColorOS can suppress; the user had
 *    already consented by tapping Update in-app.
 * 2. Every retry abandoned ALL sessions, including a sealed/
 *    committed one still installing (STATUS_FAILURE_ABORTED
 *    toast racing the real install).
 * 3. Nothing was persisted, so when Android killed the process
 *    to replace the app (expected, looks like a crash) the real
 *    result/reason died with it and only a generic error showed.
 */
object InstallStatusPolicy {
    /** Sealed session older than this is stale, may abandon. */
    const val STALE_SEALED_MS = 30L * 60 * 1000
    internal const val MAX_DETAIL_CHARS = 160

    /** Archive cert read: both flags together. GET_SIGNING_
     *  CERTIFICATES alone leaves signingInfo null for archive
     *  files on some Android/OEM builds (issue 243324820). */
    @Suppress("DEPRECATION")
    fun archiveFlags(sdkInt: Int): Int =
        if (sdkInt >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES or
                PackageManager.GET_SIGNATURES
        } else {
            PackageManager.GET_SIGNATURES
        }

    /** Mohammed's flow (v1.2.237): Android system installer
     *  pops up, he taps Install, Android shows its installing
     *  screen, then Open/Done. Never silent. Null below 31:
     *  confirmation is already the platform default there. */
    fun requireUserAction(sdkInt: Int): Int? =
        if (sdkInt >= Build.VERSION_CODES.S) {
            PackageInstaller.SessionParams.USER_ACTION_REQUIRED
        } else {
            null
        }

    /** Never abandon a sealed (committed) session that could
     *  still be installing; only unsealed or stale ones. */
    fun shouldAbandon(sealed: Boolean, ageMs: Long): Boolean =
        !sealed || ageMs > STALE_SEALED_MS

    /** Map raw session progress (0f..1f, after staging) into
     *  the dialog percent: staging owns 0..30, the system
     *  install owns 30..100. Monotonic, clamped. */
    const val STAGING_BAND = 30
    private const val INSTALL_BAND = 70
    private const val FULL_PERCENT = 100

    fun installPercent(sessionProgress: Float): Int =
        (STAGING_BAND +
            (sessionProgress.coerceIn(0f, 1f) * INSTALL_BAND)
                .toInt())
            .coerceIn(STAGING_BAND, FULL_PERCENT)

    /** Staging-copy percent into the same 0..30 band. */
    fun stagingPercent(copied: Long, total: Long): Int =
        if (total <= 0L) 0
        else ((copied.coerceIn(0L, total) * STAGING_BAND) /
            total).toInt().coerceIn(0, STAGING_BAND)

    /**
     * Installer-APK cleanup gate (Mohammed 2026-12-27):
     * delete the downloaded installer ONLY when the
     * installed version proves the update succeeded and
     * the MediaStore row is exactly our own
     * Downloads/Streamora installer APK for installed.
     * Cancel/failure (installed != target) keeps the
     * file so retry needs no re-download.
     */
    fun cleanupEligible(
        targetVersion: String,
        installedVersion: String,
        displayName: String?,
        relativePath: String?,
        ownerPackage: String?,
        ownPackage: String,
    ): Boolean =
        installedVersion.isNotBlank() &&
            (targetVersion.isBlank() ||
                targetVersion == installedVersion) &&
            displayName == "Streamora-$installedVersion.apk" &&
            relativePath?.removeSuffix("/") ==
            "Download/Streamora" &&
            (ownerPackage.isNullOrBlank() ||
                ownerPackage == ownPackage)

    fun isFailure(status: Int): Boolean =
        status != PackageInstaller.STATUS_SUCCESS &&
            status != PackageInstaller.STATUS_PENDING_USER_ACTION

    /** Real, specific user-facing reason; never generic. */
    fun messageFor(
        status: Int,
        systemMessage: String?,
        targetVersion: String,
    ): String = when (status) {
        PackageInstaller.STATUS_SUCCESS ->
            if (targetVersion.isBlank()) {
                "Update installed"
            } else {
                "Updated to v$targetVersion"
            }
        PackageInstaller.STATUS_PENDING_USER_ACTION ->
            "Confirm the update to finish installing"
        PackageInstaller.STATUS_FAILURE_ABORTED ->
            "Update cancelled before it finished"
        PackageInstaller.STATUS_FAILURE_BLOCKED ->
            "Update blocked by the system" +
                detail(systemMessage)
        PackageInstaller.STATUS_FAILURE_CONFLICT ->
            "Update conflicts with the installed app" +
                detail(systemMessage)
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
            "Update is not compatible with this device" +
                detail(systemMessage)
        PackageInstaller.STATUS_FAILURE_INVALID ->
            "Update file was invalid" + detail(systemMessage)
        PackageInstaller.STATUS_FAILURE_STORAGE ->
            "Not enough storage to install the update"
        PackageInstaller.STATUS_FAILURE_TIMEOUT ->
            "Update timed out — tap Update to try again"
        else ->
            "Update install failed" + detail(systemMessage)
    }

    private fun detail(systemMessage: String?): String {
        val clean = systemMessage?.trim().orEmpty()
            .replace(Regex("\\s+"), " ").take(MAX_DETAIL_CHARS)
        return if (clean.isBlank()) "" else ": $clean"
    }
}

/**
 * Persisted install outcome, written before commit and by the
 * status receiver, read on next launch. Self-update kills this
 * process, so in-memory status can never report the result.
 */
object InstallStatusStore {
    private const val PREFS = "updater_install"
    private const val KEY_STATE = "state"
    private const val KEY_STATUS = "status"
    private const val KEY_MESSAGE = "message"
    private const val KEY_SESSION = "session"
    private const val KEY_TARGET = "target"
    private const val KEY_AT = "at"
    private const val KEY_APK_URI = "apk_uri"
    private const val KEY_APK_PATH = "apk_path"

    const val STATE_COMMITTED = "committed"
    const val STATE_PENDING_CONFIRM = "pending_confirm"
    const val STATE_SUCCESS = "success"
    const val STATE_FAILURE = "failure"

    data class Record(
        val state: String,
        val status: Int,
        val message: String,
        val sessionId: Int,
        val targetVersion: String,
        val atMs: Long,
        val apkUri: String = "",
        val apkPath: String = "",
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun recordCommitted(
        context: Context,
        sessionId: Int,
        targetVersion: String,
        apkUri: String = "",
        apkPath: String = "",
    ) = write(
        context, STATE_COMMITTED, Int.MIN_VALUE, "",
        sessionId, targetVersion, apkUri, apkPath,
    )

    fun recordStatus(
        context: Context,
        status: Int,
        systemMessage: String?,
        sessionId: Int,
    ) {
        val previous = read(context)
        val target = previous?.targetVersion.orEmpty()
        val state = when {
            status == PackageInstaller.STATUS_SUCCESS ->
                STATE_SUCCESS
            status ==
                PackageInstaller.STATUS_PENDING_USER_ACTION ->
                STATE_PENDING_CONFIRM
            else -> STATE_FAILURE
        }
        write(
            context, state, status,
            InstallStatusPolicy.messageFor(
                status, systemMessage, target,
            ),
            sessionId, target,
            previous?.apkUri.orEmpty(),
            previous?.apkPath.orEmpty(),
        )
        val detail = systemMessage.orEmpty()
            .take(InstallStatusPolicy.MAX_DETAIL_CHARS)
        AppLog.w("updater-install") {
            "status=$status state=$state message=$detail"
        }
    }

    fun read(context: Context): Record? {
        val p = prefs(context)
        val state = p.getString(KEY_STATE, null) ?: return null
        return Record(
            state = state,
            status = p.getInt(KEY_STATUS, Int.MIN_VALUE),
            message = p.getString(KEY_MESSAGE, "").orEmpty(),
            sessionId = p.getInt(KEY_SESSION, -1),
            targetVersion = p.getString(KEY_TARGET, "").orEmpty(),
            atMs = p.getLong(KEY_AT, 0L),
            apkUri = p.getString(KEY_APK_URI, "").orEmpty(),
            apkPath = p.getString(KEY_APK_PATH, "").orEmpty(),
        )
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }

    /**
     * Message to surface on launch, or null. Terminal records
     * (success/failure, or committed-and-now-on-target) are
     * consumed; a still-committed record reports Installing
     * and is kept until it resolves or goes stale.
     */
    fun consumeMessage(
        context: Context,
        installedVersion: String,
        nowMs: Long = System.currentTimeMillis(),
    ): String? {
        val record = read(context) ?: return null
        return when (record.state) {
            STATE_SUCCESS, STATE_FAILURE -> {
                clear(context)
                record.message.ifBlank { null }
            }
            STATE_PENDING_CONFIRM -> record.message.ifBlank {
                "Confirm the update to finish installing"
            }
            STATE_COMMITTED -> when {
                record.targetVersion.isNotBlank() &&
                    installedVersion == record.targetVersion -> {
                    clear(context)
                    "Updated to v${record.targetVersion}"
                }
                nowMs - record.atMs >
                    InstallStatusPolicy.STALE_SEALED_MS -> {
                    clear(context)
                    "Update did not finish — tap Update " +
                        "to try again"
                }
                else -> "Installing update…"
            }
            else -> {
                clear(context)
                null
            }
        }
    }

    private fun write(
        context: Context,
        state: String,
        status: Int,
        message: String,
        sessionId: Int,
        targetVersion: String,
        apkUri: String = "",
        apkPath: String = "",
    ) {
        // commit(), not apply(): the process may be killed for
        // self-replacement immediately after this write.
        prefs(context).edit()
            .putString(KEY_STATE, state)
            .putInt(KEY_STATUS, status)
            .putString(KEY_MESSAGE, message)
            .putInt(KEY_SESSION, sessionId)
            .putString(KEY_TARGET, targetVersion)
            .putString(KEY_APK_URI, apkUri)
            .putString(KEY_APK_PATH, apkPath)
            .putLong(KEY_AT, System.currentTimeMillis())
            .commit()
    }
}

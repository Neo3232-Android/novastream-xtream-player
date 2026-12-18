package com.neo.novastream.data

import kotlinx.serialization.Serializable
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Complete backup (Batch D).
 *
 * v1 backups carried profiles/settings/favorites/history only,
 * always plain JSON with passwords stripped. v2 carries every
 * piece of user state the app persists — continue watching,
 * watched, My List groups, hidden categories, search history,
 * EPG reminders, download metadata and the active profile — and
 * comes in two flavours:
 *
 *  - Plain: exactly the old safety contract. Passwords are
 *    stripped and credential URLs redacted before export, so the
 *    file is safe to share/store anywhere. Restoring it needs
 *    profile passwords re-entered.
 *  - Encrypted (passphrase): AES-256-GCM under a
 *    PBKDF2-HmacSHA256 key. Because the file is encrypted, it
 *    includes profile passwords and unredacted URLs, so a
 *    restore is truly complete. Wrong passphrase = clean
 *    failure (GCM tag), never a half-import.
 *
 * Both flavours are FILES the user picks/saves themselves
 * (system document picker). There is deliberately no cloud
 * sync: nothing is uploaded anywhere, ever.
 *
 * Caches (catalog, ratings, cast/photos, trailers) are never
 * backed up: they are large, server-derived and rebuild
 * themselves. Download FILES are not in the backup either —
 * only their metadata, so Retry can re-download them on the new
 * device. PIN hashes / kids mode / app lock are device-local
 * security state and never travel, encrypted or not. Viewer
 * profiles (avatar/name/maturity/settings subset), their
 * row stamps and taste signals DO travel, so a restore
 * brings back every viewer's lists exactly.
 */
@Serializable
data class BackupData(
    val app: String = "Streamora",
    val version: Int = 2,
    val exportedAtMs: Long = 0L,
    val appVersion: String = "",
    /** True only for the encrypted flavour (passwords inside). */
    val includesPasswords: Boolean = false,
    val profiles: List<Profile> = emptyList(),
    val activeProfileId: String = "",
    val settings: AppSettings = AppSettings(),
    val favorites: List<FavItem> = emptyList(),
    val history: List<HistoryItem> = emptyList(),
    val continueWatching: List<ContinueItem> = emptyList(),
    val watched: List<FavItem> = emptyList(),
    val favGroups: List<FavGroup> = emptyList(),
    val hiddenCategories: List<HiddenCategory> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val reminders: List<EpgReminder> = emptyList(),
    /** Metadata only; storageUri is cleared on import. */
    val downloads: List<DownloadEntry> = emptyList(),
    /** Viewer profiles under each server profile (name, avatar,
     *  maturity, settings subset). Rows above carry viewerId
     *  stamps; legacy unstamped rows belong to each server's
     *  default viewer. Older backups simply omit these. */
    val viewerProfiles: List<ViewerProfile> = emptyList(),
    /** serverProfileId -> active viewerId at export time. */
    val activeViewers: Map<String, String> = emptyMap(),
    /** Like / Not for me / Hide taste signals (per viewer). */
    val tasteSignals: List<TasteEntry> = emptyList(),
)

/**
 * Import caps (structural phase): a crafted backup must not
 * exhaust memory/disk through gigantic lists. Caps are far above
 * any real user's data; exceeding one rejects the whole import
 * at preview time instead of silently truncating user rows.
 */
object BackupLimits {
    const val MAX_TEXT_CHARS = 16 * 1024 * 1024
    const val MAX_PROFILES = 100
    const val MAX_VIEWERS = 800
    const val MAX_ROWS = 50_000
    const val MAX_DOWNLOADS = 1_000
    const val MAX_REMINDERS = 1_000
    const val MAX_GROUPS = 1_000
    const val MAX_HIDDEN = 10_000
    const val MAX_SEARCH_HISTORY = 1_000
    const val MAX_ACTIVE_VIEWERS = 100

    /** Null when within caps, else a user-safe rejection reason. */
    fun validate(backup: BackupData): String? = when {
        backup.profiles.size > MAX_PROFILES -> "too many profiles"
        backup.viewerProfiles.size > MAX_VIEWERS -> "too many viewers"
        backup.favorites.size > MAX_ROWS ||
            backup.history.size > MAX_ROWS ||
            backup.continueWatching.size > MAX_ROWS ||
            backup.watched.size > MAX_ROWS ||
            backup.tasteSignals.size > MAX_ROWS -> "too many rows"
        backup.downloads.size > MAX_DOWNLOADS -> "too many downloads"
        backup.reminders.size > MAX_REMINDERS -> "too many reminders"
        backup.favGroups.size > MAX_GROUPS -> "too many groups"
        backup.hiddenCategories.size > MAX_HIDDEN ->
            "too many hidden categories"
        backup.searchHistory.size > MAX_SEARCH_HISTORY ->
            "too much search history"
        backup.activeViewers.size > MAX_ACTIVE_VIEWERS ->
            "too many active viewers"
        else -> null
    }
}

/** Encrypted envelope written to disk instead of [BackupData]. */
@Serializable
data class EncryptedBackup(
    val app: String = "Streamora",
    val format: String = BackupCrypto.FORMAT,
    val version: Int = 2,
    val kdf: String = "PBKDF2WithHmacSHA256",
    val iterations: Int = BackupCrypto.ITERATIONS,
    val salt: String = "",
    val iv: String = "",
    val ciphertext: String = "",
)

object BackupCrypto {
    const val FORMAT = "streamora-backup-encrypted"
    const val ITERATIONS = 210_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12

    fun isEncrypted(text: String): Boolean =
        FORMAT in text.take(512)

    private fun key(passphrase: String, salt: ByteArray, iterations: Int) =
        SecretKeySpec(
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(
                    PBEKeySpec(
                        passphrase.toCharArray(), salt,
                        iterations.coerceIn(10_000, 2_000_000), KEY_BITS,
                    ),
                ).encoded,
            "AES",
        )

    /** Encrypt [plainJson]; salt/IV injectable for tests. */
    fun encrypt(
        plainJson: String,
        passphrase: String,
        salt: ByteArray = ByteArray(SALT_BYTES).also {
            SecureRandom().nextBytes(it)
        },
        iv: ByteArray = ByteArray(IV_BYTES).also {
            SecureRandom().nextBytes(it)
        },
        iterations: Int = ITERATIONS,
    ): EncryptedBackup {
        require(passphrase.isNotEmpty()) { "passphrase required" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE, key(passphrase, salt, iterations),
            GCMParameterSpec(128, iv),
        )
        val ciphertext = cipher.doFinal(
            plainJson.toByteArray(Charsets.UTF_8),
        )
        val encoder = Base64.getEncoder()
        return EncryptedBackup(
            iterations = iterations,
            salt = encoder.encodeToString(salt),
            iv = encoder.encodeToString(iv),
            ciphertext = encoder.encodeToString(ciphertext),
        )
    }

    /** Decrypt, or null on wrong passphrase / corrupt envelope. */
    fun decrypt(envelope: EncryptedBackup, passphrase: String): String? {
        if (envelope.format != FORMAT || passphrase.isEmpty() ||
            passphrase.length > 1_024 ||
            envelope.iterations !in 10_000..2_000_000 ||
            envelope.salt.length > 128 || envelope.iv.length > 128 ||
            envelope.ciphertext.length > BackupLimits.MAX_TEXT_CHARS
        ) {
            return null
        }
        return runCatching {
            val decoder = Base64.getDecoder()
            val salt = decoder.decode(envelope.salt)
            val iv = decoder.decode(envelope.iv)
            val ciphertext = decoder.decode(envelope.ciphertext)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(passphrase, salt, envelope.iterations),
                GCMParameterSpec(128, iv),
            )
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }
}

/**
 * What an import would bring in, shown BEFORE anything is
 * merged (Batch D import preview). Pure counts over the parsed
 * backup plus the warnings the user must see first.
 */
data class BackupPreview(
    val backup: BackupData,
    val encrypted: Boolean,
    val profileNames: List<String>,
    val counts: List<Pair<String, Int>>,
    val warnings: List<String>,
) {
    companion object {
        fun of(backup: BackupData, encrypted: Boolean): BackupPreview {
            val counts = listOf(
                "Profiles" to backup.profiles.size,
                "Viewer profiles" to backup.viewerProfiles.size,
                "Taste signals" to backup.tasteSignals.size,
                "My List" to backup.favorites.size,
                "History" to backup.history.size,
                "Continue watching" to backup.continueWatching.size,
                "Watched" to backup.watched.size,
                "My List groups" to backup.favGroups.size,
                "Hidden categories" to backup.hiddenCategories.size,
                "Search history" to backup.searchHistory.size,
                "Reminders" to backup.reminders.size,
                "Downloads (metadata)" to backup.downloads.size,
            ).filter { it.second > 0 }
            val warnings = buildList {
                if (backup.includesPasswords) {
                    add(
                        "Profile passwords are included and will " +
                            "be restored.",
                    )
                } else {
                    add(
                        "No passwords in this backup — re-enter " +
                            "each profile password after importing.",
                    )
                }
                if (backup.downloads.isNotEmpty()) {
                    add(
                        "Downloaded files are not in the backup; " +
                            "their entries return and Retry " +
                            "re-downloads them.",
                    )
                }
                add(
                    "Settings from the backup replace current " +
                        "settings. PINs, kids mode and the download " +
                        "folder stay as they are on this device.",
                )
                add(
                    "Catalog and rating caches are not backed " +
                        "up; they rebuild on the next refresh.",
                )
            }
            return BackupPreview(
                backup = backup,
                encrypted = encrypted,
                profileNames = backup.profiles.map {
                    it.name.ifBlank { "Unnamed profile" }
                },
                counts = counts,
                warnings = warnings,
            )
        }
    }
}

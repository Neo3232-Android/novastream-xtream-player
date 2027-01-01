package com.neo.novastream.data

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Private Streamora Bridge client (v1.2.190, downloads removed v1.2.191).
 *
 * This is the Android port of `streamora-bridge/client/bridge-client.mjs`.
 * The derivation strings, PBKDF2 parameters, payload envelope and record
 * shape must stay byte-compatible with that reference client:
 *
 *   vaultId    = sha256hex("streamora-bridge-v1:vault:" + code)
 *   writeToken = sha256hex("streamora-bridge-v1:write:" + code)
 *   key        = PBKDF2-HMAC-SHA256(code,
 *                  salt="streamora-bridge-v1:key:"+vaultId,
 *                  210_000 iterations) -> AES-GCM-256
 *
 * The pairing code never leaves the device. The server only stores
 * `{version, iv, ciphertext}` for a hashed vault id.
 */
object BridgeCrypto {
    const val BASE_URL = "https://streamora-bridge.dealhunt-gdh.workers.dev"
    val COLLECTIONS = listOf(
        "favorites", "progress", "history", "settings",
    )

    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private val forbiddenField = Regex(
        "(password|passwd|username|credential|token|secret|stream_?url|m3u|xtream|server_?url|api_?key)",
        RegexOption.IGNORE_CASE,
    )
    private val streamUrl = Regex(
        "^(https?|rtmp|rtsp)://.*\\.(m3u8?|ts|mp4|mkv)(\\?|$)",
        RegexOption.IGNORE_CASE,
    )
    // Audit2 #29: credential path /movie/user/pass/123.jpg is a
    // stream credential even with an image extension.
    private val credentialPath = Regex(
        "://[^/]+/(live|movie|series|timeshift)/[^/]+/[^/]+/",
        RegexOption.IGNORE_CASE,
    )
    private val timestampFormat: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
            .withZone(ZoneOffset.UTC)

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        // The reference state always carries every collection and
        // every record's deleted flag; keep that exact wire shape.
        encodeDefaults = true
    }

    fun generatePairingCode(random: SecureRandom = SecureRandom()): String {
        val raw = buildString(12) {
            repeat(12) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
        }
        return formatPairingCode(raw)
    }

    fun normalizeCode(code: String): String =
        code.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    fun formatPairingCode(code: String): String {
        val normalized = normalizeCode(code)
        // 12-char codes today; 16-char accepted so a future
        // stronger code (deferred vault derivation) joins
        // without an app update on the receiving device.
        return if (normalized.length == 12 ||
            normalized.length == 16
        ) {
            normalized.chunked(4).joinToString("-")
        } else {
            normalized
        }
    }

    fun isValidPairingCode(code: String): Boolean =
        normalizeCode(code).length in setOf(12, 16)

    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun timestamp(epochMs: Long): String =
        timestampFormat.format(Instant.ofEpochMilli(epochMs.coerceAtLeast(0L)))

    fun timestampMs(value: String): Long = runCatching {
        Instant.parse(value).toEpochMilli()
    }.getOrDefault(0L)

    data class Identity(
        val vaultId: String,
        val writeToken: String,
        val key: SecretKeySpec,
    )

    // PBKDF2 210k iterations per sync is real CPU; cache the
    // last derived identity keyed by the code hash (the code
    // itself is already held in memory by the sync layer).
    @Volatile private var cachedIdentityKey: String = ""
    @Volatile private var cachedIdentity: Identity? = null

    fun deriveIdentity(code: String): Identity {
        val normalized = normalizeCode(code)
        require(normalized.length >= 12) { "pairing code too short" }
        val cacheKey = sha256Hex("identity-cache:$normalized")
        cachedIdentity?.takeIf { cachedIdentityKey == cacheKey }
            ?.let { return it }
        val vaultId = sha256Hex("streamora-bridge-v1:vault:$normalized")
        val writeToken = sha256Hex("streamora-bridge-v1:write:$normalized")
        val spec = PBEKeySpec(
            normalized.toCharArray(),
            "streamora-bridge-v1:key:$vaultId".toByteArray(Charsets.UTF_8),
            210_000,
            256,
        )
        val keyBytes = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        val identity = Identity(
            vaultId = vaultId,
            writeToken = writeToken,
            key = SecretKeySpec(keyBytes, "AES"),
        )
        cachedIdentityKey = cacheKey
        cachedIdentity = identity
        return identity
    }

    fun assertClean(value: JsonElement, path: String = "") {
        when (value) {
            is JsonObject -> value.forEach { (key, child) ->
                require(!forbiddenField.containsMatchIn(key)) {
                    "refusing to sync credential-shaped field: $path.$key"
                }
                assertClean(child, "$path.$key")
            }
            is JsonArray -> value.forEachIndexed { index, child ->
                assertClean(child, "$path[$index]")
            }
            is JsonPrimitive -> {
                if (value.isString) {
                    require(
                        !streamUrl.containsMatchIn(value.content) &&
                            !credentialPath.containsMatchIn(value.content),
                    ) {
                        "refusing to sync stream URL at $path"
                    }
                }
            }
            JsonNull -> Unit
        }
    }

    data class EncryptedState(val iv: String, val ciphertext: String)

    /**
     * Drop records that fail the credential/stream-URL scan,
     * keeping the rest (Phase 5): one poisoned record used to
     * throw from the whole-state assertClean on BOTH decrypt
     * and encrypt, wedging the vault forever. Such a record
     * must never be applied, persisted locally, or pushed
     * back — dropping it is the remediation, and the next
     * push removes it from the vault.
     */
    fun sanitizeState(state: BridgeState): BridgeState {
        fun clean(
            records: Map<String, BridgeRecord>,
        ): Map<String, BridgeRecord> = records.filterValues { record ->
            runCatching {
                assertClean(
                    json.encodeToJsonElement(
                        BridgeRecord.serializer(), record,
                    ),
                )
            }.isSuccess
        }
        return BridgeState(
            favorites = clean(state.favorites),
            progress = clean(state.progress),
            history = clean(state.history),
            settings = clean(state.settings),
        )
    }

    /**
     * Salvage a decrypted state element record by record
     * (Phase 5): a record with wrong-typed fields, or a whole
     * collection of the wrong shape, drops alone instead of
     * failing decode for every record in the vault.
     */
    fun decodeStateSalvaging(stateElement: JsonElement): BridgeState {
        val obj = stateElement as? JsonObject ?: return BridgeState()
        fun collection(name: String): Map<String, BridgeRecord> {
            val records = obj[name] as? JsonObject ?: return emptyMap()
            return records.mapNotNull { (id, element) ->
                val record = runCatching {
                    json.decodeFromJsonElement(
                        BridgeRecord.serializer(), element,
                    )
                }.getOrNull() ?: return@mapNotNull null
                id to record
            }.toMap()
        }
        return sanitizeState(
            BridgeState(
                favorites = collection("favorites"),
                progress = collection("progress"),
                history = collection("history"),
                settings = collection("settings"),
            ),
        ).normalized()
    }

    fun encryptState(
        identity: Identity,
        state: BridgeState,
        random: SecureRandom = SecureRandom(),
    ): EncryptedState {
        val stateJson = json.encodeToJsonElement(
            BridgeState.serializer(), sanitizeState(state),
        )
        assertClean(stateJson)
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, identity.key, GCMParameterSpec(128, iv))
        val plaintext = json.encodeToString(
            buildJsonObject {
                put("v", 1)
                put("state", stateJson)
            },
        ).toByteArray(Charsets.UTF_8)
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedState(
            iv = Base64.getEncoder().encodeToString(iv),
            ciphertext = Base64.getEncoder().encodeToString(ciphertext),
        )
    }

    fun decryptState(
        identity: Identity,
        ivBase64: String,
        ciphertextBase64: String,
    ): BridgeState {
        val iv = Base64.getDecoder().decode(ivBase64)
        val ciphertext = Base64.getDecoder().decode(ciphertextBase64)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, identity.key, GCMParameterSpec(128, iv))
        val plaintext = String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        val parsed = json.parseToJsonElement(plaintext).jsonObject
        require((parsed["v"] as? JsonPrimitive)?.content == "1") {
            "unsupported bridge payload version"
        }
        val stateElement = parsed["state"] ?: error("bridge payload missing state")
        // Per-record salvage: one poisoned record must not
        // block every other record in the vault (Phase 5).
        return decodeStateSalvaging(stateElement)
    }

    /**
     * Newest record wins; equal timestamps use the same deviceId
     * tie-break as the reference client, so every platform converges
     * to the same winner without a coordinator.
     */
    /** Clock guard: a device with a far-future clock must not win
     *  every merge forever. Timestamps beyond now+1day are clamped
     *  for comparison and rewritten clamped in the winner. */
    fun clampedTimestampMs(record: BridgeRecord, nowMs: Long): Long =
        minOf(timestampMs(record.updatedAt), nowMs + 86_400_000L)

    fun mergeStates(
        a: BridgeState,
        b: BridgeState,
        nowMs: Long = System.currentTimeMillis(),
    ): BridgeState {
        fun clamped(record: BridgeRecord): BridgeRecord {
            val ts = timestampMs(record.updatedAt)
            val cap = nowMs + 86_400_000L
            return if (ts > cap) {
                record.copy(updatedAt = timestamp(cap))
            } else {
                record
            }
        }
        fun mergeCollection(
            left: Map<String, BridgeRecord>,
            right: Map<String, BridgeRecord>,
        ): Map<String, BridgeRecord> {
            val out = LinkedHashMap<String, BridgeRecord>()
            (left.keys + right.keys).sorted().forEach { id ->
                val ra = left[id]
                val rb = right[id]
                out[id] = clamped(when {
                    ra == null -> rb!!
                    rb == null -> ra
                    else -> {
                        val ta = clampedTimestampMs(ra, nowMs)
                        val tb = clampedTimestampMs(rb, nowMs)
                        when {
                            ta != tb -> if (ta > tb) ra else rb
                            // Audit2 #30: clamped-equal must not
                            // fall back to raw updatedAt (far-
                            // future clock would always win).
                            else -> if (ra.deviceId >= rb.deviceId) ra else rb
                        }
                    }
                })
            }
            return out
        }
        return BridgeState(
            favorites = mergeCollection(a.favorites, b.favorites),
            progress = mergeCollection(a.progress, b.progress),
            history = mergeCollection(a.history, b.history),
            settings = mergeCollection(a.settings, b.settings),
        )
    }
}

@Serializable
data class BridgeRecord(
    val id: String,
    val updatedAt: String,
    val deviceId: String,
    val deleted: Boolean = false,
    val data: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class BridgeState(
    val favorites: Map<String, BridgeRecord> = emptyMap(),
    val progress: Map<String, BridgeRecord> = emptyMap(),
    val history: Map<String, BridgeRecord> = emptyMap(),
    val settings: Map<String, BridgeRecord> = emptyMap(),
) {
    fun collection(name: String): Map<String, BridgeRecord> = when (name) {
        "favorites" -> favorites
        "progress" -> progress
        "history" -> history
        "settings" -> settings
        else -> emptyMap()
    }

    fun withCollection(
        name: String,
        records: Map<String, BridgeRecord>,
    ): BridgeState = when (name) {
        "favorites" -> copy(favorites = records)
        "progress" -> copy(progress = records)
        "history" -> copy(history = records)
        "settings" -> copy(settings = records)
        else -> this
    }

    /** Drop malformed records; cap remote collection sizes
     *  (newest kept) so a hostile vault cannot OOM apply. */
    fun normalized(): BridgeState {
        fun clean(
            records: Map<String, BridgeRecord>,
            cap: Int,
        ): Map<String, BridgeRecord> {
            val valid = records.filter { (id, record) ->
                id.isNotBlank() && id.length <= 512 &&
                    record.id == id &&
                    record.updatedAt.isNotBlank() &&
                    record.deviceId.length <= 128
            }
            if (valid.size <= cap) return valid
            return valid.values
                .sortedByDescending { it.updatedAt }
                .take(cap)
                .associateBy { it.id }
        }
        return BridgeState(
            favorites = clean(favorites, 20_000),
            progress = clean(progress, 5_000),
            history = clean(history, 10_000),
            settings = clean(settings, 40_000),
        )
    }

    fun recordCount(): Int =
        favorites.size + progress.size + history.size +
            settings.size
}

/**
 * Device-local Bridge state. The pairing code is stored only as
 * Android-Keystore AES-GCM ciphertext ([pairingCodeEnc], via [Crypto]);
 * [shadow] is the last merged encrypted-vault state, kept locally so
 * deletions become tombstones.
 */
@Serializable
data class BridgeLocalState(
    val enabled: Boolean = false,
    val pairingCodeEnc: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val lastSyncedAtMs: Long = 0L,
    val lastVersion: Long = 0L,
    val status: String = "off",
    val error: String = "",
    val preferRemoteOnFirstSync: Boolean = false,
    val shadow: BridgeState = BridgeState(),
    /** Record ids represented by actual local rows after the last sync. */
    val lastLocalIds: Map<String, List<String>> = emptyMap(),
)

data class BridgeSyncResult(
    val state: BridgeState,
    val version: Long,
    val updatedAt: String,
)

class BridgeHttpException(val status: Int, message: String) :
    IOException(message)

/**
 * Ciphertext-only vault transport. Calls are cancellable OkHttp calls:
 * pressing Play cancels an in-flight sync instead of letting network
 * work compete with playback.
 */
class BridgeClient(
    private val baseUrl: String = BridgeCrypto.BASE_URL,
    private val callFactory: Call.Factory = defaultClient,
) {
    suspend fun syncNow(
        code: String,
        localState: BridgeState,
        maxRetries: Int = 4,
        /** Audit2 #30: join flow — a typo'd code must fail,
         *  never silently create a fresh empty vault. */
        requireExisting: Boolean = false,
    ): BridgeSyncResult {
        val identity = BridgeCrypto.deriveIdentity(code)
        val url = "${baseUrl.trimEnd('/')}/v1/vault/${identity.vaultId}"
        var merged = localState.normalized()
        for (attempt in 0..maxRetries) {
            val get = execute(Request.Builder().url(url).get().build())
            var version = 0L
            when (get.status) {
                200 -> {
                    val remote = BridgeCrypto.json
                        .parseToJsonElement(get.body).jsonObject
                    version = (remote["version"] as? JsonPrimitive)?.content
                        ?.toLongOrNull() ?: 0L
                    val iv = (remote["iv"] as? JsonPrimitive)?.content
                        ?: error("bridge pull missing iv")
                    val ciphertext = (remote["ciphertext"] as? JsonPrimitive)?.content
                        ?: error("bridge pull missing ciphertext")
                    val remoteState = BridgeCrypto.decryptState(
                        identity, iv, ciphertext,
                    )
                    // Cross-platform winner rule (integration K),
                    // same merge the SyncViewModel applies.
                    merged = BridgeSync.mergeCrossPlatform(
                        merged, remoteState,
                    )
                }
                404 -> {
                    if (requireExisting) {
                        throw BridgeHttpException(
                            404,
                            "vault not found — check the pairing code",
                        )
                    }
                }
                else -> throw BridgeHttpException(
                    get.status, "bridge pull failed: HTTP ${get.status}",
                )
            }

            val encrypted = BridgeCrypto.encryptState(identity, merged)
            val payload = BridgeCrypto.json.encodeToString(
                buildJsonObject {
                    put("baseVersion", version)
                    put("iv", encrypted.iv)
                    put("ciphertext", encrypted.ciphertext)
                },
            )
            // Audit2 #30: honest local 413 instead of a
            // permanent opaque server rejection.
            if (payload.length > 2_900_000) {
                throw BridgeHttpException(
                    413, "sync state too large for the vault",
                )
            }
            val put = execute(
                Request.Builder()
                    .url(url)
                    .header("x-bridge-write", identity.writeToken)
                    .put(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build(),
            )
            when {
                put.status == 200 -> {
                    val body = BridgeCrypto.json
                        .parseToJsonElement(put.body).jsonObject
                    return BridgeSyncResult(
                        state = merged,
                        version = (body["version"] as? JsonPrimitive)?.content
                            ?.toLongOrNull() ?: (version + 1),
                        updatedAt = (body["updatedAt"] as? JsonPrimitive)?.content
                            .orEmpty(),
                    )
                }
                put.status == 409 && attempt < maxRetries -> continue
                else -> throw BridgeHttpException(
                    put.status, "bridge push failed: HTTP ${put.status}",
                )
            }
        }
        error("bridge sync: too many conflicts")
    }

    private data class HttpResult(val status: Int, val body: String)

    private suspend fun execute(request: Request): HttpResult =
        suspendCancellableCoroutine { continuation ->
            val call = callFactory.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        val body = runCatching {
                            BoundedBody.readString(
                                it.body, MAX_RESPONSE_BYTES,
                            ).orEmpty()
                        }.getOrElse { error ->
                            if (continuation.isActive) {
                                continuation.resumeWithException(error)
                            }
                            return
                        }
                        if (continuation.isActive) {
                            continuation.resume(HttpResult(it.code, body))
                        }
                    }
                }
            })
        }

    companion object {
        private val JSON_MEDIA_TYPE =
            "application/json; charset=utf-8".toMediaType()
        private const val MAX_RESPONSE_BYTES = 3L * 1024 * 1024
        private val defaultClient = OkHttpClient.Builder()
            // Audit2 #30: write token never follows a cross-host
            // redirect off the vault host.
            .followRedirects(false)
            .addInterceptor(
                CredentialRedirect.interceptor(sameHostOnly = true),
            )
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}

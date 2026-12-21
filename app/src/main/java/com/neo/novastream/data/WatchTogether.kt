package com.neo.novastream.data

import java.util.Base64
import com.neo.novastream.data.JsonUtil.long
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

/**
 * Watch Together (v1.2.63).
 *
 * Each member streams from their OWN account/server — the room never
 * carries credentials or stream URLs, only title identity + playback
 * state. Transport is dual: Mohammed's own Cloudflare relay
 * (watch-together-relay/cloudflare) plus MQTT over secure WebSocket
 * on a public broker as fallback and as a bridge to older app
 * versions. Every payload is AES-GCM encrypted with a key derived
 * from the room code; both transports only see a hash of the code
 * and ciphertext, never title/chat/state. Duplicate delivery across
 * the two transports is dropped by the room guard's per-member
 * sequence replay check.
 *
 * Sync design (Mohammed: NO micro speed correction):
 * host-authoritative state, shared-clock offset estimate, scheduled
 * future start/resume after pre-buffer, pause-the-room when a member
 * buffers, hard seek only on drift over 0.5s. Target ~0.5s on
 * movies/series; live is best-effort.
 *
 * Room security: the code is the shared secret (topic + AES key), so
 * anyone holding it can join — but not impersonate. Every message
 * from a current client is signed with an ephemeral EC key; a guest
 * pins the first host claim (memberId + key) and afterwards accepts
 * host-authoritative messages only from that pinned member, so a
 * guest copying the host's memberId cannot take over the room.
 * MemberIds are likewise pinned to their first-seen key, bounding
 * chat/buffering/leave spoofing. Legacy (pre-signing) clients are
 * still accepted: a legacy host pins by memberId only and can
 * upgrade to a signed pin, but same-ID spoofing stays possible in a
 * legacy room until then. Payload, string, member and rate caps
 * bound what a hostile code-holder can make a client allocate or
 * process. The first-host-claim race (a code-holder claiming host
 * before the real host's first hello/state reaches a guest) is
 * inherent to a shared-code room with no out-of-band host identity.
 */
object WatchTogether {

    @Serializable
    data class Identity(
        val title: String,
        val canonicalTitle: String,
        val year: Int? = null,
        val type: String = "VOD",
        val season: Int? = null,
        val episode: Int? = null,
        val runtimeSecs: Long = 0L,
        val imdbId: String = "",
        val aliases: List<String> = emptyList(),
    )

    @Serializable
    data class Message(
        val kind: String, // hello|state|buffering|ready|chat|reaction|leave|handover
        val memberId: String,
        val memberName: String = "",
        val isHost: Boolean = false,
        val identity: Identity? = null,
        val positionMs: Long = 0L,
        val playing: Boolean = false,
        val executeAtHostMs: Long = 0L,
        // Scheduled room pause (v1.2.161): host clock time at
        // which everyone pauses together. 0 = none/cancelled.
        // Only meaningful on host "state"; old clients ignore
        // the unknown field and simply follow the host's
        // paused state when it fires.
        val scheduledPauseAtHostMs: Long = 0L,
        val sentAtHostMs: Long = 0L,
        val seq: Long = 0L,
        val text: String = "",
        // Ephemeral EC P-256 public key (Base64 X.509) + signature
        // over the room-bound canonical message. Empty on legacy
        // clients; old clients ignore both fields (unknown keys).
        val senderKey: String = "",
        val signature: String = "",
        // Host migration: signed handover naming the successor.
        val successorMemberId: String = "",
    )

    data class Candidate(val item: StreamItem, val score: Double)

    // ---- Caps (bound hostile code-holders; legit traffic is far
    // below every one of these) ----
    const val MAX_MEMBERS = 32
    const val MAX_PLAINTEXT_BYTES = 8_192
    const val MAX_ENCRYPTED_PAYLOAD_CHARS = 12_288
    const val MAX_MQTT_PACKET_BYTES = 16_384
    const val MAX_MEMBER_NAME_CHARS = 64
    const val MAX_CHAT_CHARS = 500
    const val MAX_REACTION_CHARS = 32
    const val MAX_TITLE_CHARS = 256

    /**
     * Reconnect delay for [attempt] (0-based): 0.5s doubling to a
     * 15s cap, jittered by [jitterFraction] in [0,1) to 75-125% of
     * the base. Fast first retry recovers brief blips almost
     * instantly; the cap + jitter stop every member of a room (and
     * both transports) retrying in lockstep against the relay, and
     * a returning network is picked up within 15s worst case even
     * without the network-change fast path.
     */
    fun reconnectBackoffMs(attempt: Int, jitterFraction: Double): Long {
        val base = minOf(15_000L, 500L shl minOf(attempt.coerceAtLeast(0), 5))
        val factor = 0.75 + 0.5 * jitterFraction.coerceIn(0.0, 0.999)
        return (base * factor).toLong().coerceAtLeast(250L)
    }
    const val MAX_ALIASES = 8

    private val codeAlphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    /** Normalized length of codes minted now (12 chars, ~59 bits). */
    const val ROOM_CODE_LENGTH = 12

    /** Normalized length of pre-hardening codes, still joinable. */
    const val LEGACY_ROOM_CODE_LENGTH = 8

    /**
     * New room code: 12 chars from a 31-symbol unambiguous alphabet
     * (~59 bits, SecureRandom), grouped 4-4-4 for reading aloud.
     * Topic/key derivation is unchanged, so an old app can join a
     * new long code and a new app can join an old 8-char code.
     */
    fun newRoomCode(random: SecureRandom = SecureRandom()): String {
        fun part(): String = (1..4).map {
            codeAlphabet[random.nextInt(codeAlphabet.length)]
        }.joinToString("")
        return part() + "-" + part() + "-" + part()
    }

    fun normalizeCode(code: String): String =
        code.uppercase().filter { it.isLetterOrDigit() }

    /**
     * True for a code this app will join: a current 12-char code or
     * a legacy 8-char code, alphabet characters only. Anything else
     * (truncated paste, wrong length, confusable characters the
     * alphabet never mints) is rejected instead of silently joining
     * an empty room.
     */
    fun isJoinableRoomCode(code: String): Boolean {
        val normalized = normalizeCode(code)
        return (normalized.length == ROOM_CODE_LENGTH ||
            normalized.length == LEGACY_ROOM_CODE_LENGTH) &&
            normalized.all { it in codeAlphabet }
    }

    /** SHA-256 room identifier shared by both transports. The room
     * code itself never leaves the device. */
    fun roomHash(code: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(("streamora-wt-topic:" + normalizeCode(code))
                .toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun topicFor(code: String): String = "streamora/wt/" + roomHash(code)

    /** Mohammed's Cloudflare relay (Worker + Durable Object room). */
    const val CLOUDFLARE_RELAY_HOST =
        "streamora-watch.dealhunt-gdh.workers.dev"

    fun cloudflareRoomUrl(code: String): String =
        "wss://$CLOUDFLARE_RELAY_HOST/v1/room/" + roomHash(code)

    private fun keyFor(code: String): SecretKeySpec {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(("streamora-wt-key:" + normalizeCode(code))
                .toByteArray(Charsets.UTF_8))
        return SecretKeySpec(digest, "AES")
    }

    fun encrypt(code: String, plaintext: String): String {
        require(
            plaintext.toByteArray(Charsets.UTF_8).size <=
                MAX_PLAINTEXT_BYTES
        ) { "Watch Together payload too large" }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyFor(code), GCMParameterSpec(128, iv))
        val body = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(iv + body)
    }

    fun decrypt(code: String, payload: String): String? = runCatching {
        if (payload.length > MAX_ENCRYPTED_PAYLOAD_CHARS) return null
        val raw = Base64.getDecoder().decode(payload)
        // iv (12) + GCM tag (16) + bounded plaintext.
        if (raw.size < 28 || raw.size > MAX_PLAINTEXT_BYTES + 28) {
            return null
        }
        val iv = raw.copyOfRange(0, 12)
        val body = raw.copyOfRange(12, raw.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keyFor(code), GCMParameterSpec(128, iv))
        String(cipher.doFinal(body), Charsets.UTF_8)
    }.getOrNull()

    fun encodeMessage(message: Message): String =
        JsonUtil.json.encodeToString(message)

    fun decodeMessage(text: String): Message? {
        if (text.length > MAX_PLAINTEXT_BYTES) return null
        val message = runCatching {
            JsonUtil.json.decodeFromString<Message>(text)
        }.getOrNull() ?: return null
        return message.takeIf { validateMessage(it) }
    }

    private val messageKinds = setOf(
        "hello", "state", "buffering", "ready", "chat", "reaction",
        "leave", "handover",
    )
    private val identityTypes = setOf("VOD", "SERIES", "LIVE")
    private const val MAX_POSITION_MS = 7L * 24 * 60 * 60 * 1000
    private const val MAX_RUNTIME_SECS = 7L * 24 * 60 * 60
    private const val MAX_TIMESTAMP_MS = 9_999_999_999_999L

    /** Longest scheduled-pause horizon (UI offers up to 30 min). */
    const val MAX_SCHEDULED_PAUSE_MS = 60L * 60 * 1000

    /**
     * Structural caps for an inbound message: known kind, bounded
     * strings/aliases, sane numbers. Rejects rather than truncates,
     * so a signed message is verified exactly as sent. Authority
     * (who may claim host, key pinning, replay, rate) is the room
     * guard's job, not this function's.
     */
    fun validateMessage(message: Message): Boolean {
        if (message.kind !in messageKinds) return false
        if (message.memberId.length !in 1..64 ||
            !message.memberId.all {
                it.isLetterOrDigit() || it == '-' || it == '_'
            }
        ) {
            return false
        }
        if (message.successorMemberId.length > 64 ||
            !message.successorMemberId.all {
                it.isLetterOrDigit() || it == '-' || it == '_'
            }
        ) {
            return false
        }
        if (message.kind == "handover" &&
            (message.successorMemberId.isBlank() || !message.isHost)
        ) {
            return false
        }
        if (message.memberName.length > MAX_MEMBER_NAME_CHARS) {
            return false
        }
        val textCap = if (message.kind == "reaction") {
            MAX_REACTION_CHARS
        } else {
            MAX_CHAT_CHARS
        }
        if (message.text.length > textCap) return false
        if ((message.kind == "chat" || message.kind == "reaction") &&
            message.text.isBlank()
        ) {
            return false
        }
        // Signed (both fields) or legacy (neither); never half-signed.
        if (message.senderKey.isEmpty() != message.signature.isEmpty()) {
            return false
        }
        if (message.senderKey.length > 160 ||
            message.signature.length > 160
        ) {
            return false
        }
        if (message.positionMs !in 0..MAX_POSITION_MS) return false
        if (message.seq !in 0..MAX_TIMESTAMP_MS) return false
        if (message.sentAtHostMs !in 0..MAX_TIMESTAMP_MS ||
            message.executeAtHostMs !in 0..MAX_TIMESTAMP_MS
        ) {
            return false
        }
        if (message.sentAtHostMs > 0 && message.executeAtHostMs > 0) {
            // Scheduled resume is +1.5s; allow generous skew in the
            // delta only (absolute clock skew stays tolerated).
            val delta = message.executeAtHostMs - message.sentAtHostMs
            if (delta !in -5_000L..10_000L) return false
        }
        if (message.scheduledPauseAtHostMs !in 0..MAX_TIMESTAMP_MS) {
            return false
        }
        if (message.scheduledPauseAtHostMs > 0 &&
            message.sentAtHostMs > 0
        ) {
            // Longest schedule the UI offers is 60 min; bound the
            // delta so a hostile host cannot park a pause days
            // out (absolute clock skew stays tolerated).
            val delta =
                message.scheduledPauseAtHostMs - message.sentAtHostMs
            if (delta !in -5_000L..MAX_SCHEDULED_PAUSE_MS) return false
        }
        val identity = message.identity
        if (message.kind == "state" &&
            (identity == null ||
                (identity.title.isBlank() &&
                    identity.canonicalTitle.isBlank()))
        ) {
            return false
        }
        if (identity != null) {
            if (identity.title.length > MAX_TITLE_CHARS ||
                identity.canonicalTitle.length > MAX_TITLE_CHARS ||
                identity.imdbId.length > 32 ||
                identity.type !in identityTypes ||
                identity.aliases.size > MAX_ALIASES ||
                identity.aliases.any { it.length > MAX_TITLE_CHARS }
            ) {
                return false
            }
            if (identity.year != null && identity.year !in 1900..2100) {
                return false
            }
            if (identity.season != null &&
                identity.season !in 0..10_000
            ) {
                return false
            }
            if (identity.episode != null &&
                identity.episode !in 0..10_000
            ) {
                return false
            }
            if (identity.runtimeSecs !in 0..MAX_RUNTIME_SECS) {
                return false
            }
        }
        return true
    }

    /** Strip control characters (chat-line/name spoofing), trim, cap. */
    fun cleanText(value: String, maxChars: Int): String {
        val cleaned = value.filter { !it.isISOControl() }.trim()
        if (cleaned.length <= maxChars) return cleaned
        var cut = cleaned.take(maxChars)
        if (cut.isNotEmpty() && cut.last().isHighSurrogate()) {
            cut = cut.dropLast(1)
        }
        return cut
    }

    /**
     * Bound an outbound message before signing/encrypting, so this
     * client never emits anything its own inbound caps would reject
     * (long chat, long profile name, oversized title metadata).
     */
    fun sanitizeOutbound(message: Message): Message = message.copy(
        memberName = cleanText(message.memberName, MAX_MEMBER_NAME_CHARS),
        text = cleanText(
            message.text,
            if (message.kind == "reaction") {
                MAX_REACTION_CHARS
            } else {
                MAX_CHAT_CHARS
            },
        ),
        identity = message.identity?.let { identity ->
            identity.copy(
                title = cleanText(identity.title, MAX_TITLE_CHARS),
                canonicalTitle = cleanText(
                    identity.canonicalTitle, MAX_TITLE_CHARS,
                ),
                year = identity.year?.takeIf { it in 1900..2100 },
                type = identity.type.takeIf { it in identityTypes }
                    ?: "VOD",
                season = identity.season?.takeIf { it in 0..10_000 },
                episode = identity.episode?.takeIf { it in 0..10_000 },
                runtimeSecs = identity.runtimeSecs
                    .coerceIn(0L, MAX_RUNTIME_SECS),
                imdbId = cleanText(identity.imdbId, 32),
                aliases = identity.aliases
                    .map { cleanText(it, MAX_TITLE_CHARS) }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(MAX_ALIASES),
            )
        },
        positionMs = message.positionMs.coerceIn(0L, MAX_POSITION_MS),
        scheduledPauseAtHostMs = if (
            message.kind == "state" && message.isHost &&
            message.scheduledPauseAtHostMs > 0
        ) {
            val sentAt = if (message.sentAtHostMs > 0) {
                message.sentAtHostMs
            } else {
                System.currentTimeMillis()
            }
            message.scheduledPauseAtHostMs.coerceIn(
                sentAt, sentAt + MAX_SCHEDULED_PAUSE_MS,
            )
        } else {
            0L
        },
        senderKey = "",
        signature = "",
    )

    // ---- Message signing (host/member pinning) ----

    /** Ephemeral per-process EC P-256 keypair for signing messages. */
    fun newSigningKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(
            ECGenParameterSpec("secp256r1"), SecureRandom(),
        )
        return generator.generateKeyPair()
    }

    fun senderKeyOf(keyPair: KeyPair): String =
        Base64.getEncoder().encodeToString(keyPair.public.encoded)

    /**
     * Sign [message] bound to this room's code, so a signed message
     * captured in one room cannot be replayed into another room
     * where the same member/key is pinned.
     */
    fun signMessage(
        code: String,
        message: Message,
        keyPair: KeyPair,
    ): Message {
        val unsigned = message.copy(
            senderKey = senderKeyOf(keyPair), signature = "",
        )
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(keyPair.private, SecureRandom())
        signer.update(signingBytes(code, unsigned))
        return unsigned.copy(
            signature = Base64.getEncoder()
                .encodeToString(signer.sign()),
        )
    }

    /** True only for a validly signed message for this room. */
    fun verifyMessage(code: String, message: Message): Boolean =
        runCatching {
            if (message.senderKey.isEmpty() ||
                message.signature.isEmpty()
            ) {
                return false
            }
            val keyBytes = Base64.getDecoder().decode(message.senderKey)
            if (keyBytes.size !in 80..128) return false
            val publicKey = KeyFactory.getInstance("EC")
                .generatePublic(X509EncodedKeySpec(keyBytes))
            // Only the curve this app mints (secp256r1), whatever
            // X.509 encoding the platform produced for it.
            val ecKey = publicKey as? java.security.interfaces
                .ECPublicKey ?: return false
            val expected = java.security.AlgorithmParameters
                .getInstance("EC").apply {
                    init(ECGenParameterSpec("secp256r1"))
                }.getParameterSpec(
                    java.security.spec.ECParameterSpec::class.java,
                )
            if (ecKey.params.curve != expected.curve ||
                ecKey.params.order != expected.order ||
                ecKey.params.generator != expected.generator
            ) {
                return false
            }
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey)
            verifier.update(
                signingBytes(code, message.copy(signature = "")),
            )
            verifier.verify(
                Base64.getDecoder().decode(message.signature),
            )
        }.getOrDefault(false)

    private fun signingBytes(code: String, message: Message): ByteArray =
        ("streamora-wt-msg-v1:" + normalizeCode(code) + "\n" +
            encodeMessage(message)).toByteArray(Charsets.UTF_8)

    // ---- Cross-server title matching ----

    /**
     * Rank joiner-catalog candidates for the host identity. Normalized
     * + fuzzy matching (Arabic names fold through personKey/titleKey),
     * year/type agreement boosts, quality dedupe prefers FHD, never
     * 4K when a lighter copy exists. Ambiguous results are returned
     * for user confirmation instead of silently picking.
     */
    fun matchCandidates(
        identity: Identity,
        catalog: Catalog,
        hideAdult: Boolean,
        limit: Int = 6,
        hiddenKeys: Set<String> = emptySet(),
    ): List<Candidate> {
        val pool = when (identity.type) {
            "SERIES" -> catalog.series
            "LIVE" -> catalog.live
            else -> catalog.vod
        }
        val queries = (listOf(identity.canonicalTitle, identity.title) +
            identity.aliases).filter { it.isNotBlank() }.distinct()
        val scored = ArrayList<Candidate>()
        for (item in pool) {
            if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) continue
            // Canonical identity first: exact IMDb match wins
            // outright (Arabic/English names irrelevant); a
            // provably different IMDb id is a remake, never a match.
            val itemImdb = CanonicalId.imdbId(item.canonicalId)
                ?: ImdbRatings.imdbIdFor(item)
            if (identity.imdbId.isNotBlank() && itemImdb != null) {
                if (itemImdb == identity.imdbId) {
                    scored.add(Candidate(item, 200.0))
                }
                continue
            }
            var best = 0.0
            for (query in queries) {
                val score = CatalogQuery.smartMatchScore(query, item.name) ?: 0.0
                if (score > best) best = score
                if (CatalogQuery.titleKey(query) ==
                    CatalogQuery.titleKey(item.name) &&
                    CatalogQuery.titleKey(query).isNotBlank()
                ) {
                    best = maxOf(best, 100.0)
                }
            }
            if (best < 55.0) continue
            val itemYear = CatalogQuery.yearOf(item)
            if (identity.year != null && itemYear != null) {
                best += if (itemYear == identity.year) 12.0 else -18.0
            }
            if (identity.runtimeSecs > 0 && item.durationSecs > 0) {
                val diff = kotlin.math.abs(
                    identity.runtimeSecs - item.durationSecs
                )
                if (diff <= 180) best += 6.0 else if (diff > 900) best -= 8.0
            }
            scored.add(Candidate(item, best))
        }
        // Dedupe same title copies, preferring FHD (never 4K if lighter).
        val byTitle = LinkedHashMap<String, Candidate>()
        for (candidate in scored.sortedByDescending { it.score }) {
            val key = CatalogQuery.titleKey(candidate.item.name)
                .ifBlank { candidate.item.id }
            val existing = byTitle[key]
            if (existing == null ||
                SmartCollections.qualityRank(candidate.item.name) <
                SmartCollections.qualityRank(existing.item.name)
            ) {
                byTitle[key] = candidate
            }
        }
        return byTitle.values.sortedByDescending { it.score }.take(limit)
    }

    /** True when the top match is clear enough to auto-pick. */
    fun isUnambiguous(candidates: List<Candidate>): Boolean {
        if (candidates.isEmpty()) return false
        if (candidates.size == 1) return candidates[0].score >= 80.0
        return candidates[0].score >= 95.0 &&
            candidates[0].score - candidates[1].score >= 15.0
    }

    // ---- Sync decisions (pure, unit-tested; no speed correction) ----

    enum class SyncAction { NONE, PAUSE, SCHEDULED_RESUME, HARD_SEEK }

    /**
     * Decide what a guest does with a host state. [hostPositionMs] is
     * the host position at [executeAtLocalMs]; guest seeks to the
     * position the host will be at when the scheduled resume fires,
     * pre-buffers paused, then plays — no playback-speed changes ever.
     */
    fun syncDecision(
        guestPositionMs: Long,
        guestPlaying: Boolean,
        hostPositionMs: Long,
        hostPlaying: Boolean,
    ): SyncAction {
        if (!hostPlaying) {
            return if (guestPlaying) SyncAction.PAUSE else SyncAction.NONE
        }
        val drift = kotlin.math.abs(guestPositionMs - hostPositionMs)
        return when {
            !guestPlaying -> SyncAction.SCHEDULED_RESUME
            drift > 500L -> SyncAction.HARD_SEEK
            else -> SyncAction.NONE
        }
    }

    /**
     * Stable identity of what the host is watching, for guest
     * auto-switch dedupe: one switch attempt per distinct title /
     * episode, never a retry storm on every 2s host state.
     */
    fun identityKey(identity: Identity): String =
        identity.type + "|" +
            CatalogQuery.titleKey(
                identity.canonicalTitle.ifBlank { identity.title }
            ) + "|" + (identity.season ?: -1) + "|" +
            (identity.episode ?: -1)

    /**
     * True when [guest] is already watching what [host] is: same
     * type, same season/episode, and titles matching under
     * normalization (Arabic/Latin folding via titleKey, aliases
     * included). Anything else means the host moved and the guest
     * must switch title/episode — syncing position across
     * different titles is never correct.
     */
    fun sameTitle(guest: Identity, host: Identity): Boolean {
        if (guest.type != host.type) return false
        if (guest.season != host.season || guest.episode != host.episode) {
            return false
        }
        if (guest.imdbId.isNotBlank() && host.imdbId.isNotBlank()) {
            return guest.imdbId == host.imdbId
        }
        fun keys(id: Identity): Set<String> =
            (listOf(id.canonicalTitle, id.title) + id.aliases)
                .map { CatalogQuery.titleKey(it) }
                .filter { it.isNotBlank() }
                .toSet()
        val guestKeys = keys(guest)
        val hostKeys = keys(host)
        if (guestKeys.isEmpty() || hostKeys.isEmpty()) return false
        return guestKeys.intersect(hostKeys).isNotEmpty()
    }

    enum class GuestSwitch { NONE, SWITCH, ALREADY_TRIED }

    /**
     * Guest auto-switch decision for a host state. SWITCH only
     * when the host is on a different title/episode and this exact
     * identity has not been attempted yet (a failed/ambiguous
     * match must not re-resolve every 2s; the guest is told once).
     */
    fun guestSwitchDecision(
        guest: Identity,
        host: Identity?,
        attemptedIdentityKeys: Set<String>,
    ): GuestSwitch {
        if (host == null || sameTitle(guest, host)) return GuestSwitch.NONE
        return if (identityKey(host) in attemptedIdentityKeys) {
            GuestSwitch.ALREADY_TRIED
        } else {
            GuestSwitch.SWITCH
        }
    }

    /**
     * Where the host will be at [nowLocalMs], given its state was
     * stamped for [executeAtLocalMs] (already clock-offset
     * corrected). Projecting forward removes message-transit lag
     * from the drift the guest hard-seeks on, keeping the ~0.5s
     * target honest. Capped so a stale state cannot project the
     * guest minutes ahead. No speed correction, ever.
     */
    fun projectedHostPosition(
        hostPositionMs: Long,
        hostPlaying: Boolean,
        executeAtLocalMs: Long,
        nowLocalMs: Long,
    ): Long {
        if (!hostPlaying) return hostPositionMs.coerceAtLeast(0L)
        val elapsed = (nowLocalMs - executeAtLocalMs).coerceIn(0L, 5_000L)
        return (hostPositionMs + elapsed).coerceAtLeast(0L)
    }

    /** Guest seek target for a resume scheduled [delayMs] ahead. */
    fun scheduledSeekTarget(hostPositionMs: Long, delayMs: Long): Long =
        hostPositionMs + delayMs.coerceAtLeast(0L)
}


/**
 * Token-bucket rate limiter (pure + unit-tested). Used globally on
 * inbound MQTT publishes (before decrypt/verify, bounding CPU), per
 * member in the room guard, and on outbound chat/reactions. Legit
 * traffic — host state every 2s, human chat/reactions, buffering
 * transitions — sits far below these rates.
 */
class WatchTogetherRateLimiter(
    private val burst: Int,
    private val refillPerSecond: Double,
) {
    private var tokens = burst.toDouble()
    private var lastMs: Long? = null

    @Synchronized
    fun tryAcquire(nowMs: Long): Boolean {
        val last = lastMs
        if (last == null) {
            lastMs = nowMs
        } else if (nowMs > last) {
            tokens = minOf(
                burst.toDouble(),
                tokens + (nowMs - last) / 1000.0 * refillPerSecond,
            )
            lastMs = nowMs
        }
        if (tokens < 1.0) return false
        tokens -= 1.0
        return true
    }
}

/**
 * Room authority guard: decides which remote messages a session may
 * act on. This is where host pinning lives.
 *
 * Guest side: the first host claim (hello/state with isHost) pins
 * that memberId — and, for signed clients, its EC key. Afterwards
 * host-authoritative messages (state, host hello, host chat) are
 * accepted only from the pinned member with a valid signature;
 * another member claiming host, the pinned ID with a different key,
 * and unsigned downgrades of a signed pin are all dropped. A member
 * who joined as a guest can never upgrade themselves to host. A
 * legacy unsigned host pins by ID only (same-ID spoofing remains
 * possible until that host sends a signed message and the pin
 * upgrades; after upgrade unsigned is rejected).
 *
 * Host side: remote state / host claims are always dropped — the
 * local host is the only authority in its own room.
 *
 * Every memberId is also pinned to its first-seen key, so
 * buffering/ready/chat/leave cannot be spoofed for a member who has
 * already been seen signed. Per-member sequence numbers reject
 * replays of captured signed messages, a per-member token bucket
 * caps message rate, and the member table is capped. Accepted
 * messages are normalized (isHost/identity/text/position only where
 * they are authoritative, display name pinned to first sight) so
 * downstream UI cannot be fooled by fields on the wrong kind.
 */
class WatchTogetherRoomGuard(
    selfIsHost: Boolean,
    private val selfMemberId: String,
    private val roomCode: String,
    private val maxMembers: Int = WatchTogether.MAX_MEMBERS,
) {
    data class Accepted(
        val message: WatchTogether.Message,
        val isNewMember: Boolean,
        val establishedHost: Boolean,
    )

    private enum class Role { UNKNOWN, GUEST, HOST }

    // memberId -> senderKey; "" means a legacy unsigned member.
    private val pins = HashMap<String, String>()
    private val roles = HashMap<String, Role>()
    private val names = HashMap<String, String>()
    private val lastSeq = HashMap<String, Long>()
    private val limiters = HashMap<String, WatchTogetherRateLimiter>()

    var pinnedHostMemberId: String? = null
        private set

    var selfIsHost: Boolean = selfIsHost
        private set

    /** Promote self after a signed handover / host-leave election. */
    @Synchronized
    fun becomeHost() {
        selfIsHost = true
        pinnedHostMemberId = selfMemberId
        roles[selfMemberId] = Role.HOST
    }

    /** Deterministic successor: smallest known member id. */
    fun electSuccessor(candidates: Collection<String>): String? =
        candidates.filter { it.isNotBlank() }.minOrNull()

    /** Re-pin host after handover/election (known signed guest). */
    @Synchronized
    fun repinHost(memberId: String): Boolean {
        if (memberId == selfMemberId) { becomeHost(); return true }
        if (pins[memberId].isNullOrEmpty()) return false
        pinnedHostMemberId = memberId
        roles[memberId] = Role.HOST
        return true
    }

    /** Known members including self (host establishment may exceed
     * the cap by one so a Sybil-filled room cannot lock the host out). */
    val memberCount: Int
        @Synchronized get() = pins.size + 1

    /** Free a departed guest's slot; pinned host pin is retained
     *  so nobody can re-claim host after the host leaves. */
    @Synchronized
    fun forget(memberId: String) {
        if (memberId == pinnedHostMemberId) {
            limiters.remove(memberId)
            return
        }
        pins.remove(memberId)
        roles.remove(memberId)
        names.remove(memberId)
        lastSeq.remove(memberId)
        limiters.remove(memberId)
    }

    @Synchronized
    fun accept(
        raw: WatchTogether.Message,
        nowMs: Long = System.currentTimeMillis(),
    ): Accepted? {
        if (!WatchTogether.validateMessage(raw)) return null
        if (raw.memberId == selfMemberId) return null

        val signed = raw.senderKey.isNotEmpty()
        val existingPin = pins[raw.memberId]
        val isNewMember = existingPin == null
        if (existingPin != null && existingPin.isNotEmpty()) {
            // Signed pin: only that key, only signed. Checked before
            // signature verification so spoofs cost no crypto.
            if (!signed || raw.senderKey != existingPin) return null
        }
        if (signed && !WatchTogether.verifyMessage(roomCode, raw)) {
            return null
        }

        // Legacy sunset: host authority (hello/state/handover)
        // must be signed; unsigned legacy hosts are rejected.
        if (raw.isHost && (raw.kind == "hello" || raw.kind == "state" ||
                raw.kind == "handover") && !signed
        ) {
            return null
        }
        if (raw.kind == "handover") {
            if (selfIsHost || raw.memberId != pinnedHostMemberId) {
                return null
            }
            val successor = raw.successorMemberId
            if (successor == raw.memberId) return null
            if (successor != selfMemberId &&
                pins[successor].isNullOrEmpty()
            ) {
                return null
            }
        }
        val hostClaim = raw.isHost &&
            (raw.kind == "hello" || raw.kind == "state")
        var establishingHost = false
        if (selfIsHost) {
            // Nobody else is host in our room; state is ours alone.
            if (raw.kind == "state" || hostClaim) return null
        } else if (raw.kind == "state" || hostClaim) {
            // State is host-authoritative and must claim host.
            if (!raw.isHost) return null
            val pinned = pinnedHostMemberId
            if (pinned == null) {
                // A member already seen as a guest cannot promote
                // themselves; the host's first message claims host.
                if (roles[raw.memberId] == Role.GUEST) return null
                establishingHost = true
            } else if (raw.memberId != pinned) {
                return null
            }
        } else if (raw.isHost && raw.memberId != pinnedHostMemberId) {
            // Host-flagged chat/reaction/etc. only from the pinned
            // host (before pinning, host chat is dropped rather
            // than letting a guest chat as "Host"; the next host
            // state/hello establishes the pin).
            return null
        }
        if (!selfIsHost && raw.kind == "hello" && !raw.isHost &&
            raw.memberId == pinnedHostMemberId
        ) {
            return null // pinned host re-joining as guest: downgrade
        }

        if (isNewMember && !establishingHost &&
            pins.size + 1 >= maxMembers
        ) {
            return null
        }

        // Replay: signed messages must carry a positive monotonic
        // seq; only legacy unsigned seq=0 is exempt.
        if (signed && raw.seq <= 0L) return null
        if (raw.seq > 0 && raw.seq <= (lastSeq[raw.memberId] ?: 0L)) {
            return null
        }

        val limiter = limiters.getOrPut(raw.memberId) {
            WatchTogetherRateLimiter(burst = 24, refillPerSecond = 8.0)
        }
        if (!limiter.tryAcquire(nowMs)) return null

        // All checks passed: mutate pins/role/name/seq.
        if (isNewMember) {
            pins[raw.memberId] = raw.senderKey
        } else if (existingPin.isNullOrEmpty() && signed) {
            pins[raw.memberId] = raw.senderKey // legacy -> signed upgrade
        }
        if (establishingHost) {
            pinnedHostMemberId = raw.memberId
            roles[raw.memberId] = Role.HOST
        } else if (!raw.isHost && roles[raw.memberId] != Role.HOST) {
            // Any accepted non-host message marks a guest, so a
            // chat-first member cannot later claim host.
            roles[raw.memberId] = Role.GUEST
        }
        if (raw.kind == "handover") {
            // Old host steps down; successor (maybe self) is host.
            roles[raw.memberId] = Role.GUEST
            if (raw.successorMemberId == selfMemberId) {
                becomeHost()
            } else {
                pinnedHostMemberId = raw.successorMemberId
                roles[raw.successorMemberId] = Role.HOST
            }
        }
        if (raw.seq > 0) lastSeq[raw.memberId] = raw.seq
        val cleanName = WatchTogether.cleanText(
            raw.memberName, WatchTogether.MAX_MEMBER_NAME_CHARS,
        )
        if (cleanName.isNotBlank() && raw.memberId !in names) {
            names[raw.memberId] = cleanName
        }
        val hostSender = raw.kind == "handover" ||
            (!selfIsHost && pinnedHostMemberId == raw.memberId)
        val displayName = names[raw.memberId]
            ?: if (hostSender) "Host" else "Guest"
        val normalized = raw.copy(
            memberName = displayName,
            isHost = hostSender,
            identity = if (hostSender &&
                (raw.kind == "hello" || raw.kind == "state")
            ) {
                raw.identity?.let { identity ->
                    identity.copy(
                        title = WatchTogether.cleanText(
                            identity.title,
                            WatchTogether.MAX_TITLE_CHARS,
                        ),
                        canonicalTitle = WatchTogether.cleanText(
                            identity.canonicalTitle,
                            WatchTogether.MAX_TITLE_CHARS,
                        ),
                        aliases = identity.aliases.map {
                            WatchTogether.cleanText(
                                it, WatchTogether.MAX_TITLE_CHARS,
                            )
                        },
                    )
                }
            } else {
                null
            },
            positionMs = if (raw.kind == "state") raw.positionMs else 0L,
            playing = raw.kind == "state" && raw.playing,
            executeAtHostMs = if (raw.kind == "state") {
                raw.executeAtHostMs
            } else {
                0L
            },
            // Scheduled pause is host-authoritative state only;
            // a guest (or chat/hello) carrying one is zeroed.
            scheduledPauseAtHostMs = if (
                hostSender && raw.kind == "state"
            ) {
                raw.scheduledPauseAtHostMs
            } else {
                0L
            },
            successorMemberId = if (raw.kind == "handover") {
                raw.successorMemberId
            } else {
                ""
            },
            text = if (raw.kind == "chat" || raw.kind == "reaction") {
                WatchTogether.cleanText(
                    raw.text,
                    if (raw.kind == "reaction") {
                        WatchTogether.MAX_REACTION_CHARS
                    } else {
                        WatchTogether.MAX_CHAT_CHARS
                    },
                )
            } else {
                ""
            },
        )
        return Accepted(normalized, isNewMember, establishingHost)
    }
}

/**
 * Coalesce/fragment-safe MQTT packet framer (v1.2.65): WebSocket
 * frames do NOT align with MQTT packets — one frame may carry several
 * packets or half of one. Feed raw bytes, get complete packets out.
 * Pure + unit-tested.
 */
class MqttPacketFramer(
    private val maxPacketBytes: Int =
        WatchTogether.MAX_MQTT_PACKET_BYTES,
) {
    private var buffer = ByteArray(0)

    /**
     * True once the stream declared an oversized/malformed packet.
     * The byte stream can no longer be trusted to resynchronize, so
     * the client must reconnect; further feeds are ignored until
     * [reset]. This bounds memory: a hostile publisher on the topic
     * cannot make the client buffer an unbounded "packet".
     */
    var isBroken: Boolean = false
        private set

    @Synchronized
    fun feed(data: ByteArray): List<ByteArray> {
        if (isBroken) return emptyList()
        val packets = ArrayList<ByteArray>()
        var offset = 0
        // Append in slices and extract as we go, so one huge
        // WebSocket frame never becomes one huge buffer.
        while (offset < data.size) {
            val slice = minOf(4096, data.size - offset)
            buffer += data.copyOfRange(offset, offset + slice)
            offset += slice
            while (true) {
                val packet = nextPacket() ?: break
                packets.add(packet)
                if (packets.size > MAX_PACKETS_PER_FEED) {
                    breakStream()
                    return packets
                }
            }
            if (isBroken) return packets
            if (buffer.size > maxPacketBytes + 4096) {
                breakStream()
                return packets
            }
        }
        return packets
    }

    private fun breakStream() {
        isBroken = true
        buffer = ByteArray(0)
    }

    private fun nextPacket(): ByteArray? {
        if (buffer.size < 2) return null
        var index = 1
        var multiplier = 1L
        var remaining = 0L
        var lengthBytes = 0
        while (true) {
            if (index >= buffer.size) return null // length incomplete
            val digit = buffer[index++].toInt() and 0xFF
            lengthBytes++
            remaining += (digit and 0x7F) * multiplier
            multiplier *= 128
            if (digit and 0x80 == 0) break
            if (lengthBytes == 4) {
                // Remaining-length is at most 4 bytes in MQTT.
                breakStream()
                return null
            }
        }
        val total = index + remaining
        if (total > maxPacketBytes) {
            breakStream()
            return null
        }
        if (buffer.size < total) return null // body incomplete
        val packet = buffer.copyOfRange(0, total.toInt())
        buffer = buffer.copyOfRange(total.toInt(), buffer.size)
        return packet
    }

    @Synchronized
    fun reset() {
        buffer = ByteArray(0)
        isBroken = false
    }

    private companion object {
        const val MAX_PACKETS_PER_FEED = 256
    }
}

/**
 * Outbound publish queue gated on CONNACK (v1.2.65): messages created
 * before the broker acknowledges CONNECT (hello/state fired from
 * composition effects) are queued and flushed in order after
 * subscribe, instead of hitting the broker early and getting the
 * connection dropped ("Broken pipe"). A newer queued state replaces
 * an older queued state so reconnects don't replay stale positions.
 * Pure + unit-tested.
 */
class MqttPublishQueue(
    private val maxSize: Int = 64,
    private val maxBytes: Int = 256 * 1024,
) {
    // kind, packet, enqueuedAtMs. Ephemeral kinds (chat, reaction,
    // buffering, ready, leave) expire instead of replaying minutes
    // later after a long outage; hello/state always survive (state
    // is replaced by newer state, hello re-pins identity).
    private val queue = ArrayDeque<Triple<String, ByteArray, Long>>()
    private var totalBytes = 0

    @Synchronized
    fun enqueue(
        kind: String,
        packet: ByteArray,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (packet.size > WatchTogether.MAX_MQTT_PACKET_BYTES ||
            packet.size > maxBytes
        ) {
            return
        }
        if (kind == "state" || kind == "hello") {
            val iterator = queue.iterator()
            while (iterator.hasNext()) {
                val queued = iterator.next()
                if (queued.first == kind) {
                    totalBytes -= queued.second.size
                    iterator.remove()
                }
            }
        }
        while (queue.isNotEmpty() &&
            (queue.size >= maxSize ||
                totalBytes + packet.size > maxBytes)
        ) {
            totalBytes -= queue.removeFirst().second.size
        }
        queue.addLast(Triple(kind, packet, nowMs))
        totalBytes += packet.size
    }

    @Synchronized
    fun drain(
        nowMs: Long = System.currentTimeMillis(),
    ): List<ByteArray> = drainEntries(nowMs).map { it.second }

    @Synchronized
    fun drainEntries(
        nowMs: Long = System.currentTimeMillis(),
    ): List<Pair<String, ByteArray>> {
        val out = queue.filter { (kind, _, enqueuedAtMs) ->
            kind == "hello" || kind == "state" ||
                nowMs - enqueuedAtMs <= EPHEMERAL_TTL_MS
        }.map { it.first to it.second }
        queue.clear()
        totalBytes = 0
        return out
    }

    private companion object {
        const val EPHEMERAL_TTL_MS = 45_000L
    }

    @Synchronized fun size(): Int = queue.size
    @Synchronized fun byteSize(): Int = totalBytes

    @Synchronized
    fun clear() {
        queue.clear()
        totalBytes = 0
    }
}

/**
 * Dual-transport Watch Together client.
 *
 * Primary: Mohammed's Cloudflare relay — one secure WebSocket text
 * frame per encrypted payload, room addressed by code hash only.
 * Fallback/bridge: minimal MQTT 3.1.1 QoS0 over secure WebSocket
 * (OkHttp), kept so a Cloudflare outage cannot strand a room and
 * older app versions (MQTT-only) still meet newer ones. Both
 * transports reconnect independently with backoff and queue
 * publishes until their handshake completes; the session re-hellos
 * on every aggregate Connected status. Friendly status text only —
 * never a raw exception like "Broken pipe".
 */
class WatchTogetherClient(
    private val code: String,
    val memberId: String,
    private val onMessage: (WatchTogether.Message) -> Unit,
    private val onStatus: (String) -> Unit,
    private val signingKeyPair: KeyPair =
        WatchTogether.newSigningKeyPair(),
) {
    private val expectedTopic = WatchTogether.topicFor(code)
    // Bounds decrypt/verify CPU under a publish flood on the topic;
    // excess packets are dropped (host state re-sends every 2s).
    private val mqttInboundLimiter =
        WatchTogetherRateLimiter(burst = 90, refillPerSecond = 40.0)
    private val cloudflareInboundLimiter =
        WatchTogetherRateLimiter(burst = 90, refillPerSecond = 40.0)
    // Outbound chat/reaction spam cap; hello/state/buffering/ready/
    // leave are never rate-dropped (sync correctness first).
    private val outboundChatLimiter =
        WatchTogetherRateLimiter(burst = 10, refillPerSecond = 5.0)
    private val lock = Any()
    private var mqttSocket: WebSocket? = null
    @Volatile private var mqttConnected = false
    @Volatile private var mqttFlushing = false
    @Volatile private var stopped = false
    private var packetId = 1
    private var mqttGeneration = 0
    private var mqttReconnectAttempt = 0
    private val framer = MqttPacketFramer()
    private val mqttPublishQueue = MqttPublishQueue()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var mqttPingJob: Job? = null
    private var mqttReconnectJob: Job? = null
    private var cloudflareSocket: WebSocket? = null
    @Volatile private var cloudflareConnected = false
    @Volatile private var cloudflareFlushing = false
    private var cloudflareGeneration = 0
    private var cloudflareReconnectAttempt = 0
    private val cloudflarePublishQueue = MqttPublishQueue()
    private var cloudflareReconnectJob: Job? = null
    private var cloudflareHeartbeatJob: Job? = null
    private var cloudflareStableJob: Job? = null
    private var mqttStableJob: Job? = null
    @Volatile private var lastCloudflareRxMs = 0L
    @Volatile private var lastMqttRxMs = 0L
    private var lastNetworkSnapshot: NetSnapshot? = null
    private var lastNetworkForceMs = 0L
    private var networkListener: ((NetSnapshot) -> Unit)? = null
    private var everConnected = false
    private var lastEmittedStatus = ""
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .pingInterval(20, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    fun connect() {
        stopped = false
        synchronized(lock) { lastEmittedStatus = "" }
        // Network-change fast path: when connectivity returns or
        // the transport changes (Wi-Fi -> mobile), sockets bound
        // to the old network can look open for 20-40s until a ping
        // fails. Reconnect immediately instead. Debounced so a
        // flapping network cannot churn connections.
        if (networkListener == null) {
            lastNetworkSnapshot = NetworkMonitor.snapshot
            // Ignore the monitor's first real snapshot right after
            // registration; it describes the network we just
            // connected on, not a change.
            lastNetworkForceMs = System.currentTimeMillis()
            val listener: (NetSnapshot) -> Unit = { snapshot ->
                val previous = lastNetworkSnapshot
                lastNetworkSnapshot = snapshot
                if (!stopped && snapshot.connected &&
                    previous != null && previous != snapshot
                ) {
                    val now = System.currentTimeMillis()
                    if (now - lastNetworkForceMs >= 5_000L) {
                        lastNetworkForceMs = now
                        forceReconnect()
                    }
                }
            }
            networkListener = listener
            NetworkMonitor.addListener(listener)
        }
        emitStatus()
        openCloudflareSocket()
        openMqttSocket()
    }

    /** Drop both sockets and reconnect now (network changed).
     *  Queues and backoff state survive; generations invalidate
     *  callbacks from the dead sockets. */
    private fun forceReconnect() {
        if (stopped) return
        cloudflareReconnectJob?.cancel()
        mqttReconnectJob?.cancel()
        val oldCloudflare: WebSocket?
        val oldMqtt: WebSocket?
        synchronized(lock) {
            oldCloudflare = cloudflareSocket
            oldMqtt = mqttSocket
            cloudflareSocket = null
            mqttSocket = null
            cloudflareConnected = false
            mqttConnected = false
            cloudflareFlushing = false
            mqttFlushing = false
            cloudflareReconnectAttempt = 0
            mqttReconnectAttempt = 0
        }
        runCatching { oldCloudflare?.cancel() }
        runCatching { oldMqtt?.cancel() }
        emitStatus()
        openCloudflareSocket()
        openMqttSocket()
    }

    /** Aggregate status across both transports. Emits only on
     * change; the session re-hellos on every Connected label, which
     * also covers fallback -> primary upgrades. */
    private fun emitStatus() {
        val status = synchronized(lock) {
            if (cloudflareConnected || mqttConnected) {
                everConnected = true
            }
            val next = when {
                cloudflareConnected -> "Connected to room"
                mqttConnected -> "Connected to room (fallback)"
                everConnected -> "Reconnecting…"
                else -> "Connecting…"
            }
            if (next == lastEmittedStatus) return
            lastEmittedStatus = next
            next
        }
        onStatus(status)
    }

    private fun openCloudflareSocket() {
        val gen: Int
        synchronized(lock) {
            if (stopped) return
            gen = ++cloudflareGeneration
            cloudflareConnected = false
        }
        val request = Request.Builder()
            .url(WatchTogether.cloudflareRoomUrl(code))
            .build()
        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (!isCurrentCloudflare(gen)) return
                synchronized(lock) {
                    cloudflareConnected = true
                    cloudflareFlushing = true
                }
                lastCloudflareRxMs = System.currentTimeMillis()
                // Only a connection that survives 10s earns a
                // backoff reset; an accept-then-drop flap must keep
                // backing off instead of retrying every second.
                cloudflareStableJob?.cancel()
                cloudflareStableJob = scope.launch {
                    delay(10_000L)
                    if (isCurrentCloudflare(gen)) {
                        synchronized(lock) {
                            cloudflareReconnectAttempt = 0
                        }
                    }
                }
                startCloudflareHeartbeat(gen, ws)
                // Flush queued payloads in order; publishes arriving
                // mid-flush keep queueing so sequence order holds.
                while (true) {
                    val frames = synchronized(lock) {
                        val drained = cloudflarePublishQueue.drainEntries()
                        if (drained.isEmpty()) cloudflareFlushing = false
                        drained
                    }
                    if (frames.isEmpty()) break
                    for ((index, entry) in frames.withIndex()) {
                        val (kind, frame) = entry
                        if (!ws.send(String(frame, Charsets.UTF_8))) {
                            // Requeue failed + all unsent, kinds intact.
                            frames.drop(index).forEach { (k, f) ->
                                cloudflarePublishQueue.enqueue(k, f)
                            }
                            runCatching { ws.cancel() }
                            scheduleCloudflareReconnect(gen)
                            return
                        }
                    }
                }
                emitStatus()
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (!isCurrentCloudflare(gen)) return
                lastCloudflareRxMs = System.currentTimeMillis()
                if (text == "pong") return // heartbeat reply
                if (text.length > WatchTogether.MAX_ENCRYPTED_PAYLOAD_CHARS) {
                    return
                }
                if (!cloudflareInboundLimiter.tryAcquire(
                        System.currentTimeMillis(),
                    )
                ) {
                    return
                }
                handleEncryptedPayload(text)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                scheduleCloudflareReconnect(gen)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                scheduleCloudflareReconnect(gen)
            }
        })
        synchronized(lock) {
            if (stopped || gen != cloudflareGeneration) {
                ws.cancel()
            } else {
                cloudflareSocket = ws
            }
        }
    }

    private fun isCurrentCloudflare(gen: Int): Boolean =
        !stopped && gen == cloudflareGeneration

    private fun scheduleCloudflareReconnect(gen: Int) {
        synchronized(lock) {
            if (stopped || gen != cloudflareGeneration) return
            cloudflareConnected = false
            cloudflareFlushing = false
            cloudflareGeneration++
            cloudflareSocket = null
        }
        cloudflareHeartbeatJob?.cancel()
        cloudflareStableJob?.cancel()
        emitStatus()
        val attempt = cloudflareReconnectAttempt++
        val backoffMs = WatchTogether.reconnectBackoffMs(
            attempt, kotlin.random.Random.nextDouble(),
        )
        cloudflareReconnectJob?.cancel()
        cloudflareReconnectJob = scope.launch {
            delay(backoffMs)
            if (isActive && !stopped) openCloudflareSocket()
        }
    }

    /**
     * App-level heartbeat: the relay answers "ping" with "pong" at
     * the edge without waking the room object, so this costs no
     * Durable Object duration. It detects half-open sockets (dead
     * NAT, silent network switch) that TCP would take minutes to
     * notice: no inbound frame of any kind for 40s while connected
     * means the socket is dead, so reconnect clean.
     */
    private fun startCloudflareHeartbeat(gen: Int, ws: WebSocket) {
        cloudflareHeartbeatJob?.cancel()
        cloudflareHeartbeatJob = scope.launch {
            while (isActive && isCurrentCloudflare(gen) &&
                cloudflareConnected
            ) {
                delay(15_000L)
                if (!isCurrentCloudflare(gen) || !cloudflareConnected) {
                    break
                }
                val silentMs = System.currentTimeMillis() -
                    lastCloudflareRxMs
                if (silentMs > 40_000L) {
                    runCatching { ws.cancel() }
                    scheduleCloudflareReconnect(gen)
                    break
                }
                if (!ws.send("ping")) {
                    runCatching { ws.cancel() }
                    scheduleCloudflareReconnect(gen)
                    break
                }
            }
        }
    }

    private fun handleEncryptedPayload(payload: String) {
        val plain = WatchTogether.decrypt(code, payload) ?: return
        val message = WatchTogether.decodeMessage(plain) ?: return
        if (message.memberId != memberId) onMessage(message)
    }

    private fun openMqttSocket() {
        val gen: Int
        synchronized(lock) {
            if (stopped) return
            gen = ++mqttGeneration
            mqttConnected = false
            framer.reset()
        }
        val clientId = memberId + "-" +
            java.util.UUID.randomUUID().toString().take(8)
        val request = Request.Builder()
            .url("wss://broker.hivemq.com:8884/mqtt")
            .header("Sec-WebSocket-Protocol", "mqtt")
            .build()
        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (!isCurrentMqtt(gen)) return
                if (!ws.send(mqttConnect(clientId).toByteString())) {
                    scheduleMqttReconnect(gen)
                }
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (!isCurrentMqtt(gen)) return
                lastMqttRxMs = System.currentTimeMillis()
                framer.feed(bytes.toByteArray()).forEach { packet ->
                    handlePacket(gen, ws, packet)
                }
                if (framer.isBroken && isCurrentMqtt(gen)) {
                    // Oversized/malformed packet declared: the stream
                    // cannot be resynchronized, reconnect clean.
                    runCatching { ws.cancel() }
                    scheduleMqttReconnect(gen)
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                scheduleMqttReconnect(gen)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                scheduleMqttReconnect(gen)
            }
        })
        synchronized(lock) {
            if (stopped || gen != mqttGeneration) {
                ws.cancel()
            } else {
                mqttSocket = ws
            }
        }
    }

    private fun isCurrentMqtt(gen: Int): Boolean =
        !stopped && gen == mqttGeneration

    private fun scheduleMqttReconnect(gen: Int) {
        synchronized(lock) {
            if (stopped || gen != mqttGeneration) return
            mqttConnected = false
            mqttFlushing = false
            mqttGeneration++ // invalidate callbacks from the dead socket
            mqttPingJob?.cancel()
            mqttPingJob = null
            mqttSocket = null
        }
        mqttStableJob?.cancel()
        emitStatus()
        val attempt = mqttReconnectAttempt++
        val backoffMs = WatchTogether.reconnectBackoffMs(
            attempt, kotlin.random.Random.nextDouble(),
        )
        mqttReconnectJob?.cancel()
        mqttReconnectJob = scope.launch {
            delay(backoffMs)
            if (isActive && !stopped) openMqttSocket()
        }
    }

    private fun startMqttPing(gen: Int, ws: WebSocket) {
        mqttPingJob?.cancel()
        mqttPingJob = scope.launch {
            while (isActive && isCurrentMqtt(gen) && mqttConnected) {
                delay(30_000L)
                if (!isCurrentMqtt(gen) || !mqttConnected) break
                // PINGRESP (or any packet) must keep arriving; a
                // half-open broker socket otherwise looks connected
                // forever while sync silently stops.
                if (System.currentTimeMillis() - lastMqttRxMs >
                    80_000L
                ) {
                    runCatching { ws.cancel() }
                    scheduleMqttReconnect(gen)
                    break
                }
                if (!ws.send(mqttPingReq().toByteString())) {
                    runCatching { ws.cancel() }
                    scheduleMqttReconnect(gen)
                    break
                }
            }
        }
    }

    private fun handlePacket(gen: Int, ws: WebSocket, data: ByteArray) {
        if (data.isEmpty() || !isCurrentMqtt(gen)) return
        when (data[0].toInt() and 0xF0) {
            0x20 -> { // CONNACK
                val returnCode = if (data.size == 4) data[3].toInt() else -1
                if (returnCode != 0) {
                    runCatching { ws.cancel() }
                    scheduleMqttReconnect(gen)
                    return
                }
                synchronized(lock) {
                    mqttConnected = true
                    mqttFlushing = true
                    packetId = packetId % 65_535 + 1
                }
                lastMqttRxMs = System.currentTimeMillis()
                mqttStableJob?.cancel()
                mqttStableJob = scope.launch {
                    delay(10_000L)
                    if (isCurrentMqtt(gen)) {
                        synchronized(lock) {
                            mqttReconnectAttempt = 0
                        }
                    }
                }
                val subscribed = ws.send(
                    mqttSubscribe(packetId, expectedTopic).toByteString()
                )
                if (!subscribed) {
                    runCatching { ws.cancel() }
                    scheduleMqttReconnect(gen)
                    return
                }
                // Flush anything queued before CONNACK, in order.
                // Publishes arriving mid-flush keep queueing (the
                // flushing flag) so sequence order is preserved.
                while (true) {
                    val packets = synchronized(lock) {
                        val drained = mqttPublishQueue.drainEntries()
                        if (drained.isEmpty()) mqttFlushing = false
                        drained
                    }
                    if (packets.isEmpty()) break
                    for ((index, entry) in packets.withIndex()) {
                        val (kind, packet) = entry
                        if (!ws.send(packet.toByteString())) {
                            packets.drop(index).forEach { (k, f) ->
                                mqttPublishQueue.enqueue(k, f)
                            }
                            runCatching { ws.cancel() }
                            scheduleMqttReconnect(gen)
                            return
                        }
                    }
                }
                startMqttPing(gen, ws)
                emitStatus()
            }
            0x30 -> { // PUBLISH QoS0
                if (data[0].toInt() and 0x06 != 0) return // QoS must be 0
                if (!mqttInboundLimiter.tryAcquire(
                        System.currentTimeMillis(),
                    )
                ) {
                    return
                }
                var index = 1
                var multiplier = 1
                var remaining = 0
                while (index < data.size) {
                    val digit = data[index++].toInt() and 0xFF
                    remaining += (digit and 0x7F) * multiplier
                    multiplier *= 128
                    if (digit and 0x80 == 0) break
                }
                if (index + 2 > data.size) return
                val topicLength =
                    ((data[index].toInt() and 0xFF) shl 8) or
                        (data[index + 1].toInt() and 0xFF)
                if (index + 2 + topicLength > data.size) return
                val topic = String(
                    data.copyOfRange(
                        index + 2, index + 2 + topicLength,
                    ),
                    Charsets.UTF_8,
                )
                if (topic != expectedTopic) return
                index += 2 + topicLength
                if (data.size - index >
                    WatchTogether.MAX_ENCRYPTED_PAYLOAD_CHARS
                ) {
                    return
                }
                val payload = String(
                    data.copyOfRange(index, data.size), Charsets.UTF_8,
                )
                handleEncryptedPayload(payload)
            }
            else -> Unit // SUBACK / PINGRESP / anything else: no-op
        }
    }

    fun publish(message: WatchTogether.Message) {
        if (stopped) return
        // This client only ever speaks as its own member.
        if (message.memberId != memberId) return
        val clean = WatchTogether.sanitizeOutbound(message)
        if (!WatchTogether.validateMessage(clean)) return
        if ((clean.kind == "chat" || clean.kind == "reaction") &&
            !outboundChatLimiter.tryAcquire(System.currentTimeMillis())
        ) {
            return
        }
        // Sign once, encrypt once, send the same ciphertext on both
        // transports. Fail closed: if signing/encryption fails, drop
        // the message rather than sending it unsigned.
        val payload = runCatching {
            val signed = WatchTogether.signMessage(
                code, clean, signingKeyPair,
            )
            WatchTogether.encrypt(
                code, WatchTogether.encodeMessage(signed),
            )
        }.getOrNull() ?: return
        sendCloudflare(clean.kind, payload)
        val packet = runCatching {
            mqttPublish(expectedTopic, payload)
        }.getOrNull() ?: return
        sendMqtt(clean.kind, packet)
    }

    private fun sendCloudflare(kind: String, payload: String) {
        val frame = payload.toByteArray(Charsets.UTF_8)
        val ws: WebSocket?
        synchronized(lock) {
            ws = cloudflareSocket
            if (!cloudflareConnected || cloudflareFlushing || ws == null) {
                cloudflarePublishQueue.enqueue(kind, frame)
                return
            }
        }
        val socket = ws ?: return
        if (!socket.send(payload)) {
            cloudflarePublishQueue.enqueue(kind, frame)
            val gen = cloudflareGeneration
            runCatching { socket.cancel() }
            scheduleCloudflareReconnect(gen)
        }
    }

    private fun sendMqtt(kind: String, packet: ByteArray) {
        val ws: WebSocket?
        synchronized(lock) {
            ws = mqttSocket
            if (!mqttConnected || mqttFlushing || ws == null) {
                // Gate on CONNACK (and on the post-CONNACK flush):
                // queue hello/state/chat until the wire is ordered.
                mqttPublishQueue.enqueue(kind, packet)
                return
            }
        }
        val socket = ws ?: return
        if (!socket.send(packet.toByteString())) {
            mqttPublishQueue.enqueue(kind, packet)
            val gen = mqttGeneration
            runCatching { socket.cancel() }
            scheduleMqttReconnect(gen)
        }
    }

    fun disconnect() {
        stopped = true
        val mqttWs: WebSocket?
        val cloudflareWs: WebSocket?
        synchronized(lock) {
            mqttGeneration++
            cloudflareGeneration++
            mqttConnected = false
            mqttFlushing = false
            cloudflareConnected = false
            cloudflareFlushing = false
            mqttWs = mqttSocket
            mqttSocket = null
            cloudflareWs = cloudflareSocket
            cloudflareSocket = null
        }
        mqttPingJob?.cancel()
        mqttReconnectJob?.cancel()
        cloudflareReconnectJob?.cancel()
        cloudflareHeartbeatJob?.cancel()
        cloudflareStableJob?.cancel()
        mqttStableJob?.cancel()
        networkListener?.let { NetworkMonitor.removeListener(it) }
        networkListener = null
        mqttPublishQueue.clear()
        cloudflarePublishQueue.clear()
        framer.reset()
        if (mqttWs != null) {
            runCatching { mqttWs.send(mqttDisconnect().toByteString()) }
            runCatching { mqttWs.close(1000, "bye") }
        }
        if (cloudflareWs != null) {
            runCatching { cloudflareWs.close(1000, "bye") }
        }
        scope.cancel()
    }

    val isConnected: Boolean get() = mqttConnected || cloudflareConnected

    companion object {
        private fun encodeLength(length: Int): ByteArray {
            val out = ArrayList<Byte>()
            var value = length
            do {
                var digit = value % 128
                value /= 128
                if (value > 0) digit = digit or 0x80
                out.add(digit.toByte())
            } while (value > 0)
            return out.toByteArray()
        }

        private fun utf8Field(value: String): ByteArray {
            val bytes = value.toByteArray(Charsets.UTF_8)
            require(bytes.size <= 65_535) { "MQTT field too large" }
            return byteArrayOf(
                (bytes.size shr 8).toByte(), bytes.size.toByte(),
            ) + bytes
        }

        fun mqttConnect(clientId: String): ByteArray {
            val variable = utf8Field("MQTT") +
                byteArrayOf(4, 0x02, 0, 60) // v3.1.1, clean session, keepalive 60s
            val payload = utf8Field(clientId)
            val body = variable + payload
            return byteArrayOf(0x10) + encodeLength(body.size) + body
        }

        fun mqttSubscribe(packetId: Int, topic: String): ByteArray {
            val body = byteArrayOf(
                (packetId shr 8).toByte(), packetId.toByte(),
            ) + utf8Field(topic) + byteArrayOf(0)
            return byteArrayOf(0x82.toByte()) + encodeLength(body.size) + body
        }

        fun mqttPublish(topic: String, payload: String): ByteArray {
            require(topic.length <= 256) { "MQTT topic too large" }
            require(
                payload.length <=
                    WatchTogether.MAX_ENCRYPTED_PAYLOAD_CHARS
            ) { "MQTT payload too large" }
            val body = utf8Field(topic) + payload.toByteArray(Charsets.UTF_8)
            return byteArrayOf(0x30) + encodeLength(body.size) + body
        }

        fun mqttPingReq(): ByteArray = byteArrayOf(0xC0.toByte(), 0)
        fun mqttDisconnect(): ByteArray = byteArrayOf(0xE0.toByte(), 0)
    }
}

/** Session state that survives Home -> player navigation. */
object WatchTogetherSession {
    data class State(
        val code: String = "",
        val isHost: Boolean = false,
        val connected: Boolean = false,
        val status: String = "",
        val members: Map<String, String> = emptyMap(),
        val hostIdentity: WatchTogether.Identity? = null,
        val lastHostState: WatchTogether.Message? = null,
        val chat: List<String> = emptyList(),
        val bufferingMembers: Set<String> = emptySet(),
        val roomPausedForBuffering: Boolean = false,
        // Scheduled room pause, in THIS device's clock (host:
        // set locally; guest: host time converted with the
        // shared-clock offset from the state message).
        // 0 = none. The player pauses when it passes.
        val scheduledPauseAtLocalMs: Long = 0L,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    var client: WatchTogetherClient? = null
        private set
    val memberId: String =
        "m" + java.util.UUID.randomUUID().toString().take(12)

    // One signing keypair per process, matching memberId's lifetime:
    // leaving and rejoining a room keeps the same pinned identity,
    // while an app restart is a new member (and, for a host, a new
    // room — guests must rejoin to pin the new host).
    private val signingKeyPair by lazy {
        WatchTogether.newSigningKeyPair()
    }

    private val lock = Any()
    private var guard: WatchTogetherRoomGuard? = null
    private var ownIsHost = false
    private var ownMemberName = ""
    private var lastOutboundSeq = 0L
    private val sessionScope =
        kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() +
                kotlinx.coroutines.Dispatchers.Default,
        )
    private var bufferingTimeoutJob: kotlinx.coroutines.Job? = null

    fun start(code: String, isHost: Boolean, memberName: String) {
        synchronized(lock) {
            stopLocked()
            if (!WatchTogether.isJoinableRoomCode(code)) {
                _state.value = State(
                    code = code.trim(),
                    isHost = isHost,
                    status = "Invalid room code — check it and try again",
                )
                return
            }
            ownIsHost = isHost
            ownMemberName = WatchTogether.cleanText(
                memberName, WatchTogether.MAX_MEMBER_NAME_CHARS,
            )
            guard = WatchTogetherRoomGuard(
                selfIsHost = isHost,
                selfMemberId = memberId,
                roomCode = code,
            )
            _state.value = State(
                code = code.trim(), isHost = isHost,
                status = "Connecting…",
                members = mapOf(
                    memberId to ownMemberName.ifBlank {
                        if (isHost) "Host" else "Guest"
                    },
                ),
            )
            val created = WatchTogetherClient(
                code = code.trim(),
                memberId = memberId,
                onMessage = { message -> onRemoteMessage(message) },
                onStatus = { status -> onClientStatus(status) },
                signingKeyPair = signingKeyPair,
            )
            client = created
            created.connect()
        }
    }

    private fun onClientStatus(status: String) {
        val connected = status.startsWith("Connected")
        synchronized(lock) {
            if (client == null) return
            _state.value = _state.value.copy(
                status = status,
                connected = connected,
            )
        }
        // Hello on every (re)connect: establishes/refreshes our pin
        // (memberId + signing key + host claim) with the room.
        if (connected) sendHello()
    }

    private fun sendHello() {
        val name: String
        val host: Boolean
        synchronized(lock) {
            if (client == null) return
            name = ownMemberName
            host = ownIsHost
        }
        send(
            WatchTogether.Message(
                kind = "hello", memberId = memberId,
                memberName = name, isHost = host,
                sentAtHostMs = System.currentTimeMillis(),
            )
        )
    }

    private fun onRemoteMessage(raw: WatchTogether.Message) {
        var replyHello = false
        synchronized(lock) {
            val roomGuard = guard ?: return
            // Host pinning, member pinning, replay, rate and member
            // caps all live in the guard; only accepted, normalized
            // messages may touch session state.
            val accepted = roomGuard.accept(raw) ?: return
            val message = accepted.message
            if (message.kind == "leave") roomGuard.forget(message.memberId)
            val current = _state.value
            fun withMember(
                members: Map<String, String>,
            ): Map<String, String> =
                if (message.memberId in members ||
                    members.size < WatchTogether.MAX_MEMBERS ||
                    message.isHost
                ) {
                    members + (message.memberId to message.memberName)
                } else {
                    members
                }
            _state.value = when (message.kind) {
                "hello" -> current.copy(
                    members = withMember(current.members),
                    hostIdentity = message.identity
                        ?: current.hostIdentity,
                )
                "state" -> current.copy(
                    hostIdentity = message.identity
                        ?: current.hostIdentity,
                    lastHostState = message,
                    members = withMember(current.members),
                    scheduledPauseAtLocalMs =
                        if (message.scheduledPauseAtHostMs > 0) {
                            // Convert host clock to ours with
                            // the offset this message carries.
                            message.scheduledPauseAtHostMs -
                                (message.sentAtHostMs -
                                    System.currentTimeMillis())
                        } else {
                            0L
                        },
                )
                "buffering" -> {
                    val buffering =
                        if (message.memberId in
                            current.bufferingMembers ||
                            current.bufferingMembers.size <
                            WatchTogether.MAX_MEMBERS
                        ) {
                            current.bufferingMembers + message.memberId
                        } else {
                            current.bufferingMembers
                        }
                    current.copy(
                        bufferingMembers = buffering,
                        roomPausedForBuffering = buffering.isNotEmpty(),
                    )
                }
                "ready" -> {
                    val buffering =
                        current.bufferingMembers - message.memberId
                    current.copy(
                        bufferingMembers = buffering,
                        roomPausedForBuffering = buffering.isNotEmpty(),
                    )
                }
                "chat", "reaction" -> current.copy(
                    chat = (current.chat +
                        "${message.memberName}: ${message.text}")
                        .takeLast(50),
                )
                "handover" -> {
                    val promoted = message.successorMemberId == memberId
                    if (promoted) ownIsHost = true
                    current.copy(
                        isHost = promoted || current.isHost,
                        status = if (promoted) {
                            "You are now the host"
                        } else {
                            "Host changed"
                        },
                    )
                }
                "leave" -> {
                    val buffering =
                        current.bufferingMembers - message.memberId
                    // Host left without handover: deterministic
                    // election among remaining known members.
                    val wasHost = message.isHost && !ownIsHost
                    val remaining = (current.members - message.memberId).keys
                    val elected = if (wasHost) {
                        roomGuard.electSuccessor(remaining)
                    } else {
                        null
                    }
                    val promoted = elected == memberId
                    if (promoted) {
                        ownIsHost = true
                        roomGuard.becomeHost()
                    } else if (elected != null) {
                        roomGuard.repinHost(elected)
                    }
                    current.copy(
                        members = current.members - message.memberId,
                        bufferingMembers = buffering,
                        roomPausedForBuffering = buffering.isNotEmpty(),
                        isHost = promoted || current.isHost,
                        status = if (promoted) {
                            "You are now the host"
                        } else {
                            current.status
                        },
                    )
                }
                else -> current
            }
            // Host answers a new guest's hello with its own hello so
            // the guest can pin the host immediately (the host's
            // original hello predates the guest joining). A guest
            // that just pinned the host re-hellos once so the host
            // learns/pins the guest even if their first hello was
            // sent while the host was disconnected. Both terminate:
            // replies are not from new members / do not re-establish.
            if (_state.value.bufferingMembers.isNotEmpty()) {
                bufferingTimeoutJob?.cancel()
                bufferingTimeoutJob = sessionScope.launch {
                    delay(30_000L)
                    synchronized(lock) {
                        if (_state.value.bufferingMembers.isNotEmpty()) {
                            _state.value = _state.value.copy(
                                bufferingMembers = emptySet(),
                                roomPausedForBuffering = false,
                            )
                        }
                    }
                }
            } else {
                bufferingTimeoutJob?.cancel()
            }
            replyHello =
                (ownIsHost && message.kind == "hello" &&
                    accepted.isNewMember) ||
                    (!ownIsHost && accepted.establishedHost) ||
                    (ownIsHost && (message.kind == "handover" ||
                        message.kind == "leave"))
        }
        if (replyHello) sendHello()
    }

    fun send(message: WatchTogether.Message) {
        val stamped = synchronized(lock) {
            // One monotonic sequence for everything this member
            // sends (replay protection at receivers), regardless of
            // which UI surface produced the message.
            val now = System.currentTimeMillis()
            val seq = maxOf(now, lastOutboundSeq + 1, message.seq)
            lastOutboundSeq = seq
            message.copy(
                seq = seq,
                sentAtHostMs = if (message.sentAtHostMs > 0) {
                    message.sentAtHostMs
                } else {
                    now
                },
            )
        }
        client?.publish(stamped)
    }

    /**
     * Host sets/cancels the scheduled room pause (0 = cancel).
     * The player broadcasts it on the next host state (and
     * immediately via its scheduled-pause effect), guests
     * convert it to their clock and pause at the same moment.
     * Guest calls are ignored: the host owns the schedule.
     */
    fun setScheduledPause(atLocalMs: Long) {
        synchronized(lock) {
            if (client == null || !ownIsHost) return
            val now = System.currentTimeMillis()
            val bounded = if (atLocalMs > now) {
                minOf(
                    atLocalMs,
                    now + WatchTogether.MAX_SCHEDULED_PAUSE_MS,
                )
            } else {
                0L
            }
            _state.value = _state.value.copy(
                scheduledPauseAtLocalMs = bounded,
            )
        }
    }

    fun noteLocalChat(text: String) {
        val clean = WatchTogether.cleanText(
            text, WatchTogether.MAX_CHAT_CHARS,
        )
        if (clean.isBlank()) return
        synchronized(lock) {
            _state.value = _state.value.copy(
                chat = (_state.value.chat + "You: $clean").takeLast(50),
            )
        }
    }

    fun stop() {
        synchronized(lock) { stopLocked() }
    }

    private fun stopLocked() {
        if (client != null) {
            runCatching {
                if (ownIsHost) {
                    val successor = guard?.electSuccessor(
                        _state.value.members.keys - memberId,
                    )
                    if (successor != null) {
                        send(
                            WatchTogether.Message(
                                kind = "handover",
                                memberId = memberId,
                                memberName = ownMemberName,
                                isHost = true,
                                successorMemberId = successor,
                            )
                        )
                    }
                }
                send(
                    WatchTogether.Message(
                        kind = "leave", memberId = memberId,
                        isHost = ownIsHost,
                    )
                )
            }
        }
        client?.disconnect()
        client = null
        guard = null
        ownIsHost = false
        ownMemberName = ""
        _state.value = State()
    }

    val active: Boolean get() = client != null && _state.value.code.isNotBlank()
}

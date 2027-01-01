package com.neo.novastream.data

import java.util.Base64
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
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

// Room protocol: codes, crypto, signing, matching and sync
// decisions. Transport/guard/session live in
// WatchTogetherGuard, WatchTogetherMqtt, WatchTogetherClient
// and WatchTogetherSession (audit J, verbatim moves).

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
 * chat/buffering/leave spoofing. Legacy support is DROPPED
 * (audit C): pre-signing unsigned clients and 8-char room codes
 * are rejected outright — every message must be signed and every
 * code is 12 chars — so no unsigned spoofing surface remains.
 * Payload, string, member and rate caps bound what a hostile
 * code-holder can make a client allocate or process. The
 * first-host-claim race (a code-holder claiming host before the
 * real host's first hello/state reaches a guest) is inherent to
 * a shared-code room with no out-of-band host identity.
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
        // hello|state|buffering|ready|chat|reaction|leave|
        // handover|ping|pong (ping/pong: audit C clock sync;
        // old clients drop the unknown kinds and keep the
        // legacy single-sample offset)
        val kind: String,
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
        // Audit C: sender is buffering. Meaningful on host
        // "state" (the room pauses) and "buffering"; old
        // clients ignore the unknown field and follow the
        // host's paused state as before.
        val buffering: Boolean = false,
        // Audit C clock sync (ping/pong only): pingId echoes
        // the guest's ping, clientSentAtMs is the guest clock
        // at ping send (t0, echoed by the host),
        // hostReceivedAtMs is the host clock at ping receipt
        // (t1); sentAtHostMs on pong is host send time (t2).
        val pingId: Long = 0L,
        val clientSentAtMs: Long = 0L,
        val hostReceivedAtMs: Long = 0L,
        // Host term (v1.2.399 election split fix): 0 = the
        // original host (term 1, omitted on the wire so old
        // clients still verify); >=2 only on a post-election
        // host hello / handover, so guests who elected a
        // different successor can converge on one host.
        val hostTerm: Long = 0L,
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

    private const val codeAlphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    /** Normalized length of codes minted now (12 chars, ~59 bits). */
    const val ROOM_CODE_LENGTH = 12

    /** Normalized length of pre-hardening codes. No longer
     *  joinable (legacy drop); kept only to recognize one and
     *  tell the user to ask for a new room. */
    const val LEGACY_ROOM_CODE_LENGTH = 8

    /**
     * New room code: 12 chars from a 31-symbol unambiguous alphabet
     * (~59 bits, SecureRandom), grouped 4-4-4 for reading aloud.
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
     * True for a code this app will join: a current 12-char
     * code, alphabet characters only. Legacy 8-char codes are
     * dropped (audit C) and rejected like any other wrong
     * length, instead of silently joining an empty room.
     */
    fun isJoinableRoomCode(code: String): Boolean {
        // Bound the paste before normalizing it (a multi-MB
        // clipboard must not be uppercased/filtered whole).
        if (code.length > 64) return false
        val normalized = normalizeCode(code)
        return normalized.length == ROOM_CODE_LENGTH &&
            normalized.all { it in codeAlphabet }
    }

    /**
     * True for a pre-hardening 8-char code (~40 bits vs ~59),
     * recognized only so the UI can say the room is from an
     * old version and a new room is needed.
     */
    fun isLegacyRoomCode(code: String): Boolean =
        code.length <= 64 &&
            normalizeCode(code).length == LEGACY_ROOM_CODE_LENGTH &&
            normalizeCode(code).all { it in codeAlphabet }

    /** Grouped 4-4-4 display form of a normalized code. */
    fun formatCode(code: String): String =
        normalizeCode(code).chunked(4).joinToString("-")

    /**
     * Fingerprint of a host signing key (first 128 bits of
     * SHA-256 of the Base64 X.509 key, hex). Carried in the
     * invite link so a guest pins the REAL host instead of
     * whoever claims host first in the room (v1.2.399
     * first-claim fix). It identifies the host key only; it
     * is not a credential and cannot sign anything.
     */
    fun hostFingerprint(senderKey: String): String {
        if (senderKey.isBlank()) return ""
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(senderKey.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
            .take(32)
    }

    fun isHostFingerprint(text: String): Boolean =
        text.length == 32 && text.all { it in "0123456789abcdef" }

    /** Deep link a friend can tap/paste to join [code]. When
     *  [hostFingerprint] is present the guest will only pin a
     *  host whose signing key matches it. */
    fun inviteLink(code: String, hostFingerprint: String = ""): String =
        "streamora://watch?code=" + formatCode(code) +
            if (isHostFingerprint(hostFingerprint)) {
                "&h=" + hostFingerprint
            } else {
                ""
            }

    /** Shareable invite text; [title] is display-only. */
    fun inviteText(
        code: String,
        title: String = "",
        hostFingerprint: String = "",
    ): String {
        val cleanTitle = cleanText(title, MAX_TITLE_CHARS)
        val what = if (cleanTitle.isBlank()) {
            "Watch together on Streamora"
        } else {
            "Watch \"$cleanTitle\" together on Streamora"
        }
        return what + "\nRoom code: " + formatCode(code) +
            "\n" + inviteLink(code, hostFingerprint)
    }

    /**
     * Extract a joinable room code from pasted invite text, a
     * deep link, or a bare code. Returns the grouped code or
     * null; legacy 8-char codes never parse (legacy drop).
     */
    data class Invite(
        val code: String,
        // "" when the invite carries no host fingerprint
        // (bare code typed/pasted): guest then falls back to
        // first-claim pinning and the room is unverified.
        val hostFingerprint: String = "",
    )

    fun parseInvite(text: String): String? =
        parseInviteDetails(text)?.code

    fun parseInviteDetails(text: String): Invite? {
        if (text.length > 4_096) return null
        val fromParam = Regex(
            "[?&]code=([A-Za-z0-9-]+)",
        ).find(text)?.groupValues?.get(1)
        val candidates = listOfNotNull(
            fromParam,
            Regex(
                "[A-Za-z0-9]{4}-[A-Za-z0-9]{4}-[A-Za-z0-9]{4}",
            ).find(text)?.value,
            Regex("[A-Za-z0-9]{12}").find(text)?.value,
        )
        val code = candidates.firstOrNull {
            isJoinableRoomCode(it)
        } ?: return null
        val fingerprint = Regex("[?&]h=([0-9a-f]{32})")
            .find(text)?.groupValues?.get(1).orEmpty()
        return Invite(formatCode(code), fingerprint)
    }

    /**
     * Persistable room session (audit C): enough to rejoin
     * the same room after process death. Deliberately no
     * memberId/signing key — persisting a private key to
     * reclaim host identity is not worth the exposure, so a
     * restored host is a new member to guests who pinned the
     * old one (they rejoin or the room elects a successor);
     * a restored guest rejoins cleanly.
     */
    @Serializable
    data class PersistedSession(
        val code: String,
        val isHost: Boolean,
        val memberName: String = "",
        val savedAtMs: Long = 0L,
    )

    fun encodePersistedSession(session: PersistedSession): String =
        JsonUtil.json.encodeToString(session)

    /** Decode + validate a persisted session; null when the
     *  code is not joinable (incl. legacy), the name is
     *  oversized, or it is older than [maxAgeMs]. */
    fun decodePersistedSession(
        text: String,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = 24L * 60 * 60 * 1000,
    ): PersistedSession? {
        if (text.length > 1_024) return null
        val session = runCatching {
            JsonUtil.json.decodeFromString<PersistedSession>(text)
        }.getOrNull() ?: return null
        if (!isJoinableRoomCode(session.code)) return null
        if (session.memberName.length > MAX_MEMBER_NAME_CHARS) {
            return null
        }
        if (session.savedAtMs <= 0L ||
            nowMs - session.savedAtMs > maxAgeMs ||
            session.savedAtMs - nowMs > 5L * 60 * 1000
        ) {
            return null
        }
        return session.copy(
            code = formatCode(session.code),
            memberName = cleanText(
                session.memberName, MAX_MEMBER_NAME_CHARS,
            ),
        )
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
        "leave", "handover", "ping", "pong",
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
        // Signed (both fields) or unsigned (neither, dropped
        // by the guard); never half-signed.
        if (message.senderKey.isEmpty() != message.signature.isEmpty()) {
            return false
        }
        if (message.senderKey.length > 160 ||
            message.signature.length > 160
        ) {
            return false
        }
        if (message.hostTerm !in 0L..1_000_000L) return false
        if (message.hostTerm > 0L &&
            message.kind != "hello" && message.kind != "handover"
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
        // Clock-sync fields belong to ping/pong only, bounded
        // like every other timestamp; a pong's host-side
        // turnaround (t2 - t1) is milliseconds, never minutes.
        if (message.pingId !in 0..MAX_TIMESTAMP_MS ||
            message.clientSentAtMs !in 0..MAX_TIMESTAMP_MS ||
            message.hostReceivedAtMs !in 0..MAX_TIMESTAMP_MS
        ) {
            return false
        }
        when (message.kind) {
            "ping" -> if (message.pingId <= 0L ||
                message.clientSentAtMs <= 0L ||
                message.hostReceivedAtMs != 0L || message.isHost
            ) {
                return false
            }
            "pong" -> if (message.pingId <= 0L ||
                message.clientSentAtMs <= 0L ||
                message.hostReceivedAtMs <= 0L || !message.isHost ||
                message.sentAtHostMs < message.hostReceivedAtMs ||
                message.sentAtHostMs - message.hostReceivedAtMs >
                10_000L
            ) {
                return false
            }
            else -> if (message.pingId != 0L ||
                message.clientSentAtMs != 0L ||
                message.hostReceivedAtMs != 0L
            ) {
                return false
            }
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
        buffering = message.buffering &&
            (message.kind == "state" ||
                message.kind == "buffering"),
        pingId = if (message.kind == "ping" ||
            message.kind == "pong"
        ) {
            message.pingId.coerceIn(0L, MAX_TIMESTAMP_MS)
        } else {
            0L
        },
        clientSentAtMs = if (message.kind == "ping" ||
            message.kind == "pong"
        ) {
            message.clientSentAtMs.coerceIn(0L, MAX_TIMESTAMP_MS)
        } else {
            0L
        },
        hostReceivedAtMs = if (message.kind == "pong") {
            message.hostReceivedAtMs.coerceIn(0L, MAX_TIMESTAMP_MS)
        } else {
            0L
        },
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
        hostTerm = if (message.kind == "hello" ||
            message.kind == "handover"
        ) {
            message.hostTerm.coerceIn(0L, 1_000_000L)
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
            // Audit2 #32: year in the dedupe key — a remake
            // must not replace the correct-year copy.
            val key = CatalogQuery.titleKey(candidate.item.name)
                .ifBlank { candidate.item.id } + "|" +
                (CatalogQuery.yearOf(candidate.item)?.toString()
                    ?: "")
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

    /** True when the top match is clear enough to auto-pick.
     *  With [identity], a known year mismatch on the top
     *  candidate is never unambiguous (audit2 #32). */
    fun isUnambiguous(
        candidates: List<Candidate>,
        identity: Identity? = null,
    ): Boolean {
        if (candidates.isEmpty()) return false
        if (identity?.year != null) {
            val topYear = CatalogQuery.yearOf(candidates[0].item)
            if (topYear != null && topYear != identity.year &&
                candidates[0].score < 200.0
            ) {
                return false
            }
        }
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
    /** Drift budget: hard-seek only beyond ~0.5s. */
    const val DRIFT_BUDGET_MS = 500L

    /** After a buffering resume, small drift settles on its
     *  own; only a large miss seeks inside this window, so
     *  resume -> seek -> rebuffer -> pause cannot loop. */
    const val RESUME_GRACE_MS = 4_000L
    const val RESUME_GRACE_SEEK_MS = 2_000L

    fun syncDecision(
        guestPositionMs: Long,
        guestPlaying: Boolean,
        hostPositionMs: Long,
        hostPlaying: Boolean,
        guestBuffering: Boolean = false,
        roomPausedForBuffering: Boolean = false,
        msSinceResume: Long = Long.MAX_VALUE,
    ): SyncAction {
        // Buffering pause/seek loop fix (v1.2.399): while
        // anyone buffers the guest only ever holds/pauses.
        // Previously a host state that still said playing
        // (sent before the host learned of the buffering)
        // made a paused buffering guest SCHEDULED_RESUME —
        // pause + seek + play every 2s state — which kept
        // restarting its buffer. Resume comes only from the
        // host's scheduled-resume state once the room is
        // ready again.
        if (guestBuffering || roomPausedForBuffering) {
            return if (guestPlaying) {
                SyncAction.PAUSE
            } else {
                SyncAction.NONE
            }
        }
        if (!hostPlaying) {
            return if (guestPlaying) SyncAction.PAUSE else SyncAction.NONE
        }
        val drift = kotlin.math.abs(guestPositionMs - hostPositionMs)
        return when {
            !guestPlaying -> SyncAction.SCHEDULED_RESUME
            drift > DRIFT_BUDGET_MS &&
                (msSinceResume >= RESUME_GRACE_MS ||
                    drift > RESUME_GRACE_SEEK_MS) ->
                SyncAction.HARD_SEEK
            else -> SyncAction.NONE
        }
    }

    enum class HostBufferAction {
        NONE, PAUSE_ROOM, STAY_ARMED, SCHEDULE_RESUME,
    }

    /**
     * Host side of pause-on-buffer (v1.2.399). [armed] means
     * the host paused the room for buffering and owes it a
     * scheduled resume. The old wiring cleared the flag
     * before the 1.5s resume delay, so a member rebuffering
     * inside that window (playWhenReady already false from
     * the room pause) left the room paused forever. Armed
     * now survives rebuffering until play is issued.
     */
    fun hostBufferAction(
        roomPausedForBuffering: Boolean,
        playWhenReady: Boolean,
        armed: Boolean,
    ): HostBufferAction = when {
        roomPausedForBuffering && playWhenReady ->
            HostBufferAction.PAUSE_ROOM
        roomPausedForBuffering && armed ->
            HostBufferAction.STAY_ARMED
        !roomPausedForBuffering && armed ->
            HostBufferAction.SCHEDULE_RESUME
        else -> HostBufferAction.NONE
    }

    /**
     * Position the host will be at [executeAtMs] for a
     * scheduled resume broadcast now: a playing host keeps
     * playing until execute, a host paused for buffering
     * stays at its paused position until execute. State
     * positionMs always means "position at executeAt", so
     * guests neither land 1.5s ahead (paused host) nor
     * behind (playing host).
     */
    fun scheduledResumePositionMs(
        currentPositionMs: Long,
        hostPlaying: Boolean,
        delayMs: Long,
    ): Long = currentPositionMs.coerceAtLeast(0L) +
        if (hostPlaying) delayMs.coerceAtLeast(0L) else 0L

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

    /** One failed switch attempt; retries are bounded and
     *  spaced so a catalog that finishes loading (or a
     *  transient resolve failure) can still match, without
     *  re-resolving on every 2s host state. */
    data class SwitchAttempt(
        val failures: Int,
        val lastFailureAtMs: Long,
    )

    const val SWITCH_MAX_FAILURES = 3
    const val SWITCH_RETRY_MS = 20_000L

    /**
     * Guest auto-switch decision for a host state. SWITCH
     * when the host is on a different title/episode and
     * this identity has not failed [SWITCH_MAX_FAILURES]
     * times, with [SWITCH_RETRY_MS] between failures
     * (v1.2.399: one transient failure used to burn the
     * identity for the whole session, leaving the guest
     * paused on the wrong title forever).
     */
    fun guestSwitchDecision(
        guest: Identity,
        host: Identity?,
        attempts: Map<String, SwitchAttempt>,
        nowMs: Long,
    ): GuestSwitch {
        if (host == null || sameTitle(guest, host)) return GuestSwitch.NONE
        val attempt = attempts[identityKey(host)]
            ?: return GuestSwitch.SWITCH
        return if (attempt.failures < SWITCH_MAX_FAILURES &&
            nowMs - attempt.lastFailureAtMs >= SWITCH_RETRY_MS
        ) {
            GuestSwitch.SWITCH
        } else {
            GuestSwitch.ALREADY_TRIED
        }
    }

    /** Legacy set form: an attempted identity never retries. */
    fun guestSwitchDecision(
        guest: Identity,
        host: Identity?,
        attemptedIdentityKeys: Set<String>,
    ): GuestSwitch = guestSwitchDecision(
        guest, host,
        attemptedIdentityKeys.associateWith {
            SwitchAttempt(SWITCH_MAX_FAILURES, 0L)
        },
        nowMs = Long.MAX_VALUE / 2,
    )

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
        // positionMs is the position AT executeAt: before a
        // scheduled resume fires the host is still behind it
        // (v1.2.399 — clamping elapsed at 0 made every guest
        // read the host 1.5s ahead and seek there).
        val elapsed = (nowLocalMs - executeAtLocalMs)
            .coerceIn(-5_000L, 5_000L)
        return (hostPositionMs + elapsed).coerceAtLeast(0L)
    }

    /** Guest seek target for a resume scheduled [delayMs] ahead. */
    fun scheduledSeekTarget(hostPositionMs: Long, delayMs: Long): Long =
        hostPositionMs + delayMs.coerceAtLeast(0L)

    /**
     * Multi-sample shared-clock estimator (audit C).
     *
     * The legacy offset was a single sample —
     * `sentAtHostMs - receivedAtLocalMs` — which silently
     * includes the one-way transit time, biasing every
     * scheduled resume and drift check by however long that
     * one message happened to take. Guests now ping the host
     * (NTP-style four timestamps: t0 guest send, t1 host
     * receive, t2 host send, t3 guest receive) and keep the
     * best recent samples: offset = ((t1-t0) + (t2-t3)) / 2
     * (host clock minus guest clock), RTT = (t3-t0) - (t2-t1).
     * The estimate is the median offset of the lowest-RTT
     * half of the window, so one congested sample cannot
     * drag the room clock. No playback-speed correction is
     * involved anywhere: this only removes transit bias from
     * the existing scheduled-resume / hard-seek decisions,
     * keeping the ~0.5s drift target honest.
     *
     * Pure + unit-tested; thread-safe.
     */
    class ClockEstimator(
        private val maxSamples: Int = 8,
        private val maxAgeMs: Long = 60_000L,
        private val maxRttMs: Long = 5_000L,
    ) {
        data class Estimate(
            /** Host clock minus guest clock. */
            val offsetMs: Long,
            /** Best (minimum) round-trip time in the window. */
            val rttMs: Long,
            val samples: Int,
        )

        private data class Sample(
            val offsetMs: Long,
            val rttMs: Long,
            val atLocalMs: Long,
        )

        private val samples = ArrayDeque<Sample>()

        /**
         * Add one ping/pong exchange. Returns false for an
         * impossible or useless sample (clock stepped
         * mid-exchange, RTT beyond the cap) so a bad sample
         * never poisons the estimate.
         */
        @Synchronized
        fun addSample(
            t0GuestSendMs: Long,
            t1HostReceiveMs: Long,
            t2HostSendMs: Long,
            t3GuestReceiveMs: Long,
        ): Boolean {
            if (t3GuestReceiveMs < t0GuestSendMs ||
                t2HostSendMs < t1HostReceiveMs
            ) {
                return false
            }
            val rttMs = (t3GuestReceiveMs - t0GuestSendMs) -
                (t2HostSendMs - t1HostReceiveMs)
            if (rttMs < 0L || rttMs > maxRttMs) return false
            val offsetMs = ((t1HostReceiveMs - t0GuestSendMs) +
                (t2HostSendMs - t3GuestReceiveMs)) / 2L
            // A year of skew is a broken clock, not a room
            // clock worth syncing to.
            if (offsetMs > MAX_CLOCK_OFFSET_MS ||
                offsetMs < -MAX_CLOCK_OFFSET_MS
            ) {
                return false
            }
            samples.addLast(
                Sample(offsetMs, rttMs, t3GuestReceiveMs),
            )
            while (samples.size > maxSamples) samples.removeFirst()
            return true
        }

        /** Current estimate, or null before any usable sample
         *  (callers then keep the legacy single-sample math). */
        @Synchronized
        fun estimate(nowLocalMs: Long): Estimate? {
            samples.removeAll {
                nowLocalMs - it.atLocalMs > maxAgeMs
            }
            if (samples.isEmpty()) return null
            val byRtt = samples.sortedBy { it.rttMs }
            val best = byRtt.take((byRtt.size + 1) / 2)
            val offsets = best.map { it.offsetMs }.sorted()
            val median = if (offsets.size % 2 == 1) {
                offsets[offsets.size / 2]
            } else {
                (offsets[offsets.size / 2 - 1] +
                    offsets[offsets.size / 2]) / 2L
            }
            return Estimate(
                offsetMs = median,
                rttMs = byRtt.first().rttMs,
                samples = samples.size,
            )
        }

        @Synchronized
        fun clear() {
            samples.clear()
        }

        companion object {
            const val MAX_CLOCK_OFFSET_MS: Long =
                366L * 24 * 60 * 60 * 1000
        }
    }
}

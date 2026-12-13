package com.neo.novastream.data

import android.util.Base64
import com.neo.novastream.data.JsonUtil.arr
import com.neo.novastream.data.JsonUtil.bool
import com.neo.novastream.data.JsonUtil.int
import com.neo.novastream.data.JsonUtil.long
import com.neo.novastream.data.JsonUtil.obj
import com.neo.novastream.data.JsonUtil.str
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
 * state. Transport is MQTT over secure WebSocket on a public broker
 * (no account, no cost); every payload is AES-GCM encrypted with a key
 * derived from the room code and the topic is a hash of the code, so
 * other broker users cannot read title/chat/state. Public brokers
 * have no uptime guarantee — the UI says so honestly and a deployable
 * relay is included in the repo (watch-together-relay/).
 *
 * Sync design (Mohammed: NO micro speed correction):
 * host-authoritative state, shared-clock offset estimate, scheduled
 * future start/resume after pre-buffer, pause-the-room when a member
 * buffers, hard seek only on big drift (>1.5s). Target ~0.5s on
 * movies/series; live is best-effort.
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
        val kind: String, // hello|state|buffering|ready|chat|reaction|leave
        val memberId: String,
        val memberName: String = "",
        val isHost: Boolean = false,
        val identity: Identity? = null,
        val positionMs: Long = 0L,
        val playing: Boolean = false,
        val executeAtHostMs: Long = 0L,
        val sentAtHostMs: Long = 0L,
        val seq: Long = 0L,
        val text: String = "",
    )

    data class Candidate(val item: StreamItem, val score: Double)

    private val codeAlphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    fun newRoomCode(random: SecureRandom = SecureRandom()): String {
        fun part(): String = (1..4).map {
            codeAlphabet[random.nextInt(codeAlphabet.length)]
        }.joinToString("")
        return part() + "-" + part()
    }

    fun normalizeCode(code: String): String =
        code.uppercase().filter { it.isLetterOrDigit() }

    fun topicFor(code: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(("streamora-wt-topic:" + normalizeCode(code))
                .toByteArray(Charsets.UTF_8))
        return "streamora/wt/" + digest.joinToString("") { "%02x".format(it) }
    }

    private fun keyFor(code: String): SecretKeySpec {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(("streamora-wt-key:" + normalizeCode(code))
                .toByteArray(Charsets.UTF_8))
        return SecretKeySpec(digest, "AES")
    }

    fun encrypt(code: String, plaintext: String): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyFor(code), GCMParameterSpec(128, iv))
        val body = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv + body, Base64.NO_WRAP)
    }

    fun decrypt(code: String, payload: String): String? = runCatching {
        val raw = Base64.decode(payload, Base64.NO_WRAP)
        val iv = raw.copyOfRange(0, 12)
        val body = raw.copyOfRange(12, raw.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keyFor(code), GCMParameterSpec(128, iv))
        String(cipher.doFinal(body), Charsets.UTF_8)
    }.getOrNull()

    fun encodeMessage(message: Message): String =
        JsonUtil.json.encodeToString(message)

    fun decodeMessage(text: String): Message? =
        runCatching { JsonUtil.json.decodeFromString<Message>(text) }.getOrNull()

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
            if (hideAdult && AdultFilter.isAdult(item.name)) continue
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
            drift > 1_500L -> SyncAction.HARD_SEEK
            else -> SyncAction.NONE
        }
    }

    /** Guest seek target for a resume scheduled [delayMs] ahead. */
    fun scheduledSeekTarget(hostPositionMs: Long, delayMs: Long): Long =
        hostPositionMs + delayMs.coerceAtLeast(0L)
}

/** Minimal MQTT 3.1.1 QoS0 client over secure WebSocket (OkHttp). */
class WatchTogetherClient(
    private val code: String,
    val memberId: String,
    private val onMessage: (WatchTogether.Message) -> Unit,
    private val onStatus: (String) -> Unit,
) {
    private var webSocket: WebSocket? = null
    @Volatile private var connected = false
    private var packetId = 1

    fun connect() {
        val client = OkHttpClient.Builder()
            .pingInterval(20, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url("wss://broker.hivemq.com:8884/mqtt")
            .header("Sec-WebSocket-Protocol", "mqtt")
            .build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                ws.send(mqttConnect(memberId).toByteString())
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                handlePacket(bytes.toByteArray())
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                connected = false
                onStatus("Watch Together connection failed: ${t.message ?: "network"}")
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                connected = false
            }
        })
    }

    private fun handlePacket(data: ByteArray) {
        if (data.isEmpty()) return
        when (data[0].toInt() and 0xF0) {
            0x20 -> { // CONNACK
                connected = true
                webSocket?.send(
                    mqttSubscribe(packetId++, WatchTogether.topicFor(code))
                        .toByteString()
                )
                onStatus("Connected to room")
            }
            0x30 -> { // PUBLISH QoS0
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
                index += 2 + topicLength
                if (index > data.size) return
                val payload = String(
                    data.copyOfRange(index, data.size), Charsets.UTF_8,
                )
                val plain = WatchTogether.decrypt(code, payload) ?: return
                val message = WatchTogether.decodeMessage(plain) ?: return
                if (message.memberId != memberId) onMessage(message)
            }
            else -> Unit
        }
    }

    fun publish(message: WatchTogether.Message) {
        val ws = webSocket ?: return
        val payload = WatchTogether.encrypt(
            code, WatchTogether.encodeMessage(message),
        )
        ws.send(
            mqttPublish(WatchTogether.topicFor(code), payload).toByteString()
        )
    }

    fun disconnect() {
        runCatching { webSocket?.send(byteArrayOf(0xE0.toByte(), 0).toByteString()) }
        runCatching { webSocket?.close(1000, "bye") }
        webSocket = null
        connected = false
    }

    val isConnected: Boolean get() = connected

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
            val body = utf8Field(topic) + payload.toByteArray(Charsets.UTF_8)
            return byteArrayOf(0x30) + encodeLength(body.size) + body
        }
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
        val roomPausedForBuffering: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    var client: WatchTogetherClient? = null
        private set
    val memberId: String =
        "m" + java.util.UUID.randomUUID().toString().take(12)

    fun start(code: String, isHost: Boolean, memberName: String) {
        stop()
        _state.value = State(
            code = code, isHost = isHost, status = "Connecting…",
            members = mapOf(memberId to memberName),
        )
        val created = WatchTogetherClient(
            code = code,
            memberId = memberId,
            onMessage = { message -> onRemoteMessage(message) },
            onStatus = { status ->
                _state.value = _state.value.copy(
                    status = status,
                    connected = status.startsWith("Connected"),
                )
                if (status.startsWith("Connected")) {
                    send(
                        WatchTogether.Message(
                            kind = "hello", memberId = memberId,
                            memberName = memberName, isHost = isHost,
                            sentAtHostMs = System.currentTimeMillis(),
                        )
                    )
                }
            },
        )
        client = created
        created.connect()
    }

    private fun onRemoteMessage(message: WatchTogether.Message) {
        val current = _state.value
        _state.value = when (message.kind) {
            "hello" -> current.copy(
                members = current.members +
                    (message.memberId to message.memberName.ifBlank { "Guest" }),
                hostIdentity = message.identity ?: current.hostIdentity,
            )
            "state" -> current.copy(
                hostIdentity = message.identity ?: current.hostIdentity,
                lastHostState = message,
                members = current.members +
                    (message.memberId to message.memberName.ifBlank { "Host" }),
            )
            "buffering" -> current.copy(roomPausedForBuffering = true)
            "ready" -> current.copy(roomPausedForBuffering = false)
            "chat", "reaction" -> current.copy(
                chat = (current.chat +
                    "${message.memberName.ifBlank { "Guest" }}: ${message.text}")
                    .takeLast(50),
            )
            "leave" -> current.copy(
                members = current.members - message.memberId,
            )
            else -> current
        }
    }

    fun send(message: WatchTogether.Message) {
        client?.publish(message)
    }

    fun noteLocalChat(text: String) {
        _state.value = _state.value.copy(
            chat = (_state.value.chat + "You: $text").takeLast(50),
        )
    }

    fun stop() {
        runCatching {
            send(
                WatchTogether.Message(kind = "leave", memberId = memberId)
            )
        }
        client?.disconnect()
        client = null
        _state.value = State()
    }

    val active: Boolean get() = client != null && _state.value.code.isNotBlank()
}

package com.neo.novastream.data

import java.util.Base64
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
 * buffers, hard seek only on drift over 0.5s. Target ~0.5s on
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
        return Base64.getEncoder().encodeToString(iv + body)
    }

    fun decrypt(code: String, payload: String): String? = runCatching {
        val raw = Base64.getDecoder().decode(payload)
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
 * Coalesce/fragment-safe MQTT packet framer (v1.2.65): WebSocket
 * frames do NOT align with MQTT packets — one frame may carry several
 * packets or half of one. Feed raw bytes, get complete packets out.
 * Pure + unit-tested.
 */
class MqttPacketFramer {
    private var buffer = ByteArray(0)

    @Synchronized
    fun feed(data: ByteArray): List<ByteArray> {
        if (data.isNotEmpty()) buffer += data
        val packets = ArrayList<ByteArray>()
        while (true) {
            val packet = nextPacket() ?: break
            packets.add(packet)
        }
        return packets
    }

    private fun nextPacket(): ByteArray? {
        if (buffer.size < 2) return null
        var index = 1
        var multiplier = 1
        var remaining = 0
        while (true) {
            if (index >= buffer.size) return null // length incomplete
            if (index > 4) { // malformed remaining-length: drop a byte
                buffer = buffer.copyOfRange(1, buffer.size)
                return nextPacket()
            }
            val digit = buffer[index++].toInt() and 0xFF
            remaining += (digit and 0x7F) * multiplier
            multiplier *= 128
            if (digit and 0x80 == 0) break
        }
        val total = index + remaining
        if (buffer.size < total) return null // body incomplete
        val packet = buffer.copyOfRange(0, total)
        buffer = buffer.copyOfRange(total, buffer.size)
        return packet
    }

    @Synchronized fun reset() { buffer = ByteArray(0) }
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
class MqttPublishQueue(private val maxSize: Int = 64) {
    private val queue = ArrayDeque<Pair<String, ByteArray>>()

    @Synchronized
    fun enqueue(kind: String, packet: ByteArray) {
        if (kind == "state" || kind == "hello") {
            queue.removeAll { it.first == kind }
        }
        if (queue.size >= maxSize) queue.removeFirst()
        queue.addLast(kind to packet)
    }

    @Synchronized
    fun drain(): List<ByteArray> {
        val out = queue.map { it.second }
        queue.clear()
        return out
    }

    @Synchronized fun size(): Int = queue.size
    @Synchronized fun clear() = queue.clear()
}

/**
 * Minimal MQTT 3.1.1 QoS0 client over secure WebSocket (OkHttp).
 * v1.2.65 robustness: publishes gated on CONNACK (queued), MQTT
 * PINGREQ every 30s (OkHttp WS pings don't satisfy MQTT keepalive),
 * auto-reconnect with backoff + resubscribe + re-hello (session sends
 * hello on every Connected status), coalesce/fragment-safe framing,
 * unique clientId per connection, checked send() results, friendly
 * status text — never a raw exception like "Broken pipe".
 */
class WatchTogetherClient(
    private val code: String,
    val memberId: String,
    private val onMessage: (WatchTogether.Message) -> Unit,
    private val onStatus: (String) -> Unit,
) {
    private val lock = Any()
    private var webSocket: WebSocket? = null
    @Volatile private var connected = false
    @Volatile private var stopped = false
    private var packetId = 1
    private var generation = 0
    private var reconnectAttempt = 0
    private val framer = MqttPacketFramer()
    private val publishQueue = MqttPublishQueue()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pingJob: Job? = null
    private var reconnectJob: Job? = null
    private val httpClient = OkHttpClient.Builder()
        .pingInterval(20, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    fun connect() {
        stopped = false
        onStatus("Connecting…")
        openSocket()
    }

    private fun openSocket() {
        val gen: Int
        synchronized(lock) {
            if (stopped) return
            gen = ++generation
            connected = false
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
                if (!isCurrent(gen)) return
                if (!ws.send(mqttConnect(clientId).toByteString())) {
                    scheduleReconnect(gen)
                }
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (!isCurrent(gen)) return
                framer.feed(bytes.toByteArray()).forEach { packet ->
                    handlePacket(gen, ws, packet)
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                scheduleReconnect(gen)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                scheduleReconnect(gen)
            }
        })
        synchronized(lock) {
            if (stopped || gen != generation) {
                ws.cancel()
            } else {
                webSocket = ws
            }
        }
    }

    private fun isCurrent(gen: Int): Boolean =
        !stopped && gen == generation

    private fun scheduleReconnect(gen: Int) {
        synchronized(lock) {
            if (stopped || gen != generation) return
            connected = false
            generation++ // invalidate callbacks from the dead socket
            pingJob?.cancel()
            pingJob = null
            webSocket = null
        }
        onStatus("Reconnecting…")
        val attempt = reconnectAttempt++
        val backoffMs = minOf(30_000L, 1_000L shl minOf(attempt, 5))
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(backoffMs)
            if (isActive && !stopped) openSocket()
        }
    }

    private fun startPing(gen: Int, ws: WebSocket) {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (isActive && isCurrent(gen) && connected) {
                delay(30_000L)
                if (!isCurrent(gen) || !connected) break
                if (!ws.send(mqttPingReq().toByteString())) {
                    runCatching { ws.cancel() }
                    scheduleReconnect(gen)
                    break
                }
            }
        }
    }

    private fun handlePacket(gen: Int, ws: WebSocket, data: ByteArray) {
        if (data.isEmpty() || !isCurrent(gen)) return
        when (data[0].toInt() and 0xF0) {
            0x20 -> { // CONNACK
                val returnCode = if (data.size >= 4) data[3].toInt() else -1
                if (returnCode != 0) {
                    runCatching { ws.cancel() }
                    scheduleReconnect(gen)
                    return
                }
                synchronized(lock) {
                    connected = true
                    reconnectAttempt = 0
                }
                val subscribed = ws.send(
                    mqttSubscribe(packetId++, WatchTogether.topicFor(code))
                        .toByteString()
                )
                if (!subscribed) {
                    runCatching { ws.cancel() }
                    scheduleReconnect(gen)
                    return
                }
                // Flush anything queued before CONNACK, in order.
                for (packet in publishQueue.drain()) {
                    if (!ws.send(packet.toByteString())) {
                        publishQueue.enqueue("state", packet)
                        runCatching { ws.cancel() }
                        scheduleReconnect(gen)
                        return
                    }
                }
                startPing(gen, ws)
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
            else -> Unit // SUBACK / PINGRESP / anything else: no-op
        }
    }

    fun publish(message: WatchTogether.Message) {
        if (stopped) return
        val payload = WatchTogether.encrypt(
            code, WatchTogether.encodeMessage(message),
        )
        val packet = mqttPublish(WatchTogether.topicFor(code), payload)
        val ws: WebSocket?
        val ready: Boolean
        synchronized(lock) {
            ws = webSocket
            ready = connected && ws != null
        }
        if (!ready || ws == null) {
            // Gate on CONNACK: queue hello/state/chat until connected.
            publishQueue.enqueue(message.kind, packet)
            return
        }
        if (!ws.send(packet.toByteString())) {
            publishQueue.enqueue(message.kind, packet)
            val gen = generation
            runCatching { ws.cancel() }
            scheduleReconnect(gen)
        }
    }

    fun disconnect() {
        stopped = true
        val ws: WebSocket?
        synchronized(lock) {
            generation++
            connected = false
            ws = webSocket
            webSocket = null
        }
        pingJob?.cancel()
        reconnectJob?.cancel()
        publishQueue.clear()
        framer.reset()
        if (ws != null) {
            runCatching { ws.send(mqttDisconnect().toByteString()) }
            runCatching { ws.close(1000, "bye") }
        }
        scope.cancel()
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
            "buffering" -> (current.bufferingMembers + message.memberId).let {
                current.copy(bufferingMembers = it, roomPausedForBuffering = it.isNotEmpty())
            }
            "ready" -> (current.bufferingMembers - message.memberId).let {
                current.copy(bufferingMembers = it, roomPausedForBuffering = it.isNotEmpty())
            }
            "chat", "reaction" -> current.copy(
                chat = (current.chat +
                    "${message.memberName.ifBlank { "Guest" }}: ${message.text}")
                    .takeLast(50),
            )
            "leave" -> (current.bufferingMembers - message.memberId).let {
                current.copy(
                    members = current.members - message.memberId,
                    bufferingMembers = it,
                    roomPausedForBuffering = it.isNotEmpty(),
                )
            }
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

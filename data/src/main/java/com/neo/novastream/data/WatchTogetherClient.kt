package com.neo.novastream.data

import java.security.KeyPair
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

// Dual-transport client, extracted verbatim from
// WatchTogether.kt (audit J). Same package.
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
    @Volatile private var pendingSubscribeId = -1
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
    // P3: one process-wide client (pool/dispatcher shared);
    // a fresh OkHttpClient per room leaked threads/pools.
    private val httpClient = sharedHttpClient

    fun connect() {
        stopped = false
        // Engine routing: a joined session's live traffic
        // is a user-joined urgent exemption, counted once
        // at session start (SYNC lane) and never gated —
        // heartbeats and sync messages must not wait for
        // a background budget. Only reconnect backoff
        // checks the budget (bounded, see runReconnect).
        PerformanceEngine.noteUrgent(
            PerformanceEngine.Lane.SYNC,
        )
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
            if (isActive && !stopped) {
                runReconnect("wt-reconnect-cloudflare") {
                    openCloudflareSocket()
                }
            }
        }
    }

    /**
     * Reconnect budget check (engine routing batch): the
     * backoff already elapsed; before the attempt, a
     * joined session yields to the SYNC budget only for a
     * bounded moment (checkpoint), then reconnects as a
     * counted urgent exemption. An unbounded checkpoint
     * would strand reconnect for a whole movie (SYNC is
     * never admitted during playback) and break live
     * sync, so the yield is capped and the attempt always
     * happens. Registered routed; a lease bounds the
     * socket-open when a slot is free.
     */
    private suspend fun runReconnect(
        label: String,
        open: () -> Unit,
    ) {
        val decision = reconnectDecision(
            joined = !stopped,
            shouldYield = PerformanceEngine.shouldYield(
                PerformanceEngine.Lane.SYNC,
            ),
        )
        if (decision == ReconnectDecision.STOPPED) return
        val registration = PerformanceEngine.expectRouted(
            PerformanceEngine.Lane.SYNC, label = label,
        )
        try {
            if (decision ==
                ReconnectDecision.YIELD_BOUNDED_THEN_URGENT
            ) {
                try {
                    withTimeoutOrNull(
                        RECONNECT_YIELD_BOUND_MS,
                    ) {
                        PerformanceEngine.checkpoint(
                            PerformanceEngine.Lane.SYNC,
                        )
                    }
                } catch (e: CancellationException) {
                    // Breaker-open abort from checkpoint, or
                    // real cancellation of this job.
                    if (!currentCoroutineContext().isActive) {
                        throw e
                    }
                }
                if (stopped) return
                PerformanceEngine.noteUrgent(
                    PerformanceEngine.Lane.SYNC,
                )
            }
            val lease = PerformanceEngine.tryAcquireLease(
                PerformanceEngine.Lane.SYNC, label = label,
            )
            if (lease == null &&
                decision == ReconnectDecision.PROCEED_ROUTED
            ) {
                // Backpressure race: joined session still
                // reconnects, counted urgent, never delayed.
                PerformanceEngine.noteUrgent(
                    PerformanceEngine.Lane.SYNC,
                )
            }
            if (lease != null) registration.attach(lease)
            try {
                open()
                lease?.close(success = true)
            } catch (e: Throwable) {
                lease?.close(success = false)
                throw e
            }
        } finally {
            registration.close()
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
                // Engine routing: heartbeat tick registered
                // routed (per tick, so the heartbeat audit
                // never sees a stale registration); the
                // ping itself is never delayed or gated
                // while joined.
                val registration =
                    PerformanceEngine.expectRouted(
                        PerformanceEngine.Lane.SYNC,
                        label = "wt-heartbeat",
                    )
                try {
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
                } finally {
                    registration.close()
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
            if (isActive && !stopped) {
                runReconnect("wt-reconnect-mqtt") {
                    openMqttSocket()
                }
            }
        }
    }

    private fun startMqttPing(gen: Int, ws: WebSocket) {
        mqttPingJob?.cancel()
        mqttPingJob = scope.launch {
            while (isActive && isCurrentMqtt(gen) && mqttConnected) {
                delay(30_000L)
                if (!isCurrentMqtt(gen) || !mqttConnected) break
                // Engine routing: per-tick routed
                // registration; ping never delayed/gated
                // while joined (see Cloudflare heartbeat).
                val registration =
                    PerformanceEngine.expectRouted(
                        PerformanceEngine.Lane.SYNC,
                        label = "wt-mqtt-ping",
                    )
                try {
                    // PINGRESP (or any packet) must keep
                    // arriving; a half-open broker socket
                    // otherwise looks connected forever
                    // while sync silently stops.
                    if (System.currentTimeMillis() -
                        lastMqttRxMs > 80_000L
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
                } finally {
                    registration.close()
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
                // Audit2 #32: not connected until SUBACK —
                // flushing/hello before subscribe succeeds
                // loses messages silently.
                synchronized(lock) {
                    packetId = packetId % 65_535 + 1
                    pendingSubscribeId = packetId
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
            }
            0x90 -> { // SUBACK
                // Packet: 0x90 len idHi idLo returnCode.
                val subId = if (data.size >= 5) {
                    ((data[2].toInt() and 0xFF) shl 8) or
                        (data[3].toInt() and 0xFF)
                } else {
                    -1
                }
                val returnCode = if (data.size >= 5) {
                    data[4].toInt() and 0xFF
                } else {
                    0x80
                }
                if (subId != pendingSubscribeId) return
                pendingSubscribeId = -1
                if (returnCode == 0x80) {
                    runCatching { ws.cancel() }
                    scheduleMqttReconnect(gen)
                    return
                }
                synchronized(lock) {
                    mqttConnected = true
                    mqttFlushing = true
                }
                lastMqttRxMs = System.currentTimeMillis()
                // Flush queued publishes in order; mid-flush
                // publishes keep queueing (flushing flag).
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
                // Audit2 #32: retained messages are stale
                // replays from the broker, never live room state.
                if (data[0].toInt() and 0x01 != 0) return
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
            else -> Unit // PINGRESP / anything else: no-op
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
        // Shared client: never shut down its pool/dispatcher;
        // other rooms/process work may still be using it.
    }

    val isConnected: Boolean get() = mqttConnected || cloudflareConnected

    enum class ReconnectDecision {
        PROCEED_ROUTED,
        YIELD_BOUNDED_THEN_URGENT,
        STOPPED,
    }

    companion object {
        /** Bounded reconnect yield: long enough for a
         *  scroll/degraded budget to clear, short enough
         *  that a joined session reconnects promptly even
         *  during playback (where SYNC never admits). */
        const val RECONNECT_YIELD_BOUND_MS = 1_000L

        /**
         * Pure reconnect-yield policy (engine routing
         * batch): not joined = no attempt; joined with a
         * clear budget = proceed routed under a lease;
         * joined with a closed budget = bounded yield,
         * then reconnect as counted urgent. There is no
         * decision that strands a joined session.
         */
        fun reconnectDecision(
            joined: Boolean,
            shouldYield: Boolean,
        ): ReconnectDecision = when {
            !joined -> ReconnectDecision.STOPPED
            shouldYield ->
                ReconnectDecision.YIELD_BOUNDED_THEN_URGENT
            else -> ReconnectDecision.PROCEED_ROUTED
        }

        private val sharedHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .pingInterval(20, java.util.concurrent.TimeUnit.SECONDS)
            .build()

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

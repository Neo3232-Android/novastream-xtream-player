package com.neo.novastream.data


// MQTT packet framer + publish queue, extracted verbatim
// from WatchTogether.kt (audit J). Same package.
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

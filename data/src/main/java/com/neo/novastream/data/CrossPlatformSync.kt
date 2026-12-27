package com.neo.novastream.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Cross-platform Streamora Sync protocol compatibility (audit
 * P2, subset G) — the Android side of the contract iOS, Samsung
 * TV and Windows implement against. Pure logic over the
 * existing Bridge records; no transport, no UI.
 *
 * The contract, for every platform implementer:
 *  - Collections are exactly [BridgeCrypto.COLLECTIONS]
 *    (favorites/progress/history/settings). Downloads,
 *    recordings, EPG reminders and credentials NEVER sync —
 *    they are device-local on every platform.
 *  - A record may carry compatibility metadata inside its
 *    `data` object: `xp_protocol` (int), `xp_platform`
 *    ("android"|"ios"|"tv"|"windows"), `xp_app` (version
 *    string), `xp_caps` (comma-separated capability tokens).
 *    Records written before this contract have none of these
 *    and read as protocol 0 / platform unknown — still fully
 *    applicable.
 *  - A record from a NEWER protocol than this build supports
 *    is HELD, not applied and not dropped: it stays in the
 *    shadow/vault untouched (same treatment BridgeSync gives
 *    unknown-profile rows) until an app update understands it.
 *  - Unknown fields inside `data` are preserved verbatim when
 *    a record is rewritten locally, so an older app can never
 *    strip a newer platform's fields by syncing.
 *  - Last-writer-wins compares `updatedAt` (ISO-8601 UTC, as
 *    BridgeCrypto.timestamp writes); exact ties break by
 *    deviceId so every platform picks the same winner.
 */
object CrossPlatformSync {

    /** Protocol this build writes and can apply. */
    const val PROTOCOL = 1

    const val KEY_PROTOCOL = "xp_protocol"
    const val KEY_PLATFORM = "xp_platform"
    const val KEY_APP = "xp_app"
    const val KEY_CAPS = "xp_caps"

    enum class Platform(val wire: String) {
        ANDROID("android"),
        IOS("ios"),
        TV("tv"),
        WINDOWS("windows"),
        UNKNOWN("unknown"),
        ;

        companion object {
            fun fromWire(value: String?): Platform =
                entries.firstOrNull { it.wire == value?.lowercase() }
                    ?: UNKNOWN
        }
    }

    /** Capabilities this build advertises. Tokens are additive:
     *  a platform that does not know a token ignores it. */
    val CAPABILITIES: Set<String> = setOf(
        "favorites", "progress", "history", "settings",
        "viewer-profiles", "tombstones",
    )

    data class Meta(
        val protocol: Int,
        val platform: Platform,
        val appVersion: String,
        val capabilities: Set<String>,
    ) {
        /** Pre-contract record (no xp_* fields at all). */
        val isLegacy: Boolean get() = protocol == 0
    }

    /** Read compatibility metadata; never throws on junk. */
    fun metaOf(record: BridgeRecord): Meta {
        val data = record.data
        val protocol = data[KEY_PROTOCOL]
            ?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
            ?: data[KEY_PROTOCOL]
                ?.let {
                    runCatching { it.jsonPrimitive.contentOrNull }
                        .getOrNull()
                }?.toIntOrNull()
            ?: 0
        val caps = data[KEY_CAPS]
            ?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
            .orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        return Meta(
            protocol = protocol.coerceAtLeast(0),
            platform = Platform.fromWire(
                data[KEY_PLATFORM]
                    ?.let {
                        runCatching { it.jsonPrimitive.contentOrNull }
                            .getOrNull()
                    },
            ),
            appVersion = data[KEY_APP]
                ?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
                .orEmpty(),
            capabilities = caps,
        )
    }

    /**
     * Stamp [record] as written by this platform/build. Existing
     * data fields (including unknown ones from other platforms)
     * are kept; only the xp_* keys are overwritten.
     */
    fun stamp(
        record: BridgeRecord,
        platform: Platform = Platform.ANDROID,
        appVersion: String,
        capabilities: Set<String> = CAPABILITIES,
    ): BridgeRecord = record.copy(
        data = buildJsonObject {
            for ((key, value) in record.data) put(key, value)
            put(KEY_PROTOCOL, PROTOCOL)
            put(KEY_PLATFORM, platform.wire)
            put(KEY_APP, appVersion)
            put(KEY_CAPS, capabilities.sorted().joinToString(","))
        },
    )

    enum class ApplyDecision {
        /** Safe to apply to local state. */
        APPLY,

        /** From a newer protocol: keep in shadow, do not apply,
         *  do not delete — an app update may understand it. */
        HOLD_NEWER_PROTOCOL,
    }

    fun decisionFor(record: BridgeRecord): ApplyDecision =
        if (metaOf(record).protocol > PROTOCOL) {
            ApplyDecision.HOLD_NEWER_PROTOCOL
        } else {
            ApplyDecision.APPLY
        }

    /** Partition a collection into applicable vs held records. */
    fun partition(
        records: Map<String, BridgeRecord>,
    ): Pair<Map<String, BridgeRecord>, Map<String, BridgeRecord>> {
        val apply = LinkedHashMap<String, BridgeRecord>()
        val hold = LinkedHashMap<String, BridgeRecord>()
        for ((id, record) in records) {
            if (decisionFor(record) == ApplyDecision.APPLY) {
                apply[id] = record
            } else {
                hold[id] = record
            }
        }
        return apply to hold
    }

    /**
     * Rewrite [localData] over a record previously written by
     * another platform without stripping fields this build does
     * not know: keys in [knownKeys] take the local value (or are
     * removed when absent locally — a deliberate local delete),
     * every other remote key survives verbatim.
     */
    fun mergePreservingUnknown(
        localData: JsonObject,
        remoteData: JsonObject,
        knownKeys: Set<String>,
    ): JsonObject = buildJsonObject {
        for ((key, value) in remoteData) {
            if (key !in knownKeys) put(key, value)
        }
        for ((key, value) in localData) put(key, value)
    }

    data class Negotiation(
        /** Protocol both sides can speak. */
        val commonProtocol: Int,
        /** Capabilities present on both sides. */
        val commonCapabilities: Set<String>,
        /** True when the peer is newer: sync still proceeds for
         *  applicable records, newer ones are held. */
        val peerIsNewer: Boolean,
    )

    /** Negotiate against the newest peer metadata seen in a
     *  vault (callers pass metaOf() for the records they read). */
    fun negotiate(peerMetas: List<Meta>): Negotiation {
        if (peerMetas.isEmpty()) {
            return Negotiation(PROTOCOL, CAPABILITIES, peerIsNewer = false)
        }
        val peerProtocol = peerMetas.maxOf { it.protocol }
        val peerCaps = peerMetas
            .filter { it.capabilities.isNotEmpty() }
            .map { it.capabilities }
            .reduceOrNull { acc, caps -> acc intersect caps }
            ?: emptySet()
        return Negotiation(
            commonProtocol = minOf(PROTOCOL, peerProtocol),
            // A legacy peer advertises nothing; fall back to the
            // base collections every build has always synced.
            commonCapabilities = if (peerCaps.isEmpty()) {
                setOf("favorites", "progress", "history", "settings")
            } else {
                CAPABILITIES intersect peerCaps
            },
            peerIsNewer = peerProtocol > PROTOCOL,
        )
    }

    /**
     * Deterministic last-writer-wins: newer updatedAt wins;
     * exact ties break by deviceId (lexicographically larger),
     * then by tombstone (a delete beats a same-instant edit so
     * deleted rows cannot resurrect). Returns the winner.
     */
    fun winner(first: BridgeRecord, second: BridgeRecord): BridgeRecord {
        // Audit2 #30: clamp far-future clocks before comparing;
        // clamped-equal falls to deviceId, never raw updatedAt.
        val cap = System.currentTimeMillis() + 86_400_000L
        val ta = minOf(BridgeCrypto.timestampMs(first.updatedAt), cap)
        val tb = minOf(BridgeCrypto.timestampMs(second.updatedAt), cap)
        if (ta != tb) {
            return if (ta > tb) first else second
        }
        if (first.deviceId != second.deviceId) {
            return if (first.deviceId > second.deviceId) first else second
        }
        return if (first.deleted == second.deleted || first.deleted) {
            first
        } else {
            second
        }
    }

    /** Collections that must never be created by any platform. */
    val LOCAL_ONLY = setOf(
        "downloads", "recordings", "reminders", "credentials",
        "profiles", "epg",
    )

    fun isSyncableCollection(name: String): Boolean =
        name in BridgeCrypto.COLLECTIONS && name !in LOCAL_ONLY

    /** True when [data] carries a field that must never leave
     *  the device (defence in depth beside BridgeCrypto's own
     *  forbidden-field scan). */
    fun containsLocalOnlyField(data: JsonObject): Boolean =
        data.keys.any { key ->
            val lower = key.lowercase()
            lower in LOCAL_ONLY ||
                "password" in lower || "token" in lower ||
                "mac" in lower.split('_') || "stream_url" in lower
        }

    /** Convenience for tests/callers building a record's data. */
    fun dataOf(vararg pairs: Pair<String, String>): JsonObject =
        buildJsonObject { for ((k, v) in pairs) put(k, JsonPrimitive(v)) }
}

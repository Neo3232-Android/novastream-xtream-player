package com.neo.novastream.ui

import com.neo.novastream.data.AppLog
import com.neo.novastream.data.SyncRepository
import com.neo.novastream.data.BridgeCrypto
import com.neo.novastream.data.BridgeLocalState
import com.neo.novastream.data.BridgeState
import com.neo.novastream.data.BridgeSync
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Private Bridge settings state, split out of [UiState] so sync
 * status ticks recompose only the Settings card. The pairing code
 * is shown only there; it is never logged or exported.
 */
data class BridgeUiState(
    val enabled: Boolean = false,
    val pairingCode: String = "",
    val lastSyncedAtMs: Long = 0L,
    val status: String = "off",
    val error: String = "",
    val deviceName: String = "This phone",
    val deviceNames: List<String> = emptyList(),
    val syncing: Boolean = false,
)

/**
 * Streamora Sync feature ViewModel (audit ViewModel-extraction
 * batch): owns Bridge local state, pairing code, scheduling and
 * the sync loop, extracted verbatim from AppViewModel. The host
 * (AppViewModel) supplies catalog/user snapshots, readiness,
 * watching state and persistence; behaviour is unchanged —
 * sync on open/change, never during playback, fingerprint-checked
 * so it settles instead of looping.
 */
class SyncViewModel(
    private val host: Host,
    private val syncRepository: SyncRepository,
) {

    interface Host {
        val scope: CoroutineScope
        fun snapshot(): BridgeSync.Snapshot
        fun dataReady(): Boolean
        fun watching(): Boolean
        suspend fun applyApplied(applied: BridgeSync.Applied)
        suspend fun saveLocal(state: BridgeLocalState)
        fun encryptCode(code: String): String?
    }

    private val _uiState = MutableStateFlow(BridgeUiState())
    val uiState: StateFlow<BridgeUiState> = _uiState.asStateFlow()

    // Audit2 #9: mutated from UI + IO sync job; volatile so
    // neither side reads a stale snapshot.
    @Volatile var local: BridgeLocalState = BridgeLocalState()
        private set
    @Volatile var pairingCode: String = ""
        private set
    @Volatile var ready = false
        private set
    @Volatile private var openSyncQueued = false
    @Volatile private var job: Job? = null
    @Volatile private var scheduleJob: Job? = null
    @Volatile private var pending = false
    @Volatile var applying = false
    @Volatile private var generation = 0
    // Phase 5 vault-switch atomicity: generation + pairingCode
    // + local mutate only under vaultLock, and a sync commits
    // its result only inside the same lock after rechecking
    // its start generation — a vault switch during apply can
    // no longer be overwritten by the old vault's shadow /
    // lastLocalIds (contamination of the new vault). Saves
    // are serialized and epoch-checked at write time, so a
    // stale save queued before a switch is dropped instead of
    // landing after the new vault's save.
    private val vaultLock = Any()
    private val saveMutex = Mutex()
    @Volatile private var lastFingerprint: String = ""
    @Volatile private var lastAcceptedStored: BridgeLocalState? = null
    private var cachedShadow: BridgeState? = null
    private var cachedDeviceNames: List<String> = emptyList()

    /** Stored-state collector entry (AppViewModel init). */
    fun onStored(stored: BridgeLocalState, decryptedCode: String) {
        if (ready && stored == local) {
            lastAcceptedStored = stored
            return
        }
        // Stale echo of an older save must not undo a newer
        // local state not yet echoed back.
        val accepted = lastAcceptedStored
        if (accepted != null && local != accepted &&
            stored != local
        ) {
            return
        }
        lastAcceptedStored = stored
        local = stored
        pairingCode = decryptedCode
        ready = true
        if (local.deviceId.isBlank() || local.deviceName.isBlank()) {
            local = local.copy(
                deviceId = local.deviceId.ifBlank {
                    UUID.randomUUID().toString()
                },
                deviceName = local.deviceName.ifBlank { deviceName() },
            )
            persistLocal()
        }
        publish()
        maybeQueueOpen()
    }

    /** Playback start/stop: sync never competes with playback. */
    fun onWatchingChanged(watching: Boolean) {
        if (watching) {
            if (local.enabled) {
                pending = true
                scheduleJob?.cancel()
                job?.cancel()
            }
        } else if (pending) {
            schedule(delayMs = 1_200L, checkFingerprint = false)
        }
    }

    fun ensureDeviceId(): String =
        local.deviceId.ifBlank {
            UUID.randomUUID().toString().also {
                local = local.copy(deviceId = it)
            }
        }

    fun deviceName(): String {
        val manufacturer = android.os.Build.MANUFACTURER.orEmpty().trim()
        val model = android.os.Build.MODEL.orEmpty().trim()
        return listOf(manufacturer, model)
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .joinToString(" ")
            .ifBlank { "This phone" }
    }

    fun publish(syncing: Boolean = job?.isActive == true) {
        if (cachedShadow === local.shadow) {
            val next = BridgeUiState(
                enabled = local.enabled,
                pairingCode = BridgeCrypto.formatPairingCode(pairingCode),
                lastSyncedAtMs = local.lastSyncedAtMs,
                status = local.status,
                error = local.error,
                deviceName = local.deviceName.ifBlank { "This phone" },
                deviceNames = cachedDeviceNames,
                syncing = syncing,
            )
            if (_uiState.value != next) _uiState.value = next
            return
        }
        val deviceNames = local.shadow.settings.values
            .filter {
                !it.deleted &&
                    (it.data["kind"] as? kotlinx.serialization.json.JsonPrimitive)
                        ?.content == "device"
            }
            .sortedByDescending {
                BridgeCrypto.timestampMs(it.updatedAt)
            }
            .map {
                (it.data["name"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content.orEmpty().ifBlank { "Device" }
            }
            .distinct()
        cachedShadow = local.shadow
        cachedDeviceNames = deviceNames
        _uiState.value = BridgeUiState(
            enabled = local.enabled,
            pairingCode = BridgeCrypto.formatPairingCode(pairingCode),
            lastSyncedAtMs = local.lastSyncedAtMs,
            status = local.status,
            error = local.error,
            deviceName = local.deviceName.ifBlank { "This phone" },
            deviceNames = deviceNames,
            syncing = syncing,
        )
    }

    /** True only while [epoch]/[code] still own the vault. */
    private fun isCurrent(epoch: Int, code: String): Boolean =
        synchronized(vaultLock) {
            epoch == generation && code == pairingCode &&
                local.enabled
        }

    /** Mutate local only if [epoch] still owns the vault. */
    private fun updateLocalIfCurrent(
        epoch: Int,
        transform: (BridgeLocalState) -> BridgeLocalState,
    ): Boolean = synchronized(vaultLock) {
        if (epoch != generation) {
            false
        } else {
            local = transform(local)
            true
        }
    }

    /**
     * Serialized, epoch-checked save: writes only if [epoch]
     * is still the current generation when the write runs.
     * Returns whether the state was written.
     */
    private suspend fun persistLocalNow(
        state: BridgeLocalState,
        epoch: Int,
    ): Boolean = saveMutex.withLock {
        if (epoch != generation) {
            false
        } else {
            host.saveLocal(state)
            true
        }
    }

    private fun persistLocal(
        state: BridgeLocalState = local,
        epoch: Int = generation,
    ) {
        host.scope.launch {
            runCatching { persistLocalNow(state, epoch) }
                .onFailure {
                    AppLog.w("bridge") { "saveLocal failed" }
                }
        }
    }

    fun maybeQueueOpen() {
        if (openSyncQueued || !host.dataReady()) return
        openSyncQueued = true
        if (local.enabled && pairingCode.isNotBlank()) {
            schedule(delayMs = 900L, checkFingerprint = false)
        }
    }

    /**
     * Sync on open and on local change, debounced. Never during
     * playback: a change made while watching only marks the sync
     * pending, and [setWatching] resumes it after player exit.
     */
    fun schedule(
        delayMs: Long = 2_500L,
        checkFingerprint: Boolean = true,
    ) {
        if (!local.enabled || pairingCode.isBlank() ||
            applying
        ) {
            return
        }
        if (host.watching()) {
            pending = true
            return
        }
        pending = true
        scheduleJob?.cancel()
        scheduleJob = host.scope.launch {
            delay(delayMs)
            if (!pending || host.watching()) return@launch
            // Fingerprint canonicalises favorites/history/settings;
            // never do that synchronously on the caller (main)
            // thread for every mutation (v1.2.192 smoothness).
            if (checkFingerprint &&
                lastFingerprint.isNotBlank() && host.dataReady()
            ) {
                val snapshot = host.snapshot()
                val fingerprint = withContext(Dispatchers.Default) {
                    BridgeSync.fingerprint(snapshot)
                }
                if (fingerprint == lastFingerprint) {
                    pending = false
                    return@launch
                }
            }
            if (pending && !host.watching()) {
                // Zero-stutter (v1.2.219): scheduled sync waits
                // for scroll/poster idle; explicit Sync now
                // bypasses via startSync(explicit = true).
                // Phase 3: scheduled sync waits at the
                // engine door (player/SeeAll/degraded defer
                // it); explicit Sync now is urgent below.
                com.neo.novastream.data.PerformanceEngine
                    .awaitAdmission(
                        com.neo.novastream.data
                            .PerformanceEngine.Lane.SYNC,
                        staggerMs = 900L,
                    )
                if (pending && !host.watching()) startSync()
            }
        }
    }

    fun syncNow() {
        if (!local.enabled || pairingCode.isBlank()) return
        if (host.watching()) {
            pending = true
            local = local.copy(status = "waiting")
            publish()
            return
        }
        pending = true
        // User tapped Sync now: urgent, counted as such.
        com.neo.novastream.data.PerformanceEngine.noteUrgent(
            com.neo.novastream.data.PerformanceEngine.Lane.SYNC,
        )
        startSync()
    }

    private fun startSync() {
        if (job?.isActive == true) {
            pending = true
            return
        }
        if (!local.enabled || pairingCode.isBlank() ||
            !host.dataReady() || host.watching()
        ) {
            pending = local.enabled &&
                pairingCode.isNotBlank()
            return
        }
        pending = false
        lateinit var selfJob: Job
        // Capture vault identity atomically (Phase 5).
        val (startGeneration, code, localAtStart) =
            synchronized(vaultLock) {
                local = local.copy(status = "syncing", error = "")
                Triple(generation, pairingCode, local)
            }
        val snapshotAtStart = host.snapshot()
        publish(syncing = true)
        selfJob = host.scope.launch(Dispatchers.IO) {
            try {
                val prepared = withContext(Dispatchers.Default) {
                    BridgeSync.prepareLocal(
                        snapshotAtStart, localAtStart,
                        System.currentTimeMillis(),
                    )
                }
                val result = syncRepository.syncNow(
                    code, prepared.state,
                    // Join: typo'd code fails, never creates.
                    requireExisting =
                        localAtStart.preferRemoteOnFirstSync,
                )
                ensureActive()
                if (!isCurrent(startGeneration, code)) {
                    return@launch
                }
                if (host.watching()) {
                    pending = true
                    updateLocalIfCurrent(startGeneration) {
                        it.copy(status = "waiting")
                    }
                    publish(syncing = false)
                    return@launch
                }
                // Re-merge whatever changed locally while the network
                // call ran, so applying the result can never undo a
                // newer favorite/progress/settings edit.
                val currentSnapshot = host.snapshot()
                val nowMs = System.currentTimeMillis()
                val currentPrepared = withContext(Dispatchers.Default) {
                    BridgeSync.prepareLocal(
                        currentSnapshot, localAtStart, nowMs,
                    )
                }
                // Cross-platform winner rule (integration K):
                // identical tie-breaks on every platform.
                val merged = BridgeSync.normalize(
                    BridgeSync.mergeCrossPlatform(
                        result.state, currentPrepared.state, nowMs,
                    ),
                    nowMs,
                    currentSnapshot.deviceId,
                )
                val applied = withContext(Dispatchers.Default) {
                    BridgeSync.applyMerged(currentSnapshot, merged, nowMs)
                }
                ensureActive()
                if (!isCurrent(startGeneration, code) ||
                    host.watching()
                ) {
                    if (host.watching() && local.enabled) {
                        pending = true
                    }
                    return@launch
                }
                withContext(Dispatchers.Main) {
                    host.applyApplied(applied)
                }
                // Phase 5: RECHECK after apply. A vault switch
                // (generate/join/disable) during applyApplied
                // bumps generation and resets local; committing
                // the old merged shadow/lastLocalIds now would
                // contaminate the new vault and persist over
                // it. Commit only inside vaultLock while this
                // generation still owns the vault.
                val committed = synchronized(vaultLock) {
                    if (startGeneration != generation ||
                        code != pairingCode || !local.enabled
                    ) {
                        null
                    } else {
                        local = local.copy(
                            status = "synced",
                            error = "",
                            lastSyncedAtMs = nowMs,
                            lastVersion = result.version,
                            preferRemoteOnFirstSync = false,
                            shadow = merged,
                            lastLocalIds = applied.representedIds,
                        )
                        local
                    }
                } ?: return@launch
                if (!persistLocalNow(committed, startGeneration)) {
                    return@launch
                }
                val appliedSnapshot = host.snapshot()
                val fingerprint = withContext(Dispatchers.Default) {
                    BridgeSync.fingerprint(appliedSnapshot)
                }
                synchronized(vaultLock) {
                    if (startGeneration == generation) {
                        lastFingerprint = fingerprint
                    }
                }
                if (isCurrent(startGeneration, code)) {
                    publish(syncing = false)
                }
                // Normalization tombstones or edits made during the
                // sync still need one more push to reach the vault.
                if (isCurrent(startGeneration, code) &&
                    (BridgeSync.hasMeaningfulDifference(
                        merged, result.state,
                    ) ||
                        currentPrepared.fingerprint !=
                        prepared.fingerprint)
                ) {
                    pending = true
                }
            } catch (e: CancellationException) {
                if (updateLocalIfCurrent(startGeneration) {
                        if (it.enabled) {
                            it.copy(
                                status = if (host.watching()) {
                                    "waiting"
                                } else {
                                    "ready"
                                },
                            )
                        } else {
                            it
                        }
                    } && local.enabled
                ) {
                    pending = true
                    publish(syncing = false)
                }
                throw e
            } catch (e: Exception) {
                if (startGeneration == generation) {
                    val message = when (e) {
                        is com.neo.novastream.data.BridgeHttpException ->
                            "Streamora Sync server error (HTTP ${e.status})"
                        is javax.crypto.AEADBadTagException ->
                            "Could not decrypt this vault — check the pairing code"
                        is java.net.UnknownHostException,
                        is java.net.SocketTimeoutException ->
                            "No connection to Streamora Sync"
                        else -> "Sync failed — tap Sync now to retry"
                    }
                    var errorState: BridgeLocalState? = null
                    updateLocalIfCurrent(startGeneration) {
                        it.copy(
                            status = "error", error = message,
                        ).also { next -> errorState = next }
                    }
                    errorState?.let { state ->
                        runCatching {
                            persistLocalNow(state, startGeneration)
                        }.onFailure {
                            AppLog.w("bridge") {
                                "saveLocal after sync error failed"
                            }
                        }
                    }
                    publish(syncing = false)
                    AppLog.w("bridge") {
                        "sync failed: ${e.javaClass.simpleName}"
                    }
                }
            } finally {
                // Only clear our own job, never a newer one.
                if (job === selfJob) job = null
                if (pending && local.enabled &&
                    !host.watching()
                ) {
                    // Fingerprint-checked: if nothing really
                    // changed since the applied state, this stops
                    // instead of syncing forever.
                    schedule(delayMs = 1_200L)
                } else {
                    publish(syncing = false)
                }
            }
        }
        job = selfJob
    }

    private fun saveLocal() {
        // Capture state+epoch atomically; the serialized
        // writer drops it if a vault switch superseded it.
        val (state, epoch) = synchronized(vaultLock) {
            local to generation
        }
        persistLocal(state, epoch)
        publish()
    }

    fun setEnabled(enabled: Boolean) {
        if (enabled && pairingCode.isBlank()) {
            generateCode()
            return
        }
        synchronized(vaultLock) {
            generation++
            local = local.copy(
                enabled = enabled,
                status = if (enabled) "ready" else "off",
                error = "",
                deviceId = local.deviceId.ifBlank {
                    UUID.randomUUID().toString()
                },
                deviceName = local.deviceName.ifBlank {
                    deviceName()
                },
            )
        }
        if (!enabled) {
            pending = false
            scheduleJob?.cancel()
            job?.cancel()
        }
        saveLocal()
        if (enabled) {
            schedule(delayMs = 600L, checkFingerprint = false)
        }
    }

    /** Create a fresh vault on this device; other devices join it. */
    fun generateCode(): Boolean {
        val code = BridgeCrypto.generatePairingCode()
        val encrypted = host.encryptCode(code)
        if (encrypted.isNullOrBlank()) {
            local = local.copy(
                status = "error",
                error = "Could not store the pairing code safely",
            )
            publish()
            return false
        }
        // Vault switch is atomic vs a sync commit (Phase 5):
        // generation/code/local change together under the lock,
        // so an in-flight old-vault sync either committed fully
        // before this or is rejected by its post-apply recheck.
        synchronized(vaultLock) {
            generation++
            pairingCode = code
            lastFingerprint = ""
            local = local.copy(
                enabled = true,
                pairingCodeEnc = encrypted,
                deviceId = local.deviceId.ifBlank {
                    UUID.randomUUID().toString()
                },
                deviceName = local.deviceName.ifBlank {
                    deviceName()
                },
                lastSyncedAtMs = 0L,
                lastVersion = 0L,
                status = "ready",
                error = "",
                preferRemoteOnFirstSync = false,
                shadow = com.neo.novastream.data.BridgeState(),
                lastLocalIds = emptyMap(),
            )
        }
        scheduleJob?.cancel()
        job?.cancel()
        saveLocal()
        schedule(delayMs = 600L, checkFingerprint = false)
        return true
    }

    /** Join an existing vault; remote records win the first merge. */
    fun join(codeInput: String): Boolean {
        if (!BridgeCrypto.isValidPairingCode(codeInput)) return false
        val code = BridgeCrypto.formatPairingCode(codeInput)
        val encrypted = host.encryptCode(code)
        if (encrypted.isNullOrBlank()) {
            local = local.copy(
                status = "error",
                error = "Could not store the pairing code safely",
            )
            publish()
            return false
        }
        // Vault switch is atomic vs a sync commit (Phase 5):
        // generation/code/local change together under the lock,
        // so an in-flight old-vault sync either committed fully
        // before this or is rejected by its post-apply recheck.
        synchronized(vaultLock) {
            generation++
            pairingCode = code
            lastFingerprint = ""
            local = local.copy(
                enabled = true,
                pairingCodeEnc = encrypted,
                deviceId = local.deviceId.ifBlank {
                    UUID.randomUUID().toString()
                },
                deviceName = local.deviceName.ifBlank {
                    deviceName()
                },
                lastSyncedAtMs = 0L,
                lastVersion = 0L,
                status = "ready",
                error = "",
                preferRemoteOnFirstSync = true,
                shadow = com.neo.novastream.data.BridgeState(),
                lastLocalIds = emptyMap(),
            )
        }
        scheduleJob?.cancel()
        job?.cancel()
        saveLocal()
        schedule(delayMs = 600L, checkFingerprint = false)
        return true
    }

}

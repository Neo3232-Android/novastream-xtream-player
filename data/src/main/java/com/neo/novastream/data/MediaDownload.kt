@file:OptIn(androidx.media3.common.util.UnstableApi::class)
@file:Suppress("UnsafeOptInUsageError")

package com.neo.novastream.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.IBinder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import com.neo.novastream.data.DeepLink.Companion.withDeepLink
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.withPermit
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Live progress of an in-app (segmented) download. */
data class MediaDownloadProgress(
    val doneBytes: Long = 0L,
    val totalBytes: Long = 0L,
    /** "queued" | "waiting" | "paused" | "running" | "done" |
     *  "failed" | "stopped" */
    val state: String = "running",
    /** Friendly failure/wait detail (never a raw exception / URL). */
    val message: String = "",
)

/** How a download attempt ended, so the UI can explain failures.
 *  YIELDED = the gate blocked mid-transfer (pause / Wi-Fi-only /
 *  storage cap / a higher-priority stream took the connection):
 *  the socket is closed, the .part is kept for exact resume, and
 *  the caller must wait for the gate WITHOUT holding the queue
 *  permit, then requeue (audit2 #2 + #8). */
enum class DownloadOutcome {
    SUCCESS, FAILED, HTML_REJECTED, NO_SPACE, YIELDED,
}

/** A finished download's final home, for the ViewModel to merge
 *  into its entry (SAF document URI + size). */
data class CompletedDownload(
    val id: Long,
    val storageUri: String = "",
    val sizeBytes: Long = 0L,
    val message: String = "",
)

/**
 * Registry for Streamora's own downloads (negative downloadIds in
 * DownloadEntry; positive ids are legacy system DownloadManager ones).
 */
object MediaDownloads {
    private val _progress =
        MutableStateFlow<Map<Long, MediaDownloadProgress>>(emptyMap())
    val progress: StateFlow<Map<Long, MediaDownloadProgress>> = _progress

    private val jobs = ConcurrentHashMap<Long, Job>()

    /** One active download at a time; season downloads queue here. */
    val gate = Semaphore(1)

    // ---- Pause / resume (Batch D) ---------------------------------
    // Pausing keeps the job (and its in-memory credential URL)
    // alive; the chunk loops suspend in the download gate until
    // resumed, so Resume is instant and the .part identity/resume
    // rules are untouched. Stop/cancel still tear the job down.
    private val _pausedIds = MutableStateFlow<Set<Long>>(emptySet())
    val pausedIds: StateFlow<Set<Long>> = _pausedIds

    fun isPaused(id: Long): Boolean = id in _pausedIds.value

    fun pause(id: Long) {
        _pausedIds.update { it + id }
        // Close the provider socket NOW (audit #22): a paused
        // download parked in a slow read otherwise holds the
        // limit-1 slot until the next chunk / read timeout.
        // The transfer yields and requeues behind the gate.
        SegmentedDownloader.cancelActiveCalls(id)
        _progress.update { current ->
            val existing = current[id]
            if (existing != null &&
                (existing.state == "running" ||
                    existing.state == "queued" ||
                    existing.state == "waiting")
            ) {
                current + (id to existing.copy(
                    state = "paused",
                    message = "Paused — tap Resume to continue.",
                ))
            } else {
                current
            }
        }
    }

    fun resume(id: Long) {
        _pausedIds.update { it - id }
    }

    /** Restore persisted paused queue after process death. */
    fun restorePaused(ids: Set<Long>) {
        if (ids.isEmpty()) return
        _pausedIds.update { it + ids }
        _progress.update { current ->
            current + ids.associateWith { id ->
                (current[id] ?: MediaDownloadProgress()).copy(
                    state = "paused",
                    message = "Paused — tap Resume to continue.",
                )
            }
        }
    }

    fun clearPaused(id: Long) {
        _pausedIds.update { it - id }
    }

    // ---- Completions (Batch D SAF move) ---------------------------
    // The service reports where each finished file landed; the
    // ViewModel merges it into the persisted entry. StateFlow
    // replay makes a ViewModel recreated after completion still
    // apply it (idempotently).
    private val _completions =
        MutableStateFlow<Map<Long, CompletedDownload>>(emptyMap())
    val completions: StateFlow<Map<Long, CompletedDownload>> =
        _completions

    fun recordCompletion(completed: CompletedDownload) {
        _completions.update { it + (completed.id to completed) }
    }

    /**
     * Atomically claim [id] for [job]; false when a live (queued,
     * running or still-cancelling) job already owns it, so a
     * duplicate start can never run two writers on one .part.
     * A completed leftover is replaced. Register the LAZY job
     * before starting it: registering after launch races with a
     * fast finish, whose unregister would run first and leak a
     * dead job in the map (and make later cancels no-ops).
     */
    fun tryRegister(id: Long, job: Job): Boolean {
        var registered = false
        jobs.compute(id) { _, existing ->
            if (existing == null || existing.isCompleted) {
                registered = true
                job
            } else {
                existing
            }
        }
        return registered
    }

    /** Remove only if [job] is still the owner (a retry may have
     *  replaced a completed leftover in the meantime). */
    fun unregister(id: Long, job: Job) {
        jobs.remove(id, job)
    }

    fun update(id: Long, progress: MediaDownloadProgress) {
        // Atomic read-modify-write: parallel progress callbacks
        // must not clobber each other's entries.
        _progress.update { it + (id to progress) }
    }

    fun clearProgress(id: Long) {
        _progress.update { it - id }
    }

    /**
     * Mark failed only when an entry still exists. User cancel
     * removes the entry first, so a cancelled job must not
     * resurrect it as "failed"; a system stop/timeout leaves the
     * entry behind, and it must not stay stuck on "running".
     */
    fun failIfPresent(id: Long) {
        _progress.update { current ->
            val existing = current[id]
            if (existing != null &&
                (existing.state == "queued" || existing.state == "running" ||
                    existing.state == "waiting" ||
                    existing.state == "paused")
            ) {
                current + (id to existing.copy(
                    state = "failed",
                    message = "Tap Retry to resume this download.",
                ))
            } else {
                // Preserve done/failed and, importantly, a user
                // "stopped" state written by stopAll before the
                // cancelled job's handler runs.
                current
            }
        }
    }

    /** True while [id] is queued, waiting, paused or downloading. */
    fun isActive(id: Long): Boolean {
        val state = _progress.value[id]?.state
        return state == "queued" || state == "running" ||
            state == "waiting" || state == "paused" ||
            jobs[id]?.isActive == true
    }

    /**
     * Stop every queued/active download in [ids] in one pass.
     * Completed downloads are untouched. Partial .part files are
     * kept, and each stopped entry stays visible with Retry so it
     * can resume later instead of starting over.
     */
    fun stopAll(ids: Collection<Long>): Int {
        val activeIds = ids.distinct().filter { isActive(it) }
        // Mark stopped BEFORE cancelling: failIfPresent preserves
        // this state when each job's cancellation handler runs.
        activeIds.forEach { id ->
            val existing = _progress.value[id]
            update(
                id,
                (existing ?: MediaDownloadProgress()).copy(
                    state = "stopped",
                    message = "Stopped — tap Retry to resume.",
                ),
            )
        }
        activeIds.forEach {
            clearPaused(it)
            jobs[it]?.cancel()
        }
        return activeIds.size
    }

    fun cancel(id: Long) {
        // Remove progress BEFORE cancelling, so the job's
        // cancellation handler (failIfPresent) leaves it absent.
        clearProgress(id)
        clearPaused(id)
        jobs[id]?.cancel()
    }

    /**
     * Cancel [ids] and wait briefly for writers to unwind, so a
     * following file delete cannot race a segment recreating its
     * .part file. Bounded: a stuck job must not hang deletion.
     */
    suspend fun cancelAndAwait(ids: Collection<Long>) {
        val activeJobs = ids.distinct().mapNotNull { id ->
            clearProgress(id)
            clearPaused(id)
            jobs[id]?.takeIf { it.isActive }
        }
        // Audit2 #22: cancel sockets first (reads can block
        // 20s), then wait long enough for writers to unwind
        // before a delete races them.
        ids.distinct().forEach {
            SegmentedDownloader.cancelActiveCalls(it)
        }
        activeJobs.forEach { it.cancel() }
        withTimeoutOrNull(25_000L) { activeJobs.joinAll() }
    }
}

/**
 * Fast episode/movie downloader replacing the system DownloadManager's
 * single connection (which started fast then slowed to a crawl under
 * per-connection server throttling):
 *
 * - Parallel HTTP range segments written into one preallocated file,
 *   capped by the account's max connections (default 1: a max-1
 *   account must never see parallel segment connections, and
 *   downloads themselves are serialized through [MediaDownloads.gate]).
 * - Per-segment resume: a dropped/stalled segment reconnects and
 *   resumes from the exact byte it reached (Range request), with
 *   backoff, instead of restarting.
 * - Slow-segment reconnect: a segment crawling below ~150 KB/s over a
 *   12s window (throttled connection) is dropped and reconnected fresh
 *   to regain speed, a bounded number of times.
 * - Servers without range support fall back to a single stream with
 *   the same stall-retry behaviour.
 *
 * The stream URL (which embeds the user's server credentials) is only
 * held in memory / the service intent — never persisted or
 * logged (only a credential-redacted identity hash of it is,
 * in the .part sidecar; see [SegmentedDownloader.partIdentity]).
 */
/** Download gate blocked mid-transfer: close the provider
 *  socket and resume later instead of holding it open while
 *  waiting (v1.2.231 — a held socket starved playback on a
 *  max-1 account: player black spinner). */
class GateYieldException : Exception("gate yield")

object SegmentedDownloader {

    private val client = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
        .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
        .connectTimeout(10, TimeUnit.SECONDS)
        // A stalled read trips this and the segment resumes fresh.
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(false)
        .addInterceptor(CredentialRedirect.interceptor())
        .build()

    /**
     * Live calls of one transfer (audit #22): when playback /
     * cast / recording takes the connection budget, or the
     * user pauses, the active OkHttp call is cancelled at
     * once instead of the download holding the limit-1 slot
     * until its next chunk or the 20s read timeout. The
     * cancelled read surfaces as an IOException, which the
     * segment loops translate into a gate yield.
     */
    private class TransferContext(val ownerId: Long) {
        private val calls: MutableSet<okhttp3.Call> =
            java.util.Collections.newSetFromMap(
                ConcurrentHashMap<okhttp3.Call, Boolean>(),
            )

        @Volatile
        var gateCancelled: Boolean = false
            private set

        fun register(call: okhttp3.Call): okhttp3.Call {
            calls.add(call)
            if (gateCancelled) runCatching { call.cancel() }
            return call
        }

        fun unregister(call: okhttp3.Call) {
            calls.remove(call)
        }

        fun cancelForGate() {
            gateCancelled = true
            for (call in calls) runCatching { call.cancel() }
        }
    }

    private val activeTransfers =
        ConcurrentHashMap<Long, TransferContext>()

    /** Cancel the live socket(s) of download [ownerId] so it
     *  yields the provider connection immediately. No-op when
     *  that download is not the active transfer. */
    fun cancelActiveCalls(ownerId: Long) {
        if (ownerId != 0L) {
            activeTransfers[ownerId]?.cancelForGate()
        }
    }

    private const val BUFFER = 256 * 1024
    private const val MAX_DOWNLOAD_BYTES = 64L * 1024 * 1024 * 1024
    private const val MIN_PARALLEL_BYTES = 16L * 1024 * 1024

    /** Segments for a file of [total] bytes; pure + unit-tested. */
    fun segmentCount(total: Long): Int = when {
        total < MIN_PARALLEL_BYTES -> 1
        total < 64L * 1024 * 1024 -> 2
        else -> 4
    }

    /**
     * Segments actually used: size-based count capped by the
     * account's connection limit. Unknown limit = 1 (serialize).
     * Pure + unit-tested.
     */
    fun effectiveSegments(total: Long, maxConnections: Int): Int =
        minOf(segmentCount(total), maxConnections.coerceAtLeast(1))

    /** True for an HTML error/login page served instead of media. */
    fun isHtmlContentType(contentType: String?): Boolean =
        contentType?.substringBefore(';')?.trim()?.lowercase() in
            setOf("text/html", "application/xhtml+xml")

    /**
     * Sniff the first bytes: servers/WAFs sometimes answer a media
     * URL with an HTML block/login page (200, even as ".mp4").
     * That must never be saved as a downloaded movie. Pure.
     */
    fun looksLikeHtml(head: ByteArray): Boolean {
        var i = 0
        // Skip UTF-8 BOM + whitespace.
        if (head.size >= 3 &&
            head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() &&
            head[2] == 0xBF.toByte()
        ) {
            i = 3
        }
        while (i < head.size &&
            (head[i] == ' '.code.toByte() || head[i] == '\n'.code.toByte() ||
                head[i] == '\r'.code.toByte() || head[i] == '\t'.code.toByte())
        ) {
            i++
        }
        val prefix = String(
            head, i, minOf(head.size - i, 64), Charsets.US_ASCII,
        ).lowercase()
        return prefix.startsWith("<!doctype html") ||
            prefix.startsWith("<html") ||
            prefix.startsWith("<head") ||
            prefix.startsWith("<body")
    }

    /**
     * Sidecar state for a .part file, so a failed/killed download
     * can resume honestly: which total/segment layout the part
     * belongs to, which parallel segments are fully written, and
     * [identity] — a hash binding the part to the exact
     * server/URL it came from. Total+layout alone are NOT proof:
     * the same title on a backup/other server (or a different
     * encode behind the same file name) can share both, and
     * resuming across them splices bytes from two files into one
     * corrupt download. A preallocated parallel part has
     * length == total long before it is complete, so length alone
     * must never imply done either.
     */
    data class PartMeta(
        val total: Long,
        val segments: Int,
        val completedSegments: Set<Int> = emptySet(),
        /** [partIdentity] of the source URL; "" = legacy v1 meta,
         *  which proves nothing and is never resumed. */
        val identity: String = "",
        /** Audit2 #22: hash of ETag/Last-Modified/total from the
         *  probe; a changed validator discards the part. */
        val validator: String = "",
    )

    /**
     * SHA-256 identity of a stream URL: scheme, host, non-default
     * port, path and query. Only the hash is persisted, never the
     * URL. Xtream URLs embed credentials as path segments
     * (/movie|series|live/<user>/<pass>/<id>.ext, or the bare
     * /<user>/<pass>/<id>.ts form); those two segments are
     * redacted before hashing so the sidecar is not an offline
     * password verifier and a password change on the same server
     * still resumes. Everything else — a different host, port,
     * stream id or query — changes the identity and discards the
     * part. Pure + unit-tested.
     */
    fun partIdentity(url: String): String {
        val normalized = runCatching {
            val uri = URI(url.trim())
            val scheme = uri.scheme?.lowercase()
            val host = uri.host?.lowercase()
            if (scheme == null || host == null) return@runCatching null
            val port = when {
                uri.port == -1 -> -1
                scheme == "http" && uri.port == 80 -> -1
                scheme == "https" && uri.port == 443 -> -1
                else -> uri.port
            }
            val segments = (uri.rawPath ?: "")
                .split('/').filter { it.isNotEmpty() }
            val redacted = when {
                segments.size == 4 &&
                    segments[0].lowercase() in
                    setOf("movie", "series", "live") ->
                    listOf(segments[0].lowercase(), "*", "*", segments[3])
                segments.size == 3 &&
                    segments[2].substringBefore('.')
                        .let { it.isNotEmpty() && it.all(Char::isDigit) } ->
                    listOf("*", "*", segments[2])
                else -> segments
            }
            buildString {
                append(scheme).append("://").append(host)
                if (port != -1) append(':').append(port)
                append('/').append(redacted.joinToString("/"))
                uri.rawQuery?.takeIf { it.isNotEmpty() }
                    ?.let { append('?').append(it) }
            }
        }.getOrNull() ?: url.trim().substringBefore('#')
        return MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    fun encodePartMeta(meta: PartMeta): String =
        "v3 ${meta.total} ${meta.segments} ${meta.identity} " +
            "${meta.validator.ifBlank { "-" }} " +
            meta.completedSegments.sorted().joinToString(",")

    /** Validator hash from probe headers; "" when none given. */
    fun validatorHash(
        etag: String?,
        lastModified: String?,
        total: Long,
    ): String {
        val raw = listOf(
            etag.orEmpty().trim(), lastModified.orEmpty().trim(),
        ).filter { it.isNotBlank() }
        if (raw.isEmpty()) return ""
        return MessageDigest.getInstance("SHA-256")
            .digest(
                (raw.joinToString("|") + "|" + total)
                    .toByteArray(Charsets.UTF_8),
            ).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    fun decodePartMeta(text: String?): PartMeta? {
        val parts = text?.trim()?.split(" ") ?: return null
        if (parts.size < 3) return null
        val total = parts[1].toLongOrNull() ?: return null
        val segments = parts[2].toIntOrNull()?.takeIf { it in 1..64 }
            ?: return null
        return when (parts[0]) {
            // Legacy meta has no identity: decode it so the caller
            // can see (and discard) the unprovable part.
            "v1" -> PartMeta(
                total, segments,
                parseCompleted(parts.getOrNull(3), segments),
            )
            "v2" -> {
                val identity = parts.getOrNull(3)
                    ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
                    ?: return null
                PartMeta(
                    total, segments,
                    parseCompleted(parts.getOrNull(4), segments),
                    identity,
                )
            }
            "v3" -> {
                val identity = parts.getOrNull(3)
                    ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
                    ?: return null
                val validator = parts.getOrNull(4)
                    ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
                    .orEmpty()
                PartMeta(
                    total, segments,
                    parseCompleted(parts.getOrNull(5), segments),
                    identity, validator,
                )
            }
            else -> null
        }
    }

    private fun parseCompleted(
        csv: String?,
        segments: Int,
    ): Set<Int> = csv?.split(",")
        ?.mapNotNull { it.toIntOrNull() }
        ?.filter { it in 0 until segments }
        ?.toSet() ?: emptySet()

    /**
     * True only when a .part provably belongs to [identity] (the
     * URL now being downloaded) with a compatible layout. Any
     * mismatch — other server, other stream, legacy/no meta —
     * discards the part instead of mixing bytes. Pure + tested.
     */
    fun isPartReusable(
        meta: PartMeta?,
        partLength: Long,
        total: Long,
        segments: Int,
        identity: String,
        validator: String = "",
    ): Boolean {
        if (meta == null || identity.isBlank() ||
            meta.identity != identity
        ) {
            return false
        }
        // Replaced file at the same URL: both validators known
        // and different -> never splice.
        if (validator.isNotBlank() && meta.validator.isNotBlank() &&
            validator != meta.validator
        ) {
            return false
        }
        if (meta.segments != segments || partLength < 0) return false
        return if (total > 0) {
            partLength <= total &&
                (meta.total == total ||
                    // Unknown-total single stream: sequential prefix
                    // from the same URL is safe to continue.
                    (meta.total <= 0 && segments == 1))
        } else {
            // Size unknown now: only a single-stream part can be
            // continued/overwritten safely; parallel segment ranges
            // were computed from a total we can no longer verify.
            segments == 1
        }
    }

    private fun metaFile(part: File): File =
        File(part.parentFile, part.name + ".meta")

    private fun readMeta(part: File): PartMeta? = runCatching {
        decodePartMeta(metaFile(part).takeIf { it.exists() }?.readText())
    }.getOrNull()

    private fun writeMeta(part: File, meta: PartMeta) {
        // Atomic: temp + sync + rename, so a crash never leaves
        // a torn meta trusting unwritten segments.
        runCatching {
            val target = metaFile(part)
            val tmp = File(part.parentFile, target.name + ".tmp")
            java.io.FileOutputStream(tmp).use { out ->
                out.write(encodePartMeta(meta).toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }.onFailure {
            // Audit1 #49: a lost part-meta silently restarts the
            // download; at least leave a diagnostic trace.
            AppLog.w("download") { "part meta write failed" }
        }
    }

    private fun syncPart(part: File) {
        runCatching {
            RandomAccessFile(part, "rw").use {
                it.channel.force(false)
            }
        }
    }

    private fun deletePart(part: File) {
        runCatching { part.delete() }
        runCatching { metaFile(part).delete() }
    }

    private fun headLooksHtml(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val head = ByteArray(512)
            val read = input.read(head)
            read > 0 && looksLikeHtml(head.copyOf(read))
        }
    }.getOrDefault(false)

    private class HtmlResponseException :
        IOException("server returned an HTML page, not media")

    /** 404/410: the file is gone here; fail fast so the backup
     *  server fallback is tried immediately, not after retries. */
    private class GoneException(code: Int) :
        IOException("http $code")

    /** Total size from a Content-Range header; pure + unit-tested. */
    fun parseContentRangeTotal(header: String?): Long {
        if (header.isNullOrBlank()) return -1L
        return header.substringAfterLast('/', "").trim()
            .toLongOrNull() ?: -1L
    }

    /**
     * True when a segment is crawling (throttled connection) and worth
     * reconnecting: under ~150 KB/s sustained over the window with
     * plenty left to fetch. Pure + unit-tested.
     */
    fun shouldReconnect(
        windowBytes: Long,
        windowMs: Long,
        segmentRemaining: Long,
    ): Boolean {
        if (windowMs < 12_000L || segmentRemaining < 8L * 1024 * 1024) {
            return false
        }
        val bytesPerSec = windowBytes * 1000L / windowMs
        return bytesPerSec < 150L * 1024
    }

    private class SlowSegmentException : IOException("segment throttled")

    /** Per-stream M3U headers override the settings user agent. */
    fun Request.Builder.applyStreamHeaders(
        userAgent: String,
        headers: Map<String, String>,
    ): Request.Builder {
        if (userAgent.isNotBlank()) header("User-Agent", userAgent)
        for ((name, value) in headers) {
            if (value.isNotBlank()) header(name, value)
        }
        return this
    }

    /**
     * Download [url] to [dest], resuming a previous .part only
     * when its sidecar identity hash matches this URL (see
     * [partIdentity]). [maxConnections] caps parallel segments
     * (default 1 = serialized, safe for max-1 accounts). On
     * failure, [fallbackUrl] (the same title on the backup
     * server) is tried once — starting fresh, never resuming the
     * primary's .part: a different server may serve a different
     * encode of the same title, and splicing the two corrupts
     * the file even when total/layout happen to match.
     */
    suspend fun download(
        url: String,
        dest: File,
        userAgent: String,
        headers: Map<String, String> = emptyMap(),
        maxConnections: Int = 1,
        fallbackUrl: String = "",
        /**
         * Batch D gate: suspends while the download must wait
         * (user pause, Wi-Fi-only, schedule, metered Data
         * saver). Checked per written chunk; null = ungated
         * (exact previous behaviour).
         */
        gate: (suspend () -> Unit)? = null,
        /** Shared speed cap across segments; null = unlimited. */
        limiter: RateLimiter? = null,
        /** Download id owning this transfer, so pause can
         *  cancel its socket (see [cancelActiveCalls]). */
        ownerId: Long = 0L,
        /** Audit2 #22: SAF copy may coexist with the app copy;
         *  reserve multiplier for the space check. */
        spaceReserveMultiplier: Int = 1,
        onProgress: (done: Long, total: Long) -> Unit,
    ): DownloadOutcome {
        val context = TransferContext(ownerId)
        if (ownerId != 0L) activeTransfers[ownerId] = context
        // Audit #22: the moment a higher-priority lease makes
        // this download over-budget, cancel its active call —
        // playback must not overlap a download parked in a
        // slow read on a limit-1 account.
        val budgetListener = ConnectionBudget.addBudgetListener {
            if (ConnectionBudget.downloadBlockReasonNow(
                    maxConnections.coerceAtLeast(1),
                ) != null
            ) {
                context.cancelForGate()
            }
        }
        try {
            val first = downloadFrom(
                url, dest, userAgent, headers, maxConnections,
                gate, limiter, context, onProgress,
                spaceReserveMultiplier = spaceReserveMultiplier,
            )
            if (first == DownloadOutcome.SUCCESS ||
                first == DownloadOutcome.NO_SPACE ||
                first == DownloadOutcome.YIELDED ||
                fallbackUrl.isBlank() || fallbackUrl == url
            ) {
                return first
            }
            // Audit2 #22: fallback uses its OWN part file; the
            // primary partial survives for a later retry.
            return downloadFrom(
                fallbackUrl, dest, userAgent, headers,
                maxConnections, gate, limiter, context,
                onProgress,
                partSuffix = ".fb.part",
                spaceReserveMultiplier = spaceReserveMultiplier,
            )
        } finally {
            budgetListener.close()
            if (ownerId != 0L) {
                activeTransfers.remove(ownerId, context)
            }
        }
    }

    private suspend fun downloadFrom(
        url: String,
        dest: File,
        userAgent: String,
        headers: Map<String, String>,
        maxConnections: Int,
        gate: (suspend () -> Unit)?,
        limiter: RateLimiter?,
        context: TransferContext,
        onProgress: (done: Long, total: Long) -> Unit,
        partSuffix: String = ".part",
        spaceReserveMultiplier: Int = 1,
    ): DownloadOutcome {
        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, dest.name + partSuffix)
        return try {
            // Gate BEFORE any socket (audit2 #2): a blocked
            // download must not even probe the provider.
            gate?.invoke()
            val probe = probe(url, userAgent, headers, context)
            // Audit2 #22: definitive probe errors fail fast so
            // the fallback source is tried, not a full retry loop.
            if (probe.code in setOf(401, 403, 404, 410)) {
                return DownloadOutcome.FAILED
            }
            if (probe.code != 206 && isHtmlContentType(probe.contentType)) {
                // Login/block page, not media: never save it, and
                // drop any part it may have poisoned earlier.
                deletePart(part)
                return DownloadOutcome.HTML_REJECTED
            }
            val total = probe.total
            val segments = if (probe.rangeSupported && total > 0) {
                effectiveSegments(total, maxConnections)
            } else {
                1
            }
            // Resume only a part bound by identity hash to this
            // exact URL/server with a compatible layout; anything
            // else (other server, other stream, legacy v1/no meta)
            // restarts clean instead of appending bytes from a
            // different encode/server.
            val identity = partIdentity(url)
            val meta = readMeta(part)
            if (part.exists() && !isPartReusable(
                    meta, part.length(), total, segments, identity,
                    probe.validator,
                )
            ) {
                deletePart(part)
            }
            // Completed segments are trusted only when the part
            // file itself survived at its preallocated length: an
            // orphan meta (part deleted) or a truncated part must
            // not skip segments that are really zeros/missing.
            val completed = if (meta != null &&
                meta.identity == identity && meta.total == total &&
                meta.segments == segments && part.exists() &&
                (segments == 1 || part.length() == total)
            ) {
                meta.completedSegments
            } else {
                emptySet()
            }
            // Free-space check (Batch D): fail before writing a
            // byte when the remaining size provably cannot fit,
            // instead of dying mid-file. Bytes already on disk
            // (resumed prefix / completed segments) don't count
            // twice. The .part is kept for a later Retry.
            if (total > 0) {
                val alreadyHave = when {
                    segments > 1 -> Updater.segmentRanges(total, segments)
                        .withIndex()
                        .filter { it.index in completed }
                        .sumOf { it.value.last - it.value.first + 1 }
                    part.exists() -> part.length().coerceAtMost(total)
                    else -> 0L
                }
                val usable = dest.parentFile?.usableSpace ?: -1L
                if (!DownloadStorage.hasEnoughSpace(
                        usable,
                        (total - alreadyHave) *
                            spaceReserveMultiplier.coerceAtLeast(1),
                    )
                ) {
                    return DownloadOutcome.NO_SPACE
                }
            }
            writeMeta(
                part,
                PartMeta(
                    total, segments, completed, identity,
                    probe.validator,
                ),
            )
            // Already-complete part from an attempt that died
            // before the rename: finalize without re-downloading.
            if (segments == 1 && total > 0 && part.exists() &&
                part.length() == total
            ) {
                if (headLooksHtml(part)) {
                    deletePart(part)
                    return DownloadOutcome.HTML_REJECTED
                }
                return finalizePart(part, dest, total, onProgress)
            }
            val done = AtomicLong(0)
            val ok = if (segments > 1) {
                downloadParallel(
                    url, part, total, segments, completed, identity,
                    userAgent, headers, done, gate, limiter, context,
                    probe.validator,
                ) { onProgress(done.get(), total) }
            } else {
                downloadSingle(
                    url, part, total, probe.rangeSupported,
                    userAgent, headers, done, gate, limiter, context,
                ) { onProgress(done.get(), total) }
            }
            if (!ok || !part.exists() || part.length() == 0L) {
                return DownloadOutcome.FAILED
            }
            currentCoroutineContext().ensureActive()
            if (total > 0 && part.length() != total) {
                return DownloadOutcome.FAILED
            }
            if (headLooksHtml(part)) {
                deletePart(part)
                return DownloadOutcome.HTML_REJECTED
            }
            finalizePart(part, dest, total, onProgress)
        } catch (e: CancellationException) {
            throw e
        } catch (_: GateYieldException) {
            // Blocked by the gate: socket closed, .part kept
            // for exact resume, caller waits + requeues
            // without holding the queue permit (audit2 #2/#8).
            DownloadOutcome.YIELDED
        } catch (e: HtmlResponseException) {
            deletePart(part)
            DownloadOutcome.HTML_REJECTED
        } catch (e: Exception) {
            if (context.gateCancelled) {
                DownloadOutcome.YIELDED
            } else {
                DownloadOutcome.FAILED
            }
        }
    }

    fun contentRangeMatches(
        header: String?,
        expectedStart: Long,
    ): Boolean {
        if (header.isNullOrBlank()) return false
        val match = Regex(
            """bytes\s+(\d+)-(\d+)/(\d+|\*)""",
            RegexOption.IGNORE_CASE,
        ).matchEntire(header.trim()) ?: return false
        return match.groupValues[1].toLongOrNull() == expectedStart
    }

    private fun finalizePart(
        part: File,
        dest: File,
        total: Long,
        onProgress: (done: Long, total: Long) -> Unit,
    ): DownloadOutcome {
        if (!finalizePartFile(part, dest, total)) {
            return DownloadOutcome.FAILED
        }
        onProgress(dest.length(), total)
        return DownloadOutcome.SUCCESS
    }

    /**
     * Atomically put a finished [part] at [dest] without ever
     * destroying a previous complete file (Phase 5): the old
     * code treated a failed dest->.old backup rename as "no
     * previous file", then deleted [dest] in its error path —
     * losing the only complete copy. Here every failure leaves
     * either the old [dest] (or its .old backup, restored) or
     * the untouched [part] in place, and returns false so the
     * download can be retried. The copy fallback stages into
     * .new and renames, so a partial copy never appears at
     * [dest]. Pure file logic, temp-file unit-tested.
     */
    fun finalizePartFile(part: File, dest: File, total: Long): Boolean {
        if (!part.isFile || part.length() == 0L) return false
        if (total > 0 && part.length() != total) return false
        val expected = part.length()
        syncPart(part)
        val dir = dest.parentFile ?: return false
        val backup = File(dir, dest.name + ".old")
        val staging = File(dir, dest.name + ".new")
        // A leftover .old beside a live dest is a stale duplicate;
        // a leftover .old with NO dest is the previous complete
        // file from a crashed finalize — it is the backup, and
        // must survive until the new file is verified in place.
        var haveBackup = backup.isFile && !dest.exists()
        if (backup.exists() && !haveBackup) {
            if (!backup.delete() && backup.exists()) return false
        }
        if (dest.exists()) {
            if (!dest.renameTo(backup)) {
                // Previous complete file could not be moved
                // aside: touch nothing, keep part for retry.
                return false
            }
            haveBackup = true
        }
        fun rollback() {
            // Only remove a dest WE created (the previous file
            // is in backup, or there never was one).
            runCatching { staging.delete() }
            runCatching { dest.delete() }
            if (haveBackup) runCatching { backup.renameTo(dest) }
        }
        val placed = runCatching {
            if (part.renameTo(dest)) {
                true
            } else {
                if (staging.exists() && !staging.delete()) {
                    false
                } else {
                    part.copyTo(staging, overwrite = false)
                    syncPart(staging)
                    staging.length() == expected &&
                        staging.renameTo(dest)
                }
            }
        }.getOrDefault(false)
        if (!placed || !dest.isFile || dest.length() != expected) {
            rollback()
            return false
        }
        syncPart(dest)
        // Verified in place: previous copy and every part
        // variant (primary + fallback) are now junk.
        runCatching { backup.delete() }
        runCatching { staging.delete() }
        for (suffix in listOf(".part", ".fb.part")) {
            val variant = File(dir, dest.name + suffix)
            runCatching { variant.delete() }
            runCatching { metaFile(variant).delete() }
            runCatching {
                File(dir, dest.name + suffix + ".meta.tmp").delete()
            }
        }
        runCatching { metaFile(part).delete() }
        return true
    }

    private data class Probe(
        val total: Long,
        val rangeSupported: Boolean,
        val contentType: String?,
        val code: Int = -1,
        val validator: String = "",
    )

    /** Range probe: total bytes (or -1), range support, type. */
    private fun probe(
        url: String,
        userAgent: String,
        headers: Map<String, String> = emptyMap(),
        context: TransferContext,
    ): Probe {
        val request = Request.Builder().url(url)
            .applyStreamHeaders(userAgent, headers)
            .header("Range", "bytes=0-0")
            .build()
        val call = context.register(client.newCall(request))
        return try {
            runCatching {
                call.execute().use { response ->
                    val type = response.header("Content-Type")
                    val total206 = parseContentRangeTotal(
                        response.header("Content-Range")
                    )
                    val total200 =
                        response.body?.contentLength() ?: -1L
                    when (response.code) {
                        206 -> Probe(
                            total206, true, type, 206,
                            validatorHash(
                                response.header("ETag"),
                                response.header("Last-Modified"),
                                total206,
                            ),
                        )
                        200 -> Probe(
                            total200, false, type, 200,
                            validatorHash(
                                response.header("ETag"),
                                response.header("Last-Modified"),
                                total200,
                            ),
                        )
                        else -> Probe(
                            -1L, false, type, response.code,
                        )
                    }
                }
            }.getOrDefault(Probe(-1L, false, null))
        } finally {
            context.unregister(call)
        }
    }

    private suspend fun downloadParallel(
        url: String,
        part: File,
        total: Long,
        segments: Int,
        completedSegments: Set<Int>,
        identity: String,
        userAgent: String,
        headers: Map<String, String>,
        done: AtomicLong,
        gate: (suspend () -> Unit)?,
        limiter: RateLimiter?,
        context: TransferContext,
        validator: String = "",
        report: () -> Unit,
    ): Boolean {
        RandomAccessFile(part, "rw").use { it.setLength(total) }
        val ranges = Updater.segmentRanges(total, segments)
        val completed = completedSegments.toMutableSet()
        done.set(
            ranges.withIndex()
                .filter { it.index in completed }
                .sumOf { it.value.last - it.value.first + 1 }
        )
        report()
        return try {
            coroutineScope {
                ranges.withIndex()
                    .filter { it.index !in completed }
                    .map { (index, range) ->
                        async(Dispatchers.IO) {
                            downloadSegment(
                                url, part, range, userAgent, headers,
                                done, gate, limiter, context, report,
                            )
                            // Sync bytes before meta trusts them.
                            syncPart(part)
                            synchronized(completed) {
                                completed.add(index)
                                writeMeta(
                                    part,
                                    PartMeta(
                                        total, segments,
                                        completed.toSet(), identity,
                                        validator,
                                    ),
                                )
                            }
                        }
                    }.awaitAll()
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: GateYieldException) {
            throw e
        } catch (e: HtmlResponseException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /** One segment with resume + slow-reconnect retries. */
    private suspend fun downloadSegment(
        url: String,
        part: File,
        range: LongRange,
        userAgent: String,
        headers: Map<String, String>,
        done: AtomicLong,
        gate: (suspend () -> Unit)?,
        limiter: RateLimiter?,
        context: TransferContext,
        report: () -> Unit,
    ) {
        var written = 0L
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                // Gate BEFORE (re)connecting (audit2 #2): a
                // blocked download must make zero reconnects
                // and write zero bytes while it waits.
                gate?.invoke()
                val start = range.first + written
                val request = Request.Builder().url(url)
                    .applyStreamHeaders(userAgent, headers)
                    .header("Range", "bytes=$start-${range.last}")
                    .build()
                val call = context.register(client.newCall(request))
                try {
                    call.execute().use { response ->
                    if (response.code != 206 && isHtmlContentType(
                            response.header("Content-Type")
                        )
                    ) {
                        throw HtmlResponseException()
                    }
                    if (response.code == 404 || response.code == 410) {
                        throw GoneException(response.code)
                    }
                    if (response.code != 206) {
                        throw IOException("range refused: ${response.code}")
                    }
                    if (!contentRangeMatches(
                            response.header("Content-Range"), start,
                        )
                    ) {
                        throw IOException("range mismatch")
                    }
                    val body = response.body ?: throw IOException("no body")
                    RandomAccessFile(part, "rw").use { raf ->
                        raf.seek(start)
                        body.byteStream().use { input ->
                            val buffer = ByteArray(BUFFER)
                            var windowStart = System.currentTimeMillis()
                            var windowBytes = 0L
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                if (start == 0L && written == 0L &&
                                    looksLikeHtml(buffer.copyOf(read))
                                ) {
                                    throw HtmlResponseException()
                                }
                                // Cap at segment end: over-long body
                                // must not overwrite the next segment.
                                val allowed = (range.last - range.first + 1 - written)
                                    .coerceAtLeast(0L)
                                val toWrite = minOf(read.toLong(), allowed).toInt()
                                if (toWrite > 0) raf.write(buffer, 0, toWrite)
                                written += toWrite
                                done.addAndGet(toWrite.toLong())
                                if (written >= range.last - range.first + 1) break
                                report()
                                // Batch D gate + speed cap, per
                                // chunk. Time spent waiting must
                                // not count as a throttled window.
                                val gateStart = System.currentTimeMillis()
                                gate?.invoke()
                                limiter?.throttle(toWrite)
                                windowStart +=
                                    System.currentTimeMillis() - gateStart
                                windowBytes += read
                                val now = System.currentTimeMillis()
                                if (now - windowStart >= 12_000L) {
                                    val remaining =
                                        range.last - range.first + 1 - written
                                    // Reconnect a throttled segment a
                                    // few times; after that accept the
                                    // speed (the network itself is slow).
                                    // Never "reconnect for speed"
                                    // when the user capped the speed
                                    // below the throttle threshold.
                                    val cap = limiter?.currentLimit() ?: 0L
                                    if (attempt < 4 &&
                                        (cap == 0L || cap > 150L * 1024) &&
                                        shouldReconnect(
                                            windowBytes, now - windowStart,
                                            remaining,
                                        )
                                    ) {
                                        throw SlowSegmentException()
                                    }
                                    windowStart = now
                                    windowBytes = 0L
                                }
                            }
                        }
                    }
                }
                } finally {
                    context.unregister(call)
                }
                if (written >= range.last - range.first + 1) return
                throw IOException("segment short: $written")
            } catch (e: CancellationException) {
                throw e
            } catch (e: HtmlResponseException) {
                throw e // retrying the same URL won't fix HTML
            } catch (e: GoneException) {
                throw e
            } catch (e: GateYieldException) {
                // Yield the whole transfer (audit2 #2/#8):
                // cancel sibling segments, close every socket,
                // and let the caller wait + requeue without
                // the queue permit. Never reconnect-loop here.
                context.cancelForGate()
                throw e
            } catch (e: Exception) {
                if (context.gateCancelled) {
                    throw GateYieldException()
                }
                attempt++
                if (attempt > 8) throw e
                // Resume from `written` on the next attempt.
                delay(minOf(1_000L * attempt, 8_000L))
            }
        }
    }

    /** Single-stream fallback (no range support) with stall retries. */
    private suspend fun downloadSingle(
        url: String,
        part: File,
        total: Long,
        rangeSupported: Boolean,
        userAgent: String,
        headers: Map<String, String>,
        done: AtomicLong,
        gate: (suspend () -> Unit)?,
        limiter: RateLimiter?,
        context: TransferContext,
        report: () -> Unit,
    ): Boolean {
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                if (total > 0 && part.exists() &&
                    part.length() == total
                ) {
                    done.set(total)
                    return true
                }
                val resumeFrom = if (rangeSupported && part.exists()) {
                    part.length()
                } else {
                    0L
                }
                done.set(resumeFrom)
                // Gate BEFORE (re)connecting (audit2 #2): zero
                // reconnects / zero bytes while blocked.
                gate?.invoke()
                val request = Request.Builder().url(url)
                    .applyStreamHeaders(userAgent, headers)
                    .apply {
                        if (resumeFrom > 0) {
                            header("Range", "bytes=$resumeFrom-")
                        }
                    }
                    .build()
                val call = context.register(client.newCall(request))
                try {
                    call.execute().use { response ->
                    if (response.code != 206 && isHtmlContentType(
                            response.header("Content-Type")
                        )
                    ) {
                        throw HtmlResponseException()
                    }
                    if (response.code == 416 && resumeFrom > 0) {
                        // Part is at/past the end the server knows:
                        // complete if sizes agree, else restart.
                        if (total > 0 && part.length() >= total) {
                            done.set(part.length())
                            return true
                        }
                        deletePart(part)
                        throw IOException("range not satisfiable")
                    }
                    if (response.code == 404 || response.code == 410) {
                        throw GoneException(response.code)
                    }
                    if (!response.isSuccessful) {
                        throw IOException("http ${response.code}")
                    }
                    if (resumeFrom > 0 && response.code == 206 &&
                        !contentRangeMatches(
                            response.header("Content-Range"), resumeFrom,
                        )
                    ) {
                        throw IOException("range mismatch")
                    }
                    val append = resumeFrom > 0 && response.code == 206
                    if (!append) done.set(0)
                    val body = response.body ?: throw IOException("no body")
                    java.io.FileOutputStream(part, append)
                        .buffered(BUFFER).use { output ->
                            body.byteStream().use { input ->
                                val buffer = ByteArray(BUFFER)
                                var firstChunk = !append
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    if (firstChunk) {
                                        firstChunk = false
                                        if (looksLikeHtml(
                                                buffer.copyOf(read)
                                            )
                                        ) {
                                            throw HtmlResponseException()
                                        }
                                    }
                                    // Cap at declared total (or a
                                    // hard ceiling when unknown): a
                                    // lying server must not fill disk.
                                    val ceiling = if (total > 0) total
                                        else MAX_DOWNLOAD_BYTES
                                    val allowed = (ceiling - done.get())
                                        .coerceAtLeast(0L)
                                    val toWrite = minOf(
                                        read.toLong(), allowed,
                                    ).toInt()
                                    if (toWrite > 0) {
                                        output.write(buffer, 0, toWrite)
                                    }
                                    done.addAndGet(toWrite.toLong())
                                    if (done.get() >= ceiling) break
                                    report()
                                    // Batch D gate + speed cap.
                                    gate?.invoke()
                                    limiter?.throttle(read)
                                }
                            }
                        }
                    }
                } finally {
                    context.unregister(call)
                }
                if (total <= 0 || part.length() == total) return true
                throw IOException("short download")
            } catch (e: CancellationException) {
                throw e
            } catch (e: HtmlResponseException) {
                throw e // handled by caller: part deleted, no retry
            } catch (e: GoneException) {
                throw e
            } catch (e: GateYieldException) {
                // Yield to the caller: wait + requeue without
                // the queue permit, never reconnect-loop here
                // (audit2 #2/#8).
                context.cancelForGate()
                throw e
            } catch (e: Exception) {
                if (context.gateCancelled) {
                    throw GateYieldException()
                }
                attempt++
                if (attempt > 6) return false
                delay(minOf(1_000L * attempt, 8_000L))
            }
        }
    }
}

/**
 * Foreground service running segmented downloads so they keep their
 * speed in the background (the system DownloadManager's single
 * connection was the slowdown). Started only from a user tap while
 * the app is in the foreground.
 */
class MediaDownloadService : Service() {

    private val scopeJob = SupervisorJob()
    private val scope = CoroutineScope(scopeJob + Dispatchers.IO)

    // One Store for the service's lifetime, reused by every
    // download/gate refresh. Previously each settings read
    // (every 2s while a download waited) constructed a fresh
    // Store, multiplying its flow objects and init work.
    // Lazy: applicationContext is only valid once the service
    // is attached, and the first read happens in runDownload.
    private val store by lazy { Store(applicationContext) }

    /** In-app language for notification text (v229 slice 8),
     *  refreshed wherever settings are read; system locale
     *  until the first read lands. */
    @Volatile
    private var notifArabic: Boolean =
        java.util.Locale.getDefault().language == "ar"

    private fun noteSettingsLanguage(settings: AppSettings?) {
        if (settings != null) {
            notifArabic = ReminderText.isArabic(
                settings.appLanguage,
                java.util.Locale.getDefault().language,
            )
        }
    }

    /** Locale-overridden context so download notification
     *  strings resolve in the in-app language (:data cannot
     *  depend on :ui's L10n dictionary). */
    private fun localizedContext(): Context =
        createConfigurationContext(
            android.content.res.Configuration(
                resources.configuration,
            ).apply {
                setLocale(ReminderText.locale(notifArabic))
            },
        )

    /**
     * Guards [activeCount], [latestStartId] and [destroyed].
     * Every onStartCommand reserves a slot (activeCount++) before
     * doing anything else and releases it exactly once — invalid
     * intent, duplicate id, foreground-start failure, or the
     * download job's finally. That reservation is what closes
     * the stop race: a finishing job can never stopForeground /
     * stopSelf over a newer start that has arrived but not yet
     * launched, and the last release always stops the service
     * (with the LATEST startId, since stopSelf(oldId) is a no-op
     * once a newer start exists — e.g. the last job to finish
     * started before an already-finished one).
     */
    private val lifecycleLock = Any()
    private var activeCount = 0
    private var latestStartId = 0
    private var destroyed = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        // Notification actions (Batch D) arrive via startService,
        // not startForegroundService, so they carry no foreground
        // contract and must not reserve a download slot. The
        // running job observes pause/resume through
        // MediaDownloads; cancel goes through stopAll so the
        // entry keeps its Retry state and .part.
        when (intent?.action) {
            ACTION_PAUSE, ACTION_RESUME, ACTION_CANCEL -> {
                val actionId = intent.getLongExtra(EXTRA_ID, 0L)
                if (actionId != 0L) {
                    when (intent.action) {
                        ACTION_PAUSE -> MediaDownloads.pause(actionId)
                        ACTION_RESUME -> MediaDownloads.resume(actionId)
                        else -> {
                            MediaDownloads.stopAll(listOf(actionId))
                            // Persist the stop (audit slice 5):
                            // without this the entry still looks
                            // interrupted after process death and
                            // auto-resumes against the user's tap.
                            scope.launch {
                                runCatching {
                                    val entries =
                                        store.downloads.first()
                                    store.saveDownloads(
                                        entries.map { entry ->
                                            if (entry.downloadId ==
                                                actionId
                                            ) {
                                                entry.copy(paused = true)
                                            } else {
                                                entry
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                synchronized(lifecycleLock) {
                    if (activeCount == 0) stopSelf(startId)
                }
                return START_NOT_STICKY
            }
        }
        synchronized(lifecycleLock) {
            latestStartId = startId
            activeCount++
        }
        val id = intent?.getLongExtra(EXTRA_ID, 0L) ?: 0L
        val url = intent?.getStringExtra(EXTRA_URL).orEmpty()
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
        val fileName = intent?.getStringExtra(EXTRA_FILE_NAME).orEmpty()
        val userAgent = intent?.getStringExtra(EXTRA_UA).orEmpty()
        val headers = decodeHeaders(intent?.getStringExtra(EXTRA_HEADERS).orEmpty())
        val fallbackUrl = intent?.getStringExtra(EXTRA_FALLBACK_URL).orEmpty()
        // Default 1: never parallel-segment a max-1 account.
        val maxConnections = intent?.getIntExtra(EXTRA_MAX_CONNECTIONS, 1)
            ?.coerceAtLeast(1) ?: 1
        if (id == 0L || url.isBlank() || fileName.isBlank()) {
            // Null/invalid restart intent. START_NOT_STICKY means
            // the system should not redeliver after a kill, and
            // the credential-bearing URL is never persisted, so
            // there is nothing to auto-resume: stop cleanly. The
            // release still calls startForeground first when
            // nothing else is running — a startForegroundService
            // that stops without it crashes the app
            // (ForegroundServiceDidNotStartInTimeException).
            releaseStart(
                keepNotification = false,
                foregroundSatisfied = false,
                title = title,
                notifId = notificationId(id),
            )
            return START_NOT_STICKY
        }
        // LAZY + register before start: no window where the job
        // finishes/cancels before it is in the registry, and a
        // duplicate start for the same id (double-tap retry) is
        // rejected instead of running two writers on one .part.
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            runDownload(
                id, title, fileName, url, userAgent, headers,
                fallbackUrl, maxConnections,
            ) { keepNotification ->
                MediaDownloads.unregister(id, job)
                releaseStart(keepNotification = keepNotification)
            }
        }
        if (!MediaDownloads.tryRegister(id, job)) {
            // Existing queued/running/cancelling job owns this
            // download, its progress and the foreground state.
            job.cancel()
            releaseStart(
                keepNotification = true,
                foregroundSatisfied = false,
                title = title,
                notifId = notificationId(id),
            )
            return START_NOT_STICKY
        }
        try {
            ensureChannel()
            // Inside the lock so a concurrent last release cannot
            // detach/remove the foreground state this start just
            // established (its reservation already prevents the
            // stop, this prevents the notification race).
            synchronized(lifecycleLock) {
                startForegroundCompat(
                    notificationId(id),
                    buildNotification(title, 0, ongoing = true, id = id),
                )
            }
        } catch (e: Exception) {
            // Foreground start refused (e.g. Android 12+ background
            // restriction): fail visibly instead of leaking a
            // foreground service with no job behind it.
            MediaDownloads.unregister(id, job)
            job.cancel()
            MediaDownloads.update(
                id,
                MediaDownloadProgress(
                    state = "failed",
                    message = "Tap Retry to resume this download.",
                ),
            )
            releaseStart(
                keepNotification = false,
                foregroundSatisfied = false,
                title = title,
                notifId = notificationId(id),
            )
            return START_NOT_STICKY
        }
        // Queued until the serialize gate admits it: season
        // downloads must not all claim "running" (or connect) at once.
        MediaDownloads.update(
            id, MediaDownloadProgress(state = "queued"),
        )
        if (!job.start()) {
            // Cancelled between register and start: a LAZY job
            // cancelled before start never runs its body/finally,
            // so release the slot here or the service leaks.
            MediaDownloads.unregister(id, job)
            MediaDownloads.clearProgress(id)
            releaseStart(keepNotification = false)
        }
        return START_NOT_STICKY
    }

    /**
     * Release one reserved start slot; when the queue empties,
     * leave foreground and stop. [keepNotification] detaches so
     * a done/failed notification stays in the shade; cancel and
     * invalid starts remove it instead of leaving a stuck
     * ongoing "Downloading…" notification. When this start never
     * called startForeground ([foregroundSatisfied] false) and
     * it is the last one, satisfy the startForegroundService
     * contract with a throwaway notification, then remove it.
     */
    private fun releaseStart(
        keepNotification: Boolean,
        foregroundSatisfied: Boolean = true,
        title: String = "",
        notifId: Int = notificationId(0L),
    ) {
        synchronized(lifecycleLock) {
            activeCount = (activeCount - 1).coerceAtLeast(0)
            if (activeCount > 0 || destroyed) return
            if (!foregroundSatisfied) {
                runCatching {
                    ensureChannel()
                    startForegroundCompat(
                        notifId,
                        buildNotification(title, 0, ongoing = true),
                    )
                }
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            } else {
                runCatching {
                    stopForeground(
                        if (keepNotification) {
                            STOP_FOREGROUND_DETACH
                        } else {
                            STOP_FOREGROUND_REMOVE
                        }
                    )
                }
            }
            stopSelf(latestStartId)
        }
    }

    private fun startForegroundCompat(
        notifId: Int,
        notification: Notification,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                notifId, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(notifId, notification)
        }
    }

    private suspend fun runDownload(
        id: Long,
        title: String,
        fileName: String,
        url: String,
        userAgent: String,
        headers: Map<String, String>,
        fallbackUrl: String,
        maxConnections: Int,
        onFinished: (keepNotification: Boolean) -> Unit,
    ) {
        var keepNotification = false
        // One connection budget (audit slice 4): the intent
        // carries the account limit (unknown already folded to
        // 1 by the caller).
        ConnectionBudget.setProviderLimit(maxConnections)
        try {
            NetworkMonitor.ensureStarted(this)
            val dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            val dest = dir?.let { File(it, File(fileName).name) }
            var lastNotify = 0L
            // Batch D gate session: reads settings live (toggling
            // Wi-Fi-only / schedule / Data saver / speed cap while
            // waiting applies without restarting the download).
            val gateSession = DownloadGateSession(id, title)
            var outcome = DownloadOutcome.FAILED
            if (dest != null) {
                // Requeue loop (audit2 #2 + #8): waiting for
                // the gate NEVER holds the serialize permit.
                // A paused / Wi-Fi-waiting / budget-blocked
                // download waits outside, runnable downloads
                // behind it proceed, and a mid-transfer yield
                // releases the permit and requeues here —
                // awaitAllowed(yieldSocket=false) before any
                // reconnect, so a blocked download makes zero
                // reconnects and writes zero bytes.
                while (true) {
                    gateSession.awaitAllowed()
                    outcome = MediaDownloads.gate.withPermit {
                    // Became blocked while queued for the
                    // permit: hand it straight back instead of
                    // waiting inside it (the old inner
                    // awaitAllowed looped forever holding the
                    // single permit).
                    if (gateSession.isBlocked()) {
                        return@withPermit DownloadOutcome.YIELDED
                    }
                    // Cap segments to the budget playback/cast/
                    // recording leave free, and hold that many
                    // slots for the transfer.
                    val segmentCap = ConnectionBudget
                        .remainingNow(ConnectionBudget.Use.DOWNLOAD)
                        .coerceIn(1, maxConnections.coerceAtLeast(1))
                    gateSession.segmentCount = segmentCap
                    val lease = ConnectionBudget.acquire(
                        ConnectionBudget.Use.DOWNLOAD, segmentCap,
                    )
                    try {
                    MediaDownloads.update(
                        id, MediaDownloadProgress(state = "running"),
                    )
                    SegmentedDownloader.download(
                        url = url,
                        dest = dest,
                        userAgent = userAgent,
                        headers = headers,
                        maxConnections = segmentCap,
                        fallbackUrl = fallbackUrl,
                        gate = { gateSession.awaitAllowed(yieldSocket = true) },
                        limiter = gateSession.limiter,
                        ownerId = id,
                        spaceReserveMultiplier = if (
                            runCatching {
                                store.settings.first()
                                    .downloadFolderUri.isNotBlank()
                            }.getOrDefault(false)
                        ) 2 else 1,
                    ) { doneBytes, totalBytes ->
                        MediaDownloads.update(
                            id,
                            MediaDownloadProgress(
                                doneBytes, totalBytes, "running",
                            ),
                        )
                        val now = System.currentTimeMillis()
                        if (now - lastNotify > 750L) {
                            lastNotify = now
                            val percent = if (totalBytes > 0) {
                                ((doneBytes * 100) / totalBytes).toInt()
                            } else {
                                0
                            }
                            notify(
                                id,
                                buildNotification(
                                    title, percent, true, id = id,
                                ),
                            )
                        }
                    }
                    } finally {
                        lease.close()
                    }
                    }
                    if (outcome != DownloadOutcome.YIELDED) break
                    // Yielded: shrink to one segment so the
                    // requeue can fit beside playback when the
                    // budget allows, then wait outside the
                    // permit at the top of the loop.
                    gateSession.segmentCount = 1
                }
            }
            val ok = outcome == DownloadOutcome.SUCCESS
            // SAF folder (Batch D): move the finished file into
            // the user's chosen folder. Any failure keeps the
            // app-folder file — a completed download is never
            // lost because the folder grant went away.
            var storageUri = ""
            var completionMessage = ""
            val finishedBytes = if (ok) dest?.length() ?: 0L else 0L
            if (ok && dest != null) {
                val settings = runCatching {
                    store.settings.first()
                }.getOrNull()
                noteSettingsLanguage(settings)
                val folder = settings?.downloadFolderUri.orEmpty()
                if (folder.isNotBlank() &&
                    DownloadStorage.hasFolderGrant(this, folder)
                ) {
                    val moved = DownloadStorage.copyToFolder(
                        this, folder, dest, fileName,
                    )
                    if (moved != null) {
                        storageUri = moved
                        runCatching { dest.delete() }
                        completionMessage =
                            "Saved to " +
                                (settings?.downloadFolderName
                                    ?.ifBlank { null }
                                    ?: "your download folder") + "."
                    } else {
                        completionMessage =
                            "Saved in the app folder — your chosen " +
                                "folder was unavailable."
                    }
                }
                MediaDownloads.recordCompletion(
                    CompletedDownload(
                        id = id,
                        storageUri = storageUri,
                        sizeBytes = finishedBytes,
                        message = completionMessage,
                    ),
                )
            }
            MediaDownloads.clearPaused(id)
            MediaDownloads.update(
                id,
                MediaDownloadProgress(
                    doneBytes = finishedBytes,
                    totalBytes = finishedBytes,
                    state = if (ok) "done" else "failed",
                    message = when (outcome) {
                        DownloadOutcome.HTML_REJECTED ->
                            "Server sent a web page instead of the " +
                                "video — not saved. Tap Retry to try again."
                        DownloadOutcome.NO_SPACE ->
                            "Not enough free space for this " +
                                "download. Free up space, then tap Retry."
                        DownloadOutcome.SUCCESS -> completionMessage
                        else -> "Tap Retry to resume this download."
                    },
                ),
            )
            notify(
                id,
                buildNotification(
                    title, if (ok) 100 else 0, ongoing = false,
                    done = ok, id = id,
                    statusText = if (ok) {
                        completionMessage.ifBlank { "Download complete" }
                    } else if (outcome == DownloadOutcome.NO_SPACE) {
                        "Not enough free space"
                    } else {
                        "Download failed"
                    },
                ),
            )
            keepNotification = true
        } catch (e: CancellationException) {
            // User cancel: progress already removed, leave it
            // absent. System stop/timeout: entry still present,
            // mark failed so the UI offers Retry, not a stuck
            // "running". Either way the ongoing notification
            // must not outlive the download.
            MediaDownloads.failIfPresent(id)
            runCatching {
                notificationManager().cancel(notificationId(id))
            }
            throw e
        } catch (e: Exception) {
            // Never let an unexpected failure escape the launch
            // (uncaught -> crash) or skip the lifecycle release.
            MediaDownloads.update(
                id,
                MediaDownloadProgress(
                    state = "failed",
                    message = "Tap Retry to resume this download.",
                ),
            )
            notify(
                id,
                buildNotification(
                    title, 0, ongoing = false, done = false,
                ),
            )
            keepNotification = true
        } finally {
            onFinished(keepNotification)
        }
    }

    /**
     * Per-download gate (Batch D): suspends while the download
     * must wait — user pause, Wi-Fi-only, schedule window, or
     * metered Data saver — publishing waiting/paused progress +
     * notification text with the exact reason. Settings are
     * re-read at most every 2s while waiting (and cached between
     * chunk checks), so toggling a setting applies live and the
     * running path stays a volatile read + comparison.
     */
    private inner class DownloadGateSession(
        private val id: Long,
        private val title: String,
    ) {
        @Volatile
        private var settings: AppSettings = AppSettings()
        /** Finished/in-flight bytes of every OTHER download,
         *  refreshed with settings for the storage-cap check. */
        @Volatile
        private var otherDownloadBytes: Long = 0L
        private var settingsReadAtMs = 0L
        private var lastReason: String? = null

        /** Parallel segments this download is using (set once
         *  the transfer starts); the budget gate pauses it
         *  when a higher-priority stream needs those slots. */
        @Volatile
        var segmentCount: Int = 1

        val limiter = RateLimiter(
            limitBytesPerSec = {
                settings.downloadSpeedLimitKbps
                    .coerceAtLeast(0) * 1024L
            },
        )

        private suspend fun refreshSettings(force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - settingsReadAtMs < 2_000L) return
            settingsReadAtMs = now
            runCatching { store.settings.first() }
                .getOrNull()?.let {
                    settings = it
                    noteSettingsLanguage(it)
                }
            if (settings.downloadStorageLimitMb > 0) {
                runCatching { store.downloads.first() }
                    .getOrNull()?.let { entries ->
                        val finished = entries
                            .filter { it.downloadId != id }
                            .sumOf { DownloadStorage.entryBytes(it) }
                        val inFlight = MediaDownloads.progress.value
                            .filterKeys { it != id }
                            .values
                            .filter {
                                it.state == "running" ||
                                    it.state == "waiting" ||
                                    it.state == "paused" ||
                                    it.state == "queued"
                            }
                            .sumOf { it.doneBytes.coerceAtLeast(0L) }
                        otherDownloadBytes = finished + inFlight
                    }
            } else {
                otherDownloadBytes = 0L
            }
        }

        /**
         * Storage-cap block (audit v1.2.226): checked on every
         * gate pass with this download's live byte count, so a
         * single large file can no longer overshoot the user's
         * cap by its whole size. Waiting (not failing) keeps the
         * .part resumable once space is freed or the cap raised.
         */
        private fun storageCapReason(): String? {
            val limitMb = settings.downloadStorageLimitMb
            if (limitMb <= 0) return null
            val thisBytes =
                MediaDownloads.progress.value[id]?.doneBytes ?: 0L
            return if (DownloadStorage.exceedsStorageCap(
                    limitMb, otherDownloadBytes, thisBytes,
                )
            ) {
                "Download storage limit reached — delete downloads " +
                    "or raise the limit in Settings to continue."
            } else {
                null
            }
        }

        /** Current block reason, or null when allowed. */
        private fun blockReason(): String? =
            NetworkGate.blockReason(
                GateAction.DOWNLOAD, settings,
                NetworkMonitor.current(this@MediaDownloadService),
                pausedByUser = MediaDownloads.isPaused(id),
            ) ?: storageCapReason()
                ?: ConnectionBudget
                    .downloadBlockReasonNow(segmentCount)

        /**
         * Non-waiting peek (audit2 #8): true when the gate
         * blocks right now. The queue loop checks this AFTER
         * taking the serialize permit and hands the permit
         * straight back when blocked, instead of waiting
         * inside it and starving runnable downloads.
         */
        suspend fun isBlocked(): Boolean {
            refreshSettings()
            return blockReason() != null
        }

        suspend fun awaitAllowed(yieldSocket: Boolean = false) {
            refreshSettings()
            while (true) {
                currentCoroutineContext().ensureActive()
                val paused = MediaDownloads.isPaused(id)
                val reason = blockReason()
                if (reason == null) {
                    if (lastReason != null) {
                        lastReason = null
                        val existing =
                            MediaDownloads.progress.value[id]
                        if (existing != null &&
                            (existing.state == "waiting" ||
                                existing.state == "paused")
                        ) {
                            MediaDownloads.update(
                                id,
                                existing.copy(
                                    state = "running", message = "",
                                ),
                            )
                        }
                    }
                    return
                }
                if (reason != lastReason) {
                    lastReason = reason
                    val existing = MediaDownloads.progress.value[id]
                        ?: MediaDownloadProgress()
                    MediaDownloads.update(
                        id,
                        existing.copy(
                            state = if (paused) "paused" else "waiting",
                            message = reason,
                        ),
                    )
                    val percent = if (existing.totalBytes > 0) {
                        ((existing.doneBytes * 100) /
                            existing.totalBytes).toInt()
                    } else {
                        0
                    }
                    notify(
                        id,
                        buildNotification(
                            title, percent, ongoing = true,
                            id = id, statusText = reason,
                            paused = paused,
                        ),
                    )
                }
                // Mid-transfer: never wait holding the provider
                // socket. Throw so the segment closes its
                // response and resumes by Range when allowed.
                if (yieldSocket) throw GateYieldException()
                delay(1_000L)
                refreshSettings()
            }
        }
    }

    override fun onDestroy() {
        synchronized(lifecycleLock) { destroyed = true }
        // Actually cancel the work: previously the scope was
        // never cancelled, so downloads kept running (and
        // writing) after the service was destroyed, with no
        // foreground protection. Job finallys unregister and
        // release; destroyed=true stops them calling
        // stopForeground/stopSelf on a dead service.
        scopeJob.cancel()
        super.onDestroy()
    }

    /**
     * Android 15+ dataSync foreground-service time limit
     * (targetSdk 37): the system gives a few seconds to stop or
     * crashes the app. Cancel downloads (entries marked failed,
     * .part kept for identity-checked resume on Retry), leave
     * foreground and stop now. Never called before API 35.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        synchronized(lifecycleLock) { destroyed = true }
        scopeJob.cancel()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun notificationId(id: Long): Int {
        // Full-id mix into positive range (16-bit truncation
        // collided downloads into one notification).
        var h = id xor (id ushr 32)
        h *= -7046029254386353131L
        return 7000 + ((h ushr 33).toInt() and 0x3FFF_FFFF)
    }

    private fun notificationManager(): NotificationManager =
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = notificationManager()
            // Re-create every time (audit2 #44): same id
            // updates the channel NAME to the current app
            // language; importance is kept by the system
            // after first creation. The null-guard froze
            // the name in the first-run language.
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL,
                    localizedContext().getString(
                        R.string.download_channel_name,
                    ),
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
        }
    }

    // Notification state branches (done/ongoing/paused).
    @Suppress("CyclomaticComplexMethod")
    private fun buildNotification(
        title: String,
        percent: Int,
        ongoing: Boolean,
        done: Boolean = false,
        id: Long = 0L,
        statusText: String? = null,
        paused: Boolean = false,
    ): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        // Tap opens Downloads (Batch D deep link). MainActivity is
        // addressed by class name: :data must not depend on :app.
        val openPending = PendingIntent.getActivity(
            this, notificationId(id),
            Intent().setClassName(packageName, "com.neo.novastream.MainActivity")
                .setData(android.net.Uri.parse(
                    "streamora://download/$id/open",
                ))
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
                .withDeepLink("DOWNLOADS"),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        fun actionPending(action: String, requestOffset: Int) =
            PendingIntent.getService(
                this, notificationId(id) + requestOffset,
                Intent(this, MediaDownloadService::class.java)
                    .setAction(action)
                    .setData(android.net.Uri.parse(
                        "streamora://download/$id/$action",
                    ))
                    .putExtra(EXTRA_ID, id),
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE,
            )
        val localized = localizedContext()
        // Known English status frames map to resources;
        // user content (folder names) passes through.
        val localizedStatus = when (statusText) {
            null -> null
            "Download complete" -> localized.getString(
                R.string.download_complete,
            )
            "Download failed" -> localized.getString(
                R.string.download_failed,
            )
            "Not enough free space" -> localized.getString(
                R.string.download_no_space,
            )
            "Paused — tap Resume to continue." ->
                localized.getString(R.string.download_paused_reason)
            "Waiting for Wi-Fi (Wi-Fi-only downloads)." ->
                localized.getString(R.string.download_waiting_wifi)
            "Waiting for an unmetered connection — " +
                "Data saver is on and this network is metered." ->
                localized.getString(
                    R.string.download_waiting_unmetered,
                )
            else -> statusText
        }
        return builder
            .setContentTitle(
                title.ifBlank {
                    localized.getString(
                        R.string.download_default_title,
                    )
                },
            )
            .setContentText(
                localizedStatus ?: when {
                    done -> localized.getString(
                        R.string.download_complete,
                    )
                    ongoing -> localized.getString(
                        R.string.download_downloading_percent,
                        percent,
                    )
                    else -> localized.getString(
                        R.string.download_failed,
                    )
                }
            )
            .setSmallIcon(
                if (done) {
                    android.R.drawable.stat_sys_download_done
                } else {
                    android.R.drawable.stat_sys_download
                }
            )
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .setAutoCancel(!ongoing)
            .apply {
                if (ongoing) {
                    setProgress(100, percent, percent <= 0)
                    // Pause/Resume + Cancel without opening the
                    // app. Cancel keeps the entry + .part, so
                    // Retry in Downloads resumes it.
                    if (paused || MediaDownloads.isPaused(id)) {
                        addAction(
                            android.R.drawable.ic_media_play,
                            localized.getString(
                                R.string.download_resume,
                            ),
                            actionPending(ACTION_RESUME, 11),
                        )
                    } else {
                        addAction(
                            android.R.drawable.ic_media_pause,
                            localized.getString(
                                R.string.download_pause,
                            ),
                            actionPending(ACTION_PAUSE, 12),
                        )
                    }
                    addAction(
                        android.R.drawable.ic_menu_close_clear_cancel,
                        localized.getString(
                            R.string.download_cancel,
                        ),
                        actionPending(ACTION_CANCEL, 13),
                    )
                } else {
                    addAction(
                        android.R.drawable.stat_sys_download_done,
                        localized.getString(
                            R.string.download_open,
                        ),
                        openPending,
                    )
                }
            }
            .build()
    }

    private fun notify(id: Long, notification: Notification) {
        runCatching {
            notificationManager().notify(notificationId(id), notification)
        }
    }

    companion object {
        private const val CHANNEL = "streamora_downloads"
        private const val EXTRA_ID = "id"
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_FILE_NAME = "fileName"
        private const val EXTRA_UA = "ua"
        private const val EXTRA_HEADERS = "headers"

        // Headers ride only in the service intent (never persisted
        // in DownloadEntry, never logged).
        fun encodeHeaders(headers: Map<String, String>): String =
            headers.entries.joinToString("\n") { "${it.key}\t${it.value}" }

        fun decodeHeaders(raw: String): Map<String, String> =
            if (raw.isBlank()) {
                emptyMap()
            } else {
                raw.lineSequence().mapNotNull { line ->
                    val name = line.substringBefore('\t', "")
                    val value = line.substringAfter('\t', "")
                    if (name.isBlank() || value.isBlank()) null
                    else name to value
                }.toMap()
            }
        private const val ACTION_PAUSE =
            "com.neo.novastream.action.PAUSE_DOWNLOAD"
        private const val ACTION_RESUME =
            "com.neo.novastream.action.RESUME_DOWNLOAD"
        private const val ACTION_CANCEL =
            "com.neo.novastream.action.CANCEL_DOWNLOAD"
        private const val EXTRA_FALLBACK_URL = "fallbackUrl"
        private const val EXTRA_MAX_CONNECTIONS = "maxConnections"

        /** Start a segmented download; false when the service can't start. */
        fun start(
            context: Context,
            id: Long,
            url: String,
            title: String,
            fileName: String,
            userAgent: String,
            headers: Map<String, String> = emptyMap(),
            fallbackUrl: String = "",
            maxConnections: Int = 1,
        ): Boolean = runCatching {
            val intent = Intent(context, MediaDownloadService::class.java)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_FILE_NAME, fileName)
                .putExtra(EXTRA_UA, userAgent)
                .putExtra(EXTRA_HEADERS, encodeHeaders(headers))
                .putExtra(EXTRA_FALLBACK_URL, fallbackUrl)
                .putExtra(
                    EXTRA_MAX_CONNECTIONS, maxConnections.coerceAtLeast(1),
                )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            true
        }.getOrDefault(false)
    }
}

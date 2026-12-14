package com.neo.novastream.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.IBinder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Live progress of an in-app (segmented) download. */
data class MediaDownloadProgress(
    val doneBytes: Long = 0L,
    val totalBytes: Long = 0L,
    /** "running" | "done" | "failed" */
    val state: String = "running",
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
    internal val gate = Semaphore(1)

    internal fun register(id: Long, job: Job) {
        jobs[id] = job
    }

    internal fun unregister(id: Long) {
        jobs.remove(id)
    }

    internal fun update(id: Long, progress: MediaDownloadProgress) {
        _progress.value = _progress.value + (id to progress)
    }

    fun cancel(id: Long) {
        jobs[id]?.cancel()
        _progress.value = _progress.value - id
    }
}

/**
 * Fast episode/movie downloader replacing the system DownloadManager's
 * single connection (which started fast then slowed to a crawl under
 * per-connection server throttling):
 *
 * - 4 parallel HTTP range segments written into one preallocated file,
 *   so each connection gets its own share of server bandwidth.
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
 * held in memory / the service intent — never persisted or logged.
 */
object SegmentedDownloader {

    private val client = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
        .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
        .connectTimeout(10, TimeUnit.SECONDS)
        // A stalled read trips this and the segment resumes fresh.
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private const val BUFFER = 256 * 1024
    private const val MIN_PARALLEL_BYTES = 16L * 1024 * 1024

    /** Segments for a file of [total] bytes; pure + unit-tested. */
    internal fun segmentCount(total: Long): Int = when {
        total < MIN_PARALLEL_BYTES -> 1
        total < 64L * 1024 * 1024 -> 2
        else -> 4
    }

    /** Total size from a Content-Range header; pure + unit-tested. */
    internal fun parseContentRangeTotal(header: String?): Long {
        if (header.isNullOrBlank()) return -1L
        return header.substringAfterLast('/', "").trim()
            .toLongOrNull() ?: -1L
    }

    /**
     * True when a segment is crawling (throttled connection) and worth
     * reconnecting: under ~150 KB/s sustained over the window with
     * plenty left to fetch. Pure + unit-tested.
     */
    internal fun shouldReconnect(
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
    internal fun Request.Builder.applyStreamHeaders(
        userAgent: String,
        headers: Map<String, String>,
    ): Request.Builder {
        if (userAgent.isNotBlank()) header("User-Agent", userAgent)
        for ((name, value) in headers) {
            if (value.isNotBlank()) header(name, value)
        }
        return this
    }

    suspend fun download(
        url: String,
        dest: File,
        userAgent: String,
        headers: Map<String, String> = emptyMap(),
        onProgress: (done: Long, total: Long) -> Unit,
    ): Boolean {
        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, dest.name + ".part")
        return try {
            val (total, rangeSupported) = probe(url, userAgent, headers)
            val done = AtomicLong(0)
            val ok = if (rangeSupported && total > 0 &&
                segmentCount(total) > 1
            ) {
                downloadParallel(url, part, total, userAgent, headers, done) {
                    onProgress(done.get(), total)
                }
            } else {
                downloadSingle(url, part, total, rangeSupported, userAgent, headers, done) {
                    onProgress(done.get(), total)
                }
            }
            if (!ok) return false
            currentCoroutineContext().ensureActive()
            if (total > 0 && part.length() != total) return false
            if (dest.exists()) dest.delete()
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true)
                part.delete()
            }
            onProgress(dest.length(), total)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /** Range probe: (totalBytes or -1, rangeSupported). */
    private fun probe(
        url: String,
        userAgent: String,
        headers: Map<String, String> = emptyMap(),
    ): Pair<Long, Boolean> {
        val request = Request.Builder().url(url)
            .applyStreamHeaders(userAgent, headers)
            .header("Range", "bytes=0-0")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    206 -> parseContentRangeTotal(
                        response.header("Content-Range")
                    ) to true
                    200 -> (response.body?.contentLength() ?: -1L) to false
                    else -> -1L to false
                }
            }
        }.getOrDefault(-1L to false)
    }

    private suspend fun downloadParallel(
        url: String,
        part: File,
        total: Long,
        userAgent: String,
        headers: Map<String, String>,
        done: AtomicLong,
        report: () -> Unit,
    ): Boolean {
        RandomAccessFile(part, "rw").use { it.setLength(total) }
        val ranges = Updater.segmentRanges(total, segmentCount(total))
        return try {
            coroutineScope {
                ranges.map { range ->
                    async(Dispatchers.IO) {
                        downloadSegment(url, part, range, userAgent, headers, done, report)
                    }
                }.awaitAll()
            }
            true
        } catch (e: CancellationException) {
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
        report: () -> Unit,
    ) {
        var written = 0L
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                val start = range.first + written
                val request = Request.Builder().url(url)
                    .applyStreamHeaders(userAgent, headers)
                    .header("Range", "bytes=$start-${range.last}")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (response.code != 206) {
                        throw IOException("range refused: ${response.code}")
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
                                windowBytes += read
                                val now = System.currentTimeMillis()
                                if (now - windowStart >= 12_000L) {
                                    val remaining =
                                        range.last - range.first + 1 - written
                                    // Reconnect a throttled segment a
                                    // few times; after that accept the
                                    // speed (the network itself is slow).
                                    if (attempt < 4 && shouldReconnect(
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
                if (written >= range.last - range.first + 1) return
                throw IOException("segment short: $written")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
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
        report: () -> Unit,
    ): Boolean {
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                val resumeFrom = if (rangeSupported && part.exists()) {
                    part.length()
                } else {
                    0L
                }
                done.set(resumeFrom)
                val request = Request.Builder().url(url)
                    .applyStreamHeaders(userAgent, headers)
                    .apply {
                        if (resumeFrom > 0) {
                            header("Range", "bytes=$resumeFrom-")
                        }
                    }
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("http ${response.code}")
                    }
                    val append = resumeFrom > 0 && response.code == 206
                    if (!append) done.set(0)
                    val body = response.body ?: throw IOException("no body")
                    java.io.FileOutputStream(part, append)
                        .buffered(BUFFER).use { output ->
                            body.byteStream().use { input ->
                                val buffer = ByteArray(BUFFER)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    output.write(buffer, 0, read)
                                    done.addAndGet(read.toLong())
                                    report()
                                }
                            }
                        }
                }
                if (total <= 0 || part.length() >= total) return true
                throw IOException("short download")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val active = AtomicInteger(0)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val id = intent?.getLongExtra(EXTRA_ID, 0L) ?: 0L
        val url = intent?.getStringExtra(EXTRA_URL).orEmpty()
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
        val fileName = intent?.getStringExtra(EXTRA_FILE_NAME).orEmpty()
        val userAgent = intent?.getStringExtra(EXTRA_UA).orEmpty()
        val headers = decodeHeaders(intent?.getStringExtra(EXTRA_HEADERS).orEmpty())
        if (id == 0L || url.isBlank() || fileName.isBlank()) {
            if (active.get() == 0) stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel()
        val notification = buildNotification(title, 0, ongoing = true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                notificationId(id), notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(notificationId(id), notification)
        }
        active.incrementAndGet()
        MediaDownloads.update(id, MediaDownloadProgress())
        val job = scope.launch {
          try {
            val dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            val dest = dir?.let { File(it, fileName) }
            var lastNotify = 0L
            val ok = dest != null && MediaDownloads.gate.withPermit {
                SegmentedDownloader.download(
                url = url,
                dest = dest,
                userAgent = userAgent,
                headers = headers,
            ) { doneBytes, totalBytes ->
                MediaDownloads.update(
                    id, MediaDownloadProgress(doneBytes, totalBytes, "running"),
                )
                val now = System.currentTimeMillis()
                if (now - lastNotify > 750L) {
                    lastNotify = now
                    val percent = if (totalBytes > 0) {
                        ((doneBytes * 100) / totalBytes).toInt()
                    } else {
                        0
                    }
                    notify(id, buildNotification(title, percent, true))
                }
                }
            }
            MediaDownloads.update(
                id,
                MediaDownloadProgress(
                    doneBytes = dest?.length() ?: 0L,
                    totalBytes = dest?.length() ?: 0L,
                    state = if (ok) "done" else "failed",
                ),
            )
            notify(
                id,
                buildNotification(
                    title, if (ok) 100 else 0, ongoing = false, done = ok,
                ),
            )
          } catch (e: kotlinx.coroutines.CancellationException) {
            MediaDownloads.update(
                id, MediaDownloadProgress(state = "failed"),
            )
            throw e
          } finally {
            MediaDownloads.unregister(id)
            if (active.decrementAndGet() <= 0) {
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            }
          }
        }
        MediaDownloads.register(id, job)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.launch { } // no-op; jobs are cancelled with the process
        super.onDestroy()
    }

    private fun notificationId(id: Long): Int =
        7000 + ((id and 0xFFFF).toInt())

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager =
                getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL, "Downloads",
                        NotificationManager.IMPORTANCE_LOW,
                    )
                )
            }
        }
    }

    private fun buildNotification(
        title: String,
        percent: Int,
        ongoing: Boolean,
        done: Boolean = false,
    ): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle(title.ifBlank { "Streamora download" })
            .setContentText(
                when {
                    done -> "Download complete"
                    ongoing -> "Downloading… $percent%"
                    else -> "Download failed"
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
            .apply {
                if (ongoing) setProgress(100, percent, percent <= 0)
            }
            .build()
    }

    private fun notify(id: Long, notification: Notification) {
        val manager =
            getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { manager.notify(notificationId(id), notification) }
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
        internal fun encodeHeaders(headers: Map<String, String>): String =
            headers.entries.joinToString("\n") { "${it.key}\t${it.value}" }

        internal fun decodeHeaders(raw: String): Map<String, String> =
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

        /** Start a segmented download; false when the service can't start. */
        fun start(
            context: Context,
            id: Long,
            url: String,
            title: String,
            fileName: String,
            userAgent: String,
            headers: Map<String, String> = emptyMap(),
        ): Boolean = runCatching {
            val intent = Intent(context, MediaDownloadService::class.java)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_FILE_NAME, fileName)
                .putExtra(EXTRA_UA, userAgent)
                .putExtra(EXTRA_HEADERS, encodeHeaders(headers))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            true
        }.getOrDefault(false)
    }
}

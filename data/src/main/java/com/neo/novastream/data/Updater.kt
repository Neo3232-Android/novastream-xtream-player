package com.neo.novastream.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** One GitHub release that carries an installable APK asset. */
data class ReleaseInfo(
    val versionName: String,
    val tag: String,
    val title: String,
    val notes: String,
    val apkUrl: String,
    val apkSize: Long,
    /** "sha256:<hex>" digest from the GitHub API, "" when unavailable. */
    val apkDigest: String,
    val publishedAt: String,
)

/**
 * In-app updater against GitHub Releases.
 *
 * Smart patch notes: [newerReleases] returns EVERY release newer than the
 * installed version (skipped versions included), newest first, so the
 * update dialog can show all missed patch notes grouped by version.
 * Downloads are verified against the asset size and sha256 digest from
 * the GitHub API before the installer is launched. Nothing ever installs
 * without an explicit user tap.
 */
// One updater API surface: fetch + resumable download +
// session install; split is audit item 10, not this fix.
@Suppress("LargeClass")
object Updater {

    // Public download-only repo (no source); code repo is private.
    private const val HTTP_FORBIDDEN = 403
    private const val HTTP_TOO_MANY_REQUESTS = 429
    private const val HTTP_RANGE_NOT_SATISFIABLE = 416
    private const val MILLIS_PER_SECOND = 1000L
    private const val RATE_LIMIT_CAP_MS = 2 * 3600_000L
    private const val PARALLEL_SEGMENTS = 8
    private const val RELEASES_URL =
        "https://api.github.com/repos/Neo3232-Android/" +
            "streamora-downloads/releases?per_page=30"
    // Current UA (audit item 9): was hardcoded 1.2.61 forever.
    // The ViewModel notes the installed version at init; until
    // then a version-less descriptive UA (never a stale one).
    @Volatile private var notedVersion: String = ""

    fun noteInstalledVersion(version: String) {
        if (version.isNotBlank()) notedVersion = version.trim()
    }

    fun userAgent(version: String = notedVersion): String {
        val v = version.trim().removePrefix("v").removePrefix("V")
        val name = if (v.isBlank()) "Streamora" else "Streamora/$v"
        return "$name (Android IPTV player; " +
            "https://github.com/Neo3232-Android/streamora-downloads)"
    }

    // Dedicated dispatcher: OkHttp's default caps 5 concurrent
    // requests per host, which would serialise segment downloads.
    private val client = OkHttpClient.Builder()
        .dispatcher(Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 16
        })
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    // ---- Pure version logic (unit-tested) ----

    /** "v1.2.7" / "1.2.7-beta" -> [1,2,7]; unparseable parts become 0. */
    fun parseVersion(raw: String): List<Int> =
        raw.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-').substringBefore('+')
            .split('.')
            .map { part -> part.filter { it.isDigit() }.toIntOrNull() ?: 0 }
            .ifEmpty { listOf(0) }

    /** Negative / zero / positive like [Comparable.compareTo]. */
    fun compareVersions(a: String, b: String): Int {
        val pa = parseVersion(a)
        val pb = parseVersion(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val diff = (pa.getOrElse(i) { 0 }) - (pb.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return 0
    }

    /**
     * All releases newer than [installedVersion], newest first — this is
     * the skipped-versions aggregation for smart patch notes.
     */
    fun newerReleases(
        releases: List<ReleaseInfo>,
        installedVersion: String,
    ): List<ReleaseInfo> = releases
        .filter { compareVersions(it.versionName, installedVersion) > 0 }
        .sortedWith { a, b -> compareVersions(b.versionName, a.versionName) }

    /**
     * Clean release-note markdown into readable bullet lines: drop
     * headings markers, links keep their text, bold/code markers removed,
     * blank lines collapsed. Older technical notes still read gracefully.
     */
    fun cleanNotes(raw: String): List<String> {
        val lines = mutableListOf<String>()
        for (line in raw.lines()) {
            var text = line.trim()
            if (text.isEmpty()) continue
            if (text.startsWith("```")) continue
            text = text.replace(Regex("""^#{1,6}\s*"""), "")
            text = text.replace(Regex("""\[([^\]]+)\]\([^)]*\)"""), "$1")
            text = text.replace("**", "").replace("__", "").replace("`", "")
            text = text.replace(Regex("""^[-*•]\s*"""), "• ")
            if (text.isNotBlank()) lines += text
        }
        return lines
    }

    /** Parse the GitHub releases JSON array; only APK-carrying releases. */
    fun parseReleases(body: String): List<ReleaseInfo> {
        val root = runCatching {
            JsonUtil.json.parseToJsonElement(body) as? JsonArray
        }.getOrNull() ?: return emptyList()
        val out = mutableListOf<ReleaseInfo>()
        for (el in root) {
            val obj = el as? JsonObject ?: continue
            fun str(key: String): String =
                (obj[key] as? JsonPrimitive)?.content.orEmpty()
            if (str("draft") == "true" || str("prerelease") == "true") continue
            val tag = str("tag_name")
            // Android releases only: vX.Y.Z (Windows/iOS tags rejected
            // even if not marked prerelease).
            if (!Regex("""^v\d+\.\d+\.\d+$""").matches(tag)) continue
            val assets = obj["assets"] as? JsonArray ?: continue
            var apk: JsonObject? = null
            for (assetEl in assets) {
                val asset = assetEl as? JsonObject ?: continue
                val name = (asset["name"] as? JsonPrimitive)?.content.orEmpty()
                if (name.equals("Streamora.apk", ignoreCase = true)) {
                    apk = asset
                    break
                }
            }
            val asset = apk ?: continue
            fun assetStr(key: String): String =
                (asset[key] as? JsonPrimitive)?.content.orEmpty()
            val url = assetStr("browser_download_url")
            val host = runCatching {
                java.net.URI(url).host?.lowercase()
            }.getOrNull()
            if (!url.startsWith("https://") || host == null ||
                !(host == "github.com" ||
                    host.endsWith(".githubusercontent.com"))
            ) continue
            out += ReleaseInfo(
                versionName = tag.removePrefix("v").removePrefix("V"),
                tag = tag,
                title = str("name").ifBlank { "Streamora $tag" },
                notes = str("body"),
                apkUrl = url,
                apkSize = assetStr("size").toLongOrNull() ?: 0L,
                apkDigest = assetStr("digest"),
                publishedAt = str("published_at"),
            )
        }
        return out
    }

    // ---- Network ----

    /** Outcome of a releases fetch, rate-limit aware. */
    data class FetchOutcome(
        val releases: List<ReleaseInfo> = emptyList(),
        /** Epoch ms until which GitHub asked us to stop, 0 = not limited. */
        val rateLimitedUntilMs: Long = 0L,
        val failed: Boolean = false,
    )

    /**
     * Pure rate-limit decision (unit-tested): GitHub signals
     * exhaustion as 403/429 with X-RateLimit-Remaining: 0 and
     * X-RateLimit-Reset (epoch seconds), or Retry-After on
     * secondary limits. Returns epoch ms to wait until, capped
     * at +2h so a bogus header cannot mute updates for days;
     * 0 when not rate-limited.
     */
    fun rateLimitedUntilMs(
        code: Int,
        remaining: String?,
        resetEpochSec: String?,
        retryAfterSec: String?,
        nowMs: Long,
    ): Long {
        val retryAfter = retryAfterSec?.toLongOrNull()
        val resetMs = resetEpochSec?.toLongOrNull()
            ?.times(MILLIS_PER_SECOND)
        val capMs = nowMs + RATE_LIMIT_CAP_MS
        return when {
            code != HTTP_FORBIDDEN &&
                code != HTTP_TOO_MANY_REQUESTS -> 0L
            retryAfter != null && retryAfter > 0 -> minOf(
                nowMs + retryAfter * MILLIS_PER_SECOND,
                capMs,
            )
            remaining?.trim() != "0" -> 0L
            resetMs == null || resetMs <= nowMs -> 0L
            else -> minOf(resetMs, capMs)
        }
    }

    /** Fetch releases; empty list on any failure (offline degrades silently). */
    suspend fun fetchReleases(): List<ReleaseInfo> =
        fetchReleasesOutcome().releases

    suspend fun fetchReleasesOutcome(): FetchOutcome =
        withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(RELEASES_URL)
                .header("User-Agent", userAgent())
                .header("Accept", "application/vnd.github+json")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val until = rateLimitedUntilMs(
                        code = response.code,
                        remaining = response.header("X-RateLimit-Remaining"),
                        resetEpochSec = response.header("X-RateLimit-Reset"),
                        retryAfterSec = response.header("Retry-After"),
                        nowMs = System.currentTimeMillis(),
                    )
                    return@use FetchOutcome(
                        rateLimitedUntilMs = until, failed = true,
                    )
                }
                val bytes = response.body?.byteStream()?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (out.size() + read > 4 * 1024 * 1024) {
                            return@use ByteArray(0)
                        }
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                } ?: return@use FetchOutcome(failed = true)
                if (bytes.isEmpty()) return@use FetchOutcome(failed = true)
                FetchOutcome(
                    releases = parseReleases(bytes.toString(Charsets.UTF_8)),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FetchOutcome(failed = true)
        }
    }

    /** Byte ranges for a parallel download; pure + unit-tested. */
    fun segmentRanges(size: Long, parts: Int): List<LongRange> {
        if (size <= 0 || parts <= 1) return listOf(0L until maxOf(size, 1L))
        val chunk = (size + parts - 1) / parts
        return (0 until parts).mapNotNull { i ->
            val start = i * chunk
            if (start >= size) null
            else start until minOf(start + chunk, size)
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(256 * 1024).use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun digestMatches(file: File, release: ReleaseInfo): Boolean {
        if (release.apkSize > 0 && file.length() != release.apkSize) {
            return false
        }
        val expected = release.apkDigest.removePrefix("sha256:").lowercase()
        if (expected.isBlank() ||
            !release.apkDigest.startsWith("sha256:")
        ) {
            // No digest = unverified APK; never install it.
            return false
        }
        return sha256Hex(file) == expected
    }

    /**
     * Download [release]'s APK as fast as possible (v1.2.9): an
     * already-downloaded verified APK is reused instantly; otherwise
     * 8 parallel HTTP range segments (GitHub's CDN supports ranges)
     * with 256KB buffers, falling back to a single stream when ranges
     * are refused. Size + sha256 are verified (streaming digest)
     * before the installer ever sees the file. Progress 0..100.
     */
    /**
     * Already-downloaded, digest-verified APK for [release], or
     * null. Lets the metered Data-saver gate allow installing
     * without any network while still blocking the download.
     */
    fun cachedApk(context: Context, release: ReleaseInfo): File? {
        val target = File(
            File(context.cacheDir, "updates"),
            "Streamora-${release.versionName}.apk",
        )
        return target.takeIf {
            it.exists() && digestMatches(it, release)
        }
    }

    /**
     * Remaining byte range for one segment given [existing]
     * bytes already on disk from an interrupted attempt; null
     * when the segment is already complete. Pure + tested.
     * An oversized segment (corrupt/foreign) restarts whole.
     */
    fun resumeRange(range: LongRange, existing: Long): LongRange? {
        val len = range.last - range.first + 1
        return when {
            existing <= 0L -> range
            existing >= len -> if (existing == len) null else range
            else -> (range.first + existing)..range.last
        }
    }

    /**
     * Download [release]'s APK, RESUMING an interrupted attempt
     * (audit item 9): parallel segment files and the single-
     * stream .part survive process death / cancel / network
     * failure and continue by HTTP Range instead of restarting
     * from zero. Size + sha256 verified before install; a
     * complete-but-corrupt file is deleted so resume cannot
     * loop on bad bytes. Progress 0..100, seeded from disk.
     */
    suspend fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Int) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val target = File(dir, "Streamora-${release.versionName}.apk")
            if (target.exists() && digestMatches(target, release)) {
                onProgress(100)
                return@withContext target
            }
            // Drop other versions' partials; keep this version's.
            dir.listFiles()?.forEach { f ->
                if (!f.name.startsWith(target.name)) f.delete()
            }
            val tmp = File(dir, target.name + ".part")
            if (tmp.exists() && release.apkSize > 0 &&
                tmp.length() == release.apkSize
            ) {
                if (digestMatches(tmp, release)) {
                    if (target.exists()) target.delete()
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true); tmp.delete()
                    }
                    deleteSegments(tmp)
                    onProgress(100)
                    return@withContext target
                }
                // Complete but corrupt: never resume bad bytes.
                tmp.delete(); deleteSegments(tmp)
            }
            val received = java.util.concurrent.atomic.AtomicLong(0)
            val lastPercent = java.util.concurrent.atomic.AtomicInteger(-1)
            fun report() {
                val total = release.apkSize
                val percent = if (total > 0) {
                    ((received.get() * 100) / total).toInt()
                        .coerceIn(0, 100)
                } else -1
                if (lastPercent.getAndSet(percent) != percent) {
                    onProgress(percent)
                }
            }
            val parallelOk = release.apkSize > 1024L * 1024 &&
                downloadParallel(release, tmp, received) { report() }
            if (!parallelOk) {
                // Single-stream resumes from the .part length;
                // received re-seeds inside from disk.
                if (!downloadSingle(release, tmp, received) { report() }) {
                    // Keep .part: next tap resumes, not restarts.
                    return@withContext null
                }
            }
            if (!digestMatches(tmp, release)) {
                tmp.delete(); deleteSegments(tmp)
                return@withContext null
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            deleteSegments(tmp)
            onProgress(100)
            target
        } catch (e: CancellationException) {
            // "Later" / process death: partials stay for resume.
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private fun segmentFiles(tmp: File): List<File> =
        (0 until PARALLEL_SEGMENTS).map { File(tmp.parentFile, tmp.name + ".seg$it") }

    private fun deleteSegments(tmp: File) {
        segmentFiles(tmp).forEach { it.delete() }
    }

    /** 8 range segments in parallel, each resumable; false => fallback. */
    private suspend fun downloadParallel(
        release: ReleaseInfo,
        tmp: File,
        received: java.util.concurrent.atomic.AtomicLong,
        report: () -> Unit,
    ): Boolean = try {
        val ranges = segmentRanges(release.apkSize, 8)
        val parts = ranges.mapIndexed { i, _ ->
            File(tmp.parentFile, tmp.name + ".seg$i")
        }
        // Seed progress from bytes already on disk.
        received.set(
            ranges.indices.sumOf { i ->
                val len = ranges[i].last - ranges[i].first + 1
                parts[i].length().let { if (it > len) 0L else it }
            },
        )
        report()
        coroutineScope {
            ranges.mapIndexed { i, range ->
                async(Dispatchers.IO) {
                    val segLen = range.last - range.first + 1
                    var attempt = 0
                    while (true) {
                        val existing = parts[i].length()
                        val remaining = resumeRange(range, existing)
                        if (remaining == null) break
                        if (existing > segLen) parts[i].delete()
                        try {
                            val request = Request.Builder()
                                .url(release.apkUrl)
                                .header("User-Agent", userAgent())
                                .header(
                                    "Range",
                                    "bytes=${remaining.first}-${remaining.last}",
                                )
                                .build()
                            client.newCall(request).execute()
                                .use { response ->
                                    if (response.code != 206) {
                                        error("range refused: " + response.code)
                                    }
                                    // Never append bytes that do not
                                    // start exactly where we asked.
                                    val contentRange =
                                        response.header("Content-Range")
                                    val servedStart = contentRange
                                        ?.substringAfter("bytes ", "")
                                        ?.substringBefore('-')
                                        ?.toLongOrNull()
                                    if (servedStart != null &&
                                        servedStart != remaining.first
                                    ) {
                                        parts[i].delete()
                                        received.addAndGet(
                                            -existing.coerceAtMost(segLen),
                                        )
                                        error("range mismatch")
                                    }
                                    val body = response.body
                                        ?: error("no body")
                                    body.byteStream().use { input ->
                                        java.io.FileOutputStream(
                                            parts[i], existing in 1 until segLen,
                                        ).buffered(256 * 1024)
                                            .use { output ->
                                                val buffer =
                                                    ByteArray(256 * 1024)
                                                var have =
                                                    if (existing in 1 until segLen) {
                                                        existing
                                                    } else 0L
                                                while (have < segLen) {
                                                    currentCoroutineContext()
                                                        .ensureActive()
                                                    val read =
                                                        input.read(buffer)
                                                    if (read < 0) break
                                                    val toWrite = minOf(
                                                        read.toLong(),
                                                        segLen - have,
                                                    ).toInt()
                                                    if (toWrite > 0) {
                                                        output.write(
                                                            buffer, 0, toWrite,
                                                        )
                                                        have += toWrite
                                                        received.addAndGet(
                                                            toWrite.toLong(),
                                                        )
                                                        report()
                                                    }
                                                }
                                            }
                                    }
                                }
                            check(parts[i].length() == segLen) {
                                "segment size mismatch"
                            }
                            break
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // Bytes written stay on disk and stay
                            // counted: the retry resumes from them.
                            if (++attempt >= 3) throw e
                        }
                    }
                }
            }.awaitAll()
        }
        // Assemble in order (local copy, fast).
        tmp.outputStream().buffered(256 * 1024).use { output ->
            for (part in parts) {
                part.inputStream().buffered(256 * 1024).use { input ->
                    input.copyTo(output, 256 * 1024)
                }
            }
        }
        tmp.length() == release.apkSize
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** Single-stream fallback, resumable from the .part length. */
    private suspend fun downloadSingle(
        release: ReleaseInfo,
        tmp: File,
        received: java.util.concurrent.atomic.AtomicLong,
        report: () -> Unit,
    ): Boolean = try {
        val ceiling = if (release.apkSize > 0) {
            release.apkSize
        } else {
            256L * 1024 * 1024
        }
        var existing = tmp.length()
        if (existing > ceiling) {
            tmp.delete(); existing = 0L
        }
        if (existing == ceiling && release.apkSize > 0) {
            received.set(existing); report(); true
        } else {
            received.set(existing); report()
            val builder = Request.Builder()
                .url(release.apkUrl)
                .header("User-Agent", userAgent())
            if (existing > 0) {
                builder.header("Range", "bytes=$existing-")
            }
            client.newCall(builder.build()).execute().use { response ->
                when {
                    response.code == HTTP_RANGE_NOT_SATISFIABLE && existing > 0 -> {
                        // Server says we already hold it all;
                        // digest check by caller decides.
                        received.set(existing); report(); true
                    }
                    !response.isSuccessful -> false
                    else -> {
                        // 206 = append; 200 = server ignored the
                        // range, restart the file from zero.
                        val append = existing > 0 && response.code == 206
                        if (!append) received.set(0)
                        val body = response.body ?: return@use false
                        body.byteStream().use { input ->
                            java.io.FileOutputStream(tmp, append)
                                .buffered(256 * 1024).use { output ->
                                    val buffer = ByteArray(256 * 1024)
                                    while (true) {
                                        currentCoroutineContext()
                                            .ensureActive()
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        val allowed = (
                                            ceiling - received.get()
                                            ).coerceAtLeast(0L)
                                        val toWrite = minOf(
                                            read.toLong(), allowed,
                                        ).toInt()
                                        if (toWrite > 0) {
                                            output.write(buffer, 0, toWrite)
                                        }
                                        received.addAndGet(toWrite.toLong())
                                        report()
                                        if (received.get() >= ceiling) break
                                    }
                                }
                        }
                        release.apkSize <= 0 ||
                            tmp.length() == release.apkSize
                    }
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    sealed interface InstallResult {
        /** Session committed; progress keeps arriving via the
         *  callbacks passed to installApk until finished. */
        data class Launched(val sessionId: Int) : InstallResult
        data object NeedsPermission : InstallResult

        /** A sealed session is already installing; never
         *  abandon it (that was the aborted-error race). */
        data class AlreadyInstalling(
            val sessionId: Int,
        ) : InstallResult

        /** Real pre-commit reason, shown verbatim. */
        data class Failed(val reason: String) : InstallResult
    }

    /** Pure archive gate (unit-tested): only a newer build of
     *  this exact package, signed by the same key, may install. */
    fun archiveInstallable(
        archivePackage: String?,
        ownPackage: String,
        archiveVersionCode: Long,
        installedVersionCode: Long,
        archiveCerts: Set<String>,
        installedCerts: Set<String>,
    ): Boolean =
        archivePackage == ownPackage &&
            archiveVersionCode > installedVersionCode &&
            archiveCerts.isNotEmpty() &&
            archiveCerts == installedCerts

    @Suppress("DEPRECATION")
    private fun certDigests(
        info: android.content.pm.PackageInfo,
    ): Set<String> {
        // signingInfo can be null for archive files even with
        // both flags on some OEM builds; fall back to the
        // legacy signatures array (same cert, still compared
        // exactly — verification is not weakened).
        val sigs = (
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.signingInfo?.apkContentsSigners
            } else {
                null
            }
            ) ?: info.signatures
            ?: return emptySet()
        return sigs.map { sig ->
            MessageDigest.getInstance("SHA-256")
                .digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    /**
     * Install via a PackageInstaller SESSION (v1.2.230).
     *
     * Root cause of the v1.2.229 "Installing..." hang: the old
     * ACTION_VIEW flow handed the system installer a content://
     * URI served by Streamora's OWN FileProvider, so the
     * installer copied the APK by reading through this app's
     * process. ColorOS freezes/kills background apps during
     * install, the provider read stalls, and the system dialog
     * sits on "Installing..." forever with no error. A session
     * stages the bytes into system-owned storage BEFORE commit,
     * so install no longer depends on this process staying
     * alive. Archive package/version/signing and free space
     * are verified first; stale sessions are abandoned.
     */
    /**
     * Abandon unsealed/stale sessions only. Never abandon a
     * sealed/committed session: a re-tap while it installs used
     * to abort it and toast a failure racing the real install.
     * Returns true when such a session is already installing.
     */
    private fun pruneSessions(
        installer: PackageInstaller,
    ): Boolean {
        val now = System.currentTimeMillis()
        var alreadyInstalling = false
        installer.mySessions.forEach { session ->
            val age = if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            ) {
                now - session.createdMillis
            } else {
                0L
            }
            if (InstallStatusPolicy.shouldAbandon(
                    session.isSealed, age,
                )
            ) {
                runCatching {
                    installer.abandonSession(session.sessionId)
                }
            } else {
                alreadyInstalling = true
            }
        }
        return alreadyInstalling
    }

    /** Archive must be this app, newer, same signing cert. */
    @Suppress("DEPRECATION")
    private fun verifyArchive(context: Context, file: File) {
        val pm = context.packageManager
        val flags = InstallStatusPolicy.archiveFlags(
            Build.VERSION.SDK_INT,
        )
        val archive = pm.getPackageArchiveInfo(
            file.absolutePath, flags,
        ) ?: error("update file could not be read")
        val installed = pm.getPackageInfo(
            context.packageName, flags,
        )
        val archiveCode = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        ) archive.longVersionCode else archive.versionCode.toLong()
        val installedCode = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        ) installed.longVersionCode else installed.versionCode.toLong()
        check(
            archiveInstallable(
                archive.packageName, context.packageName,
                archiveCode, installedCode,
                certDigests(archive),
                certDigests(installed),
            ),
        ) {
            "update file does not match this app " +
                "(package, version or signing)"
        }
    }

    /** Retained so the system callback is not GC'd while the
     *  system-installer session installs (v1.2.237: installing was
     *  invisible — dialog closed, no progress anywhere). */
    @Volatile
    private var installCallback:
        PackageInstaller.SessionCallback? = null

    /**
     * Forward real PackageInstaller progress for [sessionId]
     * as dialog percent (staging 0..30, install 30..100) and
     * report completion once. Main-thread callbacks.
     */
    private fun observeInstall(
        context: Context,
        sessionId: Int,
        onProgress: (Int) -> Unit,
        onFinished: (Boolean) -> Unit,
    ) {
        val installer = context.packageManager.packageInstaller
        installCallback?.let {
            runCatching { installer.unregisterSessionCallback(it) }
        }
        val callback = object :
            PackageInstaller.SessionCallback() {
            override fun onCreated(id: Int) = Unit
            override fun onBadgingChanged(id: Int) = Unit
            override fun onActiveChanged(
                id: Int,
                active: Boolean,
            ) = Unit

            override fun onProgressChanged(
                id: Int,
                progress: Float,
            ) {
                if (id == sessionId) {
                    onProgress(
                        InstallStatusPolicy
                            .installPercent(progress),
                    )
                }
            }

            override fun onFinished(
                id: Int,
                success: Boolean,
            ) {
                if (id != sessionId) return
                runCatching {
                    installer.unregisterSessionCallback(this)
                }
                if (installCallback === this) {
                    installCallback = null
                }
                onProgress(if (success) 100 else 0)
                onFinished(success)
            }
        }
        installCallback = callback
        installer.registerSessionCallback(
            callback, Handler(Looper.getMainLooper()),
        )
    }

    suspend fun installApk(
        context: Context,
        file: File,
        targetVersion: String = "",
        onProgress: (Int) -> Unit = {},
        onFinished: (Boolean) -> Unit = {},
    ): InstallResult =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                return@withContext InstallResult.NeedsPermission
            }
            runCatching<InstallResult> {
                val pm = context.packageManager
                verifyArchive(context, file)
                // Installer needs room to stage + dexopt beside
                // the installed copy.
                check(
                    context.cacheDir.usableSpace > file.length() * 3,
                ) { "not enough storage to install" }

                val installer = pm.packageInstaller
                if (pruneSessions(installer)) {
                    val sealedId = installer.mySessions
                        .firstOrNull { it.isSealed }?.sessionId
                        ?: -1
                    if (sealedId >= 0) {
                        observeInstall(
                            context, sealedId,
                            onProgress, onFinished,
                        )
                    }
                    return@runCatching InstallResult
                        .AlreadyInstalling(sealedId)
                }
                val params = PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL,
                ).apply {
                    setAppPackageName(context.packageName)
                    setSize(file.length())
                    // Mohammed's exact flow: Android system
                    // installer pops up (pending-user-action,
                    // launched by InstallStatusReceiver while
                    // this app is foreground), he taps
                    // Install, Android shows installing, then
                    // Open/Done. Session staging keeps bytes
                    // in system storage, so no FileProvider
                    // hang like the old ACTION_VIEW flow.
                    if (Build.VERSION.SDK_INT >=
                        Build.VERSION_CODES.S
                    ) {
                        setRequireUserAction(
                            InstallStatusPolicy.requireUserAction(
                                Build.VERSION.SDK_INT,
                            ) ?: PackageInstaller.SessionParams
                                .USER_ACTION_REQUIRED,
                        )
                    }
                }
                val sessionId = installer.createSession(params)
                try {
                    installer.openSession(sessionId).use { session ->
                        session.openWrite(
                            "Streamora.apk", 0, file.length(),
                        ).use { out ->
                            // Chunked copy so staging shows
                            // real progress (0..30 band).
                            file.inputStream().buffered(256 * 1024)
                                .use { input ->
                                    val buf = ByteArray(256 * 1024)
                                    var copied = 0L
                                    while (true) {
                                        val read = input.read(buf)
                                        if (read < 0) break
                                        out.write(buf, 0, read)
                                        copied += read
                                        onProgress(
                                            InstallStatusPolicy
                                                .stagingPercent(
                                                    copied,
                                                    file.length(),
                                                ),
                                        )
                                    }
                                }
                            session.fsync(out)
                        }
                        val intent = Intent(
                            context, InstallStatusReceiver::class.java,
                        ).setAction(InstallStatusReceiver.ACTION)
                        val pending = PendingIntent.getBroadcast(
                            context, sessionId, intent,
                            PendingIntent.FLAG_UPDATE_CURRENT or
                                PendingIntent.FLAG_MUTABLE,
                        )
                        // Persist BEFORE commit: Android kills
                        // this process to replace the app, and
                        // the next launch reports the result.
                        InstallStatusStore.recordCommitted(
                            context, sessionId, targetVersion,
                        )
                        // Observe BEFORE commit so no early
                        // progress/finish event is missed.
                        observeInstall(
                            context, sessionId,
                            onProgress, onFinished,
                        )
                        onProgress(
                            InstallStatusPolicy
                                .installPercent(0f),
                        )
                        session.commit(pending.intentSender)
                    }
                } catch (e: Exception) {
                    runCatching { installer.abandonSession(sessionId) }
                    throw e
                }
                InstallResult.Launched(sessionId)
            }.getOrElse { e ->
                val reason = e.message?.takeIf {
                    it.isNotBlank()
                } ?: e.javaClass.simpleName
                AppLog.w("updater-install") {
                    "pre-commit failed: $reason"
                }
                InstallResult.Failed(reason)
            }
        }

    /** Recovery when a sealed session still awaits the user:
     *  reopen the system session-details screen for it. */
    fun openPendingInstall(context: Context): Boolean =
        runCatching {
            val session = context.packageManager.packageInstaller
                .mySessions.firstOrNull { it.isSealed }
                ?: return@runCatching false
            val intent = session.createDetailsIntent()
                ?: return@runCatching false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)

    fun openInstallPermissionSettings(context: Context) {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.packageName),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}

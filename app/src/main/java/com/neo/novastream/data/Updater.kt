package com.neo.novastream.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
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
object Updater {

    // Public download-only repo (no source); code repo is private.
    private const val RELEASES_URL =
        "https://api.github.com/repos/Neo3232-Android/" +
            "streamora-downloads/releases?per_page=30"
    private const val UA =
        "Streamora/1.2.61 (Android IPTV player; " +
            "https://github.com/Neo3232-Android/streamora-downloads)"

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
            if (!Regex("^v\\d+\\.\\d+\\.\\d+$").matches(tag)) continue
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

    /** Fetch releases; empty list on any failure (offline degrades silently). */
    suspend fun fetchReleases(): List<ReleaseInfo> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(RELEASES_URL)
                .header("User-Agent", UA)
                .header("Accept", "application/vnd.github+json")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList<ReleaseInfo>()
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
                } ?: return@use emptyList<ReleaseInfo>()
                if (bytes.isEmpty()) return@use emptyList<ReleaseInfo>()
                parseReleases(bytes.toString(Charsets.UTF_8))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Byte ranges for a parallel download; pure + unit-tested. */
    internal fun segmentRanges(size: Long, parts: Int): List<LongRange> {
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
            val tmp = File(dir, target.name + ".part")
            tmp.delete()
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
            // v1.2.51 root cause of slow updates: the old >8MB gate
            // meant the ~5.5MB APK ALWAYS used one single stream.
            // Parallel ranges now engage for anything over 1MB.
            val parallelOk = release.apkSize > 1024L * 1024 &&
                downloadParallel(release, tmp, received) { report() }
            if (!parallelOk) {
                received.set(0)
                lastPercent.set(-1)
                if (!downloadSingle(release, tmp, received) { report() }) {
                    tmp.delete()
                    return@withContext null
                }
            }
            if (!digestMatches(tmp, release)) {
                tmp.delete()
                return@withContext null
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            onProgress(100)
            target
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** 8 range segments in parallel; false => caller falls back. */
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
        try {
            coroutineScope {
                ranges.mapIndexed { i, range ->
                    async(Dispatchers.IO) {
                        // Retry a flaky segment instead of discarding
                        // all progress into the slow single-stream
                        // fallback; accounting stays exact by
                        // subtracting this segment's bytes on retry.
                        var attempt = 0
                        while (true) {
                            val segReceived =
                                java.util.concurrent.atomic.AtomicLong(0)
                            try {
                                val request = Request.Builder()
                                    .url(release.apkUrl)
                                    .header("User-Agent", UA)
                                    .header(
                                        "Range",
                                        "bytes=${range.first}-${range.last}",
                                    )
                                    .build()
                                client.newCall(request).execute()
                                    .use { response ->
                                        if (response.code != 206) {
                                            error(
                                                "range refused: " +
                                                    response.code
                                            )
                                        }
                                        val body = response.body
                                            ?: error("no body")
                                        body.byteStream().use { input ->
                                            parts[i].outputStream()
                                                .buffered(256 * 1024)
                                                .use { output ->
                                                    val buffer =
                                                        ByteArray(256 * 1024)
                                                    while (true) {
                                                        currentCoroutineContext()
                                                            .ensureActive()
                                                        val read =
                                                            input.read(buffer)
                                                        if (read < 0) break
                                                        val segLen = range.last -
                                                            range.first + 1
                                                        val allowed = (
                                                            segLen -
                                                                segReceived.get()
                                                            ).coerceAtLeast(0L)
                                                        val toWrite = minOf(
                                                            read.toLong(), allowed,
                                                        ).toInt()
                                                        if (toWrite > 0) {
                                                            output.write(
                                                                buffer, 0, toWrite,
                                                            )
                                                        }
                                                        segReceived
                                                            .addAndGet(
                                                                toWrite.toLong()
                                                            )
                                                        received.addAndGet(
                                                            toWrite.toLong()
                                                        )
                                                        if (segReceived.get() >=
                                                            segLen
                                                        ) break
                                                        report()
                                                    }
                                                }
                                        }
                                    }
                                check(parts[i].length() ==
                                    range.last - range.first + 1) {
                                    "segment size mismatch"
                                }
                                break
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                received.addAndGet(-segReceived.get())
                                report()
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
        } finally {
            parts.forEach { it.delete() }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** Single-stream fallback, 256KB buffers, no throttling. */
    private suspend fun downloadSingle(
        release: ReleaseInfo,
        tmp: File,
        received: java.util.concurrent.atomic.AtomicLong,
        report: () -> Unit,
    ): Boolean = try {
        val request = Request.Builder()
            .url(release.apkUrl)
            .header("User-Agent", UA)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use false
            val body = response.body ?: return@use false
            body.byteStream().use { input ->
                tmp.outputStream().buffered(256 * 1024).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        val ceiling = if (release.apkSize > 0) {
                            release.apkSize
                        } else {
                            256L * 1024 * 1024
                        }
                        val allowed = (ceiling - received.get())
                            .coerceAtLeast(0L)
                        val toWrite = minOf(read.toLong(), allowed).toInt()
                        if (toWrite > 0) output.write(buffer, 0, toWrite)
                        received.addAndGet(toWrite.toLong())
                        report()
                        if (received.get() >= ceiling) break
                    }
                }
            }
            true
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    sealed interface InstallResult {
        data object Launched : InstallResult
        data object NeedsPermission : InstallResult
        data object Failed : InstallResult
    }

    /**
     * Launch the system installer for a downloaded APK. Returns
     * [InstallResult.NeedsPermission] when "install unknown apps" is not
     * granted yet; call [openInstallPermissionSettings] then retry.
     */
    fun installApk(context: Context, file: File): InstallResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            return InstallResult.NeedsPermission
        }
        return runCatching {
            val uri: Uri = FileProvider.getUriForFile(
                context,
                context.packageName + ".fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            InstallResult.Launched
        }.getOrDefault(InstallResult.Failed)
    }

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

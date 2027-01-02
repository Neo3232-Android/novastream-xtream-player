package com.neo.novastream.data

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    // Audit1 #9: serialize APK writers. Cancel-then-retap must
    // never run two writers on the same .part/segments.
    private val downloadMutex = Mutex()

    // Public download-only repo (no source); code repo is private.
    private const val HTTP_FORBIDDEN = 403
    private const val HTTP_TOO_MANY_REQUESTS = 429
    private const val HTTP_RANGE_NOT_SATISFIABLE = 416
    private const val MILLIS_PER_SECOND = 1000L
    private const val RATE_LIMIT_CAP_MS = 2 * 3600_000L
    private const val PARALLEL_SEGMENTS = 8
    private const val RELEASES_URL =
        "https://api.github.com/repos/Neo3232-Android/" +
            "streamora-downloads/releases?per_page=5"
    // Static manifest on the downloads repo (raw CDN): no
    // GitHub API quota, tiny body. API is fallback only.
    const val MANIFEST_URL =
        "https://raw.githubusercontent.com/Neo3232-Android/" +
            "streamora-downloads/main/update.json"
    // Cloudflare mirror of the same public manifest; second
    // source only, GitHub API last. App validation unchanged,
    // so a bad mirror cannot inject a non-GitHub APK URL.
    const val MANIFEST_MIRROR_URL =
        "https://streamora-edge.dealhunt-gdh.workers.dev/update.json"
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

    // Audit2 #43: the releases API gets its own client with a
    // hard call timeout — a slow-drip API response must not hang
    // the update check forever. Downloads keep the client above
    // (a call timeout there would kill a large slow APK).
    private val apiClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    // Audit2 #43: ETag revalidation. A 304 does not count against
    // GitHub's 60/hr unauthenticated budget, so foreground checks
    // on a shared CGNAT IP stop burning the quota. In-memory only:
    // process death refetches once, which is correct.
    @Volatile private var releasesEtag: String = ""
    @Volatile private var releasesCache: List<ReleaseInfo> = emptyList()
    @Volatile private var rateHorizonMs: Long = 0L
    @Volatile private var prefs: android.content.SharedPreferences? = null

    /** Load persisted ETag/cache/rate horizon (process death
     *  must not re-burn API quota or forget a rate limit). */
    fun initPersistence(context: Context) {
        val sp = context.getSharedPreferences(
            "updater_cache", Context.MODE_PRIVATE,
        )
        prefs = sp
        releasesEtag = sp.getString("etag", "").orEmpty()
        rateHorizonMs = sp.getLong("rate_until", 0L)
        val body = sp.getString("cache_body", "").orEmpty()
        if (body.isNotBlank()) {
            releasesCache = parseManifest(body)
                .ifEmpty { parseReleases(body) }
        }
    }

    fun persistedRateLimitedUntilMs(): Long = rateHorizonMs

    /** Test seam: in-memory state must not leak between tests. */
    fun resetForTest() {
        releasesEtag = ""; releasesCache = emptyList()
        rateHorizonMs = 0L
    }

    private fun persistCache(etag: String, body: String) {
        if (etag.isNotBlank()) releasesEtag = etag
        prefs?.edit()
            ?.putString("etag", releasesEtag)
            ?.putString("cache_body", body)
            ?.apply()
    }

    private fun persistRateHorizon(untilMs: Long) {
        if (untilMs > rateHorizonMs) {
            rateHorizonMs = untilMs
            prefs?.edit()?.putLong("rate_until", untilMs)?.apply()
        }
    }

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

    enum class CheckError {
        NONE, RATE_LIMITED, HTTP, DNS, TLS, TIMEOUT, PARSE, NETWORK,
    }

    /** Outcome of a releases fetch, rate-limit aware. */
    data class FetchOutcome(
        val releases: List<ReleaseInfo> = emptyList(),
        /** Epoch ms until which GitHub asked us to stop, 0 = not limited. */
        val rateLimitedUntilMs: Long = 0L,
        val failed: Boolean = false,
        val error: CheckError = CheckError.NONE,
        val httpCode: Int = 0,
    )

    /** Parse static update.json manifest; empty on malformed. */
    fun parseManifest(body: String): List<ReleaseInfo> {
        val root = runCatching {
            JsonUtil.json.parseToJsonElement(body) as? JsonObject
        }.getOrNull() ?: return emptyList()
        val arr = root["releases"] as? JsonArray
            ?: JsonArray(listOf(root))
        val out = mutableListOf<ReleaseInfo>()
        for (el in arr) {
            val obj = el as? JsonObject ?: continue
            fun str(k: String) =
                (obj[k] as? JsonPrimitive)?.content.orEmpty()
            val tag = str("tag").ifBlank {
                "v" + str("version").removePrefix("v")
            }
            if (!Regex("""^v\d+\.\d+\.\d+$""").matches(tag)) continue
            val url = str("apkUrl")
            val host = runCatching {
                java.net.URI(url).host?.lowercase()
            }.getOrNull()
            if (!url.startsWith("https://") || host == null ||
                !(host == "github.com" ||
                    host.endsWith(".githubusercontent.com"))
            ) continue
            val digest = str("apkDigest").ifBlank {
                str("sha256").takeIf { it.isNotBlank() }
                    ?.let { "sha256:$it" }.orEmpty()
            }
            // Phase 6: a manifest entry is only an update when
            // its digest is a real sha256 (64 hex) and its size
            // is present and positive. A non-hex digest could
            // never match the download (wasted full download,
            // then failure), and a missing size disables the
            // size/progress/storage checks downstream.
            if (!validSha256Digest(digest)) continue
            val apkSize = str("apkSize").toLongOrNull() ?: 0L
            if (apkSize <= 0L) continue
            out += ReleaseInfo(
                versionName = tag.removePrefix("v"),
                tag = tag,
                title = str("title").ifBlank { "Streamora $tag" },
                notes = str("notes"),
                apkUrl = url,
                apkSize = apkSize,
                apkDigest = digest.lowercase(),
                publishedAt = str("publishedAt"),
            )
        }
        return out
    }

    /** True only for "sha256:" + exactly 64 hex chars. Pure. */
    fun validSha256Digest(digest: String): Boolean {
        val hex = digest.trim().lowercase()
            .removePrefix("sha256:")
        return digest.trim().lowercase().startsWith("sha256:") &&
            hex.length == 64 &&
            hex.all { it in '0'..'9' || it in 'a'..'f' }
    }

    /**
     * Parsed Content-Range ("bytes start-end/total", total
     * may be "*"), null when absent/malformed. Pure + tested.
     */
    data class ContentRange(
        val start: Long,
        val end: Long,
        val total: Long?,
    )

    fun parseContentRange(header: String?): ContentRange? {
        val match = Regex(
            """bytes\s+(\d+)-(\d+)/(\d+|\*)""",
            RegexOption.IGNORE_CASE,
        ).matchEntire(header?.trim().orEmpty()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        if (end < start) return null
        val total = match.groupValues[3].toLongOrNull()
        if (total != null && (total <= 0L || end >= total)) {
            return null
        }
        return ContentRange(start, end, total)
    }

    /**
     * Phase 6: may a 206 body be appended at [existing] bytes?
     * Only when Content-Range proves the body starts exactly
     * there and (when both known) names this asset's total.
     * A missing/mismatched header means the bytes are not the
     * continuation of the partial — appending them splices a
     * corrupt APK that only fails after the full download.
     * Pure + tested.
     */
    fun rangeAppendValid(
        contentRangeHeader: String?,
        existing: Long,
        apkSize: Long,
    ): Boolean {
        val range = parseContentRange(contentRangeHeader)
            ?: return false
        if (range.start != existing) return false
        if (apkSize > 0L) {
            if (range.end >= apkSize) return false
            if (range.total != null && range.total != apkSize) {
                return false
            }
        }
        return true
    }

    /** Transport failure classification (pure + tested). */
    fun classifyTransport(e: Throwable): CheckError = when (e) {
        is java.net.UnknownHostException -> CheckError.DNS
        is javax.net.ssl.SSLException -> CheckError.TLS
        is java.net.SocketTimeoutException,
        is java.io.InterruptedIOException -> CheckError.TIMEOUT
        else -> CheckError.NETWORK
    }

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
        body: String? = null,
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
            // Secondary rate limit: 403/429 without remaining=0,
            // signalled in the body. Back off 15 min.
            body != null && (
                "secondary rate limit" in body.lowercase() ||
                    "abuse detection" in body.lowercase()
                ) -> minOf(nowMs + 15 * 60_000L, capMs)
            remaining?.trim() != "0" -> 0L
            resetMs == null || resetMs <= nowMs -> 0L
            else -> minOf(resetMs, capMs)
        }
    }

    /** Next-page URL from a GitHub Link header; pure + tested. */
    fun parseLinkNext(
        linkHeader: String?,
        allowedHost: String = "api.github.com",
    ): String? {
        if (linkHeader.isNullOrBlank()) return null
        for (part in linkHeader.split(',')) {
            val match = Regex("""<([^>]+)>\s*;\s*rel="next"""")
                .find(part.trim()) ?: continue
            val url = match.groupValues[1]
            // Pagination must stay on the GitHub API host.
            val host = runCatching {
                java.net.URI(url).host?.lowercase()
            }.getOrNull()
            if (host == allowedHost &&
                (url.startsWith("https://") ||
                    allowedHost != "api.github.com")
            ) {
                return url
            }
            return null
        }
        return null
    }

    /** Fetch releases; empty list on any failure (offline degrades silently). */
    suspend fun fetchReleases(): List<ReleaseInfo> =
        fetchReleasesOutcome().releases

    /**
     * Audit2 #43: paginate (Android releases can hide behind
     * Windows/iOS tags on page 1), revalidate with ETag (304 is
     * free against the rate budget), and stop paging once a page
     * reaches [installedVersion] — older notes are never needed.
     * At most 3 pages: a hard bound on quota burn per check.
     */
    suspend fun fetchReleasesOutcome(
        installedVersion: String = "",
        // Test seams: MockWebServer drives manifest/API paths.
        baseUrl: String = RELEASES_URL,
        manifestUrl: String = MANIFEST_URL,
        mirrorUrl: String = MANIFEST_MIRROR_URL,
        forceRefresh: Boolean = false,
    ): FetchOutcome = withContext(Dispatchers.IO) {
        // Static manifest primary (no API quota). Skipped only
        // when a test overrides the API base without a manifest.
        val useManifest = manifestUrl != MANIFEST_URL ||
            baseUrl == RELEASES_URL
        var primaryError = FetchOutcome(failed = true)
        if (useManifest) {
            primaryError = fetchManifest(manifestUrl, forceRefresh)
            if (!primaryError.failed) return@withContext primaryError
            // Cloudflare mirror second (skipped when a test
            // overrides the manifest without a mirror seam).
            if (mirrorUrl.isNotBlank() && mirrorUrl != manifestUrl &&
                (manifestUrl == MANIFEST_URL ||
                    mirrorUrl != MANIFEST_MIRROR_URL)
            ) {
                val mirror = fetchManifest(mirrorUrl, forceRefresh)
                if (!mirror.failed) return@withContext mirror
            }
        }
        // API fallback, never inside a known rate horizon.
        val now = System.currentTimeMillis()
        if (now < rateHorizonMs) {
            return@withContext primaryError.copy(
                rateLimitedUntilMs = rateHorizonMs,
                error = if (primaryError.error == CheckError.NONE) {
                    CheckError.RATE_LIMITED
                } else primaryError.error,
            )
        }
        val api = fetchApiReleases(installedVersion, baseUrl)
        if (!api.failed) return@withContext api
        // Both failed: surface the more specific error; a rate
        // limit from either source wins.
        val until = maxOf(
            api.rateLimitedUntilMs, primaryError.rateLimitedUntilMs,
        )
        if (until > now) persistRateHorizon(until)
        api.copy(
            rateLimitedUntilMs = until,
            error = when {
                until > now -> CheckError.RATE_LIMITED
                api.error != CheckError.NONE -> api.error
                else -> primaryError.error
            },
        )
    }

    private fun fetchManifest(
        url: String,
        forceRefresh: Boolean = false,
    ): FetchOutcome {
        return try {
            // Raw GitHub manifest is CDN-cached max-age=300 and
            // the Cloudflare mirror max-age=60. Without
            // no-cache, a check minutes after publish can be
            // answered from the stale CDN copy and wrongly say
            // "latest" (Mohammed v1.2.409, 2027-01-02 17:11,
            // v1.2.410 published 17:10 Cairo). no-cache forces
            // revalidation; manual checks also omit ETag so a
            // stale 304 can never mask a new release.
            val builder = Request.Builder().url(url)
                .header("User-Agent", userAgent())
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache")
            if (!forceRefresh && releasesEtag.isNotBlank()) {
                builder.header("If-None-Match", releasesEtag)
            }
            apiClient.newCall(builder.build()).execute().use { r ->
                when {
                    r.code == 304 && releasesCache.isNotEmpty() ->
                        FetchOutcome(releases = releasesCache)
                    !r.isSuccessful -> {
                        val body = BoundedBody.readString(
                            r.body, 64L * 1024,
                        ).orEmpty()
                        val until = rateLimitedUntilMs(
                            r.code, r.header("X-RateLimit-Remaining"),
                            r.header("X-RateLimit-Reset"),
                            r.header("Retry-After"),
                            System.currentTimeMillis(), body,
                        )
                        if (until > 0) persistRateHorizon(until)
                        FetchOutcome(
                            failed = true, httpCode = r.code,
                            rateLimitedUntilMs = until,
                            error = if (until > 0) {
                                CheckError.RATE_LIMITED
                            } else CheckError.HTTP,
                        )
                    }
                    else -> {
                        val body = BoundedBody.readString(
                            r.body, 1024L * 1024,
                        ).orEmpty()
                        val releases = parseManifest(body)
                        if (releases.isEmpty()) {
                            FetchOutcome(
                                failed = true, httpCode = r.code,
                                error = CheckError.PARSE,
                            )
                        } else {
                            releasesCache = releases
                            persistCache(
                                r.header("ETag").orEmpty(), body,
                            )
                            FetchOutcome(releases = releases)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w("updater") {
                "manifest check failed: ${e.javaClass.simpleName}"
            }
            FetchOutcome(failed = true, error = classifyTransport(e))
        }
    }

    private suspend fun fetchApiReleases(
        installedVersion: String,
        baseUrl: String,
    ): FetchOutcome {
        return try {
            val all = mutableListOf<ReleaseInfo>()
            var url: String? = baseUrl
            val allowedHost = runCatching {
                java.net.URI(baseUrl).host?.lowercase()
            }.getOrNull() ?: "api.github.com"
            var page = 0
            while (url != null && page < 2) {
                page++
                val builder = Request.Builder().url(url)
                    .header("User-Agent", userAgent())
                    .header("Accept", "application/vnd.github+json")
                if (page == 1 && releasesEtag.isNotBlank()) {
                    builder.header("If-None-Match", releasesEtag)
                }
                val (outcome, linkNext) = apiClient
                    .newCall(builder.build()).execute().use { r ->
                        when {
                            r.code == 304 &&
                                releasesCache.isNotEmpty() ->
                                FetchOutcome(
                                    releases = releasesCache,
                                ) to null
                            !r.isSuccessful -> {
                                val body = BoundedBody.readString(
                                    r.body, 64L * 1024,
                                ).orEmpty()
                                val until = rateLimitedUntilMs(
                                    r.code,
                                    r.header("X-RateLimit-Remaining"),
                                    r.header("X-RateLimit-Reset"),
                                    r.header("Retry-After"),
                                    System.currentTimeMillis(), body,
                                )
                                if (until > 0) persistRateHorizon(until)
                                FetchOutcome(
                                    failed = true, httpCode = r.code,
                                    rateLimitedUntilMs = until,
                                    error = if (until > 0) {
                                        CheckError.RATE_LIMITED
                                    } else CheckError.HTTP,
                                ) to null
                            }
                            else -> {
                                val body = BoundedBody.readString(
                                    r.body, 4L * 1024 * 1024,
                                ).orEmpty()
                                val releases = parseReleases(body)
                                if (releases.isEmpty() &&
                                    body.isNotBlank() &&
                                    !body.trimStart().startsWith("[")
                                ) {
                                    FetchOutcome(
                                        failed = true,
                                        httpCode = r.code,
                                        error = CheckError.PARSE,
                                    ) to null
                                } else {
                                    if (page == 1 &&
                                        releases.isNotEmpty()
                                    ) {
                                        persistCache(
                                            r.header("ETag").orEmpty(),
                                            body,
                                        )
                                    }
                                    FetchOutcome(
                                        releases = releases,
                                    ) to parseLinkNext(
                                        r.header("Link"), allowedHost,
                                    )
                                }
                            }
                        }
                    }
                if (outcome.failed) {
                    return if (all.isEmpty()) outcome
                    else FetchOutcome(releases = all)
                }
                all += outcome.releases
                val reached = installedVersion.isNotBlank() &&
                    outcome.releases.any {
                        compareVersions(
                            it.versionName, installedVersion,
                        ) <= 0
                    }
                url = if (reached) null else linkNext
            }
            val deduped = all.distinctBy { it.tag }
            if (deduped.isNotEmpty()) releasesCache = deduped
            FetchOutcome(releases = deduped)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w("updater") {
                "release check failed: ${e.javaClass.simpleName}"
            }
            FetchOutcome(failed = true, error = classifyTransport(e))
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
     * Audit2 #43: resume is bound to the asset digest. The
     * sidecar records digest+size+url of the partial on disk;
     * a re-published asset (same version, new bytes) must never
     * splice old segments with new ones. Pure + tested.
     */
    fun resumeMeta(release: ReleaseInfo): String =
        listOf(
            release.apkDigest.lowercase(),
            release.apkSize.toString(),
            release.apkUrl,
        ).joinToString("\n")

    fun resumeMetaMatches(meta: String?, release: ReleaseInfo): Boolean =
        meta != null && meta.trim() == resumeMeta(release)

    /**
     * Audit2 #43: 416 means the range start is beyond the file.
     * Only "already complete" when we hold exactly the asset
     * size; anything else is a corrupt/foreign partial that
     * must restart, never loop as success. Pure + tested.
     */
    fun rangeNotSatisfiableComplete(
        existing: Long,
        apkSize: Long,
    ): Boolean = apkSize > 0 && existing == apkSize

    /**
     * Audit2 #43: bytes of the contiguous completed prefix of
     * parallel segments. When parallel fails, the single-stream
     * fallback resumes from this prefix instead of re-downloading
     * the whole APK. Pure + tested.
     */
    fun contiguousPrefixBytes(
        ranges: List<LongRange>,
        segmentLengths: List<Long>,
    ): Long {
        var prefix = 0L
        for (i in ranges.indices) {
            val len = ranges[i].last - ranges[i].first + 1
            if ((segmentLengths.getOrNull(i) ?: 0L) != len) break
            prefix += len
        }
        return prefix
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
    data class DownloadProgress(
        val bytes: Long,
        val total: Long,
        val speedBytesPerSec: Long,
        val etaSeconds: Long,
    ) {
        val fraction: Float get() =
            if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f)
            else 0f
        val percent: Int get() = (fraction * 100).toInt()
    }

    /** Pure monotonic progress + EMA speed/ETA (tested). */
    class ProgressTracker(
        private val total: Long,
        private val nowMs: () -> Long = System::currentTimeMillis,
    ) {
        private var maxBytes = 0L
        private var lastBytes = 0L
        private var lastMs = nowMs()
        private var speed = 0.0
        @Synchronized fun update(bytes: Long): DownloadProgress {
            val now = nowMs()
            maxBytes = maxOf(maxBytes, bytes.coerceAtLeast(0L))
            val dt = now - lastMs
            if (dt >= 100 && maxBytes > lastBytes) {
                val instant = (maxBytes - lastBytes) * 1000.0 / dt
                speed = if (speed == 0.0) instant
                else speed * 0.7 + instant * 0.3
                lastBytes = maxBytes; lastMs = now
            }
            val eta = if (speed > 0 && total > maxBytes) {
                ((total - maxBytes) / speed).toLong()
            } else if (total in 1..maxBytes) 0L else -1L
            return DownloadProgress(
                maxBytes, total, speed.toLong(), eta,
            )
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (DownloadProgress) -> Unit,
    ): File? = downloadMutex.withLock {
        downloadApkLocked(context, release, onProgress)
    }

    private suspend fun downloadApkLocked(
        context: Context,
        release: ReleaseInfo,
        onProgress: (DownloadProgress) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val target = File(dir, "Streamora-${release.versionName}.apk")
            if (target.exists() && digestMatches(target, release)) {
                onProgress(DownloadProgress(release.apkSize, release.apkSize, 0L, 0L))
                return@withContext target
            }
            // Drop other versions' partials; keep this version's.
            dir.listFiles()?.forEach { f ->
                if (!f.name.startsWith(target.name)) f.delete()
            }
            val tmp = File(dir, target.name + ".part")
            // Audit2 #43: partials are bound to this exact asset
            // (digest+size+url). A re-published asset or a foreign
            // partial restarts clean instead of splicing bytes.
            val metaFile = File(dir, target.name + ".part.meta")
            val hasPartial = tmp.exists() ||
                segmentFiles(tmp).any { it.exists() }
            if (hasPartial && !resumeMetaMatches(
                    runCatching { metaFile.readText() }.getOrNull(),
                    release,
                )
            ) {
                tmp.delete(); deleteSegments(tmp)
            }
            runCatching { metaFile.writeText(resumeMeta(release)) }
            // Audit2 #43: refuse before burning the connection
            // when the cache volume cannot hold the APK.
            if (release.apkSize > 0 &&
                dir.usableSpace in 1 until release.apkSize
            ) {
                AppLog.w("updater") { "not enough storage for update" }
                return@withContext null
            }
            if (tmp.exists() && release.apkSize > 0 &&
                tmp.length() == release.apkSize
            ) {
                if (digestMatches(tmp, release)) {
                    if (target.exists()) target.delete()
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true); tmp.delete()
                    }
                    deleteSegments(tmp)
                    onProgress(DownloadProgress(release.apkSize, release.apkSize, 0L, 0L))
                    return@withContext target
                }
                // Complete but corrupt: never resume bad bytes.
                tmp.delete(); deleteSegments(tmp); metaFile.delete()
            }
            val received = java.util.concurrent.atomic.AtomicLong(0)
            val tracker = ProgressTracker(release.apkSize)
            val lastReportMs = java.util.concurrent.atomic.AtomicLong(0)
            fun report(force: Boolean = false) {
                val now = System.currentTimeMillis()
                val last = lastReportMs.get()
                if (!force && now - last < 100 &&
                    received.get() < release.apkSize
                ) return
                if (lastReportMs.compareAndSet(last, now) || force) {
                    onProgress(tracker.update(received.get()))
                }
            }
            val parallelOk = release.apkSize > 1024L * 1024 &&
                downloadParallel(release, tmp, received) { report() }
            if (!parallelOk) {
                // Audit2 #43: assemble the contiguous completed
                // segment prefix into .part so the fallback
                // resumes from it instead of re-downloading the
                // whole APK (~190% wire before).
                assembleContiguousPrefix(release, tmp)
                // Single-stream resumes from the .part length;
                // received re-seeds inside from disk.
                if (!downloadSingle(release, tmp, received) { report() }) {
                    // Keep .part: next tap resumes, not restarts.
                    return@withContext null
                }
            }
            if (!digestMatches(tmp, release)) {
                AppLog.w("updater") { "downloaded APK digest mismatch" }
                tmp.delete(); deleteSegments(tmp); metaFile.delete()
                return@withContext null
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            deleteSegments(tmp); metaFile.delete()
            onProgress(DownloadProgress(release.apkSize, release.apkSize, 0L, 0L))
            target
        } catch (e: CancellationException) {
            // "Later" / process death: partials stay for resume.
            throw e
        } catch (e: Exception) {
            AppLog.w("updater") {
                "update download failed: ${e.javaClass.simpleName}"
            }
            null
        }
    }

    /** Copy completed leading segments into [tmp] as a prefix. */
    private fun assembleContiguousPrefix(
        release: ReleaseInfo,
        tmp: File,
    ) {
        if (release.apkSize <= 0) return
        val ranges = segmentRanges(release.apkSize, PARALLEL_SEGMENTS)
        val parts = segmentFiles(tmp)
        val prefix = contiguousPrefixBytes(
            ranges, parts.map { it.length() },
        )
        if (prefix <= 0L || tmp.length() >= prefix) return
        runCatching {
            tmp.outputStream().buffered(256 * 1024).use { output ->
                var copied = 0L
                for (part in parts) {
                    if (copied >= prefix) break
                    part.inputStream().buffered(256 * 1024)
                        .use { input -> input.copyTo(output, 256 * 1024) }
                    copied += part.length()
                }
            }
        }.onFailure {
            AppLog.w("updater") { "prefix assembly failed" }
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
                                    // start exactly where we asked;
                                    // a missing Content-Range on a
                                    // 206 proves nothing (Phase 6).
                                    if (!rangeAppendValid(
                                            response.header(
                                                "Content-Range",
                                            ),
                                            remaining.first,
                                            release.apkSize,
                                        )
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
                            if (++attempt >= 5) throw e
                            delay(250L * (1L shl attempt))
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

    /** Test seam: drive the single-stream path on real bytes
     *  (MockWebServer) without an Android Context. */
    suspend fun downloadSingleForTest(
        release: ReleaseInfo,
        tmp: File,
    ): Boolean = downloadSingle(
        release, tmp,
        java.util.concurrent.atomic.AtomicLong(0),
    ) {}

    /** Single-stream fallback, resumable + retrying. */
    private suspend fun downloadSingle(
        release: ReleaseInfo,
        tmp: File,
        received: java.util.concurrent.atomic.AtomicLong,
        report: () -> Unit,
    ): Boolean {
        repeat(5) { attempt ->
            if (downloadSingleOnce(release, tmp, received, report)) {
                return true
            }
            if (attempt < 4) delay(250L * (1L shl attempt))
        }
        return false
    }

    private suspend fun downloadSingleOnce(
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
                    response.code == HTTP_RANGE_NOT_SATISFIABLE &&
                        existing > 0 -> {
                        // Audit2 #43: 416 is only "complete" at
                        // exactly the asset size (digest check by
                        // caller decides). Otherwise the partial
                        // is corrupt/foreign: drop it and restart
                        // once from zero instead of looping.
                        if (rangeNotSatisfiableComplete(
                                existing, release.apkSize,
                            )
                        ) {
                            received.set(existing); report(); true
                        } else {
                            tmp.delete()
                            downloadSingleOnce(
                                release, tmp, received, report,
                            )
                        }
                    }
                    !response.isSuccessful -> false
                    response.code == 206 && !rangeAppendValid(
                        response.header("Content-Range"),
                        existing,
                        release.apkSize,
                    ) -> {
                        // Phase 6: a 206 whose Content-Range is
                        // missing or starts elsewhere is not the
                        // continuation of this partial. Never
                        // append it. Drop the partial and restart
                        // from zero (existing becomes 0, so this
                        // cannot loop); a 206 to a no-range
                        // request that still does not start at 0
                        // just fails this attempt.
                        if (existing > 0L) {
                            tmp.delete()
                            downloadSingleOnce(
                                release, tmp, received, report,
                            )
                        } else {
                            false
                        }
                    }
                    else -> {
                        // 206 = append (Content-Range validated
                        // above); 200 = server ignored the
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
     * Classic system-installer flow (v1.2.239, Mohammed's
     * verdict): download in-app, Android installer pops up,
     * tap Install, Android "Installing..." screen, Open/Done
     * — exactly his v1.2.229 screenshot.
     *
     * Why sessions were silent on his GT 6 / ColorOS even in
     * v1.2.237/238: v1.2.234 added the
     * UPDATE_PACKAGES_WITHOUT_USER_ACTION permission and made
     * Streamora its own installer-of-record; the session then
     * completed with no pending-user-action ever delivered,
     * despite USER_ACTION_REQUIRED. That permission is now
     * REMOVED from the manifest and sessions are gone.
     *
     * Why this does not reintroduce the v1.2.229 hang: that
     * flow handed the installer a content:// URI served by
     * Streamora's OWN FileProvider, so it copied the APK by
     * reading through this process (ColorOS freezes it ->
     * endless "Installing..."). Here the verified APK is
     * first copied into MediaStore Downloads, served by the
     * system MediaProvider, and ACTION_VIEW opens that URI.
     * The installer never reads through Streamora.
     */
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

    private const val BUFFER_BYTES = 256 * 1024
    private const val APK_MIME =
        "application/vnd.android.package-archive"

    /** Copy [file] to Downloads/Streamora via MediaStore
     *  (API 29+); returns the system-served content URI. */
    @SuppressLint("NewApi") // caller gates API 29+
    private fun publishToDownloads(
        context: Context,
        file: File,
        displayName: String,
        onProgress: (Int) -> Unit,
    ): Uri {
        val resolver = context.contentResolver
        val collection =
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        // Remove only OUR previous copy: exact name, exact
        // Download/Streamora path, owned by this package
        // (Audit1 #9 — never a LIKE sweep over other files).
        resolver.delete(
            collection,
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND " +
                "${MediaStore.Downloads.OWNER_PACKAGE_NAME}=? AND " +
                "(${MediaStore.Downloads.RELATIVE_PATH}=? OR " +
                "${MediaStore.Downloads.RELATIVE_PATH}=?)",
            arrayOf(
                displayName, context.packageName,
                Environment.DIRECTORY_DOWNLOADS + "/Streamora",
                Environment.DIRECTORY_DOWNLOADS + "/Streamora/",
            ),
        )
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, APK_MIME)
            put(
                MediaStore.Downloads.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/Streamora",
            )
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: error("could not create Downloads entry")
        try {
            val out = resolver.openOutputStream(uri, "w")
                ?: error("could not write Downloads entry")
            out.use { copyWithProgress(file, it, onProgress) }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            // Audit2 #43: an unchecked update can leave the APK
            // pending (invisible to the installer) forever.
            check(resolver.update(uri, values, null, null) > 0) {
                "could not publish Downloads entry"
            }
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return uri
    }

    private fun copyWithProgress(
        file: File,
        out: java.io.OutputStream,
        onProgress: (Int) -> Unit,
    ) {
        file.inputStream().buffered(BUFFER_BYTES).use { input ->
            val buf = ByteArray(BUFFER_BYTES)
            var copied = 0L
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                out.write(buf, 0, read)
                copied += read
                onProgress(
                    InstallStatusPolicy.stagingPercent(
                        copied, file.length(),
                    ),
                )
            }
        }
    }

    suspend fun installApk(
        context: Context,
        file: File,
        targetVersion: String = "",
        onProgress: (Int) -> Unit = {},
    ): InstallResult =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                return@withContext InstallResult.NeedsPermission
            }
            runCatching<InstallResult> {
                verifyArchive(context, file)
                // Audit2 #43: check the volume the APK is staged
                // on (Downloads/external), not the cache volume.
                val stageDir = context.getExternalFilesDir(
                    Environment.DIRECTORY_DOWNLOADS,
                ) ?: context.cacheDir
                check(
                    stageDir.usableSpace > file.length() * 2,
                ) { "not enough storage to install" }
                val name = if (targetVersion.isBlank()) {
                    "Streamora.apk"
                } else {
                    "Streamora-$targetVersion.apk"
                }
                var installerPath = ""
                val uri = if (
                    Build.VERSION.SDK_INT >=
                    Build.VERSION_CODES.Q
                ) {
                    publishToDownloads(
                        context, file, name, onProgress,
                    )
                } else {
                    // Pre-29 fallback: app external files +
                    // FileProvider (classic pre-230 path).
                    val dir = File(
                        context.getExternalFilesDir(
                            Environment.DIRECTORY_DOWNLOADS,
                        ),
                        "updates",
                    ).apply { mkdirs() }
                    val dest = File(dir, name)
                    installerPath = dest.absolutePath
                    file.copyTo(dest, overwrite = true)
                    onProgress(InstallStatusPolicy.STAGING_BAND)
                    androidx.core.content.FileProvider
                        .getUriForFile(
                            context,
                            context.packageName + ".fileprovider",
                            dest,
                        )
                }
                InstallStatusStore.recordCommitted(
                    context, -1, targetVersion,
                    apkUri = uri.toString(),
                    apkPath = installerPath,
                )
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, APK_MIME)
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_ACTIVITY_NEW_TASK,
                    )
                    clipData = ClipData.newRawUri("", uri)
                }
                withContext(Dispatchers.Main) {
                    context.startActivity(intent)
                }
                onProgress(InstallStatusPolicy.STAGING_BAND)
                InstallResult.Launched(-1)
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                // Audit2 #43: a name/version/cert mismatch must
                // not loop forever on the cached file — delete
                // it so the next tap re-downloads fresh.
                val msg = e.message.orEmpty()
                if ("does not match this app" in msg ||
                    "could not be read" in msg
                ) {
                    runCatching { file.delete() }
                }
                val reason = e.message?.takeIf {
                    it.isNotBlank()
                } ?: e.javaClass.simpleName
                AppLog.w("updater-install") {
                    "classic install failed: $reason"
                }
                InstallResult.Failed(reason)
            }
        }

    /**
     * Delete the downloaded installer APK after a proven
     * successful internal update (Mohammed 2026-12-27):
     * installed version == recorded target, exact
     * Downloads/Streamora/Streamora-<installed>.apk row
     * owned by this package (MediaStore own-media delete,
     * no permission prompt), plus the cache copy. The
     * exact-name scan also cleans installers left by
     * versions before URI recording existed. Cancel /
     * failure keeps everything for a no-redownload retry.
     * Any delete failure is swallowed and retried on the
     * next launch/foreground; the app is never touched.
     */
    fun cleanupInstalledUpdate(
        context: Context,
        installedVersion: String,
    ) {
        if (installedVersion.isBlank()) return
        val record = InstallStatusStore.read(context)
        val target = record?.targetVersion.orEmpty()
        // Recorded target not reached: install pending,
        // cancelled or failed — keep APK for retry.
        if (target.isNotBlank() &&
            target != installedVersion
        ) return
        runCatching {
            if (Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.Q
            ) {
                cleanupDownloadsApk(
                    context, installedVersion, target,
                )
            }
        }.onFailure {
            AppLog.w("updater") { "installer cleanup failed" }
        }
        runCatching {
            val path = record?.apkPath.orEmpty()
            if (path.isNotBlank()) {
                val file = File(path)
                val expected =
                    "Streamora-$installedVersion.apk"
                if (file.name == expected &&
                    file.parentFile?.name == "updates"
                ) file.delete()
            }
        }
        runCatching {
            val cache = File(
                File(context.cacheDir, "updates"),
                "Streamora-$installedVersion.apk",
            )
            cache.delete()
            File(
                cache.parentFile,
                cache.name + ".part",
            ).delete()
            deleteSegments(
                File(
                    cache.parentFile,
                    cache.name + ".part",
                ),
            )
        }
    }

    @SuppressLint("NewApi") // caller gates API 29+
    private fun cleanupDownloadsApk(
        context: Context,
        installedVersion: String,
        targetVersion: String,
    ) {
        val resolver = context.contentResolver
        val collection =
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DISPLAY_NAME,
            MediaStore.Downloads.RELATIVE_PATH,
            MediaStore.Downloads.OWNER_PACKAGE_NAME,
        )
        resolver.query(
            collection, projection,
            "${MediaStore.Downloads.DISPLAY_NAME}=?",
            arrayOf("Streamora-$installedVersion.apk"),
            null,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(
                MediaStore.Downloads._ID,
            )
            val nameCol = cursor.getColumnIndexOrThrow(
                MediaStore.Downloads.DISPLAY_NAME,
            )
            val pathCol = cursor.getColumnIndexOrThrow(
                MediaStore.Downloads.RELATIVE_PATH,
            )
            val ownerCol = cursor.getColumnIndexOrThrow(
                MediaStore.Downloads.OWNER_PACKAGE_NAME,
            )
            while (cursor.moveToNext()) {
                val eligible =
                    InstallStatusPolicy.cleanupEligible(
                        targetVersion, installedVersion,
                        cursor.getString(nameCol),
                        cursor.getString(pathCol),
                        cursor.getString(ownerCol),
                        context.packageName,
                    )
                if (eligible) {
                    val uri = android.content.ContentUris
                        .withAppendedId(
                            collection, cursor.getLong(idCol),
                        )
                    runCatching {
                        resolver.delete(uri, null, null)
                    }
                }
            }
        }
    }

    /**
     * Read-only diagnostics state: is a Streamora installer
     * APK still present (Downloads/Streamora owned by this
     * package, or the verified-download cache)? Never deletes
     * or changes updater state.
     */
    fun installerPresent(context: Context): Boolean {
        val cache = File(context.cacheDir, "updates")
        if (cache.listFiles()?.any {
                it.isFile && it.name.startsWith("Streamora-") &&
                    it.name.endsWith(".apk")
            } == true
        ) return true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false
        }
        return runCatching {
            val collection =
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.RELATIVE_PATH,
                MediaStore.Downloads.OWNER_PACKAGE_NAME,
            )
            context.contentResolver.query(
                collection, projection,
                "${MediaStore.Downloads.OWNER_PACKAGE_NAME}=?",
                arrayOf(context.packageName), null,
            )?.use { cursor ->
                val nameCol = cursor.getColumnIndexOrThrow(
                    MediaStore.Downloads.DISPLAY_NAME,
                )
                val pathCol = cursor.getColumnIndexOrThrow(
                    MediaStore.Downloads.RELATIVE_PATH,
                )
                var found = false
                while (!found && cursor.moveToNext()) {
                    val name = cursor.getString(nameCol).orEmpty()
                    val path = cursor.getString(pathCol).orEmpty()
                    found = name.startsWith("Streamora-") &&
                        name.endsWith(".apk") &&
                        path.trimEnd('/') ==
                        Environment.DIRECTORY_DOWNLOADS +
                        "/Streamora"
                }
                found
            } ?: false
        }.getOrDefault(false)
    }

    /** Legacy sealed-session recovery (pre-239 sessions). */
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
        }.onFailure {
            AppLog.w("updater") { "install permission screen failed" }
        }
    }
}

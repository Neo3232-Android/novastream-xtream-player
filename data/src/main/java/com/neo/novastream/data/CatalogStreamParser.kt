package com.neo.novastream.data

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.InputStreamReader

/** Thrown only when a response is genuinely not JSON data. [firstCharClass]
 * describes what the body started with (never any credential/URL content). */
class InvalidCatalogDataException(val firstCharClass: String) :
    Exception("invalid catalog data (starts with $firstCharClass)")

/**
 * Truly streaming, bulletproof-tolerant parser for huge Xtream catalogs.
 *
 * Walks JSON token by token from the network stream, captures only scalar
 * fields the catalog list needs, and skips everything else without
 * allocating it. Xtream panels are messy, so NOTHING in an item may throw:
 * unknown fields, wrong-typed known fields (rating as object, category_id
 * as array, cast as string/array/object, backdrop arrays, nested TMDB
 * blobs, booleans as 0/1/"true"), wrapper objects, keyed objects,
 * single-quoted strings, trailing commas, BOM, leading PHP warnings and
 * trailing junk are all coerced or skipped. Only a body that is not JSON
 * at all (HTML error page, empty) throws [InvalidCatalogDataException].
 */
object CatalogStreamParser {

    /** Audit2 #12: partial parse outcome. [truncated] means the
     *  body ended early or the item cap dropped rows — the caller
     *  must not mark such a catalog fresh. */
    data class ParseResult<T>(val items: List<T>, val truncated: Boolean)

    private const val MAX_NAME = 300
    private const val MAX_URL = 1_000
    private const val MAX_CAST = 640
    private const val MAX_CAST_NAMES = 10
    private const val MAX_LEADING_JUNK = 16_384
    private const val MAX_STRING = 8_192
    private const val MAX_DEPTH = 64
    private const val MAX_ITEMS = 250_000
    private const val MAX_CATEGORIES = 20_000

    fun parseCategories(input: InputStream, type: ContentType): List<Category> =
        parseCategoriesResult(input, type).items

    fun parseCategoriesResult(
        input: InputStream,
        type: ContentType,
        onItems: (Int) -> Unit = {},
    ): ParseResult<Category> {
        val out = ArrayList<Category>()
        val seen = HashSet<String>()
        var dropped = false
        try {
            readObjects(input) { fields, _ ->
                val id = fields["category_id"].orEmpty().ifBlank { fields["id"].orEmpty() }
                val name = fields["category_name"].orEmpty().ifBlank { fields["name"].orEmpty() }
                if (id.isNotBlank() && name.isNotBlank() &&
                    seen.add(id.take(128))
                ) {
                    if (out.size < MAX_CATEGORIES) {
                        out.add(Category(id.take(128), name.take(MAX_NAME), type))
                        if (out.size % 64 == 0) onItems(out.size)
                    } else {
                        dropped = true
                    }
                }
            }
        } catch (e: InvalidCatalogDataException) {
            if (out.isEmpty() || !e.firstCharClass.contains("truncated")) {
                throw e
            }
            return ParseResult(out, truncated = true)
        }
        return ParseResult(out, truncated = dropped)
    }

    fun parseStreams(input: InputStream, type: ContentType): List<StreamItem> =
        parseStreamsResult(input, type).items

    fun parseStreamsResult(
        input: InputStream,
        type: ContentType,
        onItems: (Int) -> Unit = {},
    ): ParseResult<StreamItem> {
        val out = ArrayList<StreamItem>(8192)
        val seen = HashSet<String>(8192)
        var dropped = false
        val internPool = HashMap<String, String>(4096)
        fun intern(s: String): String =
            if (s.isEmpty()) s else internPool.getOrPut(s) { s }

        try {
        readObjects(input) { f, castNames ->
            val id = when (type) {
                ContentType.SERIES ->
                    f["series_id"].orEmpty().ifBlank { f["stream_id"].orEmpty() }
                        .ifBlank { f["id"].orEmpty() }
                else -> f["stream_id"].orEmpty().ifBlank { f["id"].orEmpty() }
            }
            val name = f["name"].orEmpty().ifBlank { f["title"].orEmpty() }
            if (id.isBlank() || name.isBlank() ||
                !seen.add(id.take(128))
            ) return@readObjects
            if (out.size >= MAX_ITEMS) {
                dropped = true
                return@readObjects
            }
            // Cast/director NAMES stay in list items (capped 8, interned)
            // so the people index can answer actor taps instantly.
            val cast = CatalogQuery.parseCastNames(
                f["cast"].orEmpty().ifBlank { castNames.joinToString(", ") }
            ).take(12).joinToString(", ") { intern(it) }
            out.add(
                StreamItem(
                    id = id.take(128),
                    name = name.take(MAX_NAME),
                    icon = CatalogQuery.normalizeArtUrl(
                        f["stream_icon"].orEmpty()
                            .ifBlank { f["cover"].orEmpty() }
                            .ifBlank { f["movie_image"].orEmpty() }
                            .ifBlank { f["poster"].orEmpty() },
                    ).take(MAX_URL),
                    categoryId = intern(
                        f["category_id"].orEmpty().ifBlank { f["category_ids"].orEmpty() }
                    ),
                    categoryIds = f["category_ids_all"].orEmpty()
                        .split(',').map { intern(it.trim()) }
                        .filter { it.isNotBlank() }.distinct(),
                    directUrl = f["direct_source"].orEmpty()
                        .takeIf {
                            it.startsWith("http://", true) ||
                                it.startsWith("https://", true)
                        }.orEmpty().take(2_048),
                    type = type,
                    ext = intern(f["container_extension"].orEmpty().take(16)),
                    rating = CatalogQuery.normalizeRating(
                        parseDoubleLoose(f["rating"])
                            ?: parseDoubleLoose(f["rating_5based"])?.times(2)
                            ?: 0.0
                    ),
                    added = parseLongLoose(f["added"])
                        ?: parseLongLoose(f["added_at"])
                        ?: parseLongLoose(f["last_modified"]) ?: 0L,
                    plot = "",
                    cast = cast.take(MAX_CAST),
                    castMembers = emptyList(),
                    director = CatalogQuery.parseCastNames(f["director"].orEmpty())
                        .take(4).joinToString(", ") { intern(it) },
                    backdrop = normalizeBackdrop(f["backdrop_path"].orEmpty()),
                    genre = intern(f["genre"].orEmpty().take(200)),
                    releaseDate = intern(
                        f["releaseDate"].orEmpty().ifBlank { f["release_date"].orEmpty() }.take(32)
                    ),
                    trailer = f["youtube_trailer"].orEmpty().take(MAX_URL),
                    tvArchive = isTruthy(f["tv_archive"]),
                    archiveDurationDays = parseLongLoose(f["tv_archive_duration"])
                        ?.toInt() ?: 0,
                    epgChannelId = f["epg_channel_id"].orEmpty().take(256),
                    isAdult = isTruthy(f["is_adult"]),
                    canonicalId = CanonicalId.fromFields(f, type),
                )
            )
            // Live progress (v1.2.385): item count vs the
            // previous catalog's exact count drives the
            // section percent while JSON streams in, so a
            // chunked response with no Content-Length still
            // climbs gradually instead of pinning at 99%.
            if (out.size % 256 == 0) onItems(out.size)
        }
        } catch (e: InvalidCatalogDataException) {
            if (out.isEmpty() || !e.firstCharClass.contains("truncated")) {
                throw e
            }
            return ParseResult(out, truncated = true)
        }
        return ParseResult(out, truncated = dropped)
    }

    /** TMDB backdrop paths ("/abc.jpg") become w1280 URLs; full URLs pass. */
    private fun normalizeBackdrop(raw: String): String {
        val url = raw.trim()
        return when {
            url.isBlank() || url.equals("null", ignoreCase = true) -> ""
            url.startsWith("http://", true) || url.startsWith("https://", true) -> url.take(MAX_URL)
            url.startsWith("//") -> "https:$url".take(MAX_URL)
            url.startsWith("/") -> "https://image.tmdb.org/t/p/w1280$url".take(MAX_URL)
            else -> ""
        }
    }

    private fun isTruthy(raw: String?): Boolean {
        val s = raw?.trim()?.lowercase().orEmpty()
        return s == "1" || s == "1.0" || s == "true" || s == "yes" ||
            s == "on" || s == "y" || s == "t"
    }

    private fun parseDoubleLoose(raw: String?): Double? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        s.toDoubleOrNull()?.let { return it }
        // Audit2 #15: "7.5/10" is 7.5, "75%" is 7.5/10, "7,5" is 7.5.
        val v = JsonUtil.ratingDouble(s)
        return if (v != 0.0) v else null
    }

    private fun parseLongLoose(raw: String?): Long? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        s.toLongOrNull()?.let { return it }
        s.toDoubleOrNull()?.let { return it.toLong() }
        // Audit2 #15: date strings become epoch seconds, never
        // glued digits ("2024-01-15" != 20240115).
        for (f in listOf(
            "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd", "dd-MM-yyyy",
        )) {
            try {
                val sdf = java.text.SimpleDateFormat(
                    f, java.util.Locale.US,
                )
                sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
                sdf.isLenient = false
                return (sdf.parse(s)?.time ?: 0L) / 1000
            } catch (_: Exception) {
                // try next format
            }
        }
        return null
    }

    // ------------------------------------------------------------------
    // Token walker
    // ------------------------------------------------------------------

    private fun readObjects(
        input: InputStream,
        onObject: (fields: Map<String, String>, castNames: List<String>) -> Unit,
    ) {
        val reader = CharReader(input)
        val first = reader.skipToJsonStart(MAX_LEADING_JUNK)
        when (first) {
            '['.code -> reader.readItemArray(onObject)
            '{'.code -> {
                val fields = reader.readObjectBody(topLevel = true, onObject = onObject)
                if (fields.looksLikeItem()) onObject(fields.first, fields.second)
            }
            -1 -> throw InvalidCatalogDataException("empty body")
            '<'.code -> throw InvalidCatalogDataException("HTML ('<')")
            else -> throw InvalidCatalogDataException(describeChar(first))
        }
        // Trailing junk after the JSON value is ignored.
    }

    private fun describeChar(c: Int): String = when {
        c == -1 -> "empty body"
        c < 0x20 || c == 0x7F -> "binary/control byte 0x${c.toString(16)}"
        c.toChar().isLetter() -> "text ('${c.toChar()}…')"
        else -> "'${c.toChar()}'"
    }

    private val WANTED_FIELDS = setOf(
        "category_id", "category_name", "id", "stream_id", "series_id", "name",
        "title", "stream_icon", "cover", "movie_image", "poster",
        "container_extension", "rating", "rating_5based", "added", "added_at", "last_modified",
        "genre", "releaseDate", "release_date", "youtube_trailer",
        "tv_archive", "tv_archive_duration", "epg_channel_id", "is_adult",
        "backdrop_path", "direct_source", "tmdb_id", "imdb_id", "imdb", "tmdb",
        "tmdbid", "imdbid", "themoviedb_id", "imdb_code", "tmdb_code",
    )

    private val WRAPPER_KEYS = setOf(
        "data", "results", "result", "streams", "categories", "items",
        "list", "channels", "movies", "series", "live", "vod", "content",
    )

    /**
     * Bulk-buffered char source with one-char peek (v1.2.83).
     * The old version called BufferedReader.read() per character —
     * a synchronized call for every char of a multi-MB payload.
     * Series payloads are the largest (plot/cast/backdrop arrays
     * per item, most of it skipped), so Series paid that cost on
     * far more characters than Live/Movies. Refilling a 64K char
     * buffer in bulk removes the per-char lock/bounds overhead.
     */
    private class CharReader(input: InputStream) {
        private val reader = InputStreamReader(input, Charsets.UTF_8)
        private val buffer = CharArray(256 * 1024)
        private var pos = 0
        private var limit = 0
        private var peeked = EMPTY

        private fun readChar(): Int {
            if (pos >= limit) {
                limit = reader.read(buffer)
                pos = 0
                if (limit < 0) return -1
            }
            return buffer[pos++].code
        }

        fun peek(): Int {
            if (peeked == EMPTY) peeked = readChar()
            return peeked
        }

        fun next(): Int {
            val c = peek()
            peeked = EMPTY
            return c
        }

        fun skipWhitespace() {
            while (true) {
                val c = peek()
                if (c == ' '.code || c == '\n'.code || c == '\r'.code ||
                    c == '\t'.code || c == 0xFEFF
                ) next() else return
            }
        }

        /**
         * Skip BOM/whitespace and any leading junk (PHP warnings/notices
         * some panels print before the JSON) up to the first '[' or '{'.
         * Returns that char (still peeked), or the offending first char /
         * -1 when no JSON value is present.
         */
        fun skipToJsonStart(maxJunk: Int): Int {
            skipWhitespace()
            val first = peek()
            if (first == '['.code || first == '{'.code || first == -1 ||
                first == '<'.code
            ) return first
            // Leading junk: scan for a JSON opener, but give up if this
            // looks like an HTML page.
            var scanned = 0
            while (scanned < maxJunk) {
                val c = peek()
                if (c == -1) return first
                if (c == '['.code || c == '{'.code) return c
                if (c == '<'.code && scanned < 64) return c
                next()
                scanned++
            }
            return first
        }

        /** Array of items; separators are tolerated loosely. */
        fun readItemArray(
            onObject: (Map<String, String>, List<String>) -> Unit,
            depth: Int = 0,
        ) {
            if (depth > MAX_DEPTH) { skipValue(depth); return }
            next() // '['
            while (true) {
                skipWhitespace()
                when (peek()) {
                    ']'.code -> { next(); return }
                    -1 -> throw InvalidCatalogDataException("truncated body")
                    ','.code, ';'.code -> next()
                    '{'.code -> {
                        val item = readObjectBody(false, onObject, depth + 1)
                        onObject(item.first, item.second)
                    }
                    '['.code -> readItemArray(onObject, depth + 1) // nested array wrapper
                    else -> skipValue()
                }
            }
        }

        /**
         * Object body (peek is '{'). Returns scalar fields + cast names.
         * At [topLevel], nested objects/arrays that look like items (keyed
         * responses, wrapper keys) are emitted via [onObject]; inside an
         * item, unknown nested values are skipped generically.
         */
        fun readObjectBody(
            topLevel: Boolean,
            onObject: (Map<String, String>, List<String>) -> Unit,
            depth: Int = 0,
        ): Pair<Map<String, String>, List<String>> {
            if (depth > MAX_DEPTH) {
                skipValue(depth)
                return emptyMap<String, String>() to emptyList()
            }
            val fields = HashMap<String, String>(24)
            var castNames: List<String> = emptyList()
            next() // '{'
            while (true) {
                skipWhitespace()
                when (peek()) {
                    '}'.code -> { next(); return fields to castNames }
                    -1 -> throw InvalidCatalogDataException("truncated body")
                    ','.code, ';'.code -> { next(); continue }
                }
                val key = readKey()
                skipWhitespace()
                if (peek() == ':'.code || peek() == '='.code) next() else {
                    // Malformed entry: resync to next comma/brace.
                    resync()
                    continue
                }
                skipWhitespace()
                val lowerKey = key.lowercase()
                when {
                    lowerKey in WRAPPER_KEYS && topLevel -> {
                        when (peek()) {
                            '['.code -> readItemArray(onObject, depth + 1)
                            '{'.code -> {
                                val nested = readObjectBody(true, onObject, depth + 1)
                                if (nested.looksLikeItem()) {
                                    onObject(nested.first, nested.second)
                                }
                            }
                            else -> skipValue()
                        }
                    }
                    lowerKey in CAST_KEYS -> {
                        val names = readCastNames()
                        if (names.isNotEmpty() && castNames.isEmpty()) castNames = names
                        if (names.isNotEmpty() && fields["cast"].isNullOrBlank()) {
                            fields["cast"] = names.joinToString(", ")
                        }
                    }
                    lowerKey in DIRECTOR_KEYS -> {
                        val names = readCastNames()
                        if (names.isNotEmpty() && fields["director"].isNullOrBlank()) {
                            fields["director"] = names.joinToString(", ")
                        }
                    }
                    lowerKey == "category_ids" -> {
                        val all = readScalarList()
                        if (all.isNotEmpty()) {
                            fields["category_ids"] = all.first()
                            fields["category_ids_all"] =
                                all.joinToString(",")
                        }
                    }
                    lowerKey in WANTED_FIELDS -> {
                        val value = readScalarCoerced()
                        if (value != null && fields[lowerKey].isNullOrBlank()) {
                            fields[lowerKey] = value
                        }
                    }
                    topLevel && peek() == '{'.code -> {
                        // Keyed-by-id response (or metadata): emit only if
                        // it actually looks like a catalog item.
                        val nested = readObjectBody(false, onObject, depth + 1)
                        if (nested.looksLikeItem()) onObject(nested.first, nested.second)
                    }
                    topLevel && peek() == '['.code -> readItemArray(onObject, depth + 1)
                    else -> skipValue()
                }
            }
        }

        /** Object key: double-quoted, single-quoted, or bare. */
        private fun readKey(): String {
            skipWhitespace()
            return when (peek()) {
                '"'.code, '\''.code -> readString().trim()
                else -> {
                    val sb = StringBuilder()
                    while (true) {
                        val c = peek()
                        if (c == -1 || c == ':'.code || c == '='.code ||
                            c == ','.code || c == '}'.code || c == ' '.code ||
                            c == '\t'.code || c == '\n'.code || c == '\r'.code
                        ) break
                        val ch = next().toChar()
                        if (sb.length < 256) sb.append(ch)
                    }
                    sb.toString().trim()
                }
            }
        }

        /** Skip to the next top-level comma/brace after a malformed entry. */
        private fun resync() {
            var depth = 0
            while (true) {
                when (val c = peek()) {
                    -1 -> return
                    '"'.code, '\''.code -> skipString()
                    '{'.code, '['.code -> { depth++; next() }
                    '}'.code, ']'.code -> {
                        if (depth == 0) return
                        depth--; next()
                    }
                    ','.code -> {
                        if (depth == 0) return
                        next()
                    }
                    else -> next()
                }
            }
        }

        /** Read a quoted string (double or single quotes). Handles escapes. */
        fun readString(): String {
            val quote = next() // opening quote
            val sb = StringBuilder()
            // Cap accumulation: a hostile/huge field must not OOM
            // before the take(MAX_*) caps downstream (audit v1.2.83).
            // Remainder of the string is still consumed/skipped.
            fun appendCapped(ch: Char) {
                if (sb.length < MAX_STRING) sb.append(ch)
            }
            while (true) {
                when (val c = next()) {
                    -1 -> return sb.toString()
                    quote -> return sb.toString()
                    '\\'.code -> when (val e = next()) {
                        -1 -> return sb.toString()
                        'n'.code -> appendCapped('\n')
                        't'.code -> appendCapped('\t')
                        'r'.code -> appendCapped('\r')
                        'b'.code -> appendCapped('\b')
                        'f'.code -> appendCapped('\u000C')
                        'u'.code -> {
                            val hex = CharArray(4) { next().toChar() }
                            String(hex).toIntOrNull(16)?.let { appendCapped(it.toChar()) }
                        }
                        else -> appendCapped(e.toChar())
                    }
                    else -> appendCapped(c.toChar())
                }
            }
        }

        private fun skipString() {
            val quote = next()
            while (true) {
                when (next()) {
                    -1, quote -> return
                    '\\'.code -> next()
                }
            }
        }

        /**
         * Scalar value as text, coercing wrong-typed values: arrays give
         * their first scalar, objects give a preferred inner field
         * (rating {"average":7.5}, category {"id":5}, …), null gives null.
         */
        fun readScalarCoerced(depth: Int = 0): String? {
            if (depth > MAX_DEPTH) { skipValue(depth); return null }
            skipWhitespace()
            return when (peek()) {
                '"'.code, '\''.code -> readString().trim()
                    .takeUnless { it.equals("null", ignoreCase = true) }
                '['.code -> {
                    next()
                    var result: String? = null
                    var done = false
                    while (!done) {
                        skipWhitespace()
                        when (peek()) {
                            ']'.code -> { next(); done = true }
                            -1 -> done = true
                            ','.code, ';'.code -> next()
                            else -> {
                                val v = readScalarCoerced(depth + 1)
                                if (result.isNullOrBlank() && !v.isNullOrBlank()) result = v
                            }
                        }
                    }
                    result
                }
                '{'.code -> {
                    next()
                    var result: String? = null
                    var fallback: String? = null
                    var done = false
                    while (!done) {
                        skipWhitespace()
                        when (peek()) {
                            '}'.code -> { next(); done = true; continue }
                            -1 -> { done = true; continue }
                            ','.code, ';'.code -> { next(); continue }
                        }
                        val key = readKey().lowercase()
                        skipWhitespace()
                        if (peek() == ':'.code || peek() == '='.code) next() else {
                            resync(); continue
                        }
                        val value = readScalarCoerced(depth + 1)
                        if (!value.isNullOrBlank()) {
                            if (key in SCALAR_OBJECT_KEYS && result.isNullOrBlank()) {
                                result = value
                            } else if (fallback.isNullOrBlank()) {
                                fallback = value
                            }
                        }
                    }
                    result ?: fallback
                }
                -1 -> null
                else -> {
                    val sb = StringBuilder()
                    while (true) {
                        val c = peek()
                        if (c == -1 || c == ','.code || c == '}'.code || c == ']'.code ||
                            c == ';'.code || c == ' '.code || c == '\n'.code ||
                            c == '\r'.code || c == '\t'.code
                        ) break
                        val ch = next().toChar()
                        if (sb.length < MAX_STRING) sb.append(ch)
                    }
                    val raw = sb.toString().trim()
                    when {
                        raw.isEmpty() -> null
                        raw.equals("null", true) || raw.equals("undefined", true) -> null
                        raw.equals("true", true) -> "1"
                        raw.equals("false", true) -> "0"
                        else -> raw
                    }
                }
            }
        }

        /** All scalars of an array value (category_ids). */
        fun readScalarList(): List<String> {
            skipWhitespace()
            if (peek() != '['.code) {
                return listOfNotNull(readScalarCoerced())
                    .filter { it.isNotBlank() }
            }
            next()
            val out = ArrayList<String>()
            while (true) {
                skipWhitespace()
                when (peek()) {
                    ']'.code -> { next(); return out }
                    -1 -> return out
                    ','.code, ';'.code -> next()
                    else -> readScalarCoerced()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { if (out.size < 64) out.add(it) }
                }
            }
        }

        /**
         * Cast/director value in any shape: comma string, JSON-encoded
         * string, array of strings/objects/nested arrays, object with a
         * name or nested cast list.
         */
        fun readCastNames(depth: Int = 0): List<String> {
            if (depth > MAX_DEPTH) { skipValue(depth); return emptyList() }
            skipWhitespace()
            return when (peek()) {
                '"'.code, '\''.code -> {
                    val text = readString().trim()
                    when {
                        text.isBlank() -> emptyList()
                        text.startsWith("[") || text.startsWith("{") -> {
                            // JSON stuffed into a string: re-parse it.
                            runCatching {
                                val inner = CharReader(
                                    ByteArrayInputStream(text.toByteArray(Charsets.UTF_8))
                                )
                                inner.skipWhitespace()
                                inner.readCastNames(depth + 1)
                            }.getOrDefault(emptyList())
                        }
                        else -> CatalogQuery.parseCastNames(text)
                            .take(MAX_CAST_NAMES).map { it.take(80) }
                    }
                }
                '['.code -> readCastArray(depth + 1)
                '{'.code -> readCastObject(depth + 1)
                else -> {
                    skipValue()
                    emptyList()
                }
            }
        }

        private fun readCastArray(depth: Int = 0): List<String> {
            if (depth > MAX_DEPTH) { skipValue(depth); return emptyList() }
            next() // '['
            val names = ArrayList<String>()
            while (true) {
                skipWhitespace()
                when (peek()) {
                    ']'.code -> { next(); return names }
                    -1 -> return names
                    ','.code, ';'.code -> next()
                    '"'.code, '\''.code -> {
                        val name = readString().trim()
                        if (name.isNotBlank() && names.size < MAX_CAST_NAMES) {
                            names.add(name.take(80))
                        }
                    }
                    '{'.code -> names.addAll(readCastObject(depth + 1))
                    '['.code -> names.addAll(readCastArray(depth + 1))
                    else -> skipValue()
                }
                while (names.size > MAX_CAST_NAMES) names.removeAt(names.lastIndex)
            }
        }

        /** {"name":"…"} or {"cast":[…]} style cast object. */
        private fun readCastObject(depth: Int = 0): List<String> {
            if (depth > MAX_DEPTH) { skipValue(depth); return emptyList() }
            var name = ""
            var nested: List<String> = emptyList()
            next() // '{'
            while (true) {
                skipWhitespace()
                when (peek()) {
                    '}'.code -> { next(); break }
                    -1 -> break
                    ','.code, ';'.code -> { next(); continue }
                }
                val key = readKey().lowercase()
                skipWhitespace()
                if (peek() == ':'.code || peek() == '='.code) next() else {
                    resync(); continue
                }
                skipWhitespace()
                when {
                    key in NAME_KEYS && name.isBlank() ->
                        name = readScalarCoerced().orEmpty()
                    key in CAST_KEYS || key in DIRECTOR_KEYS -> {
                        val found = readCastNames(depth + 1)
                        if (nested.isEmpty()) nested = found
                    }
                    else -> skipValue()
                }
            }
            return when {
                name.isNotBlank() -> listOf(name.take(80))
                else -> nested
            }
        }

        /** Skip any JSON value without allocating it. Never throws. */
        fun skipValue(depth: Int = 0) {
            if (depth > MAX_DEPTH) { next(); return }
            skipWhitespace()
            when (peek()) {
                '"'.code, '\''.code -> skipString()
                '{'.code -> {
                    next()
                    while (true) {
                        skipWhitespace()
                        when (peek()) {
                            '}'.code -> { next(); return }
                            -1 -> return
                            ','.code, ';'.code -> next()
                            else -> {
                                readKey()
                                skipWhitespace()
                                if (peek() == ':'.code || peek() == '='.code) next()
                                skipValue(depth + 1)
                            }
                        }
                    }
                }
                '['.code -> {
                    next()
                    while (true) {
                        skipWhitespace()
                        when (peek()) {
                            ']'.code -> { next(); return }
                            -1 -> return
                            ','.code, ';'.code -> next()
                            else -> skipValue(depth + 1)
                        }
                    }
                }
                -1 -> return
                else -> {
                    // number / true / false / null / bare junk token
                    var consumed = false
                    while (true) {
                        val c = peek()
                        if (c == -1 || c == ','.code || c == '}'.code || c == ']'.code ||
                            c == ';'.code || c == ' '.code || c == '\n'.code ||
                            c == '\r'.code || c == '\t'.code
                        ) break
                        next()
                        consumed = true
                    }
                    if (!consumed) next() // guarantee progress
                }
            }
        }

        private companion object {
            const val EMPTY = -2
            val NAME_KEYS = setOf(
                "name", "actor", "actor_name", "original_name", "person", "cast_name",
            )
            val CAST_KEYS = setOf("cast", "actors", "cast_members", "tmdb_cast")
            val DIRECTOR_KEYS = setOf("director", "directors")
            val SCALAR_OBJECT_KEYS = setOf(
                "value", "average", "rating", "score", "id", "category_id",
                "name", "title", "url", "path", "file_path", "text",
            )
        }
    }
}

private fun Pair<Map<String, String>, List<String>>.looksLikeItem(): Boolean {
    val f = first
    val hasId = listOf("stream_id", "series_id", "id", "category_id")
        .any { !f[it].isNullOrBlank() }
    val hasName = listOf("name", "title", "category_name")
        .any { !f[it].isNullOrBlank() }
    return hasId && hasName
}

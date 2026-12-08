package com.neo.novastream.data

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

/**
 * Truly streaming parser for the huge Xtream catalog arrays.
 *
 * The old path materialised each section three times at once: the raw body
 * String, a JsonElement tree, and the parsed objects — while the previous
 * sections (and the old catalog) were already in memory. On a ~60k-item
 * catalog that spike landed on Series, the last section, and the process
 * was OOM-killed mid-load.
 *
 * This parser walks the JSON token by token from the network stream,
 * captures only the scalar fields the catalog list actually needs, and
 * skips everything else (plot, backdrop paths, nested TMDB blobs) without
 * allocating it. Peak extra memory is one item's fields.
 */
internal object CatalogStreamParser {

    private const val MAX_NAME = 300
    private const val MAX_URL = 1_000
    private const val MAX_CAST = 320
    private const val MAX_CAST_NAMES = 10

    fun parseCategories(input: InputStream, type: ContentType): List<Category> {
        val out = ArrayList<Category>()
        val seen = HashSet<String>()
        readObjects(input) { fields, _ ->
            val id = fields["category_id"].orEmpty().ifBlank { fields["id"].orEmpty() }
            val name = fields["category_name"].orEmpty()
            if (id.isNotBlank() && name.isNotBlank() && seen.add(id)) {
                out.add(Category(id, name.take(MAX_NAME), type))
            }
        }
        return out
    }

    fun parseStreams(input: InputStream, type: ContentType): List<StreamItem> {
        val out = ArrayList<StreamItem>()
        val seen = HashSet<String>()
        // Intern repeated short strings (category ids, extensions, genres)
        // so 60k items share a handful of String instances.
        val internPool = HashMap<String, String>()
        fun intern(s: String): String =
            if (s.isEmpty()) s else internPool.getOrPut(s) { s }

        readObjects(input) { f, castNames ->
            val id = when (type) {
                ContentType.SERIES ->
                    f["series_id"].orEmpty().ifBlank { f["stream_id"].orEmpty() }
                        .ifBlank { f["id"].orEmpty() }
                else -> f["stream_id"].orEmpty().ifBlank { f["id"].orEmpty() }
            }
            val name = f["name"].orEmpty()
            if (id.isBlank() || name.isBlank() || !seen.add(id)) return@readObjects
            val cast = f["cast"].orEmpty().ifBlank { castNames.joinToString(", ") }
            out.add(
                StreamItem(
                    id = id,
                    name = name.take(MAX_NAME),
                    icon = (f["stream_icon"].orEmpty()
                        .ifBlank { f["cover"].orEmpty() }
                        .ifBlank { f["movie_image"].orEmpty() }).take(MAX_URL),
                    categoryId = intern(
                        f["category_id"].orEmpty().ifBlank { f["category_ids"].orEmpty() }
                    ),
                    type = type,
                    ext = intern(f["container_extension"].orEmpty()),
                    rating = CatalogQuery.normalizeRating(
                        f["rating"]?.toDoubleOrNull() ?: 0.0
                    ),
                    added = f["added"]?.toLongOrNull()
                        ?: f["added"]?.toDoubleOrNull()?.toLong() ?: 0L,
                    // plot / castMembers deliberately NOT kept in catalog
                    // list items: they are the fattest fields on the wire
                    // and detail screens fetch them per title anyway.
                    plot = "",
                    cast = cast.take(MAX_CAST),
                    castMembers = emptyList(),
                    director = f["director"].orEmpty().take(MAX_CAST),
                    genre = intern(f["genre"].orEmpty().take(200)),
                    releaseDate = intern(
                        f["releaseDate"].orEmpty().ifBlank { f["release_date"].orEmpty() }
                    ),
                    trailer = f["youtube_trailer"].orEmpty().take(MAX_URL),
                    tvArchive = isTruthy(f["tv_archive"]),
                    archiveDurationDays = f["tv_archive_duration"]?.toIntOrNull() ?: 0,
                    epgChannelId = f["epg_channel_id"].orEmpty(),
                )
            )
        }
        return out
    }

    private fun isTruthy(raw: String?): Boolean {
        val s = raw?.trim()?.lowercase().orEmpty()
        return s == "1" || s == "true" || s == "yes"
    }

    // ------------------------------------------------------------------
    // Token walker
    // ------------------------------------------------------------------

    /**
     * Walk a top-level JSON array of objects (or an object whose values are
     * objects, which some panels return), invoking [onObject] per object
     * with its scalar fields and any cast names extracted from nested
     * cast/actors arrays. Nested values other than cast names and the
     * first category id are skipped without allocation.
     */
    private fun readObjects(
        input: InputStream,
        onObject: (fields: Map<String, String>, castNames: List<String>) -> Unit,
    ) {
        val reader = CharReader(input)
        reader.skipBomAndWhitespace()
        when (reader.peek()) {
            '['.code -> {
                reader.next()
                reader.skipWhitespace()
                if (reader.peek() == ']'.code) {
                    reader.next()
                    return
                }
                while (true) {
                    reader.skipWhitespace()
                    if (reader.peek() == '{'.code) {
                        readObject(reader, onObject)
                    } else {
                        reader.skipValue()
                    }
                    reader.skipWhitespace()
                    when (reader.next()) {
                        ','.code -> continue
                        ']'.code -> return
                        -1 -> return
                        else -> throw ApiException("Server did not return valid data")
                    }
                }
            }
            '{'.code -> {
                // Object keyed by id, or an error/auth object. Only values
                // that are themselves objects count as items.
                reader.next()
                reader.skipWhitespace()
                if (reader.peek() == '}'.code) {
                    reader.next()
                    return
                }
                while (true) {
                    reader.skipWhitespace()
                    if (reader.peek() == '"'.code) reader.readString() else reader.skipValue()
                    reader.skipWhitespace()
                    if (reader.next() != ':'.code) {
                        throw ApiException("Server did not return valid data")
                    }
                    reader.skipWhitespace()
                    if (reader.peek() == '{'.code) {
                        readObject(reader, onObject)
                    } else {
                        reader.skipValue()
                    }
                    reader.skipWhitespace()
                    when (reader.next()) {
                        ','.code -> continue
                        '}'.code -> return
                        -1 -> return
                        else -> throw ApiException("Server did not return valid data")
                    }
                }
            }
            else -> throw ApiException("Server did not return valid data. Check the server address.")
        }
    }

    private fun readObject(
        reader: CharReader,
        onObject: (fields: Map<String, String>, castNames: List<String>) -> Unit,
    ) {
        val fields = HashMap<String, String>(24)
        var castNames: List<String> = emptyList()
        reader.next() // '{'
        reader.skipWhitespace()
        if (reader.peek() == '}'.code) {
            reader.next()
            onObject(fields, castNames)
            return
        }
        while (true) {
            reader.skipWhitespace()
            val key = if (reader.peek() == '"'.code) reader.readString() else {
                reader.skipValue()
                ""
            }
            reader.skipWhitespace()
            if (reader.next() != ':'.code) {
                throw ApiException("Server did not return valid data")
            }
            reader.skipWhitespace()
            when (key) {
                "cast", "actors", "cast_members", "tmdb_cast" -> {
                    val names = reader.readCastNames()
                    if (names.isNotEmpty() && castNames.isEmpty()) castNames = names
                    // A plain string cast is also captured by readCastNames
                    // as a single entry; keep the raw joined form.
                    if (names.isNotEmpty() && fields["cast"].isNullOrBlank()) {
                        fields["cast"] = names.joinToString(", ")
                    }
                }
                "director", "directors" -> {
                    val names = reader.readCastNames()
                    if (names.isNotEmpty() && fields["director"].isNullOrBlank()) {
                        fields["director"] = names.joinToString(", ")
                    }
                }
                "category_ids" -> {
                    val first = reader.readFirstScalarOfArray()
                    if (first.isNotBlank()) fields["category_ids"] = first
                }
                in WANTED_FIELDS -> {
                    val value = reader.readScalar()
                    if (value != null) fields[key] = value
                }
                else -> reader.skipValue()
            }
            reader.skipWhitespace()
            when (reader.next()) {
                ','.code -> continue
                '}'.code -> {
                    onObject(fields, castNames)
                    return
                }
                -1 -> {
                    onObject(fields, castNames)
                    return
                }
                else -> throw ApiException("Server did not return valid data")
            }
        }
    }

    private val WANTED_FIELDS = setOf(
        "category_id", "category_name", "id", "stream_id", "series_id", "name",
        "stream_icon", "cover", "movie_image", "container_extension", "rating",
        "added", "genre", "releaseDate", "release_date", "youtube_trailer",
        "tv_archive", "tv_archive_duration", "epg_channel_id",
    )

    /** Buffered char source with one-char peek. */
    private class CharReader(input: InputStream) {
        private val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8), 32 * 1024)
        private var peeked = EMPTY

        fun peek(): Int {
            if (peeked == EMPTY) peeked = reader.read()
            return peeked
        }

        fun next(): Int {
            val c = peek()
            peeked = EMPTY
            return c
        }

        fun skipBomAndWhitespace() {
            if (peek() == 0xFEFF) next()
            skipWhitespace()
        }

        fun skipWhitespace() {
            while (true) {
                val c = peek()
                if (c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code) {
                    next()
                } else return
            }
        }

        /** Read a JSON string (opening quote at peek). Handles escapes. */
        fun readString(): String {
            next() // opening quote
            val sb = StringBuilder()
            while (true) {
                when (val c = next()) {
                    -1, '"'.code -> return sb.toString()
                    '\\'.code -> when (val e = next()) {
                        '"'.code -> sb.append('"')
                        '\\'.code -> sb.append('\\')
                        '/'.code -> sb.append('/')
                        'b'.code -> sb.append('\b')
                        'f'.code -> sb.append('\u000C')
                        'n'.code -> sb.append('\n')
                        'r'.code -> sb.append('\r')
                        't'.code -> sb.append('\t')
                        'u'.code -> {
                            val hex = CharArray(4) { next().toChar() }
                            val code = String(hex).toIntOrNull(16)
                            if (code != null) sb.append(code.toChar())
                        }
                        -1 -> return sb.toString()
                        else -> sb.append(e.toChar())
                    }
                    else -> sb.append(c.toChar())
                }
            }
        }

        /** Skip a JSON string without allocating it. */
        private fun skipString() {
            next() // opening quote
            while (true) {
                when (next()) {
                    -1, '"'.code -> return
                    '\\'.code -> next()
                }
            }
        }

        /** Scalar value as text; null for null/object/array (skipped). */
        fun readScalar(): String? {
            skipWhitespace()
            return when (peek()) {
                '"'.code -> readString().trim()
                '{'.code, '['.code -> {
                    skipValue()
                    null
                }
                -1 -> null
                else -> {
                    val sb = StringBuilder()
                    while (true) {
                        val c = peek()
                        if (c == -1 || c == ','.code || c == '}'.code || c == ']'.code ||
                            c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code
                        ) break
                        sb.append(next().toChar())
                    }
                    val raw = sb.toString().trim()
                    if (raw.equals("null", ignoreCase = true)) null else raw
                }
            }
        }

        /** First scalar of an array (category_ids), skipping the rest. */
        fun readFirstScalarOfArray(): String {
            skipWhitespace()
            if (peek() != '['.code) return readScalar().orEmpty()
            next()
            skipWhitespace()
            if (peek() == ']'.code) {
                next()
                return ""
            }
            val first = readScalar().orEmpty()
            // Skip remaining elements.
            while (true) {
                skipWhitespace()
                when (next()) {
                    ','.code -> skipValue()
                    ']'.code, -1 -> return first
                    else -> return first
                }
            }
        }

        /**
         * Cast/director value in any shape: comma string, array of strings,
         * array of objects with a name field. Returns at most
         * [MAX_CAST_NAMES] names; everything else is skipped unallocated.
         */
        fun readCastNames(): List<String> {
            skipWhitespace()
            return when (peek()) {
                '"'.code -> {
                    val text = readString().trim()
                    when {
                        text.isBlank() -> emptyList()
                        text.startsWith("[") || text.startsWith("{") -> emptyList()
                        else -> CatalogQuery.parseCastNames(text)
                            .take(MAX_CAST_NAMES)
                            .map { it.take(80) }
                    }
                }
                '['.code -> readCastArray()
                '{'.code -> {
                                val name = readNameFromObject()
                                if (name.isNotBlank() && names.size < MAX_CAST_NAMES) {
                                    names.add(name.take(80))
                                }
                            }
                            else -> skipValue()
                        }
                        skipWhitespace()
                        when (next()) {
                            ','.code -> continue
                            ']'.code, -1 -> return names
                            else -> return names
                        }
                    }
                }
                '{'.code -> {
                    val name = readNameFromObject()
                    if (name.isBlank()) emptyList() else listOf(name.take(80))
                }
                else -> {
                    skipValue()
                    emptyList()
                }
            }
        }

        private fun readCastArray(): List<String> {
            next() // '['
            val names = ArrayList<String>()
            skipWhitespace()
            if (peek() == ']'.code) {
                next()
                return names
            }
            while (true) {
                skipWhitespace()
                when (peek()) {
                    '"'.code -> {
                        val name = readString().trim()
                        if (name.isNotBlank() && names.size < MAX_CAST_NAMES) {
                            names.add(name.take(80))
                        }
                    }
                    '{'.code -> {
                        val name = readNameFromObject()
                        if (name.isNotBlank() && names.size < MAX_CAST_NAMES) {
                            names.add(name.take(80))
                        }
                    }
                    else -> skipValue()
                }
                skipWhitespace()
                when (next()) {
                    ','.code -> continue
                    else -> return names
                }
            }
        }

        /** Object like {"name":"…","character":"…",…}: keep only the name. */
        private fun readNameFromObject(): String {
            var name = ""
            next() // '{'
            skipWhitespace()
            if (peek() == '}'.code) {
                next()
                return name
            }
            while (true) {
                skipWhitespace()
                val key = if (peek() == '"'.code) readString() else {
                    skipValue()
                    ""
                }
                skipWhitespace()
                if (next() != ':'.code) return name
                skipWhitespace()
                if (key in NAME_KEYS && name.isBlank()) {
                    name = readScalar().orEmpty()
                } else {
                    skipValue()
                }
                skipWhitespace()
                when (next()) {
                    ','.code -> continue
                    '}'.code, -1 -> return name
                    else -> return name
                }
            }
        }

        /** Skip any JSON value without allocating it. */
        fun skipValue() {
            skipWhitespace()
            when (peek()) {
                '"'.code -> skipString()
                '{'.code -> {
                    next()
                    skipWhitespace()
                    if (peek() == '}'.code) {
                        next()
                        return
                    }
                    while (true) {
                        skipWhitespace()
                        if (peek() == '"'.code) skipString() else skipValue()
                        skipWhitespace()
                        if (next() != ':'.code) return
                        skipValue()
                        skipWhitespace()
                        when (next()) {
                            ','.code -> continue
                            '}'.code, -1 -> return
                            else -> return
                        }
                    }
                }
                '['.code -> {
                    next()
                    skipWhitespace()
                    if (peek() == ']'.code) {
                        next()
                        return
                    }
                    while (true) {
                        skipValue()
                        skipWhitespace()
                        when (next()) {
                            ','.code -> continue
                            ']'.code, -1 -> return
                            else -> return
                        }
                    }
                }
                else -> {
                    // number / true / false / null
                    while (true) {
                        val c = peek()
                        if (c == -1 || c == ','.code || c == '}'.code || c == ']'.code ||
                            c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code
                        ) return
                        next()
                    }
                }
            }
        }

        private companion object {
            const val EMPTY = -2
            val NAME_KEYS = setOf(
                "name", "actor", "actor_name", "original_name", "person", "cast_name",
            )
        }
    }
}

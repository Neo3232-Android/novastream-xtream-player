package com.neo.novastream.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Tolerant JSON helpers. Xtream Codes servers are famously messy: numbers arrive
 * as strings, booleans as 0/1, missing fields as null or absent, and errors as
 * HTML pages. Everything here degrades to a default instead of throwing.
 */
object JsonUtil {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        // Defaults omitted: catalog cache for ~60k items shrinks dramatically.
        encodeDefaults = false
    }

    fun parseOrNull(text: String): JsonElement? = try {
        var trimmed = text.trim().trimStart('\uFEFF').trim()
        if (trimmed.startsWith("<")) return null
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            // Leading PHP warnings etc: jump to the first JSON opener.
            val idx = trimmed.indexOfFirst { it == '{' || it == '[' }
            if (idx < 0) return null
            trimmed = trimmed.substring(idx)
        }
        json.parseToJsonElement(trimmed)
    } catch (e: Exception) {
        null
    } catch (e: StackOverflowError) {
        null
    }

    fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    fun JsonElement?.arr(): JsonArray = (this as? JsonArray) ?: JsonArray(emptyList())

    /** Coerce any messy value to text: arrays give first scalar, objects
     * give a preferred inner field (rating {"average":7.5}, id {"id":5}). */
    fun elementStr(v: JsonElement?): String = when (v) {
        null, is JsonNull -> ""
        is JsonPrimitive -> v.content.trim()
            .takeUnless { it.equals("null", true) } ?: ""
        is JsonArray -> v.firstNotNullOfOrNull { elementStr(it).ifBlank { null } } ?: ""
        is JsonObject -> {
            val preferred = listOf(
                "value", "average", "rating", "score", "id", "category_id",
                "name", "title", "url", "path", "text",
            )
            preferred.firstNotNullOfOrNull { elementStr(v[it]).ifBlank { null } }
                ?: v.values.firstNotNullOfOrNull { elementStr(it).ifBlank { null } }
                ?: ""
        }
        else -> ""
    }

    fun JsonObject?.str(key: String): String = elementStr(this?.get(key))

    fun JsonObject?.long(key: String): Long {
        val s = str(key)
        return s.toLongOrNull() ?: s.toDoubleOrNull()?.toLong() ?: 0L
    }

    fun JsonObject?.int(key: String): Int =
        long(key).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()

    fun JsonObject?.double(key: String): Double = str(key).toDoubleOrNull() ?: 0.0

    fun JsonObject?.bool(key: String): Boolean {
        val s = str(key).lowercase()
        return s == "1" || s == "1.0" || s == "true" || s == "yes" || s == "on"
    }

    fun JsonObject?.firstStr(vararg keys: String): String {
        for (k in keys) {
            val v = str(k)
            if (v.isNotBlank()) return v
        }
        return ""
    }
}

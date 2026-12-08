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
        val trimmed = text.trim().trimStart('\uFEFF').trim()
        if (trimmed.startsWith("<")) null else json.parseToJsonElement(trimmed)
    } catch (e: Exception) {
        null
    } catch (e: StackOverflowError) {
        null
    }

    fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    fun JsonElement?.arr(): JsonArray = (this as? JsonArray) ?: JsonArray(emptyList())

    fun JsonObject?.str(key: String): String {
        val v = this?.get(key) ?: return ""
        if (v is JsonNull) return ""
        val p = v as? JsonPrimitive ?: return ""
        return p.content.trim()
    }

    fun JsonObject?.long(key: String): Long {
        val s = str(key)
        return s.toLongOrNull() ?: s.toDoubleOrNull()?.toLong() ?: 0L
    }

    fun JsonObject?.int(key: String): Int =
        long(key).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()

    fun JsonObject?.double(key: String): Double = str(key).toDoubleOrNull() ?: 0.0

    fun JsonObject?.bool(key: String): Boolean {
        val s = str(key).lowercase()
        return s == "1" || s == "true" || s == "yes"
    }

    fun JsonObject?.firstStr(vararg keys: String): String {
        for (k in keys) {
            val v = str(k)
            if (v.isNotBlank()) return v
        }
        return ""
    }
}

package com.neo.novastream.data

import kotlinx.coroutines.CancellationException
import okhttp3.ResponseBody
import java.io.IOException

/**
 * Bounded HTTP body reads (structural phase): metadata endpoints
 * used ResponseBody.string(), which buffers the whole body with
 * no cap — a hostile/broken endpoint could OOM the app with a
 * multi-GB "JSON" response. Reads stream in chunks, abort past
 * [maxBytes], and check cancellation between chunks.
 *
 * Over-cap throws [IOException] (a network failure), never a
 * truncated body: callers must not parse half a response or
 * cache it as a definitive miss. Charset follows the body's
 * content type, defaulting to UTF-8 like OkHttp's string().
 */
object BoundedBody {
    const val METADATA_BYTES = 2L * 1024 * 1024
    const val SMALL_BYTES = 512L * 1024

    fun readString(
        body: ResponseBody?,
        maxBytes: Long = METADATA_BYTES,
        shouldContinue: () -> Boolean = { true },
    ): String? {
        if (body == null) return null
        val charset = body.contentType()?.charset(Charsets.UTF_8)
            ?: Charsets.UTF_8
        return String(
            readBytes(body, maxBytes, shouldContinue), charset,
        )
    }

    /**
     * Bounded byte read (audit2 #33): subtitle download used
     * ResponseBody.bytes() and checked the 5MB cap AFTER the
     * whole body was in memory. Same streaming cap as
     * [readString]; over-cap throws, never truncates.
     */
    fun readBytes(
        body: ResponseBody?,
        maxBytes: Long = METADATA_BYTES,
        shouldContinue: () -> Boolean = { true },
    ): ByteArray {
        if (body == null) throw IOException("empty response body")
        val declared = body.contentLength()
        if (declared > maxBytes) {
            throw IOException("response body too large")
        }
        val source = body.byteStream()
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            if (!shouldContinue()) {
                throw CancellationException("body read cancelled")
            }
            val read = source.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) {
                throw IOException("response body too large")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}

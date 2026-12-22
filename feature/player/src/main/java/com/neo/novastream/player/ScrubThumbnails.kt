package com.neo.novastream.player

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Scrub thumbnails (integration K), local downloads ONLY.
 *
 * Remote streams are never thumbnailed by extraction: a second
 * connection for frames would spend the account's max-1 slot
 * and hand the credential URL to a retriever (PlayerAuditC
 * policy). Only file:/content: URLs (finished downloads) are
 * extracted, in the bounded time buckets of
 * [PlayerAuditC.scrubThumbnailBucketMs], cached in a small
 * LRU so a long movie cannot hold unbounded bitmaps.
 *
 * Design: the thumbnail rides inside the EXISTING scrub
 * time-preview bubble (same black pill, white border, bold
 * tabular time) — no new chrome. PREVIEW OWED: Mohammed has
 * not seen this yet; the bubble grows upward while scrubbing
 * a local download and must be approved on device before it
 * is called final.
 */
object ScrubThumbnails {

    /** Mohammed has not previewed the thumbnail bubble yet. */
    const val PREVIEW_OWED = true

    private const val MAX_CACHED = 24
    private const val THUMB_WIDTH = 248
    private const val THUMB_HEIGHT = 140

    private val cache =
        object : LinkedHashMap<String, ImageBitmap>(
            MAX_CACHED, 0.75f, true,
        ) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, ImageBitmap>,
            ): Boolean = size > MAX_CACHED
        }

    fun allowed(url: String): Boolean =
        PlayerAuditC.scrubThumbnailsAllowed(url)

    /**
     * Thumbnail for [positionMs] in the local [url], or null
     * when not allowed / extraction fails. Never throws and
     * never touches the network.
     */
    suspend fun thumbnail(
        context: Context,
        url: String,
        positionMs: Long,
        durationMs: Long,
    ): ImageBitmap? {
        if (!allowed(url) || durationMs <= 0L) return null
        val bucket = PlayerAuditC.scrubThumbnailBucketMs(
            positionMs, durationMs,
        )
        val key = "$url|$bucket"
        synchronized(cache) { cache[key]?.let { return it } }
        val bitmap = withContext(Dispatchers.IO) {
            runCatching { extract(context, url, bucket) }
                .getOrNull()
        } ?: return null
        val image = bitmap.asImageBitmap()
        synchronized(cache) { cache[key] = image }
        return image
    }

    private fun extract(
        context: Context,
        url: String,
        bucketMs: Long,
    ): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            val uri = Uri.parse(url)
            when (uri.scheme?.lowercase()) {
                "file" -> {
                    val path = uri.path ?: return null
                    if (!File(path).exists()) return null
                    retriever.setDataSource(path)
                }
                "content" -> retriever.setDataSource(context, uri)
                else -> return null
            }
            // Closest sync frame at/after the bucket: fast on
            // local files and visually exact enough at 124dp.
            val frame = retriever.getFrameAtTime(
                bucketMs * 1000L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
            ) ?: return null
            if (frame.width <= THUMB_WIDTH) return frame
            val scaled = Bitmap.createScaledBitmap(
                frame, THUMB_WIDTH, THUMB_HEIGHT, true,
            )
            if (scaled !== frame) frame.recycle()
            return scaled
        } finally {
            runCatching { retriever.release() }
        }
    }
}

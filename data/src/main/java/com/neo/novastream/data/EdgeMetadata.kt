package com.neo.novastream.data

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Cloudflare public-metadata accelerator (streamora-edge).
 * Only allowlisted public, no-key metadata GETs are rewritten;
 * credentials/provider/stream URLs can never match. Any edge
 * failure falls back to the exact direct upstream request.
 */
object EdgeMetadata {
    const val BASE = "https://streamora-edge.dealhunt-gdh.workers.dev"

    fun edgeUrl(url: String, base: String = BASE): String? {
        val cleanBase = base.trimEnd('/')
        return when {
            url.startsWith("https://www.wikidata.org/w/api.php") ->
                cleanBase + "/v1/meta/wikidata/w/api.php" +
                    url.removePrefix("https://www.wikidata.org/w/api.php")
            url.startsWith("https://en.wikipedia.org/w/api.php") ->
                cleanBase + "/v1/meta/wikipedia/w/api.php" +
                    url.removePrefix("https://en.wikipedia.org/w/api.php")
            url.startsWith("https://api.tvmaze.com/") ->
                cleanBase + "/v1/meta/tvmaze/" +
                    url.removePrefix("https://api.tvmaze.com/")
            else -> null
        }
    }

    /** GET body via edge first (when allowlisted), direct fallback. */
    fun getBody(
        client: OkHttpClient,
        url: String,
        userAgent: String,
        accept: String? = null,
        base: String = BASE,
        directUrl: String = url,
    ): String {
        val edge = edgeUrl(url, base)
        if (edge != null) {
            runCatching { execute(client, edge, userAgent, accept) }
                .getOrNull()?.let { return it }
        }
        return execute(client, directUrl, userAgent, accept)
    }

    private fun execute(
        client: OkHttpClient,
        url: String,
        userAgent: String,
        accept: String?,
    ): String {
        val builder = Request.Builder().url(url)
            .header("User-Agent", userAgent)
        if (accept != null) builder.header("Accept", accept)
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}")
            }
            return BoundedBody.readString(
                response.body, BoundedBody.METADATA_BYTES,
            ).orEmpty()
        }
    }
}

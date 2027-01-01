package com.neo.novastream

import com.neo.novastream.data.EdgeMetadata
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EdgeMetadataTest {
    @Test
    fun cloudflareEdgeMetadataFallsBackDirect() {
        // Only allowlisted public metadata rewrites; credential
        // or provider URLs never do.
        assertEquals(
            "https://edge.example/v1/meta/wikidata/w/api.php?action=query",
            EdgeMetadata.edgeUrl(
                "https://www.wikidata.org/w/api.php?action=query",
                "https://edge.example",
            ),
        )
        assertNull(
            EdgeMetadata.edgeUrl(
                "https://provider.example/live/user/pass/1.ts",
                "https://edge.example",
            ),
        )
        MockWebServer().use { server ->
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val direct = server.url("/direct").toString()
            // Edge 502 -> exact direct fallback succeeds.
            server.enqueue(MockResponse().setResponseCode(502))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            val body = EdgeMetadata.getBody(
                OkHttpClient(),
                "https://api.tvmaze.com/search/people?q=Chris",
                "StreamoraTest",
                base = base,
                directUrl = direct,
            )
            assertEquals(
                "/v1/meta/tvmaze/search/people?q=Chris",
                server.takeRequest().path,
            )
            assertEquals("/direct", server.takeRequest().path)
            assertEquals("""{"ok":true}""", body)
        }
    }
}

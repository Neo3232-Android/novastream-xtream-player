package com.neo.novastream

import com.neo.novastream.data.CatalogStreamParser
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.CredentialUrls
import com.neo.novastream.data.MqttPublishQueue
import com.neo.novastream.data.SegmentedDownloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream

class WholeCodePolishTest {

    @Test
    fun `truncated catalog is flagged not silently accepted`() {
        // Audit2 #11: partial items return WITH truncated=true;
        // the fetch layer keeps the previous catalog instead of
        // publishing the partial one as fresh.
        val result = CatalogStreamParser.parseStreamsResult(
            ByteArrayInputStream(
                """[{"stream_id":"1","name":"A"}""".toByteArray(),
            ),
            ContentType.VOD,
        )
        assertTrue(result.truncated)
        assertEquals(1, result.items.size)
    }

    @Test
    fun `content range start must match resume point`() {
        assertTrue(
            SegmentedDownloader.contentRangeMatches(
                "bytes 100-199/1000", 100L,
            ),
        )
        assertFalse(
            SegmentedDownloader.contentRangeMatches(
                "bytes 0-99/1000", 100L,
            ),
        )
        assertFalse(SegmentedDownloader.contentRangeMatches(null, 0L))
    }

    @Test
    fun `backup redactor covers timeshift query and fragment`() {
        val redacted = CredentialUrls.redact(
            "rtsp://user:pass@host/timeshift/u/p/1.ts" +
                "?token=secret#frag",
        )
        assertFalse(redacted.contains("pass"))
        assertFalse(redacted.contains("secret"))
        assertFalse(redacted.contains("frag"))
        assertTrue(redacted.contains("/timeshift/***/***/"))
    }

    @Test
    fun `publish queue drain preserves kinds for requeue`() {
        val queue = MqttPublishQueue()
        queue.enqueue("chat", byteArrayOf(1))
        queue.enqueue("state", byteArrayOf(2))
        val entries = queue.drainEntries()
        assertEquals(listOf("chat", "state"), entries.map { it.first })
    }
}

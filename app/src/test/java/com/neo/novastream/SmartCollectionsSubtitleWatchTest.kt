package com.neo.novastream

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.Category
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.SmartCollections
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.SubtitleSearch
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.MqttPacketFramer
import com.neo.novastream.data.MqttPublishQueue
import com.neo.novastream.data.WatchTogetherClient
import com.neo.novastream.player.AudioDelayProcessor
import com.neo.novastream.player.CastSupport
import com.neo.novastream.player.Dlna
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartCollectionsSubtitleWatchTest {

    private fun item(
        id: String, name: String, rating: Double = 8.0,
        genre: String = "Drama", release: String = "1995-01-01",
        categoryId: String = "1", type: ContentType = ContentType.VOD,
    ) = StreamItem(
        id = id, name = name, rating = rating, genre = genre,
        releaseDate = release, categoryId = categoryId, type = type,
        added = id.toLongOrNull() ?: 0L,
    )

    @Test
    fun smartCollectionsRowsAndDedupePrefersFhd() {
        val vod = (1..12).map {
            item("$it", "Movie $it FHD", genre = "Action")
        } + listOf(
            item("100", "Movie 1 4K", genre = "Action"),
            item("101", "فيلم مصري", categoryId = "2"),
        ) + (200..210).map {
            item("$it", "Arabic Film $it", categoryId = "2")
        }
        val catalog = Catalog(
            vodCategories = listOf(
                Category("1", "EN Movies", ContentType.VOD),
                Category("2", "Egyptian Arabic", ContentType.VOD),
            ),
            vod = vod,
        )
        val rows = SmartCollections.build(catalog, hideAdult = false)
        assertTrue(rows.any { it.title == "Egyptian & Arabic" })
        assertTrue(rows.any { it.title == "1990s Collection" })
        val all = rows.flatMap { it.items }
        assertFalse(all.any { it.name.contains("4K") && it.name.contains("Movie 1") })
        assertTrue(rows.size <= 8)
        assertTrue(rows.all { it.items.size <= 20 })
    }

    @Test
    fun egyptianArabicStrictEvidenceExcludesForeignDubbedSubtitled() {
        // Screenshot regression: foreign titles filed under Arabic-script
        // "foreign, subtitled/dubbed" categories must not enter the row.
        assertFalse(
            SmartCollections.isEgyptianArabic(
                item("1", "South Park", type = ContentType.SERIES),
                "مسلسلات أجنبية مترجمة",
            ),
        )
        assertFalse(
            SmartCollections.isEgyptianArabic(
                item("2", "BLUE EYE SAMURAI", type = ContentType.SERIES),
                "Arabic Dubbed Series",
            ),
        )
        assertFalse(
            SmartCollections.isEgyptianArabic(
                item("3", "Se7en 1995"),
                "أفلام أجنبية مدبلجة",
            ),
        )
        // English title alone under a generic Arabic label is not proof.
        assertFalse(
            SmartCollections.isEgyptianArabic(
                item("4", "Some Foreign Film"),
                "Arabic Movies",
            ),
        )
        // Arabic-script title alone may be a translated foreign title.
        assertFalse(
            SmartCollections.isEgyptianArabic(
                item("5", "فيلم أجنبي"),
                "EN Movies",
            ),
        )
        // Explicit Egyptian category accepts transliterated titles.
        assertTrue(
            SmartCollections.isEgyptianArabic(
                item("6", "Assad Wa Arbaa Qotat 2007"),
                "أفلام مصرية",
            ),
        )
        // Generic Arabic category + Arabic title/metadata accepts.
        assertTrue(
            SmartCollections.isEgyptianArabic(
                item("7", "أسد وأربع قطط"),
                "Arabic Movies",
            ),
        )
        assertTrue(
            SmartCollections.isEgyptianArabic(
                item("8", "The Yacoubian Building").copy(
                    cast = "عادل إمام",
                ),
                "Arabic Drama",
            ),
        )
    }

    @Test
    fun searchArabicChipStrictForTitlesAndLiveChannels() {
        assertTrue(
            SmartCollections.isArabic(
                item("1", "Assad Wa Arbaa Qotat 2007"),
                "أفلام مصرية",
            ),
        )
        assertFalse(
            SmartCollections.isArabic(
                item("2", "South Park", type = ContentType.SERIES),
                "مسلسلات أجنبية مترجمة",
            ),
        )
        assertTrue(
            SmartCollections.isArabic(
                item("3", "CBC Drama", type = ContentType.LIVE),
                "Arabic Channels",
            ),
        )
        assertFalse(
            SmartCollections.isArabic(
                item("4", "beIN Sports 1", type = ContentType.LIVE),
                "English Sports",
            ),
        )
    }

    @Test
    fun egyptianArabicCategoryIdsDoNotCollideAcrossTypes() {
        val egyptian = (1..10).map {
            item(
                "$it", "Egyptian Film $it FHD", categoryId = "7",
            )
        } + item("100", "Egyptian Film 1 4K", categoryId = "7")
        val foreignSeries = (200..210).map {
            item(
                "$it", "Foreign Series $it", categoryId = "7",
                type = ContentType.SERIES,
            )
        }
        val catalog = Catalog(
            vodCategories = listOf(
                Category("7", "Egyptian Movies", ContentType.VOD),
            ),
            seriesCategories = listOf(
                Category("7", "مسلسلات أجنبية مترجمة", ContentType.SERIES),
            ),
            vod = egyptian,
            series = foreignSeries,
        )
        val row = SmartCollections.build(catalog, hideAdult = false)
            .first { it.title == "Egyptian & Arabic" }
        assertTrue(row.items.all { it.name.startsWith("Egyptian Film") })
        assertFalse(row.items.any { it.name.contains("4K") })
    }

    @Test
    fun subtitleParseAndShift() {
        val json = """
            {"subtitles":{"items":[
              {"id":1,"language":"ar","format":"srt","release_name":"Rel",
               "hearing_impaired":false,"bytes":100,
               "download_url":"https://example.com/a.srt"},
              {"id":2,"language":"ar","format":"zip",
               "download_url":"https://example.com/b.zip"}
            ]}}
        """.trimIndent()
        val results = SubtitleSearch.parseResults(json)
        assertEquals(1, results.size)
        assertEquals("ar", results[0].language)
        val shifted = SubtitleSearch.shiftTimestamps(
            "00:00:01,000 --> 00:00:02,500", 500L,
        )
        assertEquals("00:00:01,500 --> 00:00:03,000", shifted)
        val clamped = SubtitleSearch.shiftTimestamps(
            "00:00:00,200 --> 00:00:01,000", -500L,
        )
        assertTrue(clamped.startsWith("00:00:00,000"))
    }

    @Test
    fun audioDelayClampAndLabel() {
        assertEquals(2000L, AudioDelayProcessor.clamp(5000L))
        assertEquals(-2000L, AudioDelayProcessor.clamp(-5000L))
        assertTrue(AudioDelayProcessor.label(250L).contains("later"))
        assertTrue(AudioDelayProcessor.label(-250L).contains("earlier"))
    }

    @androidx.media3.common.util.UnstableApi
    @Test
    fun audioDelayProcessorPassThroughAndSilence() {
        val format = androidx.media3.common.audio.AudioProcessor
            .AudioFormat(
                48_000, 2, androidx.media3.common.C.ENCODING_PCM_16BIT,
            )
        // 0 ms: bytes pass through unchanged.
        val pass = AudioDelayProcessor()
        pass.configure(format)
        pass.flush()
        val input = java.nio.ByteBuffer.allocateDirect(8)
            .order(java.nio.ByteOrder.nativeOrder())
        input.put(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)).flip()
        pass.queueInput(input)
        val out = pass.output
        assertEquals(8, out.remaining())
        assertEquals(1, out.get(0).toInt())
        assertEquals(8, out.get(7).toInt())
        // +100 ms at 48 kHz stereo 16-bit = 4800 frames * 4 B silence.
        val delayed = AudioDelayProcessor()
        delayed.delayMs = 100L
        delayed.configure(format)
        delayed.flush()
        val input2 = java.nio.ByteBuffer.allocateDirect(4)
            .order(java.nio.ByteOrder.nativeOrder())
        input2.put(byteArrayOf(9, 9, 9, 9)).flip()
        delayed.queueInput(input2)
        assertEquals(19_200 + 4, delayed.output.remaining())
        // Non-PCM formats are declined (processor inactive).
        val encoded = AudioDelayProcessor()
        val outFormat = encoded.configure(
            androidx.media3.common.audio.AudioProcessor.AudioFormat(
                48_000, 2, androidx.media3.common.C.ENCODING_AC3,
            ),
        )
        assertEquals(
            androidx.media3.common.audio.AudioProcessor
                .AudioFormat.NOT_SET,
            outFormat,
        )
    }

    @Test
    fun castContentTypesAndWarnings() {
        assertEquals(
            "application/x-mpegURL",
            CastSupport.contentTypeFor("http://x/live.m3u8", ""),
        )
        assertEquals(
            "video/mp4",
            CastSupport.contentTypeFor("http://x/movie.mp4", "mp4"),
        )
        assertTrue(
            CastSupport.formatWarning("http://x/movie.mkv", "mkv") != null
        )
        assertTrue(
            CastSupport.formatWarning("file:///tmp/a.mp4", "mp4") != null
        )
    }

    @Test
    fun watchTogetherCryptoTopicAndSync() {
        // 12-char code (legacy 8-char codes no longer join).
        val code = "ABCD-EFGH-JKMN"
        val encrypted = WatchTogether.encrypt(code, "hello room")
        assertFalse(encrypted.contains("hello"))
        assertEquals("hello room", WatchTogether.decrypt(code, encrypted))
        assertEquals(null, WatchTogether.decrypt("WXYZ-2345-6789", encrypted))
        assertFalse(WatchTogether.topicFor(code).contains("ABCD"))
        // No speed correction: only pause / scheduled resume / hard seek.
        assertEquals(
            WatchTogether.SyncAction.PAUSE,
            WatchTogether.syncDecision(1000, true, 1000, false),
        )
        assertEquals(
            WatchTogether.SyncAction.SCHEDULED_RESUME,
            WatchTogether.syncDecision(1000, false, 1000, true),
        )
        assertEquals(
            WatchTogether.SyncAction.HARD_SEEK,
            WatchTogether.syncDecision(1000, true, 5000, true),
        )
        assertEquals(
            WatchTogether.SyncAction.NONE,
            WatchTogether.syncDecision(1000, true, 1400, true),
        )
        assertEquals(
            2500L, WatchTogether.scheduledSeekTarget(1000L, 1500L),
        )
    }

    @Test
    fun mqttFramerCoalescedAndFragmented() {
        val connack = byteArrayOf(0x20, 2, 0, 0)
        val pingresp = byteArrayOf(0xD0.toByte(), 0)
        val publish = WatchTogetherClient.mqttPublish("t/topic", "hello")
        // Coalesced: three packets in one WebSocket frame.
        val framer = MqttPacketFramer()
        val coalesced = framer.feed(connack + publish + pingresp)
        assertEquals(3, coalesced.size)
        assertTrue(coalesced[0].contentEquals(connack))
        assertTrue(coalesced[1].contentEquals(publish))
        assertTrue(coalesced[2].contentEquals(pingresp))
        // Fragmented: one packet split byte by byte.
        val framer2 = MqttPacketFramer()
        var out: List<ByteArray> = emptyList()
        for (byte in publish) {
            out = framer2.feed(byteArrayOf(byte))
        }
        assertEquals(1, out.size)
        assertTrue(out[0].contentEquals(publish))
        // Split inside the remaining-length varint (payload > 127 bytes).
        val big = WatchTogetherClient.mqttPublish(
            "t/topic", "x".repeat(300),
        )
        val framer3 = MqttPacketFramer()
        assertTrue(framer3.feed(big.copyOfRange(0, 2)).isEmpty())
        val rest = framer3.feed(big.copyOfRange(2, big.size))
        assertEquals(1, rest.size)
        assertTrue(rest[0].contentEquals(big))
        // Ping/disconnect packet bytes.
        assertTrue(
            WatchTogetherClient.mqttPingReq()
                .contentEquals(byteArrayOf(0xC0.toByte(), 0)),
        )
    }

    @Test
    fun mqttPublishQueueGatesAndCoalescesState() {
        val queue = MqttPublishQueue()
        queue.enqueue("hello", byteArrayOf(1))
        queue.enqueue("state", byteArrayOf(2))
        queue.enqueue("chat", byteArrayOf(3))
        // Newer state replaces the queued older state, order kept.
        queue.enqueue("state", byteArrayOf(4))
        assertEquals(3, queue.size())
        val drained = queue.drain()
        assertEquals(3, drained.size)
        assertEquals(1, drained[0][0].toInt())
        assertEquals(3, drained[1][0].toInt())
        assertEquals(4, drained[2][0].toInt())
        assertEquals(0, queue.size())
        assertTrue(queue.drain().isEmpty())
    }

    @Test
    fun watchTogetherMatchingAcrossServers() {
        val catalog = Catalog(
            vod = listOf(
                item("1", "EN - The Matrix 1999 4K", release = "1999-01-01"),
                item("2", "The Matrix FHD", release = "1999-01-01"),
                item("3", "The Matrix Reloaded", release = "2003-01-01"),
                item("4", "Some Other Film", release = "1999-01-01"),
            ),
        )
        val identity = WatchTogether.Identity(
            title = "Matrix, The (1999)",
            canonicalTitle = "The Matrix",
            year = 1999,
            type = "VOD",
        )
        val candidates = WatchTogether.matchCandidates(
            identity, catalog, hideAdult = false,
        )
        assertTrue(candidates.isNotEmpty())
        // FHD copy preferred over 4K duplicate.
        assertEquals("2", candidates[0].item.id)
    }

    @Test
    fun dlnaDiscoveryParsingAndSoap() {
        val response = "HTTP/1.1 200 OK\r\n" +
            "LOCATION: http://192.168.1.50:9197/dmr\r\n\r\n"
        assertEquals(
            "http://192.168.1.50:9197/dmr",
            Dlna.parseSsdpLocation(response),
        )
        val xml = """
            <root><device>
              <friendlyName>[TV] Samsung QLED</friendlyName>
              <manufacturer>Samsung Electronics</manufacturer>
              <serviceList>
                <service>
                  <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                  <controlURL>/upnp/control/AVTransport1</controlURL>
                </service>
                <service>
                  <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                  <controlURL>/upnp/control/RenderingControl1</controlURL>
                </service>
              </serviceList>
            </device></root>
        """.trimIndent()
        val device = Dlna.parseDeviceDescription(
            "http://192.168.1.50:9197/dmr", xml,
        )
        assertEquals("[TV] Samsung QLED", device?.name)
        assertEquals(
            "http://192.168.1.50:9197/upnp/control/AVTransport1",
            device?.avTransportUrl,
        )
        assertTrue(device?.renderingControlUrl?.contains("Rendering") == true)
        val didl = Dlna.didlMetadata(
            "http://server/movie.mp4", "mp4", "A & B",
            "http://img/poster.jpg",
        )
        assertTrue(didl.contains("A &amp; B"))
        assertTrue(didl.contains("albumArtURI"))
        assertEquals("1:02:03", Dlna.formatSeekTime(3_723_000L))
        assertEquals(
            3_723_000L,
            Dlna.parsePositionMs("<RelTime>1:02:03</RelTime>"),
        )
        assertEquals(42, Dlna.parseVolume("<CurrentVolume>42</CurrentVolume>"))
        assertTrue(
            Dlna.soapEnvelope("urn:x", "Play", "<InstanceID>0</InstanceID>")
                .contains("<u:Play")
        )
    }

    @Test
    fun mqttPacketShapes() {
        val connect = WatchTogetherClient.mqttConnect("client1")
        assertEquals(0x10, connect[0].toInt() and 0xFF)
        val publish = WatchTogetherClient.mqttPublish("a/b", "payload")
        assertEquals(0x30, publish[0].toInt() and 0xFF)
        val subscribe = WatchTogetherClient.mqttSubscribe(1, "a/b")
        assertEquals(0x82, subscribe[0].toInt() and 0xFF)
    }
}

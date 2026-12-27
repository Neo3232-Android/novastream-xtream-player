package com.neo.novastream

import com.neo.novastream.data.AccountInfo
import com.neo.novastream.data.BackdropArt
import com.neo.novastream.data.CanonicalId
import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.CleartextLoginRisk
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.SubtitleSearch
import com.neo.novastream.data.TmdbCast
import com.neo.novastream.data.TmdbRatings
import com.neo.novastream.data.TrailerSearch
import com.neo.novastream.data.XtreamApi
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Audit subset F: catalog/metadata/security/data logic. */
class V227AuditFTest {

    private fun item(
        id: String,
        name: String,
        canonicalId: String = "",
        type: ContentType = ContentType.VOD,
        releaseDate: String = "",
    ) = StreamItem(
        id = id, name = name, type = type,
        canonicalId = canonicalId, releaseDate = releaseDate,
    )

    // ---- first-load incremental publish ----

    @Test fun partialPublishOnlyOnFirstLoad() {
        assertTrue(XtreamApi.shouldPublishPartial(null))
        assertTrue(XtreamApi.shouldPublishPartial(Catalog()))
        assertFalse(
            XtreamApi.shouldPublishPartial(
                Catalog(vod = listOf(item("1", "Dune")))
            )
        )
        val partial = XtreamApi.partialCatalog(
            AccountInfo(status = "Active"),
            live = listOf(item("l1", "Channel", type = ContentType.LIVE)),
        )
        assertEquals(1, partial.live.size)
        assertTrue(partial.vod.isEmpty() && partial.series.isEmpty())
        // A partial is never fresh/cacheable.
        assertEquals(0L, partial.fetchedAt)
    }

    // ---- language-token dedupe: dub/sub never collapse ----

    @Test fun languageVariantKeys() {
        assertEquals(
            "dub:ar",
            CatalogQuery.languageVariantKey("Dune 2021 Arabic Dubbed FHD"),
        )
        assertEquals(
            "sub:ar",
            CatalogQuery.languageVariantKey("Dune مترجم"),
        )
        assertEquals(
            "dub:ar",
            CatalogQuery.languageVariantKey("Dune مدبلج"),
        )
        assertEquals(
            "lang:ar", CatalogQuery.languageVariantKey("AR - Dune"),
        )
        assertEquals(
            "lang:en",
            CatalogQuery.languageVariantKey("Dune English FHD"),
        )
        assertEquals("", CatalogQuery.languageVariantKey("Dune FHD"))
        assertEquals(
            "multi", CatalogQuery.languageVariantKey("Dune Multi Audio"),
        )
    }

    @Test fun dedupeKeepsDubSubAndPlainSeparate() {
        val deduped = CatalogQuery.dedupeByTitle(
            listOf(
                item("plain4k", "Dune 2021 4K"),
                item("plainFhd", "Dune 2021 FHD"),
                item("dub", "Dune 2021 Arabic Dubbed FHD"),
                item("sub", "Dune 2021 Arabic Subbed FHD"),
                item("dub4k", "Dune 2021 Arabic Dubbed 4K"),
            )
        )
        assertEquals(
            listOf("plainFhd", "dub", "sub"), deduped.map { it.id },
        )
    }

    @Test fun dedupeBareLanguageTagCollapsesWithPlainOnly() {
        val deduped = CatalogQuery.dedupeByTitle(
            listOf(
                item("en", "EN - Dune 2021 FHD"),
                item("plain", "Dune 2021 HD"),
                item("ar", "AR - Dune 2021 FHD"),
            )
        )
        // EN + plain are one entry; AR stays its own version.
        assertEquals(listOf("en", "ar"), deduped.map { it.id })
        assertTrue(
            CatalogQuery.languageVariantsCompatible("dub:", "dub:ar")
        )
        assertFalse(
            CatalogQuery.languageVariantsCompatible("dub:ar", "dub:hi")
        )
        assertFalse(
            CatalogQuery.languageVariantsCompatible("", "dub:ar")
        )
    }

    // ---- canonical ID enrichment ----

    @Test fun canonicalAliasesAndNormalize() {
        assertEquals(
            "imdb:tt1160419",
            CanonicalId.fromFields(
                mapOf("imdbId" to "tt1160419"), ContentType.VOD,
            ),
        )
        assertEquals(
            "tmdb:movie:438631",
            CanonicalId.fromFields(
                mapOf("themoviedb_id" to "438631"), ContentType.VOD,
            ),
        )
        assertEquals(
            "tmdb:tv:1396",
            CanonicalId.normalize("tmdb:1396", ContentType.SERIES),
        )
        assertEquals(
            "tmdb:1396", CanonicalId.tmdbMetaId("tmdb:tv:1396", ContentType.SERIES),
        )
        assertNull(CanonicalId.tmdbMetaId("imdb:tt0903747", ContentType.SERIES))
        assertFalse(CanonicalId.isValid("tmdb:garbage"))
        assertFalse(CanonicalId.isValid("imdb:ttXYZ"))
        assertTrue(CanonicalId.isValid("tmdb:1396"))
    }

    @Test fun enrichFromSiblingCopyUnambiguousOnly() {
        val enriched = CanonicalId.enrich(
            listOf(
                item("fhd", "Dune FHD", "imdb:tt1160419", releaseDate = "2021"),
                item("4k", "Dune 4K", releaseDate = "2021"),
                item("tmdb", "Dune HD", "tmdb:movie:438631", releaseDate = "2021"),
            )
        )
        assertEquals("imdb:tt1160419", enriched[1].canonicalId)
        // tmdb upgrades to the sibling imdb id.
        assertEquals("imdb:tt1160419", enriched[2].canonicalId)

        // Remakes: two different donor ids for one title enrich
        // nothing (year-less copy cannot tell them apart).
        val ambiguous = CanonicalId.enrich(
            listOf(
                item("a", "Dune FHD", "imdb:tt1160419", releaseDate = "2021"),
                item("b", "Dune HD", "imdb:tt0087182", releaseDate = "1984"),
                item("c", "Dune 4K"),
            )
        )
        assertEquals("", ambiguous[2].canonicalId)
    }

    // ---- Arabic-only metadata fallback ----

    @Test fun arabicMetadataQueriesAndMatching() {
        val queries = BackdropArt.metadataSearchQueries("بريكنج باد مدبلج")
        assertTrue(queries.first().contains("بريكنج"))
        assertFalse(queries.first().contains("مدبلج"))
        assertEquals(
            listOf("Breaking Bad"),
            BackdropArt.metadataSearchQueries("Breaking Bad FHD"),
        )
        assertTrue(
            BackdropArt.metadataTitleMatches("بريكنج باد", "بريكنج باد مدبلج")
        )
        assertFalse(
            BackdropArt.metadataTitleMatches("Breaking Bad", "بريكنج باد")
        )
    }

    @Test fun arabicMetaNamesMatchRatingsAndCast() {
        val search = JsonUtil.json.parseToJsonElement(
            """
            {"metas":[
              {"name":"بريكنج باد","releaseInfo":"2008",
               "imdbRating":"9.5","id":"tmdb:1396",
               "imdb_id":"tt0903747","genre":["Drama"]}
            ]}
            """.trimIndent()
        ) as JsonObject
        assertEquals(
            9.5,
            TmdbRatings.matchTmdb(search, "بريكنج باد مدبلج", 2008)!!.first,
            0.001,
        )
        assertEquals(
            "tt0903747",
            ImdbRatings.matchCinemeta(search, "بريكنج باد", 2008),
        )
        assertEquals(
            "tt0903747",
            TmdbCast.matchSearch(search, "بريكنج باد مترجم", 2008),
        )
        val metaRoot = JsonUtil.json.parseToJsonElement(
            """{"meta":{"imdbRating":"8.4","genre":["Comedy"]}}"""
        ) as JsonObject
        assertEquals(
            8.4 to listOf("Comedy"),
            TmdbRatings.parseMetaRating(metaRoot),
        )
    }

    // ---- cleartext login warning logic ----

    @Test fun cleartextWarningCoversSchemelessServers() {
        assertEquals(
            CleartextLoginRisk.PUBLIC,
            XtreamApi.cleartextLoginRisk("host.example:8080"),
        )
        assertEquals(
            CleartextLoginRisk.PUBLIC,
            XtreamApi.cleartextLoginRisk("http://host.example:8080"),
        )
        assertEquals(
            CleartextLoginRisk.NONE,
            XtreamApi.cleartextLoginRisk("https://host.example"),
        )
        assertEquals(
            CleartextLoginRisk.LOCAL_NETWORK,
            XtreamApi.cleartextLoginRisk("192.168.1.10:8080"),
        )
        assertEquals(
            CleartextLoginRisk.LOCAL_NETWORK,
            XtreamApi.cleartextLoginRisk("http://localhost:8080"),
        )
        assertEquals(
            CleartextLoginRisk.NONE,
            XtreamApi.cleartextLoginRisk(""),
        )
        assertTrue(XtreamApi.needsCleartextLoginWarning("host.example"))
        assertFalse(
            XtreamApi.needsCleartextLoginWarning("https://host.example")
        )
    }

    // ---- WebView trailer allowlist ----

    @Test fun trailerWebViewAllowlist() {
        assertTrue(
            TrailerSearch.isAllowedWebViewUrl(
                "https://www.youtube-nocookie.com/embed/5jGtUj8lE1U"
            )
        )
        assertTrue(TrailerSearch.isAllowedWebViewUrl("about:blank"))
        assertFalse(
            TrailerSearch.isAllowedWebViewUrl(
                "https://www.youtube-nocookie.com.evil.example/embed/x"
            )
        )
        assertFalse(
            TrailerSearch.isAllowedWebViewUrl(
                "http://www.youtube-nocookie.com/embed/x"
            )
        )
        assertFalse(
            TrailerSearch.isAllowedWebViewUrl("javascript:alert(1)")
        )
        assertFalse(
            TrailerSearch.isAllowedWebViewUrl(
                "https://user@www.youtube.com/watch?v=5jGtUj8lE1U"
            )
        )
        assertFalse(
            TrailerSearch.isAllowedWebViewUrl(
                "https://www.youtube.com:8443/watch?v=5jGtUj8lE1U"
            )
        )
        assertEquals(
            "https://www.youtube-nocookie.com/embed/5jGtUj8lE1U" +
                "?autoplay=1&playsinline=1&rel=0&modestbranding=1",
            TrailerSearch.webViewEmbedUrl("5jGtUj8lE1U"),
        )
        assertEquals("", TrailerSearch.webViewEmbedUrl("bad\"id"))
        // Provider trailer fields on non-YouTube hosts mint no id.
        assertEquals(
            "",
            TrailerSearch.extractVideoId(
                "https://evil.example/watch?v=5jGtUj8lE1U"
            ),
        )
        assertEquals(
            "5jGtUj8lE1U",
            TrailerSearch.extractVideoId(
                "https://www.youtube.com/watch?v=5jGtUj8lE1U&t=3"
            ),
        )
    }

    // ---- subtitle provider fallback + hash ranking ----

    @Test fun subtitleFallbackChain() {
        val attempts = SubtitleSearch.searchAttempts(
            "Breaking Bad", "ar", "tt0903747", season = 1, episode = 2,
        )
        assertEquals(2, attempts.size)
        assertTrue(attempts[0].url.contains("/by-imdb/tt0903747/season/1/episode/2"))
        assertTrue(attempts[1].url.contains("/by-title?q=Breaking%20Bad"))
        // No imdb id: title attempt only.
        assertEquals(
            1,
            SubtitleSearch.searchAttempts("Dune", "ar", null).size,
        )
    }

    @Test fun subtitleRankingHashEpisodeYear() {
        fun result(
            id: String,
            release: String,
            hash: Boolean = false,
            bytes: Long = 100,
        ) = SubtitleSearch.Result(
            id = id, language = "ar", format = "srt",
            releaseName = release, hearingImpaired = false,
            aiGenerated = false,
            downloadUrl = "https://example.com/$id.srt",
            bytes = bytes, hashMatch = hash,
        )
        val ranked = SubtitleSearch.rankResults(
            listOf(
                result("wrongEp", "Breaking.Bad.S01E03.1080p", bytes = 999),
                result("rightEp", "Breaking.Bad.S01E02.720p"),
                result("hash", "whatever", hash = true),
            ),
            title = "Breaking Bad", season = 1, episode = 2,
        )
        assertEquals(
            listOf("hash", "rightEp", "wrongEp"), ranked.map { it.id },
        )
    }

    @Test fun subtitleParseDedupesAndDropsCleartext() {
        val json = """
            {"subtitles":{"items":[
              {"id":1,"language":"ar","format":"srt",
               "release_name":"Dune.2021","bytes":100,
               "download_url":"https://example.com/a.srt"},
              {"id":2,"language":"ar","format":"srt",
               "release_name":"Dune.2021","bytes":100,
               "download_url":"https://example.com/a.srt"},
              {"id":3,"language":"ar","format":"srt",
               "release_name":"Dune.2021","bytes":100,
               "download_url":"http://example.com/b.srt"}
            ]}}
        """.trimIndent()
        val results = SubtitleSearch.parseResults(json)
        assertEquals(1, results.size)
    }

    @Test fun openSubtitlesHashKnownVector() {
        // All-zero chunks: hash is just the file size.
        val zeros = ByteArray(65_536)
        assertEquals(
            "%016x".format(131_072L),
            SubtitleSearch.openSubtitlesHash(zeros, zeros, 131_072L),
        )
        assertNull(
            SubtitleSearch.openSubtitlesHash(zeros, zeros, 1_000L)
        )
    }
}

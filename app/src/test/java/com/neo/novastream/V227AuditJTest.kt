package com.neo.novastream

import com.neo.novastream.data.CatalogDao
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.CatalogRoomStore
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.MqttPacketFramer
import com.neo.novastream.data.MqttPublishQueue
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.Taste
import com.neo.novastream.data.TasteEntry
import com.neo.novastream.data.TasteSignal
import com.neo.novastream.data.WatchTogetherRateLimiter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Audit J (v1.2.227): architecture finish. God-file splits are
 * verbatim same-package moves (Components, WatchTogether,
 * Discovery taste types) plus a delegating extract for
 * CatalogQuery person names; dead Room search/paging DAO code
 * is gone; detekt is wired from the root build with per-module
 * baselines. These tests pin the moved logic through its
 * unchanged public API and gate the split file sizes.
 */
class V227AuditJTest {

    // ------------------------------------------ CatalogQueryPeople

    @Test
    fun personDelegatorsKeepExactBehaviour() {
        assertEquals("karim", CatalogQuery.personKey("كريم"))
        assertEquals(
            CatalogQuery.personKey("Karim Abdel Aziz"),
            CatalogQuery.personKey("كريم عبد العزيز"),
        )
        assertEquals(
            listOf("Jane Doe", "John Roe"),
            CatalogQuery.parseCastNames("Jane Doe, John Roe, jane doe"),
        )
        assertEquals(0, CatalogQuery.editDistance("abc", "abc"))
        assertEquals(1, CatalogQuery.editDistance("abc", "abd"))
        assertTrue(CatalogQuery.personMatches("Jane Doe", "Jane Doe"))
        assertFalse(CatalogQuery.personMatches("Jane Doe", "John Roe"))
        assertEquals(
            CatalogQuery.personTokenKey("Doe Jane"),
            CatalogQuery.personTokenKey("Jane Doe"),
        )
    }

    // --------------------------------------------- DiscoveryTaste

    @Test
    fun tasteTypesKeepExactBehaviour() {
        val item = StreamItem(
            id = "1", name = "Film", type = ContentType.VOD,
        )
        val entries = listOf(
            TasteEntry(
                profileId = "p1", type = ContentType.VOD,
                itemId = "1", name = "Film",
                signal = TasteSignal.HIDDEN,
            ),
            TasteEntry(
                profileId = "p2", type = ContentType.VOD,
                itemId = "1", name = "Film",
                signal = TasteSignal.LIKE,
            ),
        )
        assertEquals("VOD_1", Taste.itemKey(item))
        assertEquals(setOf("VOD_1"), Taste.hiddenKeys(entries, "p1"))
        assertTrue(Taste.hiddenKeys(entries, "p2").isEmpty())
        assertTrue(
            Taste.isHidden(item, Taste.byKey(entries, "p1")),
        )
    }

    // --------------------------------- WatchTogether guard / MQTT

    @Test
    fun watchTogetherExtractsKeepExactBehaviour() {
        val limiter = WatchTogetherRateLimiter(
            burst = 2, refillPerSecond = 0.0,
        )
        assertTrue(limiter.tryAcquire(0L))
        assertTrue(limiter.tryAcquire(0L))
        assertFalse(limiter.tryAcquire(0L))

        val framer = MqttPacketFramer()
        // One complete MQTT packet: type 0x30, remaining length 2.
        val packets = framer.feed(byteArrayOf(0x30, 2, 1, 2))
        assertEquals(1, packets.size)
        assertEquals(4, packets[0].size)
        assertFalse(framer.isBroken)

        val queue = MqttPublishQueue()
        queue.enqueue("state", byteArrayOf(1), nowMs = 0L)
        queue.enqueue("state", byteArrayOf(2), nowMs = 1L)
        val drained = queue.drain(nowMs = 2L)
        // A newer queued state replaces the older one.
        assertEquals(1, drained.size)
        assertEquals(2, drained[0][0].toInt())
    }

    // ------------------------------------------- CatalogRoom dead

    @Test
    fun catalogRoomDeadSearchPagingApiIsGone() {
        val daoMethods = CatalogDao::class.java.methods
            .map { it.name }.toSet()
        for (dead in listOf(
            "searchPage", "pageCategoryRecent", "count",
            "pagingSource", "replaceCatalog",
        )) {
            assertFalse("CatalogDao.$dead must be removed",
                dead in daoMethods)
        }
        for (live in listOf(
            "page", "itemsByIds", "meta", "insertItems",
            "insertMeta", "deleteItems", "deleteMeta",
        )) {
            assertTrue("CatalogDao.$live must stay",
                live in daoMethods)
        }
        val storeMethods = CatalogRoomStore::class.java.methods
            .map { it.name }.toSet()
        assertFalse("pagingSource" in storeMethods)
        for (live in listOf(
            "save", "load", "page", "meta", "itemsByIds",
            "delete", "clear",
        )) {
            assertTrue("CatalogRoomStore.$live must stay",
                live in storeMethods)
        }
    }

    // --------------------------------- split sizes + detekt wiring

    // Unit tests run from :app, so File("build.gradle.kts")
    // would find app/build.gradle.kts; repo-root paths must
    // resolve via ../ first.
    private fun repoFile(path: String): File? = listOf(
        File("../$path"), File(path),
    ).firstOrNull { it.isFile }

    @Test
    fun splitFilesStayUnderGodFileSize() {
        // Skips in source-only checkouts where paths differ;
        // in CI the unit-test working dir is the app module.
        val caps = mapOf(
            "ui/src/main/java/com/neo/novastream/ui/" +
                "Components.kt" to 600,
            "ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsSurfaces.kt" to 1_200,
            "ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsCards.kt" to 1_000,
            "data/src/main/java/com/neo/novastream/data/" +
                "WatchTogether.kt" to 1_100,
            "data/src/main/java/com/neo/novastream/data/" +
                "WatchTogetherSession.kt" to 900,
            "data/src/main/java/com/neo/novastream/data/" +
                "CatalogQueryPeople.kt" to 300,
            "data/src/main/java/com/neo/novastream/data/" +
                "DiscoveryTaste.kt" to 350,
            "data/src/main/java/com/neo/novastream/data/" +
                "CatalogRoom.kt" to 400,
        )
        for ((path, cap) in caps) {
            val file = repoFile(path) ?: continue
            val lines = file.bufferedReader()
                .useLines { it.count() }
            assertTrue("$path regrew to $lines lines (cap $cap)",
                lines <= cap)
        }
    }

    @Test
    fun detektWiringPresent() {
        val catalog = repoFile("gradle/libs.versions.toml")
            ?: return
        assertTrue(catalog.readText().contains("dev.detekt"))
        val root = repoFile("build.gradle.kts") ?: return
        val rootText = root.readText()
        assertTrue(rootText.contains("libs.plugins.detekt"))
        assertTrue(rootText.contains("config/detekt/detekt.yml"))
        assertTrue(rootText.contains("baseline-"))
        val config = repoFile("config/detekt/detekt.yml")
        assertTrue("detekt.yml missing", config != null)
    }
}

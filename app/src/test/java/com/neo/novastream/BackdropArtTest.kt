package com.neo.novastream

import com.neo.novastream.data.BackdropArt
import com.neo.novastream.data.JsonUtil
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v1.2.25: wide backdrop fallback, no hero bars / black hero. */
class BackdropArtTest {

    private val search = JsonUtil.json.parseToJsonElement(
        """
        {"metas":[
          {"name":"Insidious","releaseInfo":"2011",
           "background":"https://image.tmdb.org/t/p/original/abc.jpg",
           "poster":"https://image.tmdb.org/t/p/w500/def.jpg"},
          {"name":"Insidious","releaseInfo":"2023",
           "background":"https://image.tmdb.org/t/p/original/xyz.jpg",
           "poster":"https://image.tmdb.org/t/p/w500/xyz.jpg"}
        ]}
        """.trimIndent()
    ) as JsonObject

    @Test
    fun `matches exact title year and downscales backdrop`() {
        val art = BackdropArt.matchArt(search, "Insidious 2010", 2011)!!
        assertEquals("https://image.tmdb.org/t/p/w1280/abc.jpg", art.backdrop)
        assertEquals("https://image.tmdb.org/t/p/w500/def.jpg", art.poster)
    }

    @Test
    fun `no match for wrong year`() {
        assertNull(BackdropArt.matchArt(search, "Insidious", 1999))
    }
}

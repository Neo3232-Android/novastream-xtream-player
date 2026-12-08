package com.neo.novastream

import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.PersonPhoto
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.6: actor photos for real. Root cause was Coil's default OkHttp
 * UA getting 403 from Wikimedia; resolution now also verifies each
 * candidate and falls back across independent sources. URLs below are
 * the exact live-verified P18 files for the people Mohammed screenshotted.
 */
class PersonPhotoSourcesTest {

    @Test
    fun `commons original url uses md5 path for verified people`() {
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/3/33/Hasan_PoorShirazi.jpg",
            PersonPhoto.commonsOriginalUrl("Hasan PoorShirazi.jpg"),
        )
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/7/7b/Hamed_Behdad_2019.jpg",
            PersonPhoto.commonsOriginalUrl("Hamed Behdad 2019.jpg"),
        )
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/f/f6/" +
                "Leila_Hatami_20190204_03_(cropped).jpg",
            PersonPhoto.commonsOriginalUrl("Leila Hatami 20190204 03 (cropped).jpg"),
        )
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/8/86/" +
                "Oktay_Baraheni_-_IFFR_2024.jpg",
            PersonPhoto.commonsOriginalUrl("Oktay Baraheni - IFFR 2024.jpg"),
        )
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/4/45/Chris_Evans_Red_2024.jpg",
            PersonPhoto.commonsOriginalUrl("Chris Evans Red 2024.jpg"),
        )
    }

    @Test
    fun `identity candidates try direct original before special filepath`() {
        val candidates = PersonPhoto.PersonIdentity("Q255510", "Leila Hatami x.jpg")
            .candidates()
        assertEquals(2, candidates.size)
        assertTrue(candidates[0].startsWith("https://upload.wikimedia.org/"))
        assertTrue(candidates[1].contains("Special:FilePath"))
        assertTrue(PersonPhoto.PersonIdentity("Q1", "").candidates().isEmpty())
    }

    @Test
    fun `pageimages parser returns thumbnail and skips missing`() {
        val root = JsonUtil.json.parseToJsonElement(
            """{"query":{"pages":{"123":{"title":"Leila Hatami","thumbnail":
              {"source":"https://upload.wikimedia.org/thumb.jpg"}}}}}"""
        ) as JsonObject
        assertEquals("https://upload.wikimedia.org/thumb.jpg", PersonPhoto.parsePageImage(root))
        val missing = JsonUtil.json.parseToJsonElement(
            """{"query":{"pages":{"-1":{"title":"Nobody","missing":""}}}}"""
        ) as JsonObject
        assertEquals("", PersonPhoto.parsePageImage(missing))
    }

    @Test
    fun `openverse parser requires name tokens in title`() {
        val root = JsonUtil.json.parseToJsonElement(
            """{"results":[
              {"title":"Some other person","thumbnail":"https://api.openverse.org/x/thumb/","mature":false},
              {"title":"Leila Hatami Cannes 2014 2","thumbnail":"https://api.openverse.org/y/thumb/","mature":false}
            ]}"""
        ) as JsonObject
        assertEquals(
            "https://api.openverse.org/y/thumb/",
            PersonPhoto.parseOpenverse(root, "Leila Hatami"),
        )
        assertEquals("", PersonPhoto.parseOpenverse(root, "Chris Evans"))
    }
}

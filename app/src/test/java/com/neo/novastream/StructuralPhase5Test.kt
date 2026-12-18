package com.neo.novastream

import com.neo.novastream.data.BackupData
import com.neo.novastream.data.BackupLimits
import com.neo.novastream.data.BoundedBody
import com.neo.novastream.data.PinSecurity
import com.neo.novastream.data.Profile
import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Base64

class StructuralPhase5Test {
    @Test fun boundedBodyReadsWithinCap() {
        val body = "hello".toResponseBody("text/plain".toMediaType())
        assertEquals("hello", BoundedBody.readString(body, 100))
        assertNull(BoundedBody.readString(null, 100))
    }

    @Test fun boundedBodyRejectsOverCap() {
        val body = "x".repeat(10_000)
            .toResponseBody("text/plain".toMediaType())
        assertThrows(IOException::class.java) {
            BoundedBody.readString(body, 1_000)
        }
    }

    @Test fun boundedBodyHonoursCancellation() {
        val body = "x".repeat(10_000)
            .toResponseBody("text/plain".toMediaType())
        assertThrows(CancellationException::class.java) {
            BoundedBody.readString(body, 100_000) { false }
        }
    }

    @Test fun pinBoundsRejectDosHashes() {
        val enc = Base64.getEncoder()
        val salt = enc.encodeToString(ByteArray(16))
        val hash = enc.encodeToString(ByteArray(32))
        // Absurd iteration count in a tampered stored hash.
        assertFalse(
            PinSecurity.verify(
                "1234",
                "pbkdf2:v1:999999999:$salt:$hash",
                "novastream",
            ),
        )
        // Oversized salt.
        val bigSalt = enc.encodeToString(ByteArray(10_000))
        assertFalse(
            PinSecurity.verify(
                "1234",
                "pbkdf2:v1:120000:$bigSalt:$hash",
                "novastream",
            ),
        )
        // Over-long PIN input never hashes/verifies.
        assertFalse(PinSecurity.confirmMatches("1".repeat(65), "1".repeat(65)))
        assertTrue(PinSecurity.confirmMatches("1234", "1234"))
        val good = PinSecurity.hashPin("1234")
        assertTrue(PinSecurity.verify("1234", good, "novastream"))
    }

    @Test fun backupLimitsRejectCraftedLists() {
        assertNull(BackupLimits.validate(BackupData()))
        val manyProfiles = BackupData(
            profiles = (1..101).map { Profile(id = "$it", name = "p$it") },
        )
        assertTrue(BackupLimits.validate(manyProfiles) != null)
        val manySearch = BackupData(
            searchHistory = (1..1_001).map { "q$it" },
        )
        assertTrue(BackupLimits.validate(manySearch) != null)
    }
}

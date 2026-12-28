package com.neo.novastream

import com.neo.novastream.data.Diagnostics
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Always-on local crash recorder (Mohammed approved
 *  2026-12-28): exact reason/code lines, private details
 *  removed before saving, newest only, explicit delete. */
class CrashRecorderTest {

    private fun sampleError(): Throwable {
        val cause = IllegalStateException(
            "failed http://panel.example.top/live/bob99/hunter2/1.ts " +
                "password=<redacted> user@example.com 192.168.1.5",
        )
        return RuntimeException(
            "boom token=<redacted> title=Avengers Doomsday",
            cause,
        )
    }

    @Test fun reportHasMetadataReasonAndCodeLinesRedacted() {
        val text = Diagnostics.formatCrashReport(
            error = sampleError(),
            threadName = "main",
            atMs = 1_767_000_000_000L,
            appVersion = "1.2.350 (365)",
            deviceModel = "realme GT 6",
            androidVersion = "16 (API 36)",
        )
        assertTrue(text.startsWith("Streamora crash report"))
        assertTrue(text.contains("App version: 1.2.350 (365)"))
        assertTrue(text.contains("Crash time: "))
        assertTrue(text.contains("Phone: realme GT 6"))
        assertTrue(text.contains("Android: 16 (API 36)"))
        assertTrue(text.contains("java.lang.RuntimeException"))
        assertTrue(text.contains("Caused by:"))
        assertTrue(text.contains("java.lang.IllegalStateException"))
        assertTrue(text.contains("CrashRecorderTest"))
        assertTrue(text.contains("****"))
        for (secret in listOf(
            "bob99", "hunter2", "example.top", "example.com",
            "192.168", "abc123", "secret123", "Avengers",
            "Doomsday",
        )) {
            assertFalse(secret, text.contains(secret))
        }
        assertTrue(text.contains("Nothing was sent automatically"))
    }

    @Test fun newestReportOnlyAndDeleteRemovesIt() {
        val dir = Files.createTempDirectory("crash-recorder").toFile()
        try {
            val file = File(dir, "diagnostics-last-crash.txt")
            Diagnostics.writeCrashReport(
                file, "Streamora crash report\nold",
            )
            Diagnostics.writeCrashReport(
                file, "Streamora crash report\nnewest",
            )
            val read = Diagnostics.readCrashReport(
                file, System.currentTimeMillis(),
            )
            assertEquals("Streamora crash report\nnewest", read)
            assertTrue(file.delete())
            assertNull(
                Diagnostics.readCrashReport(
                    file, System.currentTimeMillis(),
                ),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun oldWeakFormatAndExpiredReportAreIgnored() {
        val dir = Files.createTempDirectory("crash-recorder").toFile()
        try {
            val file = File(dir, "diagnostics-last-crash.txt")
            file.writeText("Streamora diagnostics\nexception only")
            assertNull(
                Diagnostics.readCrashReport(
                    file, System.currentTimeMillis(),
                ),
            )
            Diagnostics.writeCrashReport(
                file, "Streamora crash report\nsaved",
            )
            val expiredAt = file.lastModified() +
                8L * 24 * 60 * 60 * 1000
            assertNull(Diagnostics.readCrashReport(file, expiredAt))
            assertFalse(file.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun reportIsBounded() {
        val error = RuntimeException("x".repeat(50_000))
        error.stackTrace = Array(500) {
            StackTraceElement(
                "com.example.VeryLongClassName$it",
                "method$it", "File$it.kt", it,
            )
        }
        val text = Diagnostics.formatCrashReport(
            error, "main", 0L, "1", "phone", "16",
        )
        assertTrue(text.length <= 16_000)
    }

    @Test fun savedReportReadKeepsClassFramesAndPhone() {
        // v1.2.351 report: whole-text re-redaction hid the
        // exception class, first frame, label and phone make.
        val error = ArrayIndexOutOfBoundsException(
            "length=2; index=2 password=<redacted>",
        )
        error.stackTrace = arrayOf(
            StackTraceElement(
                "com.neo.novastream.ui.effects.AmbientEffectKt",
                "drawAmbientShader", "AmbientEffect.kt", 396,
            ),
        )
        val dir = Files.createTempDirectory("crash-read").toFile()
        try {
            val file = File(dir, "diagnostics-last-crash.txt")
            Diagnostics.writeCrashReport(
                file,
                Diagnostics.formatCrashReport(
                    error, "main", 1_767_000_000_000L,
                    "1.2.351 (366)", "realme RMX3851",
                    "17 (API 37)",
                ),
            )
            val read = Diagnostics.readCrashReport(
                file, System.currentTimeMillis(),
            )!!
            assertTrue(read.contains("Phone: realme RMX3851"))
            assertTrue(
                read.contains("Crash reason and code lines:"),
            )
            assertTrue(
                read.contains(
                    "java.lang.ArrayIndexOutOfBoundsException",
                ),
            )
            assertTrue(read.contains("length=2; index=2"))
            assertTrue(read.contains("AmbientEffect.kt:396"))
            assertFalse(read.contains("hunter2"))
            assertFalse(read.contains("*****:"))
        } finally {
            dir.deleteRecursively()
        }
    }
}

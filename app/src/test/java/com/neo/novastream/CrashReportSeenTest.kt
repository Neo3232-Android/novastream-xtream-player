package com.neo.novastream

import com.neo.novastream.data.Diagnostics
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mohammed 2026-12-29: crash sheet appeared every open.
 *  Not now/Share/Copy mark seen; report stays in Settings
 *  until Delete; a new crash is unseen again. */
class CrashReportSeenTest {
    private fun report(tag: String) =
        Diagnostics.CRASH_HEADER + "\nApp version: 1.2.351 (366)\n" +
            "Crash time: 2026-12-28T22:59:30Z\nPhone: test\n" +
            "Android: 17 (API 37)\nThread: main\n\n" +
            "Crash reason and code lines:\n" +
            "java.lang.ArrayIndexOutOfBoundsException: $tag\n" +
            "    at a.b(c.kt:1)\n\n" +
            "Not included: password, username, server address, " +
            "watched titles, history, pairing codes.\n" +
            "Saved on this phone only. Nothing was sent automatically."

    @Test
    fun `seen report never shows sheet again but stays readable`() {
        val dir = Files.createTempDirectory("crash-seen").toFile()
        try {
            val file = File(dir, "diagnostics-last-crash.txt")
            Diagnostics.writeCrashReport(file, report("length=2; index=2"))
            val now = System.currentTimeMillis()
            assertNotNull(Diagnostics.unseenCrashReport(file, now))
            Diagnostics.markCrashReportSeen(file)
            assertNull(Diagnostics.unseenCrashReport(file, now))
            // Settings Diagnostics still reads it.
            assertNotNull(Diagnostics.readCrashReport(file, now))
            assertTrue(
                Diagnostics.readCrashReport(file, now)!!
                    .contains("length=2; index=2"),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `new crash replaces seen report and is unseen`() {
        val dir = Files.createTempDirectory("crash-seen-new").toFile()
        try {
            val file = File(dir, "diagnostics-last-crash.txt")
            Diagnostics.writeCrashReport(file, report("first"))
            Diagnostics.markCrashReportSeen(file)
            val now = System.currentTimeMillis()
            assertNull(Diagnostics.unseenCrashReport(file, now))
            Diagnostics.writeCrashReport(file, report("second crash"))
            val unseen = Diagnostics.unseenCrashReport(file, now)
            assertNotNull(unseen)
            assertTrue(unseen!!.contains("second crash"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `existing report without marker shows at most once`() {
        val dir = Files.createTempDirectory("crash-seen-existing").toFile()
        try {
            val file = File(dir, "diagnostics-last-crash.txt")
            file.writeText(report("existing v1.2.351"))
            val now = System.currentTimeMillis()
            assertNotNull(Diagnostics.unseenCrashReport(file, now))
            Diagnostics.markCrashReportSeen(file)
            assertNull(Diagnostics.unseenCrashReport(file, now))
            assertEquals(
                true,
                Diagnostics.seenFile(file).exists(),
            )
        } finally {
            dir.deleteRecursively()
        }
    }
}

package com.neo.novastream

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.239: GT 6 verdict — 237->238 still installed
 * silently, no Android "Installing..." screen. Cause:
 * UPDATE_PACKAGES_WITHOUT_USER_ACTION (v1.2.234) +
 * installer-of-record let ColorOS complete the session
 * with no pending-user-action despite
 * USER_ACTION_REQUIRED. Classic ACTION_VIEW installer
 * over a MediaStore Downloads copy restores Mohammed's
 * flow without the FileProvider-through-process hang.
 * These guards pin that regression shut.
 */
class V239ClassicInstallerTest {

    private fun source(path: String): String {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val f = File(dir, path)
            if (f.exists()) return f.readText()
            dir = dir.parentFile
        }
        error("not found: $path")
    }

    @Test
    fun silentInstallPermissionIsGone() {
        val manifest = source("app/src/main/AndroidManifest.xml")
        assertFalse(
            manifest.contains(
                "<uses-permission android:name=" +
                    "\"android.permission." +
                    "UPDATE_PACKAGES_WITHOUT_USER_ACTION\"",
            ),
        )
        assertTrue(
            manifest.contains("REQUEST_INSTALL_PACKAGES"),
        )
    }

    @Test
    fun classicActionViewOverMediaStoreDownloads() {
        val updater = source(
            "data/src/main/java/com/neo/novastream/" +
                "data/Updater.kt",
        )
        assertTrue(updater.contains("Intent.ACTION_VIEW"))
        assertTrue(
            updater.contains(
                "MediaStore.Downloads.EXTERNAL_CONTENT_URI",
            ),
        )
        assertTrue(
            updater.contains(
                "FLAG_GRANT_READ_URI_PERMISSION",
            ),
        )
        assertFalse(updater.contains("session.commit"))
        assertFalse(
            updater.contains("USER_ACTION_NOT_REQUIRED"),
        )
    }
}

package com.neo.novastream

import com.neo.novastream.data.Updater
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.230: session installer archive gate + no FileProvider. */
class V230InstallerSessionTest {
    private val cert = setOf("18b189fe")

    @Test
    fun newerSamePackageSameKeyInstalls() {
        assertTrue(
            Updater.archiveInstallable(
                "com.neo.novastream", "com.neo.novastream",
                234, 233, cert, cert,
            ),
        )
    }

    @Test
    fun downgradeWrongPackageWrongKeyRejected() {
        assertFalse(
            Updater.archiveInstallable(
                "com.neo.novastream", "com.neo.novastream",
                233, 233, cert, cert,
            ),
        )
        assertFalse(
            Updater.archiveInstallable(
                "com.evil", "com.neo.novastream",
                234, 233, cert, cert,
            ),
        )
        assertFalse(
            Updater.archiveInstallable(
                "com.neo.novastream", "com.neo.novastream",
                234, 233, setOf("deadbeef"), cert,
            ),
        )
        assertFalse(
            Updater.archiveInstallable(
                "com.neo.novastream", "com.neo.novastream",
                234, 233, emptySet(), cert,
            ),
        )
    }

    @Test
    fun installerUsesSessionNotOwnFileProvider() {
        val src = File(
            "../data/src/main/java/com/neo/novastream/data/Updater.kt",
        ).takeIf { it.exists() } ?: File(
            "data/src/main/java/com/neo/novastream/data/Updater.kt",
        )
        val text = src.readText()
        assertTrue(text.contains("PackageInstaller.SessionParams"))
        assertTrue(text.contains("session.fsync(out)"))
        assertFalse(text.contains("FileProvider.getUriForFile"))
    }
}

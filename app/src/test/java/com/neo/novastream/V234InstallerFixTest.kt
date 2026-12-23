package com.neo.novastream

import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import com.neo.novastream.data.InstallStatusPolicy
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.234: GT 6 231 -> 232 installed with no installing
 * screen, a generic error and a process kill that looked
 * like a crash. Behavioral policy tests, not source text.
 */
class V234InstallerFixTest {

    @Test
    fun sealedSessionIsNeverAbandonedWhileInstalling() {
        assertFalse(InstallStatusPolicy.shouldAbandon(true, 0))
        assertFalse(
            InstallStatusPolicy.shouldAbandon(
                true, InstallStatusPolicy.STALE_SEALED_MS,
            ),
        )
        assertTrue(InstallStatusPolicy.shouldAbandon(false, 0))
        assertTrue(
            InstallStatusPolicy.shouldAbandon(
                true, InstallStatusPolicy.STALE_SEALED_MS + 1,
            ),
        )
    }

    @Test
    fun archiveFlagsReadBothCertSources() {
        val modern = InstallStatusPolicy.archiveFlags(35)
        assertTrue(
            modern and
                PackageManager.GET_SIGNING_CERTIFICATES != 0,
        )
        @Suppress("DEPRECATION")
        assertTrue(modern and PackageManager.GET_SIGNATURES != 0)
        @Suppress("DEPRECATION")
        assertEquals(
            PackageManager.GET_SIGNATURES,
            InstallStatusPolicy.archiveFlags(27),
        )
    }

    @Test
    fun systemInstallerConfirmationRequiredFromApi31() {
        assertNull(InstallStatusPolicy.requireUserAction(30))
        assertEquals(
            PackageInstaller.SessionParams
                .USER_ACTION_REQUIRED,
            InstallStatusPolicy.requireUserAction(31),
        )
        assertEquals(
            PackageInstaller.SessionParams
                .USER_ACTION_REQUIRED,
            InstallStatusPolicy.requireUserAction(36),
        )
    }

    @Test
    fun failureMessagesAreSpecificNotGeneric() {
        assertEquals(
            "Updated to v1.2.234",
            InstallStatusPolicy.messageFor(
                PackageInstaller.STATUS_SUCCESS, null, "1.2.234",
            ),
        )
        assertEquals(
            "Confirm the update to finish installing",
            InstallStatusPolicy.messageFor(
                PackageInstaller.STATUS_PENDING_USER_ACTION,
                null, "1.2.234",
            ),
        )
        assertEquals(
            "Update cancelled before it finished",
            InstallStatusPolicy.messageFor(
                PackageInstaller.STATUS_FAILURE_ABORTED,
                "Session abandoned", "1.2.234",
            ),
        )
        assertTrue(
            InstallStatusPolicy.messageFor(
                PackageInstaller.STATUS_FAILURE_INVALID,
                "INSTALL_PARSE_FAILED", "1.2.234",
            ).contains("INSTALL_PARSE_FAILED"),
        )
        assertTrue(
            InstallStatusPolicy.isFailure(
                PackageInstaller.STATUS_FAILURE_STORAGE,
            ),
        )
        assertFalse(
            InstallStatusPolicy.isFailure(
                PackageInstaller.STATUS_PENDING_USER_ACTION,
            ),
        )
    }

    @Test
    fun manifestDeclaresSilentSelfUpdatePermission() {
        val manifest = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        ).first { it.exists() }.readText()
        assertTrue(
            manifest.contains(
                "UPDATE_PACKAGES_WITHOUT_USER_ACTION",
            ),
        )
        assertTrue(manifest.contains("REQUEST_INSTALL_PACKAGES"))
    }
}

package com.neo.novastream

import androidx.media3.common.PlaybackException
import com.neo.novastream.player.PlaybackRecovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One title's chosen copy fails while other titles (and other
 * versions of the same title) play: recovery must try another
 * version / container of the same title instead of retrying
 * the broken copy in a loop. Bounded, resume-preserving (the
 * player loads every target at the recovery resume point),
 * and the no-alternate/live step lists are unchanged.
 */
class AlternateVersionRecoveryTest {

    private val primary =
        "http://srv.example:8080/movie/user/pass/100.mkv"
    private val versionHd =
        "http://srv.example:8080/movie/user/pass/101.mkv"
    private val version4k =
        "http://srv.example:8080/movie/user/pass/102.mkv"
    private val backup =
        "http://backup.example:8080/movie/user/pass/100.mkv"

    // ---- Step ordering ----

    @Test fun transientFailureRetriesChosenCopyOnceThenAlternates() {
        assertEquals(
            listOf(
                PlaybackRecovery.Action.RETRY_SAME,
                PlaybackRecovery.Action.TRY_ALTERNATE,
                PlaybackRecovery.Action.TRY_ALTERNATE,
                PlaybackRecovery.Action.TRY_BACKUP,
            ),
            PlaybackRecovery.steps(
                canFlipFormat = false, hasBackup = true,
                alternateCount = 2,
            ),
        )
        assertEquals(
            PlaybackRecovery.Action.GIVE_UP,
            PlaybackRecovery.nextAction(
                4, canFlipFormat = false, hasBackup = true,
                alternateCount = 2,
            ),
        )
    }

    @Test fun definitiveFailureSkipsRetrySameEntirely() {
        // The reported loop: no retry of the broken copy at all.
        assertEquals(
            listOf(
                PlaybackRecovery.Action.TRY_ALTERNATE,
                PlaybackRecovery.Action.TRY_ALTERNATE,
            ),
            PlaybackRecovery.steps(
                canFlipFormat = false, hasBackup = false,
                alternateCount = 2, skipRetrySame = true,
            ),
        )
        // No alternate and no backup: give up and show the real
        // error instead of looping the same failing URL.
        assertEquals(
            emptyList<PlaybackRecovery.Action>(),
            PlaybackRecovery.steps(
                canFlipFormat = false, hasBackup = false,
                alternateCount = 0, skipRetrySame = true,
            ),
        )
        assertEquals(
            listOf(PlaybackRecovery.Action.TRY_BACKUP),
            PlaybackRecovery.steps(
                canFlipFormat = false, hasBackup = true,
                alternateCount = 0, skipRetrySame = true,
            ),
        )
    }

    @Test fun noAlternateAndLiveStepsAreUnchanged() {
        assertEquals(
            listOf(
                PlaybackRecovery.Action.RETRY_SAME,
                PlaybackRecovery.Action.RETRY_SAME,
                PlaybackRecovery.Action.RETRY_SAME,
            ),
            PlaybackRecovery.steps(
                canFlipFormat = false, hasBackup = false,
            ),
        )
        assertEquals(
            listOf(
                PlaybackRecovery.Action.RETRY_SAME,
                PlaybackRecovery.Action.RETRY_SAME,
                PlaybackRecovery.Action.TRY_BACKUP,
            ),
            PlaybackRecovery.steps(
                canFlipFormat = false, hasBackup = true,
            ),
        )
        // Live ignores alternates: flip/backup exactly as before.
        assertEquals(
            listOf(
                PlaybackRecovery.Action.RETRY_SAME,
                PlaybackRecovery.Action.FLIP_FORMAT,
                PlaybackRecovery.Action.TRY_BACKUP,
                PlaybackRecovery.Action.FLIP_FORMAT,
            ),
            PlaybackRecovery.steps(
                canFlipFormat = true, hasBackup = true,
                alternateCount = 3, skipRetrySame = true,
            ),
        )
    }

    @Test fun alternateAttemptsAreCapped() {
        val steps = PlaybackRecovery.steps(
            canFlipFormat = false, hasBackup = false,
            alternateCount = 99, skipRetrySame = true,
        )
        assertEquals(
            PlaybackRecovery.MAX_ALTERNATE_TARGETS, steps.size,
        )
        assertTrue(
            steps.all {
                it == PlaybackRecovery.Action.TRY_ALTERNATE
            },
        )
    }

    // ---- Definitive-copy classification ----

    @Test fun onlyCopyProvingErrorsAreDefinitive() {
        assertTrue(
            PlaybackRecovery.isDefinitiveCopyError(
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 404,
            ),
        )
        assertTrue(
            PlaybackRecovery.isDefinitiveCopyError(
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            ),
        )
        assertTrue(
            PlaybackRecovery.isDefinitiveCopyError(
                PlaybackException
                    .ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            ),
        )
        assertTrue(
            PlaybackRecovery.isDefinitiveCopyError(
                PlaybackException
                    .ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            ),
        )
        // Transient / account / device failures keep the retry.
        assertFalse(
            PlaybackRecovery.isDefinitiveCopyError(
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 403,
            ),
        )
        assertFalse(
            PlaybackRecovery.isDefinitiveCopyError(
                PlaybackException
                    .ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            ),
        )
        assertFalse(
            PlaybackRecovery.isDefinitiveCopyError(
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            ),
        )
        assertFalse(
            PlaybackRecovery.isDefinitiveCopyError(
                PlaybackException.ERROR_CODE_UNSPECIFIED, 500,
            ),
        )
    }

    // ---- Container swap ----

    @Test fun containerSwapOnlyRewritesMovieAndSeriesPaths() {
        assertEquals(
            listOf(
                "http://srv.example:8080/movie/user/pass/100.mp4",
                "http://srv.example:8080/movie/user/pass/100.ts",
            ),
            PlaybackRecovery.containerSwaps(primary),
        )
        assertEquals(
            listOf(
                "http://srv.example/series/user/pass/9.mkv?x=1",
                "http://srv.example/series/user/pass/9.ts?x=1",
            ),
            PlaybackRecovery.containerSwaps(
                "http://srv.example/series/user/pass/9.mp4?x=1",
            ),
        )
        // No extension catalogued: append common containers.
        assertEquals(
            listOf(
                "http://srv.example/movie/user/pass/100.mkv",
                "http://srv.example/movie/user/pass/100.mp4",
            ),
            PlaybackRecovery.containerSwaps(
                "http://srv.example/movie/user/pass/100",
            ),
        )
        // Live, direct and local URLs are never rewritten.
        assertTrue(
            PlaybackRecovery.containerSwaps(
                "http://srv.example/live/user/pass/1.mkv",
            ).isEmpty(),
        )
        assertTrue(
            PlaybackRecovery.containerSwaps(
                "https://cdn.example/files/title.mkv",
            ).isEmpty(),
        )
        assertTrue(
            PlaybackRecovery.containerSwaps(
                "file:///data/movie/title.mkv",
            ).isEmpty(),
        )
    }

    // ---- Alternate target ordering ----

    @Test fun alternateTargetsInterleaveVersionAndContainerSwap() {
        // Next version first, then this copy in another
        // container, then the remaining versions.
        assertEquals(
            listOf(
                versionHd,
                "http://srv.example:8080/movie/user/pass/100.mp4",
                version4k,
                "http://srv.example:8080/movie/user/pass/100.ts",
            ),
            PlaybackRecovery.alternateTargets(
                primary, backup, listOf(versionHd, version4k),
            ),
        )
    }

    @Test fun alternateTargetsExcludePrimaryBackupAndDuplicates() {
        assertEquals(
            listOf(
                versionHd,
                "http://srv.example:8080/movie/user/pass/100.mp4",
                "http://srv.example:8080/movie/user/pass/100.ts",
            ),
            PlaybackRecovery.alternateTargets(
                primary, backup,
                listOf(primary, backup, versionHd, versionHd, ""),
            ),
        )
        // Single-copy title: container swap is the only
        // alternate, so a wrong catalogued ext still recovers.
        assertEquals(
            listOf(
                "http://srv.example:8080/movie/user/pass/100.mp4",
                "http://srv.example:8080/movie/user/pass/100.ts",
            ),
            PlaybackRecovery.alternateTargets(
                primary, "", emptyList(),
            ),
        )
        // Direct/local playback gets no invented alternates.
        assertTrue(
            PlaybackRecovery.alternateTargets(
                "file:///data/title.mkv", "", emptyList(),
            ).isEmpty(),
        )
    }
}

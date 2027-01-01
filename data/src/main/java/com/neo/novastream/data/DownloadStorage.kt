package com.neo.novastream.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * Download storage (Batch D): app folder vs the user's SAF folder,
 * free-space checks, totals and orphan cleanup planning.
 *
 * Framework DocumentsContract only — no new dependency (the
 * dependency lockfiles stay valid). Downloads always land in the
 * app folder first (segmented resume needs a real file with
 * random access); when a SAF folder is chosen the FINISHED file
 * is copied there and the app copy deleted, and the entry's
 * storageUri points at the document. Playback/share/delete then
 * use that URI, so the file is visible to other apps and
 * survives an uninstall.
 */
object DownloadStorage {

    /** Keep this much headroom beyond the file itself. */
    const val SPACE_MARGIN_BYTES: Long = 32L * 1024 * 1024

    /** Orphans younger than this are never swept: a download that
     *  just finished (entry save still in flight) must not be
     *  mistaken for junk. */
    const val ORPHAN_GRACE_MS: Long = 24L * 60 * 60 * 1000

    fun appDir(context: Context): File? =
        context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)

    fun appFile(context: Context, fileName: String): File? =
        appDir(context)?.let { File(it, File(fileName).name) }

    /**
     * Every app-folder name one download owns (Phase 5): the
     * finished file plus primary/fallback parts, their metas
     * and meta temp files, the finalize backup (.old) and
     * staging (.new). Delete/orphan/reservation paths must all
     * use this one list — several used to omit the .fb.part
     * fallback variant and .old, leaking gigabytes and letting
     * a new download reuse a name with a stale fallback part.
     * Pure + unit-tested.
     */
    fun ownedFileNames(fileName: String): List<String> {
        val base = File(fileName).name
        return listOf(
            base,
            "$base.part", "$base.part.meta", "$base.part.meta.tmp",
            "$base.fb.part", "$base.fb.part.meta",
            "$base.fb.part.meta.tmp",
            "$base.old", "$base.new",
        )
    }

    /**
     * Legacy system-DownloadManager completeness (Phase 5):
     * status alone and size alone both lie — a login/block
     * HTML page downloads "successfully" at full size, and a
     * truncated file can sit beside a successful record.
     * Playable only when the head is not HTML, a present DM
     * record says successful with downloaded == total, and
     * the file length exactly matches a known expected size
     * (DM total, else the entry's recorded size when the DM
     * record is gone). Unknown expected size = not proven;
     * Retry re-downloads in-app instead of playing junk.
     * Pure + unit-tested.
     */
    fun legacyDownloadComplete(
        statusSuccessful: Boolean?,
        totalBytes: Long,
        downloadedBytes: Long,
        fileBytes: Long,
        knownSizeBytes: Long,
        headLooksHtml: Boolean,
    ): Boolean {
        if (headLooksHtml || fileBytes <= 0L) return false
        if (statusSuccessful == false) return false
        if (totalBytes > 0 && downloadedBytes > 0 &&
            downloadedBytes != totalBytes
        ) {
            return false
        }
        val expected = when {
            totalBytes > 0 -> totalBytes
            knownSizeBytes > 0 -> knownSizeBytes
            else -> return false
        }
        return fileBytes == expected
    }

    /** Usable bytes on the app-folder volume (-1 = unknown). */
    fun freeBytes(context: Context): Long = runCatching {
        appDir(context)?.usableSpace ?: -1L
    }.getOrDefault(-1L)

    /**
     * True when [neededBytes] provably fits in [usableBytes]
     * (with margin). Unknown sizes/space never block: the
     * download proceeds and fails honestly if the disk fills.
     * Pure + unit-tested.
     */
    fun hasEnoughSpace(usableBytes: Long, neededBytes: Long): Boolean {
        if (usableBytes < 0 || neededBytes <= 0) return true
        return usableBytes >= neededBytes + SPACE_MARGIN_BYTES
    }

    /**
     * User storage cap (audit v1.2.226 overshoot): the start-time
     * check only compared finished bytes, so one large download
     * could blow far past the cap. The download gate re-checks
     * this while writing: [otherBytes] is every other entry's
     * finished/subtitle bytes plus other in-flight progress, and
     * [thisBytes] is this download's bytes so far. A cap of 0 (or
     * less) means unlimited. Pure + unit-tested.
     */
    fun exceedsStorageCap(
        limitMb: Int,
        otherBytes: Long,
        thisBytes: Long,
    ): Boolean {
        if (limitMb <= 0) return false
        val limitBytes = limitMb.toLong() * 1024L * 1024L
        return otherBytes.coerceAtLeast(0L) +
            thisBytes.coerceAtLeast(0L) > limitBytes
    }

    /** Finished + subtitle bytes an entry accounts for. */
    fun entryBytes(entry: DownloadEntry): Long =
        entry.sizeBytes.coerceAtLeast(0L) +
            entry.subtitles.sumOf { it.sizeBytes.coerceAtLeast(0L) }

    /** Human size for totals/free-space UI. Pure + unit-tested. */
    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "Unknown"
        if (bytes < 1024) return "$bytes B"
        val units = listOf("KB", "MB", "GB", "TB")
        var value = bytes / 1024.0
        var unit = units[0]
        for (next in units.drop(1)) {
            if (value < 1024.0) break
            value /= 1024.0
            unit = next
        }
        return if (value >= 100) {
            "%.0f %s".format(java.util.Locale.US, value, unit)
        } else {
            "%.1f %s".format(java.util.Locale.US, value, unit)
        }
    }

    fun mimeFor(fileName: String): String =
        when (fileName.substringAfterLast('.', "").lowercase()) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "avi" -> "video/x-msvideo"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "ts" -> "video/mp2t"
            else -> "video/*"
        }

    // ---- SAF folder -------------------------------------------------

    /** Display name of a SAF tree/document URI ("" when unknown). */
    fun displayName(context: Context, uri: Uri): String = runCatching {
        val docId = DocumentsContract.getTreeDocumentId(uri)
        val docUri = DocumentsContract.buildDocumentUriUsingTree(uri, docId)
        context.contentResolver.query(
            docUri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
        }.orEmpty()
    }.getOrDefault("")

    /** True when we still hold a persistable grant for [treeUri]. */
    fun hasFolderGrant(context: Context, treeUri: String): Boolean {
        if (treeUri.isBlank()) return false
        val uri = runCatching { Uri.parse(treeUri) }.getOrNull()
            ?: return false
        return context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isWritePermission
        }
    }

    /**
     * Copy [source] into the SAF tree as [fileName]; returns the
     * new document URI string, or null on any failure (caller
     * keeps the app-folder file — a finished download is never
     * lost because the chosen folder went away).
     */
    fun copyToFolder(
        context: Context,
        treeUri: String,
        source: File,
        fileName: String,
    ): String? = runCatching {
        val tree = Uri.parse(treeUri)
        val parentDocId = DocumentsContract.getTreeDocumentId(tree)
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(
            tree, parentDocId,
        )
        val docUri = DocumentsContract.createDocument(
            context.contentResolver, parentUri,
            mimeFor(fileName), File(fileName).name,
        ) ?: return null
        val copied = context.contentResolver.openOutputStream(docUri)
            ?.use { out -> source.inputStream().use { it.copyTo(out) } }
        val ok = copied != null && copied == source.length()
        if (!ok) {
            runCatching {
                DocumentsContract.deleteDocument(
                    context.contentResolver, docUri,
                )
            }
            return null
        }
        docUri.toString()
    }.getOrNull()

    /** Copy an app file or SAF document to an export destination
     *  the user picked with CreateDocument. */
    fun exportTo(
        context: Context,
        entry: DownloadEntry,
        destination: Uri,
    ): Boolean = runCatching {
        val input: InputStream = if (entry.storageUri.isNotBlank()) {
            context.contentResolver.openInputStream(
                Uri.parse(entry.storageUri),
            ) ?: return false
        } else {
            appFile(context, entry.fileName)?.inputStream()
                ?: return false
        }
        val output: OutputStream = context.contentResolver
            .openOutputStream(destination) ?: run {
            input.close()
            return false
        }
        input.use { inp -> output.use { out -> inp.copyTo(out) } }
        true
    }.getOrDefault(false)

    /** Size of a SAF document (-1 unknown/missing). */
    fun documentSize(context: Context, uriString: String): Long =
        runCatching {
            context.contentResolver.query(
                Uri.parse(uriString),
                arrayOf(DocumentsContract.Document.COLUMN_SIZE),
                null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) {
                    cursor.getLong(0)
                } else {
                    -1L
                }
            } ?: -1L
        }.getOrDefault(-1L)

    fun documentExists(context: Context, uriString: String): Boolean =
        documentSize(context, uriString) > 0L

    fun deleteDocument(context: Context, uriString: String): Boolean =
        runCatching {
            DocumentsContract.deleteDocument(
                context.contentResolver, Uri.parse(uriString),
            )
        }.getOrDefault(false)

    // ---- Totals + orphans ------------------------------------------

    data class StorageSummary(
        val downloadCount: Int = 0,
        /** Bytes of finished downloads (known sizes only). */
        val finishedBytes: Long = 0L,
        /** Bytes of partial .part files in the app folder. */
        val partialBytes: Long = 0L,
        /** Free bytes on the app-folder volume (-1 unknown). */
        val freeBytes: Long = -1L,
        val orphanCount: Int = 0,
        val orphanBytes: Long = 0L,
    ) {
        val totalBytes: Long get() = finishedBytes + partialBytes
    }

    /** One app-folder file considered by the orphan planner. */
    data class FolderFile(
        val name: String,
        val sizeBytes: Long,
        val modifiedMs: Long,
    )

    /**
     * Pure orphan plan: app-folder files no download entry owns.
     * A file is owned when an entry references it directly, or as
     * its .part/.part.meta sidecar. SAF-folder files are NEVER
     * planned here — that folder is the user's, other apps' files
     * are indistinguishable from ours. Young files (inside the
     * grace window) and files of active downloads are kept.
     */
    fun planOrphans(
        files: List<FolderFile>,
        entries: List<DownloadEntry>,
        activeFileNames: Set<String>,
        nowMs: Long,
        graceMs: Long = ORPHAN_GRACE_MS,
    ): List<FolderFile> {
        val owned = HashSet<String>()
        for (entry in entries) {
            owned += ownedFileNames(entry.fileName)
        }
        owned += activeFileNames
        return files.filter { file ->
            file.name !in owned &&
                nowMs - file.modifiedMs >= graceMs
        }
    }

    /** Scan the app folder (call off-main). */
    fun scanAppFolder(context: Context): List<FolderFile> =
        runCatching {
            appDir(context)?.listFiles()?.filter { it.isFile }?.map {
                FolderFile(it.name, it.length(), it.lastModified())
            } ?: emptyList()
        }.getOrDefault(emptyList())

    /** Delete planned orphans; returns bytes actually freed. */
    fun deleteOrphans(context: Context, orphans: List<FolderFile>): Long {
        val dir = appDir(context) ?: return 0L
        var freed = 0L
        for (orphan in orphans) {
            val file = File(dir, File(orphan.name).name)
            if (runCatching { file.delete() }.getOrDefault(false)) {
                freed += orphan.sizeBytes
            }
        }
        return freed
    }
}

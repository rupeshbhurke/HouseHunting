package com.rupeshbhurke.househunter.core.backup

import android.content.Context
import android.webkit.MimeTypeMap
import com.rupeshbhurke.househunter.core.data.db.AppDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** A backup or restore that stopped early. */
class BackupFailure(val error: BackupError) : Exception(error.name)

/** How far a backup or restore has got, in files. */
data class BackupProgress(val done: Int, val total: Int)

/**
 * Backs the phone up to a "House Hunter Backup" folder in Google Drive, and restores from it.
 *
 * On Drive the folder holds one database snapshot plus every photo, video and recording, each
 * tagged with its path on the phone. A backup uploads only media that isn't there yet, then the
 * new snapshot, and only then removes what's out of date, so the folder always holds a complete
 * backup even if the phone loses signal halfway.
 */
@Singleton
class BackupManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val auth: DriveAuth,
    private val prefs: BackupPrefs,
) {
    // The daily backup, "Back up now" and a restore must never overlap.
    private val lock = Mutex()

    private val mediaDir get() = File(context.filesDir, MEDIA)
    private val dbFile get() = context.getDatabasePath(DB_NAME)

    suspend fun backup(onProgress: suspend (BackupProgress) -> Unit = {}) = lock.withLock {
        withContext(Dispatchers.IO) {
            guard {
                val drive = DriveClient(::token)
                val folder = drive.findOrCreateFolder()
                val remote = drive.list(folder)
                val plan = BackupPlan.make(localMedia(), remote)
                val total = plan.upload.size + 1
                onProgress(BackupProgress(0, total))
                plan.upload.forEachIndexed { i, path ->
                    val file = File(context.filesDir, path)
                    drive.upload(folder, path.replace('/', '_'), path, file, mimeOf(file))
                    onProgress(BackupProgress(i + 1, total))
                }
                val snapshot = File(context.cacheDir, "backup-database.zip")
                try {
                    DatabaseSnapshot.write(db, dbFile, snapshot)
                    val newId = drive.upload(folder, "househunter-database.zip", BackupPlan.DATABASE_PATH, snapshot, "application/zip")
                    onProgress(BackupProgress(total, total))
                    val oldSnapshots = remote.filter { it.path == BackupPlan.DATABASE_PATH && it.id != newId }
                    (oldSnapshots + plan.delete).forEach { drive.delete(it.id) }
                } finally {
                    snapshot.delete()
                }
                prefs.recordSuccess()
            }
        }
    }

    /**
     * Downloads the latest backup into a staging folder, checks it, and only then swaps it in
     * for the phone's data. If anything fails or is cancelled before the swap, the phone's data
     * is untouched. After a successful restore the database is closed, so the caller must restart the app.
     */
    suspend fun restore(onProgress: suspend (BackupProgress) -> Unit = {}) = lock.withLock {
        withContext(Dispatchers.IO) {
            val staging = File(context.cacheDir, "restore").apply { deleteRecursively() }
            try {
                guard {
                    val drive = DriveClient(::token)
                    val folder = drive.findFolder() ?: throw BackupFailure(BackupError.NO_BACKUP)
                    val remote = drive.list(folder)
                    val database = BackupPlan.latestDatabase(remote) ?: throw BackupFailure(BackupError.NO_BACKUP)
                    val media = remote.filter { BackupPlan.isSafeMediaPath(it.path) }
                    val total = media.size + 1
                    onProgress(BackupProgress(0, total))

                    val zip = File(staging, "database.zip")
                    drive.download(database.id, zip)
                    val stagedDb = DatabaseSnapshot.stage(zip, File(staging, "db"), db.openHelper.readableDatabase.version)
                    onProgress(BackupProgress(1, total))
                    media.forEachIndexed { i, file ->
                        drive.download(file.id, File(staging, file.path!!))
                        onProgress(BackupProgress(i + 2, total))
                    }
                    swapIn(stagedDb, File(staging, MEDIA))
                    prefs.recordSuccess()
                }
            } finally {
                staging.deleteRecursively()
            }
        }
    }

    private fun swapIn(stagedDb: File, stagedMedia: File) {
        db.close()
        listOf("", "-wal", "-shm", "-journal").forEach { File(dbFile.path + it).delete() }
        stagedDb.copyTo(dbFile, overwrite = true)
        mediaDir.deleteRecursively()
        if (stagedMedia.isDirectory && !stagedMedia.renameTo(mediaDir)) {
            stagedMedia.copyRecursively(mediaDir, overwrite = true)
        }
    }

    private suspend fun token(refresh: Boolean): String = when (val outcome = auth.authorize()) {
        is AuthOutcome.Token -> outcome.value
        // A background run can't show the consent screen; the user has to open the app.
        is AuthOutcome.NeedsConsent -> throw BackupFailure(BackupError.NEEDS_SIGN_IN)
        is AuthOutcome.Failed -> throw BackupFailure(outcome.error)
    }

    /** Turns low-level failures into a [BackupFailure] and remembers it for the backup screen. */
    private inline fun guard(block: () -> Unit) {
        try {
            block()
        } catch (e: BackupFailure) {
            prefs.recordError(e.error)
            throw e
        } catch (e: SnapshotException) {
            prefs.recordError(e.error)
            throw BackupFailure(e.error)
        } catch (e: DriveException) {
            val error = if (e.code == 401 || e.code == 403) BackupError.AUTH_FAILED else BackupError.NETWORK
            prefs.recordError(error)
            throw BackupFailure(error)
        } catch (e: IOException) {
            prefs.recordError(BackupError.NETWORK)
            throw BackupFailure(BackupError.NETWORK)
        }
    }

    /** Every media file on the phone, as paths relative to filesDir ("media/12/123_1.jpg"). */
    private fun localMedia(): Set<String> =
        mediaDir.walkTopDown()
            .filter { it.isFile && !it.name.endsWith(".part") }
            .map { it.relativeTo(context.filesDir).invariantSeparatorsPath }
            .toSet()

    private fun mimeOf(file: File) =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"

    private companion object {
        const val MEDIA = "media"
        const val DB_NAME = "househunter.db"
    }
}

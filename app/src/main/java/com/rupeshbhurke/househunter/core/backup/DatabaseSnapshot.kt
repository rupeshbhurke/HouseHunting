package com.rupeshbhurke.househunter.core.backup

import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import com.rupeshbhurke.househunter.core.data.db.AppDatabase
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Thrown when a downloaded snapshot can't be used; [error] says why. */
class SnapshotException(val error: BackupError) : IOException(error.name)

/**
 * Copies the live Room database to a zip, and checks a downloaded zip before it replaces the live one.
 *
 * The database runs in WAL mode, so its content is split between the main file and the -wal file.
 * Both are copied while a write transaction is held: that blocks every other writer, and with it
 * the checkpoints that would move pages between the two files, so the pair is a consistent moment.
 */
object DatabaseSnapshot {
    private val NAMES = setOf("househunter.db", "househunter.db-wal")

    suspend fun write(db: AppDatabase, dbFile: File, zip: File) {
        // Folding the WAL in first keeps the snapshot small; it may be busy, which is harmless.
        db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        db.withTransaction {
            ZipOutputStream(zip.outputStream().buffered()).use { out ->
                listOf(dbFile, File(dbFile.path + "-wal")).filter { it.isFile }.forEach { file ->
                    out.putNextEntry(ZipEntry(if (file.name.endsWith("-wal")) "househunter.db-wal" else "househunter.db"))
                    file.inputStream().use { it.copyTo(out) }
                    out.closeEntry()
                }
            }
        }
    }

    /**
     * Unpacks [zip] into [dir] and checks it is a House Hunter database no newer than
     * [maxVersion]. Leaves a single, self-contained database file and returns it.
     */
    fun stage(zip: File, dir: File, maxVersion: Int): File {
        dir.mkdirs()
        try {
            ZipInputStream(zip.inputStream().buffered()).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    // Only the two expected names are written, so an odd archive can't place files elsewhere.
                    if (entry.name !in NAMES) throw SnapshotException(BackupError.DAMAGED)
                    File(dir, entry.name).outputStream().use { input.copyTo(it) }
                }
            }
        } catch (e: ZipException) {
            // Includes Android's own refusal of entries like "../x".
            throw SnapshotException(BackupError.DAMAGED)
        }
        val staged = File(dir, "househunter.db")
        if (!staged.isFile) throw SnapshotException(BackupError.DAMAGED)
        val version = try {
            SQLiteDatabase.openDatabase(staged.path, null, SQLiteDatabase.OPEN_READWRITE).use { sqlite ->
                val ok = sqlite.rawQuery("PRAGMA quick_check", null).use { it.moveToFirst() && it.getString(0) == "ok" }
                val hasEntries = sqlite.rawQuery(
                    "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'entries'", null,
                ).use { it.moveToFirst() }
                if (!ok || !hasEntries) throw SnapshotException(BackupError.DAMAGED)
                // Merge the WAL into the main file so only that one file has to be moved into place.
                sqlite.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
                sqlite.version
            }
        } catch (e: SnapshotException) {
            throw e
        } catch (e: Exception) {
            throw SnapshotException(BackupError.DAMAGED)
        }
        // Older snapshots are fine: Room migrates them when the app opens them. Newer ones it can't read.
        if (version > maxVersion) throw SnapshotException(BackupError.TOO_NEW)
        listOf("-wal", "-shm", "-journal").forEach { File(staged.path + it).delete() }
        return staged
    }
}

package com.rupeshbhurke.househunter.core.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rupeshbhurke.househunter.core.data.db.AppDatabase
import com.rupeshbhurke.househunter.core.data.repo.CollectionRepository
import com.rupeshbhurke.househunter.core.data.repo.EntryRepository
import com.rupeshbhurke.househunter.core.media.MediaFiles
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class DatabaseSnapshotTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "snapshot-test.db"
    private lateinit var db: AppDatabase
    private lateinit var work: File

    @Before
    fun setUp() {
        context.deleteDatabase(name)
        // A real file in WAL mode, like the app's, rather than an in-memory database.
        db = Room.databaseBuilder(context, AppDatabase::class.java, name).build()
        work = File(context.cacheDir, "snapshot-test").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(name)
        work.deleteRecursively()
    }

    @Test
    fun writeThenStage_givesADatabaseWithTheSameFlats() = runBlocking {
        val mediaFiles = MediaFiles(context)
        val collections = CollectionRepository(db.collectionDao(), db.templateDao(), db.entryDao(), mediaFiles)
        val entries = EntryRepository(
            db, db.entryDao(), db.collectionDao(), db.templateDao(),
            db.entryFieldDefDao(), db.fieldValueDao(), db.contactDao(),
            db.attachmentDao(), db.noteDao(), mediaFiles,
        )
        val collectionId = collections.create("Mumbai")
        repeat(3) { entries.createEntry(collectionId) }

        val zip = File(work, "db.zip")
        DatabaseSnapshot.write(db, context.getDatabasePath(name), zip)
        val staged = DatabaseSnapshot.stage(zip, File(work, "staged"), maxVersion = db.openHelper.readableDatabase.version)

        // One self-contained file, so it can be moved into place on its own.
        assertEquals(listOf("househunter.db"), staged.parentFile!!.list()!!.toList())
        SQLiteDatabase.openDatabase(staged.path, null, SQLiteDatabase.OPEN_READONLY).use { copy ->
            copy.rawQuery("SELECT COUNT(*) FROM entries", null).use { it.moveToFirst(); assertEquals(3, it.getInt(0)) }
        }
    }

    @Test
    fun stage_refusesABackupFromANewerAppVersion() = runBlocking {
        val zip = File(work, "db.zip")
        DatabaseSnapshot.write(db, context.getDatabasePath(name), zip)
        try {
            DatabaseSnapshot.stage(zip, File(work, "staged"), maxVersion = 1)
            fail("A newer snapshot must be refused")
        } catch (e: SnapshotException) {
            assertEquals(BackupError.TOO_NEW, e.error)
        }
    }

    @Test
    fun stage_refusesAnArchiveWithUnexpectedFiles() {
        val zip = File(work, "bad.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("../escape.txt"))
            out.write("x".toByteArray())
            out.closeEntry()
        }
        try {
            DatabaseSnapshot.stage(zip, File(work, "staged"), maxVersion = 99)
            fail("An archive with other files must be refused")
        } catch (e: SnapshotException) {
            assertEquals(BackupError.DAMAGED, e.error)
        }
        assertEquals(false, File(work, "escape.txt").exists())
    }
}

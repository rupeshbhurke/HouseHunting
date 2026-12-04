package com.rupeshbhurke.househunter.core.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupPlanTest {
    private fun remote(id: String, path: String?, created: String = "2026-01-01T00:00:00Z") = DriveFile(id, path, created)

    @Test
    fun make_uploadsOnlyNewFilesAndDeletesWhatThePhoneNoLongerHas() {
        val plan = BackupPlan.make(
            local = setOf("media/1/a.jpg", "media/1/b.jpg", "media/2/c.mp4"),
            remote = listOf(
                remote("r1", "media/1/a.jpg"),
                remote("r2", "media/9/gone.jpg"),
                remote("db", BackupPlan.DATABASE_PATH),
            ),
        )
        assertEquals(listOf("media/1/b.jpg", "media/2/c.mp4"), plan.upload)
        assertEquals(listOf("r2"), plan.delete.map { it.id })
    }

    @Test
    fun make_deletesDuplicatesAndUntaggedFilesButKeepsOneCopy() {
        val plan = BackupPlan.make(
            local = setOf("media/1/a.jpg"),
            remote = listOf(remote("r1", "media/1/a.jpg"), remote("r2", "media/1/a.jpg"), remote("r3", null)),
        )
        assertTrue(plan.upload.isEmpty())
        assertEquals(listOf("r2", "r3"), plan.delete.map { it.id })
    }

    @Test
    fun latestDatabase_picksTheNewestSnapshot() {
        val files = listOf(
            remote("old", BackupPlan.DATABASE_PATH, "2026-01-01T00:00:00Z"),
            remote("new", BackupPlan.DATABASE_PATH, "2026-02-01T00:00:00Z"),
            remote("m", "media/1/a.jpg", "2026-03-01T00:00:00Z"),
        )
        assertEquals("new", BackupPlan.latestDatabase(files)?.id)
        assertNull(BackupPlan.latestDatabase(files.filter { it.id == "m" }))
    }

    @Test
    fun isSafeMediaPath_acceptsOnlyFilesInsideAFlatsMediaFolder() {
        assertTrue(BackupPlan.isSafeMediaPath("media/12/1796362430329_1.jpg"))
        assertFalse(BackupPlan.isSafeMediaPath("media/12/../../databases/househunter.db"))
        assertFalse(BackupPlan.isSafeMediaPath("databases/househunter.db"))
        assertFalse(BackupPlan.isSafeMediaPath("media/x/a.jpg"))
        assertFalse(BackupPlan.isSafeMediaPath("/media/1/a.jpg"))
        assertFalse(BackupPlan.isSafeMediaPath(null))
    }
}

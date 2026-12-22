package com.balanz.core.data

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.balanz.core.common.openForReplace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ReplaceFilesTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun file(name: String, text: String) = File(tmp.root, name).apply { writeText(text) }

    @Test fun exportingOverALongerFileLeavesNothingBehind() {
        val target = file("rules.json", "a much longer old export")
        ApplicationProvider.getApplicationContext<Context>().openForReplace(Uri.fromFile(target)).use { it.write("new".toByteArray()) }
        assertEquals("new", target.readText())
    }

    @Test fun aFailedRestoreKeepsTheCurrentDatabase() {
        val db = file("balanz.db", "live")
        file("balanz.db-wal", "live wal")
        var closed = false
        val result = runCatching { BackupRepo.replaceDatabase(db, listOf(file("balanz.db.v3.1", "old"), File(tmp.root, "balanz.db.v3.1-wal"))) { closed = true } }
        assertTrue(result.isFailure)
        assertFalse(closed)
        assertEquals("live", db.readText())
        assertEquals("live wal", File(db.path + "-wal").readText())
    }

    @Test fun aRestoreReplacesEveryFileAndCleansUp() {
        val db = file("balanz.db", "live")
        file("balanz.db-wal", "live wal")
        val backup = file("balanz.db.v3.1", "old")
        BackupRepo.replaceDatabase(db, listOf(backup)) {}
        assertEquals("old", db.readText())
        assertEquals(setOf("balanz.db", "balanz.db.v3.1"), tmp.root.list()!!.toSet())
    }

    @Test fun aRestoreThatFailsHalfwayPutsTheOldFilesBack() {
        val db = file("balanz.db", "live")
        file("balanz.db-shm", "live shm")
        // a folder that is not empty cannot be replaced by a file
        File(tmp.root, "balanz.db-shm.old").apply { mkdir() }.resolve("x").writeText("x")
        val result = runCatching { BackupRepo.replaceDatabase(db, listOf(file("balanz.db.v3.1", "old"), file("balanz.db.v3.1-wal", "old wal"))) {} }
        assertTrue(result.isFailure)
        assertEquals("live", db.readText())
        assertFalse(File(db.path + "-wal").exists())
    }
}

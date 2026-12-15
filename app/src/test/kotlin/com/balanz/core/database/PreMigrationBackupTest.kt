package com.balanz.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PreMigrationBackupTest {

    @get:Rule val tmp = TemporaryFolder()

    private val dbFile by lazy { File(tmp.root, "balanz.db").apply { writeText("main") } }
    private val dir by lazy { File(tmp.root, "db_backups") }

    @Test fun nothingWhenDatabaseMissing() {
        assertNull(PreMigrationBackup.backupIfNeeded(File(tmp.root, "none.db"), dir, stored = 1, targetVersion = 2, now = 1))
    }

    @Test fun nothingOnFreshInstall() {
        assertNull(PreMigrationBackup.backupIfNeeded(dbFile, dir, stored = null, targetVersion = 2, now = 1))
    }

    @Test fun nothingWhenAlreadyCurrent() {
        assertNull(PreMigrationBackup.backupIfNeeded(dbFile, dir, stored = 2, targetVersion = 2, now = 1))
    }

    @Test fun copiesMainAndWalBeforeUpgrade() {
        File(dbFile.path + "-wal").writeText("wal")
        val backup = PreMigrationBackup.backupIfNeeded(dbFile, dir, stored = 1, targetVersion = 2, now = 42)!!

        assertEquals(1, backup.version)
        assertEquals(listOf("balanz.db.v1.42", "balanz.db.v1.42-wal"), backup.files.map { it.name }.sorted())
        assertEquals("wal", File(dir, "balanz.db.v1.42-wal").readText())
    }

    @Test fun keepsOnlyTheTwoNewest() {
        listOf(10L, 30L, 20L).forEach { now ->
            File(dbFile.path + "-wal").writeText("wal")
            PreMigrationBackup.backupIfNeeded(dbFile, dir, stored = 1, targetVersion = 2, now = now)
        }
        val left = PreMigrationBackup.list(dir)
        assertEquals(listOf(30L, 20L), left.map { it.stamp })
        assertTrue(dir.listFiles()!!.none { it.name.contains(".10") })
        assertEquals(4, dir.listFiles()!!.size)
    }

    @Test fun listGroupsSideFilesWithMainFirst() {
        File(dbFile.path + "-wal").writeText("wal")
        File(dbFile.path + "-shm").writeText("shm")
        PreMigrationBackup.backupIfNeeded(dbFile, dir, stored = 3, targetVersion = 4, now = 7)
        val only = PreMigrationBackup.list(dir).single()
        assertEquals(3, only.version)
        assertEquals("balanz.db.v3.7", only.files.first().name)
        assertEquals(3, only.files.size)
    }
}

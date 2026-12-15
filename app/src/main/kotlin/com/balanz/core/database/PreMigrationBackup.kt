package com.balanz.core.database

import android.content.Context
import com.balanz.core.datastore.SettingsDataStore
import kotlinx.coroutines.runBlocking
import java.io.File
import javax.inject.Inject

data class DbBackup(val version: Int, val stamp: Long, val files: List<File>)

class PreMigrationBackup @Inject constructor(
    private val settings: SettingsDataStore,
) {
    fun runIfNeeded(context: Context, dbName: String, targetVersion: Int) {
        val stored = runBlocking { settings.lastDbVersion() }
        backupIfNeeded(
            dbFile = context.getDatabasePath(dbName),
            dir = backupDir(context),
            stored = stored,
            targetVersion = targetVersion,
            now = System.currentTimeMillis(),
        )
    }

    companion object {
        const val KEEP = 2
        private val SIDE_FILES = listOf("", "-wal", "-shm")
        private val NAME = Regex("""^(.+)\.v(\d+)\.(\d+)(-wal|-shm)?$""")

        fun backupDir(context: Context) = File(context.filesDir, "db_backups")

        fun backupIfNeeded(dbFile: File, dir: File, stored: Int?, targetVersion: Int, now: Long): DbBackup? {
            if (!dbFile.exists()) return null
            // no stored version means a fresh install that has nothing to protect yet
            if (stored == null || stored >= targetVersion) return null

            dir.mkdirs()
            val copied = SIDE_FILES.mapNotNull { suffix ->
                val src = File(dbFile.path + suffix)
                if (!src.exists()) return@mapNotNull null
                src.copyTo(File(dir, "${dbFile.name}.v$stored.$now$suffix"), overwrite = true)
            }
            prune(dir)
            return DbBackup(stored, now, copied)
        }

        fun list(dir: File): List<DbBackup> =
            (dir.listFiles() ?: emptyArray())
                .mapNotNull { f -> NAME.matchEntire(f.name)?.let { m -> Triple(m.groupValues[2].toInt(), m.groupValues[3].toLong(), f) } }
                .groupBy { (version, stamp, _) -> version to stamp }
                .map { (key, items) -> DbBackup(key.first, key.second, items.map { it.third }.sortedBy { it.name.length }) }
                .sortedByDescending { it.stamp }

        // ordered by the stamp in the name because copies do not keep the original mtime
        private fun prune(dir: File) {
            list(dir).drop(KEEP).forEach { backup -> backup.files.forEach(File::delete) }
        }
    }
}

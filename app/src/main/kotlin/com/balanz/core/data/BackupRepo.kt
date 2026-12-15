package com.balanz.core.data

import android.content.Context
import android.net.Uri
import com.balanz.core.common.IoDispatcher
import com.balanz.core.database.AppDatabase
import com.balanz.core.database.DbBackup
import com.balanz.core.database.PreMigrationBackup
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject

class BackupRepo @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: dagger.Lazy<AppDatabase>,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    suspend fun list(): List<DbBackup> = withContext(io) {
        PreMigrationBackup.list(PreMigrationBackup.backupDir(context))
    }

    // zipped together because recent writes may still live only in the wal file
    suspend fun export(backup: DbBackup, target: Uri) = withContext(io) {
        val out = context.contentResolver.openOutputStream(target) ?: error("cannot open $target")
        ZipOutputStream(out).use { zip ->
            backup.files.forEach { f ->
                zip.putNextEntry(ZipEntry(f.name))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    // the process must restart afterwards because room still holds the old schema in memory
    suspend fun restore(backup: DbBackup) = withContext(io) {
        runCatching { database.get().close() }
        val dbFile = context.getDatabasePath(AppDatabase.NAME)
        listOf("", "-wal", "-shm").forEach { File(dbFile.path + it).delete() }
        backup.files.forEach { src ->
            val suffix = listOf("-wal", "-shm").firstOrNull { src.name.endsWith(it) }.orEmpty()
            src.copyTo(File(dbFile.path + suffix), overwrite = true)
        }
    }
}

package com.balanz.core.data

import android.content.Context
import android.net.Uri
import com.balanz.core.common.IoDispatcher
import com.balanz.core.common.openForReplace
import com.balanz.core.database.AppDatabase
import com.balanz.core.database.DbBackup
import com.balanz.core.database.PreMigrationBackup
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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
        val out = context.openForReplace(target)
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
        replaceDatabase(context.getDatabasePath(AppDatabase.NAME), backup.files) { runCatching { database.get().close() } }
    }

    companion object {
        fun replaceDatabase(dbFile: File, sources: List<File>, close: () -> Unit) {
            val live = SUFFIXES.map { File(dbFile.path + it) }
            fun staged(f: File) = File(f.path + ".new")
            fun old(f: File) = File(f.path + ".old")
            val done = mutableListOf<Pair<File, File>>()
            fun step(from: File, to: File) {
                move(from, to)
                done += from to to
            }
            try {
                // copied first because a full disk must fail before the live files are touched
                sources.forEach { src ->
                    val suffix = SUFFIXES.last { src.name.endsWith(it) }
                    src.copyTo(staged(File(dbFile.path + suffix)), overwrite = true)
                }
                close()
                live.filter(File::exists).forEach { step(it, old(it)) }
                live.filter { staged(it).exists() }.forEach { step(staged(it), it) }
            } catch (e: Exception) {
                done.asReversed().forEach { (from, to) -> move(to, from) }
                live.forEach { staged(it).delete() }
                throw e
            }
            live.forEach { old(it).delete() }
        }

        private val SUFFIXES = listOf("", "-wal", "-shm")

        private fun move(from: File, to: File) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

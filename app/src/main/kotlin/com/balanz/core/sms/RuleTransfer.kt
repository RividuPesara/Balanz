package com.balanz.core.sms

import android.content.Context
import android.net.Uri
import com.balanz.core.common.IoDispatcher
import com.balanz.core.common.openForReplace
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.RuleRepo
import com.balanz.core.rules.ImportPlan
import com.balanz.core.rules.RuleFile
import com.balanz.core.rules.RuleFileError
import com.balanz.core.rules.RuleFileException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject

class RuleTransfer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val rules: RuleRepo,
    private val categories: CategoryRepo,
    private val pipeline: SmsPipeline,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    suspend fun export(target: Uri): Int = withContext(io) {
        val all = rules.observeAll().first()
        val names = categories.observeAll().first().associate { it.id to it.name }
        val out = context.openForReplace(target)
        out.bufferedWriter().use { it.write(RuleFile.encode(all, names)) }
        all.size
    }

    suspend fun import(source: Uri): Result<ImportPlan> = withContext(io) {
        val text = read(source) ?: return@withContext Result.failure(RuleFileException(RuleFileError.TooBig))
        RuleFile.decode(text).map { content ->
            val plan = RuleFile.plan(content, rules.observeAll().first(), categories.observeAll().first())
            rules.addAll(plan.rules)
            plan.rules.map { it.sender.uppercase() }.distinct().forEach { pipeline.reprocess(it) }
            plan
        }
    }

    // reads one byte past the limit so an oversized file is refused without loading all of it
    private fun read(source: Uri): String? {
        val input = context.contentResolver.openInputStream(source) ?: error("cannot open $source")
        val buffer = ByteArrayOutputStream()
        input.use {
            val chunk = ByteArray(8 * 1024)
            while (buffer.size() <= RuleFile.MAX_BYTES) {
                val n = it.read(chunk)
                if (n < 0) break
                buffer.write(chunk, 0, n)
            }
        }
        return if (buffer.size() > RuleFile.MAX_BYTES) null else buffer.toString(Charsets.UTF_8.name())
    }
}

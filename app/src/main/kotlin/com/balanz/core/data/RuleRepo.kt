package com.balanz.core.data

import androidx.room.withTransaction
import com.balanz.core.database.AppDatabase
import com.balanz.core.database.toEntity
import com.balanz.core.database.toModel
import com.balanz.core.model.SmsRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class RuleRepo @Inject constructor(
    private val db: AppDatabase,
    private val clock: Clock,
) {
    private val dao = db.ruleDao()

    fun observeAll(): Flow<List<SmsRule>> = dao.observeAll().map { list -> list.map { it.toModel() } }

    // an archived category takes nothing new, its rule asks instead until the category is back
    suspend fun enabled(): List<SmsRule> {
        val archived = archivedCategories()
        return dao.getEnabled().map { it.toModel() }.map { if (it.defaultCategoryId in archived) it.copy(defaultCategoryId = null, autoConfirm = false) else it }
    }

    suspend fun archivedCategories(): Set<Long> = db.categoryDao().observeAll().first().filter { it.isArchived }.map { it.id }.toSet()

    suspend fun forSender(sender: String): List<SmsRule> = dao.getBySender(sender).map { it.toModel() }

    suspend fun get(id: Long): SmsRule? = dao.getById(id)?.toModel()

    suspend fun save(rule: SmsRule): Long {
        val entity = rule.toEntity(updatedAt = clock.now())
        return if (rule.id == 0L) dao.insert(entity) else entity.id.also { dao.update(entity) }
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) = dao.setEnabled(id, enabled, clock.now())

    suspend fun delete(id: Long) = dao.delete(id)

    // gaps of ten leave room to slot a rule between two others without renumbering
    suspend fun reorder(orderedIds: List<Long>) = db.withTransaction {
        val at = clock.now()
        orderedIds.forEachIndexed { index, id -> dao.setPriority(id, (index + 1) * 10, at) }
    }

    suspend fun addAll(rules: List<SmsRule>): List<Long> = db.withTransaction {
        val at = clock.now()
        rules.map { dao.insert(it.toEntity(updatedAt = at)) }
    }

    // returns the new rule ids, empty when this pack was already added for the sender
    suspend fun addPack(pack: List<SmsRule>): List<Long> = db.withTransaction {
        val first = pack.firstOrNull() ?: return@withTransaction emptyList()
        val packId = requireNotNull(first.packId) { "pack rules need a packId" }
        if (dao.countPack(first.sender, packId) > 0) return@withTransaction emptyList()
        val at = clock.now()
        pack.map { dao.insert(it.toEntity(updatedAt = at)) }
    }
}

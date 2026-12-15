package com.balanz.core.data

import com.balanz.core.database.CategoryRuleDao
import com.balanz.core.database.toEntity
import com.balanz.core.database.toModel
import com.balanz.core.domain.ActiveRule
import com.balanz.core.model.CategoryRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class CategoryRuleRepo @Inject constructor(
    private val dao: CategoryRuleDao,
    private val clock: Clock,
) {
    fun observeAll(): Flow<List<CategoryRule>> = dao.observeAll().map { list -> list.map { it.toModel() } }

    suspend fun all(): List<CategoryRule> = dao.getAll().map { it.toModel() }

    suspend fun active(): List<ActiveRule> = dao.getActive().map { ActiveRule(it.rule.toModel(), it.kind) }

    suspend fun get(id: Long): CategoryRule? = dao.get(id)?.toModel()

    suspend fun add(rule: CategoryRule): Long = dao.insert(rule.copy(id = 0, sortOrder = dao.nextSortOrder()).toEntity(createdAt = clock.now()))

    suspend fun update(rule: CategoryRule) {
        val old = dao.get(rule.id) ?: return
        dao.update(rule.toEntity(createdAt = old.createdAt))
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) = dao.setEnabled(id, enabled)

    suspend fun delete(id: Long) = dao.delete(id)
}

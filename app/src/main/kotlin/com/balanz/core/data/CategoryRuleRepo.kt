package com.balanz.core.data

import com.balanz.core.database.CategoryRuleDao
import com.balanz.core.database.toEntity
import com.balanz.core.database.toModel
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

    suspend fun add(rule: CategoryRule): Long = dao.insert(rule.toEntity(createdAt = clock.now()))

    suspend fun delete(id: Long) = dao.delete(id)
}

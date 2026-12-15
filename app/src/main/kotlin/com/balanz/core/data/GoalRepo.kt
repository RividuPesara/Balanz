package com.balanz.core.data

import androidx.room.withTransaction
import com.balanz.core.database.AppDatabase
import com.balanz.core.database.toEntity
import com.balanz.core.database.toModel
import com.balanz.core.model.Goal
import com.balanz.core.model.GoalProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

class GoalRepo @Inject constructor(
    private val db: AppDatabase,
    private val clock: Clock,
) {
    private val dao = db.goalDao()

    fun observeProgress(): Flow<List<GoalProgress>> = combine(dao.observeActive(), dao.observeSums()) { goals, sums ->
        val byGoal = sums.associate { it.goalId to it.total }
        goals.map { GoalProgress(it.toModel(), byGoal[it.id] ?: 0) }
    }

    suspend fun get(id: Long): Goal? = dao.get(id)?.toModel()

    suspend fun add(goal: Goal): Long {
        require(goal.targetCents > 0) { "target must be positive" }
        return dao.insert(goal.copy(id = 0, createdAt = clock.now()).toEntity())
    }

    suspend fun update(goal: Goal) = dao.update(goal.toEntity())

    // a negative amount takes money back out of the goal
    suspend fun addManual(id: Long, cents: Long) = dao.addManual(id, cents)

    suspend fun delete(id: Long) = db.withTransaction {
        dao.unlinkTransactions(id)
        dao.delete(id)
    }
}

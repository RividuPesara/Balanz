package com.balanz.core.data

import androidx.room.withTransaction
import com.balanz.core.database.AppDatabase
import com.balanz.core.database.GoalMoveEntity
import com.balanz.core.database.toEntity
import com.balanz.core.database.toModel
import com.balanz.core.domain.PotMoney
import com.balanz.core.model.Goal
import com.balanz.core.model.GoalProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

class GoalRepo @Inject constructor(
    private val db: AppDatabase,
    private val clock: Clock,
) {
    private val dao = db.goalDao()

    // what is in each pot without the payments it is for, those are worked out with the upcoming payments
    fun observeProgress(): Flow<List<GoalProgress>> = combine(dao.observeActive(), dao.observeSums(), dao.observeMoves()) { goals, sums, moves ->
        val byGoal = sums.associate { it.goalId to it.total }
        val moved = moves.groupBy { it.goalId }.mapValues { (_, list) -> list.sumOf { it.cents } }
        goals.map { GoalProgress(it.toModel(), byGoal[it.id] ?: 0, moved[it.id] ?: 0) }
    }

    fun observePots(): Flow<List<PotMoney>> = combine(dao.observeActive(), dao.observeLinks(), dao.observeMoves()) { goals, links, moves ->
        val linked = links.groupBy { it.goalId }
        val moved = moves.groupBy { it.goalId }
        goals.map { g -> PotMoney(g.toModel(), linked[g.id].orEmpty().map { it.occurredAt to it.amountCents }, moved[g.id].orEmpty().map { it.toModel() }) }
    }

    // taking out is a negative amount
    suspend fun move(goalId: Long, cents: Long) {
        require(cents != 0L) { "nothing to move" }
        dao.insertMove(GoalMoveEntity(goalId = goalId, cents = cents, at = clock.now()))
    }

    // dated at the last payment it covers, one that arrives late but was made after it still takes its share
    suspend fun keepUsed(goalId: Long, cents: Long, lastPaidAt: Long) = db.withTransaction {
        val goal = dao.get(goalId) ?: return@withTransaction
        dao.insertMove(GoalMoveEntity(goalId = goalId, cents = -cents, at = lastPaidAt))
        dao.update(goal.copy(linkedAt = lastPaidAt + 1))
    }

    // the money is spent, a pot that repeats starts again for its next date
    suspend fun use(goal: Goal, cents: Long) = db.withTransaction {
        val today = Instant.ofEpochMilli(clock.now()).atZone(ZoneId.systemDefault()).toLocalDate()
        if (cents > 0) move(goal.id, -cents)
        val months = goal.repeatMonths
        val date = goal.targetDate
        if (months != null && months > 0 && date != null) {
            var next = date.plusMonths(months.toLong())
            while (next <= today) next = next.plusMonths(months.toLong())
            dao.update(goal.copy(targetDate = next).toEntity())
        }
    }

    suspend fun get(id: Long): Goal? = dao.get(id)?.toModel()

    suspend fun add(goal: Goal): Long {
        require(goal.targetCents > 0) { "target must be positive" }
        val now = clock.now()
        return dao.insert(goal.copy(id = 0, createdAt = now, linkedAt = now.takeIf { goal.plannedPaymentId != null }).toEntity())
    }

    // a pot tied to another payment only gives to payments from now on
    suspend fun update(goal: Goal) = db.withTransaction {
        val before = dao.get(goal.id)?.toModel()
        val linkedAt = when {
            goal.plannedPaymentId == null -> null
            before?.plannedPaymentId == goal.plannedPaymentId -> before.linkedAt
            else -> clock.now()
        }
        dao.update(goal.copy(linkedAt = linkedAt).toEntity())
    }

    suspend fun delete(id: Long) = db.withTransaction {
        dao.unlinkTransactions(id)
        dao.deleteMoves(id)
        dao.delete(id)
    }
}

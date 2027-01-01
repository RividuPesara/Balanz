package com.balanz.core.data

import com.balanz.core.domain.PlannedPayments
import com.balanz.core.domain.Pots
import com.balanz.core.domain.UpcomingPayment
import com.balanz.core.model.GoalProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import java.time.ZoneId
import javax.inject.Inject

// each pot with what is in it now, a pot for an upcoming payment is emptied by that payment when it comes
class PotRepo @Inject constructor(
    private val goals: GoalRepo,
    private val upcoming: UpcomingRepo,
    private val planned: PlannedPaymentRepo,
    private val clock: Clock,
) {
    fun observe(): Flow<List<GoalProgress>> = combine(goals.observePots(), upcoming.observe()) { pots, up -> Pots.progress(pots, up.payments) }
        .flowOn(Dispatchers.Default)

    // paid bills and what they took are worked out from the payments, saved before an edit or an archived account hides those
    suspend fun keepWhatWasPaid(plannedPaymentId: Long? = null) {
        val payments = upcoming.observe().first().payments.filter { it.plan != null && (plannedPaymentId == null || it.plan.id == plannedPaymentId) }
        Pots.progress(goals.observePots().first(), payments).filter { it.usedCents > 0 }
            .forEach { pot -> pot.lastPaidAt?.let { goals.keepUsed(pot.goal.id, pot.usedCents, at = it, paymentsFrom = it + 1) } }
        payments.forEach { p ->
            val plan = p.plan ?: return@forEach
            p.paidThrough?.takeIf { plan.paidThrough == null || it > plan.paidThrough }?.let { planned.markPaid(plan.id, it) }
        }
    }

    // the bank message can still come after this and must not take from the pot again
    suspend fun markPaid(payment: UpcomingPayment) {
        val plan = payment.plan ?: return
        keepWhatWasPaid(plan.id)
        val next = PlannedPayments.lastDay(plan, payment.due).plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        observe().first().filter { it.goal.plannedPaymentId == plan.id }.forEach { pot ->
            goals.keepUsed(pot.goal.id, minOf(pot.savedCents, pot.targetCents), at = clock.now(), paymentsFrom = next)
        }
        planned.markPaid(plan.id, payment.due)
    }
}

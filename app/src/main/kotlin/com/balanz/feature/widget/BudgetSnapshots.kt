package com.balanz.feature.widget

import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.database.DatabaseOpener
import com.balanz.core.domain.BudgetCalculator
import com.balanz.core.domain.BudgetSummary
import com.balanz.core.domain.CycleCalculator
import com.balanz.core.domain.MoneyTotals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

data class BudgetSnapshot(
    val leftCents: Long? = null,
    val spentCents: Long = 0,
    val budgetCents: Long = 0,
    val ratio: Double = 0.0,
    val daysLeft: Int = 0,
    val spendableCents: Long? = leftCents,
    val unfiledCents: Long = 0,
) {
    // what can still be spent each day so the budget lasts the cycle
    val perDayCents: Long? get() = spendableCents?.takeIf { it > 0 && daysLeft > 0 }?.let { it / daysLeft }

    companion object {
        fun of(summary: BudgetSummary, allSpentCents: Long, cycleEnd: LocalDate, today: LocalDate) = BudgetSnapshot(
            leftCents = summary.leftThisCycleCents,
            spentCents = if (summary.leftThisCycleCents == null) allSpentCents else summary.spentInBudgetedCents,
            budgetCents = summary.totalBudgetCents,
            ratio = summary.ratio,
            daysLeft = ChronoUnit.DAYS.between(today, cycleEnd).toInt(),
            spendableCents = summary.flexLeftCents,
        )
    }
}

@Singleton
class BudgetSnapshots @Inject constructor(
    private val opener: DatabaseOpener,
    private val transactions: TransactionRepo,
    private val categories: CategoryRepo,
    private val settings: SettingsRepo,
    private val clock: Clock,
) {
    private val zone = ZoneId.systemDefault()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(): Flow<BudgetSnapshot> = settings.settings.map { Triple(it.cycleStartDay, it.rollover, it.budgetExcludedAccounts) }.distinctUntilChanged().flatMapLatest { (day, rollover, excluded) ->
        val calc = CycleCalculator(day, zone)
        calc.cycles(clock::now).flatMapLatest { c ->
            val before = calc.previous(c)
            combine(transactions.observeBetween(before.startMillis(zone), c.endMillis(zone)), categories.observeAll(), transactions.observeLikely()) { all, cats, transfers ->
                val txns = BudgetCalculator.counted(all, excluded, transfers)
                val start = c.startMillis(zone)
                val now = txns.filter { it.occurredAt >= start }
                val summary = BudgetCalculator.summarise(cats, now, txns.filter { it.occurredAt < start }.takeIf { rollover }, start, before.settledMillis(zone))
                val today = Instant.ofEpochMilli(clock.now()).atZone(zone).toLocalDate()
                BudgetSnapshot.of(summary, MoneyTotals.of(now).outCents, c.endExclusive, today)
                    .copy(unfiledCents = now.filter { it.isSpending && it.categoryId == null }.sumOf { it.spentCents })
            }
        }
    }

    // the widget can wake the app process, so it waits briefly for the database to finish opening
    suspend fun current(): BudgetSnapshot? =
        withTimeoutOrNull(OPEN_WAIT_MILLIS) { opener.state.first { it == DatabaseOpener.State.Ready } }?.let { observe().first() }

    private companion object {
        const val OPEN_WAIT_MILLIS = 5_000L
    }
}

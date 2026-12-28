package com.balanz.core.notifications

import com.balanz.core.common.ApplicationScope
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.database.DatabaseOpener
import com.balanz.core.domain.BudgetAlertPlanner
import com.balanz.core.domain.BudgetCalculator
import com.balanz.core.domain.Cycle
import com.balanz.core.domain.CycleCalculator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BudgetAlertWatcher @Inject constructor(
    private val opener: DatabaseOpener,
    private val transactions: TransactionRepo,
    private val categories: CategoryRepo,
    private val settings: SettingsRepo,
    private val clock: Clock,
    private val notifier: TxnNotifier,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private data class Window(val cycle: Cycle, val previous: Cycle, val rollover: Boolean, val excluded: Set<Long>)

    private val zone = ZoneId.systemDefault()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        scope.launch {
            opener.state.first { it == DatabaseOpener.State.Ready }
            val cycle = settings.settings.map { Triple(it.cycleStartDay, it.rollover, it.budgetExcludedAccounts) }.distinctUntilChanged()
                .flatMapLatest { (day, rollover, excluded) ->
                    CycleCalculator(day, zone).let { calc -> calc.cycles(clock::now).map { c -> Window(c, calc.previous(c), rollover, excluded) } }
                }
            cycle.flatMapLatest { (c, before, rollover, excluded) ->
                combine(transactions.observeBetween(before.startMillis(zone), c.endMillis(zone)), categories.observeAll(), transactions.observeLikely()) { all, cats, transfers ->
                    val txns = BudgetCalculator.counted(all, excluded, transfers)
                    val start = c.startMillis(zone)
                    c to BudgetCalculator.summarise(cats, txns.filter { it.occurredAt >= start }, txns.filter { it.occurredAt < start }.takeIf { rollover }, start, before.settledMillis(zone))
                }
            }.collect { (c, summary) ->
                val plan = BudgetAlertPlanner.plan(c.start, summary, settings.budgetAlertsSent())
                plan.post.forEach { crossing ->
                    val spend = crossing.spend
                    notifier.post(NotificationText.budget(spend.category.name, spend.spentCents, spend.budgetCents ?: return@forEach), OpenTarget.BUDGET, spend.category.id)
                }
                settings.setBudgetAlertsSent(plan.sent)
            }
        }
    }
}

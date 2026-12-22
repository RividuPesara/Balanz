package com.balanz.core.notifications

import com.balanz.core.common.ApplicationScope
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.Clock
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.TransactionRepo
import com.balanz.core.database.DatabaseOpener
import com.balanz.core.domain.BudgetAlertPlanner
import com.balanz.core.domain.BudgetCalculator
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
    private val zone = ZoneId.systemDefault()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        scope.launch {
            opener.state.first { it == DatabaseOpener.State.Ready }
            val cycle = settings.settings.map { it.cycleStartDay to it.rollover }.distinctUntilChanged()
                .flatMapLatest { (day, rollover) -> CycleCalculator(day, zone).let { calc -> calc.cycles(clock::now).map { c -> Triple(c, calc.previous(c), rollover) } } }
            cycle.flatMapLatest { (c, before, rollover) ->
                combine(transactions.observeBetween(before.startMillis(zone), c.endMillis(zone)), categories.observeAll()) { txns, cats ->
                    val start = c.startMillis(zone)
                    c to BudgetCalculator.summarise(cats, txns.filter { it.occurredAt >= start }, txns.filter { it.occurredAt < start }.takeIf { rollover }, start)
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

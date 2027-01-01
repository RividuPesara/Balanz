package com.balanz.core.data

import com.balanz.core.domain.CycleCalculator
import com.balanz.core.domain.MoneyTotals
import com.balanz.core.domain.PlannedPayments
import com.balanz.core.domain.UpcomingPayment
import com.balanz.core.domain.UpcomingPayments
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

data class Upcoming(val payments: List<UpcomingPayment>, val hiddenCount: Int, val today: LocalDate)

class UpcomingRepo @Inject constructor(
    private val transactions: TransactionRepo,
    private val categories: CategoryRepo,
    private val accounts: AccountRepo,
    private val planned: PlannedPaymentRepo,
    private val settings: SettingsRepo,
    private val clock: Clock,
) {
    private val zone = ZoneId.systemDefault()

    fun today(): LocalDate = Instant.ofEpochMilli(clock.now()).atZone(zone).toLocalDate()

    fun observe(): Flow<Upcoming> = combine(
        transactions.observeBetween(0, Long.MAX_VALUE),
        transactions.observeLikely(),
        combine(categories.observeAll(), accounts.observeActive(), planned.observeAll(), ::Triple),
        settings.settings.map { it.hiddenUpcoming }.distinctUntilChanged(),
        // the cycle does not matter, it comes again on each new day
        CycleCalculator(1, zone).cycles(clock::now),
    ) { txns, transfers, (cats, accountList, plans), hidden, _ ->
        val today = today()
        val cards = accountList.filter { it.isCredit }.associate { it.id to it.name }
        val settled = MoneyTotals.settled(txns)
        val spent = MoneyTotals.countable(txns, transfers)
        val added = PlannedPayments.find(plans, spent, settled, cards, today, zone)
        val found = (UpcomingPayments.find(spent, cats, today, zone) + UpcomingPayments.cardBills(settled, cards, today, zone)).filter { f -> added.none { PlannedPayments.covers(it, f) } }
        val (gone, shown) = found.partition { p -> hidden.any { UpcomingPayments.isSame(it, p) } }
        Upcoming((added + shown).sortedWith(compareBy({ it.due }, { -it.amountCents })), gone.size, today)
    }.flowOn(Dispatchers.Default)
}

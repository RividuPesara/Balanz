package com.balanz.core.data

import com.balanz.core.domain.CycleCalculator
import com.balanz.core.domain.MoneyTotals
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
    private val settings: SettingsRepo,
    private val clock: Clock,
) {
    private val zone = ZoneId.systemDefault()

    fun today(): LocalDate = Instant.ofEpochMilli(clock.now()).atZone(zone).toLocalDate()

    fun observe(): Flow<Upcoming> = combine(
        transactions.observeBetween(0, Long.MAX_VALUE),
        transactions.observeLikely(),
        categories.observeAll(),
        settings.settings.map { it.hiddenUpcoming }.distinctUntilChanged(),
        // the cycle does not matter, it comes again on each new day
        CycleCalculator(1, zone).cycles(clock::now),
    ) { txns, transfers, cats, hidden, _ ->
        val today = today()
        val (gone, shown) = UpcomingPayments.find(MoneyTotals.countable(txns, transfers), cats, today, zone).partition { p -> hidden.any { UpcomingPayments.isSame(it, p) } }
        Upcoming(shown, gone.size, today)
    }.flowOn(Dispatchers.Default)
}

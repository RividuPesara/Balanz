package com.balanz.core.domain

import com.balanz.core.model.Account

object StartingBalance {
    // the balance each account had when the cycle began, undoing what the bank has already counted since
    // credit left on a card was never money to start with
    fun of(accounts: List<Account>, movedSince: Map<Long, Long>): Long =
        accounts.filter { !it.isCredit }.sumOf { a -> a.balanceCents?.let { (it - (movedSince[a.id] ?: 0)).coerceAtLeast(0) } ?: 0 }
}

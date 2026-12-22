package com.balanz.core.domain

import com.balanz.core.model.Account
import com.balanz.core.model.Direction

data class Gap(val accountId: Long, val signedCents: Long, val from: Long?, val to: Long)

object BalanceReconciler {
    // recorded is what was already saved for the account since its last balance, so it is never asked about again
    fun check(account: Account, direction: Direction, amount: Long, newBalance: Long, at: Long, recorded: Long = 0): Gap? {
        val last = account.balanceCents ?: return null
        val signed = if (direction == Direction.IN) amount else -amount
        // positive means money arrived that no sms told us about
        val diff = newBalance - (last + recorded + signed)
        return if (diff == 0L) null else Gap(account.id, diff, account.balanceUpdatedAt, at)
    }
}

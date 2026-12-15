package com.balanz.core.domain

import com.balanz.core.model.Account
import com.balanz.core.model.Direction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BalanceReconcilerTest {

    private val acc = Account(
        id = 1, name = "BOC Main", iconKey = null, sender = "BOC",
        accountSuffix = "487", balanceCents = 245724, balanceUpdatedAt = 0,
    )

    @Test fun hiddenSalaryDetected() {
        val gap = BalanceReconciler.check(acc, Direction.OUT, 50000, 13195724, 1)!!
        assertEquals(13000000L, gap.signedCents)
        assertEquals(0L, gap.from)
        assertEquals(1L, gap.to)
    }

    @Test fun exactBalanceHasNoGap() {
        assertNull(BalanceReconciler.check(acc, Direction.OUT, 21648, 224076, 1))
        assertNull(BalanceReconciler.check(acc, Direction.IN, 10000, 255724, 1))
    }

    @Test fun hiddenOutflowIsNegative() {
        assertEquals(-5000L, BalanceReconciler.check(acc, Direction.OUT, 10000, 230724, 1)!!.signedCents)
    }

    @Test fun unknownStartingBalanceSkips() {
        assertNull(BalanceReconciler.check(acc.copy(balanceCents = null), Direction.OUT, 100, 5, 1))
    }
}

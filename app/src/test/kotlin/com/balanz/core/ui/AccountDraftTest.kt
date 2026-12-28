package com.balanz.core.ui

import com.balanz.core.model.Account
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountDraftTest {

    @Test fun nameIsRequired() {
        assertFalse(AccountDraft(name = "  ").isValid)
        assertTrue(AccountDraft(name = "Cash").isValid)
    }

    @Test fun suffixMustBeThreeOrFourDigits() {
        assertFalse(AccountDraft(name = "A", suffix = "12").isValid)
        assertTrue(AccountDraft(name = "A", suffix = "345").isValid)
        assertTrue(AccountDraft(name = "A", suffix = "3450").isValid)
    }

    @Test fun balanceIsOptionalButMustParse() {
        assertNull(AccountDraft(name = "A").balanceCents)
        assertEquals(1_250_050L, AccountDraft(name = "A", balance = "12,500.50").balanceCents)
        assertFalse(AccountDraft(name = "A", balance = "lots").isValid)
    }

    @Test fun cycleHintUsesOrdinalsAndMentionsShortMonths() {
        assertEquals("Your budget resets on the 1st of every month.", cycleDayHint(1))
        assertTrue(cycleDayHint(22).contains("22nd"))
        assertTrue(cycleDayHint(13).contains("13th"))
        assertTrue(cycleDayHint(31).contains("shorter months"))
    }

    private fun saved(name: String, sender: String?, suffix: String?) =
        Account(id = 1, name = name, iconKey = null, sender = sender, accountSuffix = suffix, balanceCents = null, balanceUpdatedAt = null)

    @Test fun twoAccountsNobodyCanTellApartAreRefused() {
        val others = listOf(saved("Main", "BOC", "345"), saved("Card", "HNB", null))
        fun ok(name: String, sender: String = "", suffix: String = "") = AccountDraft(name = name, sender = sender, suffix = suffix, others = others).isValid
        assertFalse(ok("main "))
        assertFalse(ok("Other", "boc", "345"))
        assertFalse(ok("Other", "HNB"))
        assertTrue(ok("Other", "BOC", "346"))
        assertTrue(ok("Other", "HNB", "111"))
        assertTrue(ok("Cash"))
        assertTrue(AccountDraft(name = "Wallet", others = listOf(saved("Cash", null, null))).isValid)
    }
}

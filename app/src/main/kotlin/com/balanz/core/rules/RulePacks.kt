package com.balanz.core.rules

import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule

object RulePacks {
    const val BOC = "boc"
    const val DIALOG_FINANCE = "dialog_finance"

    val knownSenders = mapOf("BOC" to BOC, "DF-Alert" to DIALOG_FINANCE)

    // sender names differ in case between phones
    fun forSender(sender: String, interestCategoryId: Long? = null): List<SmsRule> =
        when (knownSenders.entries.firstOrNull { it.key.equals(sender, ignoreCase = true) }?.value) {
            BOC -> boc(sender)
            DIALOG_FINANCE -> dialogFinance(sender, interestCategoryId)
            else -> emptyList()
        }

    fun boc(sender: String = "BOC"): List<SmsRule> = listOf(
        SmsRule(
            name = "Card / ATM",
            sender = sender,
            template = "POS/ATM Transaction Rs {amount} From A/C No {account}. Balance available Rs {balance}{*}",
            direction = Direction.OUT,
            priority = 10,
            packId = BOC,
        ),
        SmsRule(
            name = "CEFT debit",
            sender = sender,
            template = "CEFT Transfer Debit Rs {amount} From A/C No {account}. Balance available Rs {balance}{*}",
            direction = Direction.OUT,
            askTransfer = true,
            priority = 20,
            packId = BOC,
        ),
        // catch all for debit wording the two rules above do not know
        SmsRule(
            name = "Other debit",
            sender = sender,
            template = "{*} Rs {amount} From A/C No {account}. Balance available Rs {balance}{*}",
            direction = Direction.OUT,
            priority = 90,
            packId = BOC,
        ),
    )

    // without the interest category the rule cannot auto confirm
    fun dialogFinance(sender: String = "DF-Alert", interestCategoryId: Long? = null): List<SmsRule> = listOf(
        SmsRule(
            name = "CEFTS out",
            sender = sender,
            template = "Outward CEFTS of LKR {amount} was performed on your account no {account}. Account Balance - Rs. {balance}{*}",
            direction = Direction.OUT,
            askTransfer = true,
            priority = 10,
            packId = DIALOG_FINANCE,
        ),
        SmsRule(
            name = "CEFTS in",
            sender = sender,
            template = "Inward CEFTS of LKR {amount} was performed on your account no {account}. Account Balance - Rs. {balance}{*}",
            direction = Direction.IN,
            askTransfer = true,
            priority = 20,
            packId = DIALOG_FINANCE,
        ),
        SmsRule(
            name = "Interest",
            sender = sender,
            template = "Dear Customer, LKR {amount} Savings Interest was credited to your savings account no {account}{*}Account Balance - Rs. {balance}{*}",
            direction = Direction.IN,
            defaultCategoryId = interestCategoryId,
            autoConfirm = interestCategoryId != null,
            priority = 30,
            packId = DIALOG_FINANCE,
        ),
    )
}

package com.balanz.core.notifications

import com.balanz.core.common.formatLkr
import com.balanz.core.common.formatMoney

// one channel per kind so each can be muted on its own in system settings
enum class AlertChannel(val id: String, val title: String, val description: String) {
    EXPENSE("expenses", "Expenses", "Money spent, read from bank SMS"),
    INCOME("income", "Money in", "Money received, read from bank SMS"),
    UNKNOWN("balance_changes", "Unexplained balance changes", "Money that moved without an SMS"),
    TRANSFER("transfers", "Possible transfers", "Money that looks like it moved between your accounts"),
    UNMATCHED("unmatched", "Messages to teach", "Bank messages Balanz cannot read yet"),
    BUDGET("budget", "Budget alerts", "When a category reaches 80% or 100% of its budget"),
    REMINDER("payment_reminders", "Payment reminders", "The day before a monthly payment is due"),
}

data class Alert(val channel: AlertChannel, val title: String, val text: String)

object NotificationText {
    fun expense(amountCents: Long, accountName: String?, shop: String? = null): Alert {
        val spent = if (shop != null) "${formatLkr(amountCents)} at $shop" else "${formatLkr(amountCents)} spent"
        return Alert(
            AlertChannel.EXPENSE,
            "New expense",
            if (accountName != null) "$spent from $accountName. Tap to categorise" else "$spent. Tap to pick the account and category",
        )
    }

    fun needsAmount(printed: String, shop: String?, moneyIn: Boolean) = Alert(
        if (moneyIn) AlertChannel.INCOME else AlertChannel.EXPENSE,
        if (moneyIn) "Money in" else "New expense",
        "$printed${if (shop != null) " at $shop" else ""}. Tap to add the amount in rupees",
    )

    fun income(amountCents: Long, accountName: String?) = Alert(
        AlertChannel.INCOME,
        "Money in",
        if (accountName != null) "${formatLkr(amountCents)} arrived in $accountName. Tap to categorise"
        else "${formatLkr(amountCents)} arrived. Tap to pick the account and category",
    )

    fun refund(amountCents: Long, accountName: String?, shop: String? = null) = Alert(
        AlertChannel.INCOME,
        "Money back",
        formatLkr(amountCents) + (if (shop != null) " from $shop" else "") +
            (if (accountName != null) " came back to $accountName. Tap to pick what it was for" else " came back. Tap to pick the account and category"),
    )

    fun inferredIn(amountCents: Long, accountName: String) = Alert(
        AlertChannel.UNKNOWN,
        "Money arrived without an SMS",
        "${formatLkr(amountCents)} arrived in $accountName. What was it?",
    )

    fun inferredOut(amountCents: Long, accountName: String) = Alert(
        AlertChannel.UNKNOWN,
        "Money left without an SMS",
        "${formatLkr(amountCents)} left $accountName. What was it?",
    )

    fun transfer(amountCents: Long, fromName: String, toName: String) = Alert(
        AlertChannel.TRANSFER,
        "Looks like a transfer",
        "${formatLkr(amountCents)} moved from $fromName to $toName. Tap to confirm",
    )

    fun unmatched(sender: String) = Alert(
        AlertChannel.UNMATCHED,
        "New message to teach",
        "New message from $sender. Teach Balanz to read it?",
    )

    fun formatChanged(sender: String) = Alert(
        AlertChannel.UNMATCHED,
        "$sender changed its messages",
        "A $sender payment didn't fit your rules. The bank may have changed its wording. Tap to teach the new one",
    )

    fun newSender(sender: String) = Alert(
        AlertChannel.UNMATCHED,
        "New bank: $sender",
        "$sender sent a payment message. Add it as an account so Balanz can track it",
    )

    fun reminder(name: String, amountCents: Long, varies: Boolean, dueToday: Boolean) = Alert(
        AlertChannel.REMINDER,
        "$name is due ${if (dueToday) "today" else "tomorrow"}",
        if (amountCents == 0L) "Check the bill for the amount"
        else if (varies) "It was ${formatLkr(amountCents)} last time" else "About ${formatLkr(amountCents)}, going by your earlier payments",
    )

    fun budget(categoryName: String, spentCents: Long, budgetCents: Long) = Alert(
        AlertChannel.BUDGET,
        if (spentCents >= budgetCents) "$categoryName budget used up" else "$categoryName budget almost used",
        "$categoryName is at ${spentCents * 100 / budgetCents}% (${formatMoney(spentCents)} / ${formatMoney(budgetCents)})",
    )
}

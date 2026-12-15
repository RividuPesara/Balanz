package com.balanz.core.notifications

import com.balanz.core.common.formatLkr

// one channel per kind so each can be muted on its own in system settings
enum class AlertChannel(val id: String, val title: String, val description: String) {
    EXPENSE("expenses", "Expenses", "Money spent, read from bank SMS"),
    INCOME("income", "Money in", "Money received, read from bank SMS"),
    UNKNOWN("balance_changes", "Unexplained balance changes", "Money that moved without an SMS"),
    TRANSFER("transfers", "Possible transfers", "Money that looks like it moved between your accounts"),
    UNMATCHED("unmatched", "Messages to teach", "Bank messages Balanz cannot read yet"),
}

data class Alert(val channel: AlertChannel, val title: String, val text: String)

object NotificationText {
    fun expense(amountCents: Long, accountName: String?) = Alert(
        AlertChannel.EXPENSE,
        "New expense",
        if (accountName != null) "${formatLkr(amountCents)} at $accountName. Tap to categorise"
        else "${formatLkr(amountCents)} spent. Tap to pick the account and category",
    )

    fun income(amountCents: Long, accountName: String?) = Alert(
        AlertChannel.INCOME,
        "Money in",
        if (accountName != null) "${formatLkr(amountCents)} arrived in $accountName. Tap to categorise"
        else "${formatLkr(amountCents)} arrived. Tap to pick the account and category",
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
}

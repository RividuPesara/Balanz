package com.balanz.core.domain

import com.balanz.core.model.Goal
import com.balanz.core.model.GoalMove
import com.balanz.core.model.GoalProgress

// what has gone into a pot, each as the moment and the amount
data class PotMoney(val goal: Goal, val links: List<Pair<Long, Long>> = emptyList(), val moves: List<GoalMove> = emptyList())

object Pots {
    // money goes in over time and each payment the pot is for takes what is in it then, up to the payment
    // so money put in after the rent was paid is kept for the next rent
    fun used(added: List<Pair<Long, Long>>, payments: List<Pair<Long, Long>>): Long {
        var inPot = 0L
        var used = 0L
        (added.map { Triple(it.first, 0, it.second) } + payments.map { Triple(it.first, 1, it.second) })
            .sortedWith(compareBy({ it.first }, { it.second }))
            .forEach { (_, kind, cents) ->
                if (kind == 0) {
                    inPot += cents
                } else {
                    val take = minOf(inPot, cents).coerceAtLeast(0)
                    inPot -= take
                    used += take
                }
            }
        return used
    }

    fun progress(pots: List<PotMoney>, upcoming: List<UpcomingPayment>): List<GoalProgress> = pots.map { pot ->
        val goal = pot.goal
        val payment = goal.plannedPaymentId?.let { id -> upcoming.firstOrNull { it.plan?.id == id } }
        val from = maxOf(goal.createdAt, goal.linkedAt ?: goal.createdAt)
        // a card bill is often only seen arriving on the card
        val paid = payment?.past.orEmpty().filter { (payment?.isCard == true || it.type.isOutflow) && it.occurredAt >= from }
        val added = listOf(goal.createdAt to goal.manualCents) + pot.links + pot.moves.map { it.at to it.cents }
        GoalProgress(
            goal = goal,
            sentCents = pot.links.sumOf { it.second },
            movedCents = pot.moves.sumOf { it.cents },
            usedCents = used(added, paid.map { it.occurredAt to it.amountCents }),
            lastPaidAt = paid.maxOfOrNull { it.occurredAt },
            paymentName = payment?.name,
            paymentCents = payment?.amountCents,
            due = payment?.due,
        )
    }
}

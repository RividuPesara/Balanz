package com.balanz.core.domain

import com.balanz.core.common.normalize
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.rules.ShopName
import kotlin.math.abs

// one side can be missing, a card may send no message for the money it received
data class CardBill(val payment: Transaction?, val received: Transaction?)

// paying a card bill repeats purchases the card already reported one by one
object CardBills {
    const val SETTLES_WITHIN = 4 * 24 * 60 * 60 * 1000L

    private val CARD_PAYEE = Regex("""\bcredit\s*cards?\b|\bcc\s+(?:bill|payment)\b""", RegexOption.IGNORE_CASE)
    private val BILL = Regex(
        """(?<!debit )\bcards?\s*(?:bills?|payments?|settlements?|dues?)\b|\bcc\s+(?:bill|payment)\b""" +
            """|\bpayment\b.{0,40}\bto (?:your )?(?:credit )?card\b|\bto (?:your )?credit\s*card\b""",
        RegexOption.IGNORE_CASE,
    )
    private val NOT_LETTERS = Regex("""[^\p{L}]+""")
    // dates, references and amounts are new in every message
    private val CHANGING = Regex(
        """\S*\d\S*|\b(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?""" +
            """|mon(?:day)?|tue(?:s|sday)?|wed(?:nesday)?|thu(?:rs|rsday)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?|am|pm)\b""",
        RegexOption.IGNORE_CASE,
    )

    // a shop name says who was paid, the rest of the message only describes the card it was paid with
    fun isNamed(txn: Transaction): Boolean =
        txn.merchant?.let { CARD_PAYEE.containsMatchIn(it) || BILL.containsMatchIn(it) } ?: BILL.containsMatchIn(ShopName.mask(normalize(txn.rawSms.orEmpty())))

    // the same for every bill to one payee, a payment that names none has to be asked about each time
    fun payeeKey(txn: Transaction): String? =
        if (isNamed(txn)) (txn.merchant ?: txn.rawSms.orEmpty().replace(CHANGING, " ")).lowercase().replace(NOT_LETTERS, " ").trim() else null

    // every receipt of a card reads the same, so a no is only about that one
    fun answerKey(txn: Transaction): String = payeeKey(txn)?.takeIf { txn.type.isOutflow } ?: "txn:${txn.id}"

    fun isPayment(txn: Transaction, cards: Set<Long>): Boolean =
        txn.type == TxnType.EXPENSE && isWaiting(txn) && txn.accountId != null && txn.accountId !in cards

    fun isReceived(txn: Transaction, cards: Set<Long>): Boolean = txn.type == TxnType.INCOME && isWaiting(txn) && txn.accountId in cards

    private fun isWaiting(txn: Transaction) =
        txn.source == TxnSource.SMS && txn.status == TxnStatus.PENDING && txn.transferGroupId == null && !txn.needsAmount && txn.possibleDuplicateOf == null

    fun settles(payment: Transaction, received: Transaction): Boolean {
        if (abs(payment.occurredAt - received.occurredAt) > SETTLES_WITHIN) return false
        if (payment.amountCents == received.amountCents) return true
        val fee = TransferMatcher.feeCents(payment, received)
        return fee == TransferMatcher.USUAL_FEE_CENTS || (fee > 0 && isNamed(payment))
    }

    fun find(txns: List<Transaction>, cards: Set<Long>, notBills: Set<String>): List<CardBill> {
        if (cards.isEmpty()) return emptyList()
        val open = txns.filter { answerKey(it) !in notBills }
        val payments = open.filter { isPayment(it, cards) && (isNamed(it) || !TransferMatcher.isPurchase(it)) }
        val received = open.filter { isReceived(it, cards) }
        val used = mutableSetOf<Long>()
        val pairs = payments.flatMap { p -> received.filter { settles(p, it) }.map { p to it } }
            .sortedWith(compareBy({ (p, r) -> p.amountCents != r.amountCents }, { (p, r) -> abs(p.occurredAt - r.occurredAt) }))
            .filter { (p, r) -> (p.id !in used && r.id !in used).also { if (it) used += listOf(p.id, r.id) } }
        return pairs.map { (p, r) -> CardBill(p, r) } +
            payments.filter { it.id !in used && isNamed(it) }.map { CardBill(it, null) } +
            received.filter { it.id !in used }.map { CardBill(null, it) }
    }
}

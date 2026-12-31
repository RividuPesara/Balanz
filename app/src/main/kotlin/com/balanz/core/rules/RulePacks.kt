package com.balanz.core.rules

import com.balanz.core.model.Direction
import com.balanz.core.model.SmsRule

object RulePacks {
    const val BOC = "boc"
    const val DIALOG_FINANCE = "dialog_finance"
    const val NATIONS_TRUST = "nations_trust"
    const val HNB = "hnb"
    const val PEOPLES = "peoples"

    val knownSenders = mapOf(
        "BOC" to BOC,
        "DF-Alert" to DIALOG_FINANCE,
        "NationsSMS" to NATIONS_TRUST,
        "HNB" to HNB,
        "PeoplesBank" to PEOPLES,
        "PeoplesCard" to PEOPLES,
    )

    // sender names differ in case between phones
    fun forSender(sender: String, interestCategoryId: Long? = null): List<SmsRule> =
        when (knownSenders.entries.firstOrNull { it.key.equals(sender, ignoreCase = true) }?.value) {
            BOC -> boc(sender)
            DIALOG_FINANCE -> dialogFinance(sender, interestCategoryId)
            NATIONS_TRUST -> nationsTrust(sender)
            HNB -> hnb(sender, interestCategoryId)
            PEOPLES -> peoples(sender)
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

    fun nationsTrust(sender: String = "NationsSMS"): List<SmsRule> = listOf(
        // says again what the transfer out message already did
        SmsRule(
            name = "Transfer confirmation",
            sender = sender,
            template = "{*}Funds successfully transferred! {account} to {*} for LKR {amount} on {*}",
            direction = Direction.IGNORE,
            priority = 10,
            packId = NATIONS_TRUST,
        ),
        SmsRule(
            name = "Fixed deposit notice",
            sender = sender,
            template = "{*}Fixed Deposit Liquidation/Redemption Notice{*}",
            direction = Direction.IGNORE,
            priority = 20,
            packId = NATIONS_TRUST,
        ),
        SmsRule(
            name = "Transfer in",
            sender = sender,
            template = "{*} was performed on your Account No. {account} for LKR {amount} CR. Current Bal LKR {balance}{*}",
            direction = Direction.IN,
            askTransfer = true,
            priority = 30,
            packId = NATIONS_TRUST,
        ),
        SmsRule(
            name = "Transfer out",
            sender = sender,
            template = "{*} was performed on your Account No. {account} for LKR {amount} DR. Current Bal LKR {balance}{*}",
            direction = Direction.OUT,
            askTransfer = true,
            priority = 40,
            packId = NATIONS_TRUST,
        ),
        SmsRule(
            name = "Debit card",
            sender = sender,
            template = "A TRANSACTION of LKR {amount} was approved on your A/C No. {account} at {merchant}. Current Bal LKR {balance}{*}",
            direction = Direction.OUT,
            priority = 50,
            packId = NATIONS_TRUST,
        ),
        SmsRule(
            name = "Credit card",
            sender = sender,
            template = "Transaction Approved on your Card {account} for LKR {amount} at {merchant} Available Bal LKR {balance}{*}",
            direction = Direction.OUT,
            priority = 60,
            packId = NATIONS_TRUST,
        ),
        SmsRule(
            name = "Card bill received",
            sender = sender,
            template = "{*}Thank you for your payment of LKR {amount} made to Card # {account} on {*}",
            direction = Direction.IN,
            askTransfer = true,
            priority = 70,
            packId = NATIONS_TRUST,
        ),
    )

    fun hnb(sender: String = "HNB", interestCategoryId: Long? = null): List<SmsRule> = listOf(
        // the bank reports the same money again with the account and balance
        SmsRule(
            name = "Notice to payee",
            sender = sender,
            template = "You received LKR {amount} from {*}",
            direction = Direction.IGNORE,
            priority = 10,
            packId = HNB,
        ),
        SmsRule(
            name = "Declined",
            sender = sender,
            template = "HNB SMS ALERT:Transaction for Amt(Approx.): {amount} LKR declined{*}Avl Bal: {balance} LKR{*}",
            direction = Direction.IGNORE,
            priority = 20,
            packId = HNB,
        ),
        SmsRule(
            name = "Interest",
            sender = sender,
            template = "LKR {amount} credited to Ac No:{account} on {*}Int.Pd{*}Bal:LKR {balance}{*}",
            direction = Direction.IN,
            defaultCategoryId = interestCategoryId,
            autoConfirm = interestCategoryId != null,
            priority = 30,
            packId = HNB,
        ),
        SmsRule(
            name = "Money in",
            sender = sender,
            template = "LKR {amount} credited to Ac No:{account} on {*}Bal:LKR {balance}{*}",
            direction = Direction.IN,
            askTransfer = true,
            priority = 40,
            packId = HNB,
        ),
        SmsRule(
            name = "Money out",
            sender = sender,
            template = "LKR {amount} debited to Ac No:{account} on {*}Bal:LKR {balance}{*}",
            direction = Direction.OUT,
            askTransfer = true,
            priority = 50,
            packId = HNB,
        ),
        // the bank really writes debit ed
        SmsRule(
            name = "Charges",
            sender = sender,
            template = "A Transaction for LKR {amount} has been debit ed to Ac No:{account} on {*}Bal: LKR {balance}{*}",
            direction = Direction.OUT,
            priority = 60,
            packId = HNB,
        ),
        SmsRule(
            name = "Card alert in",
            sender = sender,
            template = "HNB SMS ALERT:{*}Credit account:{account},Location:{merchant},{*}Amount(Approx.):{amount} LKR,Av.Bal:{balance} LKR{*}",
            direction = Direction.IN,
            priority = 65,
            packId = HNB,
        ),
        SmsRule(
            name = "Debit card",
            sender = sender,
            template = "HNB SMS ALERT:{*}account:{account},Location:{merchant},{*}Amount(Approx.):{amount} LKR,Av.Bal:{balance} LKR{*}",
            direction = Direction.OUT,
            priority = 70,
            packId = HNB,
        ),
        SmsRule(
            name = "Reversal",
            sender = sender,
            template = "TRANSACTION REVERSAL, Credit account:{account},Location:{merchant},{*}Amount:{amount} LKR,Av.Bal:{balance} LKR{*}",
            direction = Direction.IN,
            priority = 80,
            packId = HNB,
        ),
        SmsRule(
            name = "ATM",
            sender = sender,
            template = "HNB ATM Withdrawal e-Receipt Amt(Approx.): {amount} LKR A/C: {account} Txn Fee: {*} Location: {merchant},{*}Avl Bal: {balance} LKR{*}",
            direction = Direction.OUT,
            priority = 90,
            packId = HNB,
        ),
        SmsRule(
            name = "Credit card",
            sender = sender,
            template = "HNB Credit Card {account} :{merchant} (Apprx) LKR {amount} ({*}) Av.Bal : LKR {balance}{*}",
            direction = Direction.OUT,
            priority = 100,
            packId = HNB,
        ),
    )

    fun peoples(sender: String = "PeoplesBank"): List<SmsRule> = listOf(
        // the debit message of the same payment has the account and balance
        SmsRule(
            name = "Transfer confirmation",
            sender = sender,
            template = "Fund transfer Successful. LKR {amount} to {*}",
            direction = Direction.IGNORE,
            priority = 10,
            packId = PEOPLES,
        ),
        SmsRule(
            name = "Payment confirmation",
            sender = sender,
            template = "Mobile Payment Successful, LKR {amount} to {*}",
            direction = Direction.IGNORE,
            priority = 20,
            packId = PEOPLES,
        ),
        SmsRule(
            name = "Debit card",
            sender = sender,
            template = "Dear Sir/Madam, Your A/C {*}-{account} has been debited by Rs. {amount} (POS @{*} at {merchant}).[Av_Bal: Rs. {balance}{*}",
            direction = Direction.OUT,
            priority = 30,
            packId = PEOPLES,
        ),
        SmsRule(
            name = "ATM",
            sender = sender,
            template = "Dear Sir/Madam, Your A/C {*}-{account} has been debited by Rs. {amount} (ATM @{*} at {merchant}).[Av_Bal: Rs. {balance}{*}",
            direction = Direction.OUT,
            priority = 40,
            packId = PEOPLES,
        ),
        SmsRule(
            name = "Transfer out",
            sender = sender,
            template = "Dear Sir/Madam, Your A/C {*}-{account} has been debited by Rs. {amount} ({*} Tfr @{*}).[Av_Bal: Rs. {balance}{*}",
            direction = Direction.OUT,
            askTransfer = true,
            priority = 50,
            packId = PEOPLES,
        ),
        SmsRule(
            name = "Other debit",
            sender = sender,
            template = "Dear Sir/Madam, Your A/C {*}-{account} has been debited by Rs. {amount}{*}[Av_Bal: Rs. {balance}{*}",
            direction = Direction.OUT,
            priority = 60,
            packId = PEOPLES,
        ),
        SmsRule(
            name = "Reversal",
            sender = sender,
            template = "Dear Sir/Madam, Your A/C {*}-{account} has been credited (Reversal) by Rs. {amount}{*}[Av_Bal: Rs. {balance}{*}",
            direction = Direction.IN,
            priority = 70,
            packId = PEOPLES,
        ),
        SmsRule(
            name = "Transfer in",
            sender = sender,
            template = "Dear Sir/Madam, Your A/C {*}-{account} has been credited by Rs. {amount} ({*} Tfr @{*}).[Av_Bal: Rs. {balance}{*}",
            direction = Direction.IN,
            askTransfer = true,
            priority = 80,
            packId = PEOPLES,
        ),
        SmsRule(
            name = "Other credit",
            sender = sender,
            template = "Dear Sir/Madam, Your A/C {*}-{account} has been credited by Rs. {amount}{*}[Av_Bal: Rs. {balance}{*}",
            direction = Direction.IN,
            priority = 90,
            packId = PEOPLES,
        ),
        SmsRule(
            name = "Peoples Card",
            sender = sender,
            template = "Peoples Card {*}-{account} trxn LKR {amount} @ {merchant}. [Av.Bal: LKR {balance}]{*}",
            direction = Direction.OUT,
            priority = 100,
            packId = PEOPLES,
        ),
    )
}

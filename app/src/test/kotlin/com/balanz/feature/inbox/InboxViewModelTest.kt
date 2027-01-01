package com.balanz.feature.inbox

import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.DbTransaction
import com.balanz.core.data.ManualLedger
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.CategoryRule
import com.balanz.core.model.RuleCondition
import com.balanz.core.model.RuleField
import com.balanz.core.model.RuleOp
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import com.balanz.core.sms.AutoFiler
import com.balanz.core.sms.TestGraph
import com.balanz.feature.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class InboxViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val graph by lazy { TestGraph(tmp.root) }
    private val categories by lazy { CategoryRepo(graph.db, graph.clock) }
    private val autoFiler by lazy { AutoFiler(graph.categoryRules, graph.transactions, categories, DbTransaction(graph.db), graph.rules) }
    private val ledger by lazy { ManualLedger(graph.transactions, graph.accounts, DbTransaction(graph.db), graph.clock) }
    private val vm by lazy { graph.screen(InboxViewModel(graph.transactions, graph.unmatched, graph.pipeline, autoFiler, graph.accounts, categories, graph.settings, ledger, graph.rules, graph.cardBills, graph.clock)) }

    @After fun tearDown() = graph.close()

    private suspend fun add(accountId: Long, type: TxnType, at: Long, status: TxnStatus = TxnStatus.PENDING) = graph.transactions.insert(
        Transaction(accountId = accountId, type = type, amountCents = 5_000_00, status = status, source = TxnSource.SMS, occurredAt = at),
    )

    @Test fun pendingPaymentPairsWithAConfirmedArrival() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val b = graph.addAccount("Bank B", "BANKB")
        val out = add(a, TxnType.EXPENSE, 10_000)
        val inn = add(b, TxnType.INCOME, 20_000, TxnStatus.CONFIRMED)

        val s = withTimeout(5_000) { vm.state.first { !it.loading && it.pending.isNotEmpty() } }
        val hint = s.pending.single().transfer!!
        assertEquals("Bank B", hint.otherAccount)
        assertEquals(out, hint.outflowId)
        assertEquals(inn, hint.inflowId)

        vm.linkTransfer(hint)
        withTimeout(5_000) { vm.state.first { it.pending.isEmpty() } }
        assertEquals(TxnType.TRANSFER_OUT, graph.transactions.get(out)!!.type)
        assertEquals(TxnType.TRANSFER_IN, graph.transactions.get(inn)!!.type)
    }

    @Test fun aCardBillIsAskedAboutOnBothSidesAndLeavesTogether() = runBlocking<Unit> {
        val savings = graph.addAccount("Savings", "BANKA")
        val card = graph.addAccount("Visa", "BANKB")
        graph.accounts.updateDetails(card, "Visa", null, "BANKB", null, isCredit = true)
        val day = 24 * 60 * 60 * 1000L
        val out = add(savings, TxnType.EXPENSE, day)
        val inn = add(card, TxnType.INCOME, 3 * day)

        val s = withTimeout(5_000) { vm.state.first { it.pending.size == 2 && it.pending.all { p -> p.cardBill != null } } }
        assertEquals(listOf("Visa", "Visa"), s.pending.map { it.cardName })
        vm.confirmCardBill(s.pending.first().cardBill!!)
        withTimeout(5_000) { vm.state.first { it.pending.isEmpty() } }
        assertEquals(inn, graph.transactions.linkedWith(graph.transactions.get(out)!!)!!.id)
    }

    @Test fun aPaymentThatIsNoCardBillStaysInTheInbox() = runBlocking<Unit> {
        val savings = graph.addAccount("Savings", "BANKA")
        val card = graph.addAccount("Visa", "BANKB")
        graph.accounts.updateDetails(card, "Visa", null, "BANKB", null, isCredit = true)
        val day = 24 * 60 * 60 * 1000L
        add(savings, TxnType.EXPENSE, day)
        add(card, TxnType.INCOME, 3 * day)
        val s = withTimeout(5_000) { vm.state.first { it.pending.size == 2 && it.pending.all { p -> p.cardBill != null } } }
        vm.rejectCardBill(s.pending.first().cardBill!!)
        val after = withTimeout(5_000) { vm.state.first { it.pending.all { p -> p.cardBill == null } } }
        assertEquals(2, after.pending.size)
    }

    @Test fun aMonthlyPaymentIsFiledInOneTapPastAndFuture() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val day = 24 * 60 * 60 * 1000L
        val ids = listOf(1L, 31L, 61L).map { d ->
            graph.transactions.insert(Transaction(accountId = a, type = TxnType.EXPENSE, amountCents = 45_000_00, status = if (d == 61L) TxnStatus.PENDING else TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = d * day))
        }
        // categories are seeded on their own, so wait for them as well as the card
        val s = withTimeout(5_000) { vm.state.first { it.recurring.isNotEmpty() && it.expense.any { c -> c.iconKey == "rent" } } }
        val rent = s.expense.first { it.iconKey == "rent" }

        vm.fileRecurring(s.recurring.single(), rent)
        withTimeout(5_000) { vm.state.first { it.recurring.isEmpty() && it.pending.isEmpty() } }
        assertTrue(ids.all { graph.transactions.get(it)!!.categoryId == rent.id })
        // the rule is saved after the payments are filed
        val rule = withTimeout(5_000) { graph.categoryRules.observeAll().mapNotNull { all -> all.singleOrNull { it.name.startsWith("About LKR") } }.first() }
        assertEquals(rent.id, rule.categoryId)
    }

    @Test fun dismissedMonthlyPaymentStaysHidden() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val day = 24 * 60 * 60 * 1000L
        listOf(1L, 31L, 61L).forEach { d ->
            graph.transactions.insert(Transaction(accountId = a, type = TxnType.EXPENSE, amountCents = 3_000_00, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = d * day))
        }
        val s = withTimeout(5_000) { vm.state.first { it.recurring.isNotEmpty() } }
        vm.dismissRecurring(s.recurring.single())
        withTimeout(5_000) { vm.state.first { it.recurring.isEmpty() } }
        assertEquals(1, graph.settings.current().dismissedRecurring.size)
    }

    @Test fun pickingACategoryClearsTheItem() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val id = add(a, TxnType.EXPENSE, 10_000)
        val s = withTimeout(5_000) { vm.state.first { it.pending.isNotEmpty() } }
        assertNull(s.pending.single().transfer)

        vm.pickCategory(id, s.expense.first())
        withTimeout(5_000) { vm.state.first { it.pending.isEmpty() } }
        assertEquals(TxnStatus.CONFIRMED, graph.transactions.get(id)!!.status)
    }

    @Test fun secondSameAmountOffersARuleThatFilesWaitingPayments() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val first = add(a, TxnType.EXPENSE, 10_000)
        val rent = withTimeout(5_000) { vm.state.first { it.pending.isNotEmpty() } }.expense.first()
        vm.pickCategory(first, rent)
        withTimeout(5_000) { vm.state.first { it.pending.isEmpty() } }
        assertNull(vm.suggestion.value)

        val second = add(a, TxnType.EXPENSE, 20_000)
        val third = add(a, TxnType.EXPENSE, 30_000)
        // the empty list from before would pass for the finished one below
        withTimeout(5_000) { vm.state.first { it.pending.size == 2 } }
        vm.pickCategory(second, rent)
        val sug = withTimeout(5_000) { vm.suggestion.first { it != null } }!!
        assertEquals("Bank A", sug.accountName)
        assertEquals(5_000_00L, sug.amountCents)

        vm.acceptSuggestion()
        withTimeout(5_000) { vm.state.first { it.pending.isEmpty() } }
        assertEquals(rent.id, graph.transactions.get(third)!!.categoryId)
        assertNotNull(graph.categoryRules.all().singleOrNull { it.enabled })
    }

    @Test fun olderPaymentsCanBeClearedInOneGo() = runBlocking<Unit> {
        val zone = java.time.ZoneId.systemDefault()
        fun at(d: java.time.LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        graph.clock.time = at(java.time.LocalDate.of(2026, 3, 10))
        graph.settings.setCycleStartDay(1)
        val a = graph.addAccount("Bank A", "BANKA")
        val old = add(a, TxnType.EXPENSE, at(java.time.LocalDate.of(2026, 2, 20)))
        val recent = add(a, TxnType.EXPENSE, at(java.time.LocalDate.of(2026, 3, 2)))

        val s = withTimeout(5_000) { vm.state.first { it.pending.size == 2 && it.cycleStartMillis > 0 } }
        assertEquals(1, s.olderCount)
        vm.keepOlderUncategorised()
        withTimeout(5_000) { vm.state.first { it.pending.size == 1 } }
        assertEquals(TxnStatus.CONFIRMED, graph.transactions.get(old)!!.status)
        assertEquals(TxnStatus.PENDING, graph.transactions.get(recent)!!.status)
    }

    @Test fun newBankSendersAndChangedWordingAreGroupedOnTop() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        graph.rules.addPack(com.balanz.core.rules.RulePacks.boc())
        val sms = { sender: String, body: String, at: Long -> runBlocking { graph.pipeline.process(com.balanz.core.sms.IncomingSms(sender, body, at, at)) } }
        sms("HNB", "Rs 2,500.00 debited from A/C XXXXXX4521. Avl Bal Rs 40,000.00", 10_000)
        sms("HNB", "Rs 100.00 debited from A/C XXXXXX4521. Avl Bal Rs 39,900.00", 20_000)
        sms("BOC", "Dear customer, Rs 1,000.00 was debited from your account for a standing order", 30_000)
        sms("BOC", "Your e-statement is ready", 40_000)

        val s = withTimeout(5_000) { vm.state.first { it.newSenders.isNotEmpty() } }
        assertEquals(listOf(Triple("HNB", 2, "4521")), s.newSenders.map { Triple(it.sender, it.count, it.accountDigits) })
        assertEquals(listOf("BOC" to 1), s.changed.map { it.sender to it.count })
        assertEquals(2, s.unmatched.size)

        vm.ignoreSender("HNB")
        withTimeout(5_000) { vm.state.first { it.newSenders.isEmpty() } }
        assertEquals(setOf("HNB"), graph.settings.current().ignoredSenders)
    }

    @Test fun aCategoryRuleLeavesTransferPromptsAndEarlierRulesAlone() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val (food, rent) = categories.observeActive(com.balanz.core.model.CategoryKind.EXPENSE).first()
        val ask = graph.rules.save(com.balanz.core.model.SmsRule(name = "ceft", sender = "BANKA", template = "CEFT {amount}", direction = com.balanz.core.model.Direction.OUT, askTransfer = true))
        val transfer = add(a, TxnType.EXPENSE, 10_000)
        graph.transactions.update(graph.transactions.get(transfer)!!.copy(ruleId = ask))
        val plain = add(a, TxnType.EXPENSE, 20_000)
        val big = com.balanz.core.model.RuleCondition(com.balanz.core.model.RuleField.AMOUNT, com.balanz.core.model.RuleOp.GTE, 1_000_00)
        graph.categoryRules.add(com.balanz.core.model.CategoryRule(name = "first", categoryId = food.id, conditions = listOf(big)))

        assertEquals(0, autoFiler.addRule(com.balanz.core.model.CategoryRule(name = "second", categoryId = rent.id, conditions = listOf(big))))
        assertEquals(1, autoFiler.updateRule(graph.categoryRules.all().first { it.name == "first" }))
        assertEquals(TxnStatus.PENDING, graph.transactions.get(transfer)!!.status)
        assertEquals(food.id, graph.transactions.get(plain)!!.categoryId)
    }

    @Test fun aCategoryRuleLeavesPossibleRepeatsWaiting() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val first = add(a, TxnType.EXPENSE, 10_000, TxnStatus.CONFIRMED)
        val copy = add(a, TxnType.EXPENSE, 11_000)
        graph.transactions.update(graph.transactions.get(copy)!!.copy(possibleDuplicateOf = first))
        val food = categories.observeActive(CategoryKind.EXPENSE).first().first { it.name == "Food" }
        assertEquals(0, autoFiler.addRule(CategoryRule(name = "Any", categoryId = food.id, conditions = listOf(RuleCondition(RuleField.ACCOUNT, RuleOp.IS, number = a)))))
        assertEquals(TxnStatus.PENDING, graph.transactions.get(copy)!!.status)
    }

    @Test fun aDismissedMessageStaysAway() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "345")
        val sms = com.balanz.core.sms.IncomingSms("BOC", "Your e-statement is ready", 10_000, 10_000)
        val r = graph.pipeline.process(sms) as com.balanz.core.sms.ProcessResult.Unmatched
        vm.dismissUnmatched(r.id)
        withTimeout(5_000) { graph.unmatched.observeAll().first { it.isEmpty() } }
        assertEquals(com.balanz.core.sms.ProcessResult.Duplicate, graph.pipeline.process(sms))
    }

    @Test fun markingATransferAsksForTheOtherBankAndLinksThePickedOne() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val b = graph.addAccount("Bank B", "BANKB")
        graph.addAccount("Cash", null)
        val out = add(a, TxnType.EXPENSE, 10_000)
        val inn = add(b, TxnType.INCOME, 2 * 24 * 60 * 60 * 1000L, TxnStatus.CONFIRMED)
        withTimeout(5_000) { vm.state.first { it.pending.isNotEmpty() } }

        vm.startTransfer(out)
        vm.pickTransferAccount(b)
        val pick = withTimeout(5_000) { vm.pick.first { it?.candidates?.isNotEmpty() == true } }!!
        assertEquals(inn, pick.candidates.single().txn.id)

        vm.linkPicked(pick.candidates.single().txn)
        withTimeout(5_000) { vm.state.first { it.pending.isEmpty() } }
        assertEquals(TxnType.TRANSFER_IN, graph.transactions.get(inn)!!.type)
    }

    @Test fun aTransferInsideABiggerUnexplainedAmountIsOfferedAsASplit() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val b = graph.addAccount("Bank B", "BANKB")
        val out = add(a, TxnType.EXPENSE, 10_000)
        val gap = graph.transactions.insert(
            Transaction(accountId = b, type = TxnType.UNKNOWN_IN, amountCents = 8_000_00, status = TxnStatus.PENDING, source = TxnSource.INFERRED, occurredAt = 30_000, windowStart = 1_000),
        )

        val s = withTimeout(5_000) { vm.state.first { it.pending.size == 2 } }
        val hint = s.pending.first { it.txn.id == gap }.transfer!!
        assertEquals(true, hint.splits)
        vm.linkTransfer(hint)
        val rest = withTimeout(5_000) { vm.state.first { it.pending.size == 1 } }.pending.single().txn
        assertEquals(TxnType.TRANSFER_OUT, graph.transactions.get(out)!!.type)
        assertEquals(TxnType.UNKNOWN_IN, rest.type)
        assertEquals(3_000_00L, rest.amountCents)
    }

    @Test fun aPossibleDuplicateCanBeKeptOrRemoved() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val first = add(a, TxnType.EXPENSE, 10_000, TxnStatus.CONFIRMED)
        val keep = graph.transactions.insert(Transaction(accountId = a, type = TxnType.EXPENSE, amountCents = 100_00, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = 11_000, possibleDuplicateOf = first))
        val drop = graph.transactions.insert(Transaction(accountId = a, type = TxnType.EXPENSE, amountCents = 200_00, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = 12_000, possibleDuplicateOf = first))

        val s = withTimeout(5_000) { vm.state.first { it.pending.size == 2 } }
        assertEquals(first, s.pending.first { it.txn.id == keep }.duplicateOf!!.id)
        vm.keepBoth(keep)
        vm.removeDuplicate(drop)
        withTimeout(5_000) { vm.state.first { it.pending.size == 1 && it.pending.single().txn.possibleDuplicateOf == null } }
        assertNull(graph.transactions.get(drop))
    }

    // the inbox works off the main thread where test time cannot be moved, so it starts just before midnight
    @Test fun aNewMonthShowsWithoutLeavingTheScreen() = runBlocking<Unit> {
        val april = java.time.LocalDate.of(2026, 4, 1)
        val midnight = april.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        graph.clock.time = midnight - 500
        graph.settings.setCycleStartDay(1)
        withTimeout(5_000) { vm.state.first { it.cycleStart == april.minusMonths(1) } }
        graph.clock.time = midnight
        withTimeout(5_000) { vm.state.first { it.cycleStart == april } }
    }

    @Test fun dismissingOneMonthlyPaymentLeavesACloseOne() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val day = 24 * 60 * 60 * 1000L
        listOf(1L, 31L, 61L).forEach { d ->
            listOf(1_025_00L, 1_500_00L).forEach { cents ->
                graph.transactions.insert(Transaction(accountId = a, type = TxnType.EXPENSE, amountCents = cents, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = d * day))
            }
        }
        val s = withTimeout(5_000) { vm.state.first { it.recurring.size == 2 } }
        vm.dismissRecurring(s.recurring.first { it.latestCents == 1_500_00L })
        val left = withTimeout(5_000) { vm.state.first { it.recurring.size < 2 } }
        assertEquals(listOf(1_025_00L), left.recurring.map { it.latestCents })
    }

    @Test fun moneyMovedBetweenAccountsEachMonthIsNotOfferedAsABill() = runBlocking<Unit> {
        val a = graph.addAccount("Bank A", "BANKA")
        val b = graph.addAccount("Bank B", "BANKB")
        val day = 24 * 60 * 60 * 1000L
        graph.clock.time = 62 * day
        fun row(account: Long, type: TxnType, cents: Long, at: Long) =
            Transaction(accountId = account, type = type, amountCents = cents, status = TxnStatus.CONFIRMED, source = TxnSource.SMS, occurredAt = at)
        listOf(1L, 31L, 61L).forEach { d ->
            graph.transactions.insert(row(a, TxnType.EXPENSE, 30_000_00, d * day))
            graph.transactions.insert(row(b, TxnType.UNKNOWN_IN, 30_000_00, d * day + 1_000).copy(source = TxnSource.INFERRED, windowStart = d * day - 1_000))
            graph.transactions.insert(row(a, TxnType.EXPENSE, 4_500_00, d * day))
        }
        val s = withTimeout(5_000) { vm.state.first { it.recurring.isNotEmpty() } }
        assertEquals(listOf(4_500_00L), s.recurring.map { it.latestCents })
    }

    @Test fun repeatsAreNotOfferedToBeKeptInOneGo() {
        val old = Transaction(id = 1, accountId = 1, type = TxnType.EXPENSE, amountCents = 100, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = 5)
        val items = listOf(old, old.copy(id = 2, possibleDuplicateOf = 1)).map { PendingItem(it, null, null, null) }
        assertEquals(1, InboxState(pending = items, cycleStartMillis = 10).olderCount)
    }

    @Test fun aPossibleRepeatIsAskedAboutBeforeAnythingElse() = runBlocking<Unit> {
        val a = graph.addAccount("A", "A")
        val b = graph.addAccount("B", "B")
        val first = add(a, TxnType.EXPENSE, 1_000, TxnStatus.CONFIRMED)
        val again = graph.transactions.insert(Transaction(accountId = a, type = TxnType.EXPENSE, amountCents = 5_000_00, status = TxnStatus.PENDING, source = TxnSource.SMS, occurredAt = 2_000, possibleDuplicateOf = first))
        add(b, TxnType.INCOME, 2_000)
        val item = withTimeout(5_000) { vm.state.first { s -> s.pending.size == 2 } }.pending.single { it.txn.id == again }
        assertEquals(first, item.duplicateOf?.id)
        assertNull(item.transfer)
        assertEquals(0, vm.state.value.olderCount)
    }

    @Test fun allUnmatchedMessagesCanBeDismissedAtOnce() = runBlocking<Unit> {
        graph.addAccount("Bank", "BOC", "345")
        val texts = listOf("one", "two", "three").mapIndexed { i, t -> com.balanz.core.sms.IncomingSms("BOC", "Something new $t Rs 10.00 debited", 1_000L * (i + 1), 1_000L * (i + 1)) }
        texts.forEach { graph.pipeline.process(it) }
        withTimeout(5_000) { vm.state.first { it.unmatched.size == 3 } }
        vm.dismissAllUnmatched()
        withTimeout(5_000) { vm.state.first { it.unmatched.isEmpty() } }
        assertTrue(texts.all { graph.pipeline.process(it) is com.balanz.core.sms.ProcessResult.Duplicate })
    }
}

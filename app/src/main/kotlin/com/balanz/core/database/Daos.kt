package com.balanz.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import kotlinx.coroutines.flow.Flow


// an archived account is gone from totals, lists and matching, its rows stay for its own page and the export
private const val LIVE = " AND (accountId IS NULL OR accountId NOT IN (SELECT id FROM accounts WHERE isArchived = 1))"

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE isArchived = 0 ORDER BY name COLLATE NOCASE")
    fun observeActive(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY isArchived, name COLLATE NOCASE")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun getById(id: Long): AccountEntity?

    // sender names differ in case between phones
    @Query("SELECT * FROM accounts WHERE sender = :sender COLLATE NOCASE AND isArchived = 0")
    suspend fun getBySender(sender: String): List<AccountEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM accounts WHERE sender = :sender COLLATE NOCASE AND isArchived = 1)")
    suspend fun archivedSenderExists(sender: String): Boolean

    @Query("SELECT DISTINCT sender FROM accounts WHERE sender IS NOT NULL AND isArchived = 0")
    suspend fun activeSenders(): List<String>

    @Insert
    suspend fun insert(account: AccountEntity): Long

    @Query("UPDATE accounts SET isArchived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)

    @Query("UPDATE accounts SET balanceCents = :cents, balanceUpdatedAt = :at WHERE id = :id")
    suspend fun updateBalance(id: Long, cents: Long?, at: Long?)

    @Query("UPDATE accounts SET balanceCents = :cents, balanceUpdatedAt = :at, countedAt = :at WHERE id = :id")
    suspend fun countBalance(id: Long, cents: Long, at: Long)

    @Query("UPDATE accounts SET name = :name, iconKey = :iconKey, sender = :sender, accountSuffix = :suffix, isCredit = :isCredit WHERE id = :id")
    suspend fun updateDetails(id: Long, name: String, iconKey: String?, sender: String?, suffix: String?, isCredit: Boolean)
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories WHERE kind = :kind AND isArchived = 0 ORDER BY sortOrder")
    fun observeActive(kind: CategoryKind): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY kind, sortOrder")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun getById(id: Long): CategoryEntity?

    @Query("SELECT * FROM categories WHERE name = :name COLLATE NOCASE AND kind = :kind AND isArchived = 0 LIMIT 1")
    suspend fun findActive(name: String, kind: CategoryKind): CategoryEntity?

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM categories WHERE kind = :kind")
    suspend fun nextSortOrder(kind: CategoryKind): Int

    @Insert
    suspend fun insert(category: CategoryEntity): Long

    @Update
    suspend fun update(category: CategoryEntity)

    @Query("UPDATE categories SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun setSortOrder(id: Long, sortOrder: Int)

    // setting a budget by hand settles any draft for that category
    @Query("UPDATE categories SET monthlyBudgetCents = :cents, suggestedBudgetCents = NULL, " +
        "budgetSetAt = CASE WHEN :cents IS NULL THEN NULL WHEN monthlyBudgetCents IS NULL THEN :at ELSE budgetSetAt END WHERE id = :id")
    suspend fun setBudget(id: Long, cents: Long?, at: Long)

    @Query("UPDATE categories SET suggestedBudgetCents = :cents WHERE id = :id")
    suspend fun setSuggestion(id: Long, cents: Long?)

    @Query("UPDATE categories SET suggestedBudgetCents = NULL")
    suspend fun clearSuggestions()

    @Query("UPDATE categories SET monthlyBudgetCents = suggestedBudgetCents, suggestedBudgetCents = NULL, " +
        "budgetSetAt = CASE WHEN monthlyBudgetCents IS NULL THEN :at ELSE budgetSetAt END WHERE suggestedBudgetCents IS NOT NULL AND (:id IS NULL OR id = :id)")
    suspend fun acceptSuggestions(id: Long?, at: Long)

    @Query("UPDATE categories SET isArchived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM budget_changes")
    fun observeBudgetChanges(): Flow<List<BudgetChangeEntity>>

    @Query("INSERT INTO budget_changes (categoryId, cents, setAt) VALUES (:id, :cents, :at)")
    suspend fun addBudgetChange(id: Long, cents: Long?, at: Long)

    // written before the suggestions are accepted, afterwards they are gone
    @Query("INSERT INTO budget_changes (categoryId, cents, setAt) SELECT id, suggestedBudgetCents, :at FROM categories WHERE suggestedBudgetCents IS NOT NULL AND (:id IS NULL OR id = :id)")
    suspend fun addSuggestedChanges(id: Long?, at: Long)

    @Query("DELETE FROM budget_changes WHERE categoryId = :id")
    suspend fun deleteBudgetChanges(id: Long)
}

@Dao
interface RuleDao {
    @Query("SELECT * FROM sms_rules ORDER BY sender COLLATE NOCASE, priority")
    fun observeAll(): Flow<List<SmsRuleEntity>>

    @Query("SELECT * FROM sms_rules WHERE isEnabled = 1 ORDER BY priority")
    suspend fun getEnabled(): List<SmsRuleEntity>

    @Query("SELECT * FROM sms_rules WHERE sender = :sender COLLATE NOCASE ORDER BY priority")
    suspend fun getBySender(sender: String): List<SmsRuleEntity>

    @Query("SELECT * FROM sms_rules WHERE id = :id")
    suspend fun getById(id: Long): SmsRuleEntity?

    @Query("SELECT COUNT(*) FROM sms_rules WHERE sender = :sender COLLATE NOCASE AND packId = :packId")
    suspend fun countPack(sender: String, packId: String): Int

    @Insert
    suspend fun insert(rule: SmsRuleEntity): Long

    @Update
    suspend fun update(rule: SmsRuleEntity)

    @Query("UPDATE sms_rules SET isEnabled = :enabled, updatedAt = :at WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean, at: Long)

    @Query("UPDATE sms_rules SET priority = :priority, updatedAt = :at WHERE id = :id")
    suspend fun setPriority(id: Long, priority: Int, at: Long)

    @Query("SELECT name FROM sms_rules WHERE defaultCategoryId = :categoryId ORDER BY priority, id")
    suspend fun namesForCategory(categoryId: Long): List<String>

    // a rule that loses its category can no longer auto confirm
    @Query("UPDATE sms_rules SET defaultCategoryId = NULL, autoConfirm = 0, updatedAt = :at WHERE defaultCategoryId = :categoryId")
    suspend fun clearCategory(categoryId: Long, at: Long)

    @Query("UPDATE sms_rules SET defaultCategoryId = :to, updatedAt = :at WHERE defaultCategoryId = :from")
    suspend fun moveCategory(from: Long, to: Long, at: Long)

    @Query("DELETE FROM sms_rules WHERE id = :id")
    suspend fun delete(id: Long)
}

data class AccountMoved(val accountId: Long, val cents: Long)

@Dao
interface TransactionDao {
    @Insert
    suspend fun insert(txn: TransactionEntity): Long

    @Update
    suspend fun update(txn: TransactionEntity)

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun getById(id: Long): TransactionEntity?

    @Query("SELECT * FROM transactions ORDER BY occurredAt ASC")
    suspend fun getAll(): List<TransactionEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM transactions WHERE smsHash = :hash) OR EXISTS(SELECT 1 FROM dismissed_sms WHERE smsHash = :hash)")
    suspend fun hashExists(hash: String): Boolean

    // service centre times are whole seconds, which tells a live copy from an earlier import
    @Query(
        "SELECT EXISTS(SELECT 1 FROM transactions WHERE rawSms = :body AND occurredAt BETWEEN :from AND :to AND occurredAt % 1000 = 0) " +
            "OR EXISTS(SELECT 1 FROM unmatched_sms WHERE body = :body AND sentAt BETWEEN :from AND :to AND sentAt % 1000 = 0) " +
            "OR EXISTS(SELECT 1 FROM dismissed_sms WHERE bodyHash = :bodyHash AND sentAt BETWEEN :from AND :to AND sentAt % 1000 = 0)",
    )
    suspend fun liveCopyExists(body: String, bodyHash: String, from: Long, to: Long): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun remember(sms: DismissedSmsEntity)

    @Query("SELECT * FROM transactions WHERE 1 = 1$LIVE ORDER BY occurredAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE status = :status$LIVE ORDER BY occurredAt DESC")
    fun observeByStatus(status: TxnStatus): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE categoryId IS NULL AND accountId IS NOT NULL AND type IN ('EXPENSE', 'INCOME', 'UNKNOWN_IN', 'UNKNOWN_OUT')$LIVE ORDER BY occurredAt")
    fun observeUncategorised(): Flow<List<TransactionEntity>>

    // instr instead of like so a percent sign in the search is only a percent sign
    @Query(
        "SELECT * FROM transactions WHERE (instr(lower(COALESCE(merchant, '') || ' ' || COALESCE(note, '') || ' ' || COALESCE(rawSms, '')), lower(:text)) > 0 " +
            "OR categoryId IN (SELECT id FROM categories WHERE instr(lower(name), lower(:text)) > 0) OR (:cents IS NOT NULL AND amountCents BETWEEN :cents AND :centsTo))$LIVE " +
            "ORDER BY occurredAt DESC LIMIT :limit",
    )
    fun observeSearch(text: String, cents: Long?, centsTo: Long?, limit: Int): Flow<List<TransactionEntity>>

    // what each unanswered repeat may be a copy of, however long ago that was
    @Query("SELECT * FROM transactions WHERE id IN (SELECT possibleDuplicateOf FROM transactions WHERE status = 'PENDING' AND possibleDuplicateOf IS NOT NULL)")
    fun observeRepeated(): Flow<List<TransactionEntity>>

    // everything that can still turn out to be a transfer, a possible repeat needs its own answer first
    @Query(
        "SELECT * FROM transactions WHERE (status = 'PENDING' OR categoryId IS NULL) AND transferGroupId IS NULL AND accountId IS NOT NULL AND amountCents > 0 " +
            "AND type IN ('EXPENSE', 'INCOME', 'UNKNOWN_IN', 'UNKNOWN_OUT') AND (status != 'PENDING' OR possibleDuplicateOf IS NULL)$LIVE ORDER BY occurredAt DESC",
    )
    fun observeUndecided(): Flow<List<TransactionEntity>>

    @Query("SELECT COUNT(*) FROM transactions WHERE status = :status$LIVE")
    fun observeCount(status: TxnStatus): Flow<Int>

    @Query("SELECT * FROM transactions WHERE occurredAt >= :start AND occurredAt < :end$LIVE ORDER BY occurredAt DESC")
    fun observeBetween(start: Long, end: Long): Flow<List<TransactionEntity>>

    @Query("SELECT MIN(occurredAt) FROM transactions WHERE 1 = 1$LIVE")
    fun observeEarliest(): Flow<Long?>

    // how far each balance moved up to when it was last known, a possible repeat did not move it a second time
    @Query(
        "SELECT t.accountId AS accountId, SUM(CASE WHEN t.type IN ('EXPENSE', 'TRANSFER_OUT', 'UNKNOWN_OUT') THEN -t.amountCents ELSE t.amountCents END) AS cents " +
            "FROM transactions t JOIN accounts a ON a.id = t.accountId WHERE t.occurredAt >= :from AND (a.balanceUpdatedAt IS NULL OR t.occurredAt <= a.balanceUpdatedAt) " +
            "AND (t.status != 'PENDING' OR t.possibleDuplicateOf IS NULL) GROUP BY t.accountId",
    )
    fun observeMovedSince(from: Long): Flow<List<AccountMoved>>

    @Query("SELECT * FROM transactions WHERE occurredAt >= :start AND occurredAt <= :end$LIVE")
    suspend fun getBetween(start: Long, end: Long): List<TransactionEntity>

    // inferred inflows can start long before the sms that revealed them
    @Query("SELECT * FROM transactions WHERE source = 'INFERRED' AND windowStart <= :at AND occurredAt >= :at$LIVE")
    suspend fun getInferredCovering(at: Long): List<TransactionEntity>

    @Query("SELECT COALESCE(SUM(CASE WHEN type IN ('EXPENSE', 'TRANSFER_OUT', 'UNKNOWN_OUT') THEN -amountCents ELSE amountCents END), 0) FROM transactions WHERE accountId = :accountId")
    suspend fun netForAccount(accountId: Long): Long

    @Query("SELECT id FROM transactions WHERE status = 'PENDING'")
    fun observePendingIds(): Flow<List<Long>>

    @Query("UPDATE transactions SET type = :type, transferGroupId = :groupId, categoryId = NULL, status = 'CONFIRMED' WHERE id = :id")
    suspend fun markTransfer(id: Long, type: TxnType, groupId: String)

    // what was already recorded for an account between two balances, money in counted as positive
    // a payment that is in there twice counts once, a hand entry with a balance is counted by its sms instead
    // an sms with a balance is only this late when the user moved its date, and the last balance already holds it
    @Query(
        "SELECT COALESCE(SUM(CASE WHEN type IN ('EXPENSE', 'TRANSFER_OUT', 'UNKNOWN_OUT') THEN -amountCents ELSE amountCents END), 0) " +
            "FROM transactions t WHERE accountId = :accountId AND occurredAt > :from AND occurredAt < :to " +
            "AND (source = 'INFERRED' OR balanceAfterCents IS NULL) AND (status != 'PENDING' OR possibleDuplicateOf IS NULL OR (balanceAfterCents IS NULL " +
            "AND EXISTS (SELECT 1 FROM transactions o WHERE o.id = t.possibleDuplicateOf AND o.source = 'MANUAL' AND o.balanceAfterCents IS NOT NULL)))",
    )
    suspend fun signedBetween(accountId: Long, from: Long, to: Long): Long

    @Query("SELECT * FROM transactions WHERE accountId = :accountId AND source = 'SMS' AND balanceAfterCents IS NOT NULL ORDER BY occurredAt DESC, id DESC LIMIT 1")
    suspend fun lastPrinted(accountId: Long): TransactionEntity?

    @Query(
        "SELECT EXISTS(SELECT 1 FROM transactions WHERE accountId = :accountId AND source = 'SMS' AND occurredAt = :at) " +
            "OR EXISTS(SELECT 1 FROM dismissed_sms WHERE sentAt = :at)",
    )
    suspend fun smsSentAt(accountId: Long, at: Long): Boolean

    // one already taken for another payment comes last, and only for a closer payment while nobody has answered yet
    @Query(
        "SELECT * FROM transactions t WHERE accountId = :accountId AND source = 'MANUAL' AND type IN (:types) AND amountCents = :amountCents " +
            "AND occurredAt BETWEEN :from AND :to AND (rawSms IS NULL OR (:printed AND EXISTS (SELECT 1 FROM transactions c WHERE c.possibleDuplicateOf = t.id " +
            "AND c.status = 'PENDING' AND c.balanceAfterCents IS NOT NULL AND ABS(c.occurredAt - t.occurredAt) > ABS(:at - t.occurredAt)))) " +
            "ORDER BY rawSms IS NOT NULL, ABS(occurredAt - :at) LIMIT 1",
    )
    suspend fun manualTwin(accountId: Long, types: List<TxnType>, amountCents: Long, at: Long, from: Long, to: Long, printed: Boolean): TransactionEntity?

    @Query(
        "SELECT * FROM transactions WHERE accountId = :accountId AND rawSms = :body AND balanceAfterCents IS NOT NULL " +
            "AND occurredAt BETWEEN :from AND :to ORDER BY source = 'MANUAL', occurredAt LIMIT 1",
    )
    suspend fun sameText(accountId: Long, body: String, from: Long, to: Long): TransactionEntity?

    // the newest charge shows where the user wants them, misc stands in until there is one
    @Query(
        "SELECT c.id FROM categories c LEFT JOIN transactions t ON t.categoryId = c.id AND t.type = 'EXPENSE' AND t.transferGroupId IS NOT NULL AND t.note = :note " +
            "WHERE c.kind = 'EXPENSE' AND c.isArchived = 0 AND (t.id IS NOT NULL OR c.iconKey = 'misc') " +
            "ORDER BY t.id IS NULL, t.occurredAt DESC, t.id DESC, c.sortOrder LIMIT 1",
    )
    suspend fun chargeCategory(note: String): Long?

    @Query("SELECT * FROM transactions WHERE transferGroupId = :groupId")
    suspend fun getByGroup(groupId: String): List<TransactionEntity>

    @Query("UPDATE transactions SET possibleDuplicateOf = NULL WHERE id = :id")
    suspend fun clearDuplicate(id: Long)

    @Query("UPDATE transactions SET possibleDuplicateOf = :of, status = 'PENDING' WHERE id = :id")
    suspend fun markDuplicate(id: Long, of: Long)

    // a refund prints the same amount or only names the shop when some of it comes back
    @Query(
        "SELECT * FROM transactions WHERE accountId = :accountId AND type = 'EXPENSE' AND source = 'SMS' AND occurredAt BETWEEN :from AND :to " +
            "AND (amountCents = :amountCents OR (amountCents > :amountCents AND merchant = :merchant COLLATE NOCASE)) " +
            "ORDER BY amountCents = :amountCents AND merchant IS :merchant DESC, amountCents = :amountCents DESC, occurredAt DESC LIMIT 1",
    )
    suspend fun paidBefore(accountId: Long, amountCents: Long, merchant: String?, from: Long, to: Long): TransactionEntity?

    // the next closest payment that can still be the hand entry made at :at
    @Query(
        "SELECT * FROM transactions WHERE accountId = :accountId AND source = 'SMS' AND status = 'PENDING' AND possibleDuplicateOf IS NULL AND balanceAfterCents IS NOT NULL " +
            "AND type = :type AND amountCents = :amountCents AND occurredAt BETWEEN :from AND :to AND ABS(occurredAt - :at) > :distance ORDER BY ABS(occurredAt - :at) LIMIT 1",
    )
    suspend fun nextReport(accountId: Long, type: TxnType, amountCents: Long, at: Long, distance: Long, from: Long, to: Long): TransactionEntity?

    @Query("UPDATE transactions SET possibleDuplicateOf = NULL WHERE possibleDuplicateOf = :id AND status = 'PENDING'")
    suspend fun clearDuplicatesOf(id: Long)

    @Query("SELECT * FROM transactions WHERE possibleDuplicateOf = :id ORDER BY occurredAt, id")
    suspend fun getDuplicatesOf(id: Long): List<TransactionEntity>

    @Query("UPDATE transactions SET rawSms = :sms, balanceAfterCents = :balance WHERE id = :id")
    suspend fun setReported(id: Long, sms: String?, balance: Long?)

    @Query("SELECT * FROM transactions WHERE accountId = :accountId ORDER BY occurredAt DESC")
    fun observeForAccount(accountId: Long): Flow<List<TransactionEntity>>

    @Query("SELECT COUNT(*) FROM transactions WHERE categoryId = :categoryId")
    suspend fun countForCategory(categoryId: Long): Int

    @Query("SELECT COUNT(*) FROM transactions WHERE categoryId = :categoryId AND accountId IS :accountId AND type = :type AND amountCents = :amountCents AND status = 'CONFIRMED'")
    suspend fun countSame(categoryId: Long, accountId: Long?, type: TxnType, amountCents: Long): Int

    @Query("SELECT categoryId FROM transactions WHERE categoryId IS NOT NULL AND type IN (:types) AND occurredAt >= :since$LIVE GROUP BY categoryId ORDER BY COUNT(*) DESC")
    suspend fun mostUsedCategoryIds(types: List<TxnType>, since: Long): List<Long>

    @Query("UPDATE transactions SET categoryId = :to WHERE categoryId = :from")
    suspend fun moveCategory(from: Long, to: Long)

    @Query("UPDATE transactions SET goalId = :goalId WHERE id = :id")
    suspend fun setGoal(id: Long, goalId: Long?)

    @Query("SELECT COUNT(*) FROM transactions WHERE ruleId = :ruleId AND status = 'CONFIRMED' AND categoryId IS NOT NULL")
    suspend fun countConfirmedFromRule(ruleId: Long): Int

    // a possible repeat still needs an answer or it would count twice
    @Query("UPDATE transactions SET status = 'CONFIRMED', categoryId = NULL WHERE status = 'PENDING' AND amountCents > 0 AND possibleDuplicateOf IS NULL AND occurredAt < :before$LIVE")
    suspend fun confirmPendingBefore(before: Long): Int

    @Query("UPDATE transactions SET status = 'CONFIRMED', categoryId = NULL WHERE status = 'PENDING' AND amountCents > 0 AND possibleDuplicateOf IS NULL AND id IN (:ids)")
    suspend fun confirmPending(ids: List<Long>)

    @Query("UPDATE transactions SET accountId = :accountId WHERE id = :id")
    suspend fun setAccount(id: Long, accountId: Long)

    @Query("UPDATE transactions SET categoryId = :categoryId, status = :status WHERE id = :id")
    suspend fun setCategory(id: Long, categoryId: Long?, status: TxnStatus)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface UnmatchedSmsDao {
    @Insert
    suspend fun insert(sms: UnmatchedSmsEntity): Long

    @Query("SELECT * FROM unmatched_sms ORDER BY sentAt DESC")
    fun observeAll(): Flow<List<UnmatchedSmsEntity>>

    @Query("SELECT * FROM unmatched_sms WHERE id = :id")
    suspend fun getById(id: Long): UnmatchedSmsEntity?

    @Query("SELECT * FROM unmatched_sms WHERE sender = :sender COLLATE NOCASE ORDER BY sentAt")
    suspend fun getBySenderOldestFirst(sender: String): List<UnmatchedSmsEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM unmatched_sms WHERE smsHash = :hash)")
    suspend fun hashExists(hash: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun remember(sms: DismissedSmsEntity)

    @Query("DELETE FROM unmatched_sms WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface CategoryRuleDao {
    @Insert
    suspend fun insert(rule: CategoryRuleEntity): Long

    @Update
    suspend fun update(rule: CategoryRuleEntity)

    @Query("SELECT * FROM category_rules ORDER BY sortOrder, id")
    fun observeAll(): Flow<List<CategoryRuleEntity>>

    @Query("SELECT * FROM category_rules ORDER BY sortOrder, id")
    suspend fun getAll(): List<CategoryRuleEntity>

    @Query("SELECT * FROM category_rules WHERE id = :id")
    suspend fun get(id: Long): CategoryRuleEntity?

    @Query(
        "SELECT r.*, c.kind AS kind FROM category_rules r JOIN categories c ON c.id = r.categoryId " +
            "WHERE r.enabled = 1 AND c.isArchived = 0 ORDER BY r.sortOrder, r.id",
    )
    suspend fun getActive(): List<ActiveCategoryRule>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM category_rules")
    suspend fun nextSortOrder(): Int

    @Query("UPDATE category_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM category_rules WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE category_rules SET categoryId = :to WHERE categoryId = :from")
    suspend fun moveCategory(from: Long, to: Long)

    @Query("DELETE FROM category_rules WHERE categoryId = :categoryId")
    suspend fun deleteForCategory(categoryId: Long)
}

data class GoalSum(val goalId: Long, val total: Long)

data class GoalLink(val goalId: Long, val amountCents: Long, val occurredAt: Long)

@Dao
interface GoalDao {
    @Query("SELECT * FROM goals WHERE isArchived = 0 ORDER BY createdAt, id")
    fun observeActive(): Flow<List<GoalEntity>>

    // both sides of a transfer can carry the goal, the money only moved once
    @Query(
        "SELECT goalId, SUM(amountCents) AS total FROM transactions t WHERE goalId IS NOT NULL AND (status != 'PENDING' OR possibleDuplicateOf IS NULL) AND NOT (type = 'TRANSFER_IN' " +
            "AND EXISTS (SELECT 1 FROM transactions o WHERE o.transferGroupId = t.transferGroupId AND o.type = 'TRANSFER_OUT' AND o.goalId = t.goalId)) GROUP BY goalId",
    )
    fun observeSums(): Flow<List<GoalSum>>

    // the same payments as the sums, with the day each was sent
    @Query(
        "SELECT goalId, amountCents, occurredAt FROM transactions t WHERE goalId IS NOT NULL AND (status != 'PENDING' OR possibleDuplicateOf IS NULL) AND NOT (type = 'TRANSFER_IN' " +
            "AND EXISTS (SELECT 1 FROM transactions o WHERE o.transferGroupId = t.transferGroupId AND o.type = 'TRANSFER_OUT' AND o.goalId = t.goalId))",
    )
    fun observeLinks(): Flow<List<GoalLink>>

    @Query("SELECT * FROM goal_moves ORDER BY at, id")
    fun observeMoves(): Flow<List<GoalMoveEntity>>

    @Insert
    suspend fun insertMove(move: GoalMoveEntity): Long

    @Query("DELETE FROM goal_moves WHERE goalId = :id")
    suspend fun deleteMoves(id: Long)

    @Query("UPDATE goals SET plannedPaymentId = NULL WHERE plannedPaymentId = :plannedPaymentId")
    suspend fun unlinkPlannedPayment(plannedPaymentId: Long)

    @Query("SELECT * FROM goals WHERE id = :id")
    suspend fun get(id: Long): GoalEntity?

    @Insert
    suspend fun insert(goal: GoalEntity): Long

    @Update
    suspend fun update(goal: GoalEntity)

    @Query("DELETE FROM goals WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE transactions SET goalId = NULL WHERE goalId = :id")
    suspend fun unlinkTransactions(id: Long)
}

@Dao
interface PlannedPaymentDao {
    @Query("SELECT * FROM planned_payments ORDER BY id")
    fun observeAll(): Flow<List<PlannedPaymentEntity>>

    @Insert
    suspend fun insert(payment: PlannedPaymentEntity): Long

    @Update
    suspend fun update(payment: PlannedPaymentEntity)

    @Query("UPDATE planned_payments SET paidThroughDay = :day WHERE id = :id")
    suspend fun setPaidThrough(id: Long, day: Long)

    @Query("UPDATE planned_payments SET categoryId = :to WHERE categoryId = :from")
    suspend fun moveCategory(from: Long, to: Long?)

    @Query("DELETE FROM planned_payments WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface TagDao {
    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("SELECT * FROM transaction_tags")
    fun observeLinks(): Flow<List<TransactionTagEntity>>

    @Query("SELECT tagId FROM transaction_tags WHERE transactionId = :transactionId")
    suspend fun tagIdsFor(transactionId: Long): List<Long>

    @Query("SELECT * FROM tags WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findByName(name: String): TagEntity?

    @Insert
    suspend fun insert(tag: TagEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun link(links: List<TransactionTagEntity>)

    @Query("DELETE FROM transaction_tags WHERE transactionId = :transactionId")
    suspend fun clearFor(transactionId: Long)

    @Query("DELETE FROM transaction_tags WHERE tagId = :tagId")
    suspend fun unlinkTag(tagId: Long)

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun delete(id: Long)
}

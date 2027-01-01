package com.balanz.core.database

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Direction
import com.balanz.core.model.TxnSource
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val iconKey: String?,
    val sender: String?,
    val accountSuffix: String?,
    val balanceCents: Long?,
    val balanceUpdatedAt: Long?,
    val isArchived: Boolean = false,
    @ColumnInfo(defaultValue = "0") val isCredit: Boolean = false,
    // only set when the user corrects the balance, an sms or a hand entry leaves it alone
    val countedAt: Long? = null,
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: CategoryKind,
    val iconKey: String,
    val colorHex: String,
    val monthlyBudgetCents: Long? = null,
    val sortOrder: Int,
    val isArchived: Boolean = false,
    // a draft the user has not accepted yet so it never counts as a budget
    val suggestedBudgetCents: Long? = null,
    // paid once a cycle like rent so it stays out of the daily amount and the spending pace
    @ColumnInfo(defaultValue = "0") val isFixed: Boolean = false,
    // null on budgets older than this column, those count as set long ago
    val budgetSetAt: Long? = null,
)

// what a budget used to be, so leftovers are worked out from the budget of that month
@Entity(tableName = "budget_changes", indices = [Index("categoryId")])
data class BudgetChangeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long,
    val cents: Long?,
    val setAt: Long,
)

@Entity(tableName = "sms_rules", indices = [Index("sender")])
data class SmsRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sender: String,
    val template: String,
    val direction: Direction,
    val askTransfer: Boolean = false,
    val defaultCategoryId: Long? = null,
    val autoConfirm: Boolean = false,
    val priority: Int = 50,
    val isEnabled: Boolean = true,
    val packId: String? = null,
    val updatedAt: Long,
)

@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["smsHash"], unique = true),
        // every message asks what its account held around that time, without the date an import slows down as it grows
        Index("accountId", "occurredAt"),
        Index("categoryId"),
        Index("occurredAt"),
        Index("goalId"),
        Index("ruleId"),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    // null until the user picks an account in the inbox
    val accountId: Long?,
    val type: TxnType,
    val amountCents: Long,
    val categoryId: Long? = null,
    val status: TxnStatus,
    val source: TxnSource,
    val occurredAt: Long,
    val windowStart: Long? = null,
    val balanceAfterCents: Long? = null,
    val transferGroupId: String? = null,
    val ruleId: Long? = null,
    val merchant: String? = null,
    val note: String? = null,
    val rawSms: String? = null,
    // sqlite allows many nulls under a unique index so manual entries never collide
    val smsHash: String? = null,
    val goalId: Long? = null,
    // an sms that arrived after its money was already explained some other way
    val possibleDuplicateOf: Long? = null,
)

@Entity(tableName = "goals")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val targetCents: Long,
    // money put aside by hand, on top of the payments sent to the goal
    val manualCents: Long = 0,
    val createdAt: Long,
    val isArchived: Boolean = false,
    val targetDay: Long? = null,
    val plannedPaymentId: Long? = null,
    val repeatMonths: Int? = null,
    val linkedAt: Long? = null,
)

@Entity(tableName = "goal_moves", indices = [Index("goalId")])
data class GoalMoveEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goalId: Long,
    val cents: Long,
    val at: Long,
)

@Entity(tableName = "planned_payments")
data class PlannedPaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val amountCents: Long?,
    val dayOfMonth: Int,
    val categoryId: Long?,
    val cardAccountId: Long?,
    val paidThroughDay: Long?,
    val createdAt: Long,
)

@Entity(tableName = "tags", indices = [Index(value = ["name"], unique = true)])
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
)

@Entity(tableName = "transaction_tags", primaryKeys = ["transactionId", "tagId"], indices = [Index("tagId")])
data class TransactionTagEntity(val transactionId: Long, val tagId: Long)

@Entity(tableName = "unmatched_sms", indices = [Index(value = ["smsHash"], unique = true)])
data class UnmatchedSmsEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sender: String,
    val body: String,
    val receivedAt: Long,
    // kept so reprocessing can rebuild the same hash
    val sentAt: Long,
    val smsHash: String,
)

// only hashes are kept so a message the user removed cannot be read back
@Entity(tableName = "dismissed_sms")
data class DismissedSmsEntity(
    @PrimaryKey val smsHash: String,
    val bodyHash: String,
    val sentAt: Long,
)

@Entity(tableName = "category_rules", indices = [Index("categoryId")])
data class CategoryRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val categoryId: Long,
    // conditions are a json list so new kinds of condition need no schema change
    val conditions: String,
    val matchAll: Boolean,
    val enabled: Boolean,
    val sortOrder: Int,
    val createdAt: Long,
)

data class ActiveCategoryRule(
    @Embedded val rule: CategoryRuleEntity,
    val kind: CategoryKind,
)

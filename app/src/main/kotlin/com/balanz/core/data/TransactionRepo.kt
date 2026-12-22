package com.balanz.core.data

import com.balanz.core.common.smsBodyHash
import com.balanz.core.database.DismissedSmsEntity
import com.balanz.core.database.TransactionDao
import com.balanz.core.database.toEntity
import com.balanz.core.database.toModel
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnStatus
import com.balanz.core.model.TxnType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject

class TransactionRepo @Inject constructor(
    private val dao: TransactionDao,
    private val tx: DbTransaction,
) {
    fun observeRecent(limit: Int = 20): Flow<List<Transaction>> = dao.observeRecent(limit).map(::models)

    fun observePending(): Flow<List<Transaction>> = dao.observeByStatus(TxnStatus.PENDING).map(::models)

    fun observePendingCount(): Flow<Int> = dao.observeCount(TxnStatus.PENDING)

    fun observeBetween(start: Long, end: Long): Flow<List<Transaction>> = dao.observeBetween(start, end).map(::models)

    fun observeForAccount(accountId: Long): Flow<List<Transaction>> = dao.observeForAccount(accountId).map(::models)

    suspend fun get(id: Long): Transaction? = dao.getById(id)?.toModel()

    suspend fun all(): List<Transaction> = models(dao.getAll())

    suspend fun hashExists(hash: String): Boolean = dao.hashExists(hash)

    // for phones that only know when a message was received, not when it was sent
    suspend fun liveCopyExists(body: String, receivedAt: Long): Boolean =
        dao.liveCopyExists(body, smsBodyHash(body), receivedAt - DELIVERY_MILLIS, receivedAt)

    suspend fun insert(txn: Transaction): Long {
        require(txn.amountCents > 0) { "amount must be positive" }
        return dao.insert(txn.toEntity())
    }

    suspend fun update(txn: Transaction) = dao.update(txn.toEntity())

    suspend fun setCategory(id: Long, categoryId: Long?, confirm: Boolean) =
        dao.setCategory(id, categoryId, if (confirm) TxnStatus.CONFIRMED else TxnStatus.PENDING)

    suspend fun delete(id: Long) = tx {
        val txn = dao.getById(id) ?: return@tx
        if (txn.smsHash != null) dao.remember(DismissedSmsEntity(txn.smsHash, smsBodyHash(txn.rawSms.orEmpty()), txn.occurredAt))
        dao.delete(id)
    }

    fun observePendingIds(): Flow<List<Long>> = dao.observePendingIds()

    suspend fun gapsCovering(accountId: Long, at: Long): List<Transaction> = models(dao.getGapsCovering(accountId, at))

    suspend fun transferPartner(txn: Transaction): Transaction? = txn.transferGroupId?.let { dao.getTransferPartner(it, txn.id) }?.toModel()

    suspend fun netForAccount(accountId: Long): Long = dao.netForAccount(accountId)

    suspend fun moveTags(from: Long, to: Long) = dao.moveTags(from, to)

    suspend fun setGoal(id: Long, goalId: Long?) = dao.setGoal(id, goalId)

    // the category decides the type so an unknown gap becomes a plain expense or income once it is explained
    suspend fun confirmCategory(id: Long, category: Category) = tx {
        val txn = dao.getById(id)?.toModel() ?: return@tx
        val type = if (category.kind == CategoryKind.EXPENSE) TxnType.EXPENSE else TxnType.INCOME
        dao.update(txn.copy(type = type, categoryId = category.id, status = TxnStatus.CONFIRMED, transferGroupId = null).toEntity())
    }

    // a notification can outlive the decision the user already made in the app
    suspend fun confirmIfPending(id: Long, category: Category) = tx {
        if (dao.getById(id)?.status == TxnStatus.PENDING) confirmCategory(id, category)
    }

    // a transfer whose other side never shows up in an sms still leaves spending and income totals
    suspend fun markTransfer(id: Long) = tx {
        val txn = dao.getById(id)?.toModel() ?: return@tx
        dao.markTransfer(id, if (txn.type.isOutflow) TxnType.TRANSFER_OUT else TxnType.TRANSFER_IN, UUID.randomUUID().toString())
    }

    suspend fun between(start: Long, end: Long): List<Transaction> = models(dao.getBetween(start, end))

    suspend fun inferredCovering(at: Long): List<Transaction> = models(dao.getInferredCovering(at))

    suspend fun mostUsedCategoryIds(types: List<TxnType>, since: Long): List<Long> = dao.mostUsedCategoryIds(types, since)

    suspend fun countSame(categoryId: Long, accountId: Long?, type: TxnType, amountCents: Long): Int =
        dao.countSame(categoryId, accountId, type, amountCents)

    suspend fun setAccount(id: Long, accountId: Long) = dao.setAccount(id, accountId)

    suspend fun confirmedFromRule(ruleId: Long): Int = dao.countConfirmedFromRule(ruleId)

    suspend fun confirmPendingBefore(before: Long): Int = dao.confirmPendingBefore(before)

    // both sides share a group id and drop out of spending and income totals
    suspend fun linkTransfer(outflowId: Long, inflowId: Long): String = tx {
        val groupId = UUID.randomUUID().toString()
        dao.markTransfer(outflowId, TxnType.TRANSFER_OUT, groupId)
        dao.markTransfer(inflowId, TxnType.TRANSFER_IN, groupId)
        groupId
    }

    private companion object {
        const val DELIVERY_MILLIS = 10 * 60 * 1000L
    }

    private fun models(list: List<com.balanz.core.database.TransactionEntity>) = list.map { it.toModel() }
}

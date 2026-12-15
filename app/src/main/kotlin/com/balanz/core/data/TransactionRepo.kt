package com.balanz.core.data

import com.balanz.core.database.TransactionDao
import com.balanz.core.database.toEntity
import com.balanz.core.database.toModel
import com.balanz.core.model.Transaction
import com.balanz.core.model.TxnStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class TransactionRepo @Inject constructor(
    private val dao: TransactionDao,
) {
    fun observeRecent(limit: Int = 20): Flow<List<Transaction>> = dao.observeRecent(limit).map(::models)

    fun observePending(): Flow<List<Transaction>> = dao.observeByStatus(TxnStatus.PENDING).map(::models)

    fun observePendingCount(): Flow<Int> = dao.observeCount(TxnStatus.PENDING)

    fun observeBetween(start: Long, end: Long): Flow<List<Transaction>> = dao.observeBetween(start, end).map(::models)

    fun observeForAccount(accountId: Long): Flow<List<Transaction>> = dao.observeForAccount(accountId).map(::models)

    suspend fun get(id: Long): Transaction? = dao.getById(id)?.toModel()

    suspend fun hashExists(hash: String): Boolean = dao.hashExists(hash)

    suspend fun insert(txn: Transaction): Long {
        require(txn.amountCents > 0) { "amount must be positive" }
        return dao.insert(txn.toEntity())
    }

    suspend fun update(txn: Transaction) = dao.update(txn.toEntity())

    suspend fun setCategory(id: Long, categoryId: Long?, confirm: Boolean) =
        dao.setCategory(id, categoryId, if (confirm) TxnStatus.CONFIRMED else TxnStatus.PENDING)

    suspend fun delete(id: Long) = dao.delete(id)

    private fun models(list: List<com.balanz.core.database.TransactionEntity>) = list.map { it.toModel() }
}

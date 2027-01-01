package com.balanz.core.data

import androidx.room.withTransaction
import com.balanz.core.database.AppDatabase
import com.balanz.core.database.toEntity
import com.balanz.core.database.toModel
import com.balanz.core.model.PlannedPayment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject

class PlannedPaymentRepo @Inject constructor(private val db: AppDatabase, private val clock: Clock) {
    private val dao = db.plannedPaymentDao()

    fun observeAll(): Flow<List<PlannedPayment>> = dao.observeAll().map { list -> list.map { it.toModel() } }

    suspend fun add(payment: PlannedPayment): Long {
        require(payment.dayOfMonth in 1..31) { "day must be 1 to 31" }
        return dao.insert(payment.copy(id = 0, createdAt = clock.now()).toEntity())
    }

    // the form can be older than what was marked as paid since
    suspend fun update(payment: PlannedPayment) = db.withTransaction {
        val paid = dao.observeAll().first().firstOrNull { it.id == payment.id }?.paidThroughDay
        dao.update(payment.toEntity().copy(paidThroughDay = paid))
    }

    suspend fun markPaid(id: Long, due: LocalDate) = dao.setPaidThrough(id, due.toEpochDay())

    // a pot for it stays with what is in it and becomes a pot of its own
    suspend fun delete(id: Long) = db.withTransaction {
        db.goalDao().unlinkPlannedPayment(id)
        dao.delete(id)
    }
}

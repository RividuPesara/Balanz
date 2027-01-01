package com.balanz.core.data

import com.balanz.core.database.AppDatabase
import com.balanz.core.database.toEntity
import com.balanz.core.database.toModel
import com.balanz.core.model.PlannedPayment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject

class PlannedPaymentRepo @Inject constructor(db: AppDatabase, private val clock: Clock) {
    private val dao = db.plannedPaymentDao()

    fun observeAll(): Flow<List<PlannedPayment>> = dao.observeAll().map { list -> list.map { it.toModel() } }

    suspend fun add(payment: PlannedPayment): Long {
        require(payment.dayOfMonth in 1..31) { "day must be 1 to 31" }
        return dao.insert(payment.copy(id = 0, createdAt = clock.now()).toEntity())
    }

    suspend fun update(payment: PlannedPayment) = dao.update(payment.toEntity())

    suspend fun markPaid(id: Long, due: LocalDate) = dao.setPaidThrough(id, due.toEpochDay())

    suspend fun delete(id: Long) = dao.delete(id)
}

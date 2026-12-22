package com.balanz.core.data

import com.balanz.core.common.smsBodyHash
import com.balanz.core.database.DismissedSmsEntity
import com.balanz.core.database.UnmatchedSmsDao
import com.balanz.core.database.toEntity
import com.balanz.core.database.toModel
import com.balanz.core.model.UnmatchedSms
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class UnmatchedSmsRepo @Inject constructor(
    private val dao: UnmatchedSmsDao,
) {
    fun observeAll(): Flow<List<UnmatchedSms>> = dao.observeAll().map { list -> list.map { it.toModel() } }

    suspend fun get(id: Long): UnmatchedSms? = dao.getById(id)?.toModel()

    suspend fun forSenderOldestFirst(sender: String): List<UnmatchedSms> =
        dao.getBySenderOldestFirst(sender).map { it.toModel() }

    suspend fun delete(id: Long) = dao.delete(id)

    // unlike delete this also keeps the message from coming back with the next import
    suspend fun dismiss(id: Long) {
        val sms = dao.getById(id) ?: return
        dao.remember(DismissedSmsEntity(sms.smsHash, smsBodyHash(sms.body), sms.sentAt))
        dao.delete(id)
    }

    suspend fun hashExists(hash: String): Boolean = dao.hashExists(hash)

    suspend fun insert(sms: UnmatchedSms): Long = dao.insert(sms.toEntity())
}

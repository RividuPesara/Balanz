package com.balanz.core.data

import com.balanz.core.database.AccountDao
import com.balanz.core.database.toEntity
import com.balanz.core.database.toModel
import com.balanz.core.model.Account
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class AccountRepo @Inject constructor(
    private val dao: AccountDao,
    private val clock: Clock,
) {
    fun observeActive(): Flow<List<Account>> = dao.observeActive().map { list -> list.map { it.toModel() } }

    fun observeAll(): Flow<List<Account>> = dao.observeAll().map { list -> list.map { it.toModel() } }

    suspend fun get(id: Long): Account? = dao.getById(id)?.toModel()

    suspend fun forSender(sender: String): List<Account> = dao.getBySender(sender).map { it.toModel() }

    suspend fun activeSenders(): List<String> = dao.activeSenders()

    // a starting balance counts as known from now so older sms cannot reconcile against it
    suspend fun add(account: Account): Long {
        val clean = account.copy(
            sender = account.sender?.trim()?.ifEmpty { null },
            accountSuffix = account.accountSuffix?.filter(Char::isDigit)?.ifEmpty { null },
            balanceUpdatedAt = if (account.balanceCents != null) clock.now() else null,
        )
        return dao.insert(clean.toEntity())
    }

    // leaves the balance alone because a bank sms may have moved it while the form was open
    suspend fun updateDetails(id: Long, name: String, iconKey: String?, sender: String?, suffix: String?, isCredit: Boolean = false) =
        dao.updateDetails(id, name, iconKey, sender, suffix, isCredit)

    // the user counted the money, so older hand entries no longer change it
    suspend fun countBalance(id: Long, cents: Long) = dao.countBalance(id, cents, clock.now())

    suspend fun setArchived(id: Long, archived: Boolean) = dao.setArchived(id, archived)

    suspend fun isArchivedSender(sender: String): Boolean = dao.archivedSenderExists(sender)

    suspend fun updateBalance(id: Long, cents: Long?, at: Long?) = dao.updateBalance(id, cents, at)
}

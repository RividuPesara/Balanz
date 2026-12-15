package com.balanz.core.data

import androidx.room.withTransaction
import com.balanz.core.database.AppDatabase
import com.balanz.core.database.TagEntity
import com.balanz.core.database.TransactionTagEntity
import com.balanz.core.database.toModel
import com.balanz.core.model.Tag
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class TagRepo @Inject constructor(
    private val db: AppDatabase,
    private val clock: Clock,
) {
    private val dao = db.tagDao()

    fun observeAll(): Flow<List<Tag>> = dao.observeAll().map { list -> list.map { it.toModel() } }

    // tag ids for every tagged transaction
    fun observeLinks(): Flow<Map<Long, Set<Long>>> = dao.observeLinks().map { links ->
        links.groupBy({ it.transactionId }, { it.tagId }).mapValues { it.value.toSet() }
    }

    suspend fun tagIdsFor(transactionId: Long): Set<Long> = dao.tagIdsFor(transactionId).toSet()

    // the same name in another case reuses the existing tag
    suspend fun findOrCreate(name: String): Tag {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "tag needs a name" }
        return db.withTransaction {
            dao.findByName(clean)?.toModel() ?: Tag(dao.insert(TagEntity(name = clean, createdAt = clock.now())), clean)
        }
    }

    suspend fun setTags(transactionId: Long, tagIds: Set<Long>) = db.withTransaction {
        dao.clearFor(transactionId)
        dao.link(tagIds.map { TransactionTagEntity(transactionId, it) })
    }

    suspend fun delete(id: Long) = db.withTransaction {
        dao.unlinkTag(id)
        dao.delete(id)
    }
}

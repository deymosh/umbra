package com.umbra.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.umbra.app.data.db.entities.DraftEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DraftDao {

    @Query("SELECT * FROM drafts WHERE accountPubkey = :accountPubkey AND deleted = 0 ORDER BY updatedAtMillis DESC")
    fun observeVisible(accountPubkey: String): Flow<List<DraftEntity>>

    @Query("SELECT * FROM drafts WHERE accountPubkey = :accountPubkey AND id = :id")
    suspend fun get(accountPubkey: String, id: String): DraftEntity?

    @Query(
        "SELECT * FROM drafts WHERE accountPubkey = :accountPubkey AND replyToEventId = :replyToEventId " +
            "AND deleted = 0 ORDER BY updatedAtMillis DESC LIMIT 1"
    )
    suspend fun findReply(accountPubkey: String, replyToEventId: String): DraftEntity?

    @Query("SELECT * FROM drafts WHERE accountPubkey = :accountPubkey AND dirty = 1")
    suspend fun pending(accountPubkey: String): List<DraftEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DraftEntity)

    @Query("DELETE FROM drafts WHERE accountPubkey = :accountPubkey AND id = :id")
    suspend fun delete(accountPubkey: String, id: String)

    @Query("DELETE FROM drafts")
    suspend fun deleteAll()
}

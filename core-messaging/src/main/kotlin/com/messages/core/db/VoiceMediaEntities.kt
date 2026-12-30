package com.messages.core.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/** Opaque bookkeeping only. PDU content stays in the app-private file. */
@Entity(tableName = "mms_receive_queue")
data class PendingMmsEntity(
    @PrimaryKey val token: String,
    val fileName: String,
    val createdAt: Long,
    val state: String,
    val messageId: Long? = null,
)

@Dao
interface PendingMmsDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(row: PendingMmsEntity): Long

    @Query("SELECT * FROM mms_receive_queue WHERE token = :token LIMIT 1")
    suspend fun byToken(token: String): PendingMmsEntity?

    @Query("SELECT * FROM mms_receive_queue ORDER BY createdAt, token")
    suspend fun all(): List<PendingMmsEntity>

    @Query("UPDATE mms_receive_queue SET state = :state, messageId = :messageId WHERE token = :token")
    suspend fun updateState(token: String, state: String, messageId: Long?): Int

    @Query("UPDATE mms_receive_queue SET state = :state, messageId = :messageId WHERE token = :token AND state = 'STAGED' AND messageId IS NULL")
    suspend fun markVerified(token: String, state: String, messageId: Long): Int

    @Query("DELETE FROM mms_receive_queue WHERE token = :token AND state = :state AND messageId = :messageId")
    suspend fun deleteVerified(token: String, state: String, messageId: Long): Int

    @Query("DELETE FROM mms_receive_queue WHERE token = :token AND state = 'STAGED' AND messageId IS NULL")
    suspend fun deleteStaged(token: String): Int

    @Query("DELETE FROM mms_receive_queue WHERE token = :token")
    suspend fun delete(token: String): Int
}

/** Ownership data for a protected bundle; wrapped keys never contain plaintext media. */
@Entity(tableName = "voice_media_assets")
data class VoiceMediaAssetEntity(
    @PrimaryKey val messageId: Long,
    val fileName: String,
    val wrappedKey: String,
    val keyScope: String,
)

/** Durable move/recovery journal; rows never contain a message body or address. */
@Entity(tableName = "voice_media_operations")
data class VoiceMediaOperationEntity(
    @PrimaryKey val operationId: String,
    val messageId: Long?,
    val stagedFileName: String,
    val wrappedKey: String,
    val targetScope: String,
    val state: String,
)

@Dao
interface MediaMoveDao {
    @Insert
    suspend fun track(operation: VoiceMediaOperationEntity)

    @Query("SELECT * FROM voice_media_operations WHERE state = 'MOVE_CLEANUP'")
    suspend fun pending(): List<VoiceMediaOperationEntity>

    @Query("DELETE FROM voice_media_operations WHERE operationId = :id")
    suspend fun finish(id: String)
}

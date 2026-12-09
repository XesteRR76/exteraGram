/*

 This is the source code of VlessGram / exteraGram for Android.

 Licensed under the GNU GPL v. 3 or later.

*/

package com.exteragram.messenger.api.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.exteragram.messenger.api.dto.DeletedMessageEntity
import com.exteragram.messenger.api.dto.EditedMessageEntity

data class DeletedKey(
    val dialogId: Long,
    val messageId: Int,
)

@Dao
interface AyuHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDeleted(items: List<DeletedMessageEntity>)

    @Query("SELECT dialogId, messageId FROM deleted_messages WHERE accountId = :accountId")
    suspend fun getDeletedKeys(accountId: Int): List<DeletedKey>

    @Query("SELECT * FROM deleted_messages WHERE accountId = :accountId ORDER BY deletedAt DESC LIMIT :limit")
    suspend fun getDeletedForAccount(accountId: Int, limit: Int = 500): List<DeletedMessageEntity>

    @Query("SELECT * FROM deleted_messages WHERE accountId = :accountId AND dialogId = :dialogId ORDER BY deletedAt DESC LIMIT :limit")
    suspend fun getDeletedForDialog(accountId: Int, dialogId: Long, limit: Int = 500): List<DeletedMessageEntity>

    @Query("DELETE FROM deleted_messages WHERE accountId = :accountId AND dialogId = :dialogId AND messageId IN (:messageIds)")
    suspend fun deleteDeletedEntries(accountId: Int, dialogId: Long, messageIds: List<Int>)

    @Query("DELETE FROM deleted_messages WHERE accountId = :accountId AND dialogId = :dialogId AND messageId = :messageId")
    suspend fun deleteDeletedEntry(accountId: Int, dialogId: Long, messageId: Int)

    @Query("SELECT COUNT(*) FROM deleted_messages WHERE accountId = :accountId")
    suspend fun countDeleted(accountId: Int): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEdit(entry: EditedMessageEntity)

    @Query("SELECT * FROM edited_messages WHERE accountId = :accountId AND dialogId = :dialogId AND messageId = :messageId ORDER BY versionId ASC")
    suspend fun getEditHistory(accountId: Int, dialogId: Long, messageId: Int): List<EditedMessageEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM edited_messages WHERE accountId = :accountId AND dialogId = :dialogId AND messageId = :messageId)")
    suspend fun hasEditHistory(accountId: Int, dialogId: Long, messageId: Int): Boolean

    @Query("SELECT DISTINCT dialogId, messageId FROM edited_messages WHERE accountId = :accountId")
    suspend fun getEditedKeys(accountId: Int): List<DeletedKey>

    @Query("SELECT COUNT(*) FROM edited_messages WHERE accountId = :accountId")
    suspend fun countEdits(accountId: Int): Int

    @Query("DELETE FROM deleted_messages")
    suspend fun clearDeleted()

    @Query("DELETE FROM edited_messages")
    suspend fun clearEdits()
}

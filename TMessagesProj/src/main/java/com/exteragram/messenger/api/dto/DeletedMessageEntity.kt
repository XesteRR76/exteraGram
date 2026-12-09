/*

 This is the source code of VlessGram / exteraGram for Android.

 Licensed under the GNU GPL v. 3 or later.

*/

package com.exteragram.messenger.api.dto

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "deleted_messages",
    primaryKeys = ["accountId", "dialogId", "messageId"],
    indices = [
        Index(value = ["accountId", "dialogId", "deletedAt"]),
        Index(value = ["accountId", "deletedAt"]),
    ],
)
data class DeletedMessageEntity(
    val accountId: Int,
    val dialogId: Long,
    val messageId: Int,
    val senderId: Long,
    val senderName: String,
    val text: String,
    val mediaType: String,
    val mediaPath: String?,
    val messageDate: Int,
    val deletedAt: Long,
)

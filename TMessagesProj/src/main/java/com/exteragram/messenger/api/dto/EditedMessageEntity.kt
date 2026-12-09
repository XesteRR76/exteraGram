/*

 This is the source code of VlessGram / exteraGram for Android.

 Licensed under the GNU GPL v. 3 or later.

*/

package com.exteragram.messenger.api.dto

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "edited_messages",
    primaryKeys = ["accountId", "dialogId", "messageId", "versionId"],
    indices = [
        Index(value = ["accountId", "dialogId", "messageId", "editDate"]),
        Index(value = ["accountId", "versionId"]),
    ],
)
data class EditedMessageEntity(
    val accountId: Int,
    val dialogId: Long,
    val messageId: Int,
    val versionId: Long,
    val senderId: Long,
    val text: String,
    val mediaType: String,
    val editDate: Int,
    val isOriginal: Boolean,
)

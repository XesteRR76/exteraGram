/*

 This is the source code of VlessGram / exteraGram for Android.

 Licensed under the GNU GPL v. 3 or later.

*/

package com.exteragram.messenger.ayu

import android.text.TextUtils
import android.util.Pair
import com.exteragram.messenger.keepAliveForDeletedMessages
import com.exteragram.messenger.saveDeletedMedia
import com.exteragram.messenger.saveDeletedMessages
import com.exteragram.messenger.saveMessagesHistory
import com.exteragram.messenger.api.db.ExteraDatabase
import com.exteragram.messenger.api.dto.DeletedMessageEntity
import com.exteragram.messenger.api.dto.EditedMessageEntity
import com.exteragram.messenger.utils.backgroundScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.ChatObject
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.tgnet.TLRPC
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.function.Consumer

object AyuHistoryController {
    private val scope = backgroundScope()
    private val deletedCache = ConcurrentHashMap<Int, ConcurrentHashMap<Long, MutableSet<Int>>>()
    private val editedCache = ConcurrentHashMap<Int, ConcurrentHashMap<Long, MutableSet<Int>>>()
    private val loadedAccounts = ConcurrentHashMap.newKeySet<Int>()
    private val loadLocks = ConcurrentHashMap<Int, Any>()
    private val versionCounter = AtomicLong(System.currentTimeMillis())

    private fun nextVersionId(): Long =
        versionCounter.updateAndGet { prev ->
            val now = System.currentTimeMillis()
            if (now > prev) now else prev + 1L
        }

    private fun accountDeletedMap(accountId: Int): ConcurrentHashMap<Long, MutableSet<Int>> =
        deletedCache.computeIfAbsent(accountId) { ConcurrentHashMap() }

    private fun accountEditedMap(accountId: Int): ConcurrentHashMap<Long, MutableSet<Int>> =
        editedCache.computeIfAbsent(accountId) { ConcurrentHashMap() }

    @JvmStatic
    fun preloadAsync(accountId: Int) {
        if (loadedAccounts.contains(accountId)) return
        scope.launch {
            ensureLoaded(accountId)
        }
    }

    @JvmStatic
    fun ensureLoaded(accountId: Int) {
        if (loadedAccounts.contains(accountId)) return
        val lock = loadLocks.computeIfAbsent(accountId) { Any() }
        synchronized(lock) {
            if (loadedAccounts.contains(accountId)) return
            try {
                runBlocking(Dispatchers.IO) {
                    val dao = ExteraDatabase.getInstance().ayuHistoryDao()
                    val delMap = accountDeletedMap(accountId)
                    for (k in dao.getDeletedKeys(accountId)) {
                        delMap.computeIfAbsent(k.dialogId) { ConcurrentHashMap.newKeySet() }.add(k.messageId)
                    }
                    val editMap = accountEditedMap(accountId)
                    for (k in dao.getEditedKeys(accountId)) {
                        editMap.computeIfAbsent(k.dialogId) { ConcurrentHashMap.newKeySet() }.add(k.messageId)
                    }
                }
            } catch (t: Throwable) {
                FileLog.e(t)
            } finally {
                loadedAccounts.add(accountId)
            }
        }
    }

    @JvmStatic
    fun isDeleted(accountId: Int, dialogId: Long, messageId: Int): Boolean {
        if (dialogId == 0L || messageId == 0) return false
        ensureLoaded(accountId)
        return accountDeletedMap(accountId)[dialogId]?.contains(messageId) == true
    }

    @JvmStatic
    fun markDeletedInMemory(accountId: Int, dialogId: Long, messageIds: Collection<Int>?) {
        if (dialogId == 0L || messageIds.isNullOrEmpty()) return
        ensureLoaded(accountId)
        val set = accountDeletedMap(accountId).computeIfAbsent(dialogId) { ConcurrentHashMap.newKeySet() }
        for (id in messageIds) {
            if (id != 0) set.add(id)
        }
    }

    @JvmStatic
    fun hasEditHistorySync(accountId: Int, dialogId: Long, messageId: Int): Boolean {
        if (dialogId == 0L || messageId == 0) return false
        ensureLoaded(accountId)
        return accountEditedMap(accountId)[dialogId]?.contains(messageId) == true
    }

    @JvmStatic
    fun saveDeletedMessages(accountId: Int, dialogId: Long, messages: List<TLRPC.Message>?) {
        if (!saveDeletedMessages || dialogId == 0L || messages.isNullOrEmpty()) return
        ensureLoaded(accountId)
        val delSet = accountDeletedMap(accountId).computeIfAbsent(dialogId) { ConcurrentHashMap.newKeySet() }
        val nowMs = System.currentTimeMillis()
        val entities = ArrayList<DeletedMessageEntity>(messages.size)
        for (msg in messages) {
            if (msg == null || msg.id == 0) continue
            delSet.add(msg.id)
            val senderId = MessageObject.getFromChatId(msg)
            val senderName = resolveSenderName(accountId, msg, dialogId)
            val text = extractMessageText(msg)
            val mediaType = extractMediaType(msg)
            val mediaPath = if (saveDeletedMedia) copyMediaToArchive(accountId, dialogId, msg) else null
            entities.add(
                DeletedMessageEntity(
                    accountId = accountId,
                    dialogId = dialogId,
                    messageId = msg.id,
                    senderId = senderId,
                    senderName = senderName,
                    text = text,
                    mediaType = mediaType,
                    mediaPath = mediaPath,
                    messageDate = msg.date,
                    deletedAt = nowMs,
                )
            )
        }
        if (entities.isEmpty()) return
        scope.launch {
            try {
                ExteraDatabase.getInstance().ayuHistoryDao().upsertDeleted(entities)
            } catch (t: Throwable) {
                FileLog.e(t)
            }
        }
    }

    @JvmStatic
    fun preloadMediaIfNeeded(accountId: Int, msg: TLRPC.Message?) {
        if (!saveDeletedMessages || !saveDeletedMedia || !keepAliveForDeletedMessages || msg == null || msg.id == 0) return
        val media = msg.media ?: return
        if (media is TLRPC.TL_messageMediaEmpty) return
        scope.launch {
            try {
                val loader = FileLoader.getInstance(accountId)
                val existing = loader.getPathToMessage(msg, false)
                if (existing != null && existing.exists() && existing.length() > 0L) return@launch
                if (media is TLRPC.TL_messageMediaPhoto && media.photo != null) {
                    val photoSize = FileLoader.getClosestPhotoSizeWithSize(media.photo.sizes, AndroidUtilities.getPhotoSize())
                    if (photoSize != null) {
                        val loc = ImageLocation.getForPhoto(photoSize, media.photo)
                        if (loc != null) {
                            AndroidUtilities.runOnUIThread {
                                loader.loadFile(loc, msg, null, FileLoader.PRIORITY_LOW, 1)
                            }
                        }
                    }
                } else if (media is TLRPC.TL_messageMediaDocument && media.document != null) {
                    val doc = media.document
                    if (doc.size in 1..(15L * 1024L * 1024L)) {
                        AndroidUtilities.runOnUIThread {
                            loader.loadFile(doc, msg, FileLoader.PRIORITY_LOW, 0)
                        }
                    }
                }
            } catch (t: Throwable) {
                FileLog.e(t)
            }
        }
    }

    @JvmStatic
    fun preserveTtlMedia(accountId: Int, dialogId: Long, msg: TLRPC.Message?) {
        if (!saveDeletedMedia || msg == null || msg.id == 0) return
        val did = if (dialogId != 0L) dialogId else MessageObject.getDialogId(msg)
        if (did == 0L) return
        val copied = copyMediaToArchive(accountId, did, msg) ?: return
        val senderId = MessageObject.getFromChatId(msg)
        val senderName = resolveSenderName(accountId, msg, did)
        val text = extractMessageText(msg)
        val mediaType = extractMediaType(msg).ifEmpty { "ttl_media" }
        val entity = DeletedMessageEntity(
            accountId = accountId,
            dialogId = did,
            messageId = msg.id,
            senderId = senderId,
            senderName = senderName,
            text = text,
            mediaType = mediaType,
            mediaPath = copied,
            messageDate = msg.date,
            deletedAt = System.currentTimeMillis(),
        )
        scope.launch {
            try {
                ExteraDatabase.getInstance().ayuHistoryDao().upsertDeleted(listOf(entity))
            } catch (t: Throwable) {
                FileLog.e(t)
            }
        }
    }

    @JvmStatic
    fun saveEditedMessage(accountId: Int, dialogId: Long, oldMsg: TLRPC.Message?, newMsg: TLRPC.Message?) {
        if (!saveMessagesHistory || dialogId == 0L || oldMsg == null || oldMsg.id == 0) return
        ensureLoaded(accountId)
        val oldText = extractMessageText(oldMsg)
        val oldMedia = extractMediaType(oldMsg)
        if (newMsg != null) {
            val newText = extractMessageText(newMsg)
            val newMedia = extractMediaType(newMsg)
            if (oldText == newText && oldMedia == newMedia) return
        }
        if (oldText.isEmpty() && oldMedia.isEmpty()) return
        val msgId = oldMsg.id
        accountEditedMap(accountId).computeIfAbsent(dialogId) { ConcurrentHashMap.newKeySet() }.add(msgId)
        val senderId = MessageObject.getFromChatId(oldMsg)
        val editDate = if (oldMsg.edit_date > 0) oldMsg.edit_date else oldMsg.date
        val versionId = nextVersionId()
        scope.launch {
            try {
                val dao = ExteraDatabase.getInstance().ayuHistoryDao()
                val alreadyHas = dao.hasEditHistory(accountId, dialogId, msgId)
                dao.insertEdit(
                    EditedMessageEntity(
                        accountId = accountId,
                        dialogId = dialogId,
                        messageId = msgId,
                        versionId = versionId,
                        senderId = senderId,
                        text = oldText,
                        mediaType = oldMedia,
                        editDate = editDate,
                        isOriginal = !alreadyHas,
                    )
                )
            } catch (t: Throwable) {
                FileLog.e(t)
            }
        }
    }

    @JvmStatic
    fun getEditHistory(accountId: Int, dialogId: Long, messageId: Int, callback: Consumer<List<EditedMessageEntity>>) {
        scope.launch {
            val res = try {
                ExteraDatabase.getInstance().ayuHistoryDao().getEditHistory(accountId, dialogId, messageId)
            } catch (t: Throwable) {
                FileLog.e(t)
                emptyList()
            }
            AndroidUtilities.runOnUIThread { callback.accept(res) }
        }
    }

    @JvmStatic
    fun getDeletedMessages(accountId: Int, dialogId: Long, callback: Consumer<List<DeletedMessageEntity>>) {
        scope.launch {
            val res = try {
                val dao = ExteraDatabase.getInstance().ayuHistoryDao()
                if (dialogId != 0L) dao.getDeletedForDialog(accountId, dialogId) else dao.getDeletedForAccount(accountId)
            } catch (t: Throwable) {
                FileLog.e(t)
                emptyList()
            }
            AndroidUtilities.runOnUIThread { callback.accept(res) }
        }
    }

    @JvmStatic
    fun removeDeletedFlag(accountId: Int, dialogId: Long, messageIds: List<Int>) {
        if (dialogId == 0L || messageIds.isEmpty()) return
        accountDeletedMap(accountId)[dialogId]?.removeAll(messageIds.toSet())
        scope.launch {
            try {
                ExteraDatabase.getInstance().ayuHistoryDao().deleteDeletedEntries(accountId, dialogId, messageIds)
            } catch (t: Throwable) {
                FileLog.e(t)
            }
        }
    }

    @JvmStatic
    fun removeDeletedEntry(accountId: Int, dialogId: Long, messageId: Int, callback: Runnable? = null) {
        accountDeletedMap(accountId)[dialogId]?.remove(messageId)
        scope.launch {
            try {
                ExteraDatabase.getInstance().ayuHistoryDao().deleteDeletedEntry(accountId, dialogId, messageId)
            } catch (t: Throwable) {
                FileLog.e(t)
            }
            if (callback != null) {
                AndroidUtilities.runOnUIThread(callback)
            }
        }
    }

    @JvmStatic
    fun getStats(accountId: Int, callback: Consumer<Pair<Int, Int>>) {
        scope.launch {
            val stats = try {
                val dao = ExteraDatabase.getInstance().ayuHistoryDao()
                Pair(dao.countDeleted(accountId), dao.countEdits(accountId))
            } catch (t: Throwable) {
                FileLog.e(t)
                Pair(0, 0)
            }
            AndroidUtilities.runOnUIThread { callback.accept(stats) }
        }
    }

    @JvmStatic
    fun clearAllHistory(callback: Runnable? = null) {
        deletedCache.clear()
        editedCache.clear()
        loadedAccounts.clear()
        scope.launch {
            try {
                val dao = ExteraDatabase.getInstance().ayuHistoryDao()
                dao.clearDeleted()
                dao.clearEdits()
                val mediaDir = ApplicationLoader.getFilesDirFixed("ayu_media")
                if (mediaDir != null && mediaDir.exists()) {
                    mediaDir.deleteRecursively()
                }
            } catch (t: Throwable) {
                FileLog.e(t)
            }
            if (callback != null) {
                AndroidUtilities.runOnUIThread(callback)
            }
        }
    }

    @JvmStatic
    fun extractMessageText(msg: TLRPC.Message?): String {
        if (msg == null) return ""
        return msg.message ?: ""
    }

    @JvmStatic
    fun extractMediaType(msg: TLRPC.Message?): String {
        val media = msg?.media ?: return ""
        val ttl = media.ttl_seconds > 0
        return when (media) {
            is TLRPC.TL_messageMediaPhoto -> if (ttl) "ttl_photo" else "photo"
            is TLRPC.TL_messageMediaDocument -> {
                val doc = media.document
                val attrs = doc?.attributes
                var isSticker = false
                var isVoice = false
                var isRound = false
                var isGif = false
                var isVideo = false
                if (attrs != null) {
                    for (attr in attrs) {
                        when (attr) {
                            is TLRPC.TL_documentAttributeSticker -> isSticker = true
                            is TLRPC.TL_documentAttributeAnimated -> isGif = true
                            is TLRPC.TL_documentAttributeAudio -> if (attr.voice) isVoice = true
                            is TLRPC.TL_documentAttributeVideo -> {
                                if (attr.round_message) isRound = true else isVideo = true
                            }
                        }
                    }
                }
                when {
                    isSticker -> "sticker"
                    isGif -> "gif"
                    isVoice -> if (ttl) "ttl_voice" else "voice"
                    isRound -> if (ttl) "ttl_video_note" else "video_note"
                    isVideo -> if (ttl) "ttl_video" else "video"
                    else -> if (ttl) "ttl_document" else "document"
                }
            }
            is TLRPC.TL_messageMediaGeo, is TLRPC.TL_messageMediaGeoLive -> "location"
            is TLRPC.TL_messageMediaContact -> "contact"
            is TLRPC.TL_messageMediaPoll -> "poll"
            else -> ""
        }
    }

    @JvmStatic
    fun formatMediaLabel(mediaType: String): String {
        if (mediaType.isEmpty()) return ""
        return when (mediaType) {
            "photo", "ttl_photo" -> LocaleController.getString(R.string.AttachPhoto)
            "video", "ttl_video" -> LocaleController.getString(R.string.AttachVideo)
            "voice", "ttl_voice" -> LocaleController.getString(R.string.AttachAudio)
            "video_note", "ttl_video_note" -> LocaleController.getString(R.string.AttachRound)
            "sticker" -> LocaleController.getString(R.string.AttachSticker)
            "gif" -> LocaleController.getString(R.string.AttachGif)
            "location" -> LocaleController.getString(R.string.AttachLocation)
            "contact" -> LocaleController.getString(R.string.AttachContact)
            "poll" -> LocaleController.getString(R.string.Poll)
            else -> LocaleController.getString(R.string.AttachDocument)
        }
    }

    private fun resolveSenderName(accountId: Int, msg: TLRPC.Message, dialogId: Long): String {
        val mc = MessagesController.getInstance(accountId)
        val fromId = MessageObject.getFromChatId(msg)
        val lookupId = if (fromId != 0L) fromId else dialogId
        if (lookupId > 0L) {
            val user = mc.getUser(lookupId)
            if (user != null) {
                val name = UserObject.getUserName(user)
                if (!TextUtils.isEmpty(name)) return name
            }
        } else if (lookupId < 0L) {
            val chat = mc.getChat(-lookupId)
            if (chat != null && !TextUtils.isEmpty(chat.title)) {
                return chat.title
            }
        }
        return if (DialogObject.isUserDialog(dialogId)) {
            mc.getUser(dialogId)?.let { UserObject.getUserName(it) } ?: ""
        } else {
            val chat = mc.getChat(-dialogId)
            if (chat != null && !ChatObject.isChannel(chat)) "" else chat?.title ?: ""
        }
    }

    private fun copyMediaToArchive(accountId: Int, dialogId: Long, msg: TLRPC.Message): String? {
        return try {
            if (msg.media == null || msg.media is TLRPC.TL_messageMediaEmpty) return null
            val src = FileLoader.getInstance(accountId).getPathToMessage(msg, false)
            if (src == null || !src.exists() || src.length() <= 0L || src.length() > 64L * 1024L * 1024L) {
                return null
            }
            val rootDir = ApplicationLoader.getFilesDirFixed("ayu_media") ?: return null
            val accDir = File(rootDir, accountId.toString())
            if (!accDir.exists() && !accDir.mkdirs()) return null
            val ext = src.extension.let { if (it.isNotEmpty() && it.length <= 8) ".$it" else "" }
            val dst = File(accDir, "${dialogId}_${msg.id}$ext")
            if (!dst.exists() || dst.length() != src.length()) {
                AndroidUtilities.copyFile(src, dst)
            }
            if (dst.exists() && dst.length() > 0L) dst.absolutePath else null
        } catch (t: Throwable) {
            FileLog.e(t)
            null
        }
    }
}

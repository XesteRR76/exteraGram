/*

 This is the source code of VlessGram / exteraGram for Android.

 Licensed under the GNU GPL v. 3 or later.

*/

package com.exteragram.messenger.ayu

import com.exteragram.messenger.ghostDontReadMessages
import com.exteragram.messenger.ghostDontReadStories
import com.exteragram.messenger.ghostDontSendOnline
import com.exteragram.messenger.ghostDontSendTyping
import org.telegram.messenger.DialogObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.Vector
import org.telegram.tgnet.tl.TL_account
import org.telegram.tgnet.tl.TL_stories
import java.util.concurrent.ConcurrentHashMap

/**
 * Network-level Ghost Mode & outgoing write-lock interceptor.
 * Sits directly inside ConnectionsManager.sendRequestInternal so read/typing/online/story leaks
 * are impossible from any code path, and enforces offline status immediately after interactive RPCs.
 */
object AyuGhostController {

    private val offlinePending = ConcurrentHashMap<Int, Boolean>()

    @JvmStatic
    fun shouldBlockOrModifyRequest(accountId: Int, req: TLObject?): Boolean {
        if (req == null) return false

        // 1. Hard network guard for Self-Write Locks
        val writeTargetDid = extractOutgoingWriteDialogId(req)
        if (writeTargetDid != 0L && VlessChatManager.isWriteLocked(accountId, writeTargetDid)) {
            return true
        }

        // 2. Ghost Mode: enforce offline on any TL_account.updateStatus
        if (ghostDontSendOnline && req is TL_account.updateStatus) {
            req.offline = true
            return false
        }

        // 3. Ghost Mode: block typing indicators everywhere
        if (ghostDontSendTyping && (req is TLRPC.TL_messages_setTyping || req is TLRPC.TL_messages_setEncryptedTyping)) {
            return true
        }

        // 4. Ghost Mode: block story read / view increment RPCs
        if (ghostDontReadStories && (req is TL_stories.TL_stories_readStories || req is TL_stories.TL_stories_incrementStoryViews)) {
            return true
        }

        // 5. Ghost Mode: block all message/content/reaction/mention/poll read RPCs
        if (ghostDontReadMessages) {
            val readTargetDid = extractReadDialogId(accountId, req)
            if (readTargetDid != null && (readTargetDid == 0L || !MessagesController.getInstance(accountId).isForceReadDialog(readTargetDid))) {
                return true
            }
        }

        return false
    }

    @JvmStatic
    fun createDummyResponse(req: TLObject?): TLObject? {
        return when (req) {
            is TLRPC.TL_messages_readHistory,
            is TLRPC.TL_messages_readMessageContents -> TLRPC.TL_messages_affectedMessages().apply {
                pts = -1
                pts_count = 0
            }
            is TLRPC.TL_messages_readMentions,
            is TLRPC.TL_messages_readReactions,
            is TLRPC.TL_messages_readPollVotes -> TLRPC.TL_messages_affectedHistory().apply {
                pts = -1
                pts_count = 0
                offset = 0
            }
            is TL_stories.TL_stories_readStories -> Vector<Vector.Int>(Vector.Int::TLDeserialize)
            else -> TLRPC.TL_boolTrue()
        }
    }

    @JvmStatic
    fun onRequestSentOrCompleted(accountId: Int, req: TLObject?) {
        if (!ghostDontSendOnline || req == null) return
        if (isInteractiveOnlineTrigger(req)) {
            scheduleForceOffline(accountId)
        }
    }

    @JvmStatic
    fun forceOfflineAllAccounts() {
        for (a in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            if (UserConfig.getInstance(a).isClientActivated) {
                sendOfflineNow(a)
            }
        }
    }

    @JvmStatic
    fun forceReadDialogOnServer(accountId: Int, dialogId: Long) {
        if (dialogId == 0L) return
        val mc = MessagesController.getInstance(accountId)
        mc.allowForceReadDialog(dialogId, 10_000L)
        val dialog = mc.dialogs_dict[dialogId]
        val topMsg = dialog?.top_message ?: 0
        val lastDate = dialog?.last_message_date ?: 0
        if (topMsg > 0) {
            mc.markDialogAsRead(dialogId, topMsg, topMsg, lastDate, false, 0, 0, true, 0)
        } else {
            val peer = mc.getInputPeer(dialogId)
            if (peer is TLRPC.TL_inputPeerChannel) {
                val ch = mc.getInputChannel(-dialogId)
                if (ch != null) {
                    val req = TLRPC.TL_channels_readHistory().apply {
                        channel = ch
                        max_id = 0
                    }
                    ConnectionsManager.getInstance(accountId).sendRequest(req, null)
                }
            } else if (peer != null && !DialogObject.isEncryptedDialog(dialogId)) {
                val req = TLRPC.TL_messages_readHistory().apply {
                    this.peer = peer
                    max_id = 0
                }
                ConnectionsManager.getInstance(accountId).sendRequest(req, null)
            }
        }
        mc.markReactionsAsRead(dialogId, 0)
        mc.markPollVotesAsRead(dialogId, 0)
        mc.markMentionsAsRead(dialogId, 0)
    }

    private fun scheduleForceOffline(accountId: Int) {
        if (offlinePending.putIfAbsent(accountId, true) != null) return
        Utilities.stageQueue.postRunnable({
            offlinePending.remove(accountId)
            if (ghostDontSendOnline && UserConfig.getInstance(accountId).isClientActivated) {
                sendOfflineNow(accountId)
            }
        }, 350L)
    }

    private fun sendOfflineNow(accountId: Int) {
        val req = TL_account.updateStatus().apply { offline = true }
        ConnectionsManager.getInstance(accountId).sendRequest(req, null)
    }

    private fun extractReadDialogId(accountId: Int, req: TLObject): Long? {
        return when (req) {
            is TLRPC.TL_messages_readHistory -> DialogObject.getPeerDialogId(req.peer)
            is TLRPC.TL_channels_readHistory -> req.channel?.let { -it.channel_id } ?: 0L
            is TLRPC.TL_messages_readEncryptedHistory -> req.peer?.let { DialogObject.makeEncryptedDialogId(it.chat_id.toLong()) } ?: 0L
            is TLRPC.TL_messages_readDiscussion -> DialogObject.getPeerDialogId(req.peer)
            is TLRPC.TL_messages_readMessageContents -> 0L
            is TLRPC.TL_channels_readMessageContents -> req.channel?.let { -it.channel_id } ?: 0L
            is TLRPC.TL_messages_readMentions -> DialogObject.getPeerDialogId(req.peer)
            is TLRPC.TL_messages_readReactions -> DialogObject.getPeerDialogId(req.peer)
            is TLRPC.TL_messages_readPollVotes -> DialogObject.getPeerDialogId(req.peer)
            is TLRPC.TL_messages_readSavedHistory -> DialogObject.getPeerDialogId(req.parent_peer)
            else -> null
        }
    }

    private fun extractOutgoingWriteDialogId(req: TLObject): Long {
        return when (req) {
            is TLRPC.TL_messages_sendMessage -> DialogObject.getPeerDialogId(req.peer)
            is TLRPC.TL_messages_sendMedia -> DialogObject.getPeerDialogId(req.peer)
            is TLRPC.TL_messages_sendMultiMedia -> DialogObject.getPeerDialogId(req.peer)
            is TLRPC.TL_messages_forwardMessages -> DialogObject.getPeerDialogId(req.to_peer)
            is TLRPC.TL_messages_sendInlineBotResult -> DialogObject.getPeerDialogId(req.peer)
            is TLRPC.TL_messages_sendReaction -> DialogObject.getPeerDialogId(req.peer)
            is TLRPC.TL_messages_sendEncrypted -> req.peer?.let { DialogObject.makeEncryptedDialogId(it.chat_id.toLong()) } ?: 0L
            is TLRPC.TL_messages_sendEncryptedFile -> req.peer?.let { DialogObject.makeEncryptedDialogId(it.chat_id.toLong()) } ?: 0L
            else -> 0L
        }
    }

    private fun isInteractiveOnlineTrigger(req: TLObject): Boolean {
        return req is TLRPC.TL_messages_sendMessage ||
            req is TLRPC.TL_messages_sendMedia ||
            req is TLRPC.TL_messages_sendMultiMedia ||
            req is TLRPC.TL_messages_editMessage ||
            req is TLRPC.TL_messages_forwardMessages ||
            req is TLRPC.TL_messages_sendReaction ||
            req is TLRPC.TL_messages_sendVote ||
            req is TLRPC.TL_messages_sendInlineBotResult ||
            req is TLRPC.TL_messages_sendEncrypted ||
            req is TLRPC.TL_messages_sendEncryptedFile
    }
}

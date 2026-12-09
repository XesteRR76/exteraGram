/*

 This is the source code of VlessGram / exteraGram for Android.

 Licensed under the GNU GPL v. 3 or later.

*/

package com.exteragram.messenger.preferences

import android.content.Context
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import com.exteragram.messenger.askBeforeCall
import com.exteragram.messenger.askBeforeSendingGif
import com.exteragram.messenger.askBeforeSendingSticker
import com.exteragram.messenger.askBeforeSendingVoice
import com.exteragram.messenger.ayu.AyuHistoryController
import com.exteragram.messenger.ayu.DeletedMessagesActivity
import com.exteragram.messenger.ayu.SelfWriteLocksActivity
import com.exteragram.messenger.ayu.VlessChatManager
import com.exteragram.messenger.bypassNoForwards
import com.exteragram.messenger.ghostDontReadMessages
import com.exteragram.messenger.ghostDontReadStories
import com.exteragram.messenger.ghostDontSendOnline
import com.exteragram.messenger.ghostDontSendTyping
import com.exteragram.messenger.ghostMarkReadAfterSend
import com.exteragram.messenger.ghostReadLocally
import com.exteragram.messenger.keepAliveForDeletedMessages
import com.exteragram.messenger.saveDeletedMedia
import com.exteragram.messenger.saveDeletedMessages
import com.exteragram.messenger.saveMessagesHistory
import com.exteragram.messenger.showDeletedMark
import com.exteragram.messenger.showGhostToggleInHeader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.NotificationsService
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.util.ArrayList

class AyuPreferencesActivity : BasePreferencesActivity() {

    enum class AyuItem {
        GHOST_GROUP,
        GHOST_DONT_READ_MESSAGES,
        GHOST_DONT_READ_STORIES,
        GHOST_DONT_SEND_ONLINE,
        GHOST_DONT_SEND_TYPING,
        GHOST_MARK_READ_AFTER_SEND,
        GHOST_READ_LOCALLY,
        GHOST_HEADER_TOGGLE,
        SAVE_DELETED_MESSAGES,
        KEEP_ALIVE_DELETED,
        SAVE_MESSAGES_HISTORY,
        SAVE_DELETED_MEDIA,
        SHOW_DELETED_MARK,
        DELETED_ARCHIVE_BTN,
        CLEAR_HISTORY_BTN,
        WRITE_LOCKS_BTN,
        SPAM_CHANNELS_BTN,
        ASK_BEFORE_STICKER,
        ASK_BEFORE_GIF,
        ASK_BEFORE_VOICE,
        ASK_BEFORE_CALL,
        BYPASS_NO_FORWARDS;

        val id: Int = ordinal + 1
    }

    private val ghostGroup by lazy {
        SwitchGroup(
            fragment = this,
            enum = AyuItem.GHOST_GROUP,
            titleRes = R.string.AyuGhostMode,
            linkAlias = "ayuGhostMode",
        ).apply {
            add(AyuItem.GHOST_DONT_READ_MESSAGES, R.string.AyuGhostDontReadMessages, ::ghostDontReadMessages)
            add(AyuItem.GHOST_DONT_READ_STORIES, R.string.AyuGhostDontReadStories, ::ghostDontReadStories)
            add(AyuItem.GHOST_DONT_SEND_ONLINE, R.string.AyuGhostDontSendOnline, ::ghostDontSendOnline)
            add(AyuItem.GHOST_DONT_SEND_TYPING, R.string.AyuGhostDontSendTyping, ::ghostDontSendTyping)
        }
    }

    private var statsSubtext: String? = null
    private var titleTapCount = 0
    private var lastTitleTapMs = 0L

    override fun onFragmentCreate(): Boolean {
        refreshStats()
        return super.onFragmentCreate()
    }

    override fun createView(context: Context): View {
        val view = super.createView(context)
        actionBar.setTitleActionRunnable {
            val now = SystemClock.elapsedRealtime()
            if (now - lastTitleTapMs > 3000L) {
                titleTapCount = 1
            } else {
                titleTapCount += 1
            }
            lastTitleTapMs = now
            if (titleTapCount >= 6) {
                titleTapCount = 0
                try {
                    actionBar.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                } catch (_: Throwable) {}
                VlessChatManager.promptOpenSuperArchive(this, currentAccount)
            }
        }
        return view
    }

    override fun onResume() {
        super.onResume()
        refreshStats()
    }

    private fun refreshStats() {
        AyuHistoryController.getStats(currentAccount) { pair ->
            statsSubtext = LocaleController.formatString(R.string.AyuStatsCount, pair.first, pair.second)
            if (fragmentView != null) {
                listView.adapter?.update(true)
            }
        }
    }

    override fun getTitle(): String = getString(R.string.AyuPreferencesTitle)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asHeader(getString(R.string.AyuGhostMode)))
        ghostGroup.fill(items)
        items.add(uCheck(AyuItem.GHOST_MARK_READ_AFTER_SEND, getString(R.string.AyuGhostMarkReadAfterSend), ghostMarkReadAfterSend, linkAlias = "ayuGhostMarkReadAfterSend"))
        items.add(uCheck(AyuItem.GHOST_READ_LOCALLY, getString(R.string.AyuGhostReadLocally), ghostReadLocally, linkAlias = "ayuGhostReadLocally"))
        items.add(uCheck(AyuItem.GHOST_HEADER_TOGGLE, getString(R.string.AyuShowGhostHeader), showGhostToggleInHeader, linkAlias = "ayuShowGhostHeader"))
        items.add(UItem.asShadow())

        items.add(UItem.asHeader(getString(R.string.AyuSpyAndHistory)))
        items.add(uCheck(AyuItem.SAVE_DELETED_MESSAGES, getString(R.string.AyuSaveDeletedMessages), saveDeletedMessages, subtext = getString(R.string.AyuSaveDeletedMessagesSub), linkAlias = "ayuSaveDeleted"))
        items.add(uCheck(AyuItem.KEEP_ALIVE_DELETED, getString(R.string.AyuKeepAliveDeleted), keepAliveForDeletedMessages, subtext = getString(R.string.AyuKeepAliveDeletedSub), linkAlias = "ayuKeepAliveDeleted"))
        items.add(uCheck(AyuItem.SAVE_MESSAGES_HISTORY, getString(R.string.AyuSaveMessagesHistory), saveMessagesHistory, subtext = getString(R.string.AyuSaveMessagesHistorySub), linkAlias = "ayuSaveHistory"))
        items.add(uCheck(AyuItem.SAVE_DELETED_MEDIA, getString(R.string.AyuSaveDeletedMedia), saveDeletedMedia, subtext = getString(R.string.AyuSaveDeletedMediaSub), linkAlias = "ayuSaveMedia"))
        items.add(uCheck(AyuItem.SHOW_DELETED_MARK, getString(R.string.AyuShowDeletedMark), showDeletedMark, linkAlias = "ayuShowDeletedMark"))
        items.add(uButton(AyuItem.DELETED_ARCHIVE_BTN, getString(R.string.AyuDeletedMessagesArchive), R.drawable.msg_delete, subtext = statsSubtext, linkAlias = "ayuDeletedArchive"))
        items.add(uButton(AyuItem.CLEAR_HISTORY_BTN, getString(R.string.AyuClearHistory), R.drawable.msg_clearcache, red = true, linkAlias = "ayuClearHistory"))
        items.add(UItem.asShadow())

        items.add(UItem.asHeader(getString(R.string.VlessSelfControlSection)))
        val locksCount = VlessChatManager.getAllWriteLocks(currentAccount).size
        val spamCount = VlessChatManager.getSpamChannels(currentAccount).size
        items.add(uButton(AyuItem.WRITE_LOCKS_BTN, getString(R.string.VlessWriteLocksScreenTitle), R.drawable.msg_block, value = if (locksCount > 0) locksCount.toString() else null, linkAlias = "vlessWriteLocks"))
        items.add(uButton(AyuItem.SPAM_CHANNELS_BTN, getString(R.string.VlessSpamChannelsTitle), R.drawable.msg_mute, value = if (spamCount > 0) spamCount.toString() else null, linkAlias = "vlessSpamChannels"))
        items.add(UItem.asShadow())

        items.add(UItem.asHeader(getString(R.string.AyuConfirmations)))
        items.add(uCheck(AyuItem.ASK_BEFORE_STICKER, getString(R.string.AyuAskBeforeSticker), askBeforeSendingSticker, linkAlias = "ayuAskSticker"))
        items.add(uCheck(AyuItem.ASK_BEFORE_GIF, getString(R.string.AyuAskBeforeGif), askBeforeSendingGif, linkAlias = "ayuAskGif"))
        items.add(uCheck(AyuItem.ASK_BEFORE_VOICE, getString(R.string.AyuAskBeforeVoice), askBeforeSendingVoice, linkAlias = "ayuAskVoice"))
        items.add(uCheck(AyuItem.ASK_BEFORE_CALL, getString(R.string.AyuAskBeforeCall), askBeforeCall, linkAlias = "ayuAskCall"))
        items.add(UItem.asShadow())

        items.add(UItem.asHeader(getString(R.string.AyuAdvancedPrivacy)))
        items.add(uCheck(AyuItem.BYPASS_NO_FORWARDS, getString(R.string.AyuBypassNoForwards), bypassNoForwards, subtext = getString(R.string.AyuBypassNoForwardsSub), linkAlias = "ayuBypassNoForwards"))
        items.add(UItem.asShadow())
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id <= 0 || item.id > AyuItem.entries.size) return
        when (val clicked = AyuItem.entries[item.id - 1]) {
            AyuItem.GHOST_GROUP,
            AyuItem.GHOST_DONT_READ_MESSAGES,
            AyuItem.GHOST_DONT_READ_STORIES,
            AyuItem.GHOST_DONT_SEND_ONLINE,
            AyuItem.GHOST_DONT_SEND_TYPING -> ghostGroup.onClick(item)
            AyuItem.GHOST_MARK_READ_AFTER_SEND -> toggleBooleanSettingAndRefresh(item) { ghostMarkReadAfterSend = it }
            AyuItem.GHOST_READ_LOCALLY -> toggleBooleanSettingAndRefresh(item) { ghostReadLocally = it }
            AyuItem.GHOST_HEADER_TOGGLE -> toggleBooleanSettingAndRefresh(item) { showGhostToggleInHeader = it }
            AyuItem.SAVE_DELETED_MESSAGES -> toggleBooleanSettingAndRefresh(item) {
                saveDeletedMessages = it
                NotificationsService.syncForegroundState()
            }
            AyuItem.KEEP_ALIVE_DELETED -> toggleBooleanSettingAndRefresh(item) {
                keepAliveForDeletedMessages = it
                NotificationsService.syncForegroundState()
            }
            AyuItem.SAVE_MESSAGES_HISTORY -> toggleBooleanSettingAndRefresh(item) { saveMessagesHistory = it }
            AyuItem.SAVE_DELETED_MEDIA -> toggleBooleanSettingAndRefresh(item) { saveDeletedMedia = it }
            AyuItem.SHOW_DELETED_MARK -> toggleBooleanSettingAndRefresh(item) { showDeletedMark = it }
            AyuItem.WRITE_LOCKS_BTN -> presentFragment(SelfWriteLocksActivity())
            AyuItem.SPAM_CHANNELS_BTN -> VlessChatManager.openSpamChannelsScreen(this)
            AyuItem.ASK_BEFORE_STICKER -> toggleBooleanSettingAndRefresh(item) { askBeforeSendingSticker = it }
            AyuItem.ASK_BEFORE_GIF -> toggleBooleanSettingAndRefresh(item) { askBeforeSendingGif = it }
            AyuItem.ASK_BEFORE_VOICE -> toggleBooleanSettingAndRefresh(item) { askBeforeSendingVoice = it }
            AyuItem.ASK_BEFORE_CALL -> toggleBooleanSettingAndRefresh(item) { askBeforeCall = it }
            AyuItem.BYPASS_NO_FORWARDS -> toggleBooleanSettingAndRefresh(item) { bypassNoForwards = it }
            AyuItem.DELETED_ARCHIVE_BTN -> DeletedMessagesActivity.open(this, 0L)
            AyuItem.CLEAR_HISTORY_BTN -> {
                val ctx = parentActivity ?: return
                AlertDialog.Builder(ctx, resourceProvider)
                    .setTitle(getString(R.string.AyuClearHistory))
                    .setMessage(getString(R.string.AyuClearHistoryConfirm))
                    .setPositiveButton(getString(R.string.ClearHistory)) { _, _ ->
                        AyuHistoryController.clearAllHistory {
                            refreshStats()
                            BulletinFactory.of(this).createSimpleBulletin(R.raw.ic_delete, getString(R.string.AyuHistoryCleared)).show()
                        }
                    }
                    .setNegativeButton(getString(R.string.Cancel), null)
                    .show()
            }
        }
    }
}

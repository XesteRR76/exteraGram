/*

 This is the source code of VlessGram / exteraGram for Android.

 Licensed under the GNU GPL v. 3 or later.

*/

package com.exteragram.messenger.ayu

import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.exteragram.messenger.api.dto.EditedMessageEntity
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper

class EditHistoryBottomSheet private constructor(
    private val parentFragment: BaseFragment,
    private val messageObject: MessageObject,
) : BottomSheet(parentFragment.parentActivity, false, parentFragment.resourceProvider) {

    private val entriesContainer: LinearLayout

    init {
        val ctx = context
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(8f), dp(16f), dp(12f))
        }

        val titleView = TextView(ctx).apply {
            text = LocaleController.getString(R.string.AyuEditHistoryTitle)
            setTextColor(getThemedColor(Theme.key_dialogTextBlack))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
            typeface = AndroidUtilities.bold()
            setPadding(dp(4f), dp(4f), dp(4f), dp(12f))
        }
        root.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

        entriesContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
        }

        val loadingView = TextView(ctx).apply {
            text = LocaleController.getString(R.string.Loading)
            setTextColor(getThemedColor(Theme.key_dialogTextGray3))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
        }
        entriesContainer.addView(loadingView)

        val scrollView = ScrollView(ctx).apply {
            addView(entriesContainer, FrameLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
        }
        root.addView(scrollView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f))

        val closeBtn = TextView(ctx).apply {
            text = LocaleController.getString(R.string.Close).uppercase()
            setTextColor(getThemedColor(Theme.key_dialogTextBlue))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            typeface = AndroidUtilities.bold()
            gravity = Gravity.END
            setPadding(dp(12f), dp(12f), dp(12f), dp(6f))
            setOnClickListener { dismiss() }
        }
        root.addView(closeBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

        setCustomView(root)
        loadHistory()
    }

    private fun loadHistory() {
        val account = messageObject.currentAccount
        val dialogId = messageObject.getDialogId()
        val msgId = messageObject.getId()
        AyuHistoryController.getEditHistory(account, dialogId, msgId) { list ->
            if (!isShowing && context == null) return@getEditHistory
            entriesContainer.removeAllViews()
            for ((index, item) in list.withIndex()) {
                val label = if (item.isOriginal || index == 0) {
                    LocaleController.getString(R.string.AyuOriginalMessage)
                } else {
                    "#${index + 1}"
                }
                addVersionCard(label, item.editDate, item.text, item.mediaType)
            }
            val owner = messageObject.messageOwner
            if (owner != null) {
                val curDate = if (owner.edit_date > 0) owner.edit_date else owner.date
                val curText = AyuHistoryController.extractMessageText(owner)
                val curMedia = AyuHistoryController.extractMediaType(owner)
                addVersionCard(LocaleController.getString(R.string.AyuCurrentVersion), curDate, curText, curMedia)
            }
        }
    }

    private fun addVersionCard(label: String, dateSec: Int, text: String, mediaType: String) {
        val ctx = context ?: return
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = Theme.createRoundRectDrawable(dp(12f), getThemedColor(Theme.key_windowBackgroundGray))
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        }

        val timeFormatted = if (dateSec > 0) {
            LocaleController.formatSmallDateChat(dateSec.toLong()) + ", " +
                LocaleController.getInstance().formatterDay.format(dateSec.toLong() * 1000L)
        } else {
            ""
        }
        val header = if (timeFormatted.isNotEmpty()) "$label · $timeFormatted" else label

        val headerView = TextView(ctx).apply {
            this.text = header
            setTextColor(getThemedColor(Theme.key_dialogTextBlue))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
            typeface = AndroidUtilities.bold()
        }
        card.addView(headerView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

        val mediaLabel = AyuHistoryController.formatMediaLabel(mediaType)
        val bodyText = buildString {
            if (mediaLabel.isNotEmpty()) {
                append("[").append(mediaLabel).append("]")
                if (!TextUtils.isEmpty(text)) append("\n")
            }
            append(text)
        }.ifEmpty { "—" }

        val bodyView = TextView(ctx).apply {
            this.text = bodyText
            setTextColor(getThemedColor(Theme.key_dialogTextBlack))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            setPadding(0, dp(4f), 0, 0)
            setTextIsSelectable(true)
        }
        card.addView(bodyView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

        card.setOnClickListener {
            if (!TextUtils.isEmpty(bodyText) && AndroidUtilities.addToClipboard(bodyText)) {
                BulletinFactory.of(parentFragment).createCopyBulletin(LocaleController.getString(R.string.TextCopied)).show()
            }
        }

        val lp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT)
        lp.bottomMargin = dp(8f)
        entriesContainer.addView(card, lp)
    }

    companion object {
        @JvmStatic
        fun show(fragment: BaseFragment?, messageObject: MessageObject?) {
            if (fragment == null || fragment.parentActivity == null || messageObject == null) return
            EditHistoryBottomSheet(fragment, messageObject).show()
        }
    }
}

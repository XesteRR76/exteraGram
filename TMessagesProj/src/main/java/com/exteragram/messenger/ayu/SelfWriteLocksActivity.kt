/*

 This is the source code of VlessGram / exteraGram for Android.

 Licensed under the GNU GPL v. 3 or later.

*/

package com.exteragram.messenger.ayu

import android.content.DialogInterface
import android.text.InputType
import android.util.TypedValue
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.util.ArrayList

/**
 * Deeply buried screen for reviewing and removing self-write locks.
 * Requires a 3-step confirmation with manual phrase typing and a non-skippable 15-second countdown.
 */
class SelfWriteLocksActivity : BasePreferencesActivity() {

    private var lockDialogIds: ArrayList<Long> = ArrayList()
    private var activeCountdownRunnable: Runnable? = null

    override fun getTitle(): String = LocaleController.getString(R.string.VlessWriteLocksScreenTitle)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        lockDialogIds.clear()
        val locks = VlessChatManager.getAllWriteLocks(currentAccount)
        items.add(UItem.asHeader(LocaleController.getString(R.string.VlessWriteLocksSectionHeader)))
        if (locks.isEmpty()) {
            items.add(
                UItem.asButton(
                    0,
                    R.drawable.msg_info,
                    LocaleController.getString(R.string.VlessWriteLocksEmpty)
                ).apply { enabled = false }
            )
            items.add(UItem.asShadow(LocaleController.getString(R.string.VlessWriteLocksEmptySub)))
            return
        }
        locks.forEachIndexed { index, pair ->
            val dialogId = pair.first
            val untilMs = pair.second
            lockDialogIds.add(dialogId)
            val title = VlessChatManager.resolveDialogTitle(currentAccount, dialogId)
            val subtext = VlessChatManager.formatWriteLockDuration(untilMs)
            items.add(
                uButton(
                    id = index + 1,
                    text = title,
                    icon = R.drawable.msg_block,
                    subtext = subtext,
                    searchable = false
                )
            )
        }
        items.add(UItem.asShadow(LocaleController.getString(R.string.VlessWriteLockUnlockStepsHint)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        val idx = item.id - 1
        if (idx !in 0 until lockDialogIds.size) return
        val dialogId = lockDialogIds[idx]
        startUnlockStep1(dialogId)
    }

    override fun onPause() {
        cancelCountdown()
        super.onPause()
    }

    private fun cancelCountdown() {
        activeCountdownRunnable?.let { AndroidUtilities.cancelRunOnUIThread(it) }
        activeCountdownRunnable = null
    }

    private fun startUnlockStep1(dialogId: Long) {
        val ctx = parentActivity ?: return
        val chatTitle = VlessChatManager.resolveDialogTitle(currentAccount, dialogId)
        AlertDialog.Builder(ctx, resourceProvider)
            .setTitle(LocaleController.getString(R.string.VlessUnlockStep1Title))
            .setMessage(LocaleController.formatString(R.string.VlessUnlockStep1Body, chatTitle))
            .setPositiveButton(LocaleController.getString(R.string.Continue)) { _, _ ->
                startUnlockStep2(dialogId, chatTitle)
            }
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .show()
    }

    private fun startUnlockStep2(dialogId: Long, chatTitle: String) {
        val ctx = parentActivity ?: return
        val expectedPhrase = LocaleController.getString(R.string.VlessUnlockRequiredPhrase)

        val editText = EditTextBoldCursor(ctx).apply {
            lineYFix = true
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourceProvider))
            setHintColor(Theme.getColor(Theme.key_groupcreate_hintText, resourceProvider))
            setHintText(expectedPhrase)
            isFocusable = true
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isLongClickable = false
            setTextIsSelectable(false)
            customSelectionActionModeCallback = object : ActionMode.Callback {
                override fun onCreateActionMode(mode: ActionMode?, menu: Menu?) = false
                override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?) = false
                override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?) = false
                override fun onDestroyActionMode(mode: ActionMode?) {}
            }
            background = null
            setLineColors(
                Theme.getColor(Theme.key_windowBackgroundWhiteInputField, resourceProvider),
                Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resourceProvider),
                Theme.getColor(Theme.key_text_RedRegular, resourceProvider)
            )
            setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resourceProvider))
            setPadding(0, AndroidUtilities.dp(6f), 0, AndroidUtilities.dp(6f))
        }

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(editText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24f, 6f, 24f, 10f))
        }

        val dialog = AlertDialog.Builder(ctx, resourceProvider)
            .setTitle(LocaleController.getString(R.string.VlessUnlockStep2Title))
            .setMessage(LocaleController.formatString(R.string.VlessUnlockStep2Body, expectedPhrase))
            .setView(container)
            .setWidth(AndroidUtilities.dp(304f))
            .setPositiveButton(LocaleController.getString(R.string.Continue), null)
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .create()
        dialog.setDismissDialogByButtons(false)
        dialog.setOnShowListener {
            editText.requestFocus()
            AndroidUtilities.showKeyboard(editText)
            (dialog.getButton(DialogInterface.BUTTON_POSITIVE) as? TextView)?.setOnClickListener {
                val typed = editText.text?.toString()?.trim() ?: ""
                if (!typed.equals(expectedPhrase, ignoreCase = true)) {
                    AndroidUtilities.shakeView(editText)
                    return@setOnClickListener
                }
                dialog.dismiss()
                startUnlockStep3Countdown(dialogId, chatTitle)
            }
            (dialog.getButton(DialogInterface.BUTTON_NEGATIVE) as? TextView)?.setOnClickListener {
                dialog.dismiss()
            }
        }
        dialog.setOnDismissListener { AndroidUtilities.hideKeyboard(editText) }
        showDialog(dialog)
    }

    private fun startUnlockStep3Countdown(dialogId: Long, chatTitle: String) {
        val ctx = parentActivity ?: return
        cancelCountdown()

        var secondsLeft = 15
        val dialog = AlertDialog.Builder(ctx, resourceProvider)
            .setTitle(LocaleController.getString(R.string.VlessUnlockStep3Title))
            .setMessage(LocaleController.formatString(R.string.VlessUnlockStep3Body, chatTitle, secondsLeft))
            .setPositiveButton(LocaleController.formatString(R.string.VlessUnlockWaitButton, secondsLeft), null)
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .create()
        dialog.setDismissDialogByButtons(false)
        dialog.setCanceledOnTouchOutside(false)

        dialog.setOnShowListener {
            val posBtn = dialog.getButton(DialogInterface.BUTTON_POSITIVE) as? TextView
            val negBtn = dialog.getButton(DialogInterface.BUTTON_NEGATIVE) as? TextView
            negBtn?.setOnClickListener {
                cancelCountdown()
                dialog.dismiss()
            }

            if (posBtn != null) {
                posBtn.isEnabled = false
                posBtn.isClickable = false
                posBtn.alpha = 0.45f

                val tick = object : Runnable {
                    override fun run() {
                        if (!dialog.isShowing || parentActivity == null) {
                            cancelCountdown()
                            return
                        }
                        if (secondsLeft > 1) {
                            secondsLeft -= 1
                            posBtn.text = LocaleController.formatString(R.string.VlessUnlockWaitButton, secondsLeft)
                            dialog.setMessage(LocaleController.formatString(R.string.VlessUnlockStep3Body, chatTitle, secondsLeft))
                            AndroidUtilities.runOnUIThread(this, 1000L)
                        } else {
                            secondsLeft = 0
                            posBtn.text = LocaleController.getString(R.string.VlessUnlockConfirmFinal)
                            posBtn.isEnabled = true
                            posBtn.isClickable = true
                            posBtn.alpha = 1.0f
                            posBtn.setOnClickListener {
                                cancelCountdown()
                                dialog.dismiss()
                                VlessChatManager.removeWriteLock(currentAccount, dialogId)
                                listView.adapter?.update(true)
                                BulletinFactory.of(this@SelfWriteLocksActivity)
                                    .createSimpleBulletin(R.raw.done, LocaleController.formatString(R.string.VlessUnlockDoneToast, chatTitle))
                                    .show()
                            }
                        }
                    }
                }
                activeCountdownRunnable = tick
                AndroidUtilities.runOnUIThread(tick, 1000L)
            }
        }

        dialog.setOnDismissListener { cancelCountdown() }
        showDialog(dialog)
    }
}

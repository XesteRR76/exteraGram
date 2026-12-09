/*

 This is the source code of VlessGram / exteraGram for Android.

 Licensed under the GNU GPL v. 3 or later.

*/

package com.exteragram.messenger.ayu

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.exteragram.messenger.api.dto.DeletedMessageEntity
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ChatObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView
import java.io.File

class DeletedMessagesActivity @JvmOverloads constructor(args: Bundle? = null) : BaseFragment(args) {

    private var dialogId: Long = 0L
    private var listView: RecyclerListView? = null
    private var emptyView: TextView? = null
    private var items: ArrayList<DeletedMessageEntity> = ArrayList()
    private var listAdapter: ListAdapter? = null

    override fun onFragmentCreate(): Boolean {
        dialogId = arguments?.getLong("dialog_id", 0L) ?: 0L
        return super.onFragmentCreate()
    }

    override fun createView(context: Context): View {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back)
        actionBar.setAllowOverlayTitle(true)
        actionBar.setTitle(LocaleController.getString(R.string.AyuDeletedMessagesArchive))
        actionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                if (id == -1) {
                    finishFragment()
                } else if (id == MENU_CLEAR) {
                    confirmClearAll()
                }
            }
        })
        if (dialogId == 0L) {
            actionBar.createMenu().addItem(MENU_CLEAR, R.drawable.msg_clearcache)
        }

        val root = FrameLayout(context)
        root.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundGray))

        emptyView = TextView(context).apply {
            text = LocaleController.getString(R.string.AyuDeletedMessagesEmpty)
            setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            gravity = Gravity.CENTER
            setPadding(dp(24f), dp(24f), dp(24f), dp(24f))
            visibility = View.GONE
        }
        root.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER))

        listAdapter = ListAdapter(context)
        listView = RecyclerListView(context).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false)
            adapter = listAdapter
            setOnItemClickListener { _, position ->
                if (position in 0 until items.size) {
                    showEntryActions(items[position])
                }
            }
        }
        root.addView(listView, LayoutHelper.createFrameMatchParent())

        fragmentView = root
        reloadData()
        return root
    }

    private fun reloadData() {
        AyuHistoryController.getDeletedMessages(currentAccount, dialogId) { list ->
            items = ArrayList(list)
            listAdapter?.notifyDataSetChanged()
            emptyView?.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun confirmClearAll() {
        val ctx = parentActivity ?: return
        AlertDialog.Builder(ctx, resourceProvider)
            .setTitle(LocaleController.getString(R.string.AyuClearHistory))
            .setMessage(LocaleController.getString(R.string.AyuClearHistoryConfirm))
            .setPositiveButton(LocaleController.getString(R.string.ClearHistory)) { _, _ ->
                AyuHistoryController.clearAllHistory {
                    reloadData()
                    BulletinFactory.of(this).createSimpleBulletin(R.raw.ic_delete, LocaleController.getString(R.string.AyuHistoryCleared)).show()
                }
            }
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .show()
    }

    private fun showEntryActions(item: DeletedMessageEntity) {
        val ctx = parentActivity ?: return
        val actions = ArrayList<String>()
        val ids = ArrayList<Int>()
        if (!TextUtils.isEmpty(item.text)) {
            actions.add(LocaleController.getString(R.string.Copy))
            ids.add(ACTION_COPY)
        }
        val mediaFile = item.mediaPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
        if (mediaFile != null) {
            actions.add(LocaleController.getString(R.string.SaveToDownloads))
            ids.add(ACTION_SAVE_MEDIA)
        }
        actions.add(LocaleController.getString(R.string.ShowInChat))
        ids.add(ACTION_OPEN_CHAT)
        actions.add(LocaleController.getString(R.string.Delete))
        ids.add(ACTION_DELETE_ENTRY)

        AlertDialog.Builder(ctx, resourceProvider)
            .setTitle(resolveChatTitle(item))
            .setItems(actions.toTypedArray()) { _, which ->
                when (ids[which]) {
                    ACTION_COPY -> {
                        if (AndroidUtilities.addToClipboard(item.text)) {
                            BulletinFactory.of(this).createCopyBulletin(LocaleController.getString(R.string.TextCopied)).show()
                        }
                    }
                    ACTION_SAVE_MEDIA -> if (mediaFile != null) {
                        saveMediaToDownloads(ctx, mediaFile)
                    }
                    ACTION_OPEN_CHAT -> {
                        val b = Bundle()
                        if (item.dialogId > 0L) {
                            b.putLong("user_id", item.dialogId)
                        } else {
                            b.putLong("chat_id", -item.dialogId)
                        }
                        b.putInt("message_id", item.messageId)
                        presentFragment(ChatActivity(b))
                    }
                    ACTION_DELETE_ENTRY -> {
                        AyuHistoryController.removeDeletedEntry(currentAccount, item.dialogId, item.messageId) {
                            reloadData()
                        }
                    }
                }
            }
            .show()
    }

    private fun saveMediaToDownloads(ctx: Context, file: File) {
        Thread {
            val ok = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/VlessGram")
                    }
                    val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        ctx.contentResolver.openOutputStream(uri)?.use { out ->
                            file.inputStream().use { input -> input.copyTo(out) }
                        }
                        true
                    } else {
                        false
                    }
                } else {
                    val dstDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    if (dstDir != null && (dstDir.exists() || dstDir.mkdirs())) {
                        val dst = File(dstDir, file.name)
                        AndroidUtilities.copyFile(file, dst)
                        true
                    } else {
                        false
                    }
                }
            } catch (_: Throwable) {
                false
            }
            if (ok) {
                AndroidUtilities.runOnUIThread {
                    if (parentActivity != null) {
                        BulletinFactory.of(this).createSimpleBulletin(R.raw.done, LocaleController.getString(R.string.SaveToDownloads)).show()
                    }
                }
            }
        }.start()
    }

    private fun resolveChatTitle(item: DeletedMessageEntity): String {
        val chatTitle = if (item.dialogId > 0L) {
            messagesController.getUser(item.dialogId)?.let { UserObject.getUserName(it) } ?: item.senderName
        } else {
            val chat = messagesController.getChat(-item.dialogId)
            if (chat != null && !ChatObject.isNotInChat(chat)) chat.title else chat?.title ?: item.senderName
        }
        return chatTitle.ifEmpty { "Chat ${item.dialogId}" }
    }

    private inner class ListAdapter(private val ctx: Context) : RecyclerListView.SelectionAdapter() {
        override fun isEnabled(holder: RecyclerView.ViewHolder): Boolean = true

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val container = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = Theme.createRoundRectDrawable(dp(12f), getThemedColor(Theme.key_windowBackgroundWhite))
                setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
                layoutParams = RecyclerView.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT).apply {
                    leftMargin = dp(12f)
                    rightMargin = dp(12f)
                    topMargin = dp(6f)
                    bottomMargin = dp(4f)
                }
            }
            val titleView = TextView(ctx).apply {
                setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlueText))
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
                typeface = AndroidUtilities.bold()
            }
            val bodyView = TextView(ctx).apply {
                setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText))
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
                setPadding(0, dp(4f), 0, 0)
            }
            val thumbView = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                visibility = View.GONE
            }
            val metaView = TextView(ctx).apply {
                setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText))
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
                setPadding(0, dp(4f), 0, 0)
            }
            container.addView(titleView)
            container.addView(bodyView)
            container.addView(thumbView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 160, 0f, 6f, 0f, 0f))
            container.addView(metaView)
            container.tag = HolderViews(titleView, bodyView, thumbView, metaView)
            return RecyclerListView.Holder(container)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val item = items[position]
            val views = holder.itemView.tag as HolderViews
            val senderLabel = item.senderName.ifEmpty { resolveChatTitle(item) }
            val header = if (dialogId == 0L) {
                val chatTitle = resolveChatTitle(item)
                if (chatTitle != senderLabel && chatTitle.isNotEmpty()) "$senderLabel · $chatTitle" else senderLabel
            } else {
                senderLabel
            }
            views.titleView.text = header

            val mediaLabel = AyuHistoryController.formatMediaLabel(item.mediaType)
            val body = buildString {
                if (mediaLabel.isNotEmpty()) {
                    append("[").append(mediaLabel).append("]")
                    if (!TextUtils.isEmpty(item.text)) append(" ")
                }
                append(item.text)
            }.ifEmpty { "—" }
            views.bodyView.text = body

            val path = item.mediaPath
            val isPhoto = path != null && (item.mediaType.contains("photo") || path.endsWith(".jpg", true) || path.endsWith(".png", true) || path.endsWith(".webp", true))
            val bmp = if (isPhoto) {
                try {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(path, opts)
                    var sample = 1
                    while (opts.outWidth / sample > 720 || opts.outHeight / sample > 720) {
                        sample *= 2
                    }
                    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
                } catch (_: Throwable) {
                    null
                }
            } else null
            if (bmp != null) {
                views.thumbView.setImageBitmap(bmp)
                views.thumbView.visibility = View.VISIBLE
            } else {
                views.thumbView.setImageDrawable(null)
                views.thumbView.visibility = View.GONE
            }

            val deletedSec = item.deletedAt / 1000L
            val delTime = LocaleController.formatSmallDateChat(deletedSec) + ", " +
                LocaleController.getInstance().formatterDay.format(item.deletedAt)
            views.metaView.text = "${LocaleController.getString(R.string.AyuDeletedBadge)}: $delTime"
        }
    }

    private data class HolderViews(
        val titleView: TextView,
        val bodyView: TextView,
        val thumbView: ImageView,
        val metaView: TextView,
    )

    companion object {
        private const val MENU_CLEAR = 1
        private const val ACTION_COPY = 1
        private const val ACTION_SAVE_MEDIA = 2
        private const val ACTION_OPEN_CHAT = 3
        private const val ACTION_DELETE_ENTRY = 4

        @JvmStatic
        fun open(fragment: BaseFragment?, dialogId: Long) {
            if (fragment == null) return
            val args = Bundle()
            args.putLong("dialog_id", dialogId)
            fragment.presentFragment(DeletedMessagesActivity(args))
        }
    }
}

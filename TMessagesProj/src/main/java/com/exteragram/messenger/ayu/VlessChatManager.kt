/*

 This is the source code of VlessGram / exteraGram for Android.

 Licensed under the GNU GPL v. 3 or later.

*/

package com.exteragram.messenger.ayu

import android.content.Context
import android.content.DialogInterface
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.util.Base64
import android.util.Pair
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.ChatObject
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.NotificationsController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.UserObject
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.DialogsActivity
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Central state and helper manager for VlessGram chat privacy/control features:
 * - Bottom-pinned chats
 * - Self-write locks (timed or forever, high-friction unlock)
 * - Password-protected hidden Super-Archive (folderId = 777)
 * - Muted bot-sponsor Spam channels (folderId = 666)
 */
object VlessChatManager {

    const val FOLDER_ID_SPAM_CHANNELS = 666
    const val FOLDER_ID_SUPER_ARCHIVE = 777
    const val LOCK_FOREVER = Long.MAX_VALUE

    private const val PREFS_NAME = "vless_chat_features"
    private const val PREFIX_BOTTOM_PIN = "bottom_pin_"
    private const val PREFIX_WRITE_LOCK = "write_lock_"
    private const val PREFIX_SUPER_ARCH = "super_arch_"
    private const val PREFIX_SPAM_CHAN = "spam_chan_"
    private const val KEY_SA_SALT = "sa_pwd_salt"
    private const val KEY_SA_HASH = "sa_pwd_hash"
    private const val KEY_SA_FAILS = "sa_pwd_fails"
    private const val KEY_SA_COOLDOWN = "sa_pwd_cooldown_until"
    private const val PBKDF2_ITERATIONS = 10000

    private val bottomPinsCache = ConcurrentHashMap<Int, ConcurrentHashMap<Long, Long>>()
    private val writeLocksCache = ConcurrentHashMap<Int, ConcurrentHashMap<Long, Long>>()
    private val superArchiveCache = ConcurrentHashMap<Int, MutableSet<Long>>()
    private val spamChannelsCache = ConcurrentHashMap<Int, MutableSet<Long>>()

    @Volatile
    private var loaded = false
    private val loadLock = Any()

    private fun prefs(): SharedPreferences =
        ApplicationLoader.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(loadLock) {
            if (loaded) return
            try {
                val all = prefs().all
                for ((k, v) in all) {
                    when {
                        k.startsWith(PREFIX_BOTTOM_PIN) -> {
                            parseAccDid(k.removePrefix(PREFIX_BOTTOM_PIN))?.let { (acc, did) ->
                                val order = (v as? Number)?.toLong() ?: 0L
                                if (order > 0L) {
                                    bottomPinsCache.computeIfAbsent(acc) { ConcurrentHashMap() }[did] = order
                                }
                            }
                        }
                        k.startsWith(PREFIX_WRITE_LOCK) -> {
                            parseAccDid(k.removePrefix(PREFIX_WRITE_LOCK))?.let { (acc, did) ->
                                val until = (v as? Number)?.toLong() ?: 0L
                                if (until > 0L) {
                                    writeLocksCache.computeIfAbsent(acc) { ConcurrentHashMap() }[did] = until
                                }
                            }
                        }
                        k.startsWith(PREFIX_SUPER_ARCH) && v == true -> {
                            parseAccDid(k.removePrefix(PREFIX_SUPER_ARCH))?.let { (acc, did) ->
                                superArchiveCache.computeIfAbsent(acc) { ConcurrentHashMap.newKeySet() }.add(did)
                            }
                        }
                        k.startsWith(PREFIX_SPAM_CHAN) && v == true -> {
                            parseAccDid(k.removePrefix(PREFIX_SPAM_CHAN))?.let { (acc, did) ->
                                spamChannelsCache.computeIfAbsent(acc) { ConcurrentHashMap.newKeySet() }.add(did)
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                FileLog.e(t)
            } finally {
                loaded = true
            }
        }
    }

    private fun parseAccDid(suffix: String): kotlin.Pair<Int, Long>? {
        val idx = suffix.indexOf('_')
        if (idx <= 0 || idx >= suffix.length - 1) return null
        val acc = suffix.substring(0, idx).toIntOrNull() ?: return null
        val did = suffix.substring(idx + 1).toLongOrNull() ?: return null
        return kotlin.Pair(acc, did)
    }

    private fun reloadDialogsUi(accountId: Int) {
        val run = Runnable {
            val mc = MessagesController.getInstance(accountId)
            mc.sortDialogs(null)
            NotificationCenter.getInstance(accountId).postNotificationName(NotificationCenter.dialogsNeedReload)
            NotificationCenter.getInstance(accountId).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) run.run() else AndroidUtilities.runOnUIThread(run)
    }

    // ==================== 1. BOTTOM PIN ====================

    @JvmStatic
    fun isBottomPinned(accountId: Int, dialogId: Long): Boolean {
        if (dialogId == 0L) return false
        ensureLoaded()
        return bottomPinsCache[accountId]?.containsKey(dialogId) == true
    }

    @JvmStatic
    fun getBottomPinOrder(accountId: Int, dialogId: Long): Long {
        if (dialogId == 0L) return 0L
        ensureLoaded()
        return bottomPinsCache[accountId]?.get(dialogId) ?: 0L
    }

    @JvmStatic
    fun compareBottomPin(accountId: Int, d1: Long, d2: Long): Int {
        ensureLoaded()
        val map = bottomPinsCache[accountId] ?: return 0
        val o1 = map[d1] ?: 0L
        val o2 = map[d2] ?: 0L
        if (o1 == 0L && o2 == 0L) return 0
        if (o1 > 0L && o2 == 0L) return 1
        if (o1 == 0L && o2 > 0L) return -1
        return o1.compareTo(o2)
    }

    @JvmStatic
    fun toggleBottomPin(accountId: Int, dialogId: Long): Boolean {
        if (dialogId == 0L) return false
        ensureLoaded()
        val map = bottomPinsCache.computeIfAbsent(accountId) { ConcurrentHashMap() }
        val key = "$PREFIX_BOTTOM_PIN${accountId}_$dialogId"
        val nowPinned: Boolean
        if (map.containsKey(dialogId)) {
            map.remove(dialogId)
            prefs().edit().remove(key).apply()
            nowPinned = false
        } else {
            val order = System.currentTimeMillis()
            map[dialogId] = order
            prefs().edit().putLong(key, order).apply()
            nowPinned = true
        }
        reloadDialogsUi(accountId)
        return nowPinned
    }

    // ==================== 2. SELF-WRITE LOCK ====================

    @JvmStatic
    fun getWriteLockUntil(accountId: Int, dialogId: Long): Long {
        if (dialogId == 0L) return 0L
        ensureLoaded()
        val map = writeLocksCache[accountId] ?: return 0L
        val until = map[dialogId] ?: return 0L
        if (until != LOCK_FOREVER && System.currentTimeMillis() >= until) {
            map.remove(dialogId)
            prefs().edit().remove("$PREFIX_WRITE_LOCK${accountId}_$dialogId").apply()
            return 0L
        }
        return until
    }

    @JvmStatic
    fun isWriteLocked(accountId: Int, dialogId: Long): Boolean =
        getWriteLockUntil(accountId, dialogId) > 0L

    @JvmStatic
    fun setWriteLock(accountId: Int, dialogId: Long, durationMs: Long) {
        if (dialogId == 0L) return
        ensureLoaded()
        val until = if (durationMs <= 0L || durationMs == LOCK_FOREVER) {
            LOCK_FOREVER
        } else {
            System.currentTimeMillis() + durationMs
        }
        writeLocksCache.computeIfAbsent(accountId) { ConcurrentHashMap() }[dialogId] = until
        prefs().edit().putLong("$PREFIX_WRITE_LOCK${accountId}_$dialogId", until).apply()
        NotificationCenter.getInstance(accountId).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_CHAT)
    }

    @JvmStatic
    fun removeWriteLock(accountId: Int, dialogId: Long) {
        if (dialogId == 0L) return
        ensureLoaded()
        writeLocksCache[accountId]?.remove(dialogId)
        prefs().edit().remove("$PREFIX_WRITE_LOCK${accountId}_$dialogId").apply()
        NotificationCenter.getInstance(accountId).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_CHAT)
    }

    @JvmStatic
    fun getAllWriteLocks(accountId: Int): List<Pair<Long, Long>> {
        ensureLoaded()
        val map = writeLocksCache[accountId] ?: return emptyList()
        val now = System.currentTimeMillis()
        val res = ArrayList<Pair<Long, Long>>()
        val toRemove = ArrayList<Long>()
        for ((did, until) in map) {
            if (until != LOCK_FOREVER && now >= until) {
                toRemove.add(did)
            } else {
                res.add(Pair(did, until))
            }
        }
        if (toRemove.isNotEmpty()) {
            val ed = prefs().edit()
            for (did in toRemove) {
                map.remove(did)
                ed.remove("$PREFIX_WRITE_LOCK${accountId}_$did")
            }
            ed.apply()
        }
        res.sortByDescending { it.second }
        return res
    }

    @JvmStatic
    fun formatWriteLockBanner(accountId: Int, dialogId: Long): String {
        val until = getWriteLockUntil(accountId, dialogId)
        if (until <= 0L) return ""
        return if (until == LOCK_FOREVER) {
            LocaleController.getString(R.string.VlessWriteLockBannerForever)
        } else {
            val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
            LocaleController.formatString(R.string.VlessWriteLockBannerUntil, fmt.format(Date(until)))
        }
    }

    @JvmStatic
    fun formatWriteLockDuration(until: Long): String {
        return if (until == LOCK_FOREVER) {
            LocaleController.getString(R.string.VlessWriteLockForeverLabel)
        } else {
            val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
            LocaleController.formatString(R.string.VlessWriteLockUntilLabel, fmt.format(Date(until)))
        }
    }

    @JvmStatic
    fun showWriteLockPickerDialog(
        fragment: BaseFragment?,
        accountId: Int,
        dialogId: Long,
        onLocked: Runnable?
    ) {
        val ctx = fragment?.parentActivity ?: return
        val resourcesProvider = fragment.resourceProvider
        if (isWriteLocked(accountId, dialogId)) {
            AlertDialog.Builder(ctx, resourcesProvider)
                .setTitle(LocaleController.getString(R.string.VlessWriteLockTitle))
                .setMessage(formatWriteLockBanner(accountId, dialogId) + "\n\n" + LocaleController.getString(R.string.VlessWriteLockUnlockHint))
                .setPositiveButton(LocaleController.getString(R.string.OK), null)
                .show()
            return
        }

        val labels = arrayOf<CharSequence>(
            LocaleController.getString(R.string.VlessWriteLock1Hour),
            LocaleController.getString(R.string.VlessWriteLock8Hours),
            LocaleController.getString(R.string.VlessWriteLock24Hours),
            LocaleController.getString(R.string.VlessWriteLock7Days),
            LocaleController.getString(R.string.VlessWriteLock30Days),
            LocaleController.getString(R.string.VlessWriteLockForever),
        )
        val durations = longArrayOf(
            3600_000L,
            8L * 3600_000L,
            24L * 3600_000L,
            7L * 24L * 3600_000L,
            30L * 24L * 3600_000L,
            LOCK_FOREVER,
        )

        AlertDialog.Builder(ctx, resourcesProvider)
            .setTitle(LocaleController.getString(R.string.VlessWriteLockTitle))
            .setItems(labels) { _, which ->
                val dur = durations[which]
                if (dur == LOCK_FOREVER) {
                    AlertDialog.Builder(ctx, resourcesProvider)
                        .setTitle(LocaleController.getString(R.string.VlessWriteLockForever))
                        .setMessage(LocaleController.getString(R.string.VlessWriteLockConfirmForever))
                        .setPositiveButton(LocaleController.getString(R.string.VlessWriteLockApply)) { _, _ ->
                            setWriteLock(accountId, dialogId, LOCK_FOREVER)
                            onLocked?.run()
                            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, formatWriteLockBanner(accountId, dialogId)).show()
                        }
                        .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                        .show()
                } else {
                    setWriteLock(accountId, dialogId, dur)
                    onLocked?.run()
                    BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, formatWriteLockBanner(accountId, dialogId)).show()
                }
            }
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .show()
    }

    // ==================== 3. SUPER ARCHIVE (777) ====================

    @JvmStatic
    @Volatile
    var superArchiveSessionUnlocked: Boolean = false
        private set

    @JvmStatic
    fun lockSuperArchiveSession() {
        superArchiveSessionUnlocked = false
    }

    @JvmStatic
    fun hasSuperArchivePassword(): Boolean {
        val p = prefs()
        return !p.getString(KEY_SA_HASH, null).isNullOrEmpty() && !p.getString(KEY_SA_SALT, null).isNullOrEmpty()
    }

    @JvmStatic
    fun setSuperArchivePassword(password: String) {
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        val hash = pbkdf2(password, salt)
        prefs().edit()
            .putString(KEY_SA_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_SA_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .putInt(KEY_SA_FAILS, 0)
            .putLong(KEY_SA_COOLDOWN, 0L)
            .apply()
    }

    @JvmStatic
    fun verifySuperArchivePassword(password: String): Boolean {
        val p = prefs()
        val saltB64 = p.getString(KEY_SA_SALT, null) ?: return false
        val hashB64 = p.getString(KEY_SA_HASH, null) ?: return false
        return try {
            val salt = Base64.decode(saltB64, Base64.NO_WRAP)
            val expected = Base64.decode(hashB64, Base64.NO_WRAP)
            val actual = pbkdf2(password, salt)
            constantTimeEquals(expected, actual)
        } catch (t: Throwable) {
            FileLog.e(t)
            false
        }
    }

    private fun pbkdf2(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }

    @JvmStatic
    fun isSuperArchived(accountId: Int, dialogId: Long): Boolean {
        if (dialogId == 0L) return false
        ensureLoaded()
        return superArchiveCache[accountId]?.contains(dialogId) == true
    }

    @JvmStatic
    fun setSuperArchived(accountId: Int, dialogId: Long, archived: Boolean) {
        if (dialogId == 0L) return
        ensureLoaded()
        val set = superArchiveCache.computeIfAbsent(accountId) { ConcurrentHashMap.newKeySet() }
        val key = "$PREFIX_SUPER_ARCH${accountId}_$dialogId"
        if (archived) {
            set.add(dialogId)
            prefs().edit().putBoolean(key, true).apply()
            NotificationsController.getInstance(accountId).removeNotificationsForDialog(dialogId)
        } else {
            set.remove(dialogId)
            prefs().edit().remove(key).apply()
        }
        reloadDialogsUi(accountId)
    }

    @JvmStatic
    fun promptToggleSuperArchive(fragment: BaseFragment?, accountId: Int, dialogId: Long) {
        if (fragment == null || fragment.parentActivity == null || dialogId == 0L) return
        val currentlyIn = isSuperArchived(accountId, dialogId)
        ensureSuperArchiveAuthenticated(fragment, isSetupAllowed = true) {
            setSuperArchived(accountId, dialogId, !currentlyIn)
            BulletinFactory.of(fragment).createSimpleBulletin(
                if (!currentlyIn) R.raw.chats_archive else R.raw.chats_unarchive,
                LocaleController.getString(
                    if (!currentlyIn) R.string.VlessSuperArchiveMovedIn else R.string.VlessSuperArchiveMovedOut
                )
            ).show()
        }
    }

    @JvmStatic
    fun promptOpenSuperArchive(fragment: BaseFragment?, accountId: Int) {
        if (fragment == null || fragment.parentActivity == null) return
        ensureSuperArchiveAuthenticated(fragment, isSetupAllowed = true) {
            val args = Bundle()
            args.putInt("folderId", FOLDER_ID_SUPER_ARCHIVE)
            fragment.presentFragment(DialogsActivity(args))
        }
    }

    private fun ensureSuperArchiveAuthenticated(
        fragment: BaseFragment,
        isSetupAllowed: Boolean,
        onAuthenticated: () -> Unit
    ) {
        val ctx = fragment.parentActivity ?: return
        val rp = fragment.resourceProvider

        val cooldownUntil = prefs().getLong(KEY_SA_COOLDOWN, 0L)
        val now = System.currentTimeMillis()
        if (cooldownUntil > now) {
            val sec = ((cooldownUntil - now) / 1000L).coerceAtLeast(1L)
            BulletinFactory.of(fragment).createSimpleBulletin(
                R.raw.error,
                LocaleController.formatString(R.string.VlessSuperArchiveCooldown, sec)
            ).show()
            return
        }

        if (!hasSuperArchivePassword()) {
            if (!isSetupAllowed) return
            showSetSuperArchivePasswordDialog(fragment, ctx, rp, onAuthenticated)
            return
        }

        val editText = createPasswordField(ctx, rp, LocaleController.getString(R.string.VlessSuperArchiveEnterPassword))
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(editText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24f, 6f, 24f, 10f))
        }

        val dialog = AlertDialog.Builder(ctx, rp)
            .setTitle(LocaleController.getString(R.string.VlessSuperArchiveTitle))
            .setView(container)
            .setWidth(AndroidUtilities.dp(296f))
            .setPositiveButton(LocaleController.getString(R.string.OK), null)
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .create()
        dialog.setDismissDialogByButtons(false)
        dialog.setOnShowListener {
            editText.requestFocus()
            AndroidUtilities.showKeyboard(editText)
            val posBtn = dialog.getButton(DialogInterface.BUTTON_POSITIVE) as? TextView
            posBtn?.setOnClickListener {
                val pwd = editText.text?.toString() ?: ""
                if (verifySuperArchivePassword(pwd)) {
                    prefs().edit().putInt(KEY_SA_FAILS, 0).putLong(KEY_SA_COOLDOWN, 0L).apply()
                    superArchiveSessionUnlocked = true
                    dialog.dismiss()
                    onAuthenticated()
                } else {
                    val fails = prefs().getInt(KEY_SA_FAILS, 0) + 1
                    if (fails >= 3) {
                        prefs().edit()
                            .putInt(KEY_SA_FAILS, 0)
                            .putLong(KEY_SA_COOLDOWN, System.currentTimeMillis() + 30_000L)
                            .apply()
                        dialog.dismiss()
                        BulletinFactory.of(fragment).createSimpleBulletin(
                            R.raw.error,
                            LocaleController.formatString(R.string.VlessSuperArchiveCooldown, 30)
                        ).show()
                    } else {
                        prefs().edit().putInt(KEY_SA_FAILS, fails).apply()
                        editText.setText("")
                        AndroidUtilities.shakeView(editText)
                    }
                }
            }
            val negBtn = dialog.getButton(DialogInterface.BUTTON_NEGATIVE) as? TextView
            negBtn?.setOnClickListener { dialog.dismiss() }
        }
        dialog.setOnDismissListener { AndroidUtilities.hideKeyboard(editText) }
        fragment.showDialog(dialog)
    }

    private fun showSetSuperArchivePasswordDialog(
        fragment: BaseFragment,
        ctx: Context,
        rp: Theme.ResourcesProvider?,
        onDone: () -> Unit
    ) {
        val pwd1 = createPasswordField(ctx, rp, LocaleController.getString(R.string.VlessSuperArchiveNewPassword))
        val pwd2 = createPasswordField(ctx, rp, LocaleController.getString(R.string.VlessSuperArchiveRepeatPassword))
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(pwd1, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24f, 6f, 24f, 6f))
            addView(pwd2, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24f, 0f, 24f, 10f))
        }

        val dialog = AlertDialog.Builder(ctx, rp)
            .setTitle(LocaleController.getString(R.string.VlessSuperArchiveSetupTitle))
            .setMessage(LocaleController.getString(R.string.VlessSuperArchiveSetupSub))
            .setView(container)
            .setWidth(AndroidUtilities.dp(300f))
            .setPositiveButton(LocaleController.getString(R.string.Done), null)
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .create()
        dialog.setDismissDialogByButtons(false)
        dialog.setOnShowListener {
            pwd1.requestFocus()
            AndroidUtilities.showKeyboard(pwd1)
            (dialog.getButton(DialogInterface.BUTTON_POSITIVE) as? TextView)?.setOnClickListener {
                val p1 = pwd1.text?.toString() ?: ""
                val p2 = pwd2.text?.toString() ?: ""
                if (p1.length < 4) {
                    AndroidUtilities.shakeView(pwd1)
                    BulletinFactory.of(fragment).createSimpleBulletin(R.raw.error, LocaleController.getString(R.string.VlessSuperArchivePasswordShort)).show()
                    return@setOnClickListener
                }
                if (p1 != p2) {
                    AndroidUtilities.shakeView(pwd2)
                    return@setOnClickListener
                }
                setSuperArchivePassword(p1)
                superArchiveSessionUnlocked = true
                dialog.dismiss()
                onDone()
            }
            (dialog.getButton(DialogInterface.BUTTON_NEGATIVE) as? TextView)?.setOnClickListener { dialog.dismiss() }
        }
        dialog.setOnDismissListener { AndroidUtilities.hideKeyboard(pwd1) }
        fragment.showDialog(dialog)
    }

    private fun createPasswordField(ctx: Context, rp: Theme.ResourcesProvider?, hint: String): EditTextBoldCursor {
        return EditTextBoldCursor(ctx).apply {
            lineYFix = true
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17f)
            setTextColor(Theme.getColor(Theme.key_dialogTextBlack, rp))
            setHintColor(Theme.getColor(Theme.key_groupcreate_hintText, rp))
            setHintText(hint)
            isFocusable = true
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            background = null
            setLineColors(
                Theme.getColor(Theme.key_windowBackgroundWhiteInputField, rp),
                Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, rp),
                Theme.getColor(Theme.key_text_RedRegular, rp)
            )
            setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, rp))
            setPadding(0, AndroidUtilities.dp(6f), 0, AndroidUtilities.dp(6f))
        }
    }

    // ==================== 5. SPAM CHANNELS (666) ====================

    @JvmStatic
    fun isSpamChannel(accountId: Int, dialogId: Long): Boolean {
        if (dialogId == 0L) return false
        ensureLoaded()
        return spamChannelsCache[accountId]?.contains(dialogId) == true
    }

    @JvmStatic
    fun getSpamChannels(accountId: Int): Set<Long> {
        ensureLoaded()
        return spamChannelsCache[accountId]?.toSet() ?: emptySet()
    }

    @JvmStatic
    fun setSpamChannel(accountId: Int, dialogId: Long, isSpam: Boolean) {
        if (dialogId == 0L) return
        ensureLoaded()
        val set = spamChannelsCache.computeIfAbsent(accountId) { ConcurrentHashMap.newKeySet() }
        val key = "$PREFIX_SPAM_CHAN${accountId}_$dialogId"
        if (isSpam) {
            set.add(dialogId)
            prefs().edit().putBoolean(key, true).apply()
            val mc = MessagesController.getInstance(accountId)
            if (dialogId < 0L) {
                val chat = mc.getChat(-dialogId)
                if (chat != null && ChatObject.isNotInChat(chat)) {
                    mc.addUserToChat(-dialogId, UserConfig.getInstance(accountId).getCurrentUser(), 0, null, null, null)
                }
            }
            NotificationsController.getInstance(accountId).setDialogNotificationsSettings(
                dialogId,
                0,
                NotificationsController.SETTING_MUTE_FOREVER
            )
            NotificationsController.getInstance(accountId).removeNotificationsForDialog(dialogId)
        } else {
            set.remove(dialogId)
            prefs().edit().remove(key).apply()
        }
        reloadDialogsUi(accountId)
    }

    @JvmStatic
    fun openSpamChannelsScreen(fragment: BaseFragment?) {
        if (fragment == null) return
        val args = Bundle()
        args.putInt("folderId", FOLDER_ID_SPAM_CHANNELS)
        fragment.presentFragment(DialogsActivity(args))
    }

    @JvmStatic
    fun leaveAllSpamChannels(fragment: BaseFragment?, accountId: Int) {
        val ctx = fragment?.parentActivity ?: return
        val channels = getSpamChannels(accountId)
        if (channels.isEmpty()) {
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, LocaleController.getString(R.string.VlessSpamChannelsEmpty)).show()
            return
        }
        AlertDialog.Builder(ctx, fragment.resourceProvider)
            .setTitle(LocaleController.getString(R.string.VlessSpamLeaveAllTitle))
            .setMessage(LocaleController.formatString(R.string.VlessSpamLeaveAllConfirm, channels.size))
            .setPositiveButton(LocaleController.getString(R.string.VlessSpamLeaveAllButton)) { _, _ ->
                val mc = MessagesController.getInstance(accountId)
                val selfUser = UserConfig.getInstance(accountId).getCurrentUser()
                val ed = prefs().edit()
                val set = spamChannelsCache[accountId]
                for (did in channels) {
                    if (did < 0L && selfUser != null) {
                        val chat = mc.getChat(-did)
                        if (chat != null && !ChatObject.isNotInChat(chat)) {
                            mc.deleteParticipantFromChat(-did, selfUser, null, true, false)
                        }
                    }
                    set?.remove(did)
                    ed.remove("$PREFIX_SPAM_CHAN${accountId}_$did")
                }
                ed.apply()
                reloadDialogsUi(accountId)
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.ic_delete, LocaleController.getString(R.string.VlessSpamLeftAllDone)).show()
            }
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .show()
    }

    @JvmStatic
    fun resolveDialogTitle(accountId: Int, dialogId: Long): String {
        val mc = MessagesController.getInstance(accountId)
        if (dialogId > 0L) {
            val u = mc.getUser(dialogId)
            if (u != null) {
                val n = UserObject.getUserName(u)
                if (!TextUtils.isEmpty(n)) return n
            }
        } else {
            val c = mc.getChat(-dialogId)
            if (c != null && !TextUtils.isEmpty(c.title)) return c.title
        }
        return "Chat $dialogId"
    }
}

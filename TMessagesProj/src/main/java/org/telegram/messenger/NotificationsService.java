/*
 * This is the source code of Telegram for Android v. 1.3.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

import com.exteragram.messenger.ExteraConfig;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.LaunchActivity;

public class NotificationsService extends Service {

    public static final String ACTION_STOP_KEEP_ALIVE = "org.telegram.messenger.STOP_AYU_KEEP_ALIVE";
    private static final String GUARD_CHANNEL_ID = "vlessgram_ayu_guard";
    private static final int GUARD_NOTIFICATION_ID = 7788;
    private static final long KEEP_ALIVE_INTERVAL_MS = 45_000L;

    private boolean isForegroundGuard = false;

    private final Runnable keepAliveRunnable = new Runnable() {
        @Override
        public void run() {
            if (!shouldRunForegroundGuard()) {
                return;
            }
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (UserConfig.getInstance(a).isClientActivated()) {
                    ConnectionsManager.getInstance(a).keepAliveInBackground();
                }
            }
            Utilities.stageQueue.postRunnable(this, KEEP_ALIVE_INTERVAL_MS);
        }
    };

    public static boolean shouldRunForegroundGuard() {
        return ExteraConfig.getSaveDeletedMessages() && ExteraConfig.getKeepAliveForDeletedMessages();
    }

    public static void syncForegroundState() {
        Context ctx = ApplicationLoader.applicationContext;
        if (ctx == null) {
            return;
        }
        try {
            Intent intent = new Intent(ctx, NotificationsService.class);
            if (shouldRunForegroundGuard()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ctx.startForegroundService(intent);
                } else {
                    ctx.startService(intent);
                }
            } else {
                SharedPreferences preferences = MessagesController.getGlobalNotificationsSettings();
                if (preferences.getBoolean("pushService", true)) {
                    ctx.startService(intent);
                } else {
                    ctx.stopService(intent);
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ApplicationLoader.postInitApplication();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP_KEEP_ALIVE.equals(intent.getAction())) {
            ExteraConfig.setKeepAliveForDeletedMessages(false);
            stopForegroundGuard();
            SharedPreferences preferences = MessagesController.getGlobalNotificationsSettings();
            if (!preferences.getBoolean("pushService", true)) {
                stopSelf();
            }
            return START_NOT_STICKY;
        }

        if (shouldRunForegroundGuard()) {
            startForegroundGuard();
        } else {
            stopForegroundGuard();
        }
        return START_STICKY;
    }

    private void startForegroundGuard() {
        try {
            ensureGuardChannel();

            Intent openAppIntent = new Intent(this, LaunchActivity.class);
            PendingIntent openPending = PendingIntent.getActivity(
                this,
                0,
                openAppIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
            );

            Intent disableIntent = new Intent(this, NotificationsService.class).setAction(ACTION_STOP_KEEP_ALIVE);
            PendingIntent disablePending = PendingIntent.getService(
                this,
                GUARD_NOTIFICATION_ID,
                disableIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
            );

            Notification notification = new NotificationCompat.Builder(this, GUARD_CHANNEL_ID)
                .setSmallIcon(R.drawable.notification)
                .setContentTitle(LocaleController.getString(R.string.VlessKeepAliveNotifTitle))
                .setContentText(LocaleController.getString(R.string.VlessKeepAliveNotifSub))
                .setContentIntent(openPending)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setOngoing(true)
                .setSilent(true)
                .addAction(0, LocaleController.getString(R.string.VlessKeepAliveStopAction), disablePending)
                .build();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(GUARD_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(GUARD_NOTIFICATION_ID, notification);
            }
            isForegroundGuard = true;
            Utilities.stageQueue.cancelRunnable(keepAliveRunnable);
            Utilities.stageQueue.postRunnable(keepAliveRunnable, KEEP_ALIVE_INTERVAL_MS);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private void stopForegroundGuard() {
        Utilities.stageQueue.cancelRunnable(keepAliveRunnable);
        if (isForegroundGuard) {
            isForegroundGuard = false;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE);
                } else {
                    stopForeground(true);
                }
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
    }

    private void ensureGuardChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(GUARD_CHANNEL_ID) == null) {
                NotificationChannel channel = new NotificationChannel(
                    GUARD_CHANNEL_ID,
                    LocaleController.getString(R.string.VlessKeepAliveNotifTitle),
                    NotificationManager.IMPORTANCE_LOW
                );
                channel.setDescription(LocaleController.getString(R.string.VlessKeepAliveNotifSub));
                channel.setSound(null, null);
                channel.enableVibration(false);
                channel.setShowBadge(false);
                nm.createNotificationChannel(channel);
            }
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        stopForegroundGuard();
        super.onDestroy();
        SharedPreferences preferences = MessagesController.getGlobalNotificationsSettings();
        if (preferences.getBoolean("pushService", true) || shouldRunForegroundGuard()) {
            Intent intent = new Intent("org.telegram.start");
            intent.setPackage(getPackageName());
            sendBroadcast(intent);
        }
    }
}

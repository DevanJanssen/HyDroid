// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

package org.hyprism.game;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * Keeps the launcher's process, the CPU and Wi-Fi awake while it installs the game or waits for a login
 * in the browser, with a notification. The work itself runs in the launcher (KeepAlive.cs), which starts
 * this service again with each change, the last time with nothing left to do.
 */
public class KeepAliveService extends Service {
    private static final String PERCENT_EXTRA = "org.hyprism.game.PERCENT";
    private static final String LOGIN_EXTRA = "org.hyprism.game.LOGIN";
    private static final String CHANNEL = "downloads";
    private PowerManager.WakeLock cpu;
    private WifiManager.WifiLock wifi;

    @Override
    public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL, "Downloads and sign-in", NotificationManager.IMPORTANCE_LOW));
        cpu = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hydroid:keepalive");
        cpu.acquire();
        wifi = getSystemService(WifiManager.class).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "hydroid:keepalive");
        wifi.acquire();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        int percent = intent.getIntExtra(PERCENT_EXTRA, -1);
        boolean login = intent.getBooleanExtra(LOGIN_EXTRA, false);
        boolean installing = percent >= 0;
        // Also before stopping: Android ends an app whose foreground service stops without having shown.
        startForeground(1, new Notification.Builder(this, CHANNEL)
            .setSmallIcon(installing ? android.R.drawable.stat_sys_download : android.R.drawable.stat_notify_sync)
            .setContentTitle(getApplicationInfo().loadLabel(getPackageManager()))
            .setContentText(installing ? percent + "%" : "Finish signing in with your browser, then tap here")
            .setProgress(installing ? 100 : 0, Math.max(0, percent), false)
            .setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this, 0,
                getPackageManager().getLaunchIntentForPackage(getPackageName()), PendingIntent.FLAG_IMMUTABLE))
            .build());
        if (!installing && !login)
            stopSelf(startId);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        wifi.release();
        cpu.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

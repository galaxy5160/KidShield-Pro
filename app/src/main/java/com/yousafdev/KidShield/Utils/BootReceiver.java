package com.yousafdev.KidShield.Utils;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import com.yousafdev.KidShield.Services.MonitoringService;

import java.util.concurrent.TimeUnit;

public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "BootReceiver";
    // 15-minute light sync. The old 1-minute full sync rewrote call/SMS/app
    // lists every minute and ate battery, data and Firebase writes.
    private static final long SYNC_INTERVAL = TimeUnit.MINUTES.toMillis(15);

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)
                || "com.htc.intent.action.QUICKBOOT_POWERON".equals(action)
                // App update ke baad bhi MonitoringService (watchdog) wapas chale.
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);
        if (!boot) return;
        Log.d(TAG, "Boot/update (" + action + "). Starting services and alarms.");

        // 1. Start the main MonitoringService (app blocking + Accessibility watchdog)
        try {
            Intent serviceIntent = new Intent(context, MonitoringService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent);
            } else {
                context.startService(serviceIntent);
            }
        } catch (Exception e) {
            // Kuch OEM/Android version background FGS rok dete hain; alarm
            // wala rasta phir bhi service ko jaga dega.
            Log.w(TAG, "MonitoringService start failed, alarm will retry", e);
        }

        // 2. Schedule the periodic data sync using AlarmManager
        scheduleDataSync(context);
    }

    public static void scheduleDataSync(Context context) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        Intent intent = new Intent(context, AlarmReceiver.class);

        // Use FLAG_IMMUTABLE for security on newer Android versions
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT : PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent pendingIntent = PendingIntent.getBroadcast(context, 0, intent, flags);


        if (alarmManager != null) {
            // Cancel any existing alarms to avoid duplicates
            alarmManager.cancel(pendingIntent);

            // Set an inexact repeating alarm. This is more battery-friendly.
            // The alarm will first trigger after the interval and then repeat.
            alarmManager.setInexactRepeating(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + SYNC_INTERVAL,
                    SYNC_INTERVAL,
                    pendingIntent
            );
            Log.d(TAG, "Data sync alarm scheduled to run every " + TimeUnit.MILLISECONDS.toMinutes(SYNC_INTERVAL) + " minute(s).");
        } else {
            Log.e(TAG, "AlarmManager is null. Cannot schedule data sync.");
        }
    }
}
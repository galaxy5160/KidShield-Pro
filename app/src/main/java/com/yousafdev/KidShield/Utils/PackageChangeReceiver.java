package com.yousafdev.KidShield.Utils;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import com.yousafdev.KidShield.Services.MonitoringService;

public class PackageChangeReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getData() == null) return;
        Uri data = intent.getData();
        String packageName = data.getSchemeSpecificPart();
        if (packageName == null || packageName.equals(context.getPackageName())) return;

        String action = intent.getAction();
        if (Intent.ACTION_PACKAGE_ADDED.equals(action) && !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
            String appLabel = resolveAppLabel(context, packageName);
            AlertReporter.sendAlert(
                    "APP_INSTALL",
                    "New App Installed",
                    appLabel + " (" + packageName + ") was installed on the child's device.",
                    "MEDIUM"
            );
            triggerSync(context);
        } else if (Intent.ACTION_PACKAGE_REMOVED.equals(action) && !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
            AlertReporter.sendAlert(
                    "APP_UNINSTALL",
                    "App Uninstalled",
                    packageName + " was removed from the child's device.",
                    "MEDIUM"
            );
            triggerSync(context);
        }
    }

    private String resolveAppLabel(Context context, String packageName) {
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(packageName, 0);
            return info.loadLabel(pm).toString();
        } catch (Exception e) {
            return packageName;
        }
    }

    private void triggerSync(Context context) {
        Intent serviceIntent = new Intent(context, MonitoringService.class);
        serviceIntent.setAction(MonitoringService.ACTION_SYNC_DATA);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent);
        } else {
            context.startService(serviceIntent);
        }
    }
}

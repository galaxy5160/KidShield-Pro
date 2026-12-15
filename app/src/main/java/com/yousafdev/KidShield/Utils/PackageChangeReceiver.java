package com.yousafdev.KidShield.Utils;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.FirebaseDatabase;
import com.yousafdev.KidShield.Services.MonitoringService;

import java.util.HashSet;
import java.util.Set;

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
            boolean autoBlocked = maybeAutoBlock(context, packageName);
            if (autoBlocked) {
                AlertReporter.sendAlert(
                        "APP_INSTALL",
                        "New App Blocked",
                        appLabel + " (" + packageName + ") was installed and auto-blocked. "
                                + "Parent can unblock it from App Blocker.",
                        "MEDIUM"
                );
            } else {
                AlertReporter.sendAlert(
                        "APP_INSTALL",
                        "New App Installed",
                        appLabel + " (" + packageName + ") was installed on the child's device.",
                        "MEDIUM"
                );
            }
            triggerSync(context);
        } else if (Intent.ACTION_PACKAGE_REMOVED.equals(action) && !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
            // Baseline se hatao taaki dobara install ho to naya app lage.
            KidPrefs.removeKnownPackage(context, packageName);
            AlertReporter.sendAlert(
                    "APP_UNINSTALL",
                    "App Uninstalled",
                    packageName + " was removed from the child's device.",
                    "MEDIUM"
            );
            triggerSync(context);
        }
    }

    /**
     * Naye app auto-block ka turant wala rasta. Baseline hi na ho to abhi ke
     * saare app baseline ban jate hain aur kuch block nahi hota — purane app
     * galti se band na hon, ye sabse zaroori hai.
     */
    private boolean maybeAutoBlock(Context context, String packageName) {
        Set<String> known = KidPrefs.getKnownPackages(context);
        if (known == null) {
            Set<String> baseline = new HashSet<>();
            try {
                for (ApplicationInfo app : context.getPackageManager()
                        .getInstalledApplications(PackageManager.GET_META_DATA)) {
                    baseline.add(app.packageName);
                }
            } catch (Exception ignored) {}
            KidPrefs.setKnownPackages(context, baseline);
            return false;
        }
        boolean isNew = !known.contains(packageName);
        KidPrefs.addKnownPackage(context, packageName);
        if (!isNew || !KidPrefs.isBlockNewAppsEnabled(context)) return false;
        if (context.getPackageManager().getLaunchIntentForPackage(packageName) == null) return false;

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) return false;
        FirebaseDatabase.getInstance().getReference("users")
                .child(user.getUid())
                .child("blocked_apps")
                .child(packageName.replace(".", "_"))
                .setValue(true);
        return true;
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

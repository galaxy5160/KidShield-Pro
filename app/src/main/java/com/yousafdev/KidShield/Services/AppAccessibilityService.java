package com.yousafdev.KidShield.Services;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import com.yousafdev.KidShield.Activities.PinLockActivity;
import com.yousafdev.KidShield.Utils.AlertReporter;
import com.yousafdev.KidShield.Utils.KidPrefs;

import java.util.Locale;

public class AppAccessibilityService extends AccessibilityService {

    private static final String TAG = "AppAccessibilityService";
    public static final String ACTION_FOREGROUND_APP = "com.yousafdev.KidShield.ACTION_FOREGROUND_APP";
    public static final String EXTRA_PACKAGE_NAME = "packageName";
    private long lastTamperTriggerMs = 0L;

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        String packageName = event.getPackageName().toString();

        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (event.getClassName() != null) {
                ComponentName componentName = new ComponentName(packageName, event.getClassName().toString());
                String pkg = componentName.getPackageName();
                Intent intent = new Intent(ACTION_FOREGROUND_APP);
                intent.putExtra(EXTRA_PACKAGE_NAME, pkg);
                sendBroadcast(intent);
            }
        }

        if (KidPrefs.isUninstallProtectionEnabled(this) && isSettingsOrInstaller(packageName)) {
            checkForUninstallAttempt();
        }
    }

    private boolean isSettingsOrInstaller(String pkg) {
        return pkg.equals("com.android.settings")
                || pkg.equals("com.google.android.packageinstaller")
                || pkg.equals("com.android.packageinstaller")
                || pkg.contains("packageinstaller");
    }

    private void checkForUninstallAttempt() {
        long now = System.currentTimeMillis();
        if (now - lastTamperTriggerMs < 2500L) return;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        StringBuilder sb = new StringBuilder();
        collectText(root, sb, 0);
        String text = sb.toString().toLowerCase(Locale.ROOT);

        boolean mentionsApp = text.contains("kidshield");
        boolean mentionsDangerAction = text.contains("uninstall")
                || text.contains("deactivate")
                || text.contains("force stop")
                || text.contains("device admin")
                || text.contains("remove active admin");

        if (mentionsApp && mentionsDangerAction) {
            lastTamperTriggerMs = now;
            AlertReporter.sendAlert(
                    "TAMPER",
                    "Uninstall / Force-Stop Blocked",
                    "Child attempted to access KidShield uninstall/admin settings.",
                    "HIGH"
            );
            Intent pinIntent = new Intent(this, PinLockActivity.class);
            pinIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(pinIntent);
        }
    }

    private void collectText(AccessibilityNodeInfo node, StringBuilder sb, int depth) {
        if (node == null || depth > 12) return;
        if (node.getText() != null) sb.append(node.getText()).append(' ');
        if (node.getContentDescription() != null) sb.append(node.getContentDescription()).append(' ');
        for (int i = 0; i < node.getChildCount(); i++) {
            collectText(node.getChild(i), sb, depth + 1);
        }
    }

    @Override
    public void onInterrupt() {
        Log.d(TAG, "Accessibility Service Interrupted");
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        AccessibilityServiceInfo info = new AccessibilityServiceInfo();
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        info.flags = AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        info.notificationTimeout = 100;
        setServiceInfo(info);
        Log.d(TAG, "Accessibility Service Connected");
    }
}

package com.yousafdev.KidShield.Services;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Build;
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

        if (KidPrefs.isNetworkLockEnabled(this) && "com.android.systemui".equals(packageName)) {
            checkQuickSettingsNetworkGuard(event);
            return;
        }

        if (isSettingsOrInstaller(packageName)) {
            checkSettingsTamperAndNetwork(packageName);
        }
    }

    private void checkQuickSettingsNetworkGuard(AccessibilityEvent event) {
        long now = System.currentTimeMillis();
        if (now - lastTamperTriggerMs < 2000L) return;

        // 1. Direct tap on a Wi-Fi / Mobile Data / Internet / Airplane Quick Settings tile
        if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            StringBuilder clicked = new StringBuilder();
            if (event.getText() != null) {
                for (CharSequence cs : event.getText()) clicked.append(cs).append(' ');
            }
            if (event.getContentDescription() != null) clicked.append(event.getContentDescription());
            String t = clicked.toString().toLowerCase(Locale.ROOT);
            if (containsNetworkTileKeyword(t)) {
                triggerQuickSettingsBlock("Child tapped Quick Settings network/airplane control.");
                return;
            }
        }

        // 2. Expanded Quick Settings panel showing network & airplane tiles
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        StringBuilder sb = new StringBuilder();
        collectText(root, sb, 0);
        String text = sb.toString().toLowerCase(Locale.ROOT);

        boolean hasAirplane = text.contains("airplane mode") || text.contains("aeroplane mode");
        boolean hasNetworkTile = text.contains("mobile data") || text.contains("internet")
                || text.contains("wi-fi") || text.contains("wifi") || text.contains("cellular");
        if (hasAirplane && hasNetworkTile) {
            triggerQuickSettingsBlock("Child expanded Quick Settings network/airplane panel.");
        }
    }

    private boolean containsNetworkTileKeyword(String t) {
        return t.contains("wi-fi") || t.contains("wifi") || t.contains("mobile data")
                || t.contains("internet") || t.contains("airplane") || t.contains("aeroplane")
                || t.contains("hotspot") || t.contains("cellular");
    }

    private void triggerQuickSettingsBlock(String alertMsg) {
        lastTamperTriggerMs = System.currentTimeMillis();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
        } else {
            performGlobalAction(GLOBAL_ACTION_HOME);
        }
        AlertReporter.sendAlert("TAMPER", "Network / Airplane Guard", alertMsg, "HIGH");
        launchPinLock("Wi-Fi, Mobile Data, and Airplane Mode controls are locked by your parent.");
    }

    private boolean isSettingsOrInstaller(String pkg) {
        return pkg.equals("com.android.settings")
                || pkg.equals("com.google.android.packageinstaller")
                || pkg.equals("com.android.packageinstaller")
                || pkg.contains("packageinstaller");
    }

    private void checkSettingsTamperAndNetwork(String pkg) {
        long now = System.currentTimeMillis();
        if (now - lastTamperTriggerMs < 2500L) return;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        StringBuilder sb = new StringBuilder();
        collectText(root, sb, 0);
        String text = sb.toString().toLowerCase(Locale.ROOT);

        if (KidPrefs.isUninstallProtectionEnabled(this)) {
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
                launchPinLock("Enter the Parent PIN to modify KidShield protection settings.");
                return;
            }
        }

        if (KidPrefs.isNetworkLockEnabled(this) && "com.android.settings".equals(pkg)) {
            boolean networkSettings = text.contains("airplane mode")
                    || text.contains("aeroplane mode")
                    || text.contains("network & internet")
                    || text.contains("mobile network")
                    || text.contains("sim cards")
                    || text.contains("private dns")
                    || text.contains("wi-fi preferences");
            if (networkSettings) {
                lastTamperTriggerMs = now;
                performGlobalAction(GLOBAL_ACTION_HOME);
                AlertReporter.sendAlert(
                        "TAMPER",
                        "Network Settings Blocked",
                        "Child attempted to open Wi-Fi / Mobile Data / Airplane Mode settings.",
                        "HIGH"
                );
                launchPinLock("Network & Airplane Mode settings are locked by your parent.");
            }
        }
    }

    private void launchPinLock(String reason) {
        Intent pinIntent = new Intent(this, PinLockActivity.class);
        pinIntent.putExtra(PinLockActivity.EXTRA_LOCK_REASON, reason);
        pinIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(pinIntent);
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
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                | AccessibilityEvent.TYPE_VIEW_CLICKED;
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        info.flags = AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        info.notificationTimeout = 100;
        setServiceInfo(info);
        Log.d(TAG, "Accessibility Service Connected");
    }
}

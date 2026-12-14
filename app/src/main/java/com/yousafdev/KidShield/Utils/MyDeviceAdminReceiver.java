package com.yousafdev.KidShield.Utils;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.yousafdev.KidShield.Activities.PinLockActivity;

public class MyDeviceAdminReceiver extends DeviceAdminReceiver {

    @Override
    public void onEnabled(@NonNull Context context, @NonNull Intent intent) {
        super.onEnabled(context, intent);
        Toast.makeText(context, "Device Admin: Enabled", Toast.LENGTH_SHORT).show();
    }

    @Nullable
    @Override
    public CharSequence onDisableRequested(@NonNull Context context, @NonNull Intent intent) {
        AlertReporter.sendAlert(
                "TAMPER",
                "Uninstall / Deactivate Attempt",
                "Someone attempted to disable Device Admin on the child's phone.",
                "HIGH"
        );
        if (KidPrefs.isUninstallProtectionEnabled(context)) {
            Intent pinIntent = new Intent(context, PinLockActivity.class);
            pinIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(pinIntent);
        }
        return "KidShield protection is active. Parent PIN is required to disable Device Admin.";
    }

    @Override
    public void onDisabled(@NonNull Context context, @NonNull Intent intent) {
        super.onDisabled(context, intent);
        AlertReporter.sendAlert(
                "TAMPER",
                "Device Admin Disabled",
                "Device Admin was disabled on the child's device!",
                "HIGH"
        );
        Toast.makeText(context, "Device Admin: Disabled", Toast.LENGTH_SHORT).show();
    }
}

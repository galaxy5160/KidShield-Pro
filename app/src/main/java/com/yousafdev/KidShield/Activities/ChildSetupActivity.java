package com.yousafdev.KidShield.Activities;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.yousafdev.KidShield.R;
import com.yousafdev.KidShield.Services.DnsFilterVpnService;
import com.yousafdev.KidShield.Services.MonitoringService;
import com.yousafdev.KidShield.Utils.BootReceiver;
import com.yousafdev.KidShield.Utils.KidPrefs;
import com.yousafdev.KidShield.Utils.MyDeviceAdminReceiver;

import java.util.Map;

class PermissionViewHolder {
    View layout;
    ImageView statusIcon;
    TextView title;
    TextView subtitle;
    TextView state;
    Button enableButton;

    PermissionViewHolder(View layout) {
        this.layout = layout;
        statusIcon = layout.findViewById(R.id.imageView_status);
        title = layout.findViewById(R.id.textView_permission_title);
        subtitle = layout.findViewById(R.id.textView_permission_subtitle);
        state = layout.findViewById(R.id.textView_permission_state);
        enableButton = layout.findViewById(R.id.button_enable);
    }

    void setGranted() {
        statusIcon.setImageResource(R.drawable.ic_check);
        statusIcon.setColorFilter(ContextCompat.getColor(layout.getContext(), R.color.kidshield_success));
        state.setText("On — working");
        state.setTextColor(ContextCompat.getColor(layout.getContext(), R.color.kidshield_success));
        enableButton.setText("Enabled");
        enableButton.setEnabled(false);
    }

    void setPending(String hint) {
        statusIcon.setImageResource(R.drawable.ic_pending);
        statusIcon.setColorFilter(ContextCompat.getColor(layout.getContext(), R.color.kidshield_warning));
        state.setText(hint);
        state.setTextColor(ContextCompat.getColor(layout.getContext(), R.color.kidshield_warning));
        enableButton.setText("Enable");
        enableButton.setEnabled(true);
    }
}

public class ChildSetupActivity extends AppCompatActivity {

    private PermissionViewHolder admin, usage, overlay, location, call, sms, notifications, battery, accessibility;
    private PermissionViewHolder notifListener, cameraMic, vpnFilter;
    private Button finishButton;

    private DevicePolicyManager dpm;
    private ComponentName compName;

    private final ActivityResultLauncher<String[]> requestMultiplePermissionsLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), this::onPermissionsResult);

    private final ActivityResultLauncher<Intent> requestSettingLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> checkAllPermissions());

    private final ActivityResultLauncher<Intent> vpnConsentLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK) {
                    KidPrefs.setVpnEnabled(this, true);
                    Intent vpnIntent = new Intent(this, DnsFilterVpnService.class);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        startForegroundService(vpnIntent);
                    } else {
                        startService(vpnIntent);
                    }
                }
                checkAllPermissions();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_child_setup);

        dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        compName = new ComponentName(this, MyDeviceAdminReceiver.class);

        initializeViews();
        setupClickListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkAllPermissions();
    }

    private void initializeViews() {
        admin = new PermissionViewHolder(findViewById(R.id.permission_device_admin));
        usage = new PermissionViewHolder(findViewById(R.id.permission_usage_stats));
        overlay = new PermissionViewHolder(findViewById(R.id.permission_draw_overlay));
        location = new PermissionViewHolder(findViewById(R.id.permission_location));
        call = new PermissionViewHolder(findViewById(R.id.permission_call_logs));
        sms = new PermissionViewHolder(findViewById(R.id.permission_sms));
        notifications = new PermissionViewHolder(findViewById(R.id.permission_notifications));
        battery = new PermissionViewHolder(findViewById(R.id.permission_battery));
        accessibility = new PermissionViewHolder(findViewById(R.id.permission_accessibility));
        notifListener = new PermissionViewHolder(findViewById(R.id.permission_notification_listener));
        cameraMic = new PermissionViewHolder(findViewById(R.id.permission_camera_mic));
        vpnFilter = new PermissionViewHolder(findViewById(R.id.permission_vpn_filter));
        finishButton = findViewById(R.id.button_finish_setup);

        admin.title.setText("Device Administrator (Screen Lock & Uninstall Guard)");
        usage.title.setText("Usage Access (Screen Time & App Limits)");
        overlay.title.setText("Draw Over Apps (Lock Screen)");
        location.title.setText("Location Access (Tracking & Geofencing)");
        call.title.setText("Call Log Access (Monitoring)");
        sms.title.setText("SMS Access (Monitoring)");
        notifications.title.setText("Notifications (Service Stability)");
        battery.title.setText("Disable Battery Optimization");
        accessibility.title.setText("Accessibility Service (App Monitor & Tamper Guard)");
        notifListener.title.setText("Notification Access (Social & Content Alerts)");
        cameraMic.title.setText("Camera & Mic (Remote Safety Monitoring)");
        vpnFilter.title.setText("Safe Web Filter VPN (Website Filtering)");

        admin.subtitle.setText("Remote lock aur uninstall rokne ke liye");
        usage.subtitle.setText("Screen time aur app limits ke liye");
        overlay.subtitle.setText("Blocked app par lock screen dikhane ke liye");
        location.subtitle.setText("Live location aur safe zones ke liye");
        call.subtitle.setText("Call history parent ko dikhane ke liye");
        sms.subtitle.setText("SMS history parent ko dikhane ke liye");
        notifications.subtitle.setText("Service band na ho, iske liye");
        battery.subtitle.setText("Background me app chalta rahe");
        accessibility.subtitle.setText("Kaunsi app khuli hai + uninstall / Wi-Fi guard. Ye sabse zaroori hai.");
        notifListener.subtitle.setText("Notification alerts parent tak bhejne ke liye");
        cameraMic.subtitle.setText("Parent ke remote safety check ke liye");
        vpnFilter.subtitle.setText("Galat websites block karne ke liye");
    }

    private void setupClickListeners() {
        admin.enableButton.setOnClickListener(v -> requestDeviceAdmin());
        usage.enableButton.setOnClickListener(v -> requestUsageStats());
        overlay.enableButton.setOnClickListener(v -> requestOverlay());
        location.enableButton.setOnClickListener(v -> {
            if (!isPermissionGranted(Manifest.permission.ACCESS_FINE_LOCATION)) {
                requestStandardPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION});
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !isPermissionGranted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) {
                requestStandardPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION});
            }
        });
        call.enableButton.setOnClickListener(v -> requestStandardPermissions(new String[]{Manifest.permission.READ_CALL_LOG}));
        sms.enableButton.setOnClickListener(v -> requestStandardPermissions(new String[]{Manifest.permission.READ_SMS}));
        notifications.enableButton.setOnClickListener(v -> requestNotificationPermission());
        battery.enableButton.setOnClickListener(v -> requestIgnoreBatteryOptimizations());
        accessibility.enableButton.setOnClickListener(v -> requestAccessibilityService());
        notifListener.enableButton.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            requestSettingLauncher.launch(intent);
        });
        cameraMic.enableButton.setOnClickListener(v -> requestStandardPermissions(
                new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}
        ));
        vpnFilter.enableButton.setOnClickListener(v -> {
            Intent prepare = VpnService.prepare(this);
            if (prepare != null) {
                vpnConsentLauncher.launch(prepare);
            } else {
                KidPrefs.setVpnEnabled(this, true);
                checkAllPermissions();
            }
        });

        finishButton.setOnClickListener(v -> {
            if (!KidPrefs.isPinSet(this)) {
                promptCreateParentPin();
                return;
            }
            Intent serviceIntent = new Intent(this, MonitoringService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }

            BootReceiver.scheduleDataSync(this);

            startActivity(new Intent(this, ChildDashboardActivity.class));
            finish();
        });
    }

    private void promptCreateParentPin() {
        android.widget.EditText input = new android.widget.EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("4-6 ank ka Parent PIN");
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Parent PIN banao")
                .setMessage("Koi default PIN nahi hai. Ye PIN yaad rakho — settings, panel aur uninstall guard isi se khulega.")
                .setView(input)
                .setPositiveButton("PIN set karo", (d, w) -> {
                    String pin = input.getText().toString().trim();
                    if (pin.length() < 4 || pin.equals("1234") || pin.equals("0000")) {
                        android.widget.Toast.makeText(this,
                                "PIN kam se kam 4 ank ka rakho, 1234/0000 nahi chalega",
                                android.widget.Toast.LENGTH_LONG).show();
                        return;
                    }
                    KidPrefs.setParentPin(this, pin);
                    com.google.firebase.auth.FirebaseUser user =
                            com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser();
                    if (user != null) {
                        com.google.firebase.database.FirebaseDatabase.getInstance()
                                .getReference("users").child(user.getUid())
                                .child("parent_pin").setValue(pin);
                    }
                    android.widget.Toast.makeText(this, "PIN set ho gaya. Ab Finish dabao.",
                            android.widget.Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Baad me", null)
                .show();
    }

    private void checkAllPermissions() {
        // Reset first so a revoked permission never keeps showing "Enabled".
        String off = "Off — tap Enable";
        admin.setPending(off); usage.setPending(off); overlay.setPending(off);
        location.setPending(off); call.setPending(off); sms.setPending(off);
        notifications.setPending(off); battery.setPending(off);
        accessibility.setPending("Off — Enable dabao, phir KidShield on karo");
        notifListener.setPending(off); cameraMic.setPending(off); vpnFilter.setPending(off);

        if (dpm.isAdminActive(compName)) admin.setGranted();
        if (dpm.isDeviceOwnerApp(getPackageName())) {
            admin.setGranted();
            admin.state.setText("On — Device Owner pakka mode (delete/airplane/Wi-Fi Android se band)");
        }
        if (isUsageStatsAllowed()) usage.setGranted();
        if (Settings.canDrawOverlays(this)) overlay.setGranted();
        if (isPermissionGranted(Manifest.permission.ACCESS_FINE_LOCATION)
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || isPermissionGranted(Manifest.permission.ACCESS_BACKGROUND_LOCATION))) {
            location.setGranted();
        }
        if (isPermissionGranted(Manifest.permission.READ_CALL_LOG)) call.setGranted();
        if (isPermissionGranted(Manifest.permission.READ_SMS)) sms.setGranted();
        if (isNotificationPermissionGranted()) notifications.setGranted();
        if (isIgnoringBatteryOptimizations()) battery.setGranted();
        if (isAccessibilityServiceEnabled(this)) accessibility.setGranted();
        if (isNotificationListenerEnabled()) notifListener.setGranted();
        if (isPermissionGranted(Manifest.permission.CAMERA) && isPermissionGranted(Manifest.permission.RECORD_AUDIO)) {
            cameraMic.setGranted();
        }
        if (VpnService.prepare(this) == null) vpnFilter.setGranted();

        if (dpm.isAdminActive(compName) && isUsageStatsAllowed() && Settings.canDrawOverlays(this)
                && isPermissionGranted(Manifest.permission.ACCESS_FINE_LOCATION)
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || isPermissionGranted(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                && isPermissionGranted(Manifest.permission.READ_CALL_LOG)
                && isPermissionGranted(Manifest.permission.READ_SMS)
                && isNotificationPermissionGranted()
                && isIgnoringBatteryOptimizations()
                && isAccessibilityServiceEnabled(this)) {
            finishButton.setEnabled(true);
            finishButton.setText("Finish Setup");
        } else {
            finishButton.setEnabled(false);
            finishButton.setText("Pehle upar wale sab On karo");
        }
    }

    private boolean isNotificationListenerEnabled() {
        return NotificationManagerCompat.getEnabledListenerPackages(this).contains(getPackageName());
    }

    private void requestDeviceAdmin() {
        Intent intent = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
        intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, compName);
        intent.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "This permission is required to remotely lock the device and prevent unauthorized uninstallation.");
        requestSettingLauncher.launch(intent);
    }

    private void requestUsageStats() {
        requestSettingLauncher.launch(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
    }

    private void requestOverlay() {
        requestSettingLauncher.launch(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
    }

    private void requestStandardPermissions(String[] permissions) {
        requestMultiplePermissionsLauncher.launch(permissions);
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestStandardPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS});
        }
    }

    private void requestIgnoreBatteryOptimizations() {
        Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
        intent.setData(Uri.parse("package:" + getPackageName()));
        requestSettingLauncher.launch(intent);
    }

    private void requestAccessibilityService() {
        // Step-by-step help first: on Android 13+ a sideloaded APK shows
        // "Restricted setting" / "Not working" until restricted settings are
        // allowed from App info, which the plain Settings list never explains.
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Accessibility On karo — 3 step")
                .setMessage("1. Neeche \"Settings kholo\" dabao.\n"
                        + "2. Downloaded services me KidShield kholo, switch On karo, Allow dabao.\n"
                        + "3. Agar \"Restricted setting\" ya \"Not working\" aaye: Settings > Apps > KidShield > upar right 3-dot menu > \"Allow restricted settings\" dabao, phir step 2 dobara karo.\n\n"
                        + "On hote hi yahan wapas aao — card par \"On — working\" dikhna chahiye.")
                .setPositiveButton("Settings kholo", (d, w) ->
                        requestSettingLauncher.launch(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                .setNeutralButton("App info kholo", (d, w) -> {
                    Intent info = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + getPackageName()));
                    requestSettingLauncher.launch(info);
                })
                .setNegativeButton("Band karo", null)
                .show();
    }

    private void onPermissionsResult(Map<String, Boolean> grants) {
        checkAllPermissions();
    }

    private boolean isPermissionGranted(String permission) {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isUsageStatsAllowed() {
        try {
            android.app.AppOpsManager appOps = (android.app.AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            int mode = appOps.checkOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), getPackageName());
            return mode == android.app.AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isNotificationPermissionGranted() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return isPermissionGranted(Manifest.permission.POST_NOTIFICATIONS);
        }
        return true;
    }

    private boolean isIgnoringBatteryOptimizations() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    public static boolean isAccessibilityServiceEnabled(Context context) {
        AccessibilityManager am = (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (am == null) return false;
        // Match on package + class from ResolveInfo: getId() string format
        // varies (short vs fully-qualified class name) across Android versions.
        return am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .stream()
                .anyMatch(service -> service.getResolveInfo() != null
                        && service.getResolveInfo().serviceInfo != null
                        && context.getPackageName().equals(service.getResolveInfo().serviceInfo.packageName)
                        && service.getResolveInfo().serviceInfo.name.endsWith("AppAccessibilityService"));
    }
}

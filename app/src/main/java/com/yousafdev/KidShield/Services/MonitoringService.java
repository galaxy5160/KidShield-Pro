package com.yousafdev.KidShield.Services;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.location.Location;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.VpnService;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.UserManager;
import android.provider.CallLog;
import android.provider.Settings;
import android.provider.Telephony;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.Geofence;
import com.google.android.gms.location.GeofencingClient;
import com.google.android.gms.location.GeofencingRequest;
import com.google.android.gms.location.LocationServices;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.yousafdev.KidShield.Activities.BlockedScreenActivity;
import com.yousafdev.KidShield.Activities.PinLockActivity;
import com.yousafdev.KidShield.Models.AppUsageEntry;
import com.yousafdev.KidShield.Models.GeofenceZone;
import com.yousafdev.KidShield.Models.ScreenTimeRule;
import com.yousafdev.KidShield.R;
import com.yousafdev.KidShield.Utils.AlertReporter;
import com.yousafdev.KidShield.Utils.GeofenceBroadcastReceiver;
import com.yousafdev.KidShield.Utils.KidPrefs;
import com.yousafdev.KidShield.Utils.MyDeviceAdminReceiver;
import com.yousafdev.KidShield.Utils.UsageStatsHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MonitoringService extends Service {

    private static final String TAG = "MonitoringService";
    public static final String CHANNEL_ID = "KidShieldServiceChannel";
    public static final int NOTIFICATION_ID = 1;
    private static final String ALERT_CHANNEL_ID = "KidShieldAlertChannel";
    private static final int ACCESSIBILITY_NOTIFICATION_ID = 2;

    public static final String ACTION_SYNC_DATA = "com.yousafdev.KidShield.ACTION_SYNC_DATA";

    private FusedLocationProviderClient fusedLocationClient;
    private GeofencingClient geofencingClient;
    private DatabaseReference databaseReference;
    private FirebaseUser currentUser;

    private final HashSet<String> blockedApps = new HashSet<>();
    private final HashSet<String> alwaysAllowedApps = new HashSet<>();
    private boolean instantBlock = false;
    private long lastInstantBlockMs = 0L;
    private String lastRemoteCommandKey = null;
    private BroadcastReceiver batteryReceiver;
    private final Map<String, Long> appLimitsMinutes = new HashMap<>();
    private final List<GeofenceZone> geofenceZones = new ArrayList<>();
    private ScreenTimeRule screenTimeRule = new ScreenTimeRule(0, false, "22:00", "06:30", false, true, true);

    private String lastForegroundApp = "";
    private AppEventReceiver appEventReceiver;
    private AirplaneReceiver airplaneReceiver;
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable offlineCheckRunnable = this::enforceNetworkAndAirplaneGuard;

    private double lastSavedLat = Double.NaN;
    private double lastSavedLon = Double.NaN;
    private long lastHistorySaveMs = 0L;

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "Service Created");

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        geofencingClient = LocationServices.getGeofencingClient(this);
        currentUser = FirebaseAuth.getInstance().getCurrentUser();

        if (currentUser == null) {
            Log.e(TAG, "No user logged in, stopping service.");
            stopSelf();
            return;
        }

        databaseReference = FirebaseDatabase.getInstance().getReference("users")
                .child(currentUser.getUid());

        listenForBlockedApps();
        listenForScreenTimeRules();
        listenForGeofences();
        listenForRemoteCommands();
        listenForWebFilterToggle();
        listenForParentPin();
        listenForPanelLock();
        listenForInstantBlock();
        listenForBlockNewApps();
        // Baseline pehli baar yahin banta hai, taaki purane app naye na lagein.
        checkForNewApps();
        registerBatteryWatcher();

        appEventReceiver = new AppEventReceiver();
        IntentFilter filter = new IntentFilter(AppAccessibilityService.ACTION_FOREGROUND_APP);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(appEventReceiver, filter, RECEIVER_EXPORTED);
        } else {
            registerReceiver(appEventReceiver, filter);
        }

        registerNetworkAndAirplaneWatchers();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createNotificationChannel();

        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("KidShield Protection is Active")
                .setContentText("Monitoring for your safety.")
                .setSmallIcon(R.drawable.ic_check)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setOngoing(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .build();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION | ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }

        // Boot/service-start par bhi watchdog: band ho to turant pata chale,
        // agle 15-minute sync ka intezaar na ho.
        checkAccessibilityWatchdog();

        if (intent != null && ACTION_SYNC_DATA.equals(intent.getAction())) {
            performDataSync();
        }

        return START_STICKY;
    }

    private void registerNetworkAndAirplaneWatchers() {
        airplaneReceiver = new AirplaneReceiver();
        IntentFilter airFilter = new IntentFilter(Intent.ACTION_AIRPLANE_MODE_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(airplaneReceiver, airFilter, RECEIVER_EXPORTED);
        } else {
            registerReceiver(airplaneReceiver, airFilter);
        }

        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connectivityManager != null) {
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    mainHandler.removeCallbacks(offlineCheckRunnable);
                }

                @Override
                public void onLost(@NonNull Network network) {
                    scheduleOfflineCheck();
                }
            };
            try {
                NetworkRequest req = new NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build();
                connectivityManager.registerNetworkCallback(req, networkCallback);
            } catch (Exception e) {
                Log.w(TAG, "NetworkCallback registration failed", e);
            }
        }
    }

    private void scheduleOfflineCheck() {
        mainHandler.removeCallbacks(offlineCheckRunnable);
        mainHandler.postDelayed(offlineCheckRunnable, 3500L);
    }

    private void enforceNetworkAndAirplaneGuard() {
        if (!KidPrefs.isNetworkLockEnabled(this)) return;
        forceWifiOnIfDeviceOwner();

        boolean airplaneOn = Settings.Global.getInt(getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
        boolean hasInternet = !"Offline".equals(getNetworkType());

        if (airplaneOn) {
            AlertReporter.sendAlert("TAMPER", "Airplane Mode Enabled", "Child device was switched to Airplane Mode.", "HIGH");
            launchNetworkPinLock("Airplane Mode is ON. Turn Airplane Mode OFF or enter Parent PIN to use this phone.");
        } else if (!hasInternet) {
            launchNetworkPinLock("Wi-Fi & Mobile Data are OFF. Reconnect to the internet or enter Parent PIN.");
        }
    }

    private void launchNetworkPinLock(String reason) {
        Intent intent = new Intent(getApplicationContext(), PinLockActivity.class);
        intent.putExtra(PinLockActivity.EXTRA_LOCK_REASON, reason);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
    }

    private void applyDeviceOwnerRestrictionsIfAvailable(boolean enableLock) {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            ComponentName admin = new ComponentName(this, MyDeviceAdminReceiver.class);
            if (dpm != null && dpm.isDeviceOwnerApp(getPackageName())) {
                // Hard mode (Device Owner only): Android itself blocks these,
                // no Accessibility guard needed and no PIN screen race.
                boolean uninstallProtect = KidPrefs.isUninstallProtectionEnabled(this)
                        || screenTimeRule.uninstallProtection;
                dpm.setUninstallBlocked(admin, getPackageName(), uninstallProtect);
                if (uninstallProtect) {
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_FACTORY_RESET);
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT);
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES);
                    // Bypass routes child commonly tries:
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_APPS_CONTROL);
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_ADD_USER);
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_USER_SWITCH);
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_DATE_TIME);
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY);
                } else {
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_FACTORY_RESET);
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT);
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES);
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_APPS_CONTROL);
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_ADD_USER);
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_USER_SWITCH);
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_DATE_TIME);
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY);
                }
                if (enableLock) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        dpm.addUserRestriction(admin, UserManager.DISALLOW_AIRPLANE_MODE);
                    }
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_WIFI);
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS);
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_TETHERING);
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_NETWORK_RESET);
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_LOCATION);
                    forceWifiOnIfDeviceOwner();
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        dpm.clearUserRestriction(admin, UserManager.DISALLOW_AIRPLANE_MODE);
                    }
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_WIFI);
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS);
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_TETHERING);
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_NETWORK_RESET);
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_LOCATION);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "DeviceOwner restriction check skipped", e);
        }
    }

    /**
     * Wi-Fi hamesha ON: only a Device Owner (or system) app may switch Wi-Fi
     * back on since Android 10. Normal mode can only detect + PIN-lock.
     * Mobile data has no public API even for Device Owner; there the
     * DISALLOW_CONFIG_MOBILE_NETWORKS restriction + offline PIN lock apply.
     */
    private void forceWifiOnIfDeviceOwner() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm == null || !dpm.isDeviceOwnerApp(getPackageName())) return;
            android.net.wifi.WifiManager wm =
                    (android.net.wifi.WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null && !wm.isWifiEnabled()) {
                boolean ok = wm.setWifiEnabled(true);
                Log.d(TAG, "Device Owner Wi-Fi force-on result: " + ok);
            }
        } catch (Exception e) {
            Log.w(TAG, "Wi-Fi force-on skipped", e);
        }
    }

    private static long lastHeavySyncMs = 0L;
    private static final long HEAVY_SYNC_INTERVAL_MS = 6L * 60L * 60L * 1000L;

    private void performDataSync() {
        // Accessibility watchdog har sync (15 min) par: OEM battery-kill ya
        // crash ke baad service band pada na rahe.
        checkAccessibilityWatchdog();
        // Light sync every 15 min: location, status, screen time.
        fetchAndUploadLocation();
        fetchAndUploadDeviceStatus();
        fetchAndUploadAppUsage();
        checkForNewApps();
        // Heavy sync every 6 hours: full call/SMS/installed-app rewrites and
        // 30-day data cleanup. Doing these every minute was the battery hog.
        long now = System.currentTimeMillis();
        if (now - lastHeavySyncMs >= HEAVY_SYNC_INTERVAL_MS) {
            lastHeavySyncMs = now;
            fetchAndUploadCallLogs();
            fetchAndUploadSmsLogs();
            fetchAndUploadInstalledApps();
            cleanupOldData(now);
        }
    }

    private void cleanupOldData(long now) {
        long cutoff = now - 30L * 24L * 60L * 60L * 1000L;
        deleteOlderThan(databaseReference.child("alerts"), cutoff);
        deleteOlderThan(databaseReference.child("data/notifications"), cutoff);
        deleteOlderThan(databaseReference.child("data/browsing_history"), cutoff);
        deleteOlderThan(databaseReference.child("data/location_history"), cutoff);
    }

    private void deleteOlderThan(DatabaseReference ref, long cutoffMs) {
        ref.orderByChild("timestamp").endAt(cutoffMs)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        for (DataSnapshot child : snapshot.getChildren()) {
                            child.getRef().removeValue();
                        }
                    }
                    @Override public void onCancelled(@NonNull DatabaseError error) {}
                });
    }

    private void listenForBlockedApps() {
        databaseReference.child("blocked_apps").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot dataSnapshot) {
                blockedApps.clear();
                for (DataSnapshot snapshot : dataSnapshot.getChildren()) {
                    if (Boolean.TRUE.equals(snapshot.getValue(Boolean.class)) && snapshot.getKey() != null) {
                        blockedApps.add(snapshot.getKey().replace("_", "."));
                    }
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError databaseError) {}
        });
    }

    private void listenForScreenTimeRules() {
        databaseReference.child("screen_time_rules").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                ScreenTimeRule rule = snapshot.getValue(ScreenTimeRule.class);
                if (rule != null) {
                    screenTimeRule = rule;
                    KidPrefs.setUninstallProtectionEnabled(MonitoringService.this, rule.uninstallProtection);
                    KidPrefs.setNetworkLockEnabled(MonitoringService.this, rule.networkLockEnabled);
                    applyDeviceOwnerRestrictionsIfAvailable(rule.networkLockEnabled);
                    if (rule.remoteLockNow) {
                        lockDeviceNow();
                    }
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });

        databaseReference.child("app_limits").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                appLimitsMinutes.clear();
                for (DataSnapshot child : snapshot.getChildren()) {
                    Long limit = child.getValue(Long.class);
                    if (child.getKey() != null && limit != null && limit > 0) {
                        appLimitsMinutes.put(child.getKey().replace("_", "."), limit);
                    }
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void listenForParentPin() {
        databaseReference.child("parent_pin").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                String pin = snapshot.getValue(String.class);
                if (pin != null && !pin.trim().isEmpty()) {
                    KidPrefs.setParentPin(MonitoringService.this, pin);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void listenForPanelLock() {
        databaseReference.child("panel_lock").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                boolean locked = Boolean.TRUE.equals(snapshot.getValue(Boolean.class));
                KidPrefs.setPanelLockEnabled(MonitoringService.this, locked);
                applyPanelLock(locked);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    /**
     * Parent-controlled Quick Settings panel lock.
     * Device Owner: status bar itself is disabled by Android (panel cannot
     * open at all). Normal mode: Accessibility guard dismisses the panel
     * and asks for the Parent PIN. Brightness/torch stay available inside
     * the child dashboard either way.
     */
    private void applyPanelLock(boolean locked) {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            ComponentName admin = new ComponentName(this, MyDeviceAdminReceiver.class);
            if (dpm != null && dpm.isDeviceOwnerApp(getPackageName())) {
                dpm.setStatusBarDisabled(admin, locked);
                Log.d(TAG, "Panel lock (Device Owner status bar): " + locked);
            }
        } catch (Exception e) {
            Log.w(TAG, "Panel lock apply skipped", e);
        }
    }

    /**
     * Instant Block + Always Allowed (AirDroid-style): parent ek switch se
     * sab app band kar deta hai, sirf Always Allowed list, launcher,
     * KidShield aur dialer/emergency chalte rehte hain.
     */
    private void listenForInstantBlock() {
        databaseReference.child("instant_block").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                instantBlock = Boolean.TRUE.equals(snapshot.getValue(Boolean.class));
                if (instantBlock && lastForegroundApp != null && !lastForegroundApp.isEmpty()) {
                    checkForegroundApp(lastForegroundApp);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });

        databaseReference.child("always_allowed").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                alwaysAllowedApps.clear();
                for (DataSnapshot child : snapshot.getChildren()) {
                    if (Boolean.TRUE.equals(child.getValue(Boolean.class)) && child.getKey() != null) {
                        alwaysAllowedApps.add(child.getKey().replace("_", "."));
                    }
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private boolean isInstantBlockExempt(String pkg) {
        if (pkg.equals(getPackageName())) return true;
        if (alwaysAllowedApps.contains(pkg)) return true;
        if (isLauncherPackage(pkg)) return true;
        // System UI / keyboard band karne se phone istemal hi nahi hoga.
        if ("com.android.systemui".equals(pkg)) return true;
        String ime = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        if (ime != null && ime.startsWith(pkg + "/")) return true;
        // Dialer + emergency hamesha khule rehne chahiye.
        if ("com.android.dialer".equals(pkg) || "com.google.android.dialer".equals(pkg)
                || "com.android.emergency".equals(pkg) || "com.android.phone".equals(pkg)
                || "com.samsung.android.dialer".equals(pkg)) return true;
        try {
            Intent dial = new Intent(Intent.ACTION_DIAL);
            if (getPackageManager().resolveActivity(dial, PackageManager.MATCH_DEFAULT_ONLY) != null) {
                String dialer = getPackageManager()
                        .resolveActivity(dial, PackageManager.MATCH_DEFAULT_ONLY).activityInfo.packageName;
                if (pkg.equals(dialer)) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    /**
     * Naye app auto-block: parent switch on kare to uske baad install hua
     * har naya launchable app blocked_apps me chala jata hai + alert.
     * Baseline (KidPrefs known_packages) me pehle se maujood app kabhi
     * block nahi hote — switch on hote hi baseline refresh bhi hota hai.
     */
    private void listenForBlockNewApps() {
        databaseReference.child("block_new_apps").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                boolean enabled = Boolean.TRUE.equals(snapshot.getValue(Boolean.class));
                KidPrefs.setBlockNewAppsEnabled(MonitoringService.this, enabled);
                if (enabled) {
                    // Switch on hone tak ke saare app "purane" maan lo.
                    HashSet<String> known = KidPrefs.getKnownPackages(MonitoringService.this);
                    if (known == null) known = new HashSet<>();
                    known.addAll(currentInstalledPackages());
                    KidPrefs.setKnownPackages(MonitoringService.this, known);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private HashSet<String> currentInstalledPackages() {
        HashSet<String> pkgs = new HashSet<>();
        try {
            for (ApplicationInfo app : getPackageManager()
                    .getInstalledApplications(PackageManager.GET_META_DATA)) {
                pkgs.add(app.packageName);
            }
        } catch (Exception e) {
            Log.w(TAG, "Installed packages list failed", e);
        }
        return pkgs;
    }

    /**
     * Service band rehne ke dauraan install hue app yahan pakde jate hain
     * (PackageChangeReceiver turant wala rasta hai). Baseline na ho to
     * abhi ke saare app baseline ban jate hain, koi block nahi hota.
     */
    private void checkForNewApps() {
        HashSet<String> current = currentInstalledPackages();
        HashSet<String> known = KidPrefs.getKnownPackages(this);
        if (known == null) {
            KidPrefs.setKnownPackages(this, current);
            return;
        }
        boolean changed = false;
        for (String pkg : current) {
            if (!known.contains(pkg)) {
                known.add(pkg);
                changed = true;
                if (!pkg.equals(getPackageName())) {
                    handleNewAppInstalled(pkg);
                }
            }
        }
        // Uninstall hue app baseline se hatao, taaki dobara install naya lage.
        if (known.retainAll(current)) changed = true;
        if (changed) KidPrefs.setKnownPackages(this, known);
    }

    private void handleNewAppInstalled(String pkg) {
        if (!KidPrefs.isBlockNewAppsEnabled(this)) return;
        PackageManager pm = getPackageManager();
        if (pm.getLaunchIntentForPackage(pkg) == null) return; // system hisse nahi
        String label = pkg;
        try {
            label = pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString();
        } catch (Exception ignored) {}
        databaseReference.child("blocked_apps").child(pkg.replace(".", "_")).setValue(true);
        AlertReporter.sendAlert("APP_INSTALL", "New App Blocked",
                label + " (" + pkg + ") was installed and auto-blocked. "
                        + "Parent can unblock it from App Blocker.", "MEDIUM");
        Log.d(TAG, "New app auto-blocked: " + pkg);
    }

    /**
     * Low battery alert: 15% ya neeche ek alert, phir tabhi dobara jab
     * battery 25% se upar jaakar phir neeche aaye (spam nahi).
     */
    private void registerBatteryWatcher() {
        batteryReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL;
                if (level >= 0 && scale > 0) {
                    checkLowBattery(level * 100 / scale, charging);
                }
            }
        };
        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }

    private void checkLowBattery(int batteryPct, boolean charging) {
        if (batteryPct < 0) return;
        if (batteryPct > 25) {
            if (KidPrefs.isLowBatteryAlerted(this)) {
                KidPrefs.setLowBatteryAlerted(this, false);
            }
            return;
        }
        if (batteryPct <= 15 && !KidPrefs.isLowBatteryAlerted(this)) {
            KidPrefs.setLowBatteryAlerted(this, true);
            AlertReporter.sendAlert("LOW_BATTERY", "Low Battery",
                    "Child device battery is " + batteryPct + "%"
                            + (charging ? " (charging)." : ". Please charge the phone."),
                    "MEDIUM");
        }
    }

    /**
     * Accessibility watchdog + self-heal.
     * Band mile aur pehle kabhi on raha ho to: pehle WRITE_SECURE_SETTINGS
     * (ADB se di gayi ho) se khud on karne ki koshish; na ho sake to parent
     * ko ek HIGH alert (spam nahi — on hokar phir band hone par hi dobara)
     * aur child phone par tap-karke-settings-kholo notification.
     */
    private void checkAccessibilityWatchdog() {
        try {
            if (isAccessibilityOn()) {
                KidPrefs.setAccessibilityWasEnabled(this, true);
                KidPrefs.setAccessibilityAlerted(this, false);
                cancelAccessibilityNotification();
                return;
            }
            if (!KidPrefs.wasAccessibilityEnabled(this)) {
                // Setup abhi pura nahi hua, kabhi on hi nahi tha — shor mat karo.
                return;
            }
            if (trySelfHealAccessibility()) {
                Log.d(TAG, "Accessibility self-heal: khud on kar diya");
                if (!KidPrefs.isAccessibilityAlerted(this)) {
                    KidPrefs.setAccessibilityAlerted(this, true);
                    AlertReporter.sendAlert("TAMPER", "Accessibility Khud On Kar Diya",
                            "Accessibility band ho gaya tha, KidShield ne khud dobara on kar diya.",
                            "INFO");
                }
                cancelAccessibilityNotification();
                return;
            }
            if (!KidPrefs.isAccessibilityAlerted(this)) {
                KidPrefs.setAccessibilityAlerted(this, true);
                AlertReporter.sendAlert("TAMPER", "Accessibility Band Ho Gaya",
                        "Child phone par KidShield Accessibility band hai. App blocker aur "
                                + "uninstall/network guard kaam nahi kar rahe. Child phone par "
                                + "notification tap karke dobara on karwayein.",
                        "HIGH");
            }
            showAccessibilityNotification();
        } catch (Exception e) {
            Log.w(TAG, "Accessibility watchdog failed", e);
        }
    }

    /** Apni service ENABLED_ACCESSIBILITY_SERVICES me hai ya nahi (exact match). */
    private boolean isAccessibilityOn() {
        try {
            String enabled = Settings.Secure.getString(
                    getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null || enabled.isEmpty()) return false;
            ComponentName mine = new ComponentName(this, AppAccessibilityService.class);
            for (String part : enabled.split(":")) {
                ComponentName cn = ComponentName.unflattenFromString(part.trim());
                if (mine.equals(cn)) return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * WRITE_SECURE_SETTINGS mili ho (adb shell pm grant ... ) to apni
     * service list me jodkar khud on karo. Permission na ho to chup-chaap
     * false — crash bilkul nahi.
     */
    private boolean trySelfHealAccessibility() {
        try {
            if (checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
                    != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            ComponentName mine = new ComponentName(this, AppAccessibilityService.class);
            String flat = mine.flattenToString();
            String enabled = Settings.Secure.getString(
                    getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            StringBuilder sb = new StringBuilder();
            if (enabled != null && !enabled.isEmpty()) {
                for (String part : enabled.split(":")) {
                    String p = part.trim();
                    if (p.isEmpty() || p.equals(flat)) continue;
                    if (sb.length() > 0) sb.append(':');
                    sb.append(p);
                }
            }
            if (sb.length() > 0) sb.append(':');
            sb.append(flat);
            boolean okList = Settings.Secure.putString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, sb.toString());
            boolean okFlag = Settings.Secure.putInt(getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            return okList && okFlag && isAccessibilityOn();
        } catch (Exception e) {
            Log.w(TAG, "Accessibility self-heal skipped", e);
            return false;
        }
    }

    private void showAccessibilityNotification() {
        try {
            NotificationManager manager =
                    (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(
                        ALERT_CHANNEL_ID, "KidShield Alerts", NotificationManager.IMPORTANCE_HIGH);
                manager.createNotificationChannel(channel);
            }
            Intent settingsIntent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            settingsIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                            ? PendingIntent.FLAG_IMMUTABLE : 0);
            PendingIntent pendingIntent = PendingIntent.getActivity(
                    this, ACCESSIBILITY_NOTIFICATION_ID, settingsIntent, flags);
            Notification notification = new NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
                    .setContentTitle("KidShield suraksha band hai")
                    .setContentText("On karne ke liye tap karo, phir KidShield chuno aur on karo.")
                    .setSmallIcon(R.drawable.ic_check)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setOngoing(true)
                    .setContentIntent(pendingIntent)
                    .build();
            manager.notify(ACCESSIBILITY_NOTIFICATION_ID, notification);
        } catch (Exception e) {
            Log.w(TAG, "Accessibility notification failed", e);
        }
    }

    private void cancelAccessibilityNotification() {
        try {
            NotificationManager manager =
                    (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.cancel(ACCESSIBILITY_NOTIFICATION_ID);
        } catch (Exception ignored) {}
    }

    private void listenForGeofences() {
        databaseReference.child("geofences").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                geofenceZones.clear();
                for (DataSnapshot child : snapshot.getChildren()) {
                    GeofenceZone zone = child.getValue(GeofenceZone.class);
                    if (zone != null && zone.enabled) {
                        if (zone.id == null) zone.id = child.getKey();
                        geofenceZones.add(zone);
                    }
                }
                registerAndroidGeofences();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    @SuppressLint("MissingPermission")
    private void registerAndroidGeofences() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        Intent intent = new Intent(this, GeofenceBroadcastReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_MUTABLE : 0);
        PendingIntent pi = PendingIntent.getBroadcast(this, 101, intent, flags);

        geofencingClient.removeGeofences(pi);
        if (geofenceZones.isEmpty()) return;

        List<Geofence> list = new ArrayList<>();
        for (GeofenceZone zone : geofenceZones) {
            String reqId = zone.name != null ? zone.name : zone.id;
            list.add(new Geofence.Builder()
                    .setRequestId(reqId)
                    .setCircularRegion(zone.latitude, zone.longitude, Math.max(50f, zone.radiusMeters))
                    .setExpirationDuration(Geofence.NEVER_EXPIRE)
                    .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER | Geofence.GEOFENCE_TRANSITION_EXIT)
                    .build());
        }
        GeofencingRequest request = new GeofencingRequest.Builder()
                .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
                .addGeofences(list)
                .build();
        geofencingClient.addGeofences(request, pi);
    }

    private void listenForWebFilterToggle() {
        databaseReference.child("web_filter").child("enabled").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                boolean enabled = Boolean.TRUE.equals(snapshot.getValue(Boolean.class));
                KidPrefs.setVpnEnabled(MonitoringService.this, enabled);
                if (enabled) {
                    if (VpnService.prepare(MonitoringService.this) == null) {
                        Intent vpnIntent = new Intent(MonitoringService.this, DnsFilterVpnService.class);
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            startForegroundService(vpnIntent);
                        } else {
                            startService(vpnIntent);
                        }
                    }
                } else {
                    Intent stopIntent = new Intent(MonitoringService.this, DnsFilterVpnService.class);
                    stopIntent.setAction(DnsFilterVpnService.ACTION_STOP);
                    startService(stopIntent);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void listenForRemoteCommands() {
        databaseReference.child("remote_command").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                String cmd = snapshot.child("action").getValue(String.class);
                if (cmd == null) return;
                // Torch toggle bhi isi node me aata hai. Sirf torch badla ho
                // (action/quality/timestamp wahi) to stream restart mat karo,
                // bas torch wala intent bhej do.
                String quality0 = snapshot.child("quality").getValue(String.class);
                Long ts = snapshot.child("timestamp").getValue(Long.class);
                String commandKey = cmd + "|" + quality0 + "|" + ts;
                if (commandKey.equals(lastRemoteCommandKey)) {
                    boolean torch = Boolean.TRUE.equals(snapshot.child("torch").getValue(Boolean.class));
                    Intent torchSvc = new Intent(MonitoringService.this, RemoteStreamService.class);
                    torchSvc.putExtra(RemoteStreamService.EXTRA_MODE, RemoteStreamService.MODE_TORCH);
                    torchSvc.putExtra(RemoteStreamService.EXTRA_TORCH, torch);
                    startService(torchSvc);
                    return;
                }
                lastRemoteCommandKey = commandKey;
                Intent svc = new Intent(MonitoringService.this, RemoteStreamService.class);
                svc.putExtra(RemoteStreamService.EXTRA_MODE, cmd);
                String quality = snapshot.child("quality").getValue(String.class);
                if (quality != null) svc.putExtra(RemoteStreamService.EXTRA_QUALITY, quality);
                if (RemoteStreamService.MODE_STOP.equals(cmd)) {
                    startService(svc);
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svc);
                } else {
                    startService(svc);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void lockDeviceNow() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            ComponentName admin = new ComponentName(this, MyDeviceAdminReceiver.class);
            if (dpm != null && dpm.isAdminActive(admin)) {
                dpm.lockNow();
            }
            launchBlockedScreen("Device Locked", "This device has been locked by your parent.");
        } catch (Exception e) {
            Log.w(TAG, "Unable to lock screen", e);
        }
    }

    private void checkForegroundApp(String currentApp) {
        if (currentApp.equals(getPackageName())) {
            lastForegroundApp = currentApp;
            return;
        }
        if (isLauncherPackage(currentApp)) {
            lastForegroundApp = currentApp;
            return;
        }

        if (instantBlock && !isInstantBlockExempt(currentApp)) {
            long now = System.currentTimeMillis();
            if (now - lastInstantBlockMs > 1500L) {
                lastInstantBlockMs = now;
                launchBlockedScreen("Instant Block",
                        "All apps are paused by your parent right now. "
                                + "Only allowed apps can be opened.");
            }
            lastForegroundApp = currentApp;
            return;
        }

        // Also enforce offline/airplane lock whenever child opens any app
        if (KidPrefs.isNetworkLockEnabled(this)) {
            boolean airplaneOn = Settings.Global.getInt(getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
            if (airplaneOn || "Offline".equals(getNetworkType())) {
                enforceNetworkAndAirplaneGuard();
                lastForegroundApp = currentApp;
                return;
            }
        }

        if (screenTimeRule.remoteLockNow) {
            launchBlockedScreen("Device Locked", "Your parent has locked this device.");
            lastForegroundApp = currentApp;
            return;
        }

        if (screenTimeRule.downtimeEnabled
                && UsageStatsHelper.isWithinDowntime(screenTimeRule.downtimeStart, screenTimeRule.downtimeEnd)) {
            launchBlockedScreen("Downtime Active", "Screen time is paused during scheduled downtime ("
                    + screenTimeRule.downtimeStart + " - " + screenTimeRule.downtimeEnd + ").");
            lastForegroundApp = currentApp;
            return;
        }

        if (!currentApp.equals(lastForegroundApp) && blockedApps.contains(currentApp)) {
            launchBlockedScreen("App Blocked", "This app has been blocked by your parent.");
            lastForegroundApp = currentApp;
            return;
        }

        Map<String, Long> usageMap = UsageStatsHelper.getTodayUsageMinutes(this);
        if (screenTimeRule.dailyLimitMinutes > 0) {
            long totalUsed = UsageStatsHelper.getTotalMinutes(usageMap);
            if (totalUsed >= screenTimeRule.dailyLimitMinutes) {
                launchBlockedScreen("Daily Limit Reached", "You have reached your daily limit of "
                        + screenTimeRule.dailyLimitMinutes + " minutes.");
                lastForegroundApp = currentApp;
                return;
            }
        }

        Long appLimit = appLimitsMinutes.get(currentApp);
        if (appLimit != null && appLimit > 0) {
            long appUsed = usageMap.containsKey(currentApp) ? usageMap.get(currentApp) : 0L;
            if (appUsed >= appLimit) {
                launchBlockedScreen("App Time Limit", "Daily limit of " + appLimit + " min reached for this app.");
                lastForegroundApp = currentApp;
                return;
            }
        }

        lastForegroundApp = currentApp;
    }

    private boolean isLauncherPackage(String pkg) {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_HOME);
        PackageManager pm = getPackageManager();
        if (pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null) {
            String launcher = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY).activityInfo.packageName;
            return pkg.equals(launcher);
        }
        return false;
    }

    private void launchBlockedScreen(String title, String message) {
        Intent intent = new Intent(getApplicationContext(), BlockedScreenActivity.class);
        intent.putExtra(BlockedScreenActivity.EXTRA_BLOCK_TITLE, title);
        intent.putExtra(BlockedScreenActivity.EXTRA_BLOCK_REASON, message);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
    }

    private void fetchAndUploadAppUsage() {
        Map<String, Long> usageMap = UsageStatsHelper.getTodayUsageMinutes(this);
        long total = UsageStatsHelper.getTotalMinutes(usageMap);
        databaseReference.child("data/daily_screen_time").setValue(total);

        PackageManager pm = getPackageManager();
        DatabaseReference usageRef = databaseReference.child("data/app_usage");
        usageRef.removeValue();
        for (Map.Entry<String, Long> e : usageMap.entrySet()) {
            String pkg = e.getKey();
            String label = pkg;
            try {
                label = pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString();
            } catch (Exception ignored) {}
            long limit = appLimitsMinutes.containsKey(pkg) ? appLimitsMinutes.get(pkg) : 0L;
            usageRef.child(pkg.replace(".", "_")).setValue(new AppUsageEntry(pkg, label, e.getValue(), limit));
        }
    }

    private void fetchAndUploadDeviceStatus() {
        BatteryManager bm = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);
        int batteryPct = bm != null ? bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) : -1;
        boolean charging = bm != null && bm.isCharging();
        checkLowBattery(batteryPct, charging);
        String network = getNetworkType();

        HashMap<String, Object> status = new HashMap<>();
        status.put("batteryLevel", batteryPct);
        status.put("isCharging", charging);
        status.put("networkType", network);
        status.put("timestamp", System.currentTimeMillis());
        // Guard health heartbeat: parent can see which protection is off.
        status.put("accessibilityOn", isAccessibilityOn());
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        ComponentName admin = new ComponentName(this, MyDeviceAdminReceiver.class);
        status.put("deviceAdminOn", dpm != null && dpm.isAdminActive(admin));
        status.put("deviceOwnerOn", dpm != null && dpm.isDeviceOwnerApp(getPackageName()));
        status.put("airplaneOn", Settings.Global.getInt(
                getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0);
        android.net.wifi.WifiManager wm =
                (android.net.wifi.WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        status.put("wifiOn", wm != null && wm.isWifiEnabled());
        databaseReference.child("data/device_status").setValue(status);
    }

    private String getNetworkType() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null || cm.getActiveNetwork() == null) return "Offline";
        NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
        if (caps == null) return "Offline";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "Wi-Fi";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "Mobile Data";
        return "Connected";
    }

    private void fetchAndUploadInstalledApps() {
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);
        DatabaseReference appsRef = databaseReference.child("installed_apps");
        appsRef.removeValue();

        for (ApplicationInfo app : apps) {
            if (pm.getLaunchIntentForPackage(app.packageName) != null) {
                if (app.packageName.equals(getPackageName())) continue;
                String appName = app.loadLabel(pm).toString();
                String packageName = app.packageName;
                HashMap<String, String> appData = new HashMap<>();
                appData.put("appName", appName);
                appData.put("packageName", packageName);
                appsRef.child(packageName.replace(".", "_")).setValue(appData);
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void fetchAndUploadLocation() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        fusedLocationClient.getLastLocation().addOnSuccessListener(location -> {
            if (location == null) return;
            long now = System.currentTimeMillis();
            HashMap<String, Object> locationData = new HashMap<>();
            locationData.put("latitude", location.getLatitude());
            locationData.put("longitude", location.getLongitude());
            locationData.put("timestamp", now);
            databaseReference.child("data/location").setValue(locationData);

            float[] dist = new float[1];
            boolean movedEnough = Double.isNaN(lastSavedLat);
            if (!movedEnough) {
                Location.distanceBetween(lastSavedLat, lastSavedLon, location.getLatitude(), location.getLongitude(), dist);
                movedEnough = dist[0] >= 40f || (now - lastHistorySaveMs) >= 600_000L;
            }
            if (movedEnough) {
                lastSavedLat = location.getLatitude();
                lastSavedLon = location.getLongitude();
                lastHistorySaveMs = now;
                databaseReference.child("data/location_history").push().setValue(locationData);
            }

            evaluateGeofenceZones(location);
        });
    }

    private void evaluateGeofenceZones(Location location) {
        float[] results = new float[1];
        for (GeofenceZone zone : geofenceZones) {
            Location.distanceBetween(location.getLatitude(), location.getLongitude(), zone.latitude, zone.longitude, results);
            boolean inside = results[0] <= zone.radiusMeters;
            String key = zone.id != null ? zone.id : zone.name;
            Boolean prevInside = KidPrefs.getLastZoneInside(this, key);
            if (prevInside != null && prevInside != inside) {
                String zName = zone.name != null ? zone.name : "Safe Zone";
                if (inside) {
                    AlertReporter.sendAlert("GEOFENCE", "Entered Safe Zone", "Child entered " + zName, "INFO");
                } else {
                    AlertReporter.sendAlert("GEOFENCE", "Exited Safe Zone", "Child left " + zName, "HIGH");
                }
            }
            KidPrefs.setLastZoneInside(this, key, inside);
        }
    }

    private void fetchAndUploadCallLogs() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        DatabaseReference callLogsRef = databaseReference.child("data/call_logs");
        callLogsRef.removeValue();
        try (Cursor cursor = getContentResolver().query(CallLog.Calls.CONTENT_URI, null, null, null, CallLog.Calls.DATE + " DESC")) {
            if (cursor == null) return;
            int count = 0;
            while (cursor.moveToNext() && count < 20) {
                @SuppressLint("Range") String number = cursor.getString(cursor.getColumnIndex(CallLog.Calls.NUMBER));
                @SuppressLint("Range") long date = cursor.getLong(cursor.getColumnIndex(CallLog.Calls.DATE));
                @SuppressLint("Range") int duration = cursor.getInt(cursor.getColumnIndex(CallLog.Calls.DURATION));
                @SuppressLint("Range") int type = cursor.getInt(cursor.getColumnIndex(CallLog.Calls.TYPE));

                HashMap<String, Object> callData = new HashMap<>();
                callData.put("number", number);
                callData.put("date", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(date)));
                callData.put("duration_seconds", duration);
                callData.put("type", getCallType(type));
                callLogsRef.push().setValue(callData);
                count++;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error fetching call logs", e);
        }
    }

    private void fetchAndUploadSmsLogs() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        DatabaseReference smsLogsRef = databaseReference.child("data/sms_logs");
        smsLogsRef.removeValue();
        try (Cursor cursor = getContentResolver().query(Telephony.Sms.CONTENT_URI, null, null, null, Telephony.Sms.DATE + " DESC")) {
            if (cursor == null) return;
            int count = 0;
            while (cursor.moveToNext() && count < 20) {
                @SuppressLint("Range") String address = cursor.getString(cursor.getColumnIndex(Telephony.Sms.ADDRESS));
                @SuppressLint("Range") String body = cursor.getString(cursor.getColumnIndex(Telephony.Sms.BODY));
                @SuppressLint("Range") long date = cursor.getLong(cursor.getColumnIndex(Telephony.Sms.DATE));
                @SuppressLint("Range") int type = cursor.getInt(cursor.getColumnIndex(Telephony.Sms.TYPE));

                HashMap<String, Object> smsData = new HashMap<>();
                smsData.put("address", address);
                smsData.put("body", body);
                smsData.put("date", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(date)));
                smsData.put("type", getSmsType(type));
                smsLogsRef.push().setValue(smsData);
                count++;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error fetching SMS logs", e);
        }
    }

    private String getCallType(int type) {
        switch (type) {
            case CallLog.Calls.INCOMING_TYPE: return "Incoming";
            case CallLog.Calls.OUTGOING_TYPE: return "Outgoing";
            case CallLog.Calls.MISSED_TYPE: return "Missed";
            case CallLog.Calls.VOICEMAIL_TYPE: return "Voicemail";
            case CallLog.Calls.REJECTED_TYPE: return "Rejected";
            case CallLog.Calls.BLOCKED_TYPE: return "Blocked";
            default: return "Unknown";
        }
    }

    private String getSmsType(int type) {
        switch (type) {
            case Telephony.Sms.MESSAGE_TYPE_INBOX: return "Inbox";
            case Telephony.Sms.MESSAGE_TYPE_SENT: return "Sent";
            case Telephony.Sms.MESSAGE_TYPE_DRAFT: return "Draft";
            case Telephony.Sms.MESSAGE_TYPE_OUTBOX: return "Outbox";
            case Telephony.Sms.MESSAGE_TYPE_FAILED: return "Failed";
            default: return "Unknown";
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacks(offlineCheckRunnable);
        try {
            unregisterReceiver(appEventReceiver);
        } catch (Exception ignored) {}
        try {
            unregisterReceiver(airplaneReceiver);
        } catch (Exception ignored) {}
        try {
            if (batteryReceiver != null) unregisterReceiver(batteryReceiver);
        } catch (Exception ignored) {}
        try {
            if (connectivityManager != null && networkCallback != null) {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            }
        } catch (Exception ignored) {}
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel serviceChannel = new NotificationChannel(
                    CHANNEL_ID, "KidShield Service Channel", NotificationManager.IMPORTANCE_DEFAULT);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(serviceChannel);
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private class AppEventReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AppAccessibilityService.ACTION_FOREGROUND_APP.equals(intent.getAction())) {
                String packageName = intent.getStringExtra(AppAccessibilityService.EXTRA_PACKAGE_NAME);
                if (packageName != null) {
                    checkForegroundApp(packageName);
                }
            }
        }
    }

    private class AirplaneReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_AIRPLANE_MODE_CHANGED.equals(intent.getAction())) {
                boolean on = intent.getBooleanExtra("state", false);
                if (on) {
                    enforceNetworkAndAirplaneGuard();
                }
            }
        }
    }
}

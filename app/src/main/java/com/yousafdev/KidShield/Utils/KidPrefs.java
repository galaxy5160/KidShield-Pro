package com.yousafdev.KidShield.Utils;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

public final class KidPrefs {

    private static final String PREFS = "kidshield_prefs";
    private static final String KEY_PIN = "parent_pin";
    private static final String KEY_UNINSTALL_PROTECT = "uninstall_protect";
    private static final String KEY_NETWORK_LOCK = "network_lock";
    private static final String KEY_BYPASS_UNTIL = "pin_bypass_until";
    private static final String KEY_VPN_ENABLED = "vpn_enabled";
    private static final String KEY_ADULT_FILTER = "adult_filter";
    private static final String KEY_WHITELIST_ONLY = "whitelist_only";
    private static final String KEY_PIN_FAILS = "pin_fail_count";
    private static final String KEY_PIN_LOCKED_UNTIL = "pin_locked_until";
    private static final String KEY_PANEL_LOCK = "panel_lock";
    private static final String KEY_BLOCK_NEW_APPS = "block_new_apps";
    private static final String KEY_KNOWN_PACKAGES = "known_packages";
    private static final String KEY_LOW_BATTERY_ALERTED = "low_battery_alerted";
    private static final String KEY_ACCESSIBILITY_ALERTED = "accessibility_alerted";
    private static final String KEY_ACCESSIBILITY_WAS_ENABLED = "accessibility_was_enabled";

    private KidPrefs() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** No default PIN: returns null until the parent sets one at setup. */
    public static String getParentPin(Context ctx) {
        return prefs(ctx).getString(KEY_PIN, null);
    }

    public static boolean isPinSet(Context ctx) {
        String pin = getParentPin(ctx);
        return pin != null && pin.length() >= 4;
    }

    public static void setParentPin(Context ctx, String pin) {
        if (pin != null && !pin.trim().isEmpty()) {
            prefs(ctx).edit().putString(KEY_PIN, pin.trim()).apply();
        }
    }

    public static boolean isUninstallProtectionEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_UNINSTALL_PROTECT, true) && !isPinBypassActive(ctx);
    }

    public static void setUninstallProtectionEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_UNINSTALL_PROTECT, enabled).apply();
    }

    public static boolean isNetworkLockEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_NETWORK_LOCK, true) && !isPinBypassActive(ctx);
    }

    public static void setNetworkLockEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_NETWORK_LOCK, enabled).apply();
    }

    public static void grantTemporaryPinBypass(Context ctx, long durationMs) {
        prefs(ctx).edit().putLong(KEY_BYPASS_UNTIL, System.currentTimeMillis() + durationMs).apply();
    }

    public static boolean isPinBypassActive(Context ctx) {
        return System.currentTimeMillis() < prefs(ctx).getLong(KEY_BYPASS_UNTIL, 0L);
    }

    public static boolean isVpnEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_VPN_ENABLED, false);
    }

    public static void setVpnEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_VPN_ENABLED, enabled).apply();
    }

    public static boolean isAdultFilterEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ADULT_FILTER, true);
    }

    public static void setAdultFilterEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_ADULT_FILTER, enabled).apply();
    }

    public static boolean isWhitelistOnly(Context ctx) {
        return prefs(ctx).getBoolean(KEY_WHITELIST_ONLY, false);
    }

    public static void setWhitelistOnly(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_WHITELIST_ONLY, enabled).apply();
    }

    /** Returns lockout end time if PIN entry is currently locked, else 0. */
    public static long pinLockedUntil(Context ctx) {
        long until = prefs(ctx).getLong(KEY_PIN_LOCKED_UNTIL, 0L);
        return System.currentTimeMillis() < until ? until : 0L;
    }

    /** Records a wrong PIN. 5 wrong tries lock PIN entry for 5 minutes. */
    public static boolean recordPinFailure(Context ctx) {
        int fails = prefs(ctx).getInt(KEY_PIN_FAILS, 0) + 1;
        if (fails >= 5) {
            prefs(ctx).edit()
                    .putInt(KEY_PIN_FAILS, 0)
                    .putLong(KEY_PIN_LOCKED_UNTIL, System.currentTimeMillis() + 5 * 60_000L)
                    .apply();
            return true;
        }
        prefs(ctx).edit().putInt(KEY_PIN_FAILS, fails).apply();
        return false;
    }

    public static void clearPinFailures(Context ctx) {
        prefs(ctx).edit().putInt(KEY_PIN_FAILS, 0).remove(KEY_PIN_LOCKED_UNTIL).apply();
    }

    public static boolean isPanelLockEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_PANEL_LOCK, false) && !isPinBypassActive(ctx);
    }

    public static void setPanelLockEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_PANEL_LOCK, enabled).apply();
    }

    /** Cached copy of the parent's block_new_apps switch (Firebase is source). */
    public static boolean isBlockNewAppsEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_BLOCK_NEW_APPS, false);
    }

    public static void setBlockNewAppsEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_BLOCK_NEW_APPS, enabled).apply();
    }

    /**
     * Baseline of packages already on the phone when auto-block first ran.
     * Returns null when no baseline exists yet — caller must snapshot the
     * current packages as the baseline instead of treating them as new,
     * otherwise every old app would get blocked by mistake.
     */
    public static HashSet<String> getKnownPackages(Context ctx) {
        if (!prefs(ctx).contains(KEY_KNOWN_PACKAGES)) return null;
        return new HashSet<>(prefs(ctx).getStringSet(KEY_KNOWN_PACKAGES, new HashSet<>()));
    }

    public static void setKnownPackages(Context ctx, Set<String> packages) {
        prefs(ctx).edit().putStringSet(KEY_KNOWN_PACKAGES, new HashSet<>(packages)).apply();
    }

    public static void addKnownPackage(Context ctx, String pkg) {
        Set<String> known = getKnownPackages(ctx);
        if (known == null) known = new HashSet<>();
        known.add(pkg);
        setKnownPackages(ctx, known);
    }

    public static void removeKnownPackage(Context ctx, String pkg) {
        Set<String> known = getKnownPackages(ctx);
        if (known == null) return;
        known.remove(pkg);
        setKnownPackages(ctx, known);
    }

    /** Low-battery alert hysteresis: one alert per drop, reset above 25%. */
    public static boolean isLowBatteryAlerted(Context ctx) {
        return prefs(ctx).getBoolean(KEY_LOW_BATTERY_ALERTED, false);
    }

    public static void setLowBatteryAlerted(Context ctx, boolean alerted) {
        prefs(ctx).edit().putBoolean(KEY_LOW_BATTERY_ALERTED, alerted).apply();
    }

    /** Accessibility watchdog hysteresis: ek band-hone par ek hi alert. */
    public static boolean isAccessibilityAlerted(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ACCESSIBILITY_ALERTED, false);
    }

    public static void setAccessibilityAlerted(Context ctx, boolean alerted) {
        prefs(ctx).edit().putBoolean(KEY_ACCESSIBILITY_ALERTED, alerted).apply();
    }

    /** Setup ke dauraan (kabhi on hi nahi hua) watchdog alert na bheje. */
    public static boolean wasAccessibilityEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ACCESSIBILITY_WAS_ENABLED, false);
    }

    public static void setAccessibilityWasEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_ACCESSIBILITY_WAS_ENABLED, enabled).apply();
    }

    public static Boolean getLastZoneInside(Context ctx, String zoneId) {
        String key = "zone_inside_" + zoneId;
        if (!prefs(ctx).contains(key)) return null;
        return prefs(ctx).getBoolean(key, false);
    }

    public static void setLastZoneInside(Context ctx, String zoneId, boolean inside) {
        prefs(ctx).edit().putBoolean("zone_inside_" + zoneId, inside).apply();
    }
}

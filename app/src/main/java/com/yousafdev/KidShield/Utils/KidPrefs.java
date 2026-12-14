package com.yousafdev.KidShield.Utils;

import android.content.Context;
import android.content.SharedPreferences;

public final class KidPrefs {

    private static final String PREFS = "kidshield_prefs";
    private static final String KEY_PIN = "parent_pin";
    private static final String KEY_UNINSTALL_PROTECT = "uninstall_protect";
    private static final String KEY_NETWORK_LOCK = "network_lock";
    private static final String KEY_BYPASS_UNTIL = "pin_bypass_until";
    private static final String KEY_VPN_ENABLED = "vpn_enabled";
    private static final String KEY_ADULT_FILTER = "adult_filter";
    private static final String KEY_WHITELIST_ONLY = "whitelist_only";

    private KidPrefs() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String getParentPin(Context ctx) {
        return prefs(ctx).getString(KEY_PIN, "1234");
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

    public static Boolean getLastZoneInside(Context ctx, String zoneId) {
        String key = "zone_inside_" + zoneId;
        if (!prefs(ctx).contains(key)) return null;
        return prefs(ctx).getBoolean(key, false);
    }

    public static void setLastZoneInside(Context ctx, String zoneId, boolean inside) {
        prefs(ctx).edit().putBoolean("zone_inside_" + zoneId, inside).apply();
    }
}

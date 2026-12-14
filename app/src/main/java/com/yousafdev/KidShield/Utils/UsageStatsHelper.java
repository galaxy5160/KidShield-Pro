package com.yousafdev.KidShield.Utils;

import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.PackageManager;

import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class UsageStatsHelper {

    private UsageStatsHelper() {}

    public static Map<String, Long> getTodayUsageMinutes(Context context) {
        Map<String, Long> usageMap = new HashMap<>();
        UsageStatsManager usm = (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
        if (usm == null) return usageMap;

        Calendar cal = Calendar.getInstance();
        long endTime = cal.getTimeInMillis();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long startTime = cal.getTimeInMillis();

        List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startTime, endTime);
        if (stats == null) return usageMap;

        PackageManager pm = context.getPackageManager();
        String selfPkg = context.getPackageName();
        for (UsageStats stat : stats) {
            String pkg = stat.getPackageName();
            if (pkg == null || pkg.equals(selfPkg)) continue;
            if (pm.getLaunchIntentForPackage(pkg) == null) continue;
            long minutes = TimeUnit.MILLISECONDS.toMinutes(stat.getTotalTimeInForeground());
            if (minutes > 0) {
                Long existing = usageMap.get(pkg);
                usageMap.put(pkg, existing == null ? minutes : existing + minutes);
            }
        }
        return usageMap;
    }

    public static long getTotalMinutes(Map<String, Long> usageMap) {
        long total = 0;
        for (Long m : usageMap.values()) {
            if (m != null) total += m;
        }
        return total;
    }

    public static boolean isWithinDowntime(String startHHmm, String endHHmm) {
        if (startHHmm == null || endHHmm == null) return false;
        int startMins = parseHHmm(startHHmm);
        int endMins = parseHHmm(endHHmm);
        if (startMins < 0 || endMins < 0 || startMins == endMins) return false;

        Calendar now = Calendar.getInstance();
        int currentMins = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);

        if (startMins < endMins) {
            return currentMins >= startMins && currentMins < endMins;
        } else {
            // Overnight window e.g. 22:00 -> 06:30
            return currentMins >= startMins || currentMins < endMins;
        }
    }

    private static int parseHHmm(String value) {
        try {
            String[] parts = value.trim().split(":");
            if (parts.length != 2) return -1;
            int h = Integer.parseInt(parts[0]);
            int m = Integer.parseInt(parts[1]);
            if (h < 0 || h > 23 || m < 0 || m > 59) return -1;
            return h * 60 + m;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}

package com.yousafdev.KidShield.Models;

public class AppUsageEntry {
    public String packageName;
    public String appName;
    public long usageMinutes;
    public long limitMinutes;

    public AppUsageEntry() {}

    public AppUsageEntry(String packageName, String appName, long usageMinutes, long limitMinutes) {
        this.packageName = packageName;
        this.appName = appName;
        this.usageMinutes = usageMinutes;
        this.limitMinutes = limitMinutes;
    }
}

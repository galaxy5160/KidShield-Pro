package com.yousafdev.KidShield.Models;

public class ScreenTimeRule {
    public long dailyLimitMinutes;
    public boolean downtimeEnabled;
    public String downtimeStart;
    public String downtimeEnd;
    public boolean remoteLockNow;
    public boolean uninstallProtection;

    public ScreenTimeRule() {}

    public ScreenTimeRule(long dailyLimitMinutes, boolean downtimeEnabled, String downtimeStart, String downtimeEnd, boolean remoteLockNow, boolean uninstallProtection) {
        this.dailyLimitMinutes = dailyLimitMinutes;
        this.downtimeEnabled = downtimeEnabled;
        this.downtimeStart = downtimeStart;
        this.downtimeEnd = downtimeEnd;
        this.remoteLockNow = remoteLockNow;
        this.uninstallProtection = uninstallProtection;
    }
}

package com.yousafdev.KidShield.Models;

public class NotificationEntry {
    public String appName;
    public String packageName;
    public String title;
    public String text;
    public long timestamp;
    public boolean flagged;
    public String matchedKeyword;

    public NotificationEntry() {}

    public NotificationEntry(String appName, String packageName, String title, String text, long timestamp, boolean flagged, String matchedKeyword) {
        this.appName = appName;
        this.packageName = packageName;
        this.title = title;
        this.text = text;
        this.timestamp = timestamp;
        this.flagged = flagged;
        this.matchedKeyword = matchedKeyword;
    }
}

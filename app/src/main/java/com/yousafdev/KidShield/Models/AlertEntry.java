package com.yousafdev.KidShield.Models;

public class AlertEntry {
    public String id;
    public String type;
    public String title;
    public String message;
    public long timestamp;
    public String severity;

    public AlertEntry() {}

    public AlertEntry(String type, String title, String message, long timestamp, String severity) {
        this.type = type;
        this.title = title;
        this.message = message;
        this.timestamp = timestamp;
        this.severity = severity;
    }
}

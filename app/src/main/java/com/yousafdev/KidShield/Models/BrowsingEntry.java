package com.yousafdev.KidShield.Models;

public class BrowsingEntry {
    public String domain;
    public boolean blocked;
    public long timestamp;

    public BrowsingEntry() {}

    public BrowsingEntry(String domain, boolean blocked, long timestamp) {
        this.domain = domain;
        this.blocked = blocked;
        this.timestamp = timestamp;
    }
}

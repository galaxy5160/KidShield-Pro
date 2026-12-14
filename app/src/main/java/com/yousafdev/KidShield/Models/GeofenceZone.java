package com.yousafdev.KidShield.Models;

public class GeofenceZone {
    public String id;
    public String name;
    public double latitude;
    public double longitude;
    public float radiusMeters;
    public boolean enabled;

    public GeofenceZone() {}

    public GeofenceZone(String id, String name, double latitude, double longitude, float radiusMeters, boolean enabled) {
        this.id = id;
        this.name = name;
        this.latitude = latitude;
        this.longitude = longitude;
        this.radiusMeters = radiusMeters;
        this.enabled = enabled;
    }
}

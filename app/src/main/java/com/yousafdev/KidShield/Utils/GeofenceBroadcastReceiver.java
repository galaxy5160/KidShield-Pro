package com.yousafdev.KidShield.Utils;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.google.android.gms.location.Geofence;
import com.google.android.gms.location.GeofencingEvent;

import java.util.List;

public class GeofenceBroadcastReceiver extends BroadcastReceiver {

    private static final String TAG = "GeofenceReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        GeofencingEvent event = GeofencingEvent.fromIntent(intent);
        if (event == null || event.hasError()) {
            Log.e(TAG, "Geofencing error");
            return;
        }
        int transition = event.getGeofenceTransition();
        List<Geofence> triggering = event.getTriggeringGeofences();
        if (triggering == null) return;

        for (Geofence g : triggering) {
            if (transition == Geofence.GEOFENCE_TRANSITION_ENTER) {
                AlertReporter.sendAlert("GEOFENCE", "Entered Safe Zone", "Child entered zone: " + g.getRequestId(), "INFO");
            } else if (transition == Geofence.GEOFENCE_TRANSITION_EXIT) {
                AlertReporter.sendAlert("GEOFENCE", "Left Safe Zone", "Child exited safe zone: " + g.getRequestId(), "HIGH");
            }
        }
    }
}

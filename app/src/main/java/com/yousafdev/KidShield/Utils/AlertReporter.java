package com.yousafdev.KidShield.Utils;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.yousafdev.KidShield.Models.AlertEntry;

public final class AlertReporter {

    private AlertReporter() {}

    public static void sendAlert(String type, String title, String message, String severity) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) return;
        DatabaseReference ref = FirebaseDatabase.getInstance()
                .getReference("users")
                .child(user.getUid())
                .child("alerts")
                .push();
        AlertEntry entry = new AlertEntry(type, title, message, System.currentTimeMillis(), severity);
        entry.id = ref.getKey();
        ref.setValue(entry);
    }
}

package com.yousafdev.KidShield.Services;

import android.app.Notification;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.yousafdev.KidShield.Models.NotificationEntry;
import com.yousafdev.KidShield.Utils.AlertReporter;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class KidNotificationListenerService extends NotificationListenerService {

    private static final String TAG = "KidNotifListener";
    private final Set<String> keywords = new HashSet<>(Arrays.asList(
            "porn", "xxx", "nude", "sex", "drugs", "weed", "suicide", "self harm", "kill myself", "bullying", "gamble"
    ));

    private DatabaseReference userRef;
    private ValueEventListener keywordListener;
    private String lastSignature = "";
    private long lastTimestamp = 0L;

    @Override
    public void onCreate() {
        super.onCreate();
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) return;
        userRef = FirebaseDatabase.getInstance().getReference("users").child(user.getUid());
        keywordListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (!snapshot.exists()) return;
                Set<String> updated = new HashSet<>();
                for (DataSnapshot child : snapshot.getChildren()) {
                    String kw = child.getValue(String.class);
                    if (kw != null && !kw.trim().isEmpty()) {
                        updated.add(kw.trim().toLowerCase(Locale.ROOT));
                    }
                }
                if (!updated.isEmpty()) {
                    keywords.clear();
                    keywords.addAll(updated);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.w(TAG, "Keyword listener cancelled", error.toException());
            }
        };
        userRef.child("alert_keywords").addValueEventListener(keywordListener);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (userRef != null && keywordListener != null) {
            userRef.child("alert_keywords").removeEventListener(keywordListener);
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.isOngoing()) return;
        String pkg = sbn.getPackageName();
        if (pkg == null || pkg.equals(getPackageName()) || pkg.equals("android") || pkg.equals("com.android.systemui")) {
            return;
        }

        Notification notification = sbn.getNotification();
        if (notification == null || notification.extras == null) return;

        Bundle extras = notification.extras;
        CharSequence titleCs = extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence textCs = extras.getCharSequence(Notification.EXTRA_TEXT);
        CharSequence bigTextCs = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);

        String title = titleCs != null ? titleCs.toString().trim() : "";
        String text = bigTextCs != null ? bigTextCs.toString().trim() : (textCs != null ? textCs.toString().trim() : "");
        if (TextUtils.isEmpty(title) && TextUtils.isEmpty(text)) return;

        long now = System.currentTimeMillis();
        String sig = pkg + "|" + title + "|" + text;
        if (sig.equals(lastSignature) && (now - lastTimestamp) < 3000) return;
        lastSignature = sig;
        lastTimestamp = now;

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) return;
        if (userRef == null) {
            userRef = FirebaseDatabase.getInstance().getReference("users").child(user.getUid());
        }

        String appName = resolveAppName(pkg);
        String combined = (title + " " + text).toLowerCase(Locale.ROOT);
        String matched = null;
        for (String kw : keywords) {
            if (combined.contains(kw)) {
                matched = kw;
                break;
            }
        }
        boolean flagged = matched != null;

        NotificationEntry entry = new NotificationEntry(appName, pkg, title, text, now, flagged, matched);
        userRef.child("data").child("notifications").push().setValue(entry);

        if (flagged) {
            AlertReporter.sendAlert(
                    "SOCIAL_CONTENT",
                    "Flagged Content in " + appName,
                    "Keyword \"" + matched + "\" detected: " + title + " - " + text,
                    "HIGH"
            );
        }
    }

    private String resolveAppName(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            return info.loadLabel(pm).toString();
        } catch (Exception e) {
            return pkg;
        }
    }
}

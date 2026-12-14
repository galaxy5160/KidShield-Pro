package com.yousafdev.KidShield.Activities;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.yousafdev.KidShield.Adapters.CallLogAdapter;
import com.yousafdev.KidShield.Adapters.SmsLogAdapter;
import com.yousafdev.KidShield.Models.CallLogEntry;
import com.yousafdev.KidShield.Models.SmsLogEntry;
import com.yousafdev.KidShield.R;

import org.osmdroid.config.Configuration;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polyline;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ChildDetailActivity extends AppCompatActivity {

    private MapView mapView;
    private String childUid;

    private RecyclerView callLogRecyclerView, smsLogRecyclerView;
    private CallLogAdapter callLogAdapter;
    private SmsLogAdapter smsLogAdapter;
    private List<CallLogEntry> callLogList;
    private List<SmsLogEntry> smsLogList;
    private ProgressBar progressBar;
    private TextView statusTextView;
    private Button toggleLockButton;
    private boolean isRemoteLocked = false;

    private String batteryText = "--";
    private String networkText = "--";
    private long todayScreenMinutes = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Configuration.getInstance().setUserAgentValue(getPackageName());
        setContentView(R.layout.activity_child_detail);

        childUid = getIntent().getStringExtra("CHILD_UID");
        String childEmail = getIntent().getStringExtra("CHILD_EMAIL");

        TextView title = findViewById(R.id.textView_child_detail_title);
        title.setText(childEmail);
        statusTextView = findViewById(R.id.textView_device_status);
        progressBar = findViewById(R.id.progressBar_details);
        toggleLockButton = findViewById(R.id.button_toggle_lock);

        mapView = findViewById(R.id.mapView);
        mapView.setTileSource(TileSourceFactory.MAPNIK);
        mapView.setMultiTouchControls(true);
        mapView.getController().setZoom(15.0);

        findViewById(R.id.button_manage_apps).setOnClickListener(v -> launchChildActivity(AppBlockerActivity.class));
        findViewById(R.id.button_screen_time).setOnClickListener(v -> launchChildActivity(ScreenTimeActivity.class));
        findViewById(R.id.button_geofences).setOnClickListener(v -> launchChildActivity(GeofenceActivity.class));
        findViewById(R.id.button_web_filter).setOnClickListener(v -> launchChildActivity(WebFilterActivity.class));
        findViewById(R.id.button_alerts).setOnClickListener(v -> launchChildActivity(AlertsActivity.class));
        findViewById(R.id.button_remote_monitor).setOnClickListener(v -> launchChildActivity(RemoteMonitorActivity.class));

        findViewById(R.id.button_language).setOnClickListener(v -> {
            android.content.SharedPreferences prefs = getSharedPreferences("kidshield_ui", MODE_PRIVATE);
            boolean hindi = !prefs.getBoolean("hindi", false);
            prefs.edit().putBoolean("hindi", hindi).apply();
            applyLanguage(hindi);
        });
        applyLanguage(getSharedPreferences("kidshield_ui", MODE_PRIVATE).getBoolean("hindi", false));

        toggleLockButton.setOnClickListener(v -> {
            if (childUid == null) return;
            boolean nextState = !isRemoteLocked;
            FirebaseDatabase.getInstance().getReference("users")
                    .child(childUid).child("screen_time_rules").child("remoteLockNow").setValue(nextState);
            Toast.makeText(this, nextState ? "Lock command sent" : "Device unlocked", Toast.LENGTH_SHORT).show();
        });

        setupRecyclerViews();

        if (childUid != null) {
            listenForDataChanges();
        }
    }

    private void launchChildActivity(Class<?> cls) {
        Intent intent = new Intent(this, cls);
        intent.putExtra("CHILD_UID", childUid);
        startActivity(intent);
    }

    private void setupRecyclerViews() {
        callLogRecyclerView = findViewById(R.id.recyclerView_call_logs);
        callLogRecyclerView.setLayoutManager(new LinearLayoutManager(this));
        callLogList = new ArrayList<>();
        callLogAdapter = new CallLogAdapter(callLogList);
        callLogRecyclerView.setAdapter(callLogAdapter);

        smsLogRecyclerView = findViewById(R.id.recyclerView_sms_logs);
        smsLogRecyclerView.setLayoutManager(new LinearLayoutManager(this));
        smsLogList = new ArrayList<>();
        smsLogAdapter = new SmsLogAdapter(smsLogList);
        smsLogRecyclerView.setAdapter(smsLogAdapter);
    }

    private void listenForDataChanges() {
        DatabaseReference userRef = FirebaseDatabase.getInstance().getReference("users").child(childUid);
        DatabaseReference childDataRef = userRef.child("data");

        userRef.child("screen_time_rules").child("remoteLockNow").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                isRemoteLocked = Boolean.TRUE.equals(snapshot.getValue(Boolean.class));
                toggleLockButton.setText(isRemoteLocked ? "Unlock Child Device" : "Lock Child Device Now");
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        childDataRef.child("device_status").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Integer batt = snapshot.child("batteryLevel").getValue(Integer.class);
                Boolean charging = snapshot.child("isCharging").getValue(Boolean.class);
                String net = snapshot.child("networkType").getValue(String.class);
                if (batt != null) {
                    batteryText = batt + "%" + (Boolean.TRUE.equals(charging) ? " (Charging)" : "");
                }
                if (net != null) networkText = net;
                updateStatusBanner();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        childDataRef.child("daily_screen_time").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Long mins = snapshot.getValue(Long.class);
                todayScreenMinutes = mins != null ? mins : 0L;
                updateStatusBanner();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        childDataRef.child("location").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (snapshot.exists() && mapView != null) {
                    Double lat = snapshot.child("latitude").getValue(Double.class);
                    Double lon = snapshot.child("longitude").getValue(Double.class);
                    if (lat != null && lon != null) {
                        GeoPoint childLocation = new GeoPoint(lat, lon);
                        mapView.getOverlays().clear();
                        Marker marker = new Marker(mapView);
                        marker.setPosition(childLocation);
                        marker.setTitle("Current Location");
                        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
                        mapView.getOverlays().add(marker);
                        mapView.getController().setCenter(childLocation);
                        mapView.invalidate();
                        loadLocationHistoryTrail(childDataRef);
                    }
                }
                progressBar.setVisibility(View.GONE);
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        childDataRef.child("app_usage").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                java.util.List<com.yousafdev.KidShield.Models.AppUsageEntry> entries = new ArrayList<>();
                for (DataSnapshot item : snapshot.getChildren()) {
                    com.yousafdev.KidShield.Models.AppUsageEntry entry =
                            item.getValue(com.yousafdev.KidShield.Models.AppUsageEntry.class);
                    if (entry != null) entries.add(entry);
                }
                renderUsageChart(entries);
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        childDataRef.child("call_logs").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                callLogList.clear();
                for (DataSnapshot logSnapshot : snapshot.getChildren()) {
                    CallLogEntry entry = logSnapshot.getValue(CallLogEntry.class);
                    if (entry != null) callLogList.add(entry);
                }
                Collections.reverse(callLogList);
                callLogAdapter.notifyDataSetChanged();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        childDataRef.child("sms_logs").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                smsLogList.clear();
                for (DataSnapshot logSnapshot : snapshot.getChildren()) {
                    SmsLogEntry entry = logSnapshot.getValue(SmsLogEntry.class);
                    if (entry != null) smsLogList.add(entry);
                }
                Collections.reverse(smsLogList);
                smsLogAdapter.notifyDataSetChanged();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void loadLocationHistoryTrail(DatabaseReference childDataRef) {
        childDataRef.child("location_history").limitToLast(30).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (mapView == null) return;
                List<GeoPoint> points = new ArrayList<>();
                for (DataSnapshot pt : snapshot.getChildren()) {
                    Double lat = pt.child("latitude").getValue(Double.class);
                    Double lon = pt.child("longitude").getValue(Double.class);
                    if (lat != null && lon != null) {
                        points.add(new GeoPoint(lat, lon));
                    }
                }
                if (!points.isEmpty()) {
                    Polyline line = new Polyline();
                    line.setPoints(points);
                    line.getOutlinePaint().setColor(Color.parseColor("#4299E1"));
                    line.getOutlinePaint().setStrokeWidth(7f);
                    mapView.getOverlays().add(0, line);
                    mapView.invalidate();
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private boolean hindiUi = false;

    private void applyLanguage(boolean hindi) {
        hindiUi = hindi;
        ((Button) findViewById(R.id.button_manage_apps)).setText(hindi ? "ऐप बंद करो" : "App Blocker");
        ((Button) findViewById(R.id.button_screen_time)).setText(hindi ? "स्क्रीन समय" : "Screen Time");
        ((Button) findViewById(R.id.button_geofences)).setText(hindi ? "सुरक्षित जगह" : "Safe Zones");
        ((Button) findViewById(R.id.button_web_filter)).setText(hindi ? "वेब फ़िल्टर" : "Web Filter");
        ((Button) findViewById(R.id.button_alerts)).setText(hindi ? "अलर्ट" : "Alerts & Notifs");
        ((Button) findViewById(R.id.button_remote_monitor)).setText(hindi ? "लाइव देखो" : "Live Monitor");
        ((TextView) findViewById(R.id.textView_call_log_title)).setText(hindi ? "हाल की कॉल" : "Recent Calls");
        ((TextView) findViewById(R.id.textView_sms_log_title)).setText(hindi ? "हाल के SMS" : "Recent SMS");
        updateStatusBanner();
    }

    private void renderUsageChart(java.util.List<com.yousafdev.KidShield.Models.AppUsageEntry> entries) {
        android.widget.LinearLayout chart = findViewById(R.id.layout_usage_chart);
        if (chart == null) return;
        chart.removeAllViews();
        TextView heading = new TextView(this);
        heading.setText(hindiUi ? "आज सबसे ज़्यादा इस्तेमाल हुए ऐप" : "Top apps today");
        heading.setTextColor(Color.parseColor("#E2E8F0"));
        heading.setTextSize(15f);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        chart.addView(heading);
        entries.sort((a, b) -> Long.compare(b.usageMinutes, a.usageMinutes));
        long max = entries.isEmpty() ? 1 : Math.max(1, entries.get(0).usageMinutes);
        int shown = 0;
        for (com.yousafdev.KidShield.Models.AppUsageEntry e : entries) {
            if (shown++ >= 5) break;
            TextView label = new TextView(this);
            label.setText(e.appName + " — " + e.usageMinutes + " min");
            label.setTextColor(Color.parseColor("#A0AEC0"));
            label.setTextSize(13f);
            label.setPadding(0, 8, 0, 2);
            chart.addView(label);
            android.view.View bar = new android.view.View(this);
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.75f * e.usageMinutes / max);
            android.widget.LinearLayout.LayoutParams lp =
                    new android.widget.LinearLayout.LayoutParams(Math.max(24, width), 14);
            bar.setLayoutParams(lp);
            bar.setBackgroundColor(Color.parseColor("#4299E1"));
            chart.addView(bar);
        }
        if (entries.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(hindiUi ? "अभी कोई डेटा नहीं" : "No usage data yet");
            empty.setTextColor(Color.parseColor("#A0AEC0"));
            chart.addView(empty);
        }
    }

    private void updateStatusBanner() {
        if (statusTextView == null) return;
        statusTextView.setText(hindiUi
                ? "बैटरी: " + batteryText + "  |  नेट: " + networkText + "  |  स्क्रीन: " + todayScreenMinutes + " मिनट"
                : "Battery: " + batteryText + "  |  Net: " + networkText + "  |  Screen: " + todayScreenMinutes + " min");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mapView != null) mapView.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (mapView != null) mapView.onPause();
    }
}

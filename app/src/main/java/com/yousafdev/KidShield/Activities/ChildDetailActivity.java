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

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.MapView;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.maps.model.PolylineOptions;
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ChildDetailActivity extends AppCompatActivity implements OnMapReadyCallback {

    private MapView mapView;
    private GoogleMap googleMap;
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
        setContentView(R.layout.activity_child_detail);

        childUid = getIntent().getStringExtra("CHILD_UID");
        String childEmail = getIntent().getStringExtra("CHILD_EMAIL");

        TextView title = findViewById(R.id.textView_child_detail_title);
        title.setText(childEmail);
        statusTextView = findViewById(R.id.textView_device_status);
        progressBar = findViewById(R.id.progressBar_details);
        toggleLockButton = findViewById(R.id.button_toggle_lock);

        mapView = findViewById(R.id.mapView);
        mapView.onCreate(savedInstanceState);
        mapView.getMapAsync(this);

        findViewById(R.id.button_manage_apps).setOnClickListener(v -> launchChildActivity(AppBlockerActivity.class));
        findViewById(R.id.button_screen_time).setOnClickListener(v -> launchChildActivity(ScreenTimeActivity.class));
        findViewById(R.id.button_geofences).setOnClickListener(v -> launchChildActivity(GeofenceActivity.class));
        findViewById(R.id.button_web_filter).setOnClickListener(v -> launchChildActivity(WebFilterActivity.class));
        findViewById(R.id.button_alerts).setOnClickListener(v -> launchChildActivity(AlertsActivity.class));
        findViewById(R.id.button_remote_monitor).setOnClickListener(v -> launchChildActivity(RemoteMonitorActivity.class));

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

    @Override
    public void onMapReady(@NonNull GoogleMap map) {
        googleMap = map;
        googleMap.getUiSettings().setZoomControlsEnabled(true);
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
                if (snapshot.exists() && googleMap != null) {
                    Double lat = snapshot.child("latitude").getValue(Double.class);
                    Double lon = snapshot.child("longitude").getValue(Double.class);
                    if (lat != null && lon != null) {
                        LatLng childLocation = new LatLng(lat, lon);
                        googleMap.clear();
                        googleMap.addMarker(new MarkerOptions().position(childLocation).title("Current Location"));
                        googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(childLocation, 15f));
                        loadLocationHistoryTrail(childDataRef);
                    }
                }
                progressBar.setVisibility(View.GONE);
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
                if (googleMap == null) return;
                PolylineOptions line = new PolylineOptions().color(Color.CYAN).width(6f);
                for (DataSnapshot pt : snapshot.getChildren()) {
                    Double lat = pt.child("latitude").getValue(Double.class);
                    Double lon = pt.child("longitude").getValue(Double.class);
                    if (lat != null && lon != null) {
                        line.add(new LatLng(lat, lon));
                    }
                }
                googleMap.addPolyline(line);
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void updateStatusBanner() {
        statusTextView.setText("Battery: " + batteryText + "  |  Net: " + networkText + "  |  Screen: " + todayScreenMinutes + " min");
    }

    @Override protected void onResume() { super.onResume(); mapView.onResume(); }
    @Override protected void onStart() { super.onStart(); mapView.onStart(); }
    @Override protected void onStop() { super.onStop(); mapView.onStop(); }
    @Override protected void onPause() { super.onPause(); mapView.onPause(); }
    @Override protected void onDestroy() { super.onDestroy(); mapView.onDestroy(); }
    @Override public void onLowMemory() { super.onLowMemory(); mapView.onLowMemory(); }
}

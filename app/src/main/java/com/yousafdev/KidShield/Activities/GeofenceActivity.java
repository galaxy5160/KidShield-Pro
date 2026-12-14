package com.yousafdev.KidShield.Activities;

import android.graphics.Color;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.MapView;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.model.CircleOptions;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.yousafdev.KidShield.Adapters.SimpleRowAdapter;
import com.yousafdev.KidShield.Models.GeofenceZone;
import com.yousafdev.KidShield.R;

import java.util.ArrayList;
import java.util.List;

public class GeofenceActivity extends AppCompatActivity implements OnMapReadyCallback {

    private MapView mapView;
    private GoogleMap googleMap;
    private DatabaseReference childRef;
    private LatLng selectedLatLng;
    private EditText nameInput, radiusInput;

    private final List<SimpleRowAdapter.RowItem> zoneRows = new ArrayList<>();
    private final List<GeofenceZone> zones = new ArrayList<>();
    private SimpleRowAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_geofence);

        String childUid = getIntent().getStringExtra("CHILD_UID");
        if (childUid == null) {
            finish();
            return;
        }
        childRef = FirebaseDatabase.getInstance().getReference("users").child(childUid);

        nameInput = findViewById(R.id.editText_zone_name);
        radiusInput = findViewById(R.id.editText_zone_radius);
        Button addBtn = findViewById(R.id.button_add_geofence);

        mapView = findViewById(R.id.mapView_geofence);
        mapView.onCreate(savedInstanceState);
        mapView.getMapAsync(this);

        RecyclerView rv = findViewById(R.id.recyclerView_geofences);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new SimpleRowAdapter(zoneRows, item -> {
            childRef.child("geofences").child(item.id).removeValue();
            Toast.makeText(this, "Removed zone: " + item.title, Toast.LENGTH_SHORT).show();
        });
        rv.setAdapter(adapter);

        addBtn.setOnClickListener(v -> addGeofence());
        listenGeofences();
    }

    @Override
    public void onMapReady(@NonNull GoogleMap map) {
        googleMap = map;
        googleMap.getUiSettings().setZoomControlsEnabled(true);
        googleMap.setOnMapClickListener(latLng -> {
            selectedLatLng = latLng;
            redrawMap();
        });

        childRef.child("data").child("location").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Double lat = snapshot.child("latitude").getValue(Double.class);
                Double lon = snapshot.child("longitude").getValue(Double.class);
                if (lat != null && lon != null && googleMap != null) {
                    LatLng cur = new LatLng(lat, lon);
                    if (selectedLatLng == null) selectedLatLng = cur;
                    googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(cur, 15f));
                    redrawMap();
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void addGeofence() {
        if (selectedLatLng == null) {
            Toast.makeText(this, "Tap on map to pick a location first", Toast.LENGTH_SHORT).show();
            return;
        }
        String name = nameInput.getText().toString().trim();
        if (name.isEmpty()) name = "Safe Zone";
        float radius = 200f;
        try {
            radius = Math.max(50f, Float.parseFloat(radiusInput.getText().toString().trim()));
        } catch (Exception ignored) {}

        DatabaseReference ref = childRef.child("geofences").push();
        GeofenceZone zone = new GeofenceZone(ref.getKey(), name, selectedLatLng.latitude, selectedLatLng.longitude, radius, true);
        ref.setValue(zone);
        nameInput.setText("");
        Toast.makeText(this, "Safe Zone added", Toast.LENGTH_SHORT).show();
    }

    private void listenGeofences() {
        childRef.child("geofences").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                zones.clear();
                zoneRows.clear();
                for (DataSnapshot item : snapshot.getChildren()) {
                    GeofenceZone z = item.getValue(GeofenceZone.class);
                    if (z != null) {
                        if (z.id == null) z.id = item.getKey();
                        zones.add(z);
                        zoneRows.add(new SimpleRowAdapter.RowItem(
                                z.id,
                                z.name + " (" + (int) z.radiusMeters + "m)",
                                String.format("%.5f, %.5f  (Tap to delete)", z.latitude, z.longitude)
                        ));
                    }
                }
                adapter.notifyDataSetChanged();
                redrawMap();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void redrawMap() {
        if (googleMap == null) return;
        googleMap.clear();
        if (selectedLatLng != null) {
            googleMap.addMarker(new MarkerOptions().position(selectedLatLng).title("Selected Center"));
        }
        for (GeofenceZone z : zones) {
            LatLng center = new LatLng(z.latitude, z.longitude);
            googleMap.addMarker(new MarkerOptions().position(center).title(z.name));
            googleMap.addCircle(new CircleOptions()
                    .center(center)
                    .radius(z.radiusMeters)
                    .strokeColor(Color.parseColor("#4299E1"))
                    .fillColor(Color.argb(60, 66, 153, 225))
                    .strokeWidth(3f));
        }
    }

    @Override protected void onResume() { super.onResume(); mapView.onResume(); }
    @Override protected void onStart() { super.onStart(); mapView.onStart(); }
    @Override protected void onStop() { super.onStop(); mapView.onStop(); }
    @Override protected void onPause() { super.onPause(); mapView.onPause(); }
    @Override protected void onDestroy() { super.onDestroy(); mapView.onDestroy(); }
    @Override public void onLowMemory() { super.onLowMemory(); mapView.onLowMemory(); }
}

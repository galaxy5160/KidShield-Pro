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

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.yousafdev.KidShield.Adapters.SimpleRowAdapter;
import com.yousafdev.KidShield.Models.GeofenceZone;
import com.yousafdev.KidShield.R;

import org.osmdroid.config.Configuration;
import org.osmdroid.events.MapEventsReceiver;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.MapEventsOverlay;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polygon;

import java.util.ArrayList;
import java.util.List;

public class GeofenceActivity extends AppCompatActivity {

    private MapView mapView;
    private DatabaseReference childRef;
    private GeoPoint selectedPoint;
    private EditText nameInput, radiusInput;

    private final List<SimpleRowAdapter.RowItem> zoneRows = new ArrayList<>();
    private final List<GeofenceZone> zones = new ArrayList<>();
    private SimpleRowAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Configuration.getInstance().setUserAgentValue(getPackageName());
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
        mapView.setTileSource(TileSourceFactory.MAPNIK);
        mapView.setMultiTouchControls(true);
        mapView.getController().setZoom(15.0);

        RecyclerView rv = findViewById(R.id.recyclerView_geofences);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new SimpleRowAdapter(zoneRows, item -> {
            childRef.child("geofences").child(item.id).removeValue();
            Toast.makeText(this, "Removed zone: " + item.title, Toast.LENGTH_SHORT).show();
        });
        rv.setAdapter(adapter);

        addBtn.setOnClickListener(v -> addGeofence());

        loadInitialChildLocation();
        listenGeofences();
    }

    private void loadInitialChildLocation() {
        childRef.child("data").child("location").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Double lat = snapshot.child("latitude").getValue(Double.class);
                Double lon = snapshot.child("longitude").getValue(Double.class);
                if (lat != null && lon != null && mapView != null) {
                    GeoPoint cur = new GeoPoint(lat, lon);
                    if (selectedPoint == null) selectedPoint = cur;
                    mapView.getController().setCenter(cur);
                    redrawMap();
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void addGeofence() {
        if (selectedPoint == null) {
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
        GeofenceZone zone = new GeofenceZone(ref.getKey(), name, selectedPoint.getLatitude(), selectedPoint.getLongitude(), radius, true);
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
        if (mapView == null) return;
        mapView.getOverlays().clear();

        MapEventsOverlay tapOverlay = new MapEventsOverlay(new MapEventsReceiver() {
            @Override
            public boolean singleTapConfirmedHelper(GeoPoint p) {
                selectedPoint = p;
                redrawMap();
                return true;
            }

            @Override
            public boolean longPressHelper(GeoPoint p) {
                return false;
            }
        });
        mapView.getOverlays().add(tapOverlay);

        if (selectedPoint != null) {
            Marker sel = new Marker(mapView);
            sel.setPosition(selectedPoint);
            sel.setTitle("Selected Center");
            sel.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            mapView.getOverlays().add(sel);
        }

        for (GeofenceZone z : zones) {
            GeoPoint center = new GeoPoint(z.latitude, z.longitude);
            Polygon circle = new Polygon(mapView);
            circle.setPoints(Polygon.pointsAsCircle(center, z.radiusMeters));
            circle.getFillPaint().setColor(Color.argb(60, 21, 101, 192));
            circle.getOutlinePaint().setColor(Color.parseColor("#1565C0"));
            circle.getOutlinePaint().setStrokeWidth(3f);
            mapView.getOverlays().add(circle);

            Marker m = new Marker(mapView);
            m.setPosition(center);
            m.setTitle(z.name);
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            mapView.getOverlays().add(m);
        }
        mapView.invalidate();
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

package com.yousafdev.KidShield.Activities;

import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.yousafdev.KidShield.Adapters.AppUsageAdapter;
import com.yousafdev.KidShield.Models.AppUsageEntry;
import com.yousafdev.KidShield.Models.ScreenTimeRule;
import com.yousafdev.KidShield.R;

import java.util.ArrayList;
import java.util.List;

public class ScreenTimeActivity extends AppCompatActivity {

    private DatabaseReference childRef;
    private TextView totalUsageText;
    private EditText dailyLimitInput, downtimeStartInput, downtimeEndInput, parentPinInput;
    private SwitchMaterial downtimeSwitch, uninstallSwitch, networkLockSwitch, panelLockSwitch;
    private boolean panelLockFromServer = false;
    private AppUsageAdapter usageAdapter;
    private final List<AppUsageEntry> usageList = new ArrayList<>();
    private boolean currentRemoteLock = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_screen_time);

        String childUid = getIntent().getStringExtra("CHILD_UID");
        if (childUid == null) {
            finish();
            return;
        }
        childRef = FirebaseDatabase.getInstance().getReference("users").child(childUid);

        totalUsageText = findViewById(R.id.textView_total_usage);
        dailyLimitInput = findViewById(R.id.editText_daily_limit);
        downtimeStartInput = findViewById(R.id.editText_downtime_start);
        downtimeEndInput = findViewById(R.id.editText_downtime_end);
        parentPinInput = findViewById(R.id.editText_parent_pin);
        downtimeSwitch = findViewById(R.id.switch_downtime);
        uninstallSwitch = findViewById(R.id.switch_uninstall_protect);
        networkLockSwitch = findViewById(R.id.switch_network_lock);
        panelLockSwitch = findViewById(R.id.switch_panel_lock);
        Button saveBtn = findViewById(R.id.button_save_screen_time);

        // Panel lock applies instantly, no Save button needed.
        panelLockSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (panelLockFromServer) return;
            childRef.child("panel_lock").setValue(checked);
            Toast.makeText(this, checked ? "Panel lock ON bheja gaya" : "Panel lock OFF bheja gaya",
                    Toast.LENGTH_SHORT).show();
        });

        RecyclerView rv = findViewById(R.id.recyclerView_app_usage);
        rv.setLayoutManager(new LinearLayoutManager(this));
        usageAdapter = new AppUsageAdapter(usageList, this::promptAppLimitDialog);
        rv.setAdapter(usageAdapter);

        saveBtn.setOnClickListener(v -> saveRules());
        listenData();
    }

    private void listenData() {
        childRef.child("data").child("daily_screen_time").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Long mins = snapshot.getValue(Long.class);
                totalUsageText.setText("Today's Screen Time: " + (mins != null ? mins : 0) + " min");
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        childRef.child("screen_time_rules").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                ScreenTimeRule rule = snapshot.getValue(ScreenTimeRule.class);
                if (rule != null) {
                    dailyLimitInput.setText(String.valueOf(rule.dailyLimitMinutes));
                    downtimeSwitch.setChecked(rule.downtimeEnabled);
                    downtimeStartInput.setText(rule.downtimeStart != null ? rule.downtimeStart : "22:00");
                    downtimeEndInput.setText(rule.downtimeEnd != null ? rule.downtimeEnd : "06:30");
                    uninstallSwitch.setChecked(rule.uninstallProtection);
                    networkLockSwitch.setChecked(rule.networkLockEnabled);
                    currentRemoteLock = rule.remoteLockNow;
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        childRef.child("panel_lock").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                panelLockFromServer = true;
                panelLockSwitch.setChecked(Boolean.TRUE.equals(snapshot.getValue(Boolean.class)));
                panelLockFromServer = false;
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        childRef.child("parent_pin").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                String pin = snapshot.getValue(String.class);
                if (pin != null) parentPinInput.setText(pin);
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        childRef.child("data").child("app_usage").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                usageList.clear();
                for (DataSnapshot item : snapshot.getChildren()) {
                    AppUsageEntry entry = item.getValue(AppUsageEntry.class);
                    if (entry != null) usageList.add(entry);
                }
                usageList.sort((a, b) -> Long.compare(b.usageMinutes, a.usageMinutes));
                usageAdapter.notifyDataSetChanged();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void saveRules() {
        long dailyLimit = 0L;
        try {
            String raw = dailyLimitInput.getText().toString().trim();
            if (!raw.isEmpty()) dailyLimit = Long.parseLong(raw);
        } catch (NumberFormatException ignored) {}

        String start = downtimeStartInput.getText().toString().trim();
        String end = downtimeEndInput.getText().toString().trim();
        if (start.isEmpty()) start = "22:00";
        if (end.isEmpty()) end = "06:30";

        ScreenTimeRule rule = new ScreenTimeRule(
                dailyLimit,
                downtimeSwitch.isChecked(),
                start,
                end,
                currentRemoteLock,
                uninstallSwitch.isChecked(),
                networkLockSwitch.isChecked()
        );
        childRef.child("screen_time_rules").setValue(rule);

        String pin = parentPinInput.getText().toString().trim();
        if (!pin.isEmpty()) {
            if (pin.length() < 4 || pin.equals("1234") || pin.equals("0000")) {
                Toast.makeText(this, "PIN kam se kam 4 ank ka rakho, 1234/0000 nahi chalega", Toast.LENGTH_LONG).show();
                return;
            }
            childRef.child("parent_pin").setValue(pin);
        }
        Toast.makeText(this, "Screen time rules saved", Toast.LENGTH_SHORT).show();
    }

    private void promptAppLimitDialog(AppUsageEntry entry) {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint("Daily minutes (0 = no limit)");
        if (entry.limitMinutes > 0) input.setText(String.valueOf(entry.limitMinutes));

        new AlertDialog.Builder(this)
                .setTitle("Limit for " + entry.appName)
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    long mins = 0L;
                    try {
                        String val = input.getText().toString().trim();
                        if (!val.isEmpty()) mins = Long.parseLong(val);
                    } catch (NumberFormatException ignored) {}
                    String key = entry.packageName.replace(".", "_");
                    childRef.child("app_limits").child(key).setValue(mins);
                    childRef.child("data").child("app_usage").child(key).child("limitMinutes").setValue(mins);
                    Toast.makeText(this, "Limit updated", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}

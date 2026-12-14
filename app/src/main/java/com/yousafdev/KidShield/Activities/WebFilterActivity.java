package com.yousafdev.KidShield.Activities;

import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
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
import com.yousafdev.KidShield.Adapters.SimpleRowAdapter;
import com.yousafdev.KidShield.Models.BrowsingEntry;
import com.yousafdev.KidShield.R;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class WebFilterActivity extends AppCompatActivity {

    private DatabaseReference childRef;
    private SwitchMaterial filterSwitch, adultSwitch, whitelistSwitch;
    private EditText domainInput;

    private final List<SimpleRowAdapter.RowItem> ruleRows = new ArrayList<>();
    private final List<SimpleRowAdapter.RowItem> historyRows = new ArrayList<>();
    private SimpleRowAdapter ruleAdapter, historyAdapter;
    private boolean updatingSwitches = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_web_filter);

        String childUid = getIntent().getStringExtra("CHILD_UID");
        if (childUid == null) {
            finish();
            return;
        }
        childRef = FirebaseDatabase.getInstance().getReference("users").child(childUid);

        filterSwitch = findViewById(R.id.switch_web_filter);
        adultSwitch = findViewById(R.id.switch_adult_filter);
        whitelistSwitch = findViewById(R.id.switch_whitelist_only);
        domainInput = findViewById(R.id.editText_domain);
        Button blockBtn = findViewById(R.id.button_block_domain);
        Button allowBtn = findViewById(R.id.button_allow_domain);

        RecyclerView rvRules = findViewById(R.id.recyclerView_web_rules);
        rvRules.setLayoutManager(new LinearLayoutManager(this));
        ruleAdapter = new SimpleRowAdapter(ruleRows, item -> {
            String path = item.id.startsWith("B:") ? "blocked_domains" : "allowed_domains";
            String key = item.id.substring(2);
            childRef.child("web_filter").child(path).child(key).removeValue();
            Toast.makeText(this, "Rule removed", Toast.LENGTH_SHORT).show();
        });
        rvRules.setAdapter(ruleAdapter);

        RecyclerView rvHistory = findViewById(R.id.recyclerView_browsing_history);
        rvHistory.setLayoutManager(new LinearLayoutManager(this));
        historyAdapter = new SimpleRowAdapter(historyRows, null);
        rvHistory.setAdapter(historyAdapter);

        filterSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!updatingSwitches) childRef.child("web_filter").child("enabled").setValue(checked);
        });
        adultSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!updatingSwitches) childRef.child("web_filter").child("adultFilterEnabled").setValue(checked);
        });
        whitelistSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (!updatingSwitches) childRef.child("web_filter").child("whitelistOnly").setValue(checked);
        });

        blockBtn.setOnClickListener(v -> addDomain("blocked_domains"));
        allowBtn.setOnClickListener(v -> addDomain("allowed_domains"));

        listenData();
    }

    private void addDomain(String node) {
        String domain = domainInput.getText().toString().trim().toLowerCase(Locale.ROOT);
        if (domain.isEmpty()) return;
        String key = domain.replace(".", "_");
        childRef.child("web_filter").child(node).child(key).setValue(domain);
        domainInput.setText("");
    }

    private void listenData() {
        childRef.child("web_filter").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                updatingSwitches = true;
                filterSwitch.setChecked(Boolean.TRUE.equals(snapshot.child("enabled").getValue(Boolean.class)));
                Boolean adult = snapshot.child("adultFilterEnabled").getValue(Boolean.class);
                adultSwitch.setChecked(adult == null || adult);
                whitelistSwitch.setChecked(Boolean.TRUE.equals(snapshot.child("whitelistOnly").getValue(Boolean.class)));
                updatingSwitches = false;

                ruleRows.clear();
                for (DataSnapshot d : snapshot.child("blocked_domains").getChildren()) {
                    String val = d.getValue(String.class);
                    if (val != null) {
                        ruleRows.add(new SimpleRowAdapter.RowItem("B:" + d.getKey(), "BLOCKED: " + val, "Tap to remove"));
                    }
                }
                for (DataSnapshot d : snapshot.child("allowed_domains").getChildren()) {
                    String val = d.getValue(String.class);
                    if (val != null) {
                        ruleRows.add(new SimpleRowAdapter.RowItem("A:" + d.getKey(), "ALLOWED: " + val, "Tap to remove"));
                    }
                }
                ruleAdapter.notifyDataSetChanged();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        childRef.child("data").child("browsing_history").limitToLast(40).addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                historyRows.clear();
                SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
                for (DataSnapshot item : snapshot.getChildren()) {
                    BrowsingEntry entry = item.getValue(BrowsingEntry.class);
                    if (entry != null) {
                        String status = entry.blocked ? "[BLOCKED] " : "[Visited] ";
                        historyRows.add(new SimpleRowAdapter.RowItem(
                                item.getKey(),
                                status + entry.domain,
                                fmt.format(new Date(entry.timestamp))
                        ));
                    }
                }
                Collections.reverse(historyRows);
                historyAdapter.notifyDataSetChanged();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }
}

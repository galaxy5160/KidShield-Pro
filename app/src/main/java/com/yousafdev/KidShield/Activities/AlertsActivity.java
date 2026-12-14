package com.yousafdev.KidShield.Activities;

import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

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
import com.yousafdev.KidShield.Models.AlertEntry;
import com.yousafdev.KidShield.Models.NotificationEntry;
import com.yousafdev.KidShield.R;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class AlertsActivity extends AppCompatActivity {

    private DatabaseReference childRef;
    private EditText keywordInput;
    private TextView keywordsView;
    private final List<SimpleRowAdapter.RowItem> alertRows = new ArrayList<>();
    private final List<SimpleRowAdapter.RowItem> notifRows = new ArrayList<>();
    private SimpleRowAdapter alertAdapter, notifAdapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_alerts);

        String childUid = getIntent().getStringExtra("CHILD_UID");
        if (childUid == null) {
            finish();
            return;
        }
        childRef = FirebaseDatabase.getInstance().getReference("users").child(childUid);

        keywordInput = findViewById(R.id.editText_keyword);
        keywordsView = findViewById(R.id.textView_keywords);
        Button addKwBtn = findViewById(R.id.button_add_keyword);

        RecyclerView rvAlerts = findViewById(R.id.recyclerView_alerts);
        rvAlerts.setLayoutManager(new LinearLayoutManager(this));
        alertAdapter = new SimpleRowAdapter(alertRows, null);
        rvAlerts.setAdapter(alertAdapter);

        RecyclerView rvNotifs = findViewById(R.id.recyclerView_notifications);
        rvNotifs.setLayoutManager(new LinearLayoutManager(this));
        notifAdapter = new SimpleRowAdapter(notifRows, null);
        rvNotifs.setAdapter(notifAdapter);

        addKwBtn.setOnClickListener(v -> {
            String kw = keywordInput.getText().toString().trim().toLowerCase(Locale.ROOT);
            if (!kw.isEmpty()) {
                childRef.child("alert_keywords").child(kw.replace(".", "_")).setValue(kw);
                keywordInput.setText("");
            }
        });

        listenData();
    }

    private void listenData() {
        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());

        childRef.child("alert_keywords").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                List<String> list = new ArrayList<>();
                for (DataSnapshot d : snapshot.getChildren()) {
                    String kw = d.getValue(String.class);
                    if (kw != null) list.add(kw);
                }
                keywordsView.setText(list.isEmpty()
                        ? "Watchlist Keywords: default safety list"
                        : "Watchlist Keywords: " + String.join(", ", list));
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        childRef.child("alerts").limitToLast(40).addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                alertRows.clear();
                for (DataSnapshot d : snapshot.getChildren()) {
                    AlertEntry entry = d.getValue(AlertEntry.class);
                    if (entry != null) {
                        alertRows.add(new SimpleRowAdapter.RowItem(
                                d.getKey(),
                                "[" + (entry.severity != null ? entry.severity : "ALERT") + "] " + entry.title,
                                entry.message + " • " + fmt.format(new Date(entry.timestamp))
                        ));
                    }
                }
                Collections.reverse(alertRows);
                alertAdapter.notifyDataSetChanged();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        childRef.child("data").child("notifications").limitToLast(40).addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                notifRows.clear();
                for (DataSnapshot d : snapshot.getChildren()) {
                    NotificationEntry entry = d.getValue(NotificationEntry.class);
                    if (entry != null) {
                        String prefix = entry.flagged ? "[FLAGGED] " : "";
                        notifRows.add(new SimpleRowAdapter.RowItem(
                                d.getKey(),
                                prefix + entry.appName + ": " + entry.title,
                                entry.text + " • " + fmt.format(new Date(entry.timestamp))
                        ));
                    }
                }
                Collections.reverse(notifRows);
                notifAdapter.notifyDataSetChanged();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }
}

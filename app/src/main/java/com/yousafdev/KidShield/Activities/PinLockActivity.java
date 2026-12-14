package com.yousafdev.KidShield.Activities;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.yousafdev.KidShield.R;
import com.yousafdev.KidShield.Utils.KidPrefs;

public class PinLockActivity extends AppCompatActivity {

    public static final String EXTRA_LOCK_REASON = "lock_reason";
    private TextView reasonView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pin_lock);

        reasonView = findViewById(R.id.textView_pin_reason);
        EditText pinInput = findViewById(R.id.editText_pin);
        Button verifyBtn = findViewById(R.id.button_verify_pin);
        Button homeBtn = findViewById(R.id.button_go_home);

        applyReason(getIntent());

        verifyBtn.setOnClickListener(v -> {
            long lockedUntil = KidPrefs.pinLockedUntil(this);
            if (lockedUntil > 0) {
                long mins = Math.max(1, (lockedUntil - System.currentTimeMillis()) / 60_000L);
                Toast.makeText(this, "Bahut galat PIN. " + mins + " minute baad try karo.", Toast.LENGTH_LONG).show();
                pinInput.setText("");
                return;
            }
            String entered = pinInput.getText().toString().trim();
            if (!KidPrefs.isPinSet(this)) {
                Toast.makeText(this, "Parent PIN abhi set nahi hai. Parent app se PIN set karo.", Toast.LENGTH_LONG).show();
                pinInput.setText("");
                return;
            }
            if (entered.equals(KidPrefs.getParentPin(this))) {
                KidPrefs.clearPinFailures(this);
                KidPrefs.grantTemporaryPinBypass(this, 60_000L);
                Toast.makeText(this, "Unlocked for 60 seconds", Toast.LENGTH_SHORT).show();
                finish();
            } else {
                boolean locked = KidPrefs.recordPinFailure(this);
                if (locked) {
                    com.yousafdev.KidShield.Utils.AlertReporter.sendAlert(
                            "TAMPER", "Parent PIN Brute-Force Blocked",
                            "5 wrong Parent PIN attempts. PIN entry locked for 5 minutes.", "HIGH");
                    Toast.makeText(this, "5 galat PIN. 5 minute ke liye lock.", Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, "Incorrect Parent PIN", Toast.LENGTH_SHORT).show();
                }
                pinInput.setText("");
            }
        });

        homeBtn.setOnClickListener(v -> goHome());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        applyReason(intent);
    }

    private void applyReason(Intent intent) {
        if (intent != null && reasonView != null) {
            String reason = intent.getStringExtra(EXTRA_LOCK_REASON);
            if (reason != null && !reason.isEmpty()) {
                reasonView.setText(reason);
            }
        }
    }

    private void goHome() {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_HOME);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
        finish();
    }

    @Override
    public void onBackPressed() {
        super.onBackPressed();
        goHome();
    }
}

package com.yousafdev.KidShield.Activities;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.yousafdev.KidShield.R;
import com.yousafdev.KidShield.Utils.KidPrefs;

public class PinLockActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pin_lock);

        EditText pinInput = findViewById(R.id.editText_pin);
        Button verifyBtn = findViewById(R.id.button_verify_pin);
        Button homeBtn = findViewById(R.id.button_go_home);

        verifyBtn.setOnClickListener(v -> {
            String entered = pinInput.getText().toString().trim();
            if (entered.equals(KidPrefs.getParentPin(this))) {
                // Temporarily allow settings change for 30s
                KidPrefs.setUninstallProtectionEnabled(this, false);
                Toast.makeText(this, "Unlocked temporarily", Toast.LENGTH_SHORT).show();
                finish();
            } else {
                Toast.makeText(this, "Incorrect Parent PIN", Toast.LENGTH_SHORT).show();
                pinInput.setText("");
            }
        });

        homeBtn.setOnClickListener(v -> goHome());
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

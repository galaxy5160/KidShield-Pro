package com.yousafdev.KidShield.Activities;

import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.yousafdev.KidShield.R;

public class BlockedScreenActivity extends AppCompatActivity {

    public static final String EXTRA_BLOCK_TITLE = "block_title";
    public static final String EXTRA_BLOCK_REASON = "block_reason";

    private TextView titleView, messageView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_blocked_screen);
        titleView = findViewById(R.id.textView_blocked_title);
        messageView = findViewById(R.id.textView_blocked_message);
        applyExtras(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        applyExtras(intent);
    }

    private void applyExtras(Intent intent) {
        if (intent == null) return;
        String title = intent.getStringExtra(EXTRA_BLOCK_TITLE);
        String reason = intent.getStringExtra(EXTRA_BLOCK_REASON);
        if (title != null && !title.isEmpty()) {
            titleView.setText(title);
        }
        if (reason != null && !reason.isEmpty()) {
            messageView.setText(reason);
        }
    }

    @Override
    public void onBackPressed() {
        super.onBackPressed();
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_HOME);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
    }
}

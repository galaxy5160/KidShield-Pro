package com.yousafdev.KidShield.Activities;

import android.content.Context;
import android.content.Intent;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.yousafdev.KidShield.R;

/**
 * Child home screen. If the Quick Settings panel is ever disabled in
 * Device Owner mode, brightness and torch must still be reachable —
 * they live here instead.
 */
public class ChildDashboardActivity extends AppCompatActivity {

    private boolean torchOn = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_child_dashboard);

        SeekBar brightness = findViewById(R.id.seekBar_brightness);
        TextView hint = findViewById(R.id.textView_brightness_hint);
        Button autoBtn = findViewById(R.id.button_auto_brightness);
        Button torchBtn = findViewById(R.id.button_torch);

        try {
            int current = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS);
            brightness.setProgress(Math.max(0, Math.min(254, current - 1)));
        } catch (Settings.SettingNotFoundException ignored) {}

        if (!Settings.System.canWrite(this)) {
            hint.setText("Brightness ke liye ek baar permission do: slider chhuo, phir Allow karo.");
        }

        brightness.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (!ensureWriteSettings()) return;
                Settings.System.putInt(getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                Settings.System.putInt(getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS, progress + 1);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });

        autoBtn.setOnClickListener(v -> {
            if (!ensureWriteSettings()) return;
            Settings.System.putInt(getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
            Toast.makeText(this, "Auto brightness on", Toast.LENGTH_SHORT).show();
        });

        torchBtn.setOnClickListener(v -> toggleTorch());
    }

    private boolean ensureWriteSettings() {
        if (Settings.System.canWrite(this)) return true;
        Intent intent = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:" + getPackageName()));
        startActivity(intent);
        Toast.makeText(this, "KidShield ko Allow karo, phir wapas aao", Toast.LENGTH_LONG).show();
        return false;
    }

    private void toggleTorch() {
        try {
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return;
            for (String id : cm.getCameraIdList()) {
                Boolean flash = cm.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (Boolean.TRUE.equals(flash)) {
                    torchOn = !torchOn;
                    cm.setTorchMode(id, torchOn);
                    return;
                }
            }
            Toast.makeText(this, "Torch nahi mila", Toast.LENGTH_SHORT).show();
        } catch (CameraAccessException e) {
            Toast.makeText(this, "Torch chal nahi paya", Toast.LENGTH_SHORT).show();
        }
    }
}

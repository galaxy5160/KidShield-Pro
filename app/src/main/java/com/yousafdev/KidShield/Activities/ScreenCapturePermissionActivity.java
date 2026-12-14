package com.yousafdev.KidShield.Activities;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.yousafdev.KidShield.Services.RemoteStreamService;

public class ScreenCapturePermissionActivity extends AppCompatActivity {

    public static Intent cachedProjectionData = null;
    public static int cachedProjectionResultCode = Activity.RESULT_CANCELED;

    private final ActivityResultLauncher<Intent> projectionLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    cachedProjectionResultCode = result.getResultCode();
                    cachedProjectionData = result.getData();

                    Intent svc = new Intent(this, RemoteStreamService.class);
                    svc.putExtra(RemoteStreamService.EXTRA_MODE, RemoteStreamService.MODE_SCREEN);
                    svc.putExtra(RemoteStreamService.EXTRA_PROJECTION_CODE, cachedProjectionResultCode);
                    svc.putExtra(RemoteStreamService.EXTRA_PROJECTION_DATA, cachedProjectionData);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        startForegroundService(svc);
                    } else {
                        startService(svc);
                    }
                }
                finish();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (mpm != null) {
            projectionLauncher.launch(mpm.createScreenCaptureIntent());
        } else {
            finish();
        }
    }
}

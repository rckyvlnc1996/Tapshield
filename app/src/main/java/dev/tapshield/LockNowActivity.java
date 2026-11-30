package dev.tapshield;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;

/**
 * Invisible screen opened by the Quick Settings tile. Being a visible activity lets it start
 * the foreground service on new Android versions; it asks the service to lock, then closes.
 */
public class LockNowActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Settings.canDrawOverlays(this)) {
            LockService.send(this, LockService.ACTION_LOCK);
        } else {
            startActivity(new Intent(this, MainActivity.class));
        }
        finish();
    }
}

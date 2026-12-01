package dev.tapshield;

import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.Set;

/**
 * Keeps a small floating lock button on screen. Tapping it covers the screen with a window
 * that swallows every touch, so the app underneath keeps running but can't be pressed by accident.
 */
public class LockService extends Service implements SensorEventListener {
    static final String ACTION_START = "dev.tapshield.START";
    static final String ACTION_LOCK = "dev.tapshield.LOCK";
    static final String ACTION_REFRESH = "dev.tapshield.REFRESH";
    static final String ACTION_STOP = "dev.tapshield.STOP";

    static volatile boolean running;

    private static final int NOTIF_ID = 1;
    private static final long TAP_WINDOW_MS = 450, HOLD_MS = 1500, HINT_MS = 2500;

    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private Prefs prefs;

    private ImageView bubble;
    private WindowManager.LayoutParams bubbleLp;
    private boolean bubbleShown;

    private FrameLayout shield;
    private WindowManager.LayoutParams shieldLp;
    private TextView hint;
    private boolean locked;

    private SensorManager sensors;
    private Sensor proximity;
    private boolean near;

    private int taps;
    private long lastTap;
    private String lastForeground;

    static void send(Context c, String action) {
        Intent i = new Intent(c, LockService.class).setAction(action);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        prefs = new Prefs(this);
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        proximity = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        goForeground();
        running = true;
        buildBubble();
        buildShield();
        applySettings();
        h.post(watcher);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        goForeground();
        String a = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(a)) {
            stopSelf();
        } else if (ACTION_LOCK.equals(a)) {
            // Small delay so the Quick Settings panel / our own screen can close first.
            h.postDelayed(this::lock, 350);
        } else if (ACTION_REFRESH.equals(a)) {
            applySettings();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        h.removeCallbacksAndMessages(null);
        if (sensors != null) sensors.unregisterListener(this);
        unlock();
        hideBubble();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    // ---------------------------------------------------------------- notification

    private void goForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(
                    "lock", "Lock button", NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(this, "lock");
        } else {
            b = new Notification.Builder(this);
        }
        int f = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), f);
        PendingIntent lock = PendingIntent.getService(this, 1,
                new Intent(this, LockService.class).setAction(ACTION_LOCK), f);
        PendingIntent stop = PendingIntent.getService(this, 2,
                new Intent(this, LockService.class).setAction(ACTION_STOP), f);
        Notification n = b.setSmallIcon(R.drawable.ic_lock)
                .setContentTitle("TapShield is ready")
                .setContentText("Tap the floating lock to block touches")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Lock now", lock).build())
                .addAction(new Notification.Action.Builder(null, "Turn off", stop).build())
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    // ---------------------------------------------------------------- windows

    private int overlayType() {
        return Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    private void buildBubble() {
        bubble = new ImageView(this);
        bubble.setImageResource(R.drawable.ic_lock);
        int pad = dp(13);
        bubble.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xE6121316);
        bg.setStroke(dp(2), MainActivity.ACCENT);
        bubble.setColorFilter(MainActivity.ACCENT);
        bubble.setBackground(bg);
        bubble.setContentDescription("Lock touch");

        bubbleLp = new WindowManager.LayoutParams(dp(52), dp(52), overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        bubbleLp.gravity = Gravity.TOP | Gravity.START;
        bubbleLp.x = prefs.bubbleX();
        bubbleLp.y = prefs.bubbleY();

        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        bubble.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startX, startY;
            boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX(); downY = e.getRawY();
                        startX = bubbleLp.x; startY = bubbleLp.y;
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (!dragging && Math.hypot(dx, dy) > slop) dragging = true;
                        if (dragging) {
                            bubbleLp.x = startX + (int) dx;
                            bubbleLp.y = startY + (int) dy;
                            if (bubbleShown) wm.updateViewLayout(bubble, bubbleLp);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (dragging) prefs.putBubble(bubbleLp.x, bubbleLp.y);
                        else lock();
                        return true;
                }
                return false;
            }
        });
    }

    private void showBubble() {
        if (bubbleShown || locked) return;
        try {
            wm.addView(bubble, bubbleLp);
            bubbleShown = true;
        } catch (RuntimeException e) {
            // Overlay permission was taken away.
            stopSelf();
        }
    }

    private void hideBubble() {
        if (!bubbleShown) return;
        try { wm.removeView(bubble); } catch (RuntimeException ignored) { }
        bubbleShown = false;
    }

    private void buildShield() {
        shield = new FrameLayout(this);
        shield.setFocusableInTouchMode(true);

        hint = new TextView(this);
        hint.setTextColor(MainActivity.INK);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(dp(24), dp(14), dp(24), dp(14));
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(28));
        pill.setColor(0xAA000000);
        hint.setBackground(pill);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        shield.addView(hint, hlp);

        shield.setOnTouchListener((v, e) -> {
            onShieldTouch(e);
            return true; // swallow every touch
        });
        shield.setOnKeyListener((v, code, e) ->
                // Block Back; let volume and everything else through.
                code == KeyEvent.KEYCODE_BACK);

        shieldLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN,
                PixelFormat.TRANSLUCENT);
        shieldLp.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= 28) {
            shieldLp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
    }

    private void styleShield() {
        String look = prefs.look();
        int color;
        float brightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        if (near) {
            color = Color.BLACK;
            brightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF;
        } else {
            if (Prefs.LOOK_BLACK.equals(look)) color = Color.BLACK;
            else if (Prefs.LOOK_DIM.equals(look)) color = 0xB3000000;
            else color = 0x01000000; // see-through, but still catches touches
            if (prefs.dimBrightness()) brightness = 0.02f;
        }
        shield.setBackgroundColor(color);
        shieldLp.screenBrightness = brightness;
        if (prefs.keepScreenOn()) {
            shieldLp.flags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        } else {
            shieldLp.flags &= ~WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        }
        if (locked) {
            try { wm.updateViewLayout(shield, shieldLp); } catch (RuntimeException ignored) { }
        }
    }

    // ---------------------------------------------------------------- lock / unlock

    private void lock() {
        if (locked || !running) return;
        hideBubble();
        styleShield();
        try {
            wm.addView(shield, shieldLp);
        } catch (RuntimeException e) {
            updateBubbleVisibility();
            return;
        }
        locked = true;
        taps = 0;
        shield.requestFocus();
        hideSystemBars();
        flashHint(unlockHint());
    }

    private void unlock() {
        if (!locked) return;
        h.removeCallbacks(holdDone);
        h.removeCallbacks(hideHint);
        try { wm.removeView(shield); } catch (RuntimeException ignored) { }
        locked = false;
        updateBubbleVisibility();
    }

    /** Hides the status bar and navigation bar so the whole screen is black. */
    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = shield.getWindowInsetsController();
            if (c != null) {
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            }
        }
        shield.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private String unlockHint() {
        switch (prefs.unlock()) {
            case Prefs.UNLOCK_TRIPLE: return "Triple-tap to unlock";
            case Prefs.UNLOCK_HOLD: return "Hold anywhere to unlock";
            default: return "Double-tap to unlock";
        }
    }

    private final Runnable hideHint = () -> hint.setVisibility(View.INVISIBLE);
    private final Runnable holdDone = this::unlock;

    private void flashHint(String text) {
        if (near) return;
        hint.setText(text);
        hint.setVisibility(View.VISIBLE);
        h.removeCallbacks(hideHint);
        h.postDelayed(hideHint, HINT_MS);
    }

    private void onShieldTouch(MotionEvent e) {
        if (near) return; // in a pocket: ignore everything
        String mode = prefs.unlock();
        int action = e.getActionMasked();
        if (Prefs.UNLOCK_HOLD.equals(mode)) {
            if (action == MotionEvent.ACTION_DOWN) {
                hint.setText("Keep holding");
                hint.setVisibility(View.VISIBLE);
                h.removeCallbacks(hideHint);
                h.postDelayed(holdDone, HOLD_MS);
            } else if (action == MotionEvent.ACTION_POINTER_DOWN
                    || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                // A second finger or letting go cancels the hold.
                h.removeCallbacks(holdDone);
                flashHint(unlockHint());
            }
            return;
        }
        if (action != MotionEvent.ACTION_DOWN) return;
        long now = SystemClock.uptimeMillis();
        taps = (now - lastTap <= TAP_WINDOW_MS) ? taps + 1 : 1;
        lastTap = now;
        int needed = Prefs.UNLOCK_TRIPLE.equals(mode) ? 3 : 2;
        if (taps >= needed) unlock(); else flashHint(unlockHint());
    }

    // ---------------------------------------------------------------- settings & sensors

    private void applySettings() {
        if (sensors != null) sensors.unregisterListener(this);
        near = false;
        if (prefs.pocket() && proximity != null) {
            sensors.registerListener(this, proximity, SensorManager.SENSOR_DELAY_NORMAL);
        }
        styleShield();
        lastForeground = null;
        updateBubbleVisibility();
    }

    @Override
    public void onSensorChanged(SensorEvent ev) {
        boolean nowNear = ev.values[0] < Math.min(5f, ev.sensor.getMaximumRange());
        if (nowNear == near) return;
        near = nowNear;
        if (near && !locked && bubbleShown) lock(); // auto-lock when put in a pocket
        styleShield();
        if (near) {
            hint.setVisibility(View.INVISIBLE);
            h.removeCallbacks(holdDone);
        } else if (locked) {
            flashHint(unlockHint());
        }
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) { }

    // ---------------------------------------------------------------- watcher

    /** Runs every second: unlocks for incoming calls and shows the button only in chosen apps. */
    private final Runnable watcher = new Runnable() {
        @Override
        public void run() {
            if (locked && prefs.unlockOnCall()) {
                AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                int m = am.getMode();
                if (m == AudioManager.MODE_RINGTONE || m == AudioManager.MODE_IN_CALL) unlock();
            }
            if (locked) hideSystemBars(); // hide again if a swipe brought the bars back
            else updateBubbleVisibility();
            h.postDelayed(this, 1000);
        }
    };

    private void updateBubbleVisibility() {
        if (locked) return;
        if (!Prefs.SHOW_APPS.equals(prefs.show()) || !hasUsageAccess(this)) {
            showBubble();
            return;
        }
        String fg = foregroundApp();
        if (fg != null) lastForeground = fg;
        Set<String> apps = prefs.apps();
        if (lastForeground != null && apps.contains(lastForeground)) showBubble(); else hideBubble();
    }

    private String foregroundApp() {
        UsageStatsManager usm = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
        long now = System.currentTimeMillis();
        UsageEvents events = usm.queryEvents(now - 10_000, now);
        UsageEvents.Event ev = new UsageEvents.Event();
        String last = null;
        while (events.hasNextEvent()) {
            events.getNextEvent(ev);
            if (ev.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) last = ev.getPackageName();
        }
        return last;
    }

    static boolean hasUsageAccess(Context c) {
        AppOpsManager ops = (AppOpsManager) c.getSystemService(APP_OPS_SERVICE);
        int mode = Build.VERSION.SDK_INT >= 29
                ? ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName())
                : ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }
}

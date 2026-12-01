package dev.tapshield;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** Settings screen. Built in code so the whole app stays a handful of files. */
public class MainActivity extends Activity {
    private Prefs prefs;
    private LinearLayout root;
    private Button overlayBtn, serviceBtn, usageBtn, appsBtn;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshButtons();
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    private void buildUi() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(20), dp(20), dp(40));
        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        sv.setClipToPadding(false);
        // Android 15+ draws apps edge to edge: keep the content clear of the status and nav bars.
        sv.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        setContentView(sv);

        TextView title = text("TapShield", 26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);
        root.addView(text("Block accidental touches while a game or video keeps running. "
                + "Tap the floating lock to cover the screen; unlock it the way you choose below.", 14));

        header("Get started");
        overlayBtn = button("", v -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        serviceBtn = button("", v -> toggleService());
        button("Lock now (test it here)", v -> {
            if (!Settings.canDrawOverlays(this)) { toast("Allow 'Display over other apps' first"); return; }
            LockService.send(this, LockService.ACTION_LOCK);
        });
        root.addView(text("Tip: add the \"Lock touch\" tile to Quick Settings to lock from any app.", 13));

        header("How to unlock");
        radio("unlock", prefs.unlock(),
                new String[]{Prefs.UNLOCK_DOUBLE, Prefs.UNLOCK_TRIPLE, Prefs.UNLOCK_HOLD},
                new String[]{"Double-tap", "Triple-tap", "Hold for 1.5 seconds"});

        header("Lock screen look");
        radio("look", prefs.look(),
                new String[]{Prefs.LOOK_BLACK, Prefs.LOOK_DIM, Prefs.LOOK_CLEAR},
                new String[]{"Black (saves the most battery)", "Dimmed (app still faintly visible)",
                        "See-through (watch the app, touches still blocked)"});
        toggle("Lower brightness while locked", prefs.dimBrightness(), (c, on) -> save("dimBrightness", on));
        toggle("Keep screen on while locked", prefs.keepScreenOn(), (c, on) -> save("keepScreenOn", on));
        toggle("Pocket mode: lock and go fully black when the phone is covered",
                prefs.pocket(), (c, on) -> save("pocket", on));
        toggle("Unlock automatically for incoming calls", prefs.unlockOnCall(),
                (c, on) -> save("unlockOnCall", on));

        header("When to show the floating lock");
        radio("show", prefs.show(),
                new String[]{Prefs.SHOW_ALWAYS, Prefs.SHOW_APPS},
                new String[]{"Always", "Only in apps I choose"});
        usageBtn = button("", v -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        appsBtn = button("", v -> pickApps());

        refreshButtons();
    }

    private void refreshButtons() {
        if (overlayBtn == null) return;
        boolean overlay = Settings.canDrawOverlays(this);
        overlayBtn.setText(overlay ? "✓ Display over other apps: allowed"
                : "1. Allow 'Display over other apps'");
        overlayBtn.setEnabled(!overlay);
        serviceBtn.setText(LockService.running ? "Turn off floating lock" : "2. Turn on floating lock");
        serviceBtn.setEnabled(overlay);
        boolean apps = Prefs.SHOW_APPS.equals(prefs.show());
        boolean usage = LockService.hasUsageAccess(this);
        usageBtn.setVisibility(apps ? View.VISIBLE : View.GONE);
        usageBtn.setText(usage ? "✓ Usage access: allowed" : "Allow usage access (to detect the open app)");
        usageBtn.setEnabled(!usage);
        appsBtn.setVisibility(apps ? View.VISIBLE : View.GONE);
        appsBtn.setText("Choose apps (" + prefs.apps().size() + " selected)");
    }

    private void toggleService() {
        if (LockService.running) {
            stopService(new Intent(this, LockService.class));
            LockService.running = false;
        } else {
            LockService.send(this, LockService.ACTION_START);
            LockService.running = true;
        }
        refreshButtons();
    }

    private void pickApps() {
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> found = pm.queryIntentActivities(launcher, 0);
        List<String[]> items = new ArrayList<>(); // {label, package}
        Set<String> seen = new java.util.HashSet<>();
        for (ResolveInfo ri : found) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            items.add(new String[]{ri.loadLabel(pm).toString(), pkg});
        }
        Collections.sort(items, (a, c) -> a[0].compareToIgnoreCase(c[0]));

        Set<String> chosen = prefs.apps();
        String[] labels = new String[items.size()];
        boolean[] checked = new boolean[items.size()];
        for (int i = 0; i < items.size(); i++) {
            labels[i] = items.get(i)[0];
            checked[i] = chosen.contains(items.get(i)[1]);
        }
        new AlertDialog.Builder(this)
                .setTitle("Show the lock button in…")
                .setMultiChoiceItems(labels, checked, (d, i, on) -> {
                    if (on) chosen.add(items.get(i)[1]); else chosen.remove(items.get(i)[1]);
                })
                .setPositiveButton("Save", (d, w) -> {
                    prefs.putApps(chosen);
                    refreshService();
                    refreshButtons();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ---------------------------------------------------------------- helpers

    private void save(String key, boolean v) { prefs.put(key, v); refreshService(); }

    private void refreshService() {
        if (LockService.running) LockService.send(this, LockService.ACTION_REFRESH);
    }

    private TextView text(String s, float sp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private void header(String s) {
        TextView t = text(s, 18);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(22), 0, dp(6));
        root.addView(t);
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        root.addView(b);
        return b;
    }

    private void toggle(String label, boolean on, CompoundButton.OnCheckedChangeListener l) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setChecked(on);
        s.setPadding(0, dp(10), 0, dp(10));
        s.setOnCheckedChangeListener(l);
        root.addView(s);
    }

    private void radio(String key, String current, String[] values, String[] labels) {
        RadioGroup g = new RadioGroup(this);
        for (int i = 0; i < values.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setId(View.generateViewId());
            r.setText(labels[i]);
            r.setTag(values[i]);
            g.addView(r);
            if (values[i].equals(current)) r.setChecked(true);
        }
        g.setOnCheckedChangeListener((grp, id) -> {
            prefs.put(key, (String) grp.findViewById(id).getTag());
            refreshService();
            refreshButtons();
        });
        root.addView(g);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}

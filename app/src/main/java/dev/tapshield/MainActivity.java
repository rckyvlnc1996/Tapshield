package dev.tapshield;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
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
    private Button overlayBtn, serviceBtn, appsBtn;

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

    // One accent, one surface, two text greys. Everything on screen is built from these.
    static final int BG = 0xFF121316, CARD = 0xFF1C1D22, LINE = 0xFF2A2B31;
    static final int INK = 0xFFF2F1EE, MUTED = 0xFF9C9CA3, ACCENT = 0xFFFFB547, ON_ACCENT = 0xFF1A1407;

    private TextView overlayStatus, usageStatus;
    private View usageRow, appsRow;
    private LinearLayout card;

    private void buildUi() {
        getWindow().getDecorView().setBackgroundColor(BG);
        if (Build.VERSION.SDK_INT < 35) {
            getWindow().setStatusBarColor(BG);
            getWindow().setNavigationBarColor(BG);
        }
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(40));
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

        TextView title = text("TapShield", 28, INK);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        root.addView(title);
        TextView intro = text("Lock the screen against stray touches. "
                + "Whatever is playing keeps playing.", 15, MUTED);
        intro.setPadding(0, dp(6), 0, dp(20));
        root.addView(intro);

        // Setup: the permission is a status row, the service is the main button.
        newCard(null);
        overlayStatus = statusRow("Display over other apps", "Needed to draw the lock",
                v -> disclose("Display over other apps",
                        "TapShield uses this permission to show the floating lock button and to "
                        + "cover the screen so touches are blocked while another app keeps running.\n\n"
                        + "It does not read or record what is on your screen.",
                        new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName()))));
        serviceBtn = primary("", v -> toggleService());
        overlayBtn = secondary("Lock now", v -> {
            if (!Settings.canDrawOverlays(this)) { toast("Allow \u201cDisplay over other apps\u201d first"); return; }
            LockService.send(this, LockService.ACTION_LOCK);
        });
        TextView tip = text("Add the \u201cLock touch\u201d tile to Quick Settings to lock from any app.", 13, MUTED);
        tip.setPadding(0, dp(12), 0, 0);
        card.addView(tip);

        newCard("Unlock with");
        radio("unlock", prefs.unlock(),
                new String[]{Prefs.UNLOCK_DOUBLE, Prefs.UNLOCK_TRIPLE, Prefs.UNLOCK_HOLD},
                new String[]{"Double-tap", "Triple-tap", "Press and hold for 1.5 seconds"});

        newCard("While locked");
        radio("look", prefs.look(),
                new String[]{Prefs.LOOK_BLACK, Prefs.LOOK_DIM, Prefs.LOOK_CLEAR},
                new String[]{"Black screen \u00b7 uses the least battery",
                        "Dimmed \u00b7 the app shows through faintly",
                        "See-through \u00b7 watch normally, touches still blocked"});
        divider();
        toggle("Lower brightness", prefs.dimBrightness(), (c, on) -> save("dimBrightness", on));
        toggle("Keep the screen on", prefs.keepScreenOn(), (c, on) -> save("keepScreenOn", on));
        toggle("Pocket mode \u00b7 lock and go black when covered",
                prefs.pocket(), (c, on) -> save("pocket", on));
        toggle("Unlock for incoming calls", prefs.unlockOnCall(),
                (c, on) -> save("unlockOnCall", on));

        newCard("Show the lock button");
        radio("show", prefs.show(),
                new String[]{Prefs.SHOW_ALWAYS, Prefs.SHOW_APPS},
                new String[]{"Everywhere", "Only in apps I pick"});
        usageStatus = statusRow("Usage access", "Lets TapShield see which app is open",
                v -> disclose("Usage access",
                        "To show the lock button only in the apps you pick, TapShield checks which "
                        + "app is currently open, using Android's app usage data.\n\n"
                        + "This check happens only on your phone. TapShield has no internet access, "
                        + "and app usage data is never stored, collected or shared.",
                        new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        usageRow = (View) usageStatus.getTag();
        appsBtn = secondary("", v -> pickApps());
        appsRow = appsBtn;

        TextView privacy = text("Privacy policy", 13, MUTED);
        privacy.setPaintFlags(privacy.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        privacy.setPadding(dp(4), dp(28), 0, dp(8));
        privacy.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL)));
            } catch (android.content.ActivityNotFoundException e) {
                toast(PRIVACY_URL);
            }
        });
        root.addView(privacy);

        refreshButtons();
    }

    private void refreshButtons() {
        if (serviceBtn == null) return;
        boolean overlay = Settings.canDrawOverlays(this);
        setStatus(overlayStatus, overlay);
        serviceBtn.setText(LockService.running ? "Turn off floating lock" : "Turn on floating lock");
        serviceBtn.setEnabled(overlay);
        serviceBtn.setAlpha(overlay ? 1f : 0.4f);
        boolean apps = Prefs.SHOW_APPS.equals(prefs.show());
        setStatus(usageStatus, LockService.hasUsageAccess(this));
        usageRow.setVisibility(apps ? View.VISIBLE : View.GONE);
        appsRow.setVisibility(apps ? View.VISIBLE : View.GONE);
        int n = prefs.apps().size();
        appsBtn.setText(n == 0 ? "Pick apps" : "Pick apps \u00b7 " + n + " chosen");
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
                .setTitle("Show the lock button in")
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

    private TextView text(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    private GradientDrawable round(int fill, int stroke, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    /** Starts a new rounded section; later rows are added to it. */
    private void newCard(String label) {
        if (label != null) {
            TextView t = text(label.toUpperCase(java.util.Locale.ROOT), 12, MUTED);
            t.setLetterSpacing(0.08f);
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            t.setPadding(dp(4), dp(24), 0, dp(8));
            root.addView(t);
        }
        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(12), dp(16), dp(14));
        card.setBackground(round(CARD, 0, 16));
        root.addView(card);
    }

    private void divider() {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        lp.setMargins(0, dp(8), 0, dp(4));
        card.addView(v, lp);
    }

    /** A titled row whose right side reads "Allowed" or offers an "Allow" button. Returns the status. */
    private TextView statusRow(String title, String sub, View.OnClickListener allow) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(10));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 16, INK));
        texts.addView(text(sub, 13, MUTED));
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView status = text("", 14, ACCENT);
        status.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        status.setPadding(dp(14), dp(8), dp(14), dp(8));
        status.setOnClickListener(allow);
        status.setTag(row);
        row.addView(status);
        card.addView(row);
        return status;
    }

    private void setStatus(TextView status, boolean allowed) {
        status.setText(allowed ? "Allowed" : "Allow");
        status.setTextColor(allowed ? MUTED : ON_ACCENT);
        status.setBackground(allowed ? null : round(ACCENT, 0, 20));
        status.setClickable(!allowed);
    }

    private Button primary(String label, View.OnClickListener l) {
        Button b = baseButton(label, l);
        b.setTextColor(ON_ACCENT);
        b.setBackground(round(ACCENT, 0, 14));
        return b;
    }

    private Button secondary(String label, View.OnClickListener l) {
        Button b = baseButton(label, l);
        b.setTextColor(INK);
        b.setBackground(round(0, LINE, 14));
        return b;
    }

    private Button baseButton(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setStateListAnimator(null);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        lp.topMargin = dp(10);
        card.addView(b, lp);
        return b;
    }

    private void toggle(String label, boolean on, CompoundButton.OnCheckedChangeListener l) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextColor(INK);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        s.setChecked(on);
        s.setPadding(0, dp(12), 0, dp(12));
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(states, new int[]{ACCENT, 0xFFC9C9CE}));
        s.setTrackTintList(new ColorStateList(states, new int[]{0x66FFB547, 0xFF3A3B42}));
        s.setOnCheckedChangeListener(l);
        card.addView(s);
    }

    private void radio(String key, String current, String[] values, String[] labels) {
        RadioGroup g = new RadioGroup(this);
        int[][] states = {{android.R.attr.state_checked}, {}};
        ColorStateList tint = new ColorStateList(states, new int[]{ACCENT, MUTED});
        for (int i = 0; i < values.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setId(View.generateViewId());
            r.setText(labels[i]);
            r.setTextColor(INK);
            r.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            r.setButtonTintList(tint);
            r.setPadding(dp(6), dp(10), 0, dp(10));
            r.setTag(values[i]);
            g.addView(r);
            if (values[i].equals(current)) r.setChecked(true);
        }
        g.setOnCheckedChangeListener((grp, id) -> {
            prefs.put(key, (String) grp.findViewById(id).getTag());
            refreshService();
            refreshButtons();
        });
        card.addView(g);
    }

    static final String PRIVACY_URL = "https://github.com/rckyvlnc1996/Tapshield/blob/main/PRIVACY.md";

    /** Google Play "prominent disclosure": explain the permission before opening its settings page. */
    private void disclose(String title, String why, Intent settings) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(why)
                .setPositiveButton("Continue", (d, w) -> startActivity(settings))
                .setNegativeButton("Not now", null)
                .show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}

package dev.tapshield;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** All settings, stored in one SharedPreferences file. */
final class Prefs {
    static final String UNLOCK_DOUBLE = "double", UNLOCK_TRIPLE = "triple", UNLOCK_HOLD = "hold";
    static final String LOOK_BLACK = "black", LOOK_DIM = "dim", LOOK_CLEAR = "clear";
    static final String SHOW_ALWAYS = "always", SHOW_APPS = "apps";

    private final SharedPreferences p;

    Prefs(Context c) { p = c.getSharedPreferences("settings", Context.MODE_PRIVATE); }

    String unlock() { return p.getString("unlock", UNLOCK_DOUBLE); }
    String look() { return p.getString("look", LOOK_BLACK); }
    String show() { return p.getString("show", SHOW_ALWAYS); }
    boolean dimBrightness() { return p.getBoolean("dimBrightness", true); }
    boolean keepScreenOn() { return p.getBoolean("keepScreenOn", true); }
    boolean pocket() { return p.getBoolean("pocket", false); }
    boolean unlockOnCall() { return p.getBoolean("unlockOnCall", true); }
    Set<String> apps() { return new HashSet<>(p.getStringSet("apps", new HashSet<>())); }
    int bubbleX() { return p.getInt("bubbleX", 0); }
    int bubbleY() { return p.getInt("bubbleY", 300); }

    void put(String key, String v) { p.edit().putString(key, v).apply(); }
    void put(String key, boolean v) { p.edit().putBoolean(key, v).apply(); }
    void putApps(Set<String> apps) { p.edit().putStringSet("apps", apps).apply(); }
    void putBubble(int x, int y) { p.edit().putInt("bubbleX", x).putInt("bubbleY", y).apply(); }
}

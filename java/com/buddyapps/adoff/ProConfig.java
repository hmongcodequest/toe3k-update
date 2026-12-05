package com.buddyapps.adoff;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persisted TOE3K PRO mode and feature preferences.
 * Pro status is enforced cryptographically by LicenseManager.
 */
public final class ProConfig {

    private static final String PREFS = "toe3k_prefs";
    private static final String KEY_AUTO_SHIELD = "pro_auto_shield";
    private static final String KEY_CAT_VIDEO = "cat_video";
    private static final String KEY_CAT_BANNER = "cat_banner";
    private static final String KEY_CAT_TRACKER = "cat_tracker";

    private static volatile boolean autoShield = true;
    private static volatile boolean catVideo = true;
    private static volatile boolean catBanner = true;
    private static volatile boolean catTracker = true;
    private static volatile boolean loaded = false;

    private ProConfig() {}

    public static void load(Context c) {
        if (c == null) return;
        try {
            SharedPreferences p = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            autoShield = p.getBoolean(KEY_AUTO_SHIELD, true);
            catVideo = p.getBoolean(KEY_CAT_VIDEO, true);
            catBanner = p.getBoolean(KEY_CAT_BANNER, true);
            catTracker = p.getBoolean(KEY_CAT_TRACKER, true);
            loaded = true;
        } catch (Throwable ignored) {}
    }

    private static void ensureLoaded(Context c) {
        if (!loaded && c != null) load(c);
    }

    public static boolean isPro(Context c) {
        return LicenseManager.isProActive(c);
    }

    public static boolean isAutoShield(Context c) {
        ensureLoaded(c);
        return autoShield;
    }

    public static void setAutoShield(Context c, boolean enabled) {
        autoShield = enabled;
        loaded = true;
        if (c != null) {
            c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_AUTO_SHIELD, enabled).apply();
        }
    }

    public static boolean isCatVideo() { return catVideo; }
    public static boolean isCatBanner() { return catBanner; }
    public static boolean isCatTracker() { return catTracker; }

    public static void setCategory(Context c, int catIndex, boolean enabled) {
        if (catIndex == 0) catVideo = enabled;
        else if (catIndex == 1) catBanner = enabled;
        else if (catIndex == 2) catTracker = enabled;
        loaded = true;
        if (c != null) {
            String key = catIndex == 0 ? KEY_CAT_VIDEO : (catIndex == 1 ? KEY_CAT_BANNER : KEY_CAT_TRACKER);
            c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(key, enabled).apply();
        }
    }
}

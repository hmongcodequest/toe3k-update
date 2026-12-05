package com.buddyapps.adoff.ui;

import android.content.Context;
import android.graphics.Color;

/**
 * Design tokens matched to the TOE3K KANG neon cyan, royal blue, and midnight navy identity.
 */
public final class UiTheme {

    // Midnight navy surfaces
    public static final int BG_BASE = Color.parseColor("#040814");
    public static final int BG_TOP = Color.parseColor("#081226");
    public static final int SURFACE = Color.parseColor("#0C162B");
    public static final int SURFACE_ELEVATED = Color.parseColor("#12203D");
    public static final int SURFACE_ACTIVE = Color.parseColor("#08243A");
    public static final int BORDER = Color.parseColor("#1C3156");
    public static final int BORDER_ACTIVE = Color.parseColor("#00B4E6");

    // Electric cyan & royal blue brand accents
    public static final int EMERALD = Color.parseColor("#00D4FF");
    public static final int EMERALD_LIGHT = Color.parseColor("#5CEBFF");
    public static final int EMERALD_DIM = Color.parseColor("#0A2D46");
    public static final int BLUE = Color.parseColor("#1D63ED");
    public static final int BLUE_LIGHT = Color.parseColor("#60A5FA");
    public static final int BLUE_DIM = Color.parseColor("#102752");
    public static final int SUCCESS = Color.parseColor("#22C55E");
    public static final int SUCCESS_DIM = Color.parseColor("#0D3326");
    public static final int GOLD = Color.parseColor("#FBBF24");
    public static final int GOLD_DIM = Color.parseColor("#3B2D0B");
    public static final int AMBER = Color.parseColor("#F59E0B");
    public static final int AMBER_DIM = Color.parseColor("#3A280A");
    public static final int RED = Color.parseColor("#EF4444");
    public static final int RED_DIM = Color.parseColor("#3B151A");

    // Typography hierarchy
    public static final int TEXT_PRIMARY = Color.parseColor("#F8FAFC");
    public static final int TEXT_SECONDARY = Color.parseColor("#94B0D6");
    public static final int TEXT_MUTED = Color.parseColor("#5E79A3");

    private UiTheme() {}

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static int adjustAlpha(int color, float factor) {
        int alpha = Math.round(Color.alpha(color) * factor);
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    public static int lighten(int color, int delta) {
        return Color.rgb(
                Math.min(255, Color.red(color) + delta),
                Math.min(255, Color.green(color) + delta),
                Math.min(255, Color.blue(color) + delta));
    }
}

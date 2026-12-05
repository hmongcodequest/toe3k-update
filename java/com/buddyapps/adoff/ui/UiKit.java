package com.buddyapps.adoff.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Reusable in-app UI component library: cards, ripple buttons, pills, metric tiles, and bottom sheets.
 */
public final class UiKit {

    private UiKit() {}

    public static GradientDrawable roundedRect(Context c, int fill, int strokeColor, float strokeDp, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fill);
        d.setCornerRadius(UiTheme.dp(c, radiusDp));
        if (strokeDp > 0) {
            d.setStroke(Math.max(1, UiTheme.dp(c, strokeDp)), strokeColor);
        }
        return d;
    }

    public static GradientDrawable gradientCard(Context c, int topColor, int bottomColor, int strokeColor, float radiusDp) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{topColor, bottomColor});
        d.setCornerRadius(UiTheme.dp(c, radiusDp));
        d.setStroke(Math.max(1, UiTheme.dp(c, 1f)), strokeColor);
        return d;
    }

    public static Drawable rippleSurface(Context c, int base, int rippleColor, int strokeColor, float strokeDp, float radiusDp) {
        GradientDrawable content = roundedRect(c, base, strokeColor, strokeDp, radiusDp);
        GradientDrawable mask = roundedRect(c, Color.WHITE, 0, 0, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    public static LinearLayout card(Context c, int paddingDp) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(roundedRect(c, UiTheme.SURFACE, UiTheme.BORDER, 1f, 20));
        int p = UiTheme.dp(c, paddingDp);
        l.setPadding(p, p, p, p);
        return l;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(c);
        tv.setText(s);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        tv.setIncludeFontPadding(false);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    public static TextView sectionLabel(Context c, String s) {
        TextView tv = text(c, s, 12f, UiTheme.TEXT_MUTED, true);
        tv.setLetterSpacing(0.06f);
        return tv;
    }

    public static TextView pill(Context c, String s, int bg, int fg) {
        TextView tv = text(c, s, 12f, fg, true);
        tv.setBackground(roundedRect(c, bg, UiTheme.adjustAlpha(fg, 0.28f), 1f, 999));
        int px = UiTheme.dp(c, 10);
        int py = UiTheme.dp(c, 5);
        tv.setPadding(px, py, px, py);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        return tv;
    }

    public static Button actionButton(Context c, String label, int bg, int fg, int strokeColor) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(fg);
        b.setStateListAnimator(null);
        b.setMinimumHeight(UiTheme.dp(c, 50));
        b.setPadding(UiTheme.dp(c, 16), UiTheme.dp(c, 12), UiTheme.dp(c, 16), UiTheme.dp(c, 12));
        b.setBackground(rippleSurface(c, bg, UiTheme.adjustAlpha(fg, 0.16f),
                strokeColor, strokeColor != 0 ? 1f : 0f, 14));
        return b;
    }

    public static void styleSwitch(Context c, Switch sw) {
        ColorStateList thumbColors = new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_checked},
                        new int[]{}
                },
                new int[]{Color.WHITE, Color.parseColor("#CBD5E1")}
        );
        ColorStateList trackColors = new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_checked},
                        new int[]{}
                },
                new int[]{UiTheme.EMERALD, Color.parseColor("#2A364D")}
        );
        sw.setThumbTintList(thumbColors);
        sw.setTrackTintList(trackColors);
    }

    public static LinearLayout metricTile(Context c, String title, TextView valueOut, int accent) {
        LinearLayout tile = new LinearLayout(c);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setBackground(roundedRect(c, UiTheme.SURFACE_ELEVATED, UiTheme.BORDER, 1f, 16));
        tile.setPadding(UiTheme.dp(c, 14), UiTheme.dp(c, 14), UiTheme.dp(c, 14), UiTheme.dp(c, 14));

        TextView label = text(c, title, 12f, UiTheme.TEXT_SECONDARY, false);
        tile.addView(label);

        valueOut.setTextSize(26f);
        valueOut.setTextColor(accent);
        valueOut.setTypeface(Typeface.DEFAULT_BOLD);
        valueOut.setFontFeatureSettings("tnum");
        valueOut.setPadding(0, UiTheme.dp(c, 6), 0, 0);
        tile.addView(valueOut);
        return tile;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(UiTheme.BORDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, UiTheme.dp(c, 1)));
        v.setLayoutParams(lp);
        return v;
    }

    public static LinearLayout logRow(Context c, String entry) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, UiTheme.dp(c, 5), 0, UiTheme.dp(c, 5));

        boolean isBlocked = entry.startsWith("✓ ");
        boolean isWhitelist = entry.startsWith("☆ ");
        boolean isWarn = entry.startsWith("! ");
        String rest = entry.length() > 2 ? entry.substring(2) : entry;
        String timeStr = "";
        String domain = rest;
        int sep = rest.indexOf('|');
        if (sep > 0 && sep + 1 < rest.length()) {
            timeStr = rest.substring(0, sep);
            domain = rest.substring(sep + 1);
        }

        String tagText = isBlocked ? "ບລັອກ" : (isWhitelist ? "ຍົກເວັ້ນ" : (isWarn ? "ຜິດພາດ" : "ຜ່ານ"));
        int tagBg = isBlocked ? UiTheme.EMERALD_DIM
                : (isWhitelist ? UiTheme.GOLD_DIM : (isWarn ? UiTheme.AMBER_DIM : UiTheme.SURFACE_ELEVATED));
        int tagFg = isBlocked ? UiTheme.EMERALD_LIGHT
                : (isWhitelist ? UiTheme.GOLD : (isWarn ? UiTheme.AMBER : UiTheme.TEXT_MUTED));

        TextView tag = text(c, tagText, 10.5f, tagFg, true);
        tag.setBackground(roundedRect(c, tagBg, 0, 0, 8));
        tag.setPadding(UiTheme.dp(c, 8), UiTheme.dp(c, 3), UiTheme.dp(c, 8), UiTheme.dp(c, 3));
        row.addView(tag);

        TextView host = text(c, domain, 12.5f,
                isBlocked ? UiTheme.TEXT_PRIMARY : UiTheme.TEXT_SECONDARY, isBlocked);
        host.setSingleLine(true);
        host.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hlp.leftMargin = UiTheme.dp(c, 8);
        row.addView(host, hlp);

        if (!timeStr.isEmpty()) {
            TextView tvTime = text(c, timeStr, 10.5f, UiTheme.TEXT_MUTED, false);
            tvTime.setFontFeatureSettings("tnum");
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.leftMargin = UiTheme.dp(c, 6);
            row.addView(tvTime, tlp);
        }

        return row;
    }

    public static EditText inputField(Context c, String hint) {
        EditText et = new EditText(c);
        et.setHint(hint);
        et.setHintTextColor(UiTheme.TEXT_MUTED);
        et.setTextColor(UiTheme.TEXT_PRIMARY);
        et.setTextSize(14f);
        et.setSingleLine(true);
        et.setBackground(roundedRect(c, UiTheme.SURFACE_ELEVATED, UiTheme.BORDER, 1f, 12));
        int px = UiTheme.dp(c, 14);
        int py = UiTheme.dp(c, 11);
        et.setPadding(px, py, px, py);
        return et;
    }

    public static LinearLayout settingRow(Context c, String title, String subtitle, TextView badgeOut) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, UiTheme.dp(c, 8), 0, UiTheme.dp(c, 8));

        LinearLayout left = new LinearLayout(c);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(text(c, title, 14.5f, UiTheme.TEXT_PRIMARY, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = text(c, subtitle, 12f, UiTheme.TEXT_SECONDARY, false);
            sub.setPadding(0, UiTheme.dp(c, 2), 0, 0);
            left.addView(sub);
        }

        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (badgeOut != null) {
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.leftMargin = UiTheme.dp(c, 10);
            row.addView(badgeOut, blp);
        }
        return row;
    }

    public static void showInfoSheet(Context c, String title, String subtitle, String bodyText, String closeLabel) {
        final Dialog dialog = new Dialog(c, android.R.style.Theme_Translucent_NoTitleBar);

        LinearLayout backdrop = new LinearLayout(c);
        backdrop.setOrientation(LinearLayout.VERTICAL);
        backdrop.setGravity(Gravity.BOTTOM);
        backdrop.setPadding(UiTheme.dp(c, 12), UiTheme.dp(c, 48), UiTheme.dp(c, 12), UiTheme.dp(c, 16));

        LinearLayout sheet = new LinearLayout(c);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(roundedRect(c, UiTheme.SURFACE, UiTheme.BORDER, 1f, 24));
        sheet.setPadding(UiTheme.dp(c, 20), UiTheme.dp(c, 14), UiTheme.dp(c, 20), UiTheme.dp(c, 20));

        // Handle bar
        View handle = new View(c);
        handle.setBackground(roundedRect(c, UiTheme.BORDER, 0, 0, 99));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(UiTheme.dp(c, 40), UiTheme.dp(c, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = UiTheme.dp(c, 16);
        sheet.addView(handle, hlp);

        TextView titleView = text(c, title, 19f, UiTheme.TEXT_PRIMARY, true);
        sheet.addView(titleView);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = text(c, subtitle, 13f, UiTheme.EMERALD_LIGHT, false);
            sub.setPadding(0, UiTheme.dp(c, 4), 0, UiTheme.dp(c, 12));
            sheet.addView(sub);
        }

        ScrollView scroll = new ScrollView(c);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.weight = 1f;
        TextView body = text(c, bodyText, 13.5f, UiTheme.TEXT_SECONDARY, false);
        body.setLineSpacing(UiTheme.dp(c, 4), 1.0f);
        scroll.addView(body);
        sheet.addView(scroll, slp);

        Button close = actionButton(c, closeLabel, UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_PRIMARY, UiTheme.BORDER);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = UiTheme.dp(c, 16);
        close.setOnClickListener(v -> dialog.dismiss());
        sheet.addView(close, blp);

        backdrop.addView(sheet);
        backdrop.setOnClickListener(v -> dialog.dismiss());
        sheet.setOnClickListener(v -> {});

        dialog.setContentView(backdrop);
        dialog.setCancelable(true);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(0.65f);
        }
        dialog.show();
    }

    public static StateListDrawable unusedPlaceholder() {
        return new StateListDrawable();
    }
}

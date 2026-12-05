package com.buddyapps.adoff.gamepad;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.buddyapps.adoff.ui.UiKit;
import com.buddyapps.adoff.ui.UiTheme;

import java.util.ArrayList;
import java.util.List;

/**
 * Draggable floating overlay for positioning gamepad touch points directly over Truckers of Europe 3.
 */
public final class GamepadOverlay {

    private static WindowManager wm;
    private static LinearLayout toolbarView;
    private static WindowManager.LayoutParams toolbarLp;
    private static final List<View> badgeViews = new ArrayList<View>();
    private static boolean showing = false;
    private static boolean editMode = true;
    private static Runnable onStateChanged;

    private GamepadOverlay() {}

    public static boolean canDraw(Context c) {
        return Settings.canDrawOverlays(c);
    }

    public static boolean isShowing() {
        return showing;
    }

    public static void setOnStateChanged(Runnable cb) {
        onStateChanged = cb;
    }

    public static synchronized void show(Context c, boolean startInEditMode) {
        if (!canDraw(c)) return;
        if (showing) hide();

        Context app = c.getApplicationContext();
        wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) return;

        editMode = startInEditMode;
        showing = true;
        buildToolbar(app);
        if (editMode) buildBadges(app);
        if (onStateChanged != null) onStateChanged.run();
    }

    public static synchronized void hide() {
        showing = false;
        if (wm != null) {
            for (View v : badgeViews) {
                try { wm.removeViewImmediate(v); } catch (Throwable ignored) {}
            }
            if (toolbarView != null) {
                try { wm.removeViewImmediate(toolbarView); } catch (Throwable ignored) {}
            }
        }
        badgeViews.clear();
        toolbarView = null;
        if (onStateChanged != null) onStateChanged.run();
    }

    private static void toggleEditMode(Context c) {
        editMode = !editMode;
        if (wm == null) return;
        for (View v : badgeViews) {
            try { wm.removeViewImmediate(v); } catch (Throwable ignored) {}
        }
        badgeViews.clear();
        if (toolbarView != null) {
            try { wm.removeViewImmediate(toolbarView); } catch (Throwable ignored) {}
            toolbarView = null;
        }
        buildToolbar(c);
        if (editMode) buildBadges(c);
    }

    private static int[] screenSize() {
        DisplayMetrics dm = new DisplayMetrics();
        if (wm != null) wm.getDefaultDisplay().getRealMetrics(dm);
        return new int[]{Math.max(1, dm.widthPixels), Math.max(1, dm.heightPixels)};
    }

    private static void buildToolbar(final Context c) {
        toolbarView = new LinearLayout(c) {
            private int lastOrient = c.getResources().getConfiguration().orientation;
            @Override
            protected void onConfigurationChanged(Configuration newConfig) {
                super.onConfigurationChanged(newConfig);
                if (newConfig != null && newConfig.orientation != lastOrient && showing) {
                    lastOrient = newConfig.orientation;
                    postDelayed(() -> {
                        if (showing) show(c, editMode);
                    }, 120);
                }
            }
        };
        toolbarView.setOrientation(LinearLayout.HORIZONTAL);
        toolbarView.setGravity(Gravity.CENTER_VERTICAL);
        toolbarView.setBackground(UiKit.roundedRect(c, Color.argb(230, 8, 18, 38),
                UiTheme.BORDER_ACTIVE, 1.5f, 999));
        toolbarView.setPadding(UiTheme.dp(c, 10), UiTheme.dp(c, 6), UiTheme.dp(c, 10), UiTheme.dp(c, 6));

        if (editMode) {
            TextView doneBtn = makeChip(c, "✓ ບັນທຶກ & ຫຼິ້ນ", UiTheme.EMERALD, UiTheme.BG_BASE);
            doneBtn.setOnClickListener(v -> {
                GamepadConfig.setMapperEnabled(c, true);
                toggleEditMode(c);
                Toast.makeText(c, "ບັນທຶກຕຳແໜ່ງປຸ່ມແລ້ວ • ພ້ອມຫຼິ້ນ ✓", Toast.LENGTH_SHORT).show();
            });

            TextView resetBtn = makeChip(c, "↺ Preset", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_PRIMARY);
            resetBtn.setOnClickListener(v -> {
                GamepadConfig.resetToDefault(c);
                show(c, true);
                Toast.makeText(c, "ຄືນຄ່າ Preset ເລີ່ມຕົ້ນແລ້ວ", Toast.LENGTH_SHORT).show();
            });

            TextView closeBtn = makeChip(c, "✕", UiTheme.RED_DIM, UiTheme.RED);
            closeBtn.setOnClickListener(v -> hide());

            toolbarView.addView(doneBtn);
            addSpacer(c, toolbarView, 6);
            toolbarView.addView(resetBtn);
            addSpacer(c, toolbarView, 6);
            toolbarView.addView(closeBtn);
        } else {
            TextView editBtn = makeChip(c, "🎮 ຈັດປຸ່ມ", UiTheme.BLUE_DIM, UiTheme.BLUE_LIGHT);
            editBtn.setOnClickListener(v -> toggleEditMode(c));
            TextView closeBtn = makeChip(c, "✕", UiTheme.RED_DIM, UiTheme.RED);
            closeBtn.setOnClickListener(v -> hide());
            toolbarView.addView(editBtn);
            addSpacer(c, toolbarView, 6);
            toolbarView.addView(closeBtn);
        }

        toolbarLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        toolbarLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        toolbarLp.y = UiTheme.dp(c, 28);

        toolbarView.setOnTouchListener(new View.OnTouchListener() {
            int initX, initY;
            float downX, downY;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    initX = toolbarLp.x;
                    initY = toolbarLp.y;
                    downX = e.getRawX();
                    downY = e.getRawY();
                    return false;
                } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    toolbarLp.x = initX + Math.round(e.getRawX() - downX);
                    toolbarLp.y = initY + Math.round(e.getRawY() - downY);
                    if (wm != null && toolbarView != null) wm.updateViewLayout(toolbarView, toolbarLp);
                    return true;
                }
                return false;
            }
        });

        wm.addView(toolbarView, toolbarLp);
    }

    private static void buildBadges(final Context c) {
        final int[] sz = screenSize();
        List<GamepadConfig.ControlMapping> list = GamepadConfig.getAll(c);
        for (final GamepadConfig.ControlMapping m : list) {
            if (!m.enabled) continue;
            final boolean isStick = m.type != GamepadConfig.TYPE_TAP_HOLD;
            final int sizePx = UiTheme.dp(c, isStick ? 66 : 46);

            final TextView badge = new TextView(c);
            badge.setText(m.label);
            badge.setGravity(Gravity.CENTER);
            badge.setTextSize(isStick ? 13f : 12f);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setTextColor(isStick ? UiTheme.GOLD : UiTheme.EMERALD_LIGHT);
            badge.setBackground(UiKit.roundedRect(c,
                    isStick ? Color.argb(195, 59, 45, 11) : Color.argb(195, 10, 45, 70),
                    isStick ? UiTheme.GOLD : UiTheme.EMERALD,
                    2f, 999));

            final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    sizePx,
                    sizePx,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = Math.round(m.xNorm * sz[0] - sizePx / 2f);
            lp.y = Math.round(m.yNorm * sz[1] - sizePx / 2f);

            badge.setOnTouchListener(new View.OnTouchListener() {
                int initX, initY;
                float downX, downY;
                boolean moved = false;

                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            initX = lp.x;
                            initY = lp.y;
                            downX = e.getRawX();
                            downY = e.getRawY();
                            moved = false;
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            float dx = e.getRawX() - downX;
                            float dy = e.getRawY() - downY;
                            if (Math.hypot(dx, dy) > 6) moved = true;
                            lp.x = Math.max(0, Math.min(sz[0] - sizePx, initX + Math.round(dx)));
                            lp.y = Math.max(0, Math.min(sz[1] - sizePx, initY + Math.round(dy)));
                            if (wm != null) wm.updateViewLayout(badge, lp);
                            return true;
                        case MotionEvent.ACTION_UP:
                            if (moved) {
                                int[] curSz = screenSize();
                                float cx = (lp.x + sizePx / 2f) / curSz[0];
                                float cy = (lp.y + sizePx / 2f) / curSz[1];
                                GamepadConfig.updatePosition(c, m.id, cx, cy);
                            } else {
                                Toast.makeText(c, m.label + " = " + m.desc, Toast.LENGTH_SHORT).show();
                            }
                            return true;
                    }
                    return false;
                }
            });

            wm.addView(badge, lp);
            badgeViews.add(badge);
        }
    }

    private static TextView makeChip(Context c, String text, int bg, int fg) {
        TextView tv = UiKit.text(c, text, 12f, fg, true);
        tv.setBackground(UiKit.roundedRect(c, bg, 0, 0, 999));
        tv.setPadding(UiTheme.dp(c, 10), UiTheme.dp(c, 6), UiTheme.dp(c, 10), UiTheme.dp(c, 6));
        return tv;
    }

    private static void addSpacer(Context c, LinearLayout row, int dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(UiTheme.dp(c, dp), 1));
        row.addView(v);
    }
}

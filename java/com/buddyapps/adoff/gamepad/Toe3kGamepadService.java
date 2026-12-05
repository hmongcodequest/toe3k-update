package com.buddyapps.adoff.gamepad;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Path;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AccessibilityService providing synchronized multi-touch gesture injection for gamepad buttons
 * and continuous analog stick steering drags.
 */
public class Toe3kGamepadService extends AccessibilityService {

    public static volatile Toe3kGamepadService instance;

    private static final class ActiveTouch {
        final String id;
        float curX;
        float curY;
        float targetX;
        float targetY;
        boolean releasing = false;
        GestureDescription.StrokeDescription stroke;

        ActiveTouch(String id, float x, float y) {
            this.id = id;
            this.curX = x;
            this.curY = y;
            this.targetX = x;
            this.targetY = y;
        }
    }

    private final Object touchLock = new Object();
    private final Map<String, ActiveTouch> touches = new LinkedHashMap<String, ActiveTouch>();
    private HandlerThread gestureThread;
    private Handler gestureHandler;
    private boolean gestureInFlight = false;
    private boolean dirty = false;

    private final Runnable keepAliveTick = new Runnable() {
        @Override
        public void run() {
            synchronized (touchLock) {
                if (!touches.isEmpty()) {
                    dirty = true;
                    flushLocked();
                    gestureHandler.postDelayed(this, 350);
                }
            }
        }
    };

    public static boolean isEnabledInSettings(Context c) {
        if (instance != null) return true;
        try {
            String expected = new ComponentName(c, Toe3kGamepadService.class).flattenToString();
            String enabled = Settings.Secure.getString(
                    c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null || enabled.isEmpty()) return false;
            TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
            splitter.setString(enabled);
            while (splitter.hasNext()) {
                if (expected.equalsIgnoreCase(splitter.next())) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        gestureThread = new HandlerThread("toe3k-gesture");
        gestureThread.start();
        gestureHandler = new Handler(gestureThread.getLooper());
        instance = this;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // No screen reading needed; gesture-only service.
    }

    @Override
    public void onInterrupt() {
        releaseAllTouches();
    }

    @Override
    public void onDestroy() {
        releaseAllTouches();
        if (instance == this) instance = null;
        if (gestureThread != null) gestureThread.quitSafely();
        super.onDestroy();
    }

    public int[] getScreenSize() {
        DisplayMetrics dm = new DisplayMetrics();
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (wm != null) wm.getDefaultDisplay().getRealMetrics(dm);
        return new int[]{Math.max(1, dm.widthPixels), Math.max(1, dm.heightPixels)};
    }

    public void setTouchDown(String id, float xNorm, float yNorm) {
        int[] sz = getScreenSize();
        float px = clamp(xNorm * sz[0], 4f, sz[0] - 4f);
        float py = clamp(yNorm * sz[1], 4f, sz[1] - 4f);
        synchronized (touchLock) {
            ActiveTouch at = touches.get(id);
            if (at == null) {
                if (touches.size() >= 9) return;
                at = new ActiveTouch(id, px, py);
                touches.put(id, at);
            } else {
                at.targetX = px;
                at.targetY = py;
                at.releasing = false;
            }
            dirty = true;
            scheduleFlushLocked();
        }
    }

    public void moveTouch(String id, float xNorm, float yNorm) {
        int[] sz = getScreenSize();
        float px = clamp(xNorm * sz[0], 4f, sz[0] - 4f);
        float py = clamp(yNorm * sz[1], 4f, sz[1] - 4f);
        synchronized (touchLock) {
            ActiveTouch at = touches.get(id);
            if (at == null) {
                if (touches.size() >= 9) return;
                at = new ActiveTouch(id, px, py);
                touches.put(id, at);
            } else {
                if (Math.hypot(px - at.targetX, py - at.targetY) < 3.0f && !at.releasing) return;
                at.targetX = px;
                at.targetY = py;
                at.releasing = false;
            }
            dirty = true;
            scheduleFlushLocked();
        }
    }

    public void releaseTouch(String id) {
        synchronized (touchLock) {
            ActiveTouch at = touches.get(id);
            if (at == null) return;
            at.releasing = true;
            dirty = true;
            scheduleFlushLocked();
        }
    }

    public void releaseAllTouches() {
        synchronized (touchLock) {
            for (ActiveTouch at : touches.values()) {
                at.releasing = true;
            }
            if (!touches.isEmpty()) {
                dirty = true;
                scheduleFlushLocked();
            }
        }
    }

    private void scheduleFlushLocked() {
        if (gestureHandler == null) return;
        gestureHandler.removeCallbacks(keepAliveTick);
        if (!touches.isEmpty()) gestureHandler.postDelayed(keepAliveTick, 350);
        gestureHandler.post(() -> {
            synchronized (touchLock) {
                flushLocked();
            }
        });
    }

    private void flushLocked() {
        if (gestureInFlight || !dirty || touches.isEmpty()) return;
        dirty = false;

        GestureDescription.Builder builder = new GestureDescription.Builder();
        List<String> toRemove = new ArrayList<String>();
        int count = 0;

        for (ActiveTouch at : touches.values()) {
            if (count >= 10) break;
            Path p = new Path();
            p.moveTo(at.curX, at.curY);
            if (Math.abs(at.targetX - at.curX) >= 1f || Math.abs(at.targetY - at.curY) >= 1f) {
                p.lineTo(at.targetX, at.targetY);
            }
            boolean keep = !at.releasing;
            long dur = at.releasing ? 20L : 32L;
            GestureDescription.StrokeDescription next;
            if (at.stroke == null) {
                next = new GestureDescription.StrokeDescription(p, 0L, dur, keep);
            } else {
                next = at.stroke.continueStroke(p, 0L, dur, keep);
            }
            builder.addStroke(next);
            at.curX = at.targetX;
            at.curY = at.targetY;
            at.stroke = keep ? next : null;
            if (!keep) toRemove.add(at.id);
            count++;
        }

        for (String r : toRemove) touches.remove(r);
        if (count == 0) return;

        gestureInFlight = true;
        boolean ok = dispatchGesture(builder.build(), new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription gestureDescription) {
                synchronized (touchLock) {
                    gestureInFlight = false;
                    if (dirty && !touches.isEmpty()) flushLocked();
                }
            }

            @Override
            public void onCancelled(GestureDescription gestureDescription) {
                synchronized (touchLock) {
                    gestureInFlight = false;
                    Iterator<ActiveTouch> it = touches.values().iterator();
                    while (it.hasNext()) {
                        ActiveTouch at = it.next();
                        if (at.releasing) it.remove();
                        else at.stroke = null;
                    }
                    if (!touches.isEmpty()) {
                        dirty = true;
                        flushLocked();
                    }
                }
            }
        }, gestureHandler);

        if (!ok) {
            gestureInFlight = false;
            Iterator<ActiveTouch> it = touches.values().iterator();
            while (it.hasNext()) {
                ActiveTouch at = it.next();
                if (at.releasing) it.remove();
                else at.stroke = null;
            }
        }
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}

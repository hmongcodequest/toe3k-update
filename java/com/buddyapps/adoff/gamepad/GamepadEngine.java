package com.buddyapps.adoff.gamepad;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.KeyEvent;

import java.util.HashSet;
import java.util.Set;

/**
 * Coordinates gamepad digital keys (from IME or Shizuku/evgrab) and analog axes
 * across 3 selectable steering modes:
 *   0: Hybrid Native (uinput virtual ABS_X steerpad + TOE3K screen buttons)
 *   1: Circular 360 Wheel Touch (aspect-corrected rim arc & full 360 spin)
 *   2: Left/Right Buttons Touch (< / > tap-hold)
 */
public final class GamepadEngine {

    public interface TesterListener {
        void onTesterEvent(String lastButton, float lx, float ly, float rx, float ry);
    }

    private static final long STEER_CENTER_RELEASE_DELAY_MS = 140L;
    private static final float MAX_WHEEL_ANGLE_RAD = 7.85f; // +-450 deg

    private static volatile Context appContext;
    private static volatile TesterListener testerListener;
    private static volatile String lastInputLabel = "-";
    private static volatile float lastLx = 0f, lastLy = 0f, lastRx = 0f, lastRy = 0f;

    private static final Object stickLock = new Object();
    private static Handler timerHandler;
    private static boolean leftStickActive = false;
    private static boolean rightStickActive = false;
    private static boolean leftReleaseScheduled = false;
    private static boolean rightReleaseScheduled = false;
    private static int leftBtnSteerDir = 0; // -1 left, 0 none, +1 right
    private static boolean spinTracking = false;
    private static float prevRawAngle = 0f;
    private static float wheelAngle = 0f;
    private static final Set<String> activeDigitalButtons = new HashSet<String>();

    private static final Runnable releaseLeftTask = new Runnable() {
        @Override
        public void run() {
            synchronized (stickLock) {
                leftReleaseScheduled = false;
                if (leftStickActive) {
                    leftStickActive = false;
                    spinTracking = false;
                    wheelAngle = 0f;
                    dispatchTouchUp("STICK_LEFT");
                }
            }
        }
    };

    private static final Runnable releaseRightTask = new Runnable() {
        @Override
        public void run() {
            synchronized (stickLock) {
                rightReleaseScheduled = false;
                if (rightStickActive) {
                    rightStickActive = false;
                    dispatchTouchUp("STICK_RIGHT");
                }
            }
        }
    };

    private GamepadEngine() {}

    public static void init(Context c) {
        if (c != null) {
            appContext = c.getApplicationContext();
            GamepadConfig.load(appContext);
        }
        ensureTimer();
    }

    private static synchronized Handler ensureTimer() {
        if (timerHandler == null) {
            HandlerThread ht = new HandlerThread("toe3k-engine-timer");
            ht.start();
            timerHandler = new Handler(ht.getLooper());
        }
        return timerHandler;
    }

    public static void setTesterListener(TesterListener listener) {
        testerListener = listener;
    }

    public static String mapKeyCode(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_A: return "BTN_A";
            case KeyEvent.KEYCODE_BUTTON_B: return "BTN_B";
            case KeyEvent.KEYCODE_BUTTON_X: return "BTN_X";
            case KeyEvent.KEYCODE_BUTTON_Y: return "BTN_Y";
            case KeyEvent.KEYCODE_BUTTON_L1: return "BTN_L1";
            case KeyEvent.KEYCODE_BUTTON_R1: return "BTN_R1";
            case KeyEvent.KEYCODE_BUTTON_L2: return "BTN_L2";
            case KeyEvent.KEYCODE_BUTTON_R2: return "BTN_R2";
            case KeyEvent.KEYCODE_BUTTON_START: return "BTN_START";
            case KeyEvent.KEYCODE_BUTTON_SELECT: return "BTN_SELECT";
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return "BTN_L3";
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return "BTN_R3";
            case KeyEvent.KEYCODE_DPAD_UP: return "DPAD_UP";
            case KeyEvent.KEYCODE_DPAD_DOWN: return "DPAD_DOWN";
            case KeyEvent.KEYCODE_DPAD_LEFT: return "DPAD_LEFT";
            case KeyEvent.KEYCODE_DPAD_RIGHT: return "DPAD_RIGHT";
            default: return null;
        }
    }

    public static boolean handleImeKey(Context c, int keyCode, boolean isDown) {
        init(c);
        String id = mapKeyCode(keyCode);
        if (id == null) return false;
        if (ShizukuBridge.isStreaming()) {
            return GamepadConfig.isMapperEnabled(c);
        }
        onDigitalInput(id, isDown, false);
        return GamepadConfig.isMapperEnabled(c);
    }

    public static void onDigitalInput(String id, boolean isDown, boolean fromShizuku) {
        lastInputLabel = id + (isDown ? " (DOWN)" : " (UP)");
        notifyTester();

        Context ctx = appContext;
        if (ctx == null || !GamepadConfig.isMapperEnabled(ctx)) return;

        GamepadConfig.ControlMapping m = GamepadConfig.get(ctx, id);
        if (m == null || !m.enabled) return;

        synchronized (activeDigitalButtons) {
            if (isDown) {
                if (!activeDigitalButtons.add(id)) return;
            } else {
                if (!activeDigitalButtons.remove(id)) return;
            }
        }

        if (isDown) {
            dispatchTouchDown(id, m.xNorm, m.yNorm);
        } else {
            dispatchTouchUp(id);
        }
    }

    public static void onStickInput(String stickId, float x, float y) {
        if ("STICK_LEFT".equals(stickId)) {
            lastLx = x;
            lastLy = y;
        } else {
            lastRx = x;
            lastRy = y;
        }
        notifyTester();

        Context ctx = appContext;
        if (ctx == null || !GamepadConfig.isMapperEnabled(ctx)) return;

        GamepadConfig.ControlMapping m = GamepadConfig.get(ctx, stickId);
        if (m == null || !m.enabled) return;

        float dz = GamepadConfig.getDeadzone(ctx);
        Handler h = ensureTimer();

        if ("STICK_LEFT".equals(stickId)) {
            handleLeftStick(ctx, m, x, y, dz, h);
        } else {
            handleRightStick(m, x, y, dz, h);
        }
    }

    private static void handleLeftStick(Context ctx, GamepadConfig.ControlMapping m,
                                        float x, float y, float dz, Handler h) {
        int mode = GamepadConfig.getSteerMode(ctx);

        // Mode 0: Hybrid Native (virtual uinput gamepad handles ABS_X directly in TOE3)
        if (mode == GamepadConfig.STEER_MODE_NATIVE_HYBRID && ShizukuBridge.isVirtualSteerActive()) {
            synchronized (stickLock) {
                clearLeftTouchLocked(h);
            }
            return;
        }

        // Mode 2: Steer via Left/Right screen buttons (< / >)
        if (mode == GamepadConfig.STEER_MODE_BUTTONS) {
            int dir = (x < -dz) ? -1 : ((x > dz) ? 1 : 0);
            synchronized (stickLock) {
                if (leftStickActive) {
                    if (leftReleaseScheduled) {
                        leftReleaseScheduled = false;
                        h.removeCallbacks(releaseLeftTask);
                    }
                    leftStickActive = false;
                    dispatchTouchUp("STICK_LEFT");
                }
                if (dir == leftBtnSteerDir) return;
                if (leftBtnSteerDir == -1) dispatchTouchUp("STICK_BTN_L");
                else if (leftBtnSteerDir == 1) dispatchTouchUp("STICK_BTN_R");

                leftBtnSteerDir = dir;
                if (dir == -1) {
                    GamepadConfig.ControlMapping dl = GamepadConfig.get(ctx, "DPAD_LEFT");
                    float tx = dl != null ? dl.xNorm : clamp(m.xNorm - m.radiusNorm, 0.02f, 0.98f);
                    float ty = dl != null ? dl.yNorm : m.yNorm;
                    dispatchTouchDown("STICK_BTN_L", tx, ty);
                } else if (dir == 1) {
                    GamepadConfig.ControlMapping dr = GamepadConfig.get(ctx, "DPAD_RIGHT");
                    float tx = dr != null ? dr.xNorm : clamp(m.xNorm + m.radiusNorm, 0.02f, 0.98f);
                    float ty = dr != null ? dr.yNorm : m.yNorm;
                    dispatchTouchDown("STICK_BTN_R", tx, ty);
                }
            }
            return;
        }

        // Mode 1 (or fallback when Hybrid uinput unavailable): Circular 360 Steering Wheel touch
        synchronized (stickLock) {
            if (leftBtnSteerDir == -1) dispatchTouchUp("STICK_BTN_L");
            else if (leftBtnSteerDir == 1) dispatchTouchUp("STICK_BTN_R");
            leftBtnSteerDir = 0;

            float aspect = getDisplayAspect(ctx);
            float rx = Math.max(0.04f, m.radiusNorm);
            float ry = Math.min(0.42f, rx * aspect);
            float topX = m.xNorm;
            float topY = clamp(m.yNorm - ry, 0.02f, 0.98f);

            float mag = (float) Math.hypot(x, y);
            boolean inDeadzone = (mag < dz);
            if (inDeadzone) {
                if (leftStickActive) {
                    spinTracking = false;
                    wheelAngle = 0f;
                    dispatchTouchMove("STICK_LEFT", topX, topY);
                    if (!leftReleaseScheduled) {
                        leftReleaseScheduled = true;
                        h.postDelayed(releaseLeftTask, STEER_CENTER_RELEASE_DELAY_MS);
                    }
                }
                return;
            }

            if (leftReleaseScheduled) {
                leftReleaseScheduled = false;
                h.removeCallbacks(releaseLeftTask);
            }

            // Use smooth proportional Left/Right rim arc when tilted horizontally,
            // or unwrap continuous 360-degree angle when rotating stick vertically around circle.
            float rawAng = (float) Math.atan2(x, -y); // 0 = 12 o'clock, +pi/2 = right, -pi/2 = left
            if (Math.abs(y) >= 0.32f || spinTracking) {
                if (!spinTracking) {
                    spinTracking = true;
                    prevRawAngle = rawAng;
                    if (!leftStickActive) wheelAngle = rawAng;
                } else {
                    float delta = normalizeAngleDelta(rawAng - prevRawAngle);
                    prevRawAngle = rawAng;
                    wheelAngle = clamp(wheelAngle + delta, -MAX_WHEEL_ANGLE_RAD, MAX_WHEEL_ANGLE_RAD);
                }
            } else {
                float effX = rescaleDeadzone(x, dz);
                wheelAngle = effX * 2.55f; // +-146 deg proportional arc
            }

            float targetX = clamp(m.xNorm + (float) Math.sin(wheelAngle) * rx, 0.01f, 0.99f);
            float targetY = clamp(m.yNorm - (float) Math.cos(wheelAngle) * ry, 0.02f, 0.98f);

            if (!leftStickActive) {
                leftStickActive = true;
                // Anchor touch at 12 o'clock on the steering rim, never on the dead-center hub
                dispatchTouchDown("STICK_LEFT", topX, topY);
            }
            dispatchTouchMove("STICK_LEFT", targetX, targetY);
        }
    }

    private static void handleRightStick(GamepadConfig.ControlMapping m,
                                         float x, float y, float dz, Handler h) {
        boolean inDeadzone = Math.hypot(x, y) < dz;
        synchronized (stickLock) {
            if (inDeadzone) {
                if (rightStickActive && !rightReleaseScheduled) {
                    dispatchTouchMove("STICK_RIGHT", m.xNorm, m.yNorm);
                    rightReleaseScheduled = true;
                    h.postDelayed(releaseRightTask, STEER_CENTER_RELEASE_DELAY_MS);
                }
                return;
            }

            if (rightReleaseScheduled) {
                rightReleaseScheduled = false;
                h.removeCallbacks(releaseRightTask);
            }

            float effX = rescaleDeadzone(x, dz);
            float effY = rescaleDeadzone(y, dz);
            float targetX = clamp(m.xNorm + effX * m.radiusNorm, 0.01f, 0.99f);
            float targetY = clamp(m.yNorm + effY * m.radiusNorm, 0.02f, 0.98f);

            if (!rightStickActive) {
                rightStickActive = true;
                dispatchTouchDown("STICK_RIGHT", m.xNorm, m.yNorm);
            }
            dispatchTouchMove("STICK_RIGHT", targetX, targetY);
        }
    }

    private static void clearLeftTouchLocked(Handler h) {
        if (leftReleaseScheduled) {
            leftReleaseScheduled = false;
            h.removeCallbacks(releaseLeftTask);
        }
        if (leftStickActive) {
            leftStickActive = false;
            spinTracking = false;
            wheelAngle = 0f;
            dispatchTouchUp("STICK_LEFT");
        }
        if (leftBtnSteerDir == -1) dispatchTouchUp("STICK_BTN_L");
        else if (leftBtnSteerDir == 1) dispatchTouchUp("STICK_BTN_R");
        leftBtnSteerDir = 0;
    }

    public static void releaseAllInputs() {
        Handler h = timerHandler;
        synchronized (stickLock) {
            if (h != null) {
                h.removeCallbacks(releaseLeftTask);
                h.removeCallbacks(releaseRightTask);
            }
            leftReleaseScheduled = false;
            rightReleaseScheduled = false;
            leftStickActive = false;
            rightStickActive = false;
            leftBtnSteerDir = 0;
            spinTracking = false;
            wheelAngle = 0f;
        }
        synchronized (activeDigitalButtons) {
            activeDigitalButtons.clear();
        }
        if (ShizukuBridge.isTouchInjectorActive()) {
            ShizukuBridge.sendTouchReleaseAll();
        }
        Toe3kGamepadService svc = Toe3kGamepadService.instance;
        if (svc != null) {
            svc.releaseAllTouches();
        }
    }

    private static float getDisplayAspect(Context ctx) {
        try {
            DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
            if (dm != null) {
                Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
                if (d != null) {
                    DisplayMetrics m = new DisplayMetrics();
                    d.getRealMetrics(m);
                    if (m.heightPixels > 0 && m.widthPixels > 0) {
                        return (float) m.widthPixels / (float) m.heightPixels;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return 2.0f;
    }

    private static float normalizeAngleDelta(float d) {
        while (d > Math.PI) d -= (float) (2.0 * Math.PI);
        while (d < -Math.PI) d += (float) (2.0 * Math.PI);
        return d;
    }

    private static void dispatchTouchDown(String id, float xNorm, float yNorm) {
        if (ShizukuBridge.isTouchInjectorActive()) {
            ShizukuBridge.sendTouchDown(id, xNorm, yNorm);
            return;
        }
        Toe3kGamepadService svc = Toe3kGamepadService.instance;
        if (svc != null) svc.setTouchDown(id, xNorm, yNorm);
    }

    private static void dispatchTouchMove(String id, float xNorm, float yNorm) {
        if (ShizukuBridge.isTouchInjectorActive()) {
            ShizukuBridge.sendTouchMove(id, xNorm, yNorm);
            return;
        }
        Toe3kGamepadService svc = Toe3kGamepadService.instance;
        if (svc != null) svc.moveTouch(id, xNorm, yNorm);
    }

    private static void dispatchTouchUp(String id) {
        if (ShizukuBridge.isTouchInjectorActive()) {
            ShizukuBridge.sendTouchUp(id);
            return;
        }
        Toe3kGamepadService svc = Toe3kGamepadService.instance;
        if (svc != null) svc.releaseTouch(id);
    }

    private static float rescaleDeadzone(float v, float dz) {
        float abs = Math.abs(v);
        if (abs <= dz) return 0f;
        float norm = (abs - dz) / Math.max(0.01f, 1f - dz);
        return Math.copySign(Math.min(1f, norm), v);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    private static void notifyTester() {
        TesterListener l = testerListener;
        if (l != null) {
            l.onTesterEvent(lastInputLabel, lastLx, lastLy, lastRx, lastRy);
        }
    }
}

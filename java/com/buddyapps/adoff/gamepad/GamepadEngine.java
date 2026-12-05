package com.buddyapps.adoff.gamepad;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.KeyEvent;

import java.util.HashSet;
import java.util.Set;

/**
 * Coordinates gamepad digital keys (from IME or Shizuku/evgrab) and analog axes
 * to dispatch smooth multi-touch controls via TouchInjectorDaemon (preferred) or AccessibilityService.
 */
public final class GamepadEngine {

    public interface TesterListener {
        void onTesterEvent(String lastButton, float lx, float ly, float rx, float ry);
    }

    private static final long STEER_CENTER_RELEASE_DELAY_MS = 140L;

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
    private static final Set<String> activeDigitalButtons = new HashSet<String>();

    private static final Runnable releaseLeftTask = new Runnable() {
        @Override
        public void run() {
            synchronized (stickLock) {
                leftReleaseScheduled = false;
                if (leftStickActive) {
                    leftStickActive = false;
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
        // When Shizuku/evgrab streams directly from /dev/input, avoid duplicate race from IME.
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
            boolean isSteer = (m.type == GamepadConfig.TYPE_STEER_STICK);
            boolean inDeadzone = isSteer ? (Math.abs(x) < dz) : (Math.hypot(x, y) < dz);

            synchronized (stickLock) {
                if (inDeadzone) {
                    if (leftStickActive) {
                        // Keep touch anchored at center briefly so rapid Left <-> Right never drops the wheel.
                        dispatchTouchMove(stickId, m.xNorm, m.yNorm);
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

                float effX = rescaleDeadzone(x, dz);
                float effY = isSteer ? 0f : rescaleDeadzone(y, dz);
                float targetX = clamp(m.xNorm + effX * m.radiusNorm, 0.01f, 0.99f);
                float targetY = clamp(isSteer ? m.yNorm : (m.yNorm + effY * m.radiusNorm), 0.02f, 0.98f);

                if (!leftStickActive) {
                    leftStickActive = true;
                    dispatchTouchDown(stickId, m.xNorm, m.yNorm);
                }
                dispatchTouchMove(stickId, targetX, targetY);
            }
        } else {
            boolean inDeadzone = Math.hypot(x, y) < dz;
            synchronized (stickLock) {
                if (inDeadzone) {
                    if (rightStickActive && !rightReleaseScheduled) {
                        dispatchTouchMove(stickId, m.xNorm, m.yNorm);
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
                    dispatchTouchDown(stickId, m.xNorm, m.yNorm);
                }
                dispatchTouchMove(stickId, targetX, targetY);
            }
        }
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

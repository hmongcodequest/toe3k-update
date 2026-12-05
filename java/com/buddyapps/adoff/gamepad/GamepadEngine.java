package com.buddyapps.adoff.gamepad;

import android.content.Context;
import android.view.KeyEvent;

import java.util.HashSet;
import java.util.Set;

/**
 * Coordinates gamepad digital keys (from IME or Shizuku) and analog axes (from Shizuku)
 * to dispatch touch controls and live tester updates.
 */
public final class GamepadEngine {

    public interface TesterListener {
        void onTesterEvent(String lastButton, float lx, float ly, float rx, float ry);
    }

    private static volatile Context appContext;
    private static volatile TesterListener testerListener;
    private static volatile String lastInputLabel = "-";
    private static volatile float lastLx = 0f, lastLy = 0f, lastRx = 0f, lastRy = 0f;
    private static final Set<String> pressedFromShizuku = new HashSet<String>();
    private static boolean leftStickActive = false;
    private static boolean rightStickActive = false;

    private GamepadEngine() {}

    public static void init(Context c) {
        if (c != null) {
            appContext = c.getApplicationContext();
            GamepadConfig.load(appContext);
        }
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
        // Deduplicate when Shizuku is already streaming this button directly from /dev/input
        if (ShizukuBridge.isStreaming()) {
            synchronized (pressedFromShizuku) {
                if (pressedFromShizuku.contains(id)) return true;
            }
        }
        onDigitalInput(id, isDown, false);
        return GamepadConfig.isMapperEnabled(c);
    }

    public static void onDigitalInput(String id, boolean isDown, boolean fromShizuku) {
        if (fromShizuku) {
            synchronized (pressedFromShizuku) {
                if (isDown) pressedFromShizuku.add(id);
                else pressedFromShizuku.remove(id);
            }
        }
        lastInputLabel = id + (isDown ? " (DOWN)" : " (UP)");
        notifyTester();

        Context ctx = appContext;
        if (ctx == null || !GamepadConfig.isMapperEnabled(ctx)) return;
        Toe3kGamepadService svc = Toe3kGamepadService.instance;
        if (svc == null) return;

        GamepadConfig.ControlMapping m = GamepadConfig.get(ctx, id);
        if (m == null || !m.enabled) return;

        if (isDown) {
            svc.setTouchDown(id, m.xNorm, m.yNorm);
        } else {
            svc.releaseTouch(id);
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
        Toe3kGamepadService svc = Toe3kGamepadService.instance;
        if (svc == null) return;

        GamepadConfig.ControlMapping m = GamepadConfig.get(ctx, stickId);
        if (m == null || !m.enabled) return;

        float dz = GamepadConfig.getDeadzone(ctx);
        if ("STICK_LEFT".equals(stickId)) {
            if (Math.abs(x) < dz && Math.abs(y) < dz) {
                if (leftStickActive) {
                    leftStickActive = false;
                    svc.releaseTouch(stickId);
                }
                return;
            }
            float targetX = m.xNorm + x * m.radiusNorm;
            float targetY = (m.type == GamepadConfig.TYPE_STEER_STICK) ? m.yNorm : (m.yNorm + y * m.radiusNorm);
            if (!leftStickActive) {
                leftStickActive = true;
                svc.setTouchDown(stickId, m.xNorm, m.yNorm);
            }
            svc.moveTouch(stickId, targetX, targetY);
        } else {
            if (Math.abs(x) < dz && Math.abs(y) < dz) {
                if (rightStickActive) {
                    rightStickActive = false;
                    svc.releaseTouch(stickId);
                }
                return;
            }
            float targetX = m.xNorm + x * m.radiusNorm;
            float targetY = m.yNorm + y * m.radiusNorm;
            if (!rightStickActive) {
                rightStickActive = true;
                svc.setTouchDown(stickId, m.xNorm, m.yNorm);
            }
            svc.moveTouch(stickId, targetX, targetY);
        }
    }

    private static void notifyTester() {
        TesterListener l = testerListener;
        if (l != null) {
            l.onTesterEvent(lastInputLabel, lastLx, lastLy, lastRx, lastRy);
        }
    }
}

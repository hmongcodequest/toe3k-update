package com.buddyapps.adoff.gamepad;

import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Privileged (Shizuku/Root) multi-touch MotionEvent injector spawned via app_process.
 * Maintains up to 10 independent touch pointers with zero gesture batching lag or onCancelled drops.
 *
 * Protocol (stdin, line-based, normalized 0..1 coordinates):
 *   D <slotKey> <xNorm> <yNorm>
 *   M <slotKey> <xNorm> <yNorm>
 *   U <slotKey>
 *   R
 *   Q
 */
public final class TouchInjectorDaemon {

    private static final int MAX_POINTERS = 10;
    private static final int INJECT_ASYNC = 0;

    private static final class PointerState {
        final String key;
        final int pointerId;
        float x;
        float y;

        PointerState(String key, int pointerId, float x, float y) {
            this.key = key;
            this.pointerId = pointerId;
            this.x = x;
            this.y = y;
        }
    }

    private static Object inputManagerObj;
    private static Method injectMethod;
    private static Method setDisplayIdMethod;

    private static Object displayManagerGlobalObj;
    private static Method getDisplayInfoMethod;
    private static Field logicalWidthField;
    private static Field logicalHeightField;

    private static int cachedW = 2700;
    private static int cachedH = 1224;
    private static long lastDisplayCheckMs = 0L;

    private static final List<PointerState> active = new ArrayList<PointerState>();
    private static final boolean[] usedIds = new boolean[MAX_POINTERS];
    private static long downTime = 0L;

    private TouchInjectorDaemon() {}

    public static void main(String[] args) {
        if (args != null && args.length >= 2) {
            try {
                cachedW = Math.max(100, Integer.parseInt(args[0]));
                cachedH = Math.max(100, Integer.parseInt(args[1]));
            } catch (Throwable ignored) {}
        }

        if (Looper.myLooper() == null) {
            try { Looper.prepareMainLooper(); } catch (Throwable ignored) {}
        }

        if (!initInjector()) {
            System.out.println("INJECT_ERR no_input_manager");
            System.out.flush();
            return;
        }
        initDisplayReader();
        refreshDisplaySize(true);

        // Smoke-check permission with a harmless no-op? Wait until first event or verify non-null.
        System.out.println("INJECT_READY " + cachedW + " " + cachedH);
        System.out.flush();

        try (BufferedReader br = new BufferedReader(new InputStreamReader(System.in))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                if ("Q".equals(line)) break;
                if ("R".equals(line)) {
                    releaseAll();
                    continue;
                }
                String[] parts = line.split(" ");
                if (parts.length == 2 && "U".equals(parts[0])) {
                    pointerUp(parts[1]);
                } else if (parts.length == 4) {
                    char cmd = parts[0].charAt(0);
                    float xNorm;
                    float yNorm;
                    try {
                        xNorm = Float.parseFloat(parts[2]);
                        yNorm = Float.parseFloat(parts[3]);
                    } catch (Throwable ignored) {
                        continue;
                    }
                    if (cmd == 'D') {
                        pointerDown(parts[1], xNorm, yNorm);
                    } else if (cmd == 'M') {
                        pointerMove(parts[1], xNorm, yNorm);
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            releaseAll();
        }
    }

    private static boolean initInjector() {
        try {
            Method m = MotionEvent.class.getMethod("setDisplayId", int.class);
            setDisplayIdMethod = m;
        } catch (Throwable ignored) {}

        // Android 14+ InputManagerGlobal
        try {
            Class<?> imgClass = Class.forName("android.hardware.input.InputManagerGlobal");
            Object inst = imgClass.getMethod("getInstance").invoke(null);
            Method inj = imgClass.getMethod("injectInputEvent", InputEvent.class, int.class);
            if (inst != null) {
                inputManagerObj = inst;
                injectMethod = inj;
                return true;
            }
        } catch (Throwable ignored) {}

        // Android <= 13 InputManager.getInstance()
        try {
            Class<?> imClass = Class.forName("android.hardware.input.InputManager");
            Object inst = imClass.getMethod("getInstance").invoke(null);
            Method inj = imClass.getMethod("injectInputEvent", InputEvent.class, int.class);
            if (inst != null) {
                inputManagerObj = inst;
                injectMethod = inj;
                return true;
            }
        } catch (Throwable ignored) {}

        // Direct ServiceManager + IInputManager binder fallback
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            IBinder binder = (IBinder) sm.getMethod("getService", String.class).invoke(null, "input");
            if (binder != null) {
                Class<?> stub = Class.forName("android.hardware.input.IInputManager$Stub");
                Object iface = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
                Method inj = iface.getClass().getMethod("injectInputEvent", InputEvent.class, int.class);
                inputManagerObj = iface;
                injectMethod = inj;
                return true;
            }
        } catch (Throwable ignored) {}

        return false;
    }

    private static void initDisplayReader() {
        try {
            Class<?> dmgClass = Class.forName("android.hardware.display.DisplayManagerGlobal");
            displayManagerGlobalObj = dmgClass.getMethod("getInstance").invoke(null);
            if (displayManagerGlobalObj != null) {
                getDisplayInfoMethod = dmgClass.getMethod("getDisplayInfo", int.class);
                Class<?> infoClass = Class.forName("android.view.DisplayInfo");
                logicalWidthField = infoClass.getField("logicalWidth");
                logicalHeightField = infoClass.getField("logicalHeight");
            }
        } catch (Throwable ignored) {}
    }

    private static void refreshDisplaySize(boolean force) {
        if (displayManagerGlobalObj == null || getDisplayInfoMethod == null) return;
        long now = SystemClock.uptimeMillis();
        if (!force && (now - lastDisplayCheckMs) < 180L) return;
        lastDisplayCheckMs = now;
        try {
            Object info = getDisplayInfoMethod.invoke(displayManagerGlobalObj, 0);
            if (info != null) {
                int w = logicalWidthField.getInt(info);
                int h = logicalHeightField.getInt(info);
                if (w > 0 && h > 0) {
                    cachedW = w;
                    cachedH = h;
                }
            }
        } catch (Throwable ignored) {}
    }

    private static int findIndex(String key) {
        for (int i = 0; i < active.size(); i++) {
            if (active.get(i).key.equals(key)) return i;
        }
        return -1;
    }

    private static int allocPointerId() {
        for (int i = 0; i < MAX_POINTERS; i++) {
            if (!usedIds[i]) {
                usedIds[i] = true;
                return i;
            }
        }
        return -1;
    }

    private static float toPxX(float xNorm) {
        float x = xNorm * cachedW;
        return Math.max(2f, Math.min(cachedW - 2f, x));
    }

    private static float toPxY(float yNorm) {
        float y = yNorm * cachedH;
        return Math.max(2f, Math.min(cachedH - 2f, y));
    }

    private static void pointerDown(String key, float xNorm, float yNorm) {
        refreshDisplaySize(active.isEmpty());
        float px = toPxX(xNorm);
        float py = toPxY(yNorm);

        int existing = findIndex(key);
        if (existing >= 0) {
            PointerState st = active.get(existing);
            st.x = px;
            st.y = py;
            injectSnapshot(MotionEvent.ACTION_MOVE, SystemClock.uptimeMillis());
            return;
        }
        if (active.size() >= MAX_POINTERS) return;
        int pid = allocPointerId();
        if (pid < 0) return;

        long now = SystemClock.uptimeMillis();
        active.add(new PointerState(key, pid, px, py));
        int idx = active.size() - 1;
        int action;
        if (active.size() == 1) {
            downTime = now;
            action = MotionEvent.ACTION_DOWN;
        } else {
            action = MotionEvent.ACTION_POINTER_DOWN | (idx << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        }
        injectSnapshot(action, now);
    }

    private static void pointerMove(String key, float xNorm, float yNorm) {
        refreshDisplaySize(false);
        int idx = findIndex(key);
        if (idx < 0) return;

        float px = toPxX(xNorm);
        float py = toPxY(yNorm);
        PointerState st = active.get(idx);
        if (Math.abs(px - st.x) < 0.5f && Math.abs(py - st.y) < 0.5f) return;
        st.x = px;
        st.y = py;
        injectSnapshot(MotionEvent.ACTION_MOVE, SystemClock.uptimeMillis());
    }

    private static void pointerUp(String key) {
        int idx = findIndex(key);
        if (idx < 0) return;

        long now = SystemClock.uptimeMillis();
        PointerState st = active.get(idx);
        if (active.size() == 1) {
            injectSnapshot(MotionEvent.ACTION_UP, now);
            usedIds[st.pointerId] = false;
            active.clear();
        } else {
            int action = MotionEvent.ACTION_POINTER_UP | (idx << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
            injectSnapshot(action, now);
            usedIds[st.pointerId] = false;
            active.remove(idx);
        }
    }

    private static void releaseAll() {
        while (!active.isEmpty()) {
            int last = active.size() - 1;
            PointerState st = active.get(last);
            long now = SystemClock.uptimeMillis();
            if (active.size() == 1) {
                injectSnapshot(MotionEvent.ACTION_UP, now);
                usedIds[st.pointerId] = false;
                active.clear();
            } else {
                int action = MotionEvent.ACTION_POINTER_UP | (last << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
                injectSnapshot(action, now);
                usedIds[st.pointerId] = false;
                active.remove(last);
            }
        }
    }

    private static void injectSnapshot(int action, long eventTime) {
        int count = active.size();
        if (count <= 0) return;
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            PointerState st = active.get(i);
            MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
            p.id = st.pointerId;
            p.toolType = MotionEvent.TOOL_TYPE_FINGER;
            props[i] = p;

            MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
            c.x = st.x;
            c.y = st.y;
            c.pressure = 1.0f;
            c.size = 0.05f;
            c.touchMajor = 14f;
            c.touchMinor = 14f;
            coords[i] = c;
        }
        MotionEvent ev = MotionEvent.obtain(
                downTime, eventTime, action, count, props, coords,
                0, 0, 1.0f, 1.0f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        if (ev == null) return;
        try {
            if (setDisplayIdMethod != null) {
                try { setDisplayIdMethod.invoke(ev, 0); } catch (Throwable ignored) {}
            }
            Object ok = injectMethod.invoke(inputManagerObj, ev, INJECT_ASYNC);
            if (ok instanceof Boolean && !((Boolean) ok)) {
                Log.w("TOE3K_INJ", "injectInputEvent returned false action=" + action);
                System.out.println("INJECT_WARN returned_false action=" + action);
                System.out.flush();
            }
        } catch (Throwable t) {
            String err = String.valueOf(t.getCause() != null ? t.getCause() : t);
            Log.w("TOE3K_INJ", "injectInputEvent failed: " + err);
            System.out.println("INJECT_ERR " + err);
            System.out.flush();
        } finally {
            ev.recycle();
        }
    }
}

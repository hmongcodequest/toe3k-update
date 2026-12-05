package com.buddyapps.adoff.gamepad;

import android.content.Context;
import android.content.Intent;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dependency-free Shizuku Binder IPC client + Root/Shizuku Exclusive evdev grabber (EVIOCGRAB).
 * When Root (or Shizuku UID 0) is available, locks /dev/input/eventX exclusively so games cannot
 * see the physical controller while TOE3K reads all buttons and analog sticks at kernel speed.
 */
public final class ShizukuBridge {

    public static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";
    private static final String DESC_SERVICE = "moe.shizuku.server.IShizukuService";
    private static final String DESC_APP = "moe.shizuku.server.IShizukuApplication";
    private static final String DESC_PROC = "moe.shizuku.server.IRemoteProcess";

    private static final int TX_NEW_PROCESS = IBinder.FIRST_CALL_TRANSACTION + 7;
    private static final int TX_REQUEST_PERMISSION = IBinder.FIRST_CALL_TRANSACTION + 14;
    private static final int TX_CHECK_SELF_PERMISSION = IBinder.FIRST_CALL_TRANSACTION + 15;
    private static final int TX_ATTACH_APPLICATION = IBinder.FIRST_CALL_TRANSACTION + 17;

    private static volatile IBinder serverBinder;
    private static volatile int serverVersion = -1;
    private static volatile int serverUid = -1;
    private static volatile boolean permissionGranted = false;
    private static volatile boolean readingEvents = false;
    private static volatile boolean exclusiveGrabbed = false;
    private static volatile boolean virtualSteerActive = false;
    private static volatile boolean touchInjectorReady = false;
    private static volatile String activeDevicePath = "";
    private static volatile String activeDeviceName = "";
    private static volatile String lastError = "";
    private static Thread readerThread;
    private static IBinder activeProcBinder;
    private static Process activeSuProcess;
    private static OutputStream activeKeepAliveOut;

    private static final Object touchWriteLock = new Object();
    private static Thread touchThread;
    private static IBinder touchProcBinder;
    private static Process touchSuProcess;
    private static OutputStream touchStdin;

    private static final Binder APP_CALLBACK = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == IBinder.FIRST_CALL_TRANSACTION + 1) {
                data.enforceInterface(DESC_APP);
                if (data.readInt() != 0) {
                    Bundle b = Bundle.CREATOR.createFromParcel(data);
                    serverUid = b.getInt("shizuku:attach-reply-uid", -1);
                    serverVersion = b.getInt("shizuku:attach-reply-version", -1);
                    permissionGranted = b.getBoolean("shizuku:attach-reply-permission-granted", false);
                }
                return true;
            }
            if (code == IBinder.FIRST_CALL_TRANSACTION + 2) {
                data.enforceInterface(DESC_APP);
                data.readInt();
                if (data.readInt() != 0) {
                    Bundle b = Bundle.CREATOR.createFromParcel(data);
                    permissionGranted = b.getBoolean("shizuku:request-permission-reply-allowed", false);
                }
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    };

    private static final IBinder.DeathRecipient DEATH = () -> {
        serverBinder = null;
        serverVersion = -1;
        serverUid = -1;
        permissionGranted = false;
        stopAnalogStream();
    };

    private ShizukuBridge() {}

    public static boolean isShizukuInstalled(Context c) {
        try {
            c.getPackageManager().getPackageInfo(SHIZUKU_PKG, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void openShizukuApp(Context c) {
        try {
            Intent i = c.getPackageManager().getLaunchIntentForPackage(SHIZUKU_PKG);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(i);
            }
        } catch (Throwable ignored) {}
    }

    public static void onBinderReceived(IBinder binder, String packageName) {
        if (binder == null || binder == serverBinder) return;
        if (serverBinder != null) {
            try { serverBinder.unlinkToDeath(DEATH, 0); } catch (Throwable ignored) {}
        }
        serverBinder = binder;
        try { binder.linkToDeath(DEATH, 0); } catch (Throwable ignored) {}
        attachApplication(binder, packageName);
    }

    private static void attachApplication(IBinder binder, String packageName) {
        Bundle args = new Bundle();
        args.putInt("shizuku:attach-api-version", 13);
        args.putString("shizuku:attach-package-name", packageName);
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_SERVICE);
            data.writeStrongBinder(APP_CALLBACK);
            data.writeInt(1);
            args.writeToParcel(data, 0);
            binder.transact(TX_ATTACH_APPLICATION, data, reply, 0);
            reply.readException();
        } catch (Throwable t) {
            lastError = t.getMessage() == null ? "attach failed" : t.getMessage();
        } finally {
            reply.recycle();
            data.recycle();
        }
        refreshPermissionStatus();
    }

    public static boolean isBinderAlive() {
        IBinder b = serverBinder;
        return b != null && b.pingBinder();
    }

    public static boolean hasPermission() {
        return isBinderAlive() && permissionGranted;
    }

    public static int getServerUid() { return serverUid; }
    public static int getServerVersion() { return serverVersion; }
    public static boolean isStreaming() { return readingEvents; }
    public static boolean isExclusiveGrabbed() { return readingEvents && exclusiveGrabbed; }
    public static boolean isVirtualSteerActive() { return readingEvents && virtualSteerActive; }
    public static boolean isTouchInjectorActive() { return touchInjectorReady && touchStdin != null; }
    public static String getActiveDeviceName() { return activeDeviceName; }
    public static String getLastError() { return lastError; }

    public static boolean refreshPermissionStatus() {
        IBinder b = serverBinder;
        if (b == null || !b.pingBinder()) return false;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_SERVICE);
            b.transact(TX_CHECK_SELF_PERMISSION, data, reply, 0);
            reply.readException();
            permissionGranted = reply.readInt() != 0;
            return permissionGranted;
        } catch (Throwable t) {
            return permissionGranted;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    public static void requestPermission(Context c) {
        IBinder b = serverBinder;
        if (b == null || !b.pingBinder()) {
            openShizukuApp(c);
            return;
        }
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_SERVICE);
            data.writeInt(201);
            b.transact(TX_REQUEST_PERMISSION, data, reply, 0);
            reply.readException();
        } catch (Throwable t) {
            lastError = t.getMessage() == null ? "permission request failed" : t.getMessage();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static IBinder spawnProcess(String[] cmd) throws RemoteException {
        IBinder b = serverBinder;
        if (b == null || !b.pingBinder()) throw new IllegalStateException("Shizuku binder unavailable");
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_SERVICE);
            data.writeStringArray(cmd);
            data.writeStringArray(null);
            data.writeString(null);
            b.transact(TX_NEW_PROCESS, data, reply, 0);
            reply.readException();
            return reply.readStrongBinder();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static ParcelFileDescriptor getProcFd(IBinder proc, int txOffset) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_PROC);
            proc.transact(IBinder.FIRST_CALL_TRANSACTION + txOffset, data, reply, 0);
            reply.readException();
            if (reply.readInt() != 0) {
                return ParcelFileDescriptor.CREATOR.createFromParcel(reply);
            }
            return null;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static void destroyProc(IBinder proc) {
        if (proc == null) return;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_PROC);
            proc.transact(IBinder.FIRST_CALL_TRANSACTION + 5, data, reply, 0);
        } catch (Throwable ignored) {
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static final class AxisRange {
        final int min;
        final int max;
        AxisRange(int min, int max) { this.min = min; this.max = max; }
        float normalize(int val) {
            if (max <= min) return 0f;
            return ((val - min) / (float) (max - min)) * 2f - 1f;
        }
        float normalizeTrigger(int val) {
            if (max <= min) return 0f;
            return Math.max(0f, Math.min(1f, (val - min) / (float) (max - min)));
        }
    }

    private static final class DeviceDescriptor {
        String path = "";
        String name = "";
        boolean isTouchscreen = false;
        boolean hasGamepadKeys = false;
        boolean hasAbsXy = false;
        final Map<String, AxisRange> axes = new HashMap<String, AxisRange>();
    }

    public static synchronized void startAnalogStream(final Context context) {
        if (readingEvents) return;
        final Context app = context != null ? context.getApplicationContext() : null;
        final boolean wantGrab = app != null && GamepadConfig.isHideFromGame(app);
        final boolean wantUinput = app != null
                && GamepadConfig.getSteerMode(app) == GamepadConfig.STEER_MODE_NATIVE_HYBRID;

        readingEvents = true;
        exclusiveGrabbed = false;
        virtualSteerActive = false;
        lastError = "";

        readerThread = new Thread(() -> {
            boolean everConnected = false;
            try {
                while (readingEvents) {
                    boolean ran = false;
                    // 1. Try native evgrab binary with EVIOCGRAB (+ optional --uinput) via Shizuku UID 0 or su
                    if (app != null && (wantGrab || wantUinput)) {
                        File staged = stageEvgrabBinary(app);
                        if (staged != null && runNativeEvgrab(staged.getAbsolutePath(), wantGrab, wantUinput)) {
                            everConnected = true;
                            ran = true;
                        }
                    }
                    // 2. Fallback: Shizuku getevent stream (no exclusive grab / uinput)
                    if (!ran && readingEvents && hasPermission()) {
                        everConnected = true;
                        runShizukuGetevent();
                    } else if (!ran && !hasPermission() && lastError.isEmpty()) {
                        lastError = "ຕ້ອງການ Root (KernelSU) ຫຼື Shizuku";
                    }

                    if (!readingEvents) break;
                    // Reconnect automatically if controller slept/reconnected or Shizuku is ready
                    if (!everConnected && !hasPermission()) break;
                    try { Thread.sleep(2500L); } catch (InterruptedException ie) { break; }
                }
            } catch (Throwable t) {
                lastError = t.getMessage() == null ? "stream error" : t.getMessage();
            } finally {
                stopAnalogStream();
            }
        }, "toe3k-evgrab");
        readerThread.start();
    }

    private static File stageEvgrabBinary(Context c) {
        try {
            File extDir = c.getExternalFilesDir(null);
            File dst = new File(extDir != null ? extDir : c.getCacheDir(), "evgrab.bin");
            try (InputStream in = c.getAssets().open("evgrab");
                 FileOutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            return dst;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean runNativeEvgrab(String stagedPath, boolean grab, boolean uinput) {
        String tmpBin = "/data/local/tmp/toe3k_evgrab";
        String shellCmd = "pkill -9 -x toe3k_evgrab 2>/dev/null || killall -9 toe3k_evgrab 2>/dev/null || true; "
                + "cp \"" + stagedPath + "\" " + tmpBin
                + " && chmod 755 " + tmpBin
                + " && exec " + tmpBin + (grab ? " --grab" : " --nograb")
                + (uinput ? " --uinput" : "");

        InputStream stdout = null;
        try {
            if (hasPermission() && serverUid == 0) {
                IBinder proc = spawnProcess(new String[]{"sh", "-c", shellCmd});
                activeProcBinder = proc;
                ParcelFileDescriptor outPfd = getProcFd(proc, 1); // getInputStream
                ParcelFileDescriptor inPfd = getProcFd(proc, 0);  // getOutputStream
                if (inPfd != null) activeKeepAliveOut = new ParcelFileDescriptor.AutoCloseOutputStream(inPfd);
                if (outPfd != null) stdout = new ParcelFileDescriptor.AutoCloseInputStream(outPfd);
            } else {
                Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", shellCmd});
                activeSuProcess = p;
                activeKeepAliveOut = p.getOutputStream();
                stdout = p.getInputStream();
            }
        } catch (Throwable t) {
            lastError = "ບໍ່ມີສິດ Root (su): " + t.getMessage();
            return false;
        }

        if (stdout == null) return false;

        Map<Integer, AxisRange> ranges = new HashMap<Integer, AxisRange>();
        float lx = 0f, ly = 0f, rx = 0f, ry = 0f;
        int hatX = 0, hatY = 0;
        boolean l2KeyDown = false, l2AxisDown = false, l2Merged = false;
        boolean r2KeyDown = false, r2AxisDown = false, r2Merged = false;
        boolean dirtyLeft = false, dirtyRight = false;
        boolean gotHeader = false;

        try (BufferedReader br = new BufferedReader(new InputStreamReader(stdout))) {
            String line;
            while (readingEvents && (line = br.readLine()) != null) {
                if (line.startsWith("DEV ")) {
                    gotHeader = true;
                    String rest = line.substring(4);
                    int sp = rest.indexOf(' ');
                    if (sp > 0) {
                        activeDevicePath = rest.substring(0, sp);
                        activeDeviceName = rest.substring(sp + 1);
                    }
                } else if (line.startsWith("R ")) {
                    String[] p = line.split(" ");
                    if (p.length == 4) {
                        int c = Integer.parseInt(p[1]);
                        int mn = Integer.parseInt(p[2]);
                        int mx = Integer.parseInt(p[3]);
                        ranges.put(c, new AxisRange(mn, mx));
                    }
                } else if (line.startsWith("GRABBED ")) {
                    gotHeader = true;
                    exclusiveGrabbed = line.startsWith("GRABBED 1");
                } else if (line.startsWith("UINPUT ")) {
                    virtualSteerActive = line.startsWith("UINPUT 1");
                } else if ("NO_DEVICE".equals(line)) {
                    lastError = "ບໍ່ພົບອຸປະກອນ Gamepad";
                    return false;
                } else if (line.startsWith("K ")) {
                    String[] p = line.split(" ");
                    if (p.length >= 3) {
                        int code = Integer.parseInt(p[1]);
                        int val = Integer.parseInt(p[2]);
                        if (val != 2) { // ignore repeat=2
                            boolean down = val != 0;
                            if (code == 312) { // BTN_TL2
                                l2KeyDown = down;
                                boolean merged = l2KeyDown || l2AxisDown;
                                if (merged != l2Merged) {
                                    l2Merged = merged;
                                    GamepadEngine.onDigitalInput("BTN_L2", merged, true);
                                }
                            } else if (code == 313) { // BTN_TR2
                                r2KeyDown = down;
                                boolean merged = r2KeyDown || r2AxisDown;
                                if (merged != r2Merged) {
                                    r2Merged = merged;
                                    GamepadEngine.onDigitalInput("BTN_R2", merged, true);
                                }
                            } else {
                                String id = mapKernelKeyCode(code);
                                if (id != null) {
                                    GamepadEngine.onDigitalInput(id, down, true);
                                }
                            }
                        }
                    }
                } else if (line.startsWith("A ")) {
                    String[] p = line.split(" ");
                    if (p.length >= 3) {
                        int code = Integer.parseInt(p[1]);
                        int val = Integer.parseInt(p[2]);
                        AxisRange r = ranges.get(code);
                        if (code == 0) { // ABS_X
                            lx = r != null ? r.normalize(val) : (val / 32767f);
                            dirtyLeft = true;
                        } else if (code == 1) { // ABS_Y
                            ly = r != null ? r.normalize(val) : (val / 32767f);
                            dirtyLeft = true;
                        } else if (code == 2 || code == 3) { // ABS_Z / ABS_RX
                            rx = r != null ? r.normalize(val) : (val / 32767f);
                            dirtyRight = true;
                        } else if (code == 4 || code == 5) { // ABS_RY / ABS_RZ
                            ry = r != null ? r.normalize(val) : (val / 32767f);
                            dirtyRight = true;
                        } else if (code == 10) { // ABS_BRAKE -> L2
                            float t = r != null ? r.normalizeTrigger(val) : (val / 255f);
                            l2AxisDown = l2AxisDown ? (t > 0.25f) : (t > 0.35f);
                            boolean merged = l2KeyDown || l2AxisDown;
                            if (merged != l2Merged) {
                                l2Merged = merged;
                                GamepadEngine.onDigitalInput("BTN_L2", merged, true);
                            }
                        } else if (code == 9) { // ABS_GAS -> R2
                            float t = r != null ? r.normalizeTrigger(val) : (val / 255f);
                            r2AxisDown = r2AxisDown ? (t > 0.25f) : (t > 0.35f);
                            boolean merged = r2KeyDown || r2AxisDown;
                            if (merged != r2Merged) {
                                r2Merged = merged;
                                GamepadEngine.onDigitalInput("BTN_R2", merged, true);
                            }
                        } else if (code == 16) { // ABS_HAT0X
                            if (hatX != -1 && val < 0) GamepadEngine.onDigitalInput("DPAD_LEFT", true, true);
                            else if (hatX == -1 && val >= 0) GamepadEngine.onDigitalInput("DPAD_LEFT", false, true);
                            if (hatX != 1 && val > 0) GamepadEngine.onDigitalInput("DPAD_RIGHT", true, true);
                            else if (hatX == 1 && val <= 0) GamepadEngine.onDigitalInput("DPAD_RIGHT", false, true);
                            hatX = val < 0 ? -1 : (val > 0 ? 1 : 0);
                        } else if (code == 17) { // ABS_HAT0Y
                            if (hatY != -1 && val < 0) GamepadEngine.onDigitalInput("DPAD_UP", true, true);
                            else if (hatY == -1 && val >= 0) GamepadEngine.onDigitalInput("DPAD_UP", false, true);
                            if (hatY != 1 && val > 0) GamepadEngine.onDigitalInput("DPAD_DOWN", true, true);
                            else if (hatY == 1 && val <= 0) GamepadEngine.onDigitalInput("DPAD_DOWN", false, true);
                            hatY = val < 0 ? -1 : (val > 0 ? 1 : 0);
                        }
                    }
                } else if ("S".equals(line)) {
                    if (dirtyLeft) {
                        GamepadEngine.onStickInput("STICK_LEFT", lx, ly);
                        dirtyLeft = false;
                    }
                    if (dirtyRight) {
                        GamepadEngine.onStickInput("STICK_RIGHT", rx, ry);
                        dirtyRight = false;
                    }
                }
            }
        } catch (Throwable t) {
            if (!gotHeader) lastError = "ຕ້ອງການ Root (KernelSU)";
        } finally {
            exclusiveGrabbed = false;
            virtualSteerActive = false;
            GamepadEngine.releaseAllInputs();
        }
        return gotHeader;
    }

    private static void runShizukuGetevent() throws Exception {
        DeviceDescriptor dev = findGamepadDevice();
        if (dev == null) {
            lastError = "ບໍ່ພົບອຸປະກອນ Gamepad ໃນ /dev/input";
            return;
        }
        activeDevicePath = dev.path;
        activeDeviceName = dev.name;

        IBinder proc = spawnProcess(new String[]{"getevent", "-l", dev.path});
        activeProcBinder = proc;
        ParcelFileDescriptor pfd = getProcFd(proc, 1);
        if (pfd == null) {
            lastError = "ເປີດ getevent stream ບໍ່ສຳເລັດ";
            destroyProc(proc);
            return;
        }

        float lx = 0f, ly = 0f, rx = 0f, ry = 0f;
        int hatX = 0, hatY = 0;
        boolean l2Down = false, r2Down = false;
        boolean dirtyLeft = false, dirtyRight = false;

        Pattern linePat = Pattern.compile("^(EV_\\S+)\\s+(\\S+)\\s+(\\S+)$");
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(pfd)))) {
            String line;
            while (readingEvents && (line = br.readLine()) != null) {
                Matcher m = linePat.matcher(line.trim());
                if (!m.matches()) continue;
                String type = m.group(1);
                String code = m.group(2);
                String valStr = m.group(3);

                if ("EV_KEY".equals(type)) {
                    boolean down = "DOWN".equalsIgnoreCase(valStr);
                    String mappedId = mapEvKey(code);
                    if (mappedId != null) GamepadEngine.onDigitalInput(mappedId, down, true);
                } else if ("EV_ABS".equals(type)) {
                    int val;
                    try { val = (int) Long.parseLong(valStr, 16); } catch (Throwable ignored) { continue; }
                    AxisRange r = dev.axes.get(code);
                    if ("ABS_X".equals(code)) { lx = r != null ? r.normalize(val) : (val / 32767f); dirtyLeft = true; }
                    else if ("ABS_Y".equals(code)) { ly = r != null ? r.normalize(val) : (val / 32767f); dirtyLeft = true; }
                    else if ("ABS_Z".equals(code) || "ABS_RX".equals(code)) { rx = r != null ? r.normalize(val) : (val / 32767f); dirtyRight = true; }
                    else if ("ABS_RZ".equals(code) || "ABS_RY".equals(code)) { ry = r != null ? r.normalize(val) : (val / 32767f); dirtyRight = true; }
                    else if ("ABS_BRAKE".equals(code)) {
                        float t = r != null ? r.normalizeTrigger(val) : (val / 255f);
                        boolean nowDown = t > 0.35f;
                        if (nowDown != l2Down) { l2Down = nowDown; GamepadEngine.onDigitalInput("BTN_L2", nowDown, true); }
                    } else if ("ABS_GAS".equals(code)) {
                        float t = r != null ? r.normalizeTrigger(val) : (val / 255f);
                        boolean nowDown = t > 0.35f;
                        if (nowDown != r2Down) { r2Down = nowDown; GamepadEngine.onDigitalInput("BTN_R2", nowDown, true); }
                    } else if ("ABS_HAT0X".equals(code)) {
                        if (hatX != -1 && val < 0) GamepadEngine.onDigitalInput("DPAD_LEFT", true, true);
                        else if (hatX == -1 && val >= 0) GamepadEngine.onDigitalInput("DPAD_LEFT", false, true);
                        if (hatX != 1 && val > 0) GamepadEngine.onDigitalInput("DPAD_RIGHT", true, true);
                        else if (hatX == 1 && val <= 0) GamepadEngine.onDigitalInput("DPAD_RIGHT", false, true);
                        hatX = val < 0 ? -1 : (val > 0 ? 1 : 0);
                    } else if ("ABS_HAT0Y".equals(code)) {
                        if (hatY != -1 && val < 0) GamepadEngine.onDigitalInput("DPAD_UP", true, true);
                        else if (hatY == -1 && val >= 0) GamepadEngine.onDigitalInput("DPAD_UP", false, true);
                        if (hatY != 1 && val > 0) GamepadEngine.onDigitalInput("DPAD_DOWN", true, true);
                        else if (hatY == 1 && val <= 0) GamepadEngine.onDigitalInput("DPAD_DOWN", false, true);
                        hatY = val < 0 ? -1 : (val > 0 ? 1 : 0);
                    }
                } else if ("EV_SYN".equals(type)) {
                    if (dirtyLeft) { GamepadEngine.onStickInput("STICK_LEFT", lx, ly); dirtyLeft = false; }
                    if (dirtyRight) { GamepadEngine.onStickInput("STICK_RIGHT", rx, ry); dirtyRight = false; }
                }
            }
        }
    }

    public static synchronized void stopAnalogStream() {
        readingEvents = false;
        exclusiveGrabbed = false;
        virtualSteerActive = false;
        OutputStream os = activeKeepAliveOut;
        activeKeepAliveOut = null;
        if (os != null) {
            try { os.close(); } catch (Throwable ignored) {}
        }
        Process su = activeSuProcess;
        activeSuProcess = null;
        if (su != null) {
            try { su.destroy(); } catch (Throwable ignored) {}
        }
        IBinder p = activeProcBinder;
        activeProcBinder = null;
        if (p != null) destroyProc(p);
        Thread t = readerThread;
        readerThread = null;
        if (t != null) t.interrupt();
        activeDevicePath = "";
    }

    public static synchronized void startTouchInjector(final Context context) {
        if (touchThread != null && touchThread.isAlive()) return;
        if (context == null) return;
        final Context app = context.getApplicationContext();
        final String apkPath = app.getApplicationInfo().sourceDir;
        if (apkPath == null || apkPath.isEmpty()) return;

        touchInjectorReady = false;
        touchThread = new Thread(() -> {
            InputStream stdout = null;
            try {
                String cmd = "CLASSPATH=\"" + apkPath + "\" exec app_process /system/bin "
                        + "com.buddyapps.adoff.gamepad.TouchInjectorDaemon";
                if (hasPermission()) {
                    IBinder proc = spawnProcess(new String[]{"sh", "-c", cmd});
                    touchProcBinder = proc;
                    ParcelFileDescriptor outPfd = getProcFd(proc, 1);
                    ParcelFileDescriptor inPfd = getProcFd(proc, 0);
                    if (inPfd != null) touchStdin = new ParcelFileDescriptor.AutoCloseOutputStream(inPfd);
                    if (outPfd != null) stdout = new ParcelFileDescriptor.AutoCloseInputStream(outPfd);
                } else {
                    Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                    touchSuProcess = p;
                    touchStdin = p.getOutputStream();
                    stdout = p.getInputStream();
                }
                if (stdout == null) return;
                int warnCount = 0;
                try (BufferedReader br = new BufferedReader(new InputStreamReader(stdout))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.startsWith("INJECT_READY")) {
                            touchInjectorReady = true;
                            warnCount = 0;
                        } else if (line.startsWith("INJECT_WARN")) {
                            warnCount++;
                            if (warnCount >= 3) {
                                touchInjectorReady = false;
                                lastError = line;
                            }
                        } else if (line.startsWith("INJECT_ERR")) {
                            touchInjectorReady = false;
                            lastError = line;
                            break;
                        }
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                touchInjectorReady = false;
                stopTouchInjector();
            }
        }, "toe3k-touchinj");
        touchThread.start();
    }

    public static synchronized void stopTouchInjector() {
        touchInjectorReady = false;
        synchronized (touchWriteLock) {
            OutputStream os = touchStdin;
            touchStdin = null;
            if (os != null) {
                try {
                    os.write("R\nQ\n".getBytes("UTF-8"));
                    os.flush();
                } catch (Throwable ignored) {}
                try { os.close(); } catch (Throwable ignored) {}
            }
        }
        Process su = touchSuProcess;
        touchSuProcess = null;
        if (su != null) {
            try { su.destroy(); } catch (Throwable ignored) {}
        }
        IBinder b = touchProcBinder;
        touchProcBinder = null;
        if (b != null) destroyProc(b);
        Thread t = touchThread;
        touchThread = null;
        if (t != null && t != Thread.currentThread()) t.interrupt();
    }

    public static void sendTouchDown(String id, float xNorm, float yNorm) {
        writeTouchCmd(String.format(java.util.Locale.US, "D %s %.4f %.4f\n", id, xNorm, yNorm));
    }

    public static void sendTouchMove(String id, float xNorm, float yNorm) {
        writeTouchCmd(String.format(java.util.Locale.US, "M %s %.4f %.4f\n", id, xNorm, yNorm));
    }

    public static void sendTouchUp(String id) {
        writeTouchCmd("U " + id + "\n");
    }

    public static void sendTouchReleaseAll() {
        writeTouchCmd("R\n");
    }

    private static void writeTouchCmd(String cmd) {
        synchronized (touchWriteLock) {
            OutputStream os = touchStdin;
            if (os == null || !touchInjectorReady) return;
            try {
                os.write(cmd.getBytes("UTF-8"));
                os.flush();
            } catch (Throwable t) {
                touchInjectorReady = false;
            }
        }
    }

    public static boolean enableGamepadImePrivileged(Context c) {
        if (c == null) return false;
        String imeId = c.getPackageName() + "/.gamepad.Toe3kGamepadIme";
        String cmd = "ime enable " + imeId;
        try {
            if (hasPermission()) {
                IBinder proc = spawnProcess(new String[]{"sh", "-c", cmd});
                ParcelFileDescriptor pfd = getProcFd(proc, 1);
                if (pfd != null) {
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(pfd)))) {
                        while (br.readLine() != null) {}
                    }
                }
                destroyProc(proc);
            } else {
                Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                p.waitFor();
            }
        } catch (Throwable ignored) {}
        return Toe3kGamepadIme.isImeEnabled(c);
    }

    private static DeviceDescriptor findGamepadDevice() throws Exception {
        IBinder proc = spawnProcess(new String[]{"getevent", "-lp"});
        ParcelFileDescriptor pfd = getProcFd(proc, 1);
        if (pfd == null) {
            destroyProc(proc);
            return null;
        }
        List<DeviceDescriptor> list = new ArrayList<DeviceDescriptor>();
        DeviceDescriptor cur = null;
        Pattern absPat = Pattern.compile("(ABS_\\S+)\\s*:.*?min\\s+(-?\\d+),\\s+max\\s+(-?\\d+)");
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(pfd)))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("add device")) {
                    int idx = line.indexOf("/dev/input/");
                    cur = new DeviceDescriptor();
                    if (idx >= 0) cur.path = line.substring(idx).trim();
                    list.add(cur);
                } else if (cur != null) {
                    String t = line.trim();
                    if (t.startsWith("name:")) {
                        cur.name = t.substring(5).trim().replace("\"", "");
                    } else if (t.contains("INPUT_PROP_DIRECT") || t.contains("ABS_MT_POSITION_X")) {
                        cur.isTouchscreen = true;
                    } else if (t.contains("BTN_SOUTH") || t.contains("BTN_GAMEPAD") || t.contains("BTN_A")) {
                        cur.hasGamepadKeys = true;
                    }
                    if (t.contains("ABS_X")) cur.hasAbsXy = true;
                    Matcher m = absPat.matcher(t);
                    if (m.find()) {
                        try {
                            int min = Integer.parseInt(m.group(2));
                            int max = Integer.parseInt(m.group(3));
                            cur.axes.put(m.group(1), new AxisRange(min, max));
                        } catch (Throwable ignored) {}
                    }
                }
            }
        } finally {
            destroyProc(proc);
        }
        for (DeviceDescriptor d : list) {
            if (!d.isTouchscreen && !d.name.startsWith("TOE3K") && d.hasGamepadKeys && !d.path.isEmpty()) return d;
        }
        for (DeviceDescriptor d : list) {
            if (!d.isTouchscreen && !d.name.startsWith("TOE3K") && d.hasAbsXy && !d.path.isEmpty()) return d;
        }
        return null;
    }

    private static String mapKernelKeyCode(int code) {
        switch (code) {
            case 304: return "BTN_A";      // BTN_SOUTH
            case 305: return "BTN_B";      // BTN_EAST
            case 307: return "BTN_X";      // BTN_NORTH
            case 308: return "BTN_Y";      // BTN_WEST
            case 310: return "BTN_L1";     // BTN_TL
            case 311: return "BTN_R1";     // BTN_TR
            case 312: return "BTN_L2";     // BTN_TL2
            case 313: return "BTN_R2";     // BTN_TR2
            case 314: return "BTN_SELECT"; // BTN_SELECT
            case 315: return "BTN_START";  // BTN_START
            case 317: return "BTN_L3";     // BTN_THUMBL
            case 318: return "BTN_R3";     // BTN_THUMBR
            case 544: case 103: return "DPAD_UP";
            case 545: case 108: return "DPAD_DOWN";
            case 546: case 105: return "DPAD_LEFT";
            case 547: case 106: return "DPAD_RIGHT";
            default: return null;
        }
    }

    private static String mapEvKey(String evName) {
        if ("BTN_SOUTH".equals(evName) || "BTN_A".equals(evName)) return "BTN_A";
        if ("BTN_EAST".equals(evName) || "BTN_B".equals(evName)) return "BTN_B";
        if ("BTN_NORTH".equals(evName) || "BTN_X".equals(evName)) return "BTN_X";
        if ("BTN_WEST".equals(evName) || "BTN_Y".equals(evName)) return "BTN_Y";
        if ("BTN_TL".equals(evName)) return "BTN_L1";
        if ("BTN_TR".equals(evName)) return "BTN_R1";
        if ("BTN_TL2".equals(evName)) return "BTN_L2";
        if ("BTN_TR2".equals(evName)) return "BTN_R2";
        if ("BTN_START".equals(evName)) return "BTN_START";
        if ("BTN_SELECT".equals(evName)) return "BTN_SELECT";
        if ("BTN_THUMBL".equals(evName)) return "BTN_L3";
        if ("BTN_THUMBR".equals(evName)) return "BTN_R3";
        if ("BTN_DPAD_UP".equals(evName) || "KEY_UP".equals(evName)) return "DPAD_UP";
        if ("BTN_DPAD_DOWN".equals(evName) || "KEY_DOWN".equals(evName)) return "DPAD_DOWN";
        if ("BTN_DPAD_LEFT".equals(evName) || "KEY_LEFT".equals(evName)) return "DPAD_LEFT";
        if ("BTN_DPAD_RIGHT".equals(evName) || "KEY_RIGHT".equals(evName)) return "DPAD_RIGHT";
        return null;
    }
}

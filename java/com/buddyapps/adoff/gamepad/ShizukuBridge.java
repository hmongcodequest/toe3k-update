package com.buddyapps.adoff.gamepad;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dependency-free Shizuku Binder IPC client + real-time /dev/input gamepad event reader.
 * Reads full analog joystick axes (EV_ABS) and digital buttons (EV_KEY) via getevent under shell UID 2000.
 */
public final class ShizukuBridge {

    public static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";
    private static final String DESC_SERVICE = "moe.shizuku.server.IShizukuService";
    private static final String DESC_APP = "moe.shizuku.server.IShizukuApplication";
    private static final String DESC_PROC = "moe.shizuku.server.IRemoteProcess";

    private static final int TX_GET_VERSION = IBinder.FIRST_CALL_TRANSACTION + 2;
    private static final int TX_GET_UID = IBinder.FIRST_CALL_TRANSACTION + 3;
    private static final int TX_NEW_PROCESS = IBinder.FIRST_CALL_TRANSACTION + 7;
    private static final int TX_REQUEST_PERMISSION = IBinder.FIRST_CALL_TRANSACTION + 14;
    private static final int TX_CHECK_SELF_PERMISSION = IBinder.FIRST_CALL_TRANSACTION + 15;
    private static final int TX_ATTACH_APPLICATION = IBinder.FIRST_CALL_TRANSACTION + 17;

    private static volatile IBinder serverBinder;
    private static volatile int serverVersion = -1;
    private static volatile int serverUid = -1;
    private static volatile boolean permissionGranted = false;
    private static volatile boolean readingEvents = false;
    private static volatile String activeDevicePath = "";
    private static volatile String activeDeviceName = "";
    private static volatile String lastError = "";
    private static Thread readerThread;
    private static IBinder activeProcBinder;

    private static final Binder APP_CALLBACK = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == IBinder.FIRST_CALL_TRANSACTION + 1) { // bindApplication
                data.enforceInterface(DESC_APP);
                if (data.readInt() != 0) {
                    Bundle b = Bundle.CREATOR.createFromParcel(data);
                    serverUid = b.getInt("shizuku:attach-reply-uid", -1);
                    serverVersion = b.getInt("shizuku:attach-reply-version", -1);
                    permissionGranted = b.getBoolean("shizuku:attach-reply-permission-granted", false);
                }
                return true;
            }
            if (code == IBinder.FIRST_CALL_TRANSACTION + 2) { // dispatchRequestPermissionResult
                data.enforceInterface(DESC_APP);
                data.readInt(); // requestCode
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
        try {
            binder.linkToDeath(DEATH, 0);
        } catch (Throwable ignored) {}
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

    private static ParcelFileDescriptor getProcInput(IBinder proc) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_PROC);
            proc.transact(IBinder.FIRST_CALL_TRANSACTION + 1, data, reply, 0);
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

    public static synchronized void startAnalogStream() {
        if (readingEvents || !hasPermission()) return;
        readingEvents = true;
        lastError = "";
        readerThread = new Thread(() -> {
            try {
                DeviceDescriptor dev = findGamepadDevice();
                if (dev == null) {
                    lastError = "ບໍ່ພົບອຸປະກອນ Gamepad ໃນ /dev/input";
                    readingEvents = false;
                    return;
                }
                activeDevicePath = dev.path;
                activeDeviceName = dev.name;

                IBinder proc = spawnProcess(new String[]{"getevent", "-l", dev.path});
                activeProcBinder = proc;
                ParcelFileDescriptor pfd = getProcInput(proc);
                if (pfd == null) {
                    lastError = "ເປີດ getevent stream ບໍ່ສຳເລັດ";
                    destroyProc(proc);
                    readingEvents = false;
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
                            if (mappedId != null) {
                                GamepadEngine.onDigitalInput(mappedId, down, true);
                            }
                        } else if ("EV_ABS".equals(type)) {
                            int val;
                            try {
                                val = (int) Long.parseLong(valStr, 16);
                            } catch (Throwable ignored) {
                                continue;
                            }
                            AxisRange r = dev.axes.get(code);
                            if ("ABS_X".equals(code)) {
                                lx = r != null ? r.normalize(val) : (val / 32767f);
                                dirtyLeft = true;
                            } else if ("ABS_Y".equals(code)) {
                                ly = r != null ? r.normalize(val) : (val / 32767f);
                                dirtyLeft = true;
                            } else if ("ABS_Z".equals(code) || "ABS_RX".equals(code)) {
                                rx = r != null ? r.normalize(val) : (val / 32767f);
                                dirtyRight = true;
                            } else if ("ABS_RZ".equals(code) || "ABS_RY".equals(code)) {
                                ry = r != null ? r.normalize(val) : (val / 32767f);
                                dirtyRight = true;
                            } else if ("ABS_BRAKE".equals(code)) {
                                float t = r != null ? r.normalizeTrigger(val) : (val / 255f);
                                boolean nowDown = t > 0.35f;
                                if (nowDown != l2Down) {
                                    l2Down = nowDown;
                                    GamepadEngine.onDigitalInput("BTN_L2", nowDown, true);
                                }
                            } else if ("ABS_GAS".equals(code)) {
                                float t = r != null ? r.normalizeTrigger(val) : (val / 255f);
                                boolean nowDown = t > 0.35f;
                                if (nowDown != r2Down) {
                                    r2Down = nowDown;
                                    GamepadEngine.onDigitalInput("BTN_R2", nowDown, true);
                                }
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
                }
            } catch (Throwable t) {
                lastError = t.getMessage() == null ? "getevent error" : t.getMessage();
            } finally {
                stopAnalogStream();
            }
        }, "toe3k-shizuku-ev");
        readerThread.start();
    }

    public static synchronized void stopAnalogStream() {
        readingEvents = false;
        IBinder p = activeProcBinder;
        activeProcBinder = null;
        if (p != null) destroyProc(p);
        Thread t = readerThread;
        readerThread = null;
        if (t != null) t.interrupt();
        activeDevicePath = "";
    }

    private static DeviceDescriptor findGamepadDevice() throws Exception {
        IBinder proc = spawnProcess(new String[]{"getevent", "-lp"});
        ParcelFileDescriptor pfd = getProcInput(proc);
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
            if (!d.isTouchscreen && d.hasGamepadKeys && !d.path.isEmpty()) return d;
        }
        for (DeviceDescriptor d : list) {
            if (!d.isTouchscreen && d.hasAbsXy && !d.path.isEmpty()) return d;
        }
        return null;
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

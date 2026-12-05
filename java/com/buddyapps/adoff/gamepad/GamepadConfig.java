package com.buddyapps.adoff.gamepad;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Persists gamepad-to-touchscreen control mappings (normalized 0..1 coordinates for landscape driving)
 * plus mapper/Shizuku settings for Truckers of Europe 3.
 */
public final class GamepadConfig {

    private static final String PREFS = "toe3k_gamepad_prefs";
    private static final String KEY_ENABLED = "mapper_enabled";
    private static final String KEY_SHIZUKU_ANALOG = "shizuku_analog_enabled";
    private static final String KEY_HIDE_FROM_GAME = "hide_from_game";
    private static final String KEY_STEER_MODE = "steer_mode";
    private static final String KEY_MAPPINGS = "mappings_json";
    private static final String KEY_DEADZONE = "stick_deadzone_pct";

    public static final int TYPE_TAP_HOLD = 0;
    public static final int TYPE_STEER_STICK = 1;
    public static final int TYPE_CAMERA_STICK = 2;

    public static final int STEER_MODE_NATIVE_HYBRID = 0;
    public static final int STEER_MODE_WHEEL_360 = 1;
    public static final int STEER_MODE_BUTTONS = 2;

    public static final class ControlMapping {
        public final String id;
        public String label;
        public String desc;
        public int type;
        public float xNorm;
        public float yNorm;
        public float radiusNorm;
        public boolean enabled;

        public ControlMapping(String id, String label, String desc, int type,
                              float xNorm, float yNorm, float radiusNorm, boolean enabled) {
            this.id = id;
            this.label = label;
            this.desc = desc;
            this.type = type;
            this.xNorm = xNorm;
            this.yNorm = yNorm;
            this.radiusNorm = radiusNorm;
            this.enabled = enabled;
        }
    }

    private static final Map<String, ControlMapping> mappings = new LinkedHashMap<String, ControlMapping>();
    private static volatile boolean loaded = false;
    private static volatile boolean mapperEnabled = false;
    private static volatile boolean shizukuAnalogEnabled = true;
    private static volatile boolean hideFromGame = true;
    private static volatile int steerMode = STEER_MODE_NATIVE_HYBRID;
    private static volatile float deadzone = 0.14f;

    private GamepadConfig() {}

    public static synchronized void load(Context c) {
        if (loaded || c == null) return;
        SharedPreferences sp = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        mapperEnabled = sp.getBoolean(KEY_ENABLED, false);
        shizukuAnalogEnabled = sp.getBoolean(KEY_SHIZUKU_ANALOG, true);
        hideFromGame = sp.getBoolean(KEY_HIDE_FROM_GAME, true);
        steerMode = sp.getInt(KEY_STEER_MODE, STEER_MODE_NATIVE_HYBRID);
        deadzone = Math.max(0.05f, Math.min(0.40f, sp.getInt(KEY_DEADZONE, 14) / 100f));
        String raw = sp.getString(KEY_MAPPINGS, "");
        if (raw != null && !raw.isEmpty()) {
            try {
                parseJson(raw);
                loaded = true;
                return;
            } catch (Throwable ignored) {}
        }
        initDefaultPreset();
        loaded = true;
    }

    private static void initDefaultPreset() {
        mappings.clear();
        // Pre-positioned for Truckers of Europe 3 landscape layout (editable via Floating Overlay)
        addDefault("STICK_LEFT", "LS ⟲", "Analog ພວງມາໄລ (ລ້ຽວ)", TYPE_STEER_STICK, 0.15f, 0.72f, 0.11f, true);
        addDefault("STICK_RIGHT", "RS 👁", "Analog ຫັນມຸມກ້ອງ", TYPE_CAMERA_STICK, 0.55f, 0.45f, 0.14f, false);
        addDefault("BTN_R2", "R2", "ຄັນເລັ່ງ (Gas)", TYPE_TAP_HOLD, 0.91f, 0.76f, 0.05f, true);
        addDefault("BTN_L2", "L2", "ເບຣກ / ຖອຍຫຼັງ (Brake)", TYPE_TAP_HOLD, 0.76f, 0.79f, 0.05f, true);
        addDefault("BTN_A", "A", "ຄັນເລັ່ງສຳຮອງ / OK", TYPE_TAP_HOLD, 0.84f, 0.88f, 0.05f, true);
        addDefault("BTN_B", "B", "ເບຣກມື (Handbrake)", TYPE_TAP_HOLD, 0.79f, 0.54f, 0.05f, true);
        addDefault("BTN_X", "X", "ປ່ຽນເກຍ (Gear)", TYPE_TAP_HOLD, 0.92f, 0.50f, 0.05f, true);
        addDefault("BTN_Y", "Y", "ມຸມກ້ອງ (Camera)", TYPE_TAP_HOLD, 0.86f, 0.18f, 0.05f, true);
        addDefault("BTN_L1", "L1", "ໄຟລ້ຽວຊ້າຍ", TYPE_TAP_HOLD, 0.08f, 0.46f, 0.05f, true);
        addDefault("BTN_R1", "R1", "ໄຟລ້ຽວຂວາ", TYPE_TAP_HOLD, 0.20f, 0.46f, 0.05f, true);
        addDefault("DPAD_UP", "▲", "ໄຟໜ້າ / ໄຟສູງ", TYPE_TAP_HOLD, 0.67f, 0.18f, 0.05f, true);
        addDefault("DPAD_DOWN", "▼", "ແກ (Horn)", TYPE_TAP_HOLD, 0.14f, 0.25f, 0.05f, true);
        addDefault("DPAD_LEFT", "◀", "ລ້ຽວຊ້າຍ (D-Pad)", TYPE_TAP_HOLD, 0.08f, 0.73f, 0.05f, false);
        addDefault("DPAD_RIGHT", "▶", "ລ້ຽວຂວາ (D-Pad)", TYPE_TAP_HOLD, 0.22f, 0.73f, 0.05f, false);
        addDefault("BTN_START", "START", "ສະຕາດເຄື່ອງ (Engine)", TYPE_TAP_HOLD, 0.50f, 0.18f, 0.05f, true);
        addDefault("BTN_SELECT", "SEL", "ປັດນ້ຳຝົນ (Wipers)", TYPE_TAP_HOLD, 0.76f, 0.18f, 0.05f, false);
    }

    private static void addDefault(String id, String label, String desc, int type,
                                   float x, float y, float r, boolean enabled) {
        mappings.put(id, new ControlMapping(id, label, desc, type, x, y, r, enabled));
    }

    public static synchronized void resetToDefault(Context c) {
        initDefaultPreset();
        loaded = true;
        save(c);
    }

    public static synchronized List<ControlMapping> getAll(Context c) {
        load(c);
        return new ArrayList<ControlMapping>(mappings.values());
    }

    public static synchronized ControlMapping get(Context c, String id) {
        load(c);
        return mappings.get(id);
    }

    public static synchronized void updatePosition(Context c, String id, float xNorm, float yNorm) {
        load(c);
        ControlMapping m = mappings.get(id);
        if (m != null) {
            m.xNorm = Math.max(0.02f, Math.min(0.98f, xNorm));
            m.yNorm = Math.max(0.04f, Math.min(0.96f, yNorm));
            m.enabled = true;
            save(c);
        }
    }

    public static synchronized void setMappingEnabled(Context c, String id, boolean enabled) {
        load(c);
        ControlMapping m = mappings.get(id);
        if (m != null) {
            m.enabled = enabled;
            save(c);
        }
    }

    public static boolean isMapperEnabled(Context c) {
        load(c);
        return mapperEnabled;
    }

    public static void setMapperEnabled(Context c, boolean enabled) {
        load(c);
        mapperEnabled = enabled;
        c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    public static boolean isShizukuAnalogEnabled(Context c) {
        load(c);
        return shizukuAnalogEnabled;
    }

    public static void setShizukuAnalogEnabled(Context c, boolean enabled) {
        load(c);
        shizukuAnalogEnabled = enabled;
        c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_SHIZUKU_ANALOG, enabled).apply();
    }

    public static boolean isHideFromGame(Context c) {
        load(c);
        return hideFromGame;
    }

    public static void setHideFromGame(Context c, boolean enabled) {
        load(c);
        hideFromGame = enabled;
        c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_HIDE_FROM_GAME, enabled).apply();
    }

    public static int getSteerMode(Context c) {
        load(c);
        return steerMode;
    }

    public static void setSteerMode(Context c, int mode) {
        load(c);
        steerMode = Math.max(0, Math.min(2, mode));
        c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putInt(KEY_STEER_MODE, steerMode).apply();
    }

    public static float getDeadzone(Context c) {
        load(c);
        return deadzone;
    }

    public static synchronized void save(Context c) {
        if (c == null) return;
        try {
            JSONArray arr = new JSONArray();
            for (ControlMapping m : mappings.values()) {
                JSONObject o = new JSONObject();
                o.put("id", m.id);
                o.put("label", m.label);
                o.put("desc", m.desc);
                o.put("type", m.type);
                o.put("x", m.xNorm);
                o.put("y", m.yNorm);
                o.put("r", m.radiusNorm);
                o.put("en", m.enabled);
                arr.put(o);
            }
            c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_MAPPINGS, arr.toString()).apply();
        } catch (Throwable ignored) {}
    }

    private static void parseJson(String raw) throws Exception {
        mappings.clear();
        JSONArray arr = new JSONArray(raw);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            ControlMapping m = new ControlMapping(
                    o.getString("id"),
                    o.optString("label", o.getString("id")),
                    o.optString("desc", ""),
                    o.optInt("type", TYPE_TAP_HOLD),
                    (float) o.optDouble("x", 0.5),
                    (float) o.optDouble("y", 0.5),
                    (float) o.optDouble("r", 0.08),
                    o.optBoolean("en", true)
            );
            mappings.put(m.id, m);
        }
        if (mappings.isEmpty()) initDefaultPreset();
    }
}

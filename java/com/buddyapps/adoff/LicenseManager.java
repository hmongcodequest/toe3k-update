package com.buddyapps.adoff;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Offline ECDSA P-256 License Key verifier with Device Code binding, brute-force lockout,
 * anti-clock-rollback detection, and Android Keystore AES-256-GCM encrypted persistence.
 */
public final class LicenseManager {

    private static final String PUBLIC_KEY_B64 =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEddPuV7dHPC40EY3r2dIBaDTd6cADqb539tHNsgBLZULOA4eu8m4CXkgEQRyR/pUc9pElbDaimg0zHdZciNSmeA==";
    private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final String PREFS = "toe3k_lic_store";
    private static final String KEY_BLOB = "blob";
    private static final String KS_ALIAS = "toe3k_lic_aes_v1";
    // 2025-01-01T00:00:00Z in epoch milliseconds
    private static final long EPOCH_2025_MS = 1735689600000L;
    private static final long DAY_MS = 86400_000L;

    public enum Status {
        OK,
        INVALID_FORMAT,
        INVALID_SIGNATURE,
        WRONG_DEVICE,
        EXPIRED,
        ALREADY_USED,
        CLOCK_INVALID,
        LOCKED_OUT
    }

    public static final class ActivationResult {
        public final Status status;
        public final long lockoutSeconds;
        public final int durationDays;

        ActivationResult(Status s, long lockSec, int days) {
            this.status = s;
            this.lockoutSeconds = lockSec;
            this.durationDays = days;
        }
    }

    public static final class LicenseInfo {
        public final boolean active;
        public final boolean clockTampered;
        public final long keyId;
        public final int durationDays;
        public final long expiresAtMs;
        public final long lockoutSeconds;
        public final int failedAttempts;

        LicenseInfo(boolean active, boolean clockTampered, long keyId, int durationDays,
                    long expiresAtMs, long lockoutSeconds, int failedAttempts) {
            this.active = active;
            this.clockTampered = clockTampered;
            this.keyId = keyId;
            this.durationDays = durationDays;
            this.expiresAtMs = expiresAtMs;
            this.lockoutSeconds = lockoutSeconds;
            this.failedAttempts = failedAttempts;
        }

        public boolean isLifetime() {
            return durationDays == 65535 || expiresAtMs == Long.MAX_VALUE;
        }

        public long daysRemaining() {
            if (!active) return 0;
            if (isLifetime()) return 99999;
            long rem = expiresAtMs - System.currentTimeMillis();
            if (rem <= 0) return 0;
            return (rem + DAY_MS - 1) / DAY_MS;
        }

        public long millisRemaining() {
            if (!active) return 0L;
            if (isLifetime()) return Long.MAX_VALUE;
            return Math.max(0L, expiresAtMs - System.currentTimeMillis());
        }

        public String formattedCountdown() {
            if (isLifetime()) return "ຕະຫຼອດຊີບ (Lifetime)";
            if (!active) return "ໝົດອາຍຸແລ້ວ";
            long rem = millisRemaining();
            if (rem <= 0L) return "ໝົດອາຍຸແລ້ວ";
            long days = rem / DAY_MS;
            long hrs = (rem % DAY_MS) / 3600_000L;
            long mins = (rem % 3600_000L) / 60_000L;
            long secs = (rem % 60_000L) / 1000L;
            if (days > 0) {
                return String.format(Locale.US, "%d ວັນ %02d:%02d:%02d", days, hrs, mins, secs);
            }
            return String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs);
        }

        public String formattedShortCountdown() {
            if (isLifetime()) return "PRO ★";
            if (!active) return "EXPIRED";
            long rem = millisRemaining();
            if (rem <= 0L) return "EXPIRED";
            long days = rem / DAY_MS;
            long hrs = (rem % DAY_MS) / 3600_000L;
            long mins = (rem % 3600_000L) / 60_000L;
            long secs = (rem % 60_000L) / 1000L;
            if (days > 0) {
                return String.format(Locale.US, "⏳ %dວ %02d:%02d:%02d", days, hrs, mins, secs);
            }
            return String.format(Locale.US, "⏳ %02d:%02d:%02d", hrs, mins, secs);
        }

        public String formattedExpiry() {
            if (isLifetime()) return "ຕະຫຼອດຊີບ (Lifetime)";
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
            sdf.setTimeZone(TimeZone.getDefault());
            return sdf.format(new Date(expiresAtMs));
        }

        public String keyIdHex() {
            return String.format(Locale.US, "%08X", keyId);
        }
    }

    private static long lastPersistTouchMs = 0;

    private LicenseManager() {}

    public static byte[] getDeviceHash(Context c) {
        String rawId = "";
        try {
            rawId = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
        } catch (Throwable ignored) {}
        if (rawId == null || rawId.isEmpty()) rawId = "fallback-" + BuildInfo.fingerprint();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(("TOE3K-KANG-DEV:" + rawId).getBytes(StandardCharsets.UTF_8));
            return Arrays.copyOfRange(digest, 0, 5);
        } catch (Throwable t) {
            return new byte[]{1, 2, 3, 4, 5};
        }
    }

    public static String getDeviceCode(Context c) {
        String enc = encode32(getDeviceHash(c)); // 8 chars
        return enc.substring(0, 4) + "-" + enc.substring(4);
    }

    public static synchronized boolean isProActive(Context c) {
        return getLicenseInfo(c).active;
    }

    public static synchronized LicenseInfo getLicenseInfo(Context c) {
        if (c == null) return new LicenseInfo(false, false, 0, 0, 0, 0, 0);
        JSONObject state = loadState(c);
        long now = System.currentTimeMillis();

        long keyId = state.optLong("keyId", 0L);
        int durationDays = state.optInt("durationDays", 0);
        long expiresAtMs = state.optLong("expiresAtMs", 0L);
        long lastSeenUtcMs = state.optLong("lastSeenUtcMs", 0L);
        boolean clockTampered = state.optBoolean("clockTampered", false);
        int failed = state.optInt("failedAttempts", 0);
        long lockUntil = state.optLong("lockoutUntilMs", 0L);
        long lockSec = lockUntil > now ? ((lockUntil - now + 999L) / 1000L) : 0L;

        if (keyId == 0L) {
            return new LicenseInfo(false, false, 0, 0, 0, lockSec, failed);
        }

        // Anti-clock-rollback check (5 minute tolerance)
        if (lastSeenUtcMs > 0 && now < lastSeenUtcMs - 300_000L) {
            if (!clockTampered) {
                try {
                    state.put("clockTampered", true);
                    saveState(c, state);
                } catch (Throwable ignored) {}
            }
            return new LicenseInfo(false, true, keyId, durationDays, expiresAtMs, lockSec, failed);
        }

        if (clockTampered && now >= lastSeenUtcMs) {
            clockTampered = false;
            try {
                state.put("clockTampered", false);
                saveState(c, state);
            } catch (Throwable ignored) {}
        }

        if (expiresAtMs != Long.MAX_VALUE && now >= expiresAtMs) {
            try {
                expireActiveKey(state, keyId);
                saveState(c, state);
            } catch (Throwable ignored) {}
            return new LicenseInfo(false, false, 0, 0, 0, lockSec, failed);
        }

        if (now > lastSeenUtcMs + 60_000L || now - lastPersistTouchMs > 60_000L) {
            lastPersistTouchMs = now;
            try {
                state.put("lastSeenUtcMs", Math.max(lastSeenUtcMs, now));
                saveState(c, state);
            } catch (Throwable ignored) {}
        }

        return new LicenseInfo(true, false, keyId, durationDays, expiresAtMs, lockSec, failed);
    }

    public static synchronized ActivationResult activate(Context c, String rawKey) {
        JSONObject state = loadState(c);
        long now = System.currentTimeMillis();
        long lockUntil = state.optLong("lockoutUntilMs", 0L);
        if (lockUntil > now) {
            long sec = (lockUntil - now + 999L) / 1000L;
            return new ActivationResult(Status.LOCKED_OUT, sec, 0);
        }

        if (rawKey == null) {
            return recordFailure(c, state, Status.INVALID_FORMAT);
        }

        byte[] full;
        try {
            String clean = rawKey.trim().toUpperCase(Locale.US)
                    .replace("-", "").replace(" ", "").replace("\n", "");
            if (clean.startsWith("TOE3K")) clean = clean.substring(5);
            full = decode32(clean);
        } catch (Throwable t) {
            return recordFailure(c, state, Status.INVALID_FORMAT);
        }

        if (full.length != 80) {
            return recordFailure(c, state, Status.INVALID_FORMAT);
        }

        byte[] payload = Arrays.copyOfRange(full, 0, 16);
        byte[] rawSig = Arrays.copyOfRange(full, 16, 80);

        if (payload[0] != 0x01 || payload[1] != 0x01) {
            return recordFailure(c, state, Status.INVALID_FORMAT);
        }

        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(Arrays.copyOf(payload, 15));
            if (payload[15] != digest[0]) {
                return recordFailure(c, state, Status.INVALID_FORMAT);
            }

            byte[] pubBytes = Base64.decode(PUBLIC_KEY_B64, Base64.DEFAULT);
            PublicKey pub = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(pubBytes));
            Signature ver = Signature.getInstance("SHA256withECDSA");
            ver.initVerify(pub);
            ver.update(payload);
            if (!ver.verify(raw64ToDer(rawSig))) {
                return recordFailure(c, state, Status.INVALID_SIGNATURE);
            }
        } catch (Throwable t) {
            return recordFailure(c, state, Status.INVALID_SIGNATURE);
        }

        byte[] devHash = getDeviceHash(c);
        if (!Arrays.equals(devHash, Arrays.copyOfRange(payload, 6, 11))) {
            return recordFailure(c, state, Status.WRONG_DEVICE);
        }

        long keyId = ((payload[2] & 0xFFL) << 24) | ((payload[3] & 0xFFL) << 16)
                | ((payload[4] & 0xFFL) << 8) | (payload[5] & 0xFFL);
        int issuedDay = ((payload[11] & 0xFF) << 8) | (payload[12] & 0xFF);
        int durationDays = ((payload[13] & 0xFF) << 8) | (payload[14] & 0xFF);

        if (keyId == 0L || durationDays == 0) {
            return recordFailure(c, state, Status.INVALID_FORMAT);
        }

        Set<Long> expiredIds = getExpiredKeySet(state);
        if (expiredIds.contains(keyId)) {
            return recordFailure(c, state, Status.ALREADY_USED);
        }

        long issuedMs = EPOCH_2025_MS + issuedDay * DAY_MS;
        if (now < issuedMs - DAY_MS) {
            return new ActivationResult(Status.CLOCK_INVALID, 0, durationDays);
        }

        long expiresAtMs = (durationDays == 65535)
                ? Long.MAX_VALUE
                : (issuedMs + (durationDays + 1L) * DAY_MS);

        if (expiresAtMs != Long.MAX_VALUE && now >= expiresAtMs) {
            try {
                addExpiredKey(state, keyId);
                saveState(c, state);
            } catch (Throwable ignored) {}
            return new ActivationResult(Status.EXPIRED, 0, durationDays);
        }

        // If replacing an existing earlier key, retire the old keyId if different
        long prevKeyId = state.optLong("keyId", 0L);
        if (prevKeyId != 0L && prevKeyId != keyId) {
            addExpiredKey(state, prevKeyId);
        }

        try {
            state.put("keyId", keyId);
            state.put("issuedDay", issuedDay);
            state.put("durationDays", durationDays);
            state.put("expiresAtMs", expiresAtMs);
            state.put("lastSeenUtcMs", Math.max(now, state.optLong("lastSeenUtcMs", 0L)));
            state.put("clockTampered", false);
            state.put("failedAttempts", 0);
            state.put("lockoutUntilMs", 0L);
            saveState(c, state);
        } catch (Throwable ignored) {}

        return new ActivationResult(Status.OK, 0, durationDays);
    }

    private static ActivationResult recordFailure(Context c, JSONObject state, Status status) {
        int fails = state.optInt("failedAttempts", 0) + 1;
        long lockSec = 0;
        if (fails >= 10) lockSec = 300;
        else if (fails >= 8) lockSec = 120;
        else if (fails >= 5) lockSec = 30;
        long lockUntil = lockSec > 0 ? (System.currentTimeMillis() + lockSec * 1000L) : 0L;
        try {
            state.put("failedAttempts", fails);
            state.put("lockoutUntilMs", lockUntil);
            saveState(c, state);
        } catch (Throwable ignored) {}
        return new ActivationResult(status, lockSec, 0);
    }

    private static void expireActiveKey(JSONObject state, long keyId) throws Exception {
        addExpiredKey(state, keyId);
        state.put("keyId", 0L);
        state.put("durationDays", 0);
        state.put("expiresAtMs", 0L);
    }

    private static Set<Long> getExpiredKeySet(JSONObject state) {
        Set<Long> set = new HashSet<Long>();
        JSONArray arr = state.optJSONArray("expiredIds");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                set.add(arr.optLong(i, 0L));
            }
        }
        return set;
    }

    private static void addExpiredKey(JSONObject state, long keyId) {
        try {
            JSONArray arr = state.optJSONArray("expiredIds");
            if (arr == null) arr = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                if (arr.optLong(i, 0L) == keyId) return;
            }
            arr.put(keyId);
            state.put("expiredIds", arr);
        } catch (Throwable ignored) {}
    }

    // ---------------------------------------------------------------- Keystore AES-GCM storage

    private static JSONObject loadState(Context c) {
        try {
            SharedPreferences p = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String blob = p.getString(KEY_BLOB, null);
            if (blob == null || blob.isEmpty()) return new JSONObject();
            int dot = blob.indexOf('.');
            if (dot <= 0) return new JSONObject();
            byte[] iv = Base64.decode(blob.substring(0, dot), Base64.NO_WRAP);
            byte[] ct = Base64.decode(blob.substring(dot + 1), Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), new GCMParameterSpec(128, iv));
            byte[] plain = cipher.doFinal(ct);
            return new JSONObject(new String(plain, StandardCharsets.UTF_8));
        } catch (Throwable t) {
            return new JSONObject();
        }
    }

    private static void saveState(Context c, JSONObject state) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey());
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(state.toString().getBytes(StandardCharsets.UTF_8));
            String blob = Base64.encodeToString(iv, Base64.NO_WRAP) + "."
                    + Base64.encodeToString(ct, Base64.NO_WRAP);
            c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_BLOB, blob).apply();
        } catch (Throwable ignored) {}
    }

    private static SecretKey getOrCreateSecretKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KS_ALIAS)) {
            KeyStore.Entry e = ks.getEntry(KS_ALIAS, null);
            if (e instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) e).getSecretKey();
            }
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(
                KS_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }

    // ---------------------------------------------------------------- Base32 & ECDSA DER

    private static String encode32(byte[] data) {
        StringBuilder sb = new StringBuilder();
        int buffer = 0, bits = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bits += 8;
            while (bits >= 5) {
                sb.append(ALPHABET.charAt((buffer >> (bits - 5)) & 0x1F));
                bits -= 5;
            }
        }
        if (bits > 0) {
            sb.append(ALPHABET.charAt((buffer << (5 - bits)) & 0x1F));
        }
        return sb.toString();
    }

    private static byte[] decode32(String s) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int buffer = 0, bits = 0;
        for (int i = 0; i < s.length(); i++) {
            int val = ALPHABET.indexOf(s.charAt(i));
            if (val < 0) throw new IllegalArgumentException("Invalid char");
            buffer = (buffer << 5) | val;
            bits += 5;
            if (bits >= 8) {
                out.write((buffer >> (bits - 8)) & 0xFF);
                bits -= 8;
            }
        }
        return out.toByteArray();
    }

    private static byte[] raw64ToDer(byte[] raw) {
        byte[] r = trimInt(raw, 0, 32);
        byte[] s = trimInt(raw, 32, 32);
        int total = 2 + r.length + 2 + s.length;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x30);
        if (total >= 128) out.write(0x81);
        out.write(total);
        out.write(0x02);
        out.write(r.length);
        out.write(r, 0, r.length);
        out.write(0x02);
        out.write(s.length);
        out.write(s, 0, s.length);
        return out.toByteArray();
    }

    private static byte[] trimInt(byte[] buf, int off, int len) {
        int i = 0;
        while (i < len - 1 && buf[off + i] == 0) i++;
        int rem = len - i;
        boolean pad = (buf[off + i] & 0x80) != 0;
        byte[] out = new byte[rem + (pad ? 1 : 0)];
        System.arraycopy(buf, off + i, out, pad ? 1 : 0, rem);
        return out;
    }

    private static final class BuildInfo {
        static String fingerprint() {
            return android.os.Build.MODEL + ":" + android.os.Build.BOARD;
        }
    }
}

package com.buddyapps.adoff;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks GitHub Releases for newer TOE3K versions in real time, downloads the release APK,
 * and launches Android's installer.
 */
public final class GitHubUpdater {

    private static final String PREFS = "toe3k_updater";
    private static final String KEY_REPO = "github_repo";
    private static final String KEY_AUTO_CHECK = "auto_check";
    private static final String KEY_LAST_CHECK_MS = "last_check_ms";

    // Default GitHub Releases repo for TOE3K real-time updates
    public static final String DEFAULT_REPO = "hmongcodequest/toe3k-update";
    private static final long AUTO_CHECK_INTERVAL_MS = 60_000L; // 1 minute cooldown

    public static final class ReleaseInfo {
        public final String tagName;
        public final String releaseName;
        public final String notes;
        public final String apkUrl;
        public final String apkName;
        public final long apkSizeBytes;
        public final String htmlUrl;
        public final int remoteVersionCode;
        public final boolean updateAvailable;
        public final String error;

        ReleaseInfo(String tagName, String releaseName, String notes, String apkUrl,
                    String apkName, long apkSizeBytes, String htmlUrl,
                    int remoteVersionCode, boolean updateAvailable, String error) {
            this.tagName = tagName;
            this.releaseName = releaseName;
            this.notes = notes;
            this.apkUrl = apkUrl;
            this.apkName = apkName;
            this.apkSizeBytes = apkSizeBytes;
            this.htmlUrl = htmlUrl;
            this.remoteVersionCode = remoteVersionCode;
            this.updateAvailable = updateAvailable;
            this.error = error;
        }
    }

    public interface CheckCallback {
        void onResult(ReleaseInfo info);
    }

    public interface DownloadCallback {
        void onProgress(int percent, long downloadedBytes, long totalBytes);
        void onReadyToInstall();
        void onPermissionNeeded();
        void onError(String error);
    }

    public static volatile ReleaseInfo latestCached = null;
    private static volatile boolean checkInFlight = false;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private GitHubUpdater() {}

    public static String getRepo(Context c) {
        if (c == null) return DEFAULT_REPO;
        SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String val = sp.getString(KEY_REPO, "");
        return val.isEmpty() ? DEFAULT_REPO : val;
    }

    public static String normalizeRepo(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        s = s.replaceFirst("^https?://(www\\.)?github\\.com/", "");
        if (s.endsWith(".git")) s = s.substring(0, s.length() - 4);
        while (s.startsWith("/")) s = s.substring(1);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        String[] parts = s.split("/");
        if (parts.length >= 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
            return parts[0] + "/" + parts[1];
        }
        return "";
    }

    public static boolean setRepo(Context c, String raw) {
        String norm = normalizeRepo(raw);
        if (!raw.trim().isEmpty() && norm.isEmpty()) return false;
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_REPO, norm)
                .putLong(KEY_LAST_CHECK_MS, 0L)
                .apply();
        latestCached = null;
        return true;
    }

    public static boolean isAutoCheckEnabled(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_CHECK, true);
    }

    public static void setAutoCheckEnabled(Context c, boolean enabled) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_AUTO_CHECK, enabled).apply();
    }

    public static String getCurrentVersionName(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "1.0";
        } catch (Throwable t) {
            return "1.0";
        }
    }

    public static long getCurrentVersionCode(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Throwable t) {
            return 1L;
        }
    }

    public static void autoCheckIfDue(final Context c, final CheckCallback cb) {
        String repo = getRepo(c);
        if (repo.isEmpty() || !isAutoCheckEnabled(c) || checkInFlight) return;
        long last = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_CHECK_MS, 0L);
        if (System.currentTimeMillis() - last < AUTO_CHECK_INTERVAL_MS) return;
        checkLatest(c, cb);
    }

    public static void checkLatest(final Context c, final CheckCallback cb) {
        final String repo = getRepo(c);
        if (repo.isEmpty()) {
            if (cb != null) {
                MAIN.post(() -> cb.onResult(new ReleaseInfo("", "", "", "", "", 0L, "", 0, false,
                        "ຍັງບໍ່ໄດ້ຕັ້ງຄ່າ GitHub Repo (ເຊັ່ນ username/toe3k)")));
            }
            return;
        }
        if (checkInFlight) return;
        checkInFlight = true;

        final String curName = getCurrentVersionName(c);
        final long curCode = getCurrentVersionCode(c);

        new Thread(() -> {
            ReleaseInfo res = fetchLatestRelease(c, repo, curName, curCode);
            if (res.error == null) {
                latestCached = res;
                c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply();
            }
            checkInFlight = false;
            if (cb != null) {
                MAIN.post(() -> cb.onResult(res));
            }
        }).start();
    }

    private static ReleaseInfo fetchLatestRelease(Context c, String repo, String curName, long curCode) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL("https://api.github.com/repos/" + repo + "/releases/latest");
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(12_000);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "TOE3K-Updater/" + curName);

            int code = conn.getResponseCode();
            if (code == 404) {
                return new ReleaseInfo("", "", "", "", "", 0L, "", 0, false,
                        "ບໍ່ພົບ Release ໃນ GitHub (" + repo + ")");
            }
            if (code < 200 || code >= 300) {
                return new ReleaseInfo("", "", "", "", "", 0L, "", 0, false,
                        "GitHub ຕອບກັບ HTTP " + code);
            }

            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append('\n');
            }

            JSONObject json = new JSONObject(sb.toString());
            String tag = json.optString("tag_name", "");
            String relName = json.optString("name", tag);
            String body = json.optString("body", "");
            String htmlUrl = json.optString("html_url", "https://github.com/" + repo + "/releases");

            String apkUrl = "";
            String apkName = "";
            long apkSize = 0L;
            JSONArray assets = json.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    String name = a.optString("name", "");
                    if (name.toLowerCase().endsWith(".apk")) {
                        apkName = name;
                        apkUrl = a.optString("browser_download_url", "");
                        apkSize = a.optLong("size", 0L);
                        if ("app.apk".equalsIgnoreCase(name) || name.toLowerCase().startsWith("toe3k")) {
                            break;
                        }
                    }
                }
            }

            int remoteCode = parseVersionCode(body);
            boolean newer = (remoteCode > 0)
                    ? (remoteCode > curCode)
                    : (compareSemver(tag, curName) > 0);

            return new ReleaseInfo(tag, relName, body, apkUrl, apkName, apkSize,
                    htmlUrl, remoteCode, newer, null);
        } catch (Throwable t) {
            return new ReleaseInfo("", "", "", "", "", 0L, "", 0, false,
                    "ເຊື່ອມຕໍ່ GitHub ບໍ່ໄດ້: " + t.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static int parseVersionCode(String body) {
        if (body == null) return 0;
        Matcher m = Pattern.compile("(?i)(?:versionCode|build)\\s*[:=]\\s*(\\d+)").matcher(body);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); } catch (Throwable ignored) {}
        }
        return 0;
    }

    public static int compareSemver(String remoteTag, String localVer) {
        int[] a = parseParts(remoteTag);
        int[] b = parseParts(localVer);
        int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int va = i < a.length ? a[i] : 0;
            int vb = i < b.length ? b[i] : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }

    private static int[] parseParts(String s) {
        if (s == null) return new int[]{0};
        String clean = s.trim().replaceFirst("^[vV]", "");
        String[] raw = clean.split("[^0-9]+");
        int[] out = new int[raw.length];
        for (int i = 0; i < raw.length; i++) {
            if (!raw[i].isEmpty()) {
                try { out[i] = Integer.parseInt(raw[i]); } catch (Throwable ignored) {}
            }
        }
        return out;
    }

    public static void downloadAndInstall(final Activity activity, final ReleaseInfo release, final DownloadCallback cb) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            MAIN.post(() -> {
                if (cb != null) cb.onPermissionNeeded();
                try {
                    Intent permIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + activity.getPackageName()));
                    activity.startActivity(permIntent);
                } catch (Throwable ignored) {}
            });
            return;
        }

        if (release.apkUrl == null || release.apkUrl.isEmpty()) {
            MAIN.post(() -> {
                if (cb != null) cb.onError("Release ນີ້ຍັງບໍ່ມີຟາຍ .apk ແນບມາ");
            });
            return;
        }

        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                String currentUrl = release.apkUrl;
                for (int hop = 0; hop < 6; hop++) {
                    conn = (HttpURLConnection) new URL(currentUrl).openConnection();
                    conn.setInstanceFollowRedirects(false);
                    conn.setConnectTimeout(15_000);
                    conn.setReadTimeout(30_000);
                    conn.setRequestProperty("User-Agent", "TOE3K-Updater");
                    int status = conn.getResponseCode();
                    if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                        String loc = conn.getHeaderField("Location");
                        conn.disconnect();
                        if (loc == null || loc.isEmpty()) throw new IllegalStateException("Redirect without Location");
                        currentUrl = loc;
                        continue;
                    }
                    break;
                }

                if (conn == null || conn.getResponseCode() < 200 || conn.getResponseCode() >= 300) {
                    int code = conn == null ? 0 : conn.getResponseCode();
                    throw new IllegalStateException("HTTP " + code);
                }

                long total = conn.getContentLengthLong();
                if (total <= 0) total = release.apkSizeBytes;

                File dst = ApkFileProvider.getUpdateApkFile(activity);
                File tmp = new File(activity.getCacheDir(), "update.apk.tmp");
                byte[] buf = new byte[16384];
                long downloaded = 0L;
                int lastPct = -1;

                try (InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(tmp)) {
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                        downloaded += n;
                        int pct = total > 0 ? (int) Math.min(100L, (downloaded * 100L) / total) : -1;
                        if (pct != lastPct || total <= 0) {
                            lastPct = pct;
                            final int fPct = pct;
                            final long fDl = downloaded;
                            final long fTotal = total;
                            if (cb != null) MAIN.post(() -> cb.onProgress(fPct, fDl, fTotal));
                        }
                    }
                }
                if (dst.exists()) dst.delete();
                if (!tmp.renameTo(dst)) throw new IllegalStateException("Cannot finalize APK file");

                MAIN.post(() -> {
                    if (cb != null) cb.onReadyToInstall();
                    Intent install = new Intent(Intent.ACTION_VIEW);
                    install.setDataAndType(ApkFileProvider.getUpdateApkUri(),
                            "application/vnd.android.package-archive");
                    install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    activity.startActivity(install);
                });
            } catch (Throwable t) {
                MAIN.post(() -> {
                    if (cb != null) cb.onError("ດາວໂຫຼດບໍ່ສຳເລັດ: " + t.getMessage());
                });
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }
}

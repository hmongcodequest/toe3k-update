package com.buddyapps.adoff;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Categorized ad/tracker rules engine with whitelist, wildcard support, lifetime analytics, and JSON export/import.
 */
public class Blocklist {

    private static final String PREFS = "toe3k_prefs";
    private static final String KEY_CUSTOM = "custom_domains";
    private static final String KEY_WHITELIST = "whitelist_domains";
    private static final String KEY_LIFE_BLOCKED = "life_blocked";
    private static final String KEY_LIFE_TOTAL = "life_total";
    private static final String KEY_TOP_MAP = "top_blocked_json";

    public static final String[] VIDEO_DOMAINS = new String[] {
        // ironSource / Supersonic (used by Truckers of Europe 3)
        "supersonicads.com",
        "ironsrc.com",
        "ironsrc.mobi",
        "ironsource.com",
        "supersonic.ai",
        // Unity Ads
        "unityads.unity3d.com",
        "unityads.unity.com",
        "unityads.unitychina.cn",
        // AppLovin & Rewarded Video SDKs
        "applovin.com",
        "applvn.com",
        "applovinres.com",
        "vungle.com",
        "vungle.io",
        "chartboost.com",
        "adcolony.com",
        "mintegral.com",
        "mobvista.com",
        "pangle.io",
        "pangleglobal.com",
        "appnext.com",
        "inmobi.com",
        "start.io",
        "startapp.com",
        "tapjoy.com",
        "adgem.com",
        "fyber.com",
        "digitalturbine.com",
        "appodeal.com",
        "appodealx.com",
        "bidmachine.io",
        "ogury.co",
        "hyprmx.com",
        "tradplus.com",
        "tradplusad.com",
    };

    public static final String[] BANNER_DOMAINS = new String[] {
        // Google Ads
        "doubleclick.net",
        "googleadservices.com",
        "googlesyndication.com",
        "admob.com",
        "adservice.google.com",
        "2mdn.net",
        "googletagservices.com",
        "googletagmanager.com",
        "an.facebook.com",
        // Exchanges / SSP / DSP / Native
        "mopub.com",
        "smaato.net",
        "smartadserver.com",
        "spotxchange.com",
        "spotx.tv",
        "tremorhub.com",
        "springserve.com",
        "beachfront.com",
        "beachfrontio.com",
        "amazon-adsystem.com",
        "media.net",
        "pubmatic.com",
        "rubiconproject.com",
        "magnite.com",
        "openx.net",
        "casalemedia.com",
        "adnxs.com",
        "adsrvr.org",
        "33across.com",
        "sharethrough.com",
        "triplelift.com",
        "teads.tv",
        "criteo.com",
        "criteo.net",
        "taboola.com",
        "outbrain.com",
        "mgid.com",
        "revcontent.com",
        "zedo.com",
        "adform.net",
        "gumgum.com",
        "bidswitch.net",
        "yieldmo.com",
        "sovrn.com",
        "lijit.com",
        "indexww.com",
        "1rx.io",
        "serving-sys.com",
        "flashtalking.com",
        "innovid.com",
        "yieldlab.net",
        "adition.com",
        "nativo.com",
        "plista.com",
        "adup-tech.com",
        "improvedigital.com",
        "yieldbot.com",
        "sundaysky.com",
        "25sad.com",
        "adition.io",
        "smadex.com",
        "adxsrver.com",
        "gdt.qq.com",
    };

    public static final String[] TRACKER_DOMAINS = new String[] {
        "agkn.com",
        "rlcdn.com",
        "crwdcntrl.net",
        "exelator.com",
        "bluekai.com",
        "demdex.net",
        "moatads.com",
        "doubleverify.com",
        "adsafeprotected.com",
        "iasds01.com",
        "adsymptotic.com",
        "bidr.io",
        "tapad.com",
        "krxd.net",
        "mathtag.com",
        "turn.com",
        "narrative.io",
        "liveramp.com",
        "admaster.com.cn",
    };

    public static final String[] DOMAINS;
    static {
        List<String> all = new ArrayList<String>();
        Collections.addAll(all, VIDEO_DOMAINS);
        Collections.addAll(all, BANNER_DOMAINS);
        Collections.addAll(all, TRACKER_DOMAINS);
        DOMAINS = all.toArray(new String[0]);
    }

    private static volatile Set<String> customDomains = Collections.emptySet();
    private static volatile Set<String> whitelistDomains = Collections.emptySet();
    private static volatile long lifetimeBlocked = 0;
    private static volatile long lifetimeTotal = 0;
    private static volatile boolean statsLoaded = false;
    private static final Map<String, Integer> topBlocked = new HashMap<String, Integer>();
    private static long lastFlushMs = 0;

    public static int count() {
        return DOMAINS.length + customDomains.size();
    }

    public static int builtInCount() {
        return DOMAINS.length;
    }

    public static long getLifetimeBlocked(Context c) {
        load(c);
        return lifetimeBlocked;
    }

    public static long getLifetimeTotal(Context c) {
        load(c);
        return lifetimeTotal;
    }

    public static void load(Context c) {
        if (c == null) return;
        ProConfig.load(c);
        try {
            SharedPreferences p = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            customDomains = parseSet(p.getString(KEY_CUSTOM, ""));
            whitelistDomains = parseSet(p.getString(KEY_WHITELIST, ""));
            if (!statsLoaded) {
                lifetimeBlocked = p.getLong(KEY_LIFE_BLOCKED, 0);
                lifetimeTotal = p.getLong(KEY_LIFE_TOTAL, 0);
                statsLoaded = true;
            }
            String topJson = p.getString(KEY_TOP_MAP, "");
            synchronized (topBlocked) {
                if (topBlocked.isEmpty() && topJson != null && !topJson.isEmpty()) {
                    JSONObject obj = new JSONObject(topJson);
                    Iterator<String> keys = obj.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        topBlocked.put(k, obj.optInt(k, 1));
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static Set<String> parseSet(String raw) {
        Set<String> next = new LinkedHashSet<String>();
        if (raw != null && !raw.isEmpty()) {
            for (String line : raw.split("\n")) {
                String clean = normalize(line);
                if (!clean.isEmpty()) next.add(clean);
            }
        }
        return Collections.unmodifiableSet(next);
    }

    public static List<String> getCustomDomains(Context c) {
        load(c);
        return new ArrayList<String>(customDomains);
    }

    public static List<String> getWhitelistDomains(Context c) {
        load(c);
        return new ArrayList<String>(whitelistDomains);
    }

    public static boolean addCustomDomain(Context c, String input) {
        String clean = normalize(input);
        if (clean.isEmpty() || (!clean.contains(".") && !clean.contains("*"))) return false;
        load(c);
        Set<String> next = new LinkedHashSet<String>(customDomains);
        if (!next.add(clean)) return false;
        customDomains = Collections.unmodifiableSet(next);
        saveSet(c, KEY_CUSTOM, customDomains);
        return true;
    }

    public static void removeCustomDomain(Context c, String domain) {
        String clean = normalize(domain);
        load(c);
        Set<String> next = new LinkedHashSet<String>(customDomains);
        if (next.remove(clean)) {
            customDomains = Collections.unmodifiableSet(next);
            saveSet(c, KEY_CUSTOM, customDomains);
        }
    }

    public static boolean addWhitelistDomain(Context c, String input) {
        String clean = normalize(input);
        if (clean.isEmpty() || (!clean.contains(".") && !clean.contains("*"))) return false;
        load(c);
        Set<String> next = new LinkedHashSet<String>(whitelistDomains);
        if (!next.add(clean)) return false;
        whitelistDomains = Collections.unmodifiableSet(next);
        saveSet(c, KEY_WHITELIST, whitelistDomains);
        return true;
    }

    public static void removeWhitelistDomain(Context c, String domain) {
        String clean = normalize(domain);
        load(c);
        Set<String> next = new LinkedHashSet<String>(whitelistDomains);
        if (next.remove(clean)) {
            whitelistDomains = Collections.unmodifiableSet(next);
            saveSet(c, KEY_WHITELIST, whitelistDomains);
        }
    }

    public static void clearCustomDomains(Context c) {
        customDomains = Collections.emptySet();
        saveSet(c, KEY_CUSTOM, customDomains);
    }

    public static void clearWhitelistDomains(Context c) {
        whitelistDomains = Collections.emptySet();
        saveSet(c, KEY_WHITELIST, whitelistDomains);
    }

    private static void saveSet(Context c, String key, Set<String> set) {
        if (c == null) return;
        StringBuilder sb = new StringBuilder();
        for (String d : set) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(d);
        }
        c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(key, sb.toString()).apply();
    }

    public static String normalize(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase(Locale.US);
        if (s.startsWith("http://")) s = s.substring(7);
        if (s.startsWith("https://")) s = s.substring(8);
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        while (s.startsWith(".")) s = s.substring(1);
        return s.trim();
    }

    private static final String[] GMS_PROTECTED_DOMAINS = new String[] {
        "accounts.google.com",
        "play.googleapis.com",
        "android.clients.google.com",
        "mtalk.google.com",
        "clients3.google.com",
        "clients4.google.com",
        "oauth2.googleapis.com",
        "www.googleapis.com",
        "firebaseinstallations.googleapis.com",
        "gboxlab.com"
    };

    public static boolean isProtectedGms(String name) {
        if (name == null || name.isEmpty()) return false;
        for (String d : GMS_PROTECTED_DOMAINS) {
            if (name.equals(d) || name.endsWith("." + d)) return true;
        }
        return false;
    }

    public static boolean isWhitelisted(String name) {
        if (name == null || name.isEmpty()) return false;
        if (isProtectedGms(name)) return true;
        for (String p : whitelistDomains) {
            if (matchesRule(name, p)) return true;
        }
        return false;
    }

    /** true when the (lowercase) DNS name is NOT whitelisted and matches enabled categories or custom rules. */
    public static boolean isBlocked(String name) {
        if (name == null || name.length() == 0) return false;
        if (isWhitelisted(name)) return false;

        for (String p : customDomains) {
            if (matchesRule(name, p)) return true;
        }
        if (ProConfig.isCatVideo()) {
            for (String d : VIDEO_DOMAINS) {
                if (name.equals(d) || name.endsWith("." + d)) return true;
            }
        }
        if (ProConfig.isCatBanner()) {
            for (String d : BANNER_DOMAINS) {
                if (name.equals(d) || name.endsWith("." + d)) return true;
            }
        }
        if (ProConfig.isCatTracker()) {
            for (String d : TRACKER_DOMAINS) {
                if (name.equals(d) || name.endsWith("." + d)) return true;
            }
        }
        return false;
    }

    /** Supports exact/subdomain rules as well as '*' wildcards (e.g. *.ads.*). */
    public static boolean matchesRule(String name, String rule) {
        if (rule.indexOf('*') < 0) {
            return name.equals(rule) || name.endsWith("." + rule);
        }
        return globMatch(name, rule);
    }

    private static boolean globMatch(String text, String pattern) {
        int t = 0, p = 0, starIdx = -1, matchIdx = 0;
        while (t < text.length()) {
            if (p < pattern.length() && pattern.charAt(p) == text.charAt(t)) {
                t++;
                p++;
            } else if (p < pattern.length() && pattern.charAt(p) == '*') {
                starIdx = p;
                matchIdx = t;
                p++;
            } else if (starIdx != -1) {
                p = starIdx + 1;
                matchIdx++;
                t = matchIdx;
            } else {
                return false;
            }
        }
        while (p < pattern.length() && pattern.charAt(p) == '*') p++;
        return p == pattern.length();
    }

    public static void recordQuery(Context c, String domain, boolean blocked) {
        lifetimeTotal++;
        if (blocked) {
            lifetimeBlocked++;
            if (domain != null && !domain.isEmpty()) {
                synchronized (topBlocked) {
                    Integer cur = topBlocked.get(domain);
                    topBlocked.put(domain, cur == null ? 1 : cur + 1);
                    // Cap stored map size to keep prefs lightweight
                    if (topBlocked.size() > 60) {
                        String minKey = null;
                        int minVal = Integer.MAX_VALUE;
                        for (Map.Entry<String, Integer> e : topBlocked.entrySet()) {
                            if (e.getValue() < minVal) {
                                minVal = e.getValue();
                                minKey = e.getKey();
                            }
                        }
                        if (minKey != null) topBlocked.remove(minKey);
                    }
                }
            }
        }
        long now = System.currentTimeMillis();
        if (c != null && (blocked || now - lastFlushMs > 4000)) {
            lastFlushMs = now;
            flushStats(c);
        }
    }

    public static void flushStats(Context c) {
        if (c == null) return;
        try {
            JSONObject obj = new JSONObject();
            synchronized (topBlocked) {
                for (Map.Entry<String, Integer> e : topBlocked.entrySet()) {
                    obj.put(e.getKey(), e.getValue());
                }
            }
            c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putLong(KEY_LIFE_BLOCKED, lifetimeBlocked)
                    .putLong(KEY_LIFE_TOTAL, lifetimeTotal)
                    .putString(KEY_TOP_MAP, obj.toString())
                    .apply();
        } catch (Throwable ignored) {}
    }

    public static void resetLifetimeStats(Context c) {
        lifetimeBlocked = 0;
        lifetimeTotal = 0;
        synchronized (topBlocked) {
            topBlocked.clear();
        }
        if (c != null) {
            c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putLong(KEY_LIFE_BLOCKED, 0)
                    .putLong(KEY_LIFE_TOTAL, 0)
                    .putString(KEY_TOP_MAP, "")
                    .apply();
        }
    }

    public static List<Map.Entry<String, Integer>> getTopBlocked(int limit) {
        List<Map.Entry<String, Integer>> list;
        synchronized (topBlocked) {
            list = new ArrayList<Map.Entry<String, Integer>>(topBlocked.entrySet());
        }
        Collections.sort(list, new Comparator<Map.Entry<String, Integer>>() {
            @Override
            public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) {
                return b.getValue().compareTo(a.getValue());
            }
        });
        if (list.size() > limit) return list.subList(0, limit);
        return list;
    }

    public static String exportRulesJson(Context c) {
        load(c);
        try {
            JSONObject root = new JSONObject();
            root.put("app", "TOE3K");
            root.put("block", new JSONArray(customDomains));
            root.put("allow", new JSONArray(whitelistDomains));
            return root.toString(2);
        } catch (Throwable t) {
            return "{}";
        }
    }

    public static int importRulesJson(Context c, String json) {
        if (json == null || json.trim().isEmpty()) return -1;
        try {
            JSONObject root = new JSONObject(json.trim());
            int added = 0;
            JSONArray blocks = root.optJSONArray("block");
            if (blocks != null) {
                for (int i = 0; i < blocks.length(); i++) {
                    if (addCustomDomain(c, blocks.optString(i))) added++;
                }
            }
            JSONArray allows = root.optJSONArray("allow");
            if (allows != null) {
                for (int i = 0; i < allows.length(); i++) {
                    if (addWhitelistDomain(c, allows.optString(i))) added++;
                }
            }
            return added;
        } catch (Throwable t) {
            return -1;
        }
    }
}

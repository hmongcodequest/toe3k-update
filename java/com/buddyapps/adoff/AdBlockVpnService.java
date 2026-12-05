package com.buddyapps.adoff;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.service.quicksettings.TileService;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Split VPN that only takes over the DNS of Truckers of Europe 3.
 * Supports categorized ad-blocking, whitelists, wildcard rules, automatic Wi-Fi/LTE DNS switching,
 * and live upstream latency monitoring.
 */
public class AdBlockVpnService extends VpnService {

    public static final String ACTION_START = "com.buddyapps.adoff.action.START";
    public static final String ACTION_STOP = "com.buddyapps.adoff.action.STOP";
    public static final String ACTION_REFRESH = "com.buddyapps.adoff.action.REFRESH";
    public static final String GAME = "com.WandaSoftware.TruckersofEurope3";
    public static final String GBOX = "com.gbox.android";
    private static final String[] GBOX_PACKAGES = {
            "com.gbox.android",
            "com.gbox.android.arm64",
            "com.gbox.android.arm32"
    };

    public static volatile boolean active = false;
    public static volatile long blockedCount = 0;
    public static volatile long totalCount = 0;
    public static volatile long lastPingMs = -1;
    public static volatile String lastBlocked = "";
    public static volatile String lastName = "";
    public static final java.util.ArrayDeque<String> recent = new java.util.ArrayDeque<String>();

    private static void note(String s) {
        synchronized (recent) {
            recent.addLast(s);
            while (recent.size() > 60) recent.removeFirst();
        }
    }

    private static String nowTime() {
        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("HH:mm:ss", Locale.US);
        return sdf.format(new java.util.Date());
    }

    public static void clearRecent() {
        synchronized (recent) {
            recent.clear();
        }
    }

    public static void resetStats(Context c) {
        blockedCount = 0;
        totalCount = 0;
        lastPingMs = -1;
        lastBlocked = "";
        lastName = "";
        clearRecent();
        Blocklist.resetLifetimeStats(c);
    }

    public static String getUpstreamMode(Context c) {
        try {
            return c.getApplicationContext().getSharedPreferences("toe3k_prefs", Context.MODE_PRIVATE)
                    .getString("upstream_mode", "auto");
        } catch (Throwable t) {
            return "auto";
        }
    }

    public static void setUpstreamMode(Context c, String mode) {
        try {
            c.getApplicationContext().getSharedPreferences("toe3k_prefs", Context.MODE_PRIVATE)
                    .edit().putString("upstream_mode", mode).apply();
        } catch (Throwable ignored) {}
    }

    public static boolean isGboxEnabled(Context c) {
        try {
            return c.getApplicationContext().getSharedPreferences("toe3k_prefs", Context.MODE_PRIVATE)
                    .getBoolean("gbox_mode", true);
        } catch (Throwable t) {
            return true;
        }
    }

    public static void setGboxEnabled(Context c, boolean enabled) {
        try {
            c.getApplicationContext().getSharedPreferences("toe3k_prefs", Context.MODE_PRIVATE)
                    .edit().putBoolean("gbox_mode", enabled).apply();
        } catch (Throwable ignored) {}
    }

    public static boolean isPackageInstalled(Context c, String pkg) {
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static String resolveLaunchPackage(Context c) {
        if (isPackageInstalled(c, GAME) && c.getPackageManager().getLaunchIntentForPackage(GAME) != null) {
            return GAME;
        }
        if (isGboxEnabled(c) && isPackageInstalled(c, GBOX)
                && c.getPackageManager().getLaunchIntentForPackage(GBOX) != null) {
            return GBOX;
        }
        return GAME;
    }

    public static boolean isPrivateDnsStrict(Context c) {
        try {
            String mode = Settings.Global.getString(c.getContentResolver(), "private_dns_mode");
            return "hostname".equalsIgnoreCase(mode);
        } catch (Throwable t) {
            return false;
        }
    }

    public static String getPrivateDnsHost(Context c) {
        try {
            String spec = Settings.Global.getString(c.getContentResolver(), "private_dns_specifier");
            return spec == null ? "" : spec;
        } catch (Throwable t) {
            return "";
        }
    }

    /** Sends a tiny DNS A-query for google.com to measure real UDP DNS round-trip latency in ms. */
    public static long measureDnsPingMs(String ip) {
        byte[] query = new byte[] {
                0x13, 0x37, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                0x03, 'w', 'w', 'w',
                0x06, 'g', 'o', 'o', 'g', 'l', 'e',
                0x03, 'c', 'o', 'm', 0x00,
                0x00, 0x01, 0x00, 0x01
        };
        DatagramSocket s = null;
        try {
            InetAddress addr = InetAddress.getByName(ip);
            s = new DatagramSocket();
            s.setSoTimeout(1500);
            long t0 = System.nanoTime();
            s.send(new DatagramPacket(query, query.length, addr, 53));
            byte[] buf = new byte[512];
            DatagramPacket rp = new DatagramPacket(buf, buf.length);
            s.receive(rp);
            long dt = (System.nanoTime() - t0) / 1_000_000L;
            return Math.max(1L, dt);
        } catch (Throwable t) {
            return -1L;
        } finally {
            if (s != null) {
                try { s.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static final String CHANNEL_ID = "adoff";
    private static final int NOTIF_ID = 1;

    private static final String VPN_ADDR = "10.111.222.2";
    private static final String VPN_DNS = "10.111.222.1";

    private volatile boolean running = false;
    private ParcelFileDescriptor tun;
    private FileOutputStream tunOut;
    private final Object writeLock = new Object();
    private Thread worker;
    private ExecutorService pool;
    private volatile List<InetAddress> upstreams = new ArrayList<InetAddress>();
    private ConnectivityManager.NetworkCallback netCallback;

    // ---------------------------------------------------------------- lifecycle

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            shutdown();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_REFRESH.equals(intent.getAction())) {
            Blocklist.load(this);
            collectUpstreams();
            return running ? START_STICKY : START_NOT_STICKY;
        }
        startForegroundSafe();
        if (!running) {
            if (VpnService.prepare(this) != null) {
                stopSelf();
                return START_NOT_STICKY;
            }
            if (!startTunnel()) {
                stopSelf();
                return START_NOT_STICKY;
            }
        }
        return START_STICKY;
    }

    @Override
    public void onRevoke() {
        shutdown();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    private void shutdown() {
        running = false;
        active = false;
        Blocklist.flushStats(this);
        unregisterNetCallback();
        ExecutorService p = pool;
        pool = null;
        if (p != null) {
            try { p.shutdownNow(); } catch (Throwable ignored) {}
        }
        synchronized (writeLock) {
            try { if (tunOut != null) tunOut.close(); } catch (Throwable ignored) {}
            tunOut = null;
        }
        try { if (tun != null) tun.close(); } catch (Throwable ignored) {}
        tun = null;
        Thread t = worker; worker = null;
        if (t != null) t.interrupt();
        notifyTile();
    }

    private void notifyTile() {
        try {
            TileService.requestListeningState(this, new ComponentName(this, Toe3kTileService.class));
        } catch (Throwable ignored) {}
    }

    private void startForegroundSafe() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "TOE3K", NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
            Intent open = new Intent(this, MainActivity.class);
            PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Intent stopIntent = new Intent(this, AdBlockVpnService.class);
            stopIntent.setAction(ACTION_STOP);
            PendingIntent stopPi = PendingIntent.getService(this, 1, stopIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Notification.Builder b = new Notification.Builder(this, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_shield_notif)
                    .setContentTitle("TOE3K ກຳລັງບລັອກໂຄສະນາ")
                    .setContentText("Truckers of Europe 3 Kang • Split-DNS VPN")
                    .setOngoing(true)
                    .setContentIntent(pi);

            try {
                String targetPkg = resolveLaunchPackage(this);
                Intent gameIntent = getPackageManager().getLaunchIntentForPackage(targetPkg);
                if (gameIntent != null) {
                    gameIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    PendingIntent gamePi = PendingIntent.getActivity(this, 2, gameIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                    String actionLabel = GBOX.equals(targetPkg) ? "▶ ເປີດ GBox" : "▶ ເປີດເກມ";
                    b.addAction(new Notification.Action.Builder(null, actionLabel, gamePi).build());
                }
            } catch (Throwable ignored) {}
            b.addAction(new Notification.Action.Builder(null, "⏹ ປິດ VPN", stopPi).build());

            startForeground(NOTIF_ID, b.build());
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- tunnel

    private boolean startTunnel() {
        Blocklist.load(this);
        collectUpstreams();
        try {
            Builder b = new Builder();
            b.setSession("TOE3K");
            b.addAddress(VPN_ADDR, 32);
            b.addDnsServer(VPN_DNS);
            b.addRoute(VPN_DNS, 32);
            b.setMtu(1500);
            int addedTargets = 0;
            if (isPackageInstalled(this, GAME)) {
                try {
                    b.addAllowedApplication(GAME);
                    addedTargets++;
                } catch (Throwable ignored) {}
            }
            if (isGboxEnabled(this)) {
                for (String gp : GBOX_PACKAGES) {
                    if (isPackageInstalled(this, gp)) {
                        try {
                            b.addAllowedApplication(gp);
                            addedTargets++;
                        } catch (Throwable ignored) {}
                    }
                }
            }
            if (addedTargets == 0) {
                note("! " + nowTime() + "|ບໍ່ພົບເກມ ຫຼື GBox: " + GAME);
                return false;
            }
            try {
                b.addAllowedApplication(getPackageName());
            } catch (Throwable ignored) {}
            tun = b.establish();
        } catch (Throwable t) {
            tun = null;
        }
        if (tun == null) return false;

        try {
            tunOut = new FileOutputStream(tun.getFileDescriptor());
            pool = Executors.newFixedThreadPool(8);
        } catch (Throwable t) {
            shutdown();
            return false;
        }

        running = true;
        active = true;
        blockedCount = 0;
        totalCount = 0;
        registerNetCallback();
        notifyTile();

        worker = new Thread(new Runnable() {
            public void run() { readLoop(); }
        }, "toe3k-dns");
        worker.start();
        return true;
    }

    private void registerNetCallback() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return;
            NetworkRequest req = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build();
            netCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    collectUpstreams();
                }

                @Override
                public void onLinkPropertiesChanged(Network network, LinkProperties linkProperties) {
                    collectUpstreams();
                }

                @Override
                public void onLost(Network network) {
                    collectUpstreams();
                }
            };
            cm.registerNetworkCallback(req, netCallback);
        } catch (Throwable ignored) {}
    }

    private void unregisterNetCallback() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm != null && netCallback != null) {
                cm.unregisterNetworkCallback(netCallback);
            }
        } catch (Throwable ignored) {}
        netCallback = null;
    }

    private void collectUpstreams() {
        List<InetAddress> found = new ArrayList<InetAddress>();
        String mode = getUpstreamMode(this);
        if ("best".equals(mode)) {
            final String[] candidates = {"1.1.1.1", "8.8.8.8", "94.140.14.14"};
            String bestIp = "1.1.1.1";
            long bestMs = Long.MAX_VALUE;
            for (String ip : candidates) {
                long ms = measureDnsPingMs(ip);
                if (ms > 0 && ms < bestMs) {
                    bestMs = ms;
                    bestIp = ip;
                }
            }
            if (bestMs < Long.MAX_VALUE) lastPingMs = bestMs;
            addFallbackDns(found, bestIp);
        } else if ("cloudflare".equals(mode)) {
            addFallbackDns(found, "1.1.1.1");
            addFallbackDns(found, "1.0.0.1");
        } else if ("google".equals(mode)) {
            addFallbackDns(found, "8.8.8.8");
            addFallbackDns(found, "8.8.4.4");
        } else if ("adguard".equals(mode)) {
            addFallbackDns(found, "94.140.14.14");
            addFallbackDns(found, "94.140.15.15");
        }
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm != null && "auto".equals(mode)) {
                Network[] all = cm.getAllNetworks();
                if (all != null) {
                    for (int pass = 0; pass < 2 && found.isEmpty(); pass++) {
                        for (Network net : all) {
                            NetworkCapabilities nc = cm.getNetworkCapabilities(net);
                            if (nc == null) continue;
                            if (!nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) continue;
                            if (!nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                            if (pass == 0 && !nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) continue;
                            LinkProperties lp = cm.getLinkProperties(net);
                            if (lp != null) {
                                for (InetAddress a : lp.getDnsServers()) {
                                    if (a instanceof Inet4Address && !a.isLoopbackAddress()
                                            && !VPN_DNS.equals(a.getHostAddress())
                                            && !found.contains(a)) {
                                        found.add(a);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        addFallbackDns(found, "1.1.1.1");
        addFallbackDns(found, "8.8.8.8");
        upstreams = found;
    }

    private static void addFallbackDns(List<InetAddress> list, String ip) {
        try {
            InetAddress addr = InetAddress.getByName(ip);
            if (!list.contains(addr)) list.add(addr);
        } catch (Throwable ignored) {}
    }

    // ---------------------------------------------------------------- packet loop

    private void readLoop() {
        byte[] buf = new byte[32767];
        FileInputStream in = null;
        try {
            in = new FileInputStream(tun.getFileDescriptor());
            while (running) {
                int n;
                try {
                    n = in.read(buf);
                } catch (Throwable e) {
                    break;
                }
                if (n < 0) break;
                if (n == 0) continue;
                final byte[] pkt = Arrays.copyOf(buf, n);
                ExecutorService p = pool;
                if (p != null && !p.isShutdown()) {
                    try {
                        p.execute(new Runnable() {
                            public void run() {
                                try {
                                    handlePacket(pkt, pkt.length);
                                } catch (Throwable ignored) {}
                            }
                        });
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
        }
    }

    private void handlePacket(byte[] p, int n) {
        if (n < 28) return;
        int version = (p[0] >> 4) & 0x0F;
        if (version != 4) return;
        int ihl = (p[0] & 0x0F) * 4;
        if (ihl < 20 || n < ihl + 8) return;
        if ((p[9] & 0xFF) != 17) return;
        int dport = ((p[ihl + 2] & 0xFF) << 8) | (p[ihl + 3] & 0xFF);
        if (dport != 53) return;
        int udpLen = ((p[ihl + 4] & 0xFF) << 8) | (p[ihl + 5] & 0xFF);
        int dnsLen = udpLen - 8;
        if (dnsLen <= 11 || ihl + 8 + dnsLen > n) return;
        byte[] query = Arrays.copyOfRange(p, ihl + 8, ihl + 8 + dnsLen);

        totalCount++;
        String name = queryName(query);
        boolean whitelisted = name != null && Blocklist.isWhitelisted(name);
        boolean block = !whitelisted && name != null && Blocklist.isBlocked(name);
        if (name != null) lastName = name;
        if (block) {
            blockedCount++;
            lastBlocked = name;
        }
        Blocklist.recordQuery(this, name, block);
        String prefix = block ? "✓ " : (whitelisted ? "☆ " : "· ");
        note(prefix + nowTime() + "|" + (name == null ? "?" : name));

        byte[] answer;
        if (block) {
            answer = nxdomain(query);
        } else {
            answer = forward(query);
            if (answer == null) note("! " + nowTime() + "|ບໍ່ມີຄຳຕອບ: " + (name == null ? "?" : name));
        }
        if (answer != null) sendAnswer(p, ihl, answer);
    }

    private void sendAnswer(byte[] req, int ihl, byte[] dns) {
        int total = 20 + 8 + dns.length;
        byte[] p = new byte[total];
        p[0] = 0x45;
        p[1] = 0;
        p[2] = (byte) (total >> 8);
        p[3] = (byte) total;
        p[4] = req[4];
        p[5] = req[5];
        p[6] = 0x40;
        p[7] = 0;
        p[8] = 64;
        p[9] = 17;
        p[12] = req[16]; p[13] = req[17]; p[14] = req[18]; p[15] = req[19];
        p[16] = req[12]; p[17] = req[13]; p[18] = req[14]; p[19] = req[15];
        p[20] = req[ihl + 2];
        p[21] = req[ihl + 3];
        p[22] = req[ihl];
        p[23] = req[ihl + 1];
        int ul = 8 + dns.length;
        p[24] = (byte) (ul >> 8);
        p[25] = (byte) ul;
        p[26] = 0;
        p[27] = 0;
        System.arraycopy(dns, 0, p, 28, dns.length);

        int sum = 0;
        for (int i = 0; i < 20; i += 2) sum += ((p[i] & 0xFF) << 8) | (p[i + 1] & 0xFF);
        while ((sum >> 16) != 0) sum = (sum & 0xFFFF) + (sum >> 16);
        int c = ~sum & 0xFFFF;
        p[10] = (byte) (c >> 8);
        p[11] = (byte) c;

        synchronized (writeLock) {
            try {
                FileOutputStream o = tunOut;
                if (o != null) o.write(p);
            } catch (Throwable ignored) {}
        }
    }

    // ---------------------------------------------------------------- dns helpers

    private byte[] forward(byte[] query) {
        byte[] ans = forwardToUpstreams(query);
        if (ans != null) return ans;
        collectUpstreams();
        return forwardToUpstreams(query);
    }

    private byte[] forwardToUpstreams(byte[] query) {
        List<InetAddress> servers = upstreams;
        for (InetAddress up : servers) {
            DatagramSocket s = null;
            try {
                s = new DatagramSocket();
                if (!protect(s)) {
                    s.close();
                    continue;
                }
                s.setSoTimeout(1200);
                long t0 = System.nanoTime();
                s.send(new DatagramPacket(query, query.length, up, 53));
                byte[] rb = new byte[4096];
                DatagramPacket rp = new DatagramPacket(rb, rb.length);
                s.receive(rp);
                if (rp.getLength() >= 12 && rb[0] == query[0] && rb[1] == query[1]) {
                    lastPingMs = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);
                    return Arrays.copyOf(rb, rp.getLength());
                }
            } catch (Throwable ignored) {
            } finally {
                if (s != null) {
                    try { s.close(); } catch (Throwable ignored) {}
                }
            }
        }
        return null;
    }

    private byte[] nxdomain(byte[] q) {
        int qlen = questionLength(q);
        byte[] r = new byte[12 + qlen];
        System.arraycopy(q, 0, r, 0, 12 + qlen);
        int flags = ((q[2] & 0xFF) << 8) | (q[3] & 0xFF);
        flags = (flags & 0x0100) | 0x8000 | 0x0080 | 0x0003;
        r[2] = (byte) (flags >> 8);
        r[3] = (byte) flags;
        r[6] = 0; r[7] = 0;
        r[8] = 0; r[9] = 0;
        r[10] = 0; r[11] = 0;
        return r;
    }

    private int questionLength(byte[] d) {
        int i = 12;
        while (i < d.length) {
            int len = d[i] & 0xFF;
            if (len == 0) { i++; break; }
            if ((len & 0xC0) == 0xC0) { i += 2; break; }
            i += 1 + len;
        }
        i += 4;
        if (i > d.length) return d.length - 12;
        return i - 12;
    }

    private String queryName(byte[] d) {
        if (d.length < 13) return null;
        StringBuilder sb = new StringBuilder();
        int i = 12;
        int guard = 0;
        while (i < d.length && guard++ < 128) {
            int len = d[i] & 0xFF;
            if (len == 0) break;
            if ((len & 0xC0) == 0xC0) break;
            i++;
            if (i + len > d.length) break;
            if (sb.length() > 0) sb.append('.');
            sb.append(new String(d, i, len));
            i += len;
        }
        if (sb.length() == 0) return null;
        return sb.toString().toLowerCase(Locale.US);
    }
}

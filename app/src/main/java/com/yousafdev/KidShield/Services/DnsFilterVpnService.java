package com.yousafdev.KidShield.Services;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.yousafdev.KidShield.Models.BrowsingEntry;
import com.yousafdev.KidShield.R;
import com.yousafdev.KidShield.Utils.AlertReporter;
import com.yousafdev.KidShield.Utils.KidPrefs;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DnsFilterVpnService extends VpnService {

    private static final String TAG = "DnsFilterVpnService";
    private static final String CHANNEL_ID = "KidShieldVpnChannel";
    private static final int NOTIFICATION_ID = 202;
    public static final String ACTION_STOP = "com.yousafdev.KidShield.STOP_VPN";

    private static final String VPN_ADDRESS = "10.0.0.2";
    private static final String VPN_DNS = "10.0.0.2";

    private static final Set<String> BUILTIN_ADULT_DOMAINS = new HashSet<>(Arrays.asList(
            "pornhub.com", "xvideos.com", "xnxx.com", "xhamster.com", "redtube.com",
            "youporn.com", "onlyfans.com", "chaturbate.com", "bet365.com", "1xbet.com",
            "spankbang.com", "eporner.com", "tnaflix.com", "beeg.com", "stripchat.com",
            "livejasmin.com", "bongacams.com", "camsoda.com", "myfreecams.com",
            "stake.com", "1xbet.in", "parimatch.com", "dafabet.com", "betway.com",
            "rummy.com", "dream11.com", "mpl.live"
    ));

    // Secure DNS (DoH) endpoints: blocking these forces Chrome etc. back to
    // plain DNS, which this filter can see. Without this, DoH bypasses us.
    private static final Set<String> DOH_DOMAINS = new HashSet<>(Arrays.asList(
            "dns.google", "dns.google.com", "cloudflare-dns.com",
            "mozilla.cloudflare-dns.com", "chrome.cloudflare-dns.com",
            "dns.quad9.net", "doh.opendns.com", "dns.adguard-dns.com",
            "doh.cleanbrowsing.org", "dns.nextdns.io", "doh.dns.sb",
            "dns.twnic.tw", "doh.ffmuc.net", "dns.digitale-gesellschaft.ch"
    ));

    private final Map<String, byte[]> dnsCache = new HashMap<>();
    private final Map<String, Long> dnsCacheTime = new HashMap<>();

    private final Set<String> blockedDomains = new HashSet<>();
    private final Set<String> allowedDomains = new HashSet<>();
    private final Map<String, Long> recentLogCache = new HashMap<>();

    private ParcelFileDescriptor vpnInterface;
    private volatile boolean running = false;
    private Thread packetThread;
    private ExecutorService dnsExecutor;
    private DatabaseReference userRef;
    private ValueEventListener filterListener;

    @Override
    public void onCreate() {
        super.onCreate();
        dnsExecutor = Executors.newFixedThreadPool(4);
        subscribeToWebFilterRules();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopVpn();
            stopSelf();
            return START_NOT_STICKY;
        }
        startForegroundNotification();
        startVpn();
        return START_STICKY;
    }

    private void startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "KidShield Safe Web Filter", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
        Notification notif = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("KidShield Safe Web Filter")
                .setContentText("Web & content filtering is active.")
                .setSmallIcon(R.drawable.ic_check)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notif);
        }
    }

    private void subscribeToWebFilterRules() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) return;
        userRef = FirebaseDatabase.getInstance().getReference("users").child(user.getUid());
        filterListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Boolean adult = snapshot.child("adultFilterEnabled").getValue(Boolean.class);
                Boolean whitelistOnly = snapshot.child("whitelistOnly").getValue(Boolean.class);
                KidPrefs.setAdultFilterEnabled(DnsFilterVpnService.this, adult == null || adult);
                KidPrefs.setWhitelistOnly(DnsFilterVpnService.this, Boolean.TRUE.equals(whitelistOnly));

                blockedDomains.clear();
                for (DataSnapshot d : snapshot.child("blocked_domains").getChildren()) {
                    String val = d.getValue(String.class);
                    if (val != null && !val.trim().isEmpty()) {
                        blockedDomains.add(normalizeDomain(val));
                    }
                }
                allowedDomains.clear();
                for (DataSnapshot d : snapshot.child("allowed_domains").getChildren()) {
                    String val = d.getValue(String.class);
                    if (val != null && !val.trim().isEmpty()) {
                        allowedDomains.add(normalizeDomain(val));
                    }
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        };
        userRef.child("web_filter").addValueEventListener(filterListener);
    }

    private void startVpn() {
        if (running) return;
        try {
            Builder builder = new Builder()
                    .setSession("KidShield DNS Filter")
                    .addAddress(VPN_ADDRESS, 32)
                    .addDnsServer(VPN_DNS)
                    .addRoute(VPN_DNS, 32);
            try {
                builder.addDisallowedApplication(getPackageName());
            } catch (Exception ignored) {}

            vpnInterface = builder.establish();
            if (vpnInterface == null) {
                Log.e(TAG, "VPN permission not granted; stopping.");
                stopSelf();
                return;
            }
            running = true;
            packetThread = new Thread(this::runVpnLoop, "KidShieldDnsVpn");
            packetThread.start();
        } catch (Exception e) {
            Log.e(TAG, "Failed to establish VPN", e);
            stopSelf();
        }
    }

    private void runVpnLoop() {
        FileInputStream in = new FileInputStream(vpnInterface.getFileDescriptor());
        FileOutputStream out = new FileOutputStream(vpnInterface.getFileDescriptor());
        byte[] packet = new byte[32767];

        while (running) {
            try {
                int length = in.read(packet);
                if (length <= 0) continue;
                byte[] copy = Arrays.copyOf(packet, length);
                dnsExecutor.execute(() -> handleIpPacket(copy, out));
            } catch (Exception e) {
                if (running) Log.e(TAG, "VPN read error", e);
                break;
            }
        }
    }

    private void handleIpPacket(byte[] pkt, FileOutputStream out) {
        if (pkt.length < 28) return;
        int version = (pkt[0] >> 4) & 0x0F;
        if (version != 4) return;
        int ihl = (pkt[0] & 0x0F) * 4;
        int protocol = pkt[9] & 0xFF;
        if (protocol != 17 || pkt.length < ihl + 8) return; // UDP only

        int destPort = ((pkt[ihl + 2] & 0xFF) << 8) | (pkt[ihl + 3] & 0xFF);
        if (destPort != 53) return;

        int udpLen = ((pkt[ihl + 4] & 0xFF) << 8) | (pkt[ihl + 5] & 0xFF);
        int dnsOffset = ihl + 8;
        int dnsLen = Math.min(udpLen - 8, pkt.length - dnsOffset);
        if (dnsLen < 12) return;

        byte[] dnsQuery = Arrays.copyOfRange(pkt, dnsOffset, dnsOffset + dnsLen);
        String domain = parseDnsQueryDomain(dnsQuery);
        if (domain == null) return;

        boolean blocked = shouldBlockDomain(domain);
        logDomainVisit(domain, blocked);

        byte[] dnsResponse;
        if (blocked) {
            dnsResponse = buildBlockedDnsResponse(dnsQuery);
        } else {
            dnsResponse = cachedOrForward(domain, dnsQuery);
        }
        if (dnsResponse == null) return;

        byte[] ipResp = buildUdpIpResponse(pkt, ihl, dnsResponse);
        synchronized (out) {
            try {
                out.write(ipResp);
            } catch (Exception e) {
                Log.w(TAG, "Failed writing VPN response", e);
            }
        }
    }

    private boolean shouldBlockDomain(String domain) {
        String norm = normalizeDomain(domain);
        if (matchesSet(norm, DOH_DOMAINS)) return true;
        if (matchesSet(norm, allowedDomains)) return false;
        if (KidPrefs.isWhitelistOnly(this)) return true;
        if (matchesSet(norm, blockedDomains)) return true;
        if (KidPrefs.isAdultFilterEnabled(this) && matchesSet(norm, BUILTIN_ADULT_DOMAINS)) return true;
        return false;
    }

    private boolean matchesSet(String domain, Set<String> set) {
        if (set.contains(domain)) return true;
        for (String item : set) {
            if (domain.endsWith("." + item)) return true;
        }
        return false;
    }

    private String normalizeDomain(String d) {
        String s = d.trim().toLowerCase(Locale.ROOT);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        if (s.startsWith("www.")) s = s.substring(4);
        return s;
    }

    private byte[] cachedOrForward(String domain, byte[] dnsQuery) {
        String key = normalizeDomain(domain);
        long now = System.currentTimeMillis();
        synchronized (dnsCache) {
            byte[] cached = dnsCache.get(key);
            Long at = dnsCacheTime.get(key);
            if (cached != null && at != null && now - at < 60_000L) {
                byte[] resp = Arrays.copyOf(cached, cached.length);
                resp[0] = dnsQuery[0];
                resp[1] = dnsQuery[1];
                return resp;
            }
        }
        byte[] resp = forwardDnsQuery(dnsQuery);
        if (resp != null) {
            synchronized (dnsCache) {
                if (dnsCache.size() > 500) { dnsCache.clear(); dnsCacheTime.clear(); }
                dnsCache.put(key, Arrays.copyOf(resp, resp.length));
                dnsCacheTime.put(key, now);
            }
        }
        return resp;
    }

    private byte[] forwardDnsQuery(byte[] dnsQuery) {
        String upstream = KidPrefs.isAdultFilterEnabled(this) ? "1.1.1.3" : "8.8.8.8";
        try (DatagramSocket socket = new DatagramSocket()) {
            protect(socket);
            socket.setSoTimeout(3000);
            InetAddress dnsAddr = InetAddress.getByName(upstream);
            DatagramPacket outPkt = new DatagramPacket(dnsQuery, dnsQuery.length, dnsAddr, 53);
            socket.send(outPkt);

            byte[] buf = new byte[4096];
            DatagramPacket inPkt = new DatagramPacket(buf, buf.length);
            socket.receive(inPkt);
            return Arrays.copyOf(buf, inPkt.getLength());
        } catch (Exception e) {
            return null;
        }
    }

    private byte[] buildBlockedDnsResponse(byte[] query) {
        byte[] resp = Arrays.copyOf(query, query.length);
        // Set QR=1 (response), RA=1, RCODE=3 (NXDOMAIN)
        resp[2] = (byte) ((resp[2] & 0xFF) | 0x81);
        resp[3] = (byte) (((resp[3] & 0xFF) & 0xF0) | 0x83);
        return resp;
    }

    private String parseDnsQueryDomain(byte[] dns) {
        try {
            int idx = 12;
            StringBuilder sb = new StringBuilder();
            while (idx < dns.length) {
                int len = dns[idx] & 0xFF;
                if (len == 0) break;
                if ((len & 0xC0) == 0xC0 || idx + 1 + len > dns.length) return null;
                if (sb.length() > 0) sb.append('.');
                sb.append(new String(dns, idx + 1, len));
                idx += 1 + len;
            }
            String result = sb.toString();
            return result.isEmpty() ? null : result;
        } catch (Exception e) {
            return null;
        }
    }

    private byte[] buildUdpIpResponse(byte[] reqIp, int reqIhl, byte[] dnsPayload) {
        int totalLen = 20 + 8 + dnsPayload.length;
        ByteBuffer buf = ByteBuffer.allocate(totalLen);

        // IPv4 Header
        buf.put((byte) 0x45);
        buf.put((byte) 0x00);
        buf.putShort((short) totalLen);
        buf.putShort((short) 0);
        buf.putShort((short) 0x4000);
        buf.put((byte) 64);
        buf.put((byte) 17);
        buf.putShort((short) 0);
        // Swap src and dst IP
        buf.put(reqIp, 16, 4);
        buf.put(reqIp, 12, 4);

        // UDP Header: swap src/dst ports
        buf.put(reqIp, reqIhl + 2, 2);
        buf.put(reqIp, reqIhl, 2);
        buf.putShort((short) (8 + dnsPayload.length));
        buf.putShort((short) 0); // UDP checksum optional on IPv4
        buf.put(dnsPayload);

        byte[] out = buf.array();
        int csum = ipChecksum(out, 20);
        out[10] = (byte) ((csum >> 8) & 0xFF);
        out[11] = (byte) (csum & 0xFF);
        return out;
    }

    private int ipChecksum(byte[] data, int len) {
        int sum = 0;
        for (int i = 0; i < len; i += 2) {
            int word = ((data[i] & 0xFF) << 8) | (data[i + 1] & 0xFF);
            sum += word;
            if ((sum & 0xFFFF0000) != 0) {
                sum = (sum & 0xFFFF) + 1;
            }
        }
        return (~sum) & 0xFFFF;
    }

    private void logDomainVisit(String domain, boolean blocked) {
        if (userRef == null) return;
        String norm = normalizeDomain(domain);
        long now = System.currentTimeMillis();
        synchronized (recentLogCache) {
            Long prev = recentLogCache.get(norm);
            if (prev != null && (now - prev) < 60_000L) return;
            recentLogCache.put(norm, now);
        }
        userRef.child("data").child("browsing_history").push().setValue(new BrowsingEntry(norm, blocked, now));
        if (blocked) {
            AlertReporter.sendAlert("WEB_BLOCKED", "Blocked Website Attempt", "Blocked access to: " + norm, "MEDIUM");
        }
    }

    private void stopVpn() {
        running = false;
        try {
            if (vpnInterface != null) {
                vpnInterface.close();
                vpnInterface = null;
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        stopVpn();
        if (dnsExecutor != null) dnsExecutor.shutdownNow();
        if (userRef != null && filterListener != null) {
            userRef.child("web_filter").removeEventListener(filterListener);
        }
    }
}

package com.yousafdev.KidShield.Utils;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;
import org.webrtc.PeerConnection;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * TURN ICE servers laata hai — pehle Metered Open Relay (free, card nahi
 * lagta), phir Cloudflare Worker. Metered: GET
 * https://{app}.metered.live/api/v1/turn/credentials?apiKey={key}
 * Cloudflare Worker: GET {workerUrl}/ice-servers, header X-KidShield-Token.
 * Fail/timeout par khaali list milti hai — caller purane STUN/manual
 * TURN raste se bina ruke aage badhta hai. Koi secret yahan nahi hai;
 * URL aur token parent app se Firebase turn_config me aate hain.
 */
public final class CloudflareTurnHelper {

    private static final String TAG = "CloudflareTurnHelper";
    private static final int TIMEOUT_MS = 5000;
    // turn:host:53 ya turns:host:53?transport=tcp — port 53 wale URL
    // kai network/browser par block hote hain, isliye hata do.
    private static final Pattern PORT_53 = Pattern.compile(":53(\\?|$)");

    public interface Callback {
        /** Hamesha main thread par bulaya jata hai. Fail par khaali list. */
        void onResult(@NonNull List<PeerConnection.IceServer> servers);
    }

    public interface CombinedCallback {
        /** source: "Metered", "Cloudflare" ya "" (kuch nahi mila). */
        void onResult(@NonNull List<PeerConnection.IceServer> servers, @NonNull String source);
    }

    private CloudflareTurnHelper() {}

    public static boolean isConfigured(String workerUrl, String workerToken) {
        return workerUrl != null && !workerUrl.trim().isEmpty()
                && workerToken != null && !workerToken.trim().isEmpty();
    }

    public static boolean isMeteredConfigured(String meteredApp, String meteredApiKey) {
        return meteredApp != null && meteredApp.trim().matches("[A-Za-z0-9-]+")
                && meteredApiKey != null && !meteredApiKey.trim().isEmpty();
    }

    public static void fetchIceServers(String workerUrl, String workerToken,
                                       @NonNull Callback callback) {
        if (!isConfigured(workerUrl, workerToken)) {
            callback.onResult(new ArrayList<>());
            return;
        }
        fetchFromUrl(endpointFor(workerUrl.trim()), "X-KidShield-Token",
                workerToken.trim(), callback);
    }

    public static void fetchMeteredIceServers(String meteredApp, String meteredApiKey,
                                              @NonNull Callback callback) {
        if (!isMeteredConfigured(meteredApp, meteredApiKey)) {
            callback.onResult(new ArrayList<>());
            return;
        }
        try {
            String endpoint = "https://" + meteredApp.trim().toLowerCase()
                    + ".metered.live/api/v1/turn/credentials?apiKey="
                    + URLEncoder.encode(meteredApiKey.trim(), "UTF-8");
            fetchFromUrl(endpoint, null, null, callback);
        } catch (Exception e) {
            Log.w(TAG, "Metered URL ban nahi paya: " + e.getMessage());
            callback.onResult(new ArrayList<>());
        }
    }

    /**
     * Pehle Metered (free jugaad), na mile to Cloudflare Worker.
     * Dono fail hon to khaali list + source "" — caller STUN/manual
     * TURN se bina ruke aage badhta hai.
     */
    public static void fetchCombinedIceServers(String meteredApp, String meteredApiKey,
                                               String workerUrl, String workerToken,
                                               @NonNull CombinedCallback callback) {
        fetchMeteredIceServers(meteredApp, meteredApiKey, meteredServers -> {
            if (!meteredServers.isEmpty()) {
                callback.onResult(meteredServers, "Metered");
                return;
            }
            fetchIceServers(workerUrl, workerToken, cfServers ->
                    callback.onResult(cfServers, cfServers.isEmpty() ? "" : "Cloudflare"));
        });
    }

    private static void fetchFromUrl(String endpoint, String headerName, String headerValue,
                                     @NonNull Callback callback) {
        new Thread(() -> {
            List<PeerConnection.IceServer> servers = new ArrayList<>();
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(endpoint).openConnection();
                conn.setConnectTimeout(TIMEOUT_MS);
                conn.setReadTimeout(TIMEOUT_MS);
                conn.setRequestMethod("GET");
                if (headerName != null && headerValue != null) {
                    conn.setRequestProperty(headerName, headerValue);
                }
                conn.setRequestProperty("Accept", "application/json");
                int code = conn.getResponseCode();
                if (code >= 200 && code < 300) {
                    servers = parseIceServers(readAll(conn.getInputStream()));
                } else {
                    Log.w(TAG, "TURN fetch HTTP " + code + " — fallback");
                }
            } catch (Exception e) {
                Log.w(TAG, "TURN fetch fail — fallback: " + e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
            final List<PeerConnection.IceServer> result = servers;
            new Handler(Looper.getMainLooper()).post(() -> callback.onResult(result));
        }, "kidshield-turn-fetch").start();
    }

    private static String endpointFor(String workerUrl) {
        String u = workerUrl;
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        if (u.endsWith("/ice-servers")) return u;
        return u + "/ice-servers";
    }

    private static String readAll(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    /**
     * Jawab teeno shaklon me sambhalo:
     * Metered: [{"urls":"turn:..","username":"..","credential":".."}]
     * Cloudflare: {"iceServers":[{...}]} ya {"iceServers":{...}}
     */
    static List<PeerConnection.IceServer> parseIceServers(String json) {
        List<PeerConnection.IceServer> out = new ArrayList<>();
        try {
            String trimmed = json == null ? "" : json.trim();
            if (trimmed.startsWith("[")) {
                JSONArray arr = new JSONArray(trimmed);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject entry = arr.optJSONObject(i);
                    if (entry != null) addEntry(out, entry);
                }
                return out;
            }
            JSONObject root = new JSONObject(trimmed);
            Object ice = root.opt("iceServers");
            if (ice instanceof JSONArray) {
                JSONArray arr = (JSONArray) ice;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject entry = arr.optJSONObject(i);
                    if (entry != null) addEntry(out, entry);
                }
            } else if (ice instanceof JSONObject) {
                addEntry(out, (JSONObject) ice);
            }
        } catch (Exception e) {
            Log.w(TAG, "iceServers parse fail: " + e.getMessage());
        }
        return out;
    }

    private static void addEntry(List<PeerConnection.IceServer> out, JSONObject entry) {
        String username = entry.optString("username", "");
        String credential = entry.optString("credential", "");
        if (credential.isEmpty()) credential = entry.optString("password", "");

        List<String> urls = new ArrayList<>();
        Object rawUrls = entry.opt("urls");
        if (rawUrls instanceof JSONArray) {
            JSONArray arr = (JSONArray) rawUrls;
            for (int i = 0; i < arr.length(); i++) {
                String u = arr.optString(i, "");
                if (!u.trim().isEmpty()) urls.add(u.trim());
            }
        } else if (rawUrls instanceof String) {
            String u = ((String) rawUrls).trim();
            if (!u.isEmpty()) urls.add(u);
        }

        for (String url : urls) {
            String lower = url.toLowerCase();
            boolean isStun = lower.startsWith("stun:");
            boolean isTurn = lower.startsWith("turn:") || lower.startsWith("turns:");
            if (!isStun && !isTurn) continue;
            if (PORT_53.matcher(lower).find()) continue;
            PeerConnection.IceServer.Builder b = PeerConnection.IceServer.builder(url);
            // Username/credential sirf TURN par; STUN par nahi.
            if (isTurn) {
                if (!username.isEmpty()) b.setUsername(username);
                if (!credential.isEmpty()) b.setPassword(credential);
            }
            out.add(b.createIceServer());
        }
    }
}

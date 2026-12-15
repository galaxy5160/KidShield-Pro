package com.yousafdev.KidShield.Activities;

import android.content.Context;
import android.media.AudioManager;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.database.ChildEventListener;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.yousafdev.KidShield.R;
import com.yousafdev.KidShield.Services.RemoteStreamService;
import com.yousafdev.KidShield.Utils.CloudflareTurnHelper;

import org.webrtc.AudioTrack;
import org.webrtc.DataChannel;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.EglBase;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStream;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RtpReceiver;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;
import org.webrtc.SurfaceViewRenderer;
import org.webrtc.VideoTrack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class RemoteMonitorActivity extends AppCompatActivity {

    private static final String TAG = "RemoteMonitorActivity";

    private DatabaseReference childRef, signalingRef;
    private SurfaceViewRenderer remoteView;
    private TextView statusText;

    private EglBase eglBase;
    private PeerConnectionFactory factory;
    private PeerConnection peerConnection;
    private ValueEventListener offerListener;
    private ChildEventListener childIceListener;
    private TextView statsText;
    private String quality = "AUTO";
    private String autoLevel = RemoteStreamService.QUALITY_BALANCED;
    private String currentMode = null;
    private boolean torchOn = false;
    private long lastAutoChangeMs = 0L;
    private final java.util.List<PeerConnection.IceServer> turnServers = new java.util.ArrayList<>();
    // Cloudflare Worker se har stream se pehle fresh ICE servers aate hain.
    private final java.util.List<PeerConnection.IceServer> workerServers = new java.util.ArrayList<>();
    private String manualTurnUrls = "";
    private String manualTurnUsername = "";
    private String manualTurnCredential = "";
    private String workerUrl = "";
    private String workerToken = "";
    private String meteredApp = "";
    private String meteredApiKey = "";
    private int streamGeneration = 0;
    private boolean offerApplied = false;
    private final java.util.List<IceCandidate> pendingChildIce = new java.util.ArrayList<>();
    private final android.os.Handler statsHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private long lastBytesReceived = 0L;
    private long lastStatsMs = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_remote_monitor);

        String childUid = getIntent().getStringExtra("CHILD_UID");
        if (childUid == null) {
            finish();
            return;
        }
        childRef = FirebaseDatabase.getInstance().getReference("users").child(childUid);
        signalingRef = childRef.child("webrtc_signaling");

        statusText = findViewById(R.id.textView_stream_status);
        statsText = findViewById(R.id.textView_stream_stats);
        remoteView = findViewById(R.id.surface_remote_video);

        eglBase = EglBase.create();
        remoteView.init(eglBase.getEglBaseContext(), null);
        remoteView.setEnableHardwareScaler(true);
        remoteView.setScalingType(org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FIT);
        remoteView.setMirror(false);
        remoteView.setFpsReduction(30f);

        findViewById(R.id.button_quality_auto).setOnClickListener(v -> setQuality("AUTO"));
        findViewById(R.id.button_quality_smooth).setOnClickListener(v -> setQuality(RemoteStreamService.QUALITY_SMOOTH));
        findViewById(R.id.button_quality_balanced).setOnClickListener(v -> setQuality(RemoteStreamService.QUALITY_BALANCED));
        findViewById(R.id.button_quality_sharp).setOnClickListener(v -> setQuality(RemoteStreamService.QUALITY_SHARP));
        findViewById(R.id.button_turn_settings).setOnClickListener(v -> promptTurnSettings());
        setQuality("AUTO");
        loadTurnConfig();

        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am != null) {
            am.setMode(AudioManager.MODE_IN_COMMUNICATION);
            am.setSpeakerphoneOn(true);
        }

        findViewById(R.id.button_front_camera).setOnClickListener(v -> sendCommand(RemoteStreamService.MODE_CAMERA_FRONT));
        findViewById(R.id.button_back_camera).setOnClickListener(v -> sendCommand(RemoteStreamService.MODE_CAMERA_BACK));
        findViewById(R.id.button_screen_mirror).setOnClickListener(v -> sendCommand(RemoteStreamService.MODE_SCREEN));
        findViewById(R.id.button_one_way_audio).setOnClickListener(v -> sendCommand(RemoteStreamService.MODE_AUDIO_ONLY));
        findViewById(R.id.button_torch).setOnClickListener(v -> toggleTorch());
        findViewById(R.id.button_stop_stream).setOnClickListener(v -> {
            sendCommand(RemoteStreamService.MODE_STOP);
            closePeer();
            statusText.setText("Stream stopped");
        });
    }

    private void setQuality(String q) {
        quality = q;
        statusText.setText("Quality: " + q + " — mode chuno (Auto = network dekh kar khud badlega, Smooth = sabse kam lag)");
    }

    private String effectiveQuality() {
        return "AUTO".equals(quality) ? autoLevel : quality;
    }

    private void loadTurnConfig() {
        loadTurnConfig(null);
    }

    private void loadTurnConfig(@Nullable Runnable afterLoad) {
        childRef.child("turn_config").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                turnServers.clear();
                String urls = snapshot.child("urls").getValue(String.class);
                String username = snapshot.child("username").getValue(String.class);
                String credential = snapshot.child("credential").getValue(String.class);
                manualTurnUrls = urls != null ? urls : "";
                manualTurnUsername = username != null ? username : "";
                manualTurnCredential = credential != null ? credential : "";
                String wUrl = snapshot.child("workerUrl").getValue(String.class);
                String wToken = snapshot.child("workerToken").getValue(String.class);
                workerUrl = wUrl != null ? wUrl : "";
                workerToken = wToken != null ? wToken : "";
                String mApp = snapshot.child("meteredApp").getValue(String.class);
                String mKey = snapshot.child("meteredApiKey").getValue(String.class);
                meteredApp = mApp != null ? mApp : "";
                meteredApiKey = mKey != null ? mKey : "";
                if (urls != null && !urls.trim().isEmpty()) {
                    PeerConnection.IceServer.Builder b = PeerConnection.IceServer.builder(urls.trim());
                    if (username != null) b.setUsername(username);
                    if (credential != null) b.setPassword(credential);
                    turnServers.add(b.createIceServer());
                }
                if (afterLoad != null) afterLoad.run();
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {
                if (afterLoad != null) afterLoad.run();
            }
        });
    }

    private void promptTurnSettings() {
        android.widget.LinearLayout layout = new android.widget.LinearLayout(this);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        android.widget.EditText urls = new android.widget.EditText(this);
        urls.setHint("turn:server.example.com:3478");
        android.widget.EditText user = new android.widget.EditText(this);
        user.setHint("Username");
        android.widget.EditText pass = new android.widget.EditText(this);
        pass.setHint("Password / credential");
        pass.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        android.widget.EditText meteredAppField = new android.widget.EditText(this);
        meteredAppField.setHint("Metered App Name (free, card nahi lagta)");
        android.widget.EditText meteredKeyField = new android.widget.EditText(this);
        meteredKeyField.setHint("Metered API Key");
        meteredKeyField.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        android.widget.EditText cfWorkerUrl = new android.widget.EditText(this);
        cfWorkerUrl.setHint("Cloudflare Worker URL (https://...workers.dev)");
        cfWorkerUrl.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        android.widget.EditText cfWorkerToken = new android.widget.EditText(this);
        cfWorkerToken.setHint("Cloudflare Access Token");
        cfWorkerToken.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        // Pehle se save values dikhao taaki galti se khaali save na ho jaye.
        urls.setText(manualTurnUrls);
        user.setText(manualTurnUsername);
        pass.setText(manualTurnCredential);
        cfWorkerUrl.setText(workerUrl);
        cfWorkerToken.setText(workerToken);
        meteredAppField.setText(meteredApp);
        meteredKeyField.setText(meteredApiKey);
        layout.addView(meteredAppField); layout.addView(meteredKeyField);
        layout.addView(cfWorkerUrl); layout.addView(cfWorkerToken);
        layout.addView(urls); layout.addView(user); layout.addView(pass);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("TURN Server")
                .setMessage("Alag-alag mobile network par kam lag ke liye TURN server chahiye. Sabse aasan free jugaad: dashboard.metered.ca/signup par free account banao (card nahi lagta), TURN Server > Credentials me ek credential banao, uski API Key aur apna App Name yahan dalo. Ya Cloudflare Worker, ya apna TURN server dalo. Sab khaali chhodo to sirf STUN chalega.")
                .setView(layout)
                .setPositiveButton("Save", (d, w) -> {
                    Map<String, Object> cfg = new HashMap<>();
                    cfg.put("urls", urls.getText().toString().trim());
                    cfg.put("username", user.getText().toString().trim());
                    cfg.put("credential", pass.getText().toString().trim());
                    cfg.put("workerUrl", cfWorkerUrl.getText().toString().trim());
                    cfg.put("workerToken", cfWorkerToken.getText().toString().trim());
                    cfg.put("meteredApp", meteredAppField.getText().toString().trim());
                    cfg.put("meteredApiKey", meteredKeyField.getText().toString().trim());
                    // Turant istemal ke liye local copy bhi update karo.
                    manualTurnUrls = (String) cfg.get("urls");
                    manualTurnUsername = (String) cfg.get("username");
                    manualTurnCredential = (String) cfg.get("credential");
                    workerUrl = (String) cfg.get("workerUrl");
                    workerToken = (String) cfg.get("workerToken");
                    meteredApp = (String) cfg.get("meteredApp");
                    meteredApiKey = (String) cfg.get("meteredApiKey");
                    childRef.child("turn_config").setValue(cfg);
                    loadTurnConfig();
                    statusText.setText("TURN settings save ho gayi");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Torch sirf back camera stream me chalti hai. */
    private void toggleTorch() {
        if (!RemoteStreamService.MODE_CAMERA_BACK.equals(currentMode)) {
            Toast.makeText(this, "Pehle Back Camera chalao — torch sirf usi me chalegi",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        torchOn = !torchOn;
        // Sirf torch node badlo; child side stream restart nahi karta.
        childRef.child("remote_command").child("torch").setValue(torchOn);
        statusText.setText(torchOn ? "Torch ON bheja" : "Torch OFF bheja");
    }

    private void sendCommand(String action) {
        closePeer();
        torchOn = false;
        final int generation = ++streamGeneration;
        if (RemoteStreamService.MODE_STOP.equals(action)) {
            currentMode = null;
            workerServers.clear();
            childRef.child("remote_command").child("action").setValue(action);
            return;
        }
        statusText.setText("Requesting " + action + "...");
        // Stream se pehle Cloudflare Worker se fresh ICE servers lao.
        // Worker set nahi hai ya fail ho jaye to khaali list milegi aur
        // purana STUN + manual TURN rasta bina ruke chalega.
        // Taza turn_config padho (abhi-abhi save kiya ho sakta hai), phir Worker.
        loadTurnConfig(() -> {
            if (generation != streamGeneration || isFinishing() || isDestroyed()) return;
            boolean turnSet = CloudflareTurnHelper.isMeteredConfigured(meteredApp, meteredApiKey)
                    || CloudflareTurnHelper.isConfigured(workerUrl, workerToken);
            CloudflareTurnHelper.fetchCombinedIceServers(meteredApp, meteredApiKey,
                    workerUrl, workerToken, (servers, source) -> {
                if (generation != streamGeneration || isFinishing() || isDestroyed()) return;
                workerServers.clear();
                workerServers.addAll(servers);
                if (turnSet) {
                    statusText.setText(servers.isEmpty()
                            ? "TURN nahi mila — STUN/manual TURN se koshish..."
                            : source + " TURN taiyaar (" + servers.size()
                                    + " server) — Requesting " + action + "...");
                }
                proceedSendCommand(action, generation);
            });
        });
    }

    private void proceedSendCommand(String action, int generation) {
        signalingRef.removeValue((err, ref) -> {
            if (generation != streamGeneration) return;
            Map<String, Object> cmd = new HashMap<>();
            cmd.put("action", action);
            cmd.put("quality", effectiveQuality());
            currentMode = action;
            cmd.put("timestamp", System.currentTimeMillis());
            childRef.child("remote_command").setValue(cmd);
            startListeningForOffer();
        });
    }

    private void startListeningForOffer() {
        initPeerConnection();

        offerListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (offerApplied) return;
                String sdp = snapshot.child("sdp").getValue(String.class);
                String type = snapshot.child("type").getValue(String.class);
                if (sdp == null || type == null || peerConnection == null) return;
                offerApplied = true;

                statusText.setText("Connecting WebRTC stream...");
                SessionDescription offer = new SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp);
                peerConnection.setRemoteDescription(new SimpleSdpObserver() {
                    @Override
                    public void onSetSuccess() {
                        if (peerConnection != null) {
                            for (IceCandidate c : pendingChildIce) peerConnection.addIceCandidate(c);
                        }
                        pendingChildIce.clear();
                        MediaConstraints mc = new MediaConstraints();
                        peerConnection.createAnswer(new SimpleSdpObserver() {
                            @Override
                            public void onCreateSuccess(SessionDescription answer) {
                                peerConnection.setLocalDescription(new SimpleSdpObserver(), answer);
                                Map<String, Object> ansMap = new HashMap<>();
                                ansMap.put("type", answer.type.canonicalForm());
                                ansMap.put("sdp", answer.description);
                                signalingRef.child("answer").setValue(ansMap);
                            }
                        }, mc);
                    }
                }, offer);
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };
        signalingRef.child("offer").addValueEventListener(offerListener);

        childIceListener = new ChildEventListener() {
            @Override
            public void onChildAdded(@NonNull DataSnapshot snapshot, @Nullable String previousChildName) {
                String sdpMid = snapshot.child("sdpMid").getValue(String.class);
                Integer idx = snapshot.child("sdpMLineIndex").getValue(Integer.class);
                String sdp = snapshot.child("sdp").getValue(String.class);
                if (sdpMid != null && idx != null && sdp != null && peerConnection != null) {
                    IceCandidate cand = new IceCandidate(sdpMid, idx, sdp);
                    if (offerApplied) peerConnection.addIceCandidate(cand);
                    else pendingChildIce.add(cand);
                }
            }
            @Override public void onChildChanged(@NonNull DataSnapshot s, @Nullable String p) {}
            @Override public void onChildRemoved(@NonNull DataSnapshot s) {}
            @Override public void onChildMoved(@NonNull DataSnapshot s, @Nullable String p) {}
            @Override public void onCancelled(@NonNull DatabaseError e) {}
        };
        signalingRef.child("child_candidates").addChildEventListener(childIceListener);
    }

    private void initPeerConnection() {
        PeerConnectionFactory.InitializationOptions opts =
                PeerConnectionFactory.InitializationOptions.builder(getApplicationContext()).createInitializationOptions();
        PeerConnectionFactory.initialize(opts);

        factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(new DefaultVideoEncoderFactory(eglBase.getEglBaseContext(), true, false))
                .setVideoDecoderFactory(new DefaultVideoDecoderFactory(eglBase.getEglBaseContext()))
                .createPeerConnectionFactory();

        List<PeerConnection.IceServer> iceServers = new ArrayList<>();
        iceServers.add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer());
        iceServers.add(PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer());
        iceServers.addAll(turnServers);
        iceServers.addAll(workerServers);

        PeerConnection.RTCConfiguration rtcConfig = new PeerConnection.RTCConfiguration(iceServers);
        rtcConfig.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
        rtcConfig.bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE;
        rtcConfig.rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE;
        rtcConfig.iceCandidatePoolSize = 4;
        rtcConfig.continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY;
        rtcConfig.keyType = PeerConnection.KeyType.ECDSA;

        peerConnection = factory.createPeerConnection(rtcConfig, new PeerConnection.Observer() {
            @Override public void onSignalingChange(PeerConnection.SignalingState s) {}
            @Override public void onIceConnectionChange(PeerConnection.IceConnectionState s) {
                runOnUiThread(() -> {
                    statusText.setText("Stream state: " + s.name() + " (" + quality + ")");
                    if (s == PeerConnection.IceConnectionState.CONNECTED
                            || s == PeerConnection.IceConnectionState.COMPLETED) {
                        startStatsLoop();
                    }
                });
            }
            @Override public void onIceConnectionReceivingChange(boolean b) {}
            @Override public void onIceGatheringChange(PeerConnection.IceGatheringState s) {}
            @Override public void onIceCandidate(IceCandidate c) {
                Map<String, Object> cand = new HashMap<>();
                cand.put("sdpMid", c.sdpMid);
                cand.put("sdpMLineIndex", c.sdpMLineIndex);
                cand.put("sdp", c.sdp);
                signalingRef.child("parent_candidates").push().setValue(cand);
            }
            @Override public void onIceCandidatesRemoved(IceCandidate[] candidates) {}
            @Override public void onAddStream(MediaStream stream) {}
            @Override public void onRemoveStream(MediaStream stream) {}
            @Override public void onDataChannel(DataChannel dc) {}
            @Override public void onRenegotiationNeeded() {}
            @Override public void onAddTrack(RtpReceiver receiver, MediaStream[] mediaStreams) {
                if (receiver.track() instanceof VideoTrack) {
                    VideoTrack vt = (VideoTrack) receiver.track();
                    runOnUiThread(() -> vt.addSink(remoteView));
                } else if (receiver.track() instanceof AudioTrack) {
                    ((AudioTrack) receiver.track()).setEnabled(true);
                }
            }
        });
    }

    private final Runnable statsRunnable = new Runnable() {
        @Override public void run() {
            if (peerConnection == null) return;
            peerConnection.getStats(report -> {
                long now = System.currentTimeMillis();
                for (org.webrtc.RTCStats stats : report.getStatsMap().values()) {
                    if (!"inbound-rtp".equals(stats.getType())) continue;
                    Object kind = stats.getMembers().get("kind");
                    if (kind == null) kind = stats.getMembers().get("mediaType");
                    if (!"video".equals(kind)) continue;
                    Object fps = stats.getMembers().get("framesPerSecond");
                    Object jitter = stats.getMembers().get("jitter");
                    Object bytes = stats.getMembers().get("bytesReceived");
                    Object lost = stats.getMembers().get("packetsLost");
                    long kbps = 0;
                    if (bytes instanceof Number && lastStatsMs > 0 && now > lastStatsMs) {
                        kbps = (((Number) bytes).longValue() - lastBytesReceived) * 8
                                / (now - lastStatsMs);
                    }
                    if (bytes instanceof Number) lastBytesReceived = ((Number) bytes).longValue();
                    lastStatsMs = now;
                    final String line = "FPS " + (fps instanceof Number ? ((Number) fps).intValue() : "-")
                            + " · " + kbps + " kbps"
                            + " · jitter " + (jitter instanceof Number
                                    ? Math.round(((Number) jitter).doubleValue() * 1000) + "ms" : "-")
                            + " · lost " + (lost instanceof Number ? ((Number) lost).longValue() : "-");
                    runOnUiThread(() -> statsText.setText(line + ("AUTO".equals(quality) ? " · Auto: " + autoLevel : "")));
                    maybeAutoAdjust(fps, jitter);
                }
            });
            statsHandler.postDelayed(this, 2000L);
        }
    };

    private void maybeAutoAdjust(Object fpsObj, Object jitterObj) {
        if (!"AUTO".equals(quality) || currentMode == null) return;
        long now = System.currentTimeMillis();
        if (now - lastAutoChangeMs < 15_000L) return;
        double fps = fpsObj instanceof Number ? ((Number) fpsObj).doubleValue() : -1;
        double jitterMs = jitterObj instanceof Number ? ((Number) jitterObj).doubleValue() * 1000 : -1;
        String next = null;
        if ((fps >= 0 && fps < 8) || jitterMs > 120) {
            if (RemoteStreamService.QUALITY_SHARP.equals(autoLevel)) next = RemoteStreamService.QUALITY_BALANCED;
            else if (RemoteStreamService.QUALITY_BALANCED.equals(autoLevel)) next = RemoteStreamService.QUALITY_SMOOTH;
        } else if (fps >= 20 && jitterMs >= 0 && jitterMs < 40) {
            if (RemoteStreamService.QUALITY_SMOOTH.equals(autoLevel)) next = RemoteStreamService.QUALITY_BALANCED;
            else if (RemoteStreamService.QUALITY_BALANCED.equals(autoLevel)) next = RemoteStreamService.QUALITY_SHARP;
        }
        if (next != null) {
            autoLevel = next;
            lastAutoChangeMs = now;
            runOnUiThread(() -> {
                statusText.setText("Auto quality -> " + autoLevel);
                sendCommand(currentMode);
            });
        }
    }

    private void startStatsLoop() {
        statsHandler.removeCallbacks(statsRunnable);
        lastBytesReceived = 0L;
        lastStatsMs = 0L;
        statsHandler.post(statsRunnable);
    }

    private void closePeer() {
        offerApplied = false;
        pendingChildIce.clear();
        statsHandler.removeCallbacks(statsRunnable);
        try {
            if (offerListener != null) {
                signalingRef.child("offer").removeEventListener(offerListener);
                offerListener = null;
            }
            if (childIceListener != null) {
                signalingRef.child("child_candidates").removeEventListener(childIceListener);
                childIceListener = null;
            }
            if (peerConnection != null) {
                peerConnection.close();
                peerConnection = null;
            }
            if (factory != null) {
                factory.dispose();
                factory = null;
            }
        } catch (Exception e) {
            Log.w(TAG, "Error closing peer", e);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        sendCommand(RemoteStreamService.MODE_STOP);
        closePeer();
        if (remoteView != null) remoteView.release();
        if (eglBase != null) eglBase.release();
    }

    private static class SimpleSdpObserver implements SdpObserver {
        @Override public void onCreateSuccess(SessionDescription sdp) {}
        @Override public void onSetSuccess() {}
        @Override public void onCreateFailure(String s) { Log.e(TAG, "SDP create fail: " + s); }
        @Override public void onSetFailure(String s) { Log.e(TAG, "SDP set fail: " + s); }
    }
}

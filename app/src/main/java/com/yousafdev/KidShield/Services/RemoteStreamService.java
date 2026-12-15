package com.yousafdev.KidShield.Services;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.projection.MediaProjection;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.ChildEventListener;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.yousafdev.KidShield.Activities.ScreenCapturePermissionActivity;
import com.yousafdev.KidShield.R;
import com.yousafdev.KidShield.Utils.CloudflareTurnHelper;

import org.webrtc.AudioSource;
import org.webrtc.AudioTrack;
import org.webrtc.Camera2Enumerator;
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
import org.webrtc.ScreenCapturerAndroid;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.VideoCapturer;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class RemoteStreamService extends Service {

    private static final String TAG = "RemoteStreamService";
    private static final String CHANNEL_ID = "KidShieldRemoteStream";
    private static final int NOTIFICATION_ID = 303;

    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_QUALITY = "quality";
    public static final String QUALITY_SMOOTH = "SMOOTH";
    public static final String QUALITY_BALANCED = "BALANCED";
    public static final String QUALITY_SHARP = "SHARP";
    public static final String EXTRA_PROJECTION_CODE = "proj_code";
    public static final String EXTRA_PROJECTION_DATA = "proj_data";

    public static final String MODE_CAMERA_FRONT = "CAMERA_FRONT";
    public static final String MODE_CAMERA_BACK = "CAMERA_BACK";
    public static final String MODE_AUDIO_ONLY = "AUDIO_ONLY";
    public static final String MODE_SCREEN = "SCREEN_MIRROR";
    public static final String MODE_STOP = "STOP";
    public static final String MODE_TORCH = "TORCH";
    public static final String EXTRA_TORCH = "torch";

    private EglBase eglBase;
    private PeerConnectionFactory factory;
    private PeerConnection peerConnection;
    private VideoCapturer videoCapturer;
    private SurfaceTextureHelper surfaceHelper;
    private VideoSource videoSource;
    private AudioSource audioSource;

    private DatabaseReference signalingRef;
    private ValueEventListener answerListener;
    private ChildEventListener parentIceListener;
    private boolean answerApplied = false;
    private String currentMode = null;
    private boolean torchOn = false;
    private String torchCameraId = null;
    private final List<IceCandidate> pendingParentIce = new ArrayList<>();
    private String quality = QUALITY_SMOOTH;
    private int streamGeneration = 0;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String mode = intent != null ? intent.getStringExtra(EXTRA_MODE) : MODE_STOP;
        if (intent != null && intent.getStringExtra(EXTRA_QUALITY) != null) {
            quality = intent.getStringExtra(EXTRA_QUALITY);
        }
        if (MODE_STOP.equals(mode)) {
            stopStreaming();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (MODE_TORCH.equals(mode)) {
            // Stream chal raha ho tabhi torch; warna khali service mat rakho.
            if (currentMode == null) {
                stopSelf();
                return START_NOT_STICKY;
            }
            setTorch(intent.getBooleanExtra(EXTRA_TORCH, false));
            return START_NOT_STICKY;
        }

        startForegroundForMode(mode);
        stopStreaming();

        if (MODE_SCREEN.equals(mode)) {
            Intent projData = intent.getParcelableExtra(EXTRA_PROJECTION_DATA);
            int projCode = intent.getIntExtra(EXTRA_PROJECTION_CODE, Activity.RESULT_CANCELED);
            if (projData == null && ScreenCapturePermissionActivity.cachedProjectionData != null) {
                projData = ScreenCapturePermissionActivity.cachedProjectionData;
                projCode = ScreenCapturePermissionActivity.cachedProjectionResultCode;
            }
            if (projData == null || projCode != Activity.RESULT_OK) {
                Intent permIntent = new Intent(this, ScreenCapturePermissionActivity.class);
                permIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(permIntent);
                stopSelf();
                return START_NOT_STICKY;
            }
            startWebRtcSession(mode, projData);
        } else {
            startWebRtcSession(mode, null);
        }
        return START_NOT_STICKY;
    }

    private void startForegroundForMode(String mode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "KidShield Remote Monitoring", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
        Notification notif = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("KidShield Remote Session")
                .setContentText("Parental safety stream active (" + mode + ")")
                .setSmallIcon(R.drawable.ic_check)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .build();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            int fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            if (MODE_CAMERA_FRONT.equals(mode) || MODE_CAMERA_BACK.equals(mode)) {
                fgsType |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
            } else if (MODE_SCREEN.equals(mode)) {
                fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
            }
            startForeground(NOTIFICATION_ID, notif, fgsType);
        } else {
            startForeground(NOTIFICATION_ID, notif);
        }
    }

    private final List<PeerConnection.IceServer> turnServers = new ArrayList<>();

    private void startWebRtcSession(String mode, @Nullable Intent screenData) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            stopSelf();
            return;
        }
        DatabaseReference userRef = FirebaseDatabase.getInstance().getReference("users").child(user.getUid());
        signalingRef = userRef.child("webrtc_signaling");
        signalingRef.removeValue();
        final int generation = ++streamGeneration;
        // TURN config parent app se aata hai (turn_config: urls/username/
        // credential + Metered meteredApp/meteredApiKey + Cloudflare
        // workerUrl/workerToken). Bina TURN ke sirf
        // STUN chalega, alag network par lag/fail ho sakta hai.
        userRef.child("turn_config").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (generation != streamGeneration) return;
                turnServers.clear();
                String urls = snapshot.child("urls").getValue(String.class);
                String username = snapshot.child("username").getValue(String.class);
                String credential = snapshot.child("credential").getValue(String.class);
                if (urls != null && !urls.trim().isEmpty()) {
                    PeerConnection.IceServer.Builder b = PeerConnection.IceServer.builder(urls.trim());
                    if (username != null) b.setUsername(username);
                    if (credential != null) b.setPassword(credential);
                    turnServers.add(b.createIceServer());
                }
                // Stream se pehle fresh ICE servers: pehle Metered (free),
                // na mile to Cloudflare Worker. Fail ho to khaali list —
                // STUN/manual TURN se aage badho.
                String workerUrl = snapshot.child("workerUrl").getValue(String.class);
                String workerToken = snapshot.child("workerToken").getValue(String.class);
                String meteredApp = snapshot.child("meteredApp").getValue(String.class);
                String meteredApiKey = snapshot.child("meteredApiKey").getValue(String.class);
                CloudflareTurnHelper.fetchCombinedIceServers(meteredApp, meteredApiKey,
                        workerUrl, workerToken, (servers, source) -> {
                    if (generation != streamGeneration) return;
                    turnServers.addAll(servers);
                    Log.d(TAG, "TURN source=" + source + " servers=" + servers.size());
                    buildWebRtcSession(mode, screenData);
                });
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {
                if (generation != streamGeneration) return;
                buildWebRtcSession(mode, screenData);
            }
        });
    }

    private void buildWebRtcSession(String mode, @Nullable Intent screenData) {
        currentMode = mode;

        eglBase = EglBase.create();
        PeerConnectionFactory.InitializationOptions initOpts =
                PeerConnectionFactory.InitializationOptions.builder(getApplicationContext()).createInitializationOptions();
        PeerConnectionFactory.initialize(initOpts);

        factory = PeerConnectionFactory.builder()
                // H264 High Profile off: baseline hardware encoding is far
                // lighter; High Profile falls back to software on many phones
                // and is a classic cause of camera lag + heat.
                .setVideoEncoderFactory(new DefaultVideoEncoderFactory(eglBase.getEglBaseContext(), true, false))
                .setVideoDecoderFactory(new DefaultVideoDecoderFactory(eglBase.getEglBaseContext()))
                .createPeerConnectionFactory();

        List<PeerConnection.IceServer> iceServers = new ArrayList<>();
        iceServers.add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer());
        iceServers.add(PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer());
        iceServers.addAll(turnServers);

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
                Log.d(TAG, "ICE state: " + s);
            }
            @Override public void onIceConnectionReceivingChange(boolean b) {}
            @Override public void onIceGatheringChange(PeerConnection.IceGatheringState s) {}
            @Override public void onIceCandidate(IceCandidate c) {
                Map<String, Object> cand = new HashMap<>();
                cand.put("sdpMid", c.sdpMid);
                cand.put("sdpMLineIndex", c.sdpMLineIndex);
                cand.put("sdp", c.sdp);
                signalingRef.child("child_candidates").push().setValue(cand);
            }
            @Override public void onIceCandidatesRemoved(IceCandidate[] candidates) {}
            @Override public void onAddStream(MediaStream stream) {}
            @Override public void onRemoveStream(MediaStream stream) {}
            @Override public void onDataChannel(DataChannel dc) {}
            @Override public void onRenegotiationNeeded() {}
            @Override public void onAddTrack(RtpReceiver receiver, MediaStream[] mediaStreams) {}
        });

        if (peerConnection == null) {
            stopSelf();
            return;
        }

        List<String> streamIds = Collections.singletonList("kidshield_stream");

        if (!MODE_SCREEN.equals(mode)) {
            // One-way ambient audio: echo/noise processing only adds CPU + delay.
            MediaConstraints audioConstraints = new MediaConstraints();
            audioConstraints.optional.add(new MediaConstraints.KeyValuePair("googEchoCancellation", "false"));
            audioConstraints.optional.add(new MediaConstraints.KeyValuePair("googNoiseSuppression", "false"));
            audioConstraints.optional.add(new MediaConstraints.KeyValuePair("googAutoGainControl", "false"));
            audioConstraints.optional.add(new MediaConstraints.KeyValuePair("googHighpassFilter", "false"));
            audioSource = factory.createAudioSource(audioConstraints);
            AudioTrack audioTrack = factory.createAudioTrack("KID_AUDIO", audioSource);
            peerConnection.addTrack(audioTrack, streamIds);
        }

        if (MODE_CAMERA_FRONT.equals(mode) || MODE_CAMERA_BACK.equals(mode)) {
            videoCapturer = createCameraCapturer(MODE_CAMERA_FRONT.equals(mode));
        } else if (MODE_SCREEN.equals(mode) && screenData != null) {
            videoCapturer = new ScreenCapturerAndroid(screenData, new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    stopSelf();
                }
            });
        }

        if (videoCapturer != null) {
            boolean screen = MODE_SCREEN.equals(mode);
            // Lag fix: camera wants fps over resolution, screen wants
            // resolution over fps. One 720p15 profile for both was the worst
            // of each, with no bitrate cap to stop uplink buffering.
            int[] p = captureProfile(screen);
            surfaceHelper = SurfaceTextureHelper.create("KidCaptureThread", eglBase.getEglBaseContext());
            videoSource = factory.createVideoSource(videoCapturer.isScreencast());
            videoCapturer.initialize(surfaceHelper, getApplicationContext(), videoSource.getCapturerObserver());
            videoCapturer.startCapture(p[0], p[1], p[2]);
            VideoTrack videoTrack = factory.createVideoTrack("KID_VIDEO", videoSource);
            org.webrtc.RtpSender sender = peerConnection.addTrack(videoTrack, streamIds);
            applySenderLimits(sender, screen, p[2], p[3]);
        }

        MediaConstraints sdpConstraints = new MediaConstraints();
        sdpConstraints.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"));
        sdpConstraints.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"));

        peerConnection.createOffer(new SimpleSdpObserver() {
            @Override
            public void onCreateSuccess(SessionDescription sdp) {
                peerConnection.setLocalDescription(new SimpleSdpObserver(), sdp);
                Map<String, Object> offer = new HashMap<>();
                offer.put("type", sdp.type.canonicalForm());
                offer.put("sdp", sdp.description);
                offer.put("mode", mode);
                signalingRef.child("offer").setValue(offer);
            }
        }, sdpConstraints);

        listenForAnswerAndIce();
    }

    /** Returns {width, height, fps, maxBitrateBps} for the chosen quality. */
    private int[] captureProfile(boolean screen) {
        if (QUALITY_SHARP.equals(quality)) {
            return screen ? new int[]{720, 1600, 20, 2_200_000}
                          : new int[]{720, 1280, 30, 1_800_000};
        }
        if (QUALITY_BALANCED.equals(quality)) {
            return screen ? new int[]{720, 1280, 15, 1_400_000}
                          : new int[]{540, 960, 24, 1_000_000};
        }
        // SMOOTH (default): lowest lag on mobile data / weak Wi-Fi.
        return screen ? new int[]{540, 960, 12, 900_000}
                      : new int[]{480, 854, 24, 700_000};
    }

    private void applySenderLimits(org.webrtc.RtpSender sender, boolean screen, int fps, int maxBitrateBps) {
        if (sender == null) return;
        try {
            org.webrtc.RtpParameters params = sender.getParameters();
            // Camera: drop resolution before fps (motion stays smooth).
            // Screen: drop fps before resolution (text stays readable).
            params.degradationPreference = screen
                    ? org.webrtc.RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION
                    : org.webrtc.RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE;
            for (org.webrtc.RtpParameters.Encoding enc : params.encodings) {
                enc.maxBitrateBps = maxBitrateBps;
                enc.minBitrateBps = 150_000;
                enc.maxFramerate = fps;
                enc.networkPriority = org.webrtc.Priority.HIGH;
                enc.scaleResolutionDownBy = 1.0;
            }
            sender.setParameters(params);
        } catch (Exception e) {
            Log.w(TAG, "Sender limits not applied", e);
        }
    }

    private void listenForAnswerAndIce() {
        answerListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (answerApplied) return;
                String sdp = snapshot.child("sdp").getValue(String.class);
                String type = snapshot.child("type").getValue(String.class);
                if (sdp != null && type != null && peerConnection != null) {
                    answerApplied = true;
                    SessionDescription remote = new SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp);
                    peerConnection.setRemoteDescription(new SimpleSdpObserver() {
                        @Override public void onSetSuccess() {
                            // ICE that arrived before the answer was being
                            // dropped; flush it now.
                            if (peerConnection != null) {
                                for (IceCandidate c : pendingParentIce) {
                                    peerConnection.addIceCandidate(c);
                                }
                            }
                            pendingParentIce.clear();
                        }
                    }, remote);
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        };
        signalingRef.child("answer").addValueEventListener(answerListener);

        parentIceListener = new ChildEventListener() {
            @Override
            public void onChildAdded(@NonNull DataSnapshot snapshot, @Nullable String previousChildName) {
                String sdpMid = snapshot.child("sdpMid").getValue(String.class);
                Integer idx = snapshot.child("sdpMLineIndex").getValue(Integer.class);
                String sdp = snapshot.child("sdp").getValue(String.class);
                if (sdpMid != null && idx != null && sdp != null && peerConnection != null) {
                    IceCandidate cand = new IceCandidate(sdpMid, idx, sdp);
                    if (answerApplied) peerConnection.addIceCandidate(cand);
                    else pendingParentIce.add(cand);
                }
            }
            @Override public void onChildChanged(@NonNull DataSnapshot s, @Nullable String p) {}
            @Override public void onChildRemoved(@NonNull DataSnapshot s) {}
            @Override public void onChildMoved(@NonNull DataSnapshot s, @Nullable String p) {}
            @Override public void onCancelled(@NonNull DatabaseError e) {}
        };
        signalingRef.child("parent_candidates").addChildEventListener(parentIceListener);
    }

    @Nullable
    private VideoCapturer createCameraCapturer(boolean front) {
        Camera2Enumerator enumerator = new Camera2Enumerator(this);
        for (String name : enumerator.getDeviceNames()) {
            if ((front && enumerator.isFrontFacing(name)) || (!front && enumerator.isBackFacing(name))) {
                VideoCapturer cap = enumerator.createCapturer(name, null);
                if (cap != null) return cap;
            }
        }
        for (String name : enumerator.getDeviceNames()) {
            VideoCapturer cap = enumerator.createCapturer(name, null);
            if (cap != null) return cap;
        }
        return null;
    }

    /**
     * Remote torch: sirf back camera stream ke dauraan.
     * Dhyan: WebRTC Camera2 session khula hota hai, isliye kuch phones par
     * CameraManager.setTorchMode "camera in use" bolkar fail ho sakta hai
     * (sahi tareeka CaptureRequest FLASH_MODE_TORCH hai, jo WebRTC capturer
     * bahar nahi deta). Fail ho to stream ko kuch nahi hota — bas torch nahi
     * jalti aur haal Firebase data/torch_status me likh diya jata hai.
     */
    private void setTorch(boolean on) {
        boolean ok = false;
        if (MODE_CAMERA_BACK.equals(currentMode)) {
            try {
                CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
                if (cm != null) {
                    if (torchCameraId == null) torchCameraId = findBackFlashCameraId(cm);
                    if (torchCameraId != null) {
                        cm.setTorchMode(torchCameraId, on);
                        ok = true;
                    }
                }
            } catch (CameraAccessException | IllegalArgumentException e) {
                Log.w(TAG, "Torch set failed (camera busy?): " + e.getMessage());
            } catch (Exception e) {
                Log.w(TAG, "Torch set failed", e);
            }
        } else {
            Log.w(TAG, "Torch ignored: back camera not streaming (mode=" + currentMode + ")");
        }
        torchOn = ok && on;
        reportTorchStatus(on, ok);
    }

    @Nullable
    private String findBackFlashCameraId(CameraManager cm) {
        try {
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics cc = cm.getCameraCharacteristics(id);
                Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
                Boolean flash = cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK
                        && Boolean.TRUE.equals(flash)) {
                    return id;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Back flash camera lookup failed", e);
        }
        return null;
    }

    private void reportTorchStatus(boolean requested, boolean ok) {
        try {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            if (user == null) return;
            Map<String, Object> status = new HashMap<>();
            status.put("requestedOn", requested);
            status.put("ok", ok);
            status.put("timestamp", System.currentTimeMillis());
            FirebaseDatabase.getInstance().getReference("users")
                    .child(user.getUid()).child("data/torch_status").setValue(status);
        } catch (Exception ignored) {}
    }

    private void stopStreaming() {
        streamGeneration++; // pending Worker fetch ka result ab bekaar hai
        if (torchOn && torchCameraId != null) {
            try {
                CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
                if (cm != null) cm.setTorchMode(torchCameraId, false);
            } catch (Exception ignored) {}
        }
        torchOn = false;
        currentMode = null;
        answerApplied = false;
        pendingParentIce.clear();
        try {
            if (signalingRef != null) {
                if (answerListener != null) signalingRef.child("answer").removeEventListener(answerListener);
                if (parentIceListener != null) signalingRef.child("parent_candidates").removeEventListener(parentIceListener);
            }
            if (videoCapturer != null) {
                videoCapturer.stopCapture();
                videoCapturer.dispose();
                videoCapturer = null;
            }
            if (surfaceHelper != null) {
                surfaceHelper.dispose();
                surfaceHelper = null;
            }
            if (videoSource != null) {
                videoSource.dispose();
                videoSource = null;
            }
            if (audioSource != null) {
                audioSource.dispose();
                audioSource = null;
            }
            if (peerConnection != null) {
                peerConnection.close();
                peerConnection = null;
            }
            if (factory != null) {
                factory.dispose();
                factory = null;
            }
            if (eglBase != null) {
                eglBase.release();
                eglBase = null;
            }
        } catch (Exception e) {
            Log.w(TAG, "Error stopping stream", e);
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        stopStreaming();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static class SimpleSdpObserver implements SdpObserver {
        @Override public void onCreateSuccess(SessionDescription sdp) {}
        @Override public void onSetSuccess() {}
        @Override public void onCreateFailure(String s) { Log.e(TAG, "SDP create fail: " + s); }
        @Override public void onSetFailure(String s) { Log.e(TAG, "SDP set fail: " + s); }
    }
}

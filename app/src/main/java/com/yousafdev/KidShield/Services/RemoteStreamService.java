package com.yousafdev.KidShield.Services;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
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
    public static final String EXTRA_PROJECTION_CODE = "proj_code";
    public static final String EXTRA_PROJECTION_DATA = "proj_data";

    public static final String MODE_CAMERA_FRONT = "CAMERA_FRONT";
    public static final String MODE_CAMERA_BACK = "CAMERA_BACK";
    public static final String MODE_AUDIO_ONLY = "AUDIO_ONLY";
    public static final String MODE_SCREEN = "SCREEN_MIRROR";
    public static final String MODE_STOP = "STOP";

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

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String mode = intent != null ? intent.getStringExtra(EXTRA_MODE) : MODE_STOP;
        if (MODE_STOP.equals(mode)) {
            stopStreaming();
            stopSelf();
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

    private void startWebRtcSession(String mode, @Nullable Intent screenData) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            stopSelf();
            return;
        }
        signalingRef = FirebaseDatabase.getInstance().getReference("users").child(user.getUid()).child("webrtc_signaling");
        signalingRef.removeValue();

        eglBase = EglBase.create();
        PeerConnectionFactory.InitializationOptions initOpts =
                PeerConnectionFactory.InitializationOptions.builder(getApplicationContext()).createInitializationOptions();
        PeerConnectionFactory.initialize(initOpts);

        factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(new DefaultVideoEncoderFactory(eglBase.getEglBaseContext(), true, true))
                .setVideoDecoderFactory(new DefaultVideoDecoderFactory(eglBase.getEglBaseContext()))
                .createPeerConnectionFactory();

        List<PeerConnection.IceServer> iceServers = new ArrayList<>();
        iceServers.add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer());
        iceServers.add(PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer());

        PeerConnection.RTCConfiguration rtcConfig = new PeerConnection.RTCConfiguration(iceServers);
        rtcConfig.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;

        peerConnection = factory.createPeerConnection(rtcConfig, new PeerConnection.Observer() {
            @Override public void onSignalingChange(PeerConnection.SignalingState s) {}
            @Override public void onIceConnectionChange(PeerConnection.IceConnectionState s) {}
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
            audioSource = factory.createAudioSource(new MediaConstraints());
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
            surfaceHelper = SurfaceTextureHelper.create("KidCaptureThread", eglBase.getEglBaseContext());
            videoSource = factory.createVideoSource(videoCapturer.isScreencast());
            videoCapturer.initialize(surfaceHelper, getApplicationContext(), videoSource.getCapturerObserver());
            videoCapturer.startCapture(720, 1280, 15);
            VideoTrack videoTrack = factory.createVideoTrack("KID_VIDEO", videoSource);
            peerConnection.addTrack(videoTrack, streamIds);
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

    private void listenForAnswerAndIce() {
        answerListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                String sdp = snapshot.child("sdp").getValue(String.class);
                String type = snapshot.child("type").getValue(String.class);
                if (sdp != null && type != null && peerConnection != null) {
                    SessionDescription remote = new SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp);
                    peerConnection.setRemoteDescription(new SimpleSdpObserver(), remote);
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
                    peerConnection.addIceCandidate(new IceCandidate(sdpMid, idx, sdp));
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

    private void stopStreaming() {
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

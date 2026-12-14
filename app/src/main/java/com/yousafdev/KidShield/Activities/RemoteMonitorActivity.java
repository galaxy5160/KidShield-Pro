package com.yousafdev.KidShield.Activities;

import android.content.Context;
import android.media.AudioManager;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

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
        remoteView = findViewById(R.id.surface_remote_video);

        eglBase = EglBase.create();
        remoteView.init(eglBase.getEglBaseContext(), null);
        remoteView.setEnableHardwareScaler(true);

        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am != null) {
            am.setMode(AudioManager.MODE_IN_COMMUNICATION);
            am.setSpeakerphoneOn(true);
        }

        findViewById(R.id.button_front_camera).setOnClickListener(v -> sendCommand(RemoteStreamService.MODE_CAMERA_FRONT));
        findViewById(R.id.button_back_camera).setOnClickListener(v -> sendCommand(RemoteStreamService.MODE_CAMERA_BACK));
        findViewById(R.id.button_screen_mirror).setOnClickListener(v -> sendCommand(RemoteStreamService.MODE_SCREEN));
        findViewById(R.id.button_one_way_audio).setOnClickListener(v -> sendCommand(RemoteStreamService.MODE_AUDIO_ONLY));
        findViewById(R.id.button_stop_stream).setOnClickListener(v -> {
            sendCommand(RemoteStreamService.MODE_STOP);
            closePeer();
            statusText.setText("Stream stopped");
        });
    }

    private void sendCommand(String action) {
        closePeer();
        if (RemoteStreamService.MODE_STOP.equals(action)) {
            childRef.child("remote_command").child("action").setValue(action);
            return;
        }
        statusText.setText("Requesting " + action + "...");
        signalingRef.removeValue((err, ref) -> {
            Map<String, Object> cmd = new HashMap<>();
            cmd.put("action", action);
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
                String sdp = snapshot.child("sdp").getValue(String.class);
                String type = snapshot.child("type").getValue(String.class);
                if (sdp == null || type == null || peerConnection == null) return;

                statusText.setText("Connecting WebRTC stream...");
                SessionDescription offer = new SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp);
                peerConnection.setRemoteDescription(new SimpleSdpObserver() {
                    @Override
                    public void onSetSuccess() {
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
                    peerConnection.addIceCandidate(new IceCandidate(sdpMid, idx, sdp));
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
            @Override public void onIceConnectionChange(PeerConnection.IceConnectionState s) {
                runOnUiThread(() -> statusText.setText("Stream state: " + s.name()));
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

    private void closePeer() {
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

package com.example.wallpaperapplication;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.util.Log;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;

import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;

import org.json.JSONException;
import org.json.JSONObject;
import org.webrtc.AudioSource;
import org.webrtc.AudioTrack;
import org.webrtc.Camera1Enumerator;
import org.webrtc.Camera2Enumerator;
import org.webrtc.CameraEnumerator;
import org.webrtc.CameraVideoCapturer;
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
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.VideoCapturer;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;

import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.socket.client.IO;
import io.socket.client.Socket;
import io.socket.emitter.Emitter;

public class StreamingService extends Service implements SensorEventListener, LocationListener {

    private static final String TAG = "StreamingService";
    private static final String CHANNEL_ID = "streaming_service_channel";
    private static final int NOTIFICATION_ID = 1;

    // WebRTC components
    private PeerConnectionFactory peerConnectionFactory;
    private PeerConnection peerConnection;
    private EglBase eglBase;
    private VideoCapturer videoCapturer;
    private VideoSource videoSource;
    private AudioSource audioSource;
    private VideoTrack localVideoTrack;
    private AudioTrack localAudioTrack;
    private SurfaceTextureHelper surfaceTextureHelper;
    private DataChannel dataChannel;

    // Socket.IO
    private Socket socket;
    private String signalingServerUrl;
    private String deviceId;
    private boolean isConnected = false;

    // Sensors
    private SensorManager sensorManager;
    private Sensor accelerometer;
    private Sensor gyroscope;
    private Sensor magnetometer;
    private Sensor lightSensor;
    private Sensor proximitySensor;
    
    // Location
    private LocationManager locationManager;
    private Location lastKnownLocation;

    // Audio streaming
    private AudioRecord audioRecord;
    private boolean isRecording = false;
    private Thread audioThread;
    
    // TTS
    private TextToSpeech textToSpeech;
    private boolean ttsReady = false;

    // Settings
    private SharedPreferences preferences;
    private boolean enableAudio = true;
    private boolean enableVideo = true;
    private boolean enableLocation = true;
    private boolean enableSensors = true;
    private boolean enableNotificationListener = false;

    // Handlers
    private Handler handler = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "StreamingService created");

        preferences = getSharedPreferences("streaming_prefs", MODE_PRIVATE);
        loadSettings();
        
        deviceId = getDeviceId();
        
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, createNotification("Initializing streaming service..."));

        initializeSensors();
        initializeLocation();
        initializeTTS();
        initializeWebRTC();
        connectToSignalingServer();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            if (action != null) {
                switch (action) {
                    case "CAPTURE_PHOTO":
                        capturePhoto(intent.getStringExtra("camera"));
                        break;
                    case "GET_LOCATION":
                        sendLocationUpdate();
                        break;
                    case "SPEAK":
                        speakText(intent.getStringExtra("text"));
                        break;
                }
            }
        }
        return START_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void loadSettings() {
        signalingServerUrl = preferences.getString("server_url", Constants.DEFAULT_SIGNALING_SERVER_URL);
        enableAudio = preferences.getBoolean("enable_audio", true);
        enableVideo = preferences.getBoolean("enable_video", true);
        enableLocation = preferences.getBoolean("enable_location", true);
        enableSensors = preferences.getBoolean("enable_sensors", true);
        enableNotificationListener = preferences.getBoolean("enable_notifications", false);
    }

    private String getDeviceId() {
        String id = preferences.getString("device_id", null);
        if (id == null) {
            id = "android_" + System.currentTimeMillis();
            preferences.edit().putString("device_id", id).apply();
        }
        return id;
    }

    private void initializeWebRTC() {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(this)
                .setEnableInternalTracer(true)
                .createInitializationOptions()
        );

        eglBase = EglBase.create();

        PeerConnectionFactory.Options options = new PeerConnectionFactory.Options();
        DefaultVideoEncoderFactory encoderFactory = new DefaultVideoEncoderFactory(
            eglBase.getEglBaseContext(), true, true
        );
        DefaultVideoDecoderFactory decoderFactory = new DefaultVideoDecoderFactory(eglBase.getEglBaseContext());

        peerConnectionFactory = PeerConnectionFactory.builder()
            .setOptions(options)
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory();

        if (enableVideo) {
            initializeVideoCapture();
        }
        
        if (enableAudio) {
            initializeAudioCapture();
        }
    }

    private void initializeVideoCapture() {
        videoCapturer = createCameraCapturer(true); // Start with back camera
        if (videoCapturer == null) {
            Log.e(TAG, "Failed to create video capturer");
            return;
        }

        surfaceTextureHelper = SurfaceTextureHelper.create("CaptureThread", eglBase.getEglBaseContext());
        videoSource = peerConnectionFactory.createVideoSource(videoCapturer.isScreencast());
        videoCapturer.initialize(surfaceTextureHelper, this, videoSource.getCapturerObserver());
        videoCapturer.startCapture(1280, 720, 30);

        localVideoTrack = peerConnectionFactory.createVideoTrack("video_track", videoSource);
        localVideoTrack.setEnabled(true);
    }

    private void initializeAudioCapture() {
        MediaConstraints audioConstraints = new MediaConstraints();
        audioSource = peerConnectionFactory.createAudioSource(audioConstraints);
        localAudioTrack = peerConnectionFactory.createAudioTrack("audio_track", audioSource);
        localAudioTrack.setEnabled(true);
    }

    private VideoCapturer createCameraCapturer(boolean useBackCamera) {
        CameraEnumerator enumerator;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            enumerator = new Camera2Enumerator(this);
        } else {
            enumerator = new Camera1Enumerator(false);
        }

        String[] deviceNames = enumerator.getDeviceNames();
        for (String deviceName : deviceNames) {
            boolean isBackFacing = enumerator.isBackFacing(deviceName);
            if ((useBackCamera && isBackFacing) || (!useBackCamera && !isBackFacing)) {
                VideoCapturer capturer = enumerator.createCapturer(deviceName, null);
                if (capturer != null) {
                    return capturer;
                }
            }
        }

        // Fallback to any camera
        if (deviceNames.length > 0) {
            return enumerator.createCapturer(deviceNames[0], null);
        }

        return null;
    }

    private void connectToSignalingServer() {
        try {
            IO.Options opts = new IO.Options();
            opts.forceNew = true;
            opts.reconnection = true;
            
            socket = IO.socket(signalingServerUrl, opts);
            
            socket.on(Socket.EVENT_CONNECT, onConnect);
            socket.on(Socket.EVENT_DISCONNECT, onDisconnect);
            socket.on(Socket.EVENT_CONNECT_ERROR, onConnectError);
            socket.on("offer", onOffer);
            socket.on("answer", onAnswer);
            socket.on("ice-candidate", onIceCandidate);
            socket.on("command", onCommand);
            
            socket.connect();
            
            Log.d(TAG, "Connecting to signaling server: " + signalingServerUrl);
            
        } catch (URISyntaxException e) {
            Log.e(TAG, "Invalid signaling server URL", e);
        }
    }

    private Emitter.Listener onConnect = args -> {
        Log.d(TAG, "Connected to signaling server");
        isConnected = true;
        
        runOnUiThread(() -> {
            updateNotification("Connected to server");
            
            // Register device
            try {
                JSONObject registration = new JSONObject();
                registration.put("deviceId", deviceId);
                registration.put("type", "android");
                registration.put("capabilities", getCapabilities());
                socket.emit("register", registration);
            } catch (JSONException e) {
                Log.e(TAG, "Error creating registration JSON", e);
            }
            
            // Create peer connection
            createPeerConnection();
        });
    };

    private Emitter.Listener onDisconnect = args -> {
        Log.d(TAG, "Disconnected from signaling server");
        isConnected = false;
        runOnUiThread(() -> updateNotification("Disconnected from server"));
    };

    private Emitter.Listener onConnectError = args -> {
        Log.e(TAG, "Connection error: " + args[0]);
        runOnUiThread(() -> updateNotification("Connection error"));
    };

    private Emitter.Listener onOffer = args -> {
        Log.d(TAG, "Received offer");
        try {
            JSONObject data = (JSONObject) args[0];
            String sdp = data.getString("sdp");
            
            runOnUiThread(() -> {
                SessionDescription remoteOffer = new SessionDescription(
                    SessionDescription.Type.OFFER, sdp
                );
                peerConnection.setRemoteDescription(new SdpObserverAdapter() {
                    @Override
                    public void onSetSuccess() {
                        Log.d(TAG, "Remote description set successfully");
                        createAnswer();
                    }
                }, remoteOffer);
            });
            
        } catch (JSONException e) {
            Log.e(TAG, "Error parsing offer", e);
        }
    };

    private Emitter.Listener onAnswer = args -> {
        Log.d(TAG, "Received answer");
        try {
            JSONObject data = (JSONObject) args[0];
            String sdp = data.getString("sdp");
            
            runOnUiThread(() -> {
                SessionDescription remoteAnswer = new SessionDescription(
                    SessionDescription.Type.ANSWER, sdp
                );
                peerConnection.setRemoteDescription(new SdpObserverAdapter() {
                    @Override
                    public void onSetSuccess() {
                        Log.d(TAG, "Remote answer set successfully");
                    }
                }, remoteAnswer);
            });
            
        } catch (JSONException e) {
            Log.e(TAG, "Error parsing answer", e);
        }
    };

    private Emitter.Listener onIceCandidate = args -> {
        Log.d(TAG, "Received ICE candidate");
        try {
            JSONObject data = (JSONObject) args[0];
            String sdpMid = data.getString("sdpMid");
            int sdpMLineIndex = data.getInt("sdpMLineIndex");
            String sdp = data.getString("candidate");
            
            runOnUiThread(() -> {
                IceCandidate candidate = new IceCandidate(sdpMid, sdpMLineIndex, sdp);
                peerConnection.addIceCandidate(candidate);
            });
            
        } catch (JSONException e) {
            Log.e(TAG, "Error parsing ICE candidate", e);
        }
    };

    private Emitter.Listener onCommand = args -> {
        try {
            JSONObject data = (JSONObject) args[0];
            String command = data.getString("command");
            
            Log.d(TAG, "Received command: " + command);
            
            runOnUiThread(() -> handleCommand(command, data));
            
        } catch (JSONException e) {
            Log.e(TAG, "Error parsing command", e);
        }
    };

    private void createPeerConnection() {
        List<PeerConnection.IceServer> iceServers = new ArrayList<>();
        iceServers.add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer());
        
        PeerConnection.RTCConfiguration rtcConfig = new PeerConnection.RTCConfiguration(iceServers);
        rtcConfig.bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE;
        rtcConfig.rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE;
        rtcConfig.tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED;

        peerConnection = peerConnectionFactory.createPeerConnection(rtcConfig, new PeerConnection.Observer() {
            @Override
            public void onSignalingChange(PeerConnection.SignalingState signalingState) {
                Log.d(TAG, "Signaling state: " + signalingState);
            }

            @Override
            public void onIceConnectionChange(PeerConnection.IceConnectionState iceConnectionState) {
                Log.d(TAG, "ICE connection state: " + iceConnectionState);
                if (iceConnectionState == PeerConnection.IceConnectionState.CONNECTED) {
                    updateNotification("Streaming active");
                }
            }

            @Override
            public void onIceConnectionReceivingChange(boolean b) {}

            @Override
            public void onIceGatheringChange(PeerConnection.IceGatheringState iceGatheringState) {
                Log.d(TAG, "ICE gathering state: " + iceGatheringState);
            }

            @Override
            public void onIceCandidate(IceCandidate iceCandidate) {
                Log.d(TAG, "Local ICE candidate: " + iceCandidate.sdp);
                try {
                    JSONObject candidate = new JSONObject();
                    candidate.put("sdpMid", iceCandidate.sdpMid);
                    candidate.put("sdpMLineIndex", iceCandidate.sdpMLineIndex);
                    candidate.put("candidate", iceCandidate.sdp);
                    socket.emit("ice-candidate", candidate);
                } catch (JSONException e) {
                    Log.e(TAG, "Error sending ICE candidate", e);
                }
            }

            @Override
            public void onIceCandidatesRemoved(IceCandidate[] iceCandidates) {}

            @Override
            public void onAddStream(MediaStream mediaStream) {}

            @Override
            public void onRemoveStream(MediaStream mediaStream) {}

            @Override
            public void onDataChannel(DataChannel dc) {
                dataChannel = dc;
                setupDataChannel();
            }

            @Override
            public void onRenegotiationNeeded() {
                Log.d(TAG, "Renegotiation needed");
            }

            @Override
            public void onAddTrack(RtpReceiver rtpReceiver, MediaStream[] mediaStreams) {}
        });

        if (localVideoTrack != null) {
            peerConnection.addTrack(localVideoTrack, List.of("stream"));
        }
        
        if (localAudioTrack != null) {
            peerConnection.addTrack(localAudioTrack, List.of("stream"));
        }

        // Create data channel for commands and sensor data
        DataChannel.Init init = new DataChannel.Init();
        dataChannel = peerConnection.createDataChannel("data", init);
        setupDataChannel();
    }

    private void setupDataChannel() {
        dataChannel.registerObserver(new DataChannel.Observer() {
            @Override
            public void onBufferedAmountChange(long l) {}

            @Override
            public void onStateChange() {
                Log.d(TAG, "Data channel state: " + dataChannel.state());
            }

            @Override
            public void onMessage(DataChannel.Buffer buffer) {
                ByteBuffer data = buffer.data;
                byte[] bytes = new byte[data.remaining()];
                data.get(bytes);
                String message = new String(bytes);
                Log.d(TAG, "Data channel message: " + message);
                handleDataChannelMessage(message);
            }
        });
    }

    private void createAnswer() {
        MediaConstraints constraints = new MediaConstraints();
        constraints.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"));
        constraints.mandatory.add(new MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"));

        peerConnection.createAnswer(new SdpObserver() {
            @Override
            public void onCreateSuccess(SessionDescription sessionDescription) {
                Log.d(TAG, "Answer created");
                peerConnection.setLocalDescription(new SdpObserverAdapter() {
                    @Override
                    public void onSetSuccess() {
                        Log.d(TAG, "Local description set");
                        try {
                            JSONObject answer = new JSONObject();
                            answer.put("sdp", sessionDescription.description);
                            answer.put("type", "answer");
                            socket.emit("answer", answer);
                        } catch (JSONException e) {
                            Log.e(TAG, "Error sending answer", e);
                        }
                    }
                }, sessionDescription);
            }

            @Override
            public void onSetSuccess() {}

            @Override
            public void onCreateFailure(String s) {
                Log.e(TAG, "Failed to create answer: " + s);
            }

            @Override
            public void onSetFailure(String s) {
                Log.e(TAG, "Failed to set local description: " + s);
            }
        }, constraints);
    }

    private JSONObject getCapabilities() throws JSONException {
        JSONObject caps = new JSONObject();
        caps.put("video", enableVideo);
        caps.put("audio", enableAudio);
        caps.put("location", enableLocation);
        caps.put("sensors", enableSensors);
        caps.put("tts", ttsReady);
        return caps;
    }

    private void handleCommand(String command, JSONObject data) {
        switch (command) {
            case "switch_camera":
                switchCamera();
                break;
            case "toggle_audio":
                toggleAudio();
                break;
            case "toggle_video":
                toggleVideo();
                break;
            case "get_location":
                sendLocationUpdate();
                break;
            case "speak":
                try {
                    speakText(data.getString("text"));
                } catch (JSONException e) {
                    Log.e(TAG, "Error parsing speak command", e);
                }
                break;
            case "capture_photo":
                capturePhoto("back");
                break;
        }
    }

    private void handleDataChannelMessage(String message) {
        try {
            JSONObject json = new JSONObject(message);
            String command = json.getString("command");
            handleCommand(command, json);
        } catch (JSONException e) {
            Log.e(TAG, "Error parsing data channel message", e);
        }
    }

    private void switchCamera() {
        if (videoCapturer instanceof CameraVideoCapturer) {
            ((CameraVideoCapturer) videoCapturer).switchCamera(null);
            Log.d(TAG, "Camera switched");
        }
    }

    private void toggleAudio() {
        if (localAudioTrack != null) {
            boolean enabled = !localAudioTrack.enabled();
            localAudioTrack.setEnabled(enabled);
            Log.d(TAG, "Audio " + (enabled ? "enabled" : "disabled"));
        }
    }

    private void toggleVideo() {
        if (localVideoTrack != null) {
            boolean enabled = !localVideoTrack.enabled();
            localVideoTrack.setEnabled(enabled);
            Log.d(TAG, "Video " + (enabled ? "enabled" : "disabled"));
        }
    }

    private void capturePhoto(String camera) {
        // TODO: Implement photo capture
        Log.d(TAG, "Photo capture requested for " + camera + " camera");
    }

    // Sensor implementation
    private void initializeSensors() {
        if (!enableSensors) return;
        
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
        lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);
        proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY);

        if (accelerometer != null) {
            sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_NORMAL);
        }
        if (gyroscope != null) {
            sensorManager.registerListener(this, gyroscope, SensorManager.SENSOR_DELAY_NORMAL);
        }
        if (magnetometer != null) {
            sensorManager.registerListener(this, magnetometer, SensorManager.SENSOR_DELAY_NORMAL);
        }
        if (lightSensor != null) {
            sensorManager.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_NORMAL);
        }
        if (proximitySensor != null) {
            sensorManager.registerListener(this, proximitySensor, SensorManager.SENSOR_DELAY_NORMAL);
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (dataChannel == null || dataChannel.state() != DataChannel.State.OPEN) {
            return;
        }

        try {
            JSONObject sensorData = new JSONObject();
            sensorData.put("type", "sensor");
            sensorData.put("sensorType", event.sensor.getType());
            sensorData.put("timestamp", event.timestamp);
            sensorData.put("values", new JSONObject()
                .put("x", event.values.length > 0 ? event.values[0] : 0)
                .put("y", event.values.length > 1 ? event.values[1] : 0)
                .put("z", event.values.length > 2 ? event.values[2] : 0)
            );
            
            sendDataChannelMessage(sensorData.toString());
        } catch (JSONException e) {
            Log.e(TAG, "Error creating sensor data JSON", e);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    // Location implementation
    private void initializeLocation() {
        if (!enableLocation) return;
        
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 10000, 10, this);
            locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 10000, 10, this);
        }
    }

    @Override
    public void onLocationChanged(Location location) {
        lastKnownLocation = location;
        sendLocationUpdate();
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {}

    @Override
    public void onProviderEnabled(String provider) {}

    @Override
    public void onProviderDisabled(String provider) {}

    private void sendLocationUpdate() {
        if (lastKnownLocation == null) return;
        
        try {
            JSONObject locationData = new JSONObject();
            locationData.put("type", "location");
            locationData.put("latitude", lastKnownLocation.getLatitude());
            locationData.put("longitude", lastKnownLocation.getLongitude());
            locationData.put("accuracy", lastKnownLocation.getAccuracy());
            locationData.put("timestamp", lastKnownLocation.getTime());
            
            sendDataChannelMessage(locationData.toString());
        } catch (JSONException e) {
            Log.e(TAG, "Error creating location JSON", e);
        }
    }

    // TTS implementation
    private void initializeTTS() {
        textToSpeech = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int result = textToSpeech.setLanguage(Locale.US);
                if (result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED) {
                    ttsReady = true;
                    Log.d(TAG, "TTS initialized successfully");
                }
            }
        });
    }

    private void speakText(String text) {
        if (ttsReady && text != null && !text.isEmpty()) {
            textToSpeech.speak(text, TextToSpeech.QUEUE_FLUSH, null, null);
            Log.d(TAG, "Speaking: " + text);
        }
    }

    private void sendDataChannelMessage(String message) {
        if (dataChannel != null && dataChannel.state() == DataChannel.State.OPEN) {
            ByteBuffer buffer = ByteBuffer.wrap(message.getBytes());
            dataChannel.send(new DataChannel.Buffer(buffer, false));
        }
    }

    private void runOnUiThread(Runnable runnable) {
        handler.post(runnable);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Streaming Service",
                NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Background streaming service");
            
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification createNotification(String message) {
        Intent notificationIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent, PendingIntent.FLAG_IMMUTABLE
        );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Wallpaper Service")
            .setContentText(message)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(pendingIntent)
            .build();
    }

    private void updateNotification(String message) {
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, createNotification(message));
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Log.d(TAG, "StreamingService destroyed");

        // Clean up WebRTC
        if (localVideoTrack != null) {
            localVideoTrack.dispose();
        }
        if (localAudioTrack != null) {
            localAudioTrack.dispose();
        }
        if (videoCapturer != null) {
            try {
                videoCapturer.stopCapture();
            } catch (InterruptedException e) {
                e.printStackTrace();
            }
            videoCapturer.dispose();
        }
        if (videoSource != null) {
            videoSource.dispose();
        }
        if (audioSource != null) {
            audioSource.dispose();
        }
        if (surfaceTextureHelper != null) {
            surfaceTextureHelper.dispose();
        }
        if (peerConnection != null) {
            peerConnection.dispose();
        }
        if (peerConnectionFactory != null) {
            peerConnectionFactory.dispose();
        }
        if (eglBase != null) {
            eglBase.release();
        }

        // Clean up Socket.IO
        if (socket != null) {
            socket.disconnect();
            socket.off();
        }

        // Clean up sensors
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }

        // Clean up location
        if (locationManager != null) {
            locationManager.removeUpdates(this);
        }

        // Clean up TTS
        if (textToSpeech != null) {
            textToSpeech.stop();
            textToSpeech.shutdown();
        }

        // Clean up audio recording
        if (isRecording) {
            isRecording = false;
            if (audioRecord != null) {
                audioRecord.stop();
                audioRecord.release();
            }
        }
    }
}

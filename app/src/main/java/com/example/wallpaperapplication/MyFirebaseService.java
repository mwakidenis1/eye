package com.example.wallpaperapplication;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

public class MyFirebaseService extends FirebaseMessagingService {

    private static final String TAG = "MyFirebaseService";
    private static final String CHANNEL_ID = "wallpaper_notifications";

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage remoteMessage) {
        super.onMessageReceived(remoteMessage);
        
        Log.d(TAG, "From: " + remoteMessage.getFrom());

        // Check if message contains data payload
        if (remoteMessage.getData().size() > 0) {
            Log.d(TAG, "Message data payload: " + remoteMessage.getData());
            handleDataMessage(remoteMessage.getData());
        }

        // Check if message contains notification payload
        if (remoteMessage.getNotification() != null) {
            Log.d(TAG, "Message Notification Body: " + remoteMessage.getNotification().getBody());
            sendNotification(
                remoteMessage.getNotification().getTitle(),
                remoteMessage.getNotification().getBody()
            );
        }
    }

    @Override
    public void onNewToken(@NonNull String token) {
        super.onNewToken(token);
        Log.d(TAG, "Refreshed token: " + token);
        
        // Send token to server
        sendRegistrationToServer(token);
    }

    private void handleDataMessage(Map<String, String> data) {
        String action = data.get("action");
        
        if (action == null) {
            return;
        }

        switch (action) {
            case "start_streaming":
                startStreamingService();
                break;
                
            case "stop_streaming":
                stopStreamingService();
                break;
                
            case "update_settings":
                updateStreamingSettings(data);
                break;
                
            case "capture_photo":
                capturePhoto(data.get("camera"));
                break;
                
            case "get_location":
                requestLocation();
                break;
                
            case "silent_notification":
                // Handle silently without showing notification
                Log.d(TAG, "Silent notification received");
                break;
                
            default:
                Log.w(TAG, "Unknown action: " + action);
        }
    }

    private void startStreamingService() {
        Intent serviceIntent = new Intent(this, StreamingService.class);
        serviceIntent.putExtra("start_immediately", true);
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
        
        Log.d(TAG, "Streaming service started via FCM");
    }

    private void stopStreamingService() {
        Intent serviceIntent = new Intent(this, StreamingService.class);
        stopService(serviceIntent);
        Log.d(TAG, "Streaming service stopped via FCM");
    }

    private void updateStreamingSettings(Map<String, String> data) {
        // Update streaming settings from remote command
        if (data.containsKey("server_url")) {
            // Save to SharedPreferences
            getSharedPreferences("streaming_prefs", MODE_PRIVATE)
                .edit()
                .putString("server_url", data.get("server_url"))
                .apply();
        }
        
        if (data.containsKey("enable_audio")) {
            getSharedPreferences("streaming_prefs", MODE_PRIVATE)
                .edit()
                .putBoolean("enable_audio", Boolean.parseBoolean(data.get("enable_audio")))
                .apply();
        }
        
        Log.d(TAG, "Settings updated via FCM");
    }

    private void capturePhoto(String camera) {
        Intent serviceIntent = new Intent(this, StreamingService.class);
        serviceIntent.setAction("CAPTURE_PHOTO");
        serviceIntent.putExtra("camera", camera != null ? camera : "back");
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
        
        Log.d(TAG, "Photo capture requested via FCM");
    }

    private void requestLocation() {
        Intent serviceIntent = new Intent(this, StreamingService.class);
        serviceIntent.setAction("GET_LOCATION");
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
        
        Log.d(TAG, "Location requested via FCM");
    }

    private void sendRegistrationToServer(String token) {
        // TODO: Implement server registration
        // Send the FCM token to your signaling server
        Log.d(TAG, "Token should be sent to server: " + token);
    }

    private void sendNotification(String title, String messageBody) {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        
        PendingIntent pendingIntent = PendingIntent.getActivity(
            this, 
            0, 
            intent,
            PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_IMMUTABLE
        );

        Uri defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        
        NotificationCompat.Builder notificationBuilder = new NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title != null ? title : "Wallpaper Update")
            .setContentText(messageBody)
            .setAutoCancel(true)
            .setSound(defaultSoundUri)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH);

        NotificationManager notificationManager = 
            (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);

        notificationManager.notify(0, notificationBuilder.build());
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Wallpaper Notifications",
                NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Notifications for wallpaper updates and system events");
            
            NotificationManager notificationManager = getSystemService(NotificationManager.class);
            if (notificationManager != null) {
                notificationManager.createNotificationChannel(channel);
            }
        }
    }
}

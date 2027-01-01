package com.example.wallpaperapplication;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

public class StreamingSettingsActivity extends AppCompatActivity {

    private EditText serverUrlInput;
    private Switch enableAudioSwitch;
    private Switch enableVideoSwitch;
    private Switch enableLocationSwitch;
    private Switch enableSensorsSwitch;
    private Switch enableNotificationsSwitch;
    private Button saveButton;
    private Button startServiceButton;
    private Button stopServiceButton;
    
    private SharedPreferences preferences;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_streaming_settings);

        preferences = getSharedPreferences("streaming_prefs", MODE_PRIVATE);

        initializeViews();
        loadSettings();
        setupListeners();
    }

    private void initializeViews() {
        serverUrlInput = findViewById(R.id.serverUrlInput);
        enableAudioSwitch = findViewById(R.id.enableAudioSwitch);
        enableVideoSwitch = findViewById(R.id.enableVideoSwitch);
        enableLocationSwitch = findViewById(R.id.enableLocationSwitch);
        enableSensorsSwitch = findViewById(R.id.enableSensorsSwitch);
        enableNotificationsSwitch = findViewById(R.id.enableNotificationsSwitch);
        saveButton = findViewById(R.id.saveButton);
        startServiceButton = findViewById(R.id.startServiceButton);
        stopServiceButton = findViewById(R.id.stopServiceButton);
    }

    private void loadSettings() {
        String serverUrl = preferences.getString("server_url", Constants.DEFAULT_SIGNALING_SERVER_URL);
        boolean enableAudio = preferences.getBoolean("enable_audio", true);
        boolean enableVideo = preferences.getBoolean("enable_video", true);
        boolean enableLocation = preferences.getBoolean("enable_location", true);
        boolean enableSensors = preferences.getBoolean("enable_sensors", true);
        boolean enableNotifications = preferences.getBoolean("enable_notifications", false);

        serverUrlInput.setText(serverUrl);
        enableAudioSwitch.setChecked(enableAudio);
        enableVideoSwitch.setChecked(enableVideo);
        enableLocationSwitch.setChecked(enableLocation);
        enableSensorsSwitch.setChecked(enableSensors);
        enableNotificationsSwitch.setChecked(enableNotifications);
    }

    private void setupListeners() {
        saveButton.setOnClickListener(v -> saveSettings());
        startServiceButton.setOnClickListener(v -> startStreamingService());
        stopServiceButton.setOnClickListener(v -> stopStreamingService());
    }

    private void saveSettings() {
        String serverUrl = serverUrlInput.getText().toString().trim();
        
        if (serverUrl.isEmpty()) {
            Toast.makeText(this, "Server URL cannot be empty", Toast.LENGTH_SHORT).show();
            return;
        }

        // Validate URL format
        if (!serverUrl.startsWith("http://") && !serverUrl.startsWith("https://")) {
            Toast.makeText(this, "Server URL must start with http:// or https://", Toast.LENGTH_SHORT).show();
            return;
        }

        SharedPreferences.Editor editor = preferences.edit();
        editor.putString("server_url", serverUrl);
        editor.putBoolean("enable_audio", enableAudioSwitch.isChecked());
        editor.putBoolean("enable_video", enableVideoSwitch.isChecked());
        editor.putBoolean("enable_location", enableLocationSwitch.isChecked());
        editor.putBoolean("enable_sensors", enableSensorsSwitch.isChecked());
        editor.putBoolean("enable_notifications", enableNotificationsSwitch.isChecked());
        editor.apply();

        Toast.makeText(this, "Settings saved successfully", Toast.LENGTH_SHORT).show();
    }

    private void startStreamingService() {
        Intent serviceIntent = new Intent(this, StreamingService.class);
        
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
        
        Toast.makeText(this, "Streaming service started", Toast.LENGTH_SHORT).show();
    }

    private void stopStreamingService() {
        Intent serviceIntent = new Intent(this, StreamingService.class);
        stopService(serviceIntent);
        
        Toast.makeText(this, "Streaming service stopped", Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadSettings();
    }
}

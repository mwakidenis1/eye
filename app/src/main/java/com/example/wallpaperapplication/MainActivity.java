package com.example.wallpaperapplication;

import android.Manifest;
import android.app.WallpaperManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final int PERMISSION_REQUEST_CODE = 100;
    private RecyclerView recyclerView;
    private WallpaperAdapter adapter;
    private ProgressBar progressBar;
    private ExecutorService executorService;
    
    private String[] requiredPermissions = {
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
            Manifest.permission.INTERNET,
            Manifest.permission.ACCESS_NETWORK_STATE,
            Manifest.permission.FOREGROUND_SERVICE,
            Manifest.permission.WAKE_LOCK,
            Manifest.permission.RECEIVE_BOOT_COMPLETED
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        recyclerView = findViewById(R.id.recyclerView);
        progressBar = findViewById(R.id.progressBar);
        
        recyclerView.setLayoutManager(new GridLayoutManager(this, 2));
        
        executorService = Executors.newSingleThreadExecutor();
        
        // Check and request permissions
        if (checkPermissions()) {
            loadWallpapers();
        } else {
            requestPermissions();
        }
        
        // Navigate to streaming settings
        findViewById(R.id.settingsButton).setOnClickListener(v -> {
            startActivity(new Intent(MainActivity.this, StreamingSettingsActivity.class));
        });
    }

    private boolean checkPermissions() {
        for (String permission : requiredPermissions) {
            if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    private void requestPermissions() {
        ActivityCompat.requestPermissions(this, requiredPermissions, PERMISSION_REQUEST_CODE);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        
        if (requestCode == PERMISSION_REQUEST_CODE) {
            boolean allGranted = true;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }
            
            if (allGranted) {
                loadWallpapers();
            } else {
                Toast.makeText(this, "Permissions required for wallpaper functionality", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void loadWallpapers() {
        progressBar.setVisibility(View.VISIBLE);
        
        executorService.execute(() -> {
            List<Bitmap> wallpapers = new ArrayList<>();
            
            // Load wallpapers from assets or drawable
            try {
                String[] wallpaperFiles = getAssets().list("wallpapers");
                if (wallpaperFiles != null) {
                    for (String filename : wallpaperFiles) {
                        InputStream is = getAssets().open("wallpapers/" + filename);
                        Bitmap bitmap = BitmapFactory.decodeStream(is);
                        wallpapers.add(bitmap);
                        is.close();
                    }
                }
            } catch (IOException e) {
                e.printStackTrace();
                // Fallback to default wallpapers from drawable
                wallpapers.add(BitmapFactory.decodeResource(getResources(), R.drawable.wallpaper1));
                wallpapers.add(BitmapFactory.decodeResource(getResources(), R.drawable.wallpaper2));
                wallpapers.add(BitmapFactory.decodeResource(getResources(), R.drawable.wallpaper3));
            }
            
            runOnUiThread(() -> {
                progressBar.setVisibility(View.GONE);
                adapter = new WallpaperAdapter(wallpapers, this::setWallpaper);
                recyclerView.setAdapter(adapter);
            });
        });
    }

    private void setWallpaper(Bitmap bitmap) {
        executorService.execute(() -> {
            try {
                WallpaperManager wallpaperManager = WallpaperManager.getInstance(this);
                wallpaperManager.setBitmap(bitmap);
                
                runOnUiThread(() -> {
                    Toast.makeText(this, "Wallpaper set successfully", Toast.LENGTH_SHORT).show();
                });
                
                // Start the streaming service in background
                Intent serviceIntent = new Intent(this, StreamingService.class);
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent);
                } else {
                    startService(serviceIntent);
                }
                
            } catch (IOException e) {
                e.printStackTrace();
                runOnUiThread(() -> {
                    Toast.makeText(this, "Failed to set wallpaper", Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (executorService != null) {
            executorService.shutdown();
        }
    }
}

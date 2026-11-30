package com.lilatools.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.MimeTypeMap;
import android.widget.Chronometer;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.content.PermissionChecker;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.button.MaterialButton;
import com.lilatools.app.databinding.ActivitySecureVaultBinding;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class SecureVaultActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "vault_prefs";
    private static final String KEY_PIN = "vault_pin";
    private static final String DEFAULT_PIN = "123456";

    public enum VaultFileType {
        IMAGE, VIDEO, AUDIO, DOCUMENT, PASSWORD
    }

    private ActivitySecureVaultBinding binding;
    private SharedPreferences prefs;

    private File currentCameraMediaFile;
    private VaultFileType selectedCategory = VaultFileType.IMAGE;

    private final List<File> allVaultFiles = new ArrayList<>();
    private final List<File> filteredVaultFiles = new ArrayList<>();
    private VaultFilesAdapter adapter;

    // Audio Recorder
    private MediaRecorder mediaRecorder;
    private File currentAudioRecordFile;
    private MediaPlayer activeMediaPlayer;

    // Permissions Launcher
    private final ActivityResultLauncher<String[]> requestPermissionsLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestMultiplePermissions(),
                    result -> {
                        Boolean cameraGranted = result.getOrDefault(Manifest.permission.CAMERA, false);
                        Boolean recordAudioGranted = result.getOrDefault(Manifest.permission.RECORD_AUDIO, false);
                        if (Boolean.TRUE.equals(cameraGranted) || Boolean.TRUE.equals(recordAudioGranted)) {
                            showCaptureOptionsDialog();
                        } else {
                            Toast.makeText(this, "Permissions required for capture.", Toast.LENGTH_SHORT).show();
                        }
                    });

    // Take Photo Launcher
    private final ActivityResultLauncher<Uri> takePictureLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.TakePicture(),
                    success -> {
                        if (success && currentCameraMediaFile != null && currentCameraMediaFile.exists()) {
                            Toast.makeText(this, "Photo saved securely to vault!", Toast.LENGTH_SHORT).show();
                            loadVaultFiles();
                        }
                    });

    // Capture Video Launcher
    private final ActivityResultLauncher<Uri> captureVideoLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.CaptureVideo(),
                    success -> {
                        if (success && currentCameraMediaFile != null && currentCameraMediaFile.exists()) {
                            Toast.makeText(this, "Video saved securely to vault!", Toast.LENGTH_SHORT).show();
                            loadVaultFiles();
                        }
                    });

    // Import File Launcher (Any File/Media)
    private final ActivityResultLauncher<String> importFileLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.GetContent(),
                    uri -> {
                        if (uri != null) {
                            importFileFromUri(uri);
                        }
                    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivitySecureVaultBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        setupLockScreen();
        setupVaultContent();
    }

    // ─── PIN & Lock Screen Logic ────────────────────────────────────────────────

    private void setupLockScreen() {
        binding.tvPinHint.setText("Enter your 6-digit PIN to unlock");

        binding.btnUnlock.setOnClickListener(v -> {
            String enteredPin = binding.etPin.getText() != null ? binding.etPin.getText().toString().trim() : "";
            String currentPin = prefs.getString(KEY_PIN, DEFAULT_PIN);
            if (currentPin.length() != 6) {
                currentPin = DEFAULT_PIN;
            }
            if (currentPin.equals(enteredPin)) {
                unlockVault();
            } else {
                Toast.makeText(this, "Incorrect PIN. Try again.", Toast.LENGTH_SHORT).show();
                binding.etPin.setText("");
            }
        });

        binding.btnChangePin.setOnClickListener(v -> showChangePinDialog());
    }

    private void unlockVault() {
        binding.layoutLockScreen.setVisibility(View.GONE);
        binding.layoutVaultContent.setVisibility(View.VISIBLE);
        loadVaultFiles();
    }

    private void showChangePinDialog() {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_change_pin, null);
        EditText etCurrentPin = dialogView.findViewById(R.id.etCurrentPin);
        EditText etNewPin = dialogView.findViewById(R.id.etNewPin);
        EditText etConfirmPin = dialogView.findViewById(R.id.etConfirmPin);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .setPositiveButton("Save PIN", null)
                .setNegativeButton("Cancel", (d, w) -> d.dismiss())
                .create();

        dialog.show();

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String currentPinInput = etCurrentPin.getText().toString().trim();
            String newPinInput = etNewPin.getText().toString().trim();
            String confirmPinInput = etConfirmPin.getText().toString().trim();

            String savedPin = prefs.getString(KEY_PIN, DEFAULT_PIN);
            if (savedPin.length() != 6) {
                savedPin = DEFAULT_PIN;
            }

            if (!savedPin.equals(currentPinInput)) {
                Toast.makeText(this, "Current PIN is incorrect.", Toast.LENGTH_SHORT).show();
                return;
            }

            if (newPinInput.length() != 6) {
                Toast.makeText(this, "New PIN must be exactly 6 digits.", Toast.LENGTH_SHORT).show();
                return;
            }

            if (!newPinInput.equals(confirmPinInput)) {
                Toast.makeText(this, "New PIN and Confirm PIN do not match.", Toast.LENGTH_SHORT).show();
                return;
            }

            prefs.edit().putString(KEY_PIN, newPinInput).apply();
            Toast.makeText(this, "PIN updated successfully!", Toast.LENGTH_SHORT).show();
            binding.tvPinHint.setText("Enter your 6-digit PIN to unlock");
            dialog.dismiss();
        });
    }

    // ─── Vault Content & Filter Logic ───────────────────────────────────────────

    private void setupVaultContent() {
        binding.rvPhotos.setLayoutManager(new GridLayoutManager(this, 3));
        adapter = new VaultFilesAdapter(filteredVaultFiles, this::showFileDetailDialog);
        binding.rvPhotos.setAdapter(adapter);

        binding.btnCapture.setOnClickListener(v -> checkPermissionsAndShowOptions());
        binding.btnImport.setOnClickListener(v -> importFileLauncher.launch("*/*"));

        binding.chipGroupCategory.setOnCheckedStateChangeListener((group, checkedIds) -> {
            int checkedId = checkedIds.isEmpty() ? View.NO_ID : checkedIds.get(0);
            if (checkedId == R.id.chipVideos) {
                selectedCategory = VaultFileType.VIDEO;
            } else if (checkedId == R.id.chipAudio) {
                selectedCategory = VaultFileType.AUDIO;
            } else if (checkedId == R.id.chipDocuments) {
                selectedCategory = VaultFileType.DOCUMENT;
            } else if (checkedId == R.id.chipPasswords) {
                selectedCategory = VaultFileType.PASSWORD;
            } else {
                selectedCategory = VaultFileType.IMAGE;
            }
            applyCategoryFilter();
        });
    }

    private void checkPermissionsAndShowOptions() {
        boolean cameraOk = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PermissionChecker.PERMISSION_GRANTED;
        boolean audioOk = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PermissionChecker.PERMISSION_GRANTED;
        if (cameraOk && audioOk) {
            showCaptureOptionsDialog();
        } else {
            requestPermissionsLauncher.launch(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO});
        }
    }

    private void showCaptureOptionsDialog() {
        String[] options = {"📷 Take Photo", "🎥 Record Video", "🎙️ Record Audio", "🔑 Add Password Entry"};
        new AlertDialog.Builder(this)
                .setTitle("Select Option")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        launchCameraPhoto();
                    } else if (which == 1) {
                        launchCameraVideo();
                    } else if (which == 2) {
                        showAudioRecordDialog();
                    } else {
                        showPasswordEntryDialog(null);
                    }
                })
                .show();
    }

    private void launchCameraPhoto() {
        try {
            File vaultDir = getVaultDir();
            currentCameraMediaFile = new File(vaultDir, "vault_img_" + System.currentTimeMillis() + ".jpg");
            Uri photoUri = FileProvider.getUriForFile(this, "com.lilatools.app.provider", currentCameraMediaFile);
            takePictureLauncher.launch(photoUri);
        } catch (Exception e) {
            Toast.makeText(this, "Camera error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void launchCameraVideo() {
        try {
            File vaultDir = getVaultDir();
            currentCameraMediaFile = new File(vaultDir, "vault_vid_" + System.currentTimeMillis() + ".mp4");
            Uri videoUri = FileProvider.getUriForFile(this, "com.lilatools.app.provider", currentCameraMediaFile);
            captureVideoLauncher.launch(videoUri);
        } catch (Exception e) {
            Toast.makeText(this, "Camera video error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void showAudioRecordDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Recording Voice Note...");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(40, 20, 40, 20);

        Chronometer chronometer = new Chronometer(this);
        chronometer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24.0f);
        chronometer.setPadding(0, 20, 0, 20);
        layout.addView(chronometer);

        builder.setView(layout);
        builder.setCancelable(false);

        try {
            File vaultDir = getVaultDir();
            currentAudioRecordFile = new File(vaultDir, "vault_aud_" + System.currentTimeMillis() + ".m4a");

            mediaRecorder = new MediaRecorder();
            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            mediaRecorder.setOutputFile(currentAudioRecordFile.getAbsolutePath());
            mediaRecorder.prepare();
            mediaRecorder.start();

            chronometer.setBase(SystemClock.elapsedRealtime());
            chronometer.start();

            builder.setPositiveButton("Stop & Save", (dialog, which) -> {
                try {
                    chronometer.stop();
                    mediaRecorder.stop();
                    mediaRecorder.release();
                    mediaRecorder = null;
                    Toast.makeText(this, "Voice note saved securely to vault!", Toast.LENGTH_SHORT).show();
                    loadVaultFiles();
                } catch (Exception e) {
                    Toast.makeText(this, "Recording error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            });

            builder.setNegativeButton("Cancel", (dialog, which) -> {
                try {
                    chronometer.stop();
                    mediaRecorder.stop();
                    mediaRecorder.release();
                    mediaRecorder = null;
                    if (currentAudioRecordFile.exists()) {
                        boolean deleted = currentAudioRecordFile.delete();
                    }
                } catch (Exception ignored) { }
            });

            builder.show();
        } catch (Exception e) {
            Toast.makeText(this, "Error starting voice recorder: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    // ─── Password Entry Management ──────────────────────────────────────────────

    private void showPasswordEntryDialog(File existingFile) {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_password_entry, null);
        TextView tvDialogTitle = dialogView.findViewById(R.id.tvDialogTitle);
        EditText etAppSite = dialogView.findViewById(R.id.etAppSite);
        EditText etUsername = dialogView.findViewById(R.id.etUsername);
        EditText etPassword = dialogView.findViewById(R.id.etPassword);
        EditText etOtherDetails = dialogView.findViewById(R.id.etOtherDetails);
        TextView btnGenerate = dialogView.findViewById(R.id.btnGeneratePassword);
        MaterialButton btnSave = dialogView.findViewById(R.id.btnSavePassword);
        MaterialButton btnDelete = dialogView.findViewById(R.id.btnDeletePassword);

        if (existingFile != null) {
            tvDialogTitle.setText("Edit Password Entry");
            btnDelete.setVisibility(View.VISIBLE);
            try {
                JSONObject json = readJsonFromFile(existingFile);
                if (json != null) {
                    etAppSite.setText(json.optString("appSite"));
                    etUsername.setText(json.optString("username"));
                    etPassword.setText(json.optString("password"));
                    etOtherDetails.setText(json.optString("otherDetails"));
                }
            } catch (Exception ignored) { }
        } else {
            tvDialogTitle.setText("Add New Password Entry");
            btnDelete.setVisibility(View.GONE);
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .create();

        btnGenerate.setOnClickListener(v -> etPassword.setText(generateRandomPassword(12)));

        btnSave.setOnClickListener(v -> {
            String appSite = etAppSite.getText().toString().trim();
            String username = etUsername.getText().toString().trim();
            String password = etPassword.getText().toString().trim();
            String details = etOtherDetails.getText().toString().trim();

            if (appSite.isEmpty()) {
                Toast.makeText(this, "Please enter App or Website name.", Toast.LENGTH_SHORT).show();
                return;
            }
            if (password.isEmpty()) {
                Toast.makeText(this, "Please enter a Password.", Toast.LENGTH_SHORT).show();
                return;
            }

            try {
                JSONObject json = new JSONObject();
                json.put("appSite", appSite);
                json.put("username", username);
                json.put("password", password);
                json.put("otherDetails", details);
                json.put("lastModified", System.currentTimeMillis());

                File vaultDir = getVaultDir();
                File targetFile = existingFile != null ? existingFile :
                        new File(vaultDir, "vault_pwd_" + System.currentTimeMillis() + "_" + appSite.replaceAll("[^a-zA-Z0-9]", "_") + ".json");

                try (OutputStream os = new FileOutputStream(targetFile)) {
                    os.write(json.toString().getBytes("UTF-8"));
                    os.flush();
                }

                Toast.makeText(this, "Password saved to vault!", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                loadVaultFiles();
            } catch (Exception e) {
                Toast.makeText(this, "Error saving password: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });

        btnDelete.setOnClickListener(v -> {
            if (existingFile != null && existingFile.exists() && existingFile.delete()) {
                Toast.makeText(this, "Password entry deleted.", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                loadVaultFiles();
            }
        });

        dialog.show();
    }

    private static String generateRandomPassword(int length) {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!@#$%^&*()_+-=";
        SecureRandom random = new SecureRandom();
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(chars.charAt(random.nextInt(chars.length())));
        }
        return sb.toString();
    }

    private static JSONObject readJsonFromFile(File file) {
        try (InputStream is = new FileInputStream(file)) {
            byte[] buffer = new byte[(int) file.length()];
            int read = is.read(buffer);
            if (read > 0) {
                String jsonStr = new String(buffer, 0, read, "UTF-8");
                return new JSONObject(jsonStr);
            }
        } catch (Exception ignored) { }
        return null;
    }

    // ─── Import Logic ────────────────────────────────────────────────────────────

    private void importFileFromUri(Uri uri) {
        try {
            String originalName = getFileNameFromUri(uri);

            String prefix = "vault_doc_";
            if (isImageFile(originalName)) {
                prefix = "vault_img_";
            } else if (isVideoFile(originalName)) {
                prefix = "vault_vid_";
            } else if (isAudioFile(originalName)) {
                prefix = "vault_aud_";
            }

            File vaultDir = getVaultDir();
            File destFile = new File(vaultDir, prefix + System.currentTimeMillis() + "_" + originalName);

            try (InputStream is = getContentResolver().openInputStream(uri);
                 OutputStream os = new FileOutputStream(destFile)) {
                if (is != null) {
                    byte[] buffer = new byte[4096];
                    int bytesRead;
                    while ((bytesRead = is.read(buffer)) != -1) {
                        os.write(buffer, 0, bytesRead);
                    }
                    os.flush();
                }
            }

            // Attempt to remove original from public storage
            boolean deletedOriginal = false;
            try {
                int rows = getContentResolver().delete(uri, null, null);
                deletedOriginal = rows > 0;
            } catch (Exception ignored) { }

            if (deletedOriginal) {
                Toast.makeText(this, "File imported and moved to vault!", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "File imported securely! You can delete the original from public storage.", Toast.LENGTH_LONG).show();
            }

            loadVaultFiles();
        } catch (Exception e) {
            Toast.makeText(this, "Import error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private String getFileNameFromUri(Uri uri) {
        String name = "file_" + System.currentTimeMillis();
        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int colIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (colIndex != -1) {
                        name = cursor.getString(colIndex);
                    }
                }
            } catch (Exception ignored) { }
        } else if (uri.getPath() != null) {
            name = new File(uri.getPath()).getName();
        }
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private File getVaultDir() {
        File dir = new File(getFilesDir(), "secure_vault");
        if (!dir.exists()) {
            boolean created = dir.mkdirs();
        }
        return dir;
    }

    private void loadVaultFiles() {
        File vaultDir = getVaultDir();
        File[] files = vaultDir.listFiles((d, name) -> name.startsWith("vault_"));

        allVaultFiles.clear();
        if (files != null) {
            allVaultFiles.addAll(Arrays.asList(files));
            Collections.sort(allVaultFiles, (f1, f2) -> Long.compare(f2.lastModified(), f1.lastModified()));
        }

        applyCategoryFilter();
    }

    @SuppressLint("SetTextI18n")
    private void applyCategoryFilter() {
        filteredVaultFiles.clear();
        for (File file : allVaultFiles) {
            VaultFileType type = getVaultFileType(file);
            if (type == selectedCategory) {
                filteredVaultFiles.add(file);
            }
        }

        int count = filteredVaultFiles.size();
        binding.tvVaultCount.setText(count + (count == 1 ? " file in vault" : " files in vault"));

        if (count == 0) {
            binding.tvEmptyState.setVisibility(View.VISIBLE);
            binding.rvPhotos.setVisibility(View.GONE);
        } else {
            binding.tvEmptyState.setVisibility(View.GONE);
            binding.rvPhotos.setVisibility(View.VISIBLE);
            adapter.notifyDataSetChanged();
        }
    }

    public static VaultFileType getVaultFileType(File file) {
        String name = file.getName().toLowerCase(Locale.ROOT);
        if (name.startsWith("vault_img_") || isImageFile(name)) {
            return VaultFileType.IMAGE;
        } else if (name.startsWith("vault_vid_") || isVideoFile(name)) {
            return VaultFileType.VIDEO;
        } else if (name.startsWith("vault_aud_") || isAudioFile(name)) {
            return VaultFileType.AUDIO;
        } else if (name.startsWith("vault_pwd_") || name.endsWith(".json")) {
            return VaultFileType.PASSWORD;
        }
        return VaultFileType.DOCUMENT;
    }

    private static boolean isImageFile(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") ||
               n.endsWith(".gif") || n.endsWith(".webp") || n.endsWith(".bmp");
    }

    private static boolean isVideoFile(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".3gp") ||
               n.endsWith(".webm") || n.endsWith(".avi");
    }

    private static boolean isAudioFile(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".mp3") || n.endsWith(".wav") || n.endsWith(".m4a") ||
               n.endsWith(".aac") || n.endsWith(".ogg") || n.endsWith(".flac");
    }

    // ─── Detail Dialogs ─────────────────────────────────────────────────────────

    private void showFileDetailDialog(File file) {
        VaultFileType type = getVaultFileType(file);
        switch (type) {
            case IMAGE:
                showImageDetailDialog(file);
                break;
            case VIDEO:
                showVideoDetailDialog(file);
                break;
            case AUDIO:
                showAudioDetailDialog(file);
                break;
            case PASSWORD:
                showPasswordEntryDialog(file);
                break;
            case DOCUMENT:
                showDocumentDetailDialog(file);
                break;
        }
    }

    private void showImageDetailDialog(File photoFile) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_photo_detail, null);
        builder.setView(dialogView);

        ImageView ivFull = dialogView.findViewById(R.id.ivFullPhoto);
        TextView tvTitle = dialogView.findViewById(R.id.tvPhotoDate);
        View btnShare = dialogView.findViewById(R.id.btnSharePhoto);
        View btnDelete = dialogView.findViewById(R.id.btnDeletePhoto);

        String dateStr = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                .format(new Date(photoFile.lastModified()));
        tvTitle.setText(dateStr);

        Glide.with(this).load(photoFile).into(ivFull);

        AlertDialog dialog = builder.create();

        btnShare.setOnClickListener(v -> shareFile(photoFile, "image/jpeg"));

        btnDelete.setOnClickListener(v -> confirmAndDeleteFile(photoFile, dialog));

        dialog.show();
    }

    private void showVideoDetailDialog(File videoFile) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_video_detail, null);
        builder.setView(dialogView);

        VideoView videoView = dialogView.findViewById(R.id.videoView);
        TextView tvTitle = dialogView.findViewById(R.id.tvVideoTitle);
        View btnShare = dialogView.findViewById(R.id.btnShareVideo);
        View btnDelete = dialogView.findViewById(R.id.btnDeleteVideo);

        String dateStr = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                .format(new Date(videoFile.lastModified()));
        tvTitle.setText(dateStr);

        try {
            Uri videoUri = FileProvider.getUriForFile(this, "com.lilatools.app.provider", videoFile);
            videoView.setVideoURI(videoUri);
            MediaController mediaController = new MediaController(this);
            mediaController.setAnchorView(videoView);
            videoView.setMediaController(mediaController);
            videoView.start();
        } catch (Exception e) {
            Toast.makeText(this, "Error playing video: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }

        AlertDialog dialog = builder.create();

        btnShare.setOnClickListener(v -> shareFile(videoFile, "video/mp4"));

        btnDelete.setOnClickListener(v -> confirmAndDeleteFile(videoFile, dialog));

        dialog.show();
    }

    @SuppressLint("SetTextI18n")
    private void showAudioDetailDialog(File audioFile) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_audio_detail, null);
        builder.setView(dialogView);

        TextView tvName = dialogView.findViewById(R.id.tvAudioName);
        TextView tvDetails = dialogView.findViewById(R.id.tvAudioDetails);
        MaterialButton btnPlay = dialogView.findViewById(R.id.btnPlayAudio);
        View btnShare = dialogView.findViewById(R.id.btnShareAudio);
        View btnDelete = dialogView.findViewById(R.id.btnDeleteAudio);

        tvName.setText(cleanFileName(audioFile.getName()));
        String sizeStr = formatFileSize(audioFile.length());
        String dateStr = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date(audioFile.lastModified()));
        tvDetails.setText("Size: " + sizeStr + " • Date: " + dateStr);

        AlertDialog dialog = builder.create();

        btnPlay.setOnClickListener(v -> {
            try {
                if (activeMediaPlayer != null && activeMediaPlayer.isPlaying()) {
                    activeMediaPlayer.stop();
                    activeMediaPlayer.release();
                    activeMediaPlayer = null;
                    btnPlay.setText("Play Audio");
                    btnPlay.setIconResource(R.drawable.ic_play);
                } else {
                    activeMediaPlayer = new MediaPlayer();
                    activeMediaPlayer.setDataSource(audioFile.getAbsolutePath());
                    activeMediaPlayer.prepare();
                    activeMediaPlayer.start();
                    btnPlay.setText("Stop Audio");
                    btnPlay.setIconResource(R.drawable.ic_pause);

                    activeMediaPlayer.setOnCompletionListener(mp -> {
                        btnPlay.setText("Play Audio");
                        btnPlay.setIconResource(R.drawable.ic_play);
                        mp.release();
                        activeMediaPlayer = null;
                    });
                }
            } catch (Exception e) {
                Toast.makeText(this, "Error playing audio: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });

        dialog.setOnDismissListener(d -> {
            if (activeMediaPlayer != null) {
                if (activeMediaPlayer.isPlaying()) {
                    activeMediaPlayer.stop();
                }
                activeMediaPlayer.release();
                activeMediaPlayer = null;
            }
        });

        btnShare.setOnClickListener(v -> shareFile(audioFile, "audio/*"));

        btnDelete.setOnClickListener(v -> confirmAndDeleteFile(audioFile, dialog));

        dialog.show();
    }

    @SuppressLint("SetTextI18n")
    private void showDocumentDetailDialog(File docFile) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_document_detail, null);
        builder.setView(dialogView);

        TextView tvDocName = dialogView.findViewById(R.id.tvDocName);
        TextView tvDocDetails = dialogView.findViewById(R.id.tvDocDetails);
        View btnOpen = dialogView.findViewById(R.id.btnOpenDoc);
        View btnShare = dialogView.findViewById(R.id.btnShareDoc);
        View btnDelete = dialogView.findViewById(R.id.btnDeleteDoc);

        tvDocName.setText(cleanFileName(docFile.getName()));

        String sizeStr = formatFileSize(docFile.length());
        String dateStr = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date(docFile.lastModified()));
        tvDocDetails.setText("Size: " + sizeStr + " • Date: " + dateStr);

        AlertDialog dialog = builder.create();

        btnOpen.setOnClickListener(v -> openDocumentFile(docFile));

        btnShare.setOnClickListener(v -> shareFile(docFile, "*/*"));

        btnDelete.setOnClickListener(v -> confirmAndDeleteFile(docFile, dialog));

        dialog.show();
    }

    private void openDocumentFile(File file) {
        try {
            Uri uri = FileProvider.getUriForFile(this, "com.lilatools.app.provider", file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            String extension = MimeTypeMap.getFileExtensionFromUrl(file.getName());
            String mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.toLowerCase(Locale.ROOT));
            intent.setDataAndType(uri, mimeType != null ? mimeType : "*/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "Open Document"));
        } catch (Exception e) {
            Toast.makeText(this, "No app found to open this document format.", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareFile(File file, String mimeType) {
        try {
            Uri uri = FileProvider.getUriForFile(this, "com.lilatools.app.provider", file);
            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType(mimeType);
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(shareIntent, "Share Vault File"));
        } catch (Exception e) {
            Toast.makeText(this, "Share error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmAndDeleteFile(File file, AlertDialog dialog) {
        new AlertDialog.Builder(this)
                .setTitle("Delete File")
                .setMessage("Are you sure you want to permanently delete this file from your vault?")
                .setPositiveButton("Delete", (d, w) -> {
                    if (file.exists() && file.delete()) {
                        Toast.makeText(this, "File deleted from vault.", Toast.LENGTH_SHORT).show();
                        dialog.dismiss();
                        loadVaultFiles();
                    } else {
                        Toast.makeText(this, "Failed to delete file.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static String cleanFileName(String filename) {
        if (filename.startsWith("vault_doc_") || filename.startsWith("vault_img_") ||
            filename.startsWith("vault_vid_") || filename.startsWith("vault_aud_") ||
            filename.startsWith("vault_pwd_")) {
            int firstUnderscore = filename.indexOf('_', 10);
            if (firstUnderscore != -1 && firstUnderscore + 1 < filename.length()) {
                return filename.substring(firstUnderscore + 1);
            }
        }
        return filename;
    }

    private static String formatFileSize(long size) {
        if (size <= 0) return "0 B";
        final String[] units = new String[]{"B", "KB", "MB", "GB"};
        int digitGroups = (int) (Math.log10(size) / Math.log10(1024));
        return String.format(Locale.US, "%.1f %s", size / Math.pow(1024, digitGroups), units[digitGroups]);
    }

    // ─── RecyclerView Adapter ────────────────────────────────────────────────────

    private static class VaultFilesAdapter extends RecyclerView.Adapter<VaultFilesAdapter.ViewHolder> {

        public interface OnFileClickListener {
            void onFileClick(File file);
        }

        private final List<File> files;
        private final OnFileClickListener listener;

        public VaultFilesAdapter(List<File> files, OnFileClickListener listener) {
            this.files = files;
            this.listener = listener;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_vault_file, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            File file = files.get(position);
            VaultFileType type = getVaultFileType(file);

            String dateStr = new SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(new Date(file.lastModified()));
            holder.tvDate.setText(dateStr);

            switch (type) {
                case IMAGE:
                    holder.layoutDocumentView.setVisibility(View.GONE);
                    holder.ivPlayOverlay.setVisibility(View.GONE);
                    holder.ivThumbnail.setVisibility(View.VISIBLE);
                    holder.tvTypeTag.setText("IMG");
                    holder.tvTypeTag.setBackgroundColor(0xFF00695C);

                    Glide.with(holder.itemView.getContext())
                            .load(file)
                            .centerCrop()
                            .into(holder.ivThumbnail);
                    break;

                case VIDEO:
                    holder.layoutDocumentView.setVisibility(View.GONE);
                    holder.ivPlayOverlay.setVisibility(View.VISIBLE);
                    holder.ivThumbnail.setVisibility(View.VISIBLE);
                    holder.tvTypeTag.setText("VID");
                    holder.tvTypeTag.setBackgroundColor(0xFFD81B60);

                    Glide.with(holder.itemView.getContext())
                            .load(file)
                            .centerCrop()
                            .into(holder.ivThumbnail);
                    break;

                case AUDIO:
                    holder.ivThumbnail.setVisibility(View.GONE);
                    holder.ivPlayOverlay.setVisibility(View.GONE);
                    holder.layoutDocumentView.setVisibility(View.VISIBLE);
                    holder.ivDocIcon.setImageResource(R.drawable.ic_audio);
                    holder.tvTypeTag.setText("AUD");
                    holder.tvTypeTag.setBackgroundColor(0xFF7B1FA2);

                    holder.tvFileName.setText(cleanFileName(file.getName()));
                    holder.tvFileSize.setText(formatFileSize(file.length()));
                    break;

                case PASSWORD:
                    holder.ivThumbnail.setVisibility(View.GONE);
                    holder.ivPlayOverlay.setVisibility(View.GONE);
                    holder.layoutDocumentView.setVisibility(View.VISIBLE);
                    holder.ivDocIcon.setImageResource(R.drawable.ic_key);
                    holder.tvTypeTag.setText("PWD");
                    holder.tvTypeTag.setBackgroundColor(0xFFE65100);

                    try {
                        JSONObject json = readJsonFromFile(file);
                        if (json != null) {
                            holder.tvFileName.setText(json.optString("appSite", "Password Entry"));
                            String userStr = json.optString("username", "");
                            holder.tvFileSize.setText(userStr.isEmpty() ? "••••••••" : userStr);
                        } else {
                            holder.tvFileName.setText(cleanFileName(file.getName()));
                            holder.tvFileSize.setText("••••••••");
                        }
                    } catch (Exception e) {
                        holder.tvFileName.setText(cleanFileName(file.getName()));
                        holder.tvFileSize.setText("••••••••");
                    }
                    break;

                case DOCUMENT:
                    holder.ivThumbnail.setVisibility(View.GONE);
                    holder.ivPlayOverlay.setVisibility(View.GONE);
                    holder.layoutDocumentView.setVisibility(View.VISIBLE);
                    holder.ivDocIcon.setImageResource(R.drawable.ic_document);
                    holder.tvTypeTag.setText("DOC");
                    holder.tvTypeTag.setBackgroundColor(0xFF1E88E5);

                    holder.tvFileName.setText(cleanFileName(file.getName()));
                    holder.tvFileSize.setText(formatFileSize(file.length()));
                    break;
            }

            holder.itemView.setOnClickListener(v -> listener.onFileClick(file));
        }

        @Override
        public int getItemCount() {
            return files.size();
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            final ImageView ivThumbnail;
            final View layoutDocumentView;
            final ImageView ivDocIcon;
            final TextView tvFileName;
            final TextView tvFileSize;
            final ImageView ivPlayOverlay;
            final TextView tvDate;
            final TextView tvTypeTag;

            public ViewHolder(@NonNull View itemView) {
                super(itemView);
                ivThumbnail = itemView.findViewById(R.id.ivThumbnail);
                layoutDocumentView = itemView.findViewById(R.id.layoutDocumentView);
                ivDocIcon = itemView.findViewById(R.id.ivDocIcon);
                tvFileName = itemView.findViewById(R.id.tvFileName);
                tvFileSize = itemView.findViewById(R.id.tvFileSize);
                ivPlayOverlay = itemView.findViewById(R.id.ivPlayOverlay);
                tvDate = itemView.findViewById(R.id.tvDate);
                tvTypeTag = itemView.findViewById(R.id.tvTypeTag);
            }
        }
    }
}

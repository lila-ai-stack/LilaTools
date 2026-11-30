package com.lilatools.app;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import com.lilatools.app.databinding.ActivityOcrBinding;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class OcrActivity extends AppCompatActivity {

    private ActivityOcrBinding binding;
    private TextRecognizer textRecognizer;
    private Uri cameraImageUri;
    private String extractedText = "";

    private final ActivityResultLauncher<String> galleryLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    processImageUri(uri);
                }
            });

    private final ActivityResultLauncher<Uri> cameraLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
                if (Boolean.TRUE.equals(success) && cameraImageUri != null) {
                    processImageUri(cameraImageUri);
                }
            });

    private final ActivityResultLauncher<String> cameraPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (Boolean.TRUE.equals(isGranted)) {
                    openCamera();
                } else {
                    Toast.makeText(this, "Camera permission is required to take photos", Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityOcrBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);

        binding.btnGallery.setOnClickListener(v -> galleryLauncher.launch("image/*"));
        binding.btnCamera.setOnClickListener(v -> cameraPermissionLauncher.launch(Manifest.permission.CAMERA));

        binding.btnCopy.setOnClickListener(v -> {
            if (extractedText.isEmpty()) {
                Toast.makeText(this, "No text to copy", Toast.LENGTH_SHORT).show();
                return;
            }
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("Extracted Text", extractedText));
            Toast.makeText(this, "Text copied to clipboard", Toast.LENGTH_SHORT).show();
        });

        binding.btnShare.setOnClickListener(v -> {
            if (extractedText.isEmpty()) {
                Toast.makeText(this, "No text to share", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_TEXT, extractedText);
            startActivity(Intent.createChooser(intent, "Share Text via"));
        });
    }

    private void openCamera() {
        try {
            String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
            File storageDir = getExternalFilesDir("Pictures");
            File photoFile = File.createTempFile("JPEG_" + timeStamp + "_", ".jpg", storageDir);
            cameraImageUri = FileProvider.getUriForFile(this, "com.lilatools.app.provider", photoFile);
            cameraLauncher.launch(cameraImageUri);
        } catch (IOException e) {
            Toast.makeText(this, "Error creating camera file: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void processImageUri(Uri uri) {
        binding.ivPreview.setImageURI(uri);
        binding.progressBar.setVisibility(View.VISIBLE);
        binding.tvExtractedText.setText("Extracting text...");

        try {
            InputImage image = InputImage.fromFilePath(this, uri);
            textRecognizer.process(image)
                    .addOnSuccessListener(result -> {
                        binding.progressBar.setVisibility(View.GONE);
                        extractedText = result.getText();
                        if (extractedText.trim().isEmpty()) {
                            binding.tvExtractedText.setText("No text detected in image.");
                        } else {
                            binding.tvExtractedText.setText(extractedText);
                        }
                    })
                    .addOnFailureListener(e -> {
                        binding.progressBar.setVisibility(View.GONE);
                        binding.tvExtractedText.setText("Error extracting text: " + e.getMessage());
                    });
        } catch (IOException e) {
            binding.progressBar.setVisibility(View.GONE);
            binding.tvExtractedText.setText("Failed to read image file.");
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (textRecognizer != null) {
            textRecognizer.close();
        }
        binding = null;
    }
}

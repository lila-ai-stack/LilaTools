package com.lilatools.app;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.util.Size;
import android.view.View;
import android.webkit.URLUtil;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExperimentalGetImage;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.core.TorchState;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.util.Consumer;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;
import com.lilatools.app.databinding.ActivityQrScannerBinding;

import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class QrScannerActivity extends AppCompatActivity {

    private static final String TAG = "QrScannerActivity";
    private static final int CAMERA_PERMISSION_REQUEST_CODE = 1001;

    private ActivityQrScannerBinding binding;
    private ExecutorService cameraExecutor;
    private BarcodeScanner barcodeScanner;
    private Camera camera;

    private final AtomicBoolean isScanning = new AtomicBoolean(true);
    private String currentResult = "";

    // ─────────────────────────────────────────────────────────────
    // Lifecycle
    // ─────────────────────────────────────────────────────────────

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityQrScannerBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        setupToolbar();
        setupBarcodeScanner();
        setupClickListeners();
        hideResultCard();

        cameraExecutor = Executors.newSingleThreadExecutor();

        if (hasCameraPermission()) {
            startCamera();
        } else {
            requestCameraPermission();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (cameraExecutor != null) {
            cameraExecutor.shutdown();
        }
        if (barcodeScanner != null) {
            barcodeScanner.close();
        }
    }

    // ─────────────────────────────────────────────────────────────
    // Setup
    // ─────────────────────────────────────────────────────────────

    private void setupToolbar() {
        setSupportActionBar(binding.toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("QR / Barcode Scanner");
        }
        binding.toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
    }

    private void setupBarcodeScanner() {
        BarcodeScannerOptions options = new BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
                .build();
        barcodeScanner = BarcodeScanning.getClient(options);
    }

    private void setupClickListeners() {
        binding.btnTorch.setOnClickListener(v -> toggleTorch());
        binding.btnScanAgain.setOnClickListener(v -> resetScanner());
        binding.btnCopy.setOnClickListener(v -> copyToClipboard());
        binding.btnShare.setOnClickListener(v -> shareResult());
        binding.btnOpenUrl.setOnClickListener(v -> openUrl());
    }

    // ─────────────────────────────────────────────────────────────
    // Camera Permission
    // ─────────────────────────────────────────────────────────────

    private boolean hasCameraPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestCameraPermission() {
        ActivityCompat.requestPermissions(
                this,
                new String[]{Manifest.permission.CAMERA},
                CAMERA_PERMISSION_REQUEST_CODE
        );
    }

    @Override
    @SuppressWarnings("IfCanBeSwitch")
    public void onRequestPermissionsResult(int requestCode,
                                           @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == CAMERA_PERMISSION_REQUEST_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startCamera();
            } else {
                binding.tvPermissionDenied.setVisibility(View.VISIBLE);
                binding.previewView.setVisibility(View.GONE);
                binding.scanOverlay.setVisibility(View.GONE);
                binding.btnTorch.setVisibility(View.GONE);
                Toast.makeText(this,
                        "Camera permission is required to scan barcodes.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    // ─────────────────────────────────────────────────────────────
    // CameraX
    // ─────────────────────────────────────────────────────────────

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture =
                ProcessCameraProvider.getInstance(this);

        cameraProviderFuture.addListener(() -> {
            try {
                ProcessCameraProvider cameraProvider = cameraProviderFuture.get();
                bindCameraUseCases(cameraProvider);
            } catch (ExecutionException | InterruptedException e) {
                Log.e(TAG, "Camera provider initialization failed", e);
                runOnUiThread(this::showCameraInitError);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void showCameraInitError() {
        Toast.makeText(this, "Camera initialization failed.", Toast.LENGTH_SHORT).show();
    }

    private void bindCameraUseCases(@NonNull ProcessCameraProvider provider) {
        // Preview use case
        Preview preview = new Preview.Builder().build();
        preview.setSurfaceProvider(binding.previewView.getSurfaceProvider());

        // Image analysis use case
        ResolutionSelector resolutionSelector = new ResolutionSelector.Builder()
                .setResolutionStrategy(new ResolutionStrategy(
                        new Size(1280, 720),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                ))
                .build();

        ImageAnalysis imageAnalysis = new ImageAnalysis.Builder()
                .setResolutionSelector(resolutionSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build();

        imageAnalysis.setAnalyzer(cameraExecutor, new BarcodeAnalyzer(barcode -> {
            if (isScanning.getAndSet(false)) {
                runOnUiThread(() -> handleBarcodeResult(barcode));
            }
        }));

        CameraSelector cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA;

        try {
            provider.unbindAll();
            camera = provider.bindToLifecycle(this, cameraSelector, preview, imageAnalysis);
        } catch (Exception e) {
            Log.e(TAG, "Use case binding failed", e);
        }
    }

    // ─────────────────────────────────────────────────────────────
    // Torch
    // ─────────────────────────────────────────────────────────────

    private void toggleTorch() {
        if (camera == null) return;
        Integer torchState = camera.getCameraInfo().getTorchState().getValue();
        if (torchState != null && torchState == TorchState.ON) {
            camera.getCameraControl().enableTorch(false);
            binding.btnTorch.setImageResource(android.R.drawable.ic_menu_camera);
            Toast.makeText(this, "Torch off", Toast.LENGTH_SHORT).show();
        } else {
            camera.getCameraControl().enableTorch(true);
            binding.btnTorch.setImageResource(android.R.drawable.ic_dialog_alert);
            Toast.makeText(this, "Torch on", Toast.LENGTH_SHORT).show();
        }
    }

    // ─────────────────────────────────────────────────────────────
    // Barcode Result Handling
    // ─────────────────────────────────────────────────────────────

    private void handleBarcodeResult(@NonNull Barcode barcode) {
        currentResult = barcode.getRawValue() != null ? barcode.getRawValue() : "";
        if (currentResult.isEmpty()) return;

        String typeLabel = getBarcodeTypeLabel(barcode);
        String formatLabel = getBarcodeFormatLabel(barcode.getFormat());

        binding.tvResultType.setText(getString(R.string.qr_result_type_format, typeLabel, formatLabel));
        binding.tvResultValue.setText(currentResult);

        // Show "Open URL" only for URLs
        boolean isUrl = isUrl(barcode);
        binding.btnOpenUrl.setVisibility(isUrl ? View.VISIBLE : View.GONE);

        showResultCard();
    }

    private String getBarcodeTypeLabel(@NonNull Barcode barcode) {
        switch (barcode.getValueType()) {
            case Barcode.TYPE_URL:
                return "URL";
            case Barcode.TYPE_EMAIL:
                return "Email";
            case Barcode.TYPE_PHONE:
                return "Phone";
            case Barcode.TYPE_SMS:
                return "SMS";
            case Barcode.TYPE_WIFI:
                return "Wi-Fi";
            case Barcode.TYPE_GEO:
                return "Location";
            case Barcode.TYPE_CONTACT_INFO:
                return "Contact";
            case Barcode.TYPE_CALENDAR_EVENT:
                return "Calendar Event";
            case Barcode.TYPE_DRIVER_LICENSE:
                return "Driver License";
            case Barcode.TYPE_ISBN:
                return "ISBN";
            case Barcode.TYPE_PRODUCT:
                return "Product";
            case Barcode.TYPE_TEXT:
            default:
                return "Text";
        }
    }

    private String getBarcodeFormatLabel(int format) {
        switch (format) {
            case Barcode.FORMAT_QR_CODE:      return "QR Code";
            case Barcode.FORMAT_AZTEC:        return "Aztec";
            case Barcode.FORMAT_DATA_MATRIX:  return "Data Matrix";
            case Barcode.FORMAT_PDF417:       return "PDF417";
            case Barcode.FORMAT_CODE_128:     return "Code 128";
            case Barcode.FORMAT_CODE_39:      return "Code 39";
            case Barcode.FORMAT_CODE_93:      return "Code 93";
            case Barcode.FORMAT_EAN_8:        return "EAN-8";
            case Barcode.FORMAT_EAN_13:       return "EAN-13";
            case Barcode.FORMAT_ITF:          return "ITF";
            case Barcode.FORMAT_UPC_A:        return "UPC-A";
            case Barcode.FORMAT_UPC_E:        return "UPC-E";
            case Barcode.FORMAT_CODABAR:      return "Codabar";
            default:                           return "Unknown";
        }
    }

    private boolean isUrl(@NonNull Barcode barcode) {
        if (barcode.getValueType() == Barcode.TYPE_URL) return true;
        String raw = barcode.getRawValue();
        return raw != null && (URLUtil.isHttpUrl(raw) || URLUtil.isHttpsUrl(raw));
    }

    // ─────────────────────────────────────────────────────────────
    // Result Card Visibility
    // ─────────────────────────────────────────────────────────────

    private void showResultCard() {
        binding.cardResult.setVisibility(View.VISIBLE);
        binding.tvHint.setVisibility(View.GONE);
    }

    private void hideResultCard() {
        binding.cardResult.setVisibility(View.GONE);
        binding.tvHint.setVisibility(View.VISIBLE);
        currentResult = "";
    }

    // ─────────────────────────────────────────────────────────────
    // Actions
    // ─────────────────────────────────────────────────────────────

    private void resetScanner() {
        hideResultCard();
        isScanning.set(true);
    }

    private void copyToClipboard() {
        if (currentResult.isEmpty()) return;
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText("Scanned Result", currentResult);
        clipboard.setPrimaryClip(clip);
        Toast.makeText(this, "Copied to clipboard", Toast.LENGTH_SHORT).show();
    }

    private void shareResult() {
        if (currentResult.isEmpty()) return;
        Intent shareIntent = new Intent(Intent.ACTION_SEND);
        shareIntent.setType("text/plain");
        shareIntent.putExtra(Intent.EXTRA_TEXT, currentResult);
        startActivity(Intent.createChooser(shareIntent, "Share via"));
    }

    private void openUrl() {
        if (currentResult.isEmpty()) return;
        String url = currentResult.startsWith("http://") || currentResult.startsWith("https://")
                ? currentResult
                : "https://" + currentResult;
        try {
            Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(browserIntent);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open URL: " + url, Toast.LENGTH_SHORT).show();
        }
    }

    // ─────────────────────────────────────────────────────────────
    // Inner class: BarcodeAnalyzer
    // ─────────────────────────────────────────────────────────────

    private class BarcodeAnalyzer implements ImageAnalysis.Analyzer {

        private final Consumer<Barcode> onBarcodeDetected;

        BarcodeAnalyzer(Consumer<Barcode> onBarcodeDetected) {
            this.onBarcodeDetected = onBarcodeDetected;
        }

        @Override
        @OptIn(markerClass = ExperimentalGetImage.class)
        public void analyze(@NonNull ImageProxy imageProxy) {
            if (!isScanning.get()) {
                imageProxy.close();
                return;
            }

            if (imageProxy.getImage() == null) {
                imageProxy.close();
                return;
            }

            InputImage inputImage = InputImage.fromMediaImage(
                    imageProxy.getImage(),
                    imageProxy.getImageInfo().getRotationDegrees()
            );

            barcodeScanner.process(inputImage)
                    .addOnSuccessListener(barcodes -> {
                        if (!barcodes.isEmpty() && isScanning.get()) {
                            Barcode first = findBestBarcode(barcodes);
                            if (first != null) {
                                onBarcodeDetected.accept(first);
                            }
                        }
                    })
                    .addOnFailureListener(e -> Log.e(TAG, "Barcode scanning failed", e))
                    .addOnCompleteListener(task -> imageProxy.close());
        }

        /**
         * Prefer barcodes with a non-null, non-empty raw value.
         * Favour URL and text types for best user experience.
         */
        private Barcode findBestBarcode(@NonNull List<Barcode> barcodes) {
            for (Barcode b : barcodes) {
                if (b.getRawValue() != null && !b.getRawValue().isEmpty()) {
                    return b;
                }
            }
            return barcodes.get(0);
        }
    }
}

package com.lilatools.app;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.PermissionChecker;

import com.lilatools.app.databinding.ActivitySttBinding;

import java.util.ArrayList;

public class SttActivity extends AppCompatActivity {

    // -------------------------------------------------------------------------
    // Constants
    // -------------------------------------------------------------------------

    private static final String[] LANGUAGE_DISPLAY = {"हिन्दी (Hindi)", "English", "मराठी (Marathi)", "नेपाली (Nepali)"};
    private static final String[] LANGUAGE_CODES   = {"hi-IN", "en-US", "mr-IN", "ne-NP"};

    // -------------------------------------------------------------------------
    // Fields
    // -------------------------------------------------------------------------

    private ActivitySttBinding binding;

    private SpeechRecognizer speechRecognizer;
    private boolean isListening = false;
    private int selectedLanguageIndex = 0; // Default: Hindi

    /** Pulsing scale animator for the mic button while listening */
    private ObjectAnimator pulseAnimator;

    private final ActivityResultLauncher<String> requestPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    isGranted -> {
                        if (isGranted) {
                            startListening();
                        } else {
                            setStatus("Permission denied. Cannot record audio.");
                            showToast("Microphone permission is required for speech recognition.");
                        }
                    });

    // -------------------------------------------------------------------------
    // Lifecycle
    // -------------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        binding = ActivitySttBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        setupLanguageSpinner();
        setupMicButton();
        setupActionButtons();
        setStatus("Tap mic to start");
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        destroySpeechRecognizer();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (isListening) {
            stopListening();
        }
    }

    // -------------------------------------------------------------------------
    // UI Setup
    // -------------------------------------------------------------------------

    private void setupLanguageSpinner() {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this,
                android.R.layout.simple_spinner_item,
                LANGUAGE_DISPLAY);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        binding.spinnerLanguage.setAdapter(adapter);
        binding.spinnerLanguage.setSelection(selectedLanguageIndex);

        binding.spinnerLanguage.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                selectedLanguageIndex = position;
                // If actively listening, restart with new language
                if (isListening) {
                    stopListening();
                    startListening();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) { /* no-op */ }
        });
    }

    private void setupMicButton() {
        binding.btnMic.setOnClickListener(v -> {
            if (isListening) {
                stopListening();
            } else {
                checkPermissionAndListen();
            }
        });
    }

    private void setupActionButtons() {
        binding.btnCopy.setOnClickListener(v -> copyText());
        binding.btnShare.setOnClickListener(v -> shareText());
        binding.btnClear.setOnClickListener(v -> clearText());
    }

    // -------------------------------------------------------------------------
    // Permission Handling
    // -------------------------------------------------------------------------

    private void checkPermissionAndListen() {
        int permissionResult = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO);
        if (permissionResult == PermissionChecker.PERMISSION_GRANTED) {
            startListening();
        } else {
            requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO);
        }
    }

    // -------------------------------------------------------------------------
    // SpeechRecognizer
    // -------------------------------------------------------------------------

    private void initSpeechRecognizer() {
        destroySpeechRecognizer();
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
        speechRecognizer.setRecognitionListener(new RecognitionListener() {

            @Override
            public void onReadyForSpeech(Bundle params) {
                setStatus("Listening...");
                setMicActive(true);
            }

            @Override
            public void onBeginningOfSpeech() {
                setStatus("Listening...");
            }

            @Override
            public void onRmsChanged(float rmsdB) {
                // Animate mic intensity based on volume
                float scale = 1f + Math.max(0f, Math.min(rmsdB / 20f, 0.4f));
                binding.btnMic.animate().scaleX(scale).scaleY(scale).setDuration(80).start();
            }

            @Override
            public void onBufferReceived(byte[] buffer) { /* unused */ }

            @Override
            public void onEndOfSpeech() {
                setStatus("Processing...");
                setMicActive(false);
            }

            @Override
            public void onError(int error) {
                setStatus(friendlyError(error));
                setMicActive(false);
                isListening = false;
                binding.btnMic.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
            }

            @Override
            public void onResults(Bundle results) {
                isListening = false;
                setMicActive(false);
                binding.btnMic.animate().scaleX(1f).scaleY(1f).setDuration(150).start();

                ArrayList<String> matches =
                        results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty()) {
                    appendText(matches.get(0));
                    setStatus("Done. Tap mic to continue.");
                } else {
                    setStatus("No speech detected. Try again.");
                }
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                ArrayList<String> partial =
                        partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (partial != null && !partial.isEmpty()) {
                    showPartial(partial.get(0));
                }
            }

            @Override
            public void onEvent(int eventType, Bundle params) { /* unused */ }
        });
    }

    private void startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showToast("Speech recognition is not available on this device.");
            return;
        }

        initSpeechRecognizer();
        isListening = true;
        binding.tvPartial.setText("");

        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE,
                LANGUAGE_CODES[selectedLanguageIndex]);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE,
                LANGUAGE_CODES[selectedLanguageIndex]);
        intent.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true);
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);

        setStatus("Starting...");
        speechRecognizer.startListening(intent);
    }

    private void stopListening() {
        isListening = false;
        setMicActive(false);
        binding.btnMic.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
        if (speechRecognizer != null) {
            speechRecognizer.stopListening();
        }
        setStatus("Tap mic to start");
    }

    private void destroySpeechRecognizer() {
        if (speechRecognizer != null) {
            speechRecognizer.destroy();
            speechRecognizer = null;
        }
    }

    // -------------------------------------------------------------------------
    // Mic Animation (pulsing alpha + RMS-driven scale)
    // -------------------------------------------------------------------------

    private void setMicActive(boolean active) {
        stopPulse();
        if (active) {
            startPulse();
            binding.btnMic.setImageResource(R.drawable.ic_mic_active);
        } else {
            binding.btnMic.setImageResource(R.drawable.ic_mic);
        }
    }

    private void startPulse() {
        pulseAnimator = ObjectAnimator.ofFloat(binding.btnMic, "alpha", 1f, 0.5f);
        pulseAnimator.setDuration(600);
        pulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
        pulseAnimator.setRepeatMode(ValueAnimator.REVERSE);
        pulseAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        pulseAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationCancel(Animator animation) {
                binding.btnMic.setAlpha(1f);
            }
        });
        pulseAnimator.start();
    }

    private void stopPulse() {
        if (pulseAnimator != null && pulseAnimator.isRunning()) {
            pulseAnimator.cancel();
        }
        pulseAnimator = null;
    }

    // -------------------------------------------------------------------------
    // Text helpers
    // -------------------------------------------------------------------------

    /** Appends a final recognised segment to the main TextView */
    private void appendText(String newText) {
        String current = binding.tvResult.getText().toString().trim();
        if (current.isEmpty()) {
            binding.tvResult.setText(newText);
        } else {
            binding.tvResult.setText(current + " " + newText);
        }
        binding.tvPartial.setText("");
    }

    /** Shows live partial result without committing */
    private void showPartial(String partial) {
        binding.tvPartial.setText(partial);
    }

    private void clearText() {
        binding.tvResult.setText("");
        binding.tvPartial.setText("");
        setStatus("Tap mic to start");
    }

    private void copyText() {
        String text = binding.tvResult.getText().toString().trim();
        if (text.isEmpty()) {
            showToast("Nothing to copy.");
            return;
        }
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText("STT Result", text);
        clipboard.setPrimaryClip(clip);
        showToast("Copied to clipboard.");
    }

    private void shareText() {
        String text = binding.tvResult.getText().toString().trim();
        if (text.isEmpty()) {
            showToast("Nothing to share.");
            return;
        }
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(share, "Share via"));
    }

    // -------------------------------------------------------------------------
    // Status & Toast
    // -------------------------------------------------------------------------

    private void setStatus(String message) {
        binding.tvStatus.setText(message);
    }

    private void showToast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    // -------------------------------------------------------------------------
    // Error messages
    // -------------------------------------------------------------------------

    private String friendlyError(int errorCode) {
        switch (errorCode) {
            case SpeechRecognizer.ERROR_AUDIO:
                return "Audio recording error. Please try again.";
            case SpeechRecognizer.ERROR_CLIENT:
                return "Client error. Please try again.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                return "Microphone permission is missing.";
            case SpeechRecognizer.ERROR_NETWORK:
                return "Network error. Check your internet connection.";
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                return "Network timed out. Check your connection.";
            case SpeechRecognizer.ERROR_NO_MATCH:
                return "No speech matched. Please speak clearly.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                return "Recognizer is busy. Try again in a moment.";
            case SpeechRecognizer.ERROR_SERVER:
                return "Server error. Please try again later.";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                return "No speech detected. Tap mic to try again.";
            default:
                return "Unknown error (code " + errorCode + "). Try again.";
        }
    }
}
package com.lilatools.app;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.lilatools.app.databinding.ActivityTtsBinding;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TtsActivity extends AppCompatActivity implements TextToSpeech.OnInitListener {

    private ActivityTtsBinding binding;
    private TextToSpeech tts;
    private boolean ttsReady = false;

    private float speechRate = 1.0f;
    private float pitch = 1.0f;
    private Locale selectedLocale = new Locale("hi", "IN");
    private int selectedLanguageIndex = 0;

    // Text Font Size: 14sp to 32sp
    private float inputFontSizeSp = 20.0f;
    private static final float TEXT_SIZE_MIN = 14.0f;
    private static final int TEXT_SIZE_STEPS = 18;

    // SeekBar range: 0–30 maps to 0.5–2.0 (step = 0.05)
    private static final float SEEK_MIN = 0.5f;
    private static final float SEEK_MAX = 2.0f;
    private static final int SEEK_STEPS = 30;

    // Word-by-Word Pause range: 0.5s to 4.0s (step = 0.1s)
    private static final float PAUSE_MIN = 0.5f;
    private static final int PAUSE_STEPS = 35;

    private boolean isWordByWordMode = false;
    private float pauseDurationSeconds = 1.5f;

    private boolean isReadingWordByWord = false;
    private boolean isPaused = false;
    private MenuItem pauseResumeMenuItem;

    private final List<int[]> wordPositions = new ArrayList<>();
    private int currentWordIndex = 0;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable nextWordRunnable;

    private final String[] languageLabels = {"Hindi (hi_IN)", "English (en_IN)", "Marathi (mr_IN)", "Nepali (ne_NP)"};
    private final Map<String, Locale> localeMap = new HashMap<String, Locale>() {{
        put("Hindi (hi_IN)", new Locale("hi", "IN"));
        put("English (en_IN)", new Locale("en", "IN"));
        put("Marathi (mr_IN)", new Locale("mr", "IN"));
        put("Nepali (ne_NP)", new Locale("ne", "NP"));
    }};

    private Uri pendingExportUri;
    private File tempAudioFile;

    private final ActivityResultLauncher<String> createDocumentLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.CreateDocument("audio/mpeg"),
                    uri -> {
                        if (uri != null) {
                            pendingExportUri = uri;
                            synthesizeToPendingUri();
                        }
                    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityTtsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        pauseResumeMenuItem = binding.toolbar.getMenu().findItem(R.id.action_pause_resume);

        binding.toolbar.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_paste) {
                pasteClipboardText();
                return true;
            } else if (id == R.id.action_pause_resume) {
                pauseResumeMenuItem = item;
                togglePauseResume();
                return true;
            } else if (id == R.id.action_export) {
                exportAudio();
                return true;
            } else if (id == R.id.action_settings) {
                showSettingsBottomSheet();
                return true;
            }
            return false;
        });

        tts = new TextToSpeech(this, this);

        setupButtons();
        setupCharacterCounter();
        setupInputScroll();
        setupReadingProgress();
    }

    // ─── TextToSpeech.OnInitListener ────────────────────────────────────────────

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS) {
            int result = tts.setLanguage(selectedLocale);
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                ttsReady = false;
                Toast.makeText(this, "Selected language is not supported on this device.", Toast.LENGTH_LONG).show();
            } else {
                ttsReady = true;
                tts.setSpeechRate(speechRate);
                tts.setPitch(pitch);
            }

            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override
                public void onStart(String utteranceId) {
                    if ("EXPORT_AUDIO".equals(utteranceId)) {
                        runOnUiThread(() -> Toast.makeText(TtsActivity.this, "Synthesizing audio file...", Toast.LENGTH_SHORT).show());
                    }
                }

                @Override
                public void onDone(String utteranceId) {
                    if ("EXPORT_AUDIO".equals(utteranceId)) {
                        writeTempFileToUri();
                    } else if ("WORD_BY_WORD".equals(utteranceId)) {
                        if (isReadingWordByWord && !isPaused) {
                            long pauseMs = calculateWordPauseMs(currentWordIndex);
                            nextWordRunnable = () -> {
                                if (isReadingWordByWord && !isPaused) {
                                    currentWordIndex++;
                                    speakWordAtIndex();
                                }
                            };
                            mainHandler.postDelayed(nextWordRunnable, pauseMs);
                        }
                    } else if ("TTS_UTTERANCE_ID".equals(utteranceId)) {
                        runOnUiThread(() -> resetPauseResumeState());
                    }
                }

                @Override
                public void onError(String utteranceId) {
                    if ("EXPORT_AUDIO".equals(utteranceId)) {
                        runOnUiThread(() -> Toast.makeText(TtsActivity.this, "Failed to synthesize audio.", Toast.LENGTH_SHORT).show());
                    } else if ("WORD_BY_WORD".equals(utteranceId)) {
                        if (isReadingWordByWord) {
                            runOnUiThread(() -> stopWordByWordReading());
                        }
                    }
                }
            });
        } else {
            ttsReady = false;
            Toast.makeText(this, "TextToSpeech initialisation failed. TTS may not be available on this device.", Toast.LENGTH_LONG).show();
        }
    }

    // ─── Settings Bottom Sheet ───────────────────────────────────────────────────

    private void showSettingsBottomSheet() {
        BottomSheetDialog bottomSheet = new BottomSheetDialog(this);
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_tts_settings, null);
        bottomSheet.setContentView(dialogView);

        Spinner spinnerLanguage = dialogView.findViewById(R.id.spinnerLanguage);
        SeekBar seekBarTextSize = dialogView.findViewById(R.id.seekBarTextSize);
        TextView tvTextSizeValue = dialogView.findViewById(R.id.tvTextSizeValue);
        SeekBar seekBarRate = dialogView.findViewById(R.id.seekBarRate);
        TextView tvRateValue = dialogView.findViewById(R.id.tvRateValue);
        SeekBar seekBarPitch = dialogView.findViewById(R.id.seekBarPitch);
        TextView tvPitchValue = dialogView.findViewById(R.id.tvPitchValue);
        SwitchMaterial switchWordByWord = dialogView.findViewById(R.id.switchWordByWord);
        View layoutPauseDuration = dialogView.findViewById(R.id.layoutPauseDuration);
        SeekBar seekBarPause = dialogView.findViewById(R.id.seekBarPause);
        TextView tvPauseValue = dialogView.findViewById(R.id.tvPauseValue);
        View btnClose = dialogView.findViewById(R.id.btnCloseSettings);

        // Language Spinner Setup
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, languageLabels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerLanguage.setAdapter(adapter);
        spinnerLanguage.setSelection(selectedLanguageIndex);

        spinnerLanguage.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                selectedLanguageIndex = position;
                String label = languageLabels[position];
                selectedLocale = localeMap.get(label);
                if (tts != null && ttsReady && selectedLocale != null) {
                    int result = tts.setLanguage(selectedLocale);
                    if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                        ttsReady = false;
                        Toast.makeText(TtsActivity.this, "Language not supported: " + label, Toast.LENGTH_SHORT).show();
                    } else {
                        ttsReady = true;
                    }
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) { }
        });

        // Text Size SeekBar Setup
        seekBarTextSize.setMax(TEXT_SIZE_STEPS);
        seekBarTextSize.setProgress(Math.round(inputFontSizeSp - TEXT_SIZE_MIN));
        tvTextSizeValue.setText(String.format(Locale.US, "%.0f sp", inputFontSizeSp));

        seekBarTextSize.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                inputFontSizeSp = TEXT_SIZE_MIN + progress;
                tvTextSizeValue.setText(String.format(Locale.US, "%.0f sp", inputFontSizeSp));
                binding.etInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, inputFontSizeSp);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) { }
        });

        // Speech Rate SeekBar Setup
        seekBarRate.setMax(SEEK_STEPS);
        seekBarRate.setProgress(seekProgressFromValue(speechRate));
        tvRateValue.setText(String.format(Locale.US, "%.1fx", speechRate));
        seekBarRate.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                speechRate = seekValueFromProgress(progress);
                tvRateValue.setText(String.format(Locale.US, "%.1fx", speechRate));
                if (tts != null && ttsReady) {
                    tts.setSpeechRate(speechRate);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) { }
        });

        // Pitch SeekBar Setup
        seekBarPitch.setMax(SEEK_STEPS);
        seekBarPitch.setProgress(seekProgressFromValue(pitch));
        tvPitchValue.setText(String.format(Locale.US, "%.1f", pitch));
        seekBarPitch.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                pitch = seekValueFromProgress(progress);
                tvPitchValue.setText(String.format(Locale.US, "%.1f", pitch));
                if (tts != null && ttsReady) {
                    tts.setPitch(pitch);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) { }
        });

        // Word-by-Word Mode Switch & Pause SeekBar Setup
        switchWordByWord.setChecked(isWordByWordMode);
        layoutPauseDuration.setVisibility(isWordByWordMode ? View.VISIBLE : View.GONE);
        switchWordByWord.setOnCheckedChangeListener((buttonView, isChecked) -> {
            isWordByWordMode = isChecked;
            layoutPauseDuration.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            if (!isChecked && isReadingWordByWord) {
                stopWordByWordReading();
            }
        });

        seekBarPause.setMax(PAUSE_STEPS);
        int initialPauseProgress = Math.round((pauseDurationSeconds - PAUSE_MIN) / 0.1f);
        seekBarPause.setProgress(initialPauseProgress);
        tvPauseValue.setText(String.format(Locale.US, "%.1fx", pauseDurationSeconds));

        seekBarPause.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                pauseDurationSeconds = PAUSE_MIN + (progress * 0.1f);
                tvPauseValue.setText(String.format(Locale.US, "%.1fx", pauseDurationSeconds));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) { }
        });

        btnClose.setOnClickListener(v -> bottomSheet.dismiss());

        bottomSheet.show();
    }

    private void setupButtons() {
        binding.btnSpeak.setOnClickListener(v -> speakText());
        binding.btnStop.setOnClickListener(v -> stopSpeech());
        binding.btnClear.setOnClickListener(v -> clearText());
    }

    private void setupCharacterCounter() {
        binding.tvCharCount.setText("0 characters");
        binding.etInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                int len = s.length();
                binding.tvCharCount.setText(len + (len == 1 ? " character" : " characters"));
            }

            @Override
            public void afterTextChanged(Editable s) { }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupInputScroll() {
        binding.etInput.setOnTouchListener((v, event) -> {
            if (v.getId() == R.id.etInput) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
                switch (event.getAction() & MotionEvent.ACTION_MASK) {
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.getParent().requestDisallowInterceptTouchEvent(false);
                        break;
                }
            }
            return false;
        });
    }

    private void setupReadingProgress() {
        binding.btnSeekBack.setOnClickListener(v -> seekToWordIndex(currentWordIndex - 1));
        binding.btnSeekForward.setOnClickListener(v -> seekToWordIndex(currentWordIndex + 1));

        binding.seekBarReadingProgress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && !wordPositions.isEmpty()) {
                    seekToWordIndex(progress);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) { }
        });
    }

    private void seekToWordIndex(int targetIndex) {
        if (wordPositions.isEmpty()) return;
        currentWordIndex = Math.max(0, Math.min(targetIndex, wordPositions.size() - 1));
        updateProgressDisplay();

        int[] pos = wordPositions.get(currentWordIndex);
        if (pos[1] <= binding.etInput.getText().length()) {
            binding.etInput.requestFocus();
            binding.etInput.setSelection(pos[0], pos[1]);
        }

        if (isReadingWordByWord) {
            if (nextWordRunnable != null) {
                mainHandler.removeCallbacks(nextWordRunnable);
            }
            if (!isPaused) {
                speakWordAtIndex();
            }
        } else if (tts != null && tts.isSpeaking()) {
            tts.stop();
            if (!isPaused) {
                speakNormalFromWordIndex();
            }
        }
    }

    private void updateProgressDisplay() {
        if (wordPositions.isEmpty()) {
            binding.layoutReadingProgress.setVisibility(View.GONE);
            return;
        }
        binding.layoutReadingProgress.setVisibility(View.VISIBLE);
        binding.seekBarReadingProgress.setMax(Math.max(1, wordPositions.size() - 1));
        binding.seekBarReadingProgress.setProgress(currentWordIndex);
        binding.tvProgressValue.setText(String.format(Locale.US, "Word %d of %d", currentWordIndex + 1, wordPositions.size()));
    }

    private void speakNormalFromWordIndex() {
        if (currentWordIndex >= 0 && currentWordIndex < wordPositions.size()) {
            int[] pos = wordPositions.get(currentWordIndex);
            String fullText = binding.etInput.getText().toString();
            if (pos[0] < fullText.length()) {
                String remaining = fullText.substring(pos[0]);
                tts.setSpeechRate(speechRate);
                tts.setPitch(pitch);
                tts.speak(remaining, TextToSpeech.QUEUE_FLUSH, null, "TTS_UTTERANCE_ID");
            }
        }
    }

    // ─── Pause, Resume & Clipboard Actions ────────────────────────────────────────

    private void togglePauseResume() {
        if (!ttsReady) {
            Toast.makeText(this, "TTS is not ready.", Toast.LENGTH_SHORT).show();
            return;
        }

        if (isReadingWordByWord || (tts != null && tts.isSpeaking()) || isPaused) {
            if (!isPaused) {
                // Pause speech
                isPaused = true;
                if (nextWordRunnable != null) {
                    mainHandler.removeCallbacks(nextWordRunnable);
                }
                if (tts != null) {
                    tts.stop();
                }
                updatePauseResumeIcon();
                Toast.makeText(this, "Speech paused.", Toast.LENGTH_SHORT).show();
            } else {
                // Resume speech
                isPaused = false;
                updatePauseResumeIcon();
                Toast.makeText(this, "Resuming speech...", Toast.LENGTH_SHORT).show();

                if (isWordByWordMode) {
                    isReadingWordByWord = true;
                    speakWordAtIndex();
                } else {
                    speakNormalFromWordIndex();
                }
            }
        } else {
            speakText();
        }
    }

    private void updatePauseResumeIcon() {
        if (pauseResumeMenuItem == null && binding.toolbar.getMenu() != null) {
            pauseResumeMenuItem = binding.toolbar.getMenu().findItem(R.id.action_pause_resume);
        }
        if (pauseResumeMenuItem != null) {
            if (isPaused) {
                pauseResumeMenuItem.setIcon(R.drawable.ic_play);
                pauseResumeMenuItem.setTitle("Resume Speech");
            } else {
                pauseResumeMenuItem.setIcon(R.drawable.ic_pause);
                pauseResumeMenuItem.setTitle("Pause Speech");
            }
        }
    }

    private void resetPauseResumeState() {
        isPaused = false;
        updatePauseResumeIcon();
    }

    private void pasteClipboardText() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null && clipboard.hasPrimaryClip()) {
            ClipData clip = clipboard.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence pasteText = clip.getItemAt(0).getText();
                if (pasteText != null && pasteText.length() > 0) {
                    int start = Math.max(binding.etInput.getSelectionStart(), 0);
                    int end = Math.max(binding.etInput.getSelectionEnd(), 0);
                    binding.etInput.getText().replace(Math.min(start, end), Math.max(start, end),
                            pasteText, 0, pasteText.length());
                    Toast.makeText(this, "Pasted from clipboard.", Toast.LENGTH_SHORT).show();
                    return;
                }
            }
        }
        Toast.makeText(this, "Clipboard is empty.", Toast.LENGTH_SHORT).show();
    }

    // ─── Playback Button actions ──────────────────────────────────────────────────

    private void speakText() {
        if (!ttsReady) {
            Toast.makeText(this, "TTS is not ready. Please wait or check device TTS settings.", Toast.LENGTH_SHORT).show();
            return;
        }

        String text = binding.etInput.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "Please enter some text to speak.", Toast.LENGTH_SHORT).show();
            return;
        }

        stopWordByWordReading();
        resetPauseResumeState();

        wordPositions.clear();
        Matcher matcher = Pattern.compile("\\S+").matcher(text);
        while (matcher.find()) {
            wordPositions.add(new int[]{matcher.start(), matcher.end()});
        }
        currentWordIndex = 0;
        updateProgressDisplay();

        if (isWordByWordMode) {
            startWordByWordReading();
        } else {
            tts.setSpeechRate(speechRate);
            tts.setPitch(pitch);
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "TTS_UTTERANCE_ID");
        }
    }

    private void startWordByWordReading() {
        if (wordPositions.isEmpty()) {
            Toast.makeText(this, "No words to read.", Toast.LENGTH_SHORT).show();
            return;
        }

        isReadingWordByWord = true;
        currentWordIndex = 0;
        speakWordAtIndex();
    }

    private void speakWordAtIndex() {
        if (!isReadingWordByWord || currentWordIndex >= wordPositions.size()) {
            stopWordByWordReading();
            return;
        }

        updateProgressDisplay();

        int[] pos = wordPositions.get(currentWordIndex);
        String fullText = binding.etInput.getText().toString();
        if (pos[1] <= fullText.length()) {
            String word = fullText.substring(pos[0], pos[1]);
            mainHandler.post(() -> {
                binding.etInput.requestFocus();
                binding.etInput.setSelection(pos[0], pos[1]);
            });

            tts.setSpeechRate(speechRate);
            tts.setPitch(pitch);
            tts.speak(word, TextToSpeech.QUEUE_FLUSH, null, "WORD_BY_WORD");
        } else {
            stopWordByWordReading();
        }
    }

    private void stopWordByWordReading() {
        isReadingWordByWord = false;
        if (nextWordRunnable != null) {
            mainHandler.removeCallbacks(nextWordRunnable);
            nextWordRunnable = null;
        }
        if (binding != null) {
            int len = binding.etInput.getText().length();
            binding.etInput.setSelection(len);
        }
    }

    private void stopSpeech() {
        stopWordByWordReading();
        resetPauseResumeState();
        if (tts != null && tts.isSpeaking()) {
            tts.stop();
        }
        binding.layoutReadingProgress.setVisibility(View.GONE);
    }

    private void clearText() {
        stopWordByWordReading();
        resetPauseResumeState();
        binding.etInput.setText("");
        binding.etInput.requestFocus();
        binding.layoutReadingProgress.setVisibility(View.GONE);
    }

    private void exportAudio() {
        if (!ttsReady) {
            Toast.makeText(this, "TTS is not ready. Please wait or check device TTS settings.", Toast.LENGTH_SHORT).show();
            return;
        }

        String text = binding.etInput.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "Please enter some text to export.", Toast.LENGTH_SHORT).show();
            return;
        }

        String langCode = selectedLocale != null ? selectedLocale.getLanguage() : "audio";
        String defaultFilename = "tts_" + langCode + "_" + System.currentTimeMillis() + ".mp3";
        createDocumentLauncher.launch(defaultFilename);
    }

    private void synthesizeToPendingUri() {
        if (pendingExportUri == null) return;
        String text = binding.etInput.getText().toString().trim();
        if (text.isEmpty()) return;

        try {
            tempAudioFile = new File(getCacheDir(), "temp_tts_export.mp3");
            if (tempAudioFile.exists() && !tempAudioFile.delete()) {
                // Ignore failure to delete previous temp file
            }

            tts.setSpeechRate(speechRate);
            tts.setPitch(pitch);
            if (selectedLocale != null) {
                tts.setLanguage(selectedLocale);
            }

            Bundle params = new Bundle();
            int result = tts.synthesizeToFile(text, params, tempAudioFile, "EXPORT_AUDIO");
            if (result != TextToSpeech.SUCCESS) {
                Toast.makeText(this, "Failed to initiate audio synthesis.", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Export error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void writeTempFileToUri() {
        if (pendingExportUri == null || tempAudioFile == null || !tempAudioFile.exists()) return;

        try (InputStream is = new FileInputStream(tempAudioFile);
             OutputStream os = getContentResolver().openOutputStream(pendingExportUri)) {
            if (os != null) {
                byte[] buffer = new byte[4096];
                int bytesRead;
                while ((bytesRead = is.read(buffer)) != -1) {
                    os.write(buffer, 0, bytesRead);
                }
                os.flush();
                runOnUiThread(() -> Toast.makeText(TtsActivity.this, "Audio exported successfully!", Toast.LENGTH_LONG).show());
            }
        } catch (Exception e) {
            runOnUiThread(() -> Toast.makeText(TtsActivity.this, "Error saving audio file: " + e.getMessage(), Toast.LENGTH_SHORT).show());
        } finally {
            pendingExportUri = null;
        }
    }

    private long calculateWordPauseMs(int index) {
        if (index < 0 || index >= wordPositions.size()) {
            return 1000L;
        }
        int[] pos = wordPositions.get(index);
        int wordLength = Math.max(1, pos[1] - pos[0]);

        long baseMs = 350L;
        long perCharMs = Math.round(pauseDurationSeconds * 100.0f);
        return baseMs + (wordLength * perCharMs);
    }

    // ─── SeekBar math ────────────────────────────────────────────────────────────

    /**
     * Maps a SeekBar progress value [0, SEEK_STEPS] to [SEEK_MIN, SEEK_MAX].
     */
    private float seekValueFromProgress(int progress) {
        return SEEK_MIN + (SEEK_MAX - SEEK_MIN) * progress / (float) SEEK_STEPS;
    }

    /**
     * Maps a float value [SEEK_MIN, SEEK_MAX] to a SeekBar progress [0, SEEK_STEPS].
     */
    private int seekProgressFromValue(float value) {
        return Math.round((value - SEEK_MIN) / (SEEK_MAX - SEEK_MIN) * SEEK_STEPS);
    }

    // ─── Lifecycle ───────────────────────────────────────────────────────────────

    @Override
    protected void onStop() {
        stopWordByWordReading();
        resetPauseResumeState();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        stopWordByWordReading();
        resetPauseResumeState();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
        super.onDestroy();
    }
}
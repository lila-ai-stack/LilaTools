package com.lilatools.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.lilatools.app.databinding.ActivityTranslateBinding;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TranslateActivity extends AppCompatActivity implements TextToSpeech.OnInitListener {

    private ActivityTranslateBinding binding;
    private TextToSpeech tts;
    private boolean ttsReady = false;

    private boolean isEnglishToHindi = true;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // Common offline translations map
    private static final Map<String, String> EN_TO_HI = new HashMap<String, String>() {{
        put("hello", "नमस्ते");
        put("hi", "नमस्ते");
        put("how are you", "आप कैसे हैं?");
        put("thank you", "धन्यवाद");
        put("thanks", "धन्यवाद");
        put("welcome", "स्वागत है");
        put("good morning", "शुभ प्रभात");
        put("good evening", "शुभ संध्या");
        put("good night", "शुभ रात्रि");
        put("what is your name", "आपका नाम क्या है?");
        put("my name is", "मेरा नाम है");
        put("yes", "हाँ");
        put("no", "नहीं");
        put("please", "कृपया");
        put("help", "मदद");
    }};

    private static final Map<String, String> HI_TO_EN = new HashMap<String, String>() {{
        put("नमस्ते", "Hello");
        put("धन्यवाद", "Thank you");
        put("स्वागत है", "Welcome");
        put("शुभ प्रभात", "Good morning");
        put("हाँ", "Yes");
        put("नहीं", "No");
        put("कृपया", "Please");
        put("मदद", "Help");
    }};

    // Voice Input Launcher
    private final ActivityResultLauncher<Intent> voiceInputLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                            ArrayList<String> matches =
                                    result.getData().getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                            if (matches != null && !matches.isEmpty()) {
                                binding.etSourceText.setText(matches.get(0));
                                translateText();
                            }
                        }
                    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityTranslateBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        tts = new TextToSpeech(this, this);

        setupLanguageSwap();
        setupInputActions();
        setupOutputActions();
    }

    // ─── Language Swap & Input Setup ───────────────────────────────────────────

    private void setupLanguageSwap() {
        updateLanguageDisplay();

        binding.btnSwapLang.setOnClickListener(v -> {
            isEnglishToHindi = !isEnglishToHindi;
            updateLanguageDisplay();

            // Swap text between input and output if present
            String sourceText = binding.etSourceText.getText().toString().trim();
            String targetText = binding.etTargetText.getText().toString().trim();

            binding.etSourceText.setText(targetText);
            binding.etTargetText.setText(sourceText);

            if (!targetText.isEmpty()) {
                translateText();
            }
        });
    }

    private void updateLanguageDisplay() {
        if (isEnglishToHindi) {
            binding.tvSourceLang.setText("English");
            binding.tvTargetLang.setText("Hindi");
        } else {
            binding.tvSourceLang.setText("Hindi");
            binding.tvTargetLang.setText("English");
        }
    }

    private void setupInputActions() {
        binding.tvSourceCharCount.setText("0 characters");
        binding.etSourceText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                int len = s.length();
                binding.tvSourceCharCount.setText(len + (len == 1 ? " character" : " characters"));
            }

            @Override
            public void afterTextChanged(Editable s) { }
        });

        binding.btnPasteSource.setOnClickListener(v -> pasteClipboard());
        binding.btnVoiceSource.setOnClickListener(v -> launchVoiceInput());
        binding.btnClearSource.setOnClickListener(v -> {
            binding.etSourceText.setText("");
            binding.etTargetText.setText("");
        });

        binding.btnTranslate.setOnClickListener(v -> translateText());
    }

    private void setupOutputActions() {
        binding.btnCopyTarget.setOnClickListener(v -> copyTranslation());
        binding.btnSpeakTarget.setOnClickListener(v -> speakTranslation());
        binding.btnShareTarget.setOnClickListener(v -> shareTranslation());
    }

    // ─── Translation Core Logic ──────────────────────────────────────────────────

    private void translateText() {
        String text = binding.etSourceText.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "Please enter or paste text to translate.", Toast.LENGTH_SHORT).show();
            return;
        }

        binding.btnTranslate.setEnabled(false);
        binding.progressBarTranslate.setVisibility(View.VISIBLE);

        String langPair = isEnglishToHindi ? "en|hi" : "hi|en";
        String lowerText = text.toLowerCase(Locale.ROOT);

        // Check offline dictionary first
        String offlineTranslation = isEnglishToHindi ? EN_TO_HI.get(lowerText) : HI_TO_EN.get(lowerText);
        if (offlineTranslation != null) {
            binding.etTargetText.setText(offlineTranslation);
            binding.btnTranslate.setEnabled(true);
            binding.progressBarTranslate.setVisibility(View.GONE);
            return;
        }

        // Online API Call (MyMemory Translation API)
        executor.execute(() -> {
            String translatedResult = null;
            try {
                String encodedText = URLEncoder.encode(text, "UTF-8");
                String urlStr = "https://api.mymemory.translated.net/get?q=" + encodedText + "&langpair=" + langPair;
                URL url = new URL(urlStr);

                HttpURLConnection connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);

                if (connection.getResponseCode() == HttpURLConnection.HTTP_OK) {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                    StringBuilder response = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        response.append(line);
                    }
                    reader.close();

                    JSONObject jsonObject = new JSONObject(response.toString());
                    JSONObject responseData = jsonObject.getJSONObject("responseData");
                    translatedResult = responseData.getString("translatedText");
                }
                connection.disconnect();
            } catch (Exception ignored) { }

            final String result = translatedResult;
            mainHandler.post(() -> {
                binding.btnTranslate.setEnabled(true);
                binding.progressBarTranslate.setVisibility(View.GONE);

                if (result != null && !result.isEmpty() && !result.equalsIgnoreCase("null")) {
                    binding.etTargetText.setText(result);
                } else {
                    Toast.makeText(TranslateActivity.this, "Network error. Please check your internet connection.", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    // ─── Voice, Speak & Clipboard Helpers ────────────────────────────────────────

    private void launchVoiceInput() {
        try {
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, isEnglishToHindi ? "en-US" : "hi-IN");
            voiceInputLauncher.launch(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Speech recognition is not available on this device.", Toast.LENGTH_SHORT).show();
        }
    }

    private void pasteClipboard() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null && clipboard.hasPrimaryClip() && clipboard.getPrimaryClip() != null && clipboard.getPrimaryClip().getItemCount() > 0) {
            CharSequence text = clipboard.getPrimaryClip().getItemAt(0).getText();
            if (text != null && text.length() > 0) {
                binding.etSourceText.setText(text);
                Toast.makeText(this, "Text pasted.", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Clipboard is empty.", Toast.LENGTH_SHORT).show();
            }
        } else {
            Toast.makeText(this, "Clipboard is empty.", Toast.LENGTH_SHORT).show();
        }
    }

    private void copyTranslation() {
        String translation = binding.etTargetText.getText().toString().trim();
        if (translation.isEmpty()) {
            Toast.makeText(this, "Nothing to copy.", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText("Translation", translation);
        if (clipboard != null) {
            clipboard.setPrimaryClip(clip);
            Toast.makeText(this, "Translation copied to clipboard.", Toast.LENGTH_SHORT).show();
        }
    }

    private void speakTranslation() {
        if (!ttsReady || tts == null) {
            Toast.makeText(this, "TTS is not ready.", Toast.LENGTH_SHORT).show();
            return;
        }

        String text = binding.etTargetText.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "Nothing to speak.", Toast.LENGTH_SHORT).show();
            return;
        }

        Locale targetLocale = isEnglishToHindi ? new Locale("hi", "IN") : new Locale("en", "US");
        tts.setLanguage(targetLocale);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "TRANSLATION_UTTERANCE");
    }

    private void shareTranslation() {
        String translation = binding.etTargetText.getText().toString().trim();
        if (translation.isEmpty()) {
            Toast.makeText(this, "Nothing to share.", Toast.LENGTH_SHORT).show();
            return;
        }

        Intent shareIntent = new Intent(Intent.ACTION_SEND);
        shareIntent.setType("text/plain");
        shareIntent.putExtra(Intent.EXTRA_TEXT, translation);
        startActivity(Intent.createChooser(shareIntent, "Share Translation"));
    }

    // ─── TextToSpeech.OnInitListener ────────────────────────────────────────────

    @Override
    public void onInit(int status) {
        ttsReady = (status == TextToSpeech.SUCCESS);
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
        executor.shutdown();
        super.onDestroy();
    }
}

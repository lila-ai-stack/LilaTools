package com.lilatools.app;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import com.lilatools.app.databinding.ActivityMainBinding;

public class MainActivity extends AppCompatActivity {

    private ActivityMainBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        setSupportActionBar(binding.toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle("LilaTools");
        }

        binding.cardOcr.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, OcrActivity.class)));

        binding.cardTts.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, TtsActivity.class)));

        binding.cardStt.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, SttActivity.class)));

        binding.cardQr.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, QrScannerActivity.class)));

        binding.cardVault.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, SecureVaultActivity.class)));

        binding.cardTranslate.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, TranslateActivity.class)));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        binding = null;
    }
}

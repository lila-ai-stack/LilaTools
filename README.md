# 🛠️ LilaTools

> **All-in-one personal Android utility app** designed for daily productivity: On-device OCR text extraction, Hindi-accent Text-to-Speech, Speech-to-Text recognition, CameraX QR & Barcode scanner, AES-encrypted Secure Vault, and Language Translator.

[![Platform](https://img.shields.io/badge/Platform-Android-green.svg)](https://developer.android.com/)
[![Language](https://img.shields.io/badge/Language-Java-orange.svg)](https://www.java.com/)
[![Min SDK](https://img.shields.io/badge/Min%20SDK-24-blue.svg)](https://developer.android.com/about/dashboards)
[![Target SDK](https://img.shields.io/badge/Target%20SDK-34-brightgreen.svg)](https://developer.android.com/about/versions/14)
[![License](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

---

## 🌟 Key Features

| Feature | Description | Core Technology |
|---|---|---|
| 📷 **Extract Text from Image (OCR)** | Instant on-device text recognition from camera snaps or gallery photos. Copy or share extracted text with one tap. | Google ML Kit Vision Text Recognition |
| 🔊 **Text to Speech (Hindi Accent)** | Convert written text to spoken audio with natural Hindi accents. Includes rate and pitch controls, preset quick-texts, and audio export. | Android `TextToSpeech` API |
| 🎙️ **Speech to Text** | Speak and watch your words transcribe in real time. Supports Hindi, English, and Marathi with live audio visualizer feedback. | Android `SpeechRecognizer` API |
| 📲 **QR & Barcode Scanner** | Ultra-fast scanner with CameraX preview, flashlight toggle, and instant URL detection to open links directly. | ML Kit Barcode Scanning + CameraX |
| 🔒 **Secure Vault** | Private, PIN-protected encrypted storage for photos, voice memos, documents, and credentials. | Encrypted SharedPreferences & Storage |
| 🌐 **Language Translator** | Quick multi-language text translation with clean copy-to-clipboard functionality. | Translation API integration |

---

## 📱 App Architecture & Screens

```
com.lilatools.app/
├── MainActivity.java             # Dashboard home with quick-access cards
├── OcrActivity.java              # ML Kit Image-to-Text extraction
├── TtsActivity.java              # Text-to-Speech with Hindi accent tuning
├── SttActivity.java              # Real-time microphone Speech-to-Text
├── QrScannerActivity.java        # CameraX live QR & barcode reader
├── SecureVaultActivity.java      # PIN-protected private storage vault
└── TranslateActivity.java        # Text translator
```

---

## 🚀 Getting Started

### Prerequisites
- **Android Studio** (Koala / Ladybug / 2026.x or newer)
- **JDK 17+ / Java 21 / Java 25**
- **Android SDK Platform 34** (Android 14)
- An Android device or emulator running **Android 7.0 (API 24)** or higher

### Build & Run
1. **Clone the repository:**
   ```bash
   git clone https://github.com/lila-ai-stack/LilaTools.git
   cd LilaTools
   ```

2. **Open in Android Studio:**
   - Select **Open** and choose the `LilaTools` directory.
   - Wait for Gradle to sync dependencies.

3. **Run via Command Line:**
   ```bash
   # Windows
   gradlew.bat assembleDebug

   # macOS / Linux
   ./gradlew assembleDebug
   ```

4. The compiled APK will be generated at:
   ```
   app/build/outputs/apk/debug/app-debug.apk
   ```

---

## 🔐 Permissions Overview

| Permission | Purpose |
|---|---|
| `android.permission.CAMERA` | Taking photos for OCR and live QR/barcode scanning. |
| `android.permission.RECORD_AUDIO` | Voice input for Speech-to-Text. |
| `android.permission.READ_MEDIA_IMAGES` | Selecting photos from gallery (Android 13+). |
| `android.permission.READ_EXTERNAL_STORAGE` | Gallery access on legacy Android versions (API ≤ 32). |

All permissions are requested **at runtime** with user-friendly explanations.

---

## 📦 Tech Stack & Dependencies

- **ViewBinding** for type-safe view interaction
- **Google ML Kit Text Recognition** (`com.google.mlkit:text-recognition:16.0.1`)
- **Google ML Kit Barcode Scanning** (`com.google.mlkit:barcode-scanning:17.3.0`)
- **Android Jetpack CameraX** (`androidx.camera:camera-core:1.3.4`, `camera-camera2`, `camera-lifecycle`, `camera-view`)
- **Material Components 3** (`com.google.android.material:material:1.12.0`)
- **Glide** for smooth image loading (`com.github.bumptech.glide:glide:4.16.0`)
- **ZXing Android Embedded** (`com.journeyapps:zxing-android-embedded:4.3.0`)

---

## 📄 License

This project is licensed under the **MIT License** — see the [LICENSE](LICENSE) file for details.

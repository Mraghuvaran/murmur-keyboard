<p align="center">
  <img src="store/feature-graphic-1024x500.png" alt="Murmur Keyboard — Private voice typing. On-device. Open source." width="100%">
</p>

# Murmur Keyboard

Source: https://github.com/Mraghuvaran/murmur-keyboard · [Latest Release](https://github.com/Mraghuvaran/murmur-keyboard/releases) · [Changelog](CHANGELOG.md)

Murmur is a free, open-source Android keyboard built around **TinyASR**, Telegram's
quantized on-device speech-recognition engine. Its default surface is a voice canvas:
hold to speak, watch live recognition, then release to insert text into any app.

## Design principles

- **Private by default:** recognition runs locally; no account, ads, analytics, or cloud transcription.
- **Democratic access:** free software, offline operation, downloadable multilingual models, and accessible controls.
- **User agency:** typed mode remains available, language packs are removable, and microphone access is explicit.
- **Focused interaction:** one large talk target, immediate visual feedback, and no engagement mechanics.

## Features

- Voice-first keyboard with a live waveform and recognition preview.
- Native QWERTY, numbers, symbols, emoji, Cyrillic, Greek, Hebrew, Arabic, Persian,
  Armenian, Georgian, Hindi, and Thai layouts.
- TinyASR streaming recognition with punctuation and full-context finishing.
- English/Russian/Ukrainian pack bundled; 38 total packs covering 81 language variants available for verified download.
- Haptics, optional number row, larger keys, and auto-capitalization.
- No transcript history: dictated text goes only into the active Android input field.

## Build

Requirements: JDK 17, Android SDK 36, NDK r28, CMake 3.22.1, Rust stable.

```powershell
.\gradlew.bat :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

To rebuild the native engine after changing TinyASR:

```powershell
.\scripts\build_native.ps1
```

The native source is pinned in `third_party/tinyasr` at commit
`39021c5372df3d311c9968583c60331e03ab097b`.

To build a release APK and Android App Bundle:

```powershell
.\gradlew.bat :app:assembleRelease :app:bundleRelease
```

Outputs are written to `app/build/outputs/apk/release/` and
`app/build/outputs/bundle/release/`. See [RELEASE_CHECKLIST.md](RELEASE_CHECKLIST.md)
for optional signing and Google Play submission steps.

## Install and enable

1. Install the APK.
2. Open Murmur and choose **Enable Murmur**.
3. Enable Murmur in Android's keyboard list, then choose it with **Choose Murmur**.
4. Allow microphone access when prompted.
5. Focus any text field, hold the voice panel, speak, and release.

## Validation

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat lintDebug
.\gradlew.bat connectedDebugAndroidTest
```

The instrumentation test loads the bundled model through JNI and runs a recognition
session on-device.

Release preparation documents:

- [Privacy policy](PRIVACY_POLICY.md)
- [Google Play Data Safety answers](DATA_SAFETY.md)
- [Store listing copy](PLAY_STORE.md)
- [Contributing](CONTRIBUTING.md)
- [Security reporting](SECURITY.md)

## Support

Murmur is free and open source. If it helps you, optional donations are welcome via UPI: `raghuvaranchowdary1@ybl`.

## Licenses and attribution

Murmur is distributed under GPL-3.0-or-later. TinyASR and its quantized models are
also GPL-3.0-or-later. See `LICENSE` and `THIRD_PARTY_NOTICES.md`.

- Engine and models: https://huggingface.co/TelegramMessenger/TinyASR
- Native engine: https://github.com/dkaraush/tinyasr
- Silero VAD: MIT
- Training corpus: YODAS v3, primarily CC BY 3.0

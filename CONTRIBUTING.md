# Contributing to Murmur Keyboard

Thanks for helping make private, on-device voice typing better.

## Ways to contribute

- Report keyboard, recognition, accessibility, or packaging bugs.
- Improve layouts, language coverage, translations, and documentation.
- Add focused tests for text editing and recognition behavior.
- Review privacy claims and release documentation.
- Improve the voice-first interaction without adding accounts, ads, or tracking.

## Development setup

Requirements: JDK 17, Android SDK 36, NDK r28, CMake 3.22.1, and Rust stable.

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat testDebugUnitTest
.\gradlew.bat connectedDebugAndroidTest
```

The prebuilt TinyASR static libraries are included for all supported ABIs. The
corresponding source is vendored in `third_party/tinyasr`. To rebuild the native
libraries after changing that source, run:

```powershell
.\scripts\build_native.ps1
```

## Pull requests

1. Open an issue before starting a large change.
2. Keep each pull request focused and describe the user-visible result.
3. Follow the existing Kotlin, Compose, and custom Android View conventions.
4. Add or update tests for behavior changes.
5. Do not include signing keys, credentials, local paths, model downloads, logs, or
   screenshots containing personal information.
6. Confirm `testDebugUnitTest` and `lintDebug` pass, and run instrumentation tests
   when changing the IME, JNI, model handling, or setup flow.

By submitting a contribution, you agree that it may be distributed under the
project's GPL-3.0-or-later license.

## Model catalog

The model catalog is generated from Hugging Face metadata:

```powershell
python scripts/generate_model_catalog.py
```

This updates `app/src/main/assets/models.json` with pack sizes and SHA-256
digests. Run it only when intentionally updating the model catalog, then verify
that the app can install and load a newly added pack.

## Privacy review

Changes involving audio, clipboard access, networking, storage, or permissions
must update `PRIVACY_POLICY.md` and `DATA_SAFETY.md` in the same pull request.

## Security issues

Do not open a public issue for a security vulnerability. Follow [SECURITY.md](SECURITY.md).

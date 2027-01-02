<p align="center">
  <img src="store/feature-graphic-1024x500.png" alt="Murmur Keyboard — Private voice typing. On-device. Open source." width="100%">
</p>

# Murmur Keyboard

Source: https://github.com/Mraghuvaran/murmur-keyboard · [Latest Release](https://github.com/Mraghuvaran/murmur-keyboard/releases) · [Changelog](CHANGELOG.md)

Murmur is a free, open-source Android keyboard built around **TinyASR**, the open-source
quantized on-device speech-recognition engine from
[`dkaraush/tinyasr`](https://github.com/dkaraush/tinyasr), whose model weights are
published by the TelegramMessenger organization on
[Hugging Face](https://huggingface.co/TelegramMessenger/TinyASR). Its default surface is
a voice canvas: hold to speak, watch live recognition, then release to insert text into
any app.

## Design principles

- **Private by default:** recognition runs locally; no account, ads, analytics, or cloud transcription.
- **Democratic access:** free software, offline operation, downloadable multilingual models, and accessible controls.
- **User agency:** typed mode remains available, language packs are removable, and microphone access is explicit.
- **Focused interaction:** one large talk target, immediate visual feedback, and no engagement mechanics.

## Features

- **Voice-first keyboard:** live symmetric-envelope waveform, recognition preview, and punctuation/capitalization powered by on-device **TinyASR v11** (the new English model embeds its punctuation and capitalization transformer, so dictated English arrives properly cased and punctuated).
- **Smart typing (36 KB offline model, English):** bundled `makes-sense/keyboard-36kb` character LM (35,856 params) adds inline ghost word-completion (space accepts, keep typing to replace), three lime next-letter hint dots, and backspace-undo autocorrect that learns your words into a local personal dictionary.
- **Full typed layouts:** QWERTY, numbers, symbols, emoji, Cyrillic, Greek, Hebrew, Arabic, Persian, Armenian, Georgian, Hindi, and Thai — with long-press alternate characters, press-preview bubble, double-tap Caps Lock, cursor slide on the spacebar, and configurable keyboard height (`Compact` / `Default` / `Tall`). The Samsung-inspired bottom row puts `!#1`, a globe language key, comma, space, period, the voice-canvas key, and Enter within reach; emoji lives in the circular toolbar. Typing feels tactile with **tap sounds** (soft synthesized clicks, per-key pitch, played on the media stream so your phone's system/media volume controls them) and **rainbow taps** (a bright hue that drifts while held and leaves a fading halo). Setup → *Make it yours* adds **Sound volume** (0–100%) and **Vibration strength** (0–100%) sliders next to the *Key sounds* and *Haptic feedback* switches: effective click level = phone media volume × Murmur slider, and vibration follows Android's Touch vibration setting × Murmur strength. Typing stays fluid because input commits immediately while the 36 KB model's hints, autocorrect precompute and word completion run off the main thread (debounced while you type fast), with eased key-press/preview animations and forgiving gap hit-testing. The ◉ voice-canvas key returns to voice only on a deliberate ~320 ms hold, so short taps near the spacebar are ignored, and the chosen typed/voice mode is persisted and restored whenever the input view is recreated (across fields and apps).
- **Offline multilingual packs:** the improved **English** model (`en.tzf.gz`, 33.7 MiB, TZF8/TinyASR v11, ~25% lower error rates than the old en-ru-uk English, punctuation + capitalization built in) is bundled; Russian, Ukrainian (`en-ru-uk`, 32 MiB) and 36 more packs are downloadable. 39 packs in total — the bundled pack plus 38 additional downloadable packs — covering 82 language entries across 77 distinct language codes, downloaded over HTTPS with SHA-256 verification. Localized UI in English, Russian, and Ukrainian.
- **Languages & About tabs:** Installed/Available filter, storage usage summary, download Retry, protected bundled pack, app version, GitHub link, privacy card, credits, and optional UPI support.
- **Accessibility & RTL:** TalkBack/switch-access virtual nodes for every drawn key, toolbar button, and voice control (with live Shift/Caps Lock and dictation state announcements), 48 dp touch targets, ≥3:1 idle waveform contrast, collapsible setup hero while the keyboard is open, and `supportsRtl` enabled.
- **Bundled typography:** Instrument Serif (display/headings) + Inter (UI/keys) with the serif wordmark launcher icon.
- **No transcript history:** dictated text goes only into the active Android input field.
- **Floating Murmur bubble (optional):** Setup → *Floating bubble* shows a draggable, always-on-top lime-rimmed orb. Tap to start/stop hands-free dictation, hold to talk while pressed, or drag to move (it snaps to the nearest edge). While recording it expands into a pill with a live waveform and transcript; when finished you can **Insert text** into the focused field, **Copy to clipboard**, or choose each time (default). Insertion uses Murmur's optional *Overlay typing* accessibility service; without it transcripts copy to the clipboard. The bubble runs in its own foreground service/process and reuses the keyboard's hardened dictation controller.

See the latest demo kit in [`store/demo/`](store/demo/) ([poster](store/demo/poster.png), [demo video](store/demo/murmur-demo-v1.0.3.mp4), and [post copy](store/demo/x-post.md)).

## Build

Requirements: JDK 17, Android SDK 36, NDK r28, CMake 3.22.1, and Rust 1.101 (pinned by
`rust-toolchain.toml`) for rebuilding the native engine.

```powershell
.\gradlew.bat :app:assembleDebug
```

The debug APK is universal (`arm64-v8a`, `armeabi-v7a`, `x86_64`) and is written to
`app/build/outputs/apk/debug/app-debug.apk`.

To rebuild the native engine after changing TinyASR:

```powershell
.\scripts\build_native.ps1
```

The vendored source is pinned in `third_party/tinyasr` at commit
`17d480f8b9fba8cce6e46d91e4c66a339df0e00a` (recorded machine-readably in
`third_party/tinyasr.UPSTREAM`), the rebuild uses the toolchain pinned in
`rust-toolchain.toml` and `cargo build --locked`, and the three checked-in archives
(`app/src/main/cpp/tinyasr/<abi>/libtinyasr.a`) are pinned by
`third_party/tinyasr/SHA256SUMS`:

```powershell
sha256sum -c third_party/tinyasr/SHA256SUMS   # run from the repository root
```

### Release builds and signing

Release builds **fail fast** when no signing configuration is present instead of silently
producing an unsigned, uninstallable APK. Signing comes from `local.properties`
(git-ignored) or the environment:

```properties
MURMUR_STORE_FILE=C:\secure\path\murmur-upload.jks
MURMUR_STORE_PASSWORD=...
MURMUR_KEY_ALIAS=upload
MURMUR_KEY_PASSWORD=...
```

```powershell
.\gradlew.bat :app:assembleRelease :app:bundleRelease            # signed; requires the values above
.\gradlew.bat :app:assembleRelease -PallowUnsignedRelease=true  # explicit local unsigned smoke build
```

- The release **APK is split per ABI** (`app/build/outputs/apk/release/app-<abi>-release.apk`
  for `arm64-v8a`, `armeabi-v7a`, `x86_64`; no universal APK). AAB delivery is unaffected:
  Play generates per-device splits from `app-release.aab`.
- The **debug APK stays universal**. The `splits` DSL is global, so ABI splits are enabled
  only when a release build is requested without a debug assemble/install task in the same
  invocation. Run `assembleDebug` and `assembleRelease` as separate invocations; override
  with `-PmurmurAbiSplits=true|false`.
- `-PallowUnsignedRelease=true` produces `app-<abi>-release-unsigned.apk`, which cannot be
  installed on a device or uploaded to Google Play. CI never uses it for release artifacts.
- Outputs are written to `app/build/outputs/apk/release/` and
  `app/build/outputs/bundle/release/`. See [RELEASE_CHECKLIST.md](RELEASE_CHECKLIST.md)
  for signing and Google Play submission steps.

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

The instrumentation tests load the bundled model through JNI and run a recognition session
on-device (`NativeEngineTest`), and check the first-run setup screen (`SetupUiTest`).

## Continuous integration

- **Android checks** ([.github/workflows/android.yml](.github/workflows/android.yml)) runs on
  pull requests and on pushes to `main`/`master` (not tags). It validates the Gradle wrapper,
  verifies the prebuilt native checksums, runs `testDebugUnitTest`, `lintDebug`,
  `assembleDebug`, and an unsigned R8 `assembleRelease` smoke build, and uploads the lint/test
  reports and R8 mapping. A separate emulator job runs `connectedDebugAndroidTest` on API 34
  (x86_64) but is **advisory** (`continue-on-error`) until it has a stable track record — a
  green workflow is not proof that instrumentation tests ran.
- **Release** ([.github/workflows/release.yml](.github/workflows/release.yml)) runs on `v*`
  tags. It checks that the tag matches `versionName`, refuses to continue unless the signing
  secrets exist (`MURMUR_KEYSTORE_BASE64`, `MURMUR_STORE_PASSWORD`, `MURMUR_KEY_ALIAS`,
  `MURMUR_KEY_PASSWORD`), builds signed per-ABI release APKs and the AAB, verifies every
  release APK with `apksigner verify --print-certs` and the bundle with `jarsigner -verify`,
  and publishes the APKs, AAB, R8 mapping, native debug symbols and `SHA256SUMS.txt` with
  release notes taken from the matching `CHANGELOG.md` section. Unsigned artifacts are never
  published.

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
Apache-2.0 (GPLv3-compatible). The bundled Silero VAD model is MIT-licensed and the
bundled autocorrect model is Apache-2.0. See `LICENSE` and `THIRD_PARTY_NOTICES.md`.

- Engine and models: https://huggingface.co/TelegramMessenger/TinyASR
- Native engine: https://github.com/dkaraush/tinyasr (vendored at `17d480f8b9fba8cce6e46d91e4c66a339df0e00a`; see `third_party/tinyasr.UPSTREAM` and `third_party/tinyasr/SHA256SUMS`)
- Smart typing / autocorrect model: `makes-sense/keyboard-36kb` (Apache-2.0, see `third_party/makes-sense/LICENSE`)
- Typography: Instrument Serif & Inter (SIL OFL-1.1)
- Silero VAD: MIT (see `third_party/silero-vad/LICENSE`)
- Training corpus: YODAS v3, primarily CC BY 3.0

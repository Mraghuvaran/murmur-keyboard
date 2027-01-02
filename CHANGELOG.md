# Changelog

All notable changes to Murmur Keyboard are documented in this file.

## [1.0.9] - 2027-01-02

### Highlights — TinyASR v11 and the new English model
- **Engine upgraded to TinyASR v11** (upstream `17d480f8b9fba8cce6e46d91e4c66a339df0e00a`). This adds the new **TZF8** model format with an embedded `.tpnc` punctuation and capitalization transformer (applied automatically before paragraphing), a new tinypar fix, language-code fixes, AVX2/AVX-512 faster kernels for Zapformer, and training robustness for echo, low volume, noise and background voices.
- **New English model bundled (`en.tzf.gz`, 33.7 MiB).** Upstream benchmarks show roughly **25% lower English error rates** than the old `en-ru-uk` English: FLEURS 7.51% → 5.80%, Common Voice 17 13.03% → 9.88%, LibriSpeech Other 8.03% → 5.42%, AMI 23.20% → 16.12%. Dictated English now arrives **capitalized and punctuated** by the model itself.
- **Smart model selection:** the app now resolves `en`, `en-US`, `en-GB` etc. to the new dedicated `en` pack (using its `en-US` variant as "English") whenever it is installed; `en-ru-uk` is only the fallback. The newer model is the bundled, protected pack (`BUNDLED_PACK_ID = "en"`), while `en-ru-uk` remains in the catalog as a ~32 MiB download for Russian and Ukrainian. Existing installs that already unpacked `en-ru-uk.tzf` keep it installed; new installs unpack `en.tzf.gz` on first launch.
- **Catalog now 39 packs / 82 language entries / 77 distinct codes** (upstream `en` pack added). The new model file is SHA-256 verified against `models.json` (`90099a89…4574`).
- **Native libraries rebuilt** for `arm64-v8a`, `armeabi-v7a` and `x86_64` from the new source with Rust 1.101.0; `third_party/tinyasr/SHA256SUMS` and `third_party/tinyasr.UPSTREAM` updated.
- **License correction:** upstream TinyASR (engine source and model files) is now **Apache-2.0** (it was GPL-3.0-or-later at the previous vendored commit). Murmur itself remains GPL-3.0-or-later; the app's bundled `LICENSE` is unchanged and `third_party/tinyasr/LICENSE` now carries the Apache-2.0 text. In-app Credits, README, THIRD_PARTY_NOTICES.md, RELEASE_CHECKLIST.md and `tinyasr.UPSTREAM` were updated to match.
- **Docs:** build requirements now pin Rust 1.101 (`rust-toolchain.toml`); pack counts, bundled-model description and license text updated in README, PLAY_STORE, DATA_SAFETY and RELEASE_CHECKLIST; `versionCode` 10 / `versionName` 1.0.9.

### Tests
- Added `ModelResolverTest` (5 tests) covering English preferring the new `en` pack, fallback to `en-ru-uk`, Russian/Ukrainian selection, exact vs base-language matching and uninstalled packs; `NativeEngineTest` now asserts engine version 11, loads the bundled `en` model and opens sessions with `en-US`. Suite is **80 unit tests**.

## [1.0.8] - 2027-01-02

### Highlights — Floating Murmur bubble
- **Dictate anywhere without opening the keyboard.** Setup → *Floating bubble* lets you show a small always-on-top Murmur orb. **Tap** it to start hands-free dictation and tap again to stop; **hold** it to record while your finger is down and release to finish; **drag** it to reposition, and it snaps to the nearest screen edge.
- **Pearl orb design.** A 64 dp deep-ink orb with a lime rim, a softly breathing halo and a three-bar murmur glyph. While recording it expands into a dark rounded pill showing a live waveform, your running transcript and a stop indicator; while finishing it shows a spinner. Colours follow the keyboard's ink/lime palette so the bubble feels like part of Murmur, not a bolted-on widget.
- **You choose where the text goes.** A three-way setting under *Floating bubble*: **Choose** (default — after you stop, a small prompt shows the transcript with *Insert text*, *Copy to clipboard* or *Discard*), **Insert text** (types straight into the focused field) or **Copy only** (quietly copies to the clipboard).
- **Text insertion without switching keyboards.** When Murmur's *Accessibility → Murmur overlay typing* service is enabled, the bubble types the transcript into the focused editable field of whatever app you are in via `ACTION_SET_TEXT`. Without it, the transcript is copied to the clipboard with a toast so nothing is ever lost. The service only inserts text when you finish a dictation; it does not read, store or share screen content.
- **Its own process and notification.** The bubble runs in a `:bubble` foreground service with a low-importance ongoing notification (**Hide** action) and a persistent mute-free microphone scope, so the keyboard IME and the dictation model stay independent. It reuses the keyboard's hardened `DictationController` (single inference thread, safe teardown, guaranteed mic release) and respects the Murmur haptics/vibration settings.

### Permissions & docs
- Added `SYSTEM_ALERT_WINDOW` (draw over other apps, user-granted from Settings), `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE` and `POST_NOTIFICATIONS` for the bubble. Privacy policy, Data Safety notes and the release checklist now describe the overlay and the accessibility text-insertion channel.
- `versionCode` 9 / `versionName` 1.0.8. (1.0.7 was an internal build whose bubble toggle crashed; 1.0.8 starts the bubble with `startForegroundService` instead of launching the service as an activity.)

### Tests
- Added `BubbleGestureTest` (7 tests) covering tap-to-toggle, hold-to-talk, drag-to-move and slop behaviour; suite now **75 unit tests**, lint clean.

## [1.0.6] - 2027-01-02

### Highlights
- **Typing is more fluid.** Key presses commit immediately while the 36 KB language model moves off the main thread: next-letter hints compute on a dedicated worker, while autocorrect precompute and ghost word-completion wait for a brief 55 ms pause and are dropped by generation/context checks if you keep typing. Autocorrect at space/punctuation uses the precomputed result (with a synchronous fallback for fast typists), the model is warmed up at startup instead of on the first key, touches slightly outside a key snap to the nearest key across the new wider gaps, and pressed keys now ease outward with a sliding preview pop instead of jumping. Rainbow ripples last 300 ms.
- **Sound volume is now yours to control — and follows system volume.** Setup → *Make it yours* adds a **Sound volume** slider (0–100%, default 40%) under *Key sounds*. Key clicks route to the media stream, so the phone's volume buttons/media volume control them and the Murmur slider scales them on top. Backspace repeats are quieter; zero volume or the *Key sounds* switch silences keys.
- **Vibration strength is now yours to control — and respects the system setting.** A **Vibration strength** slider (0–100%, default 60%) sits under *Haptic feedback*. Murmur drives `VibrationEffect` amplitude (and duration on devices without amplitude control), scales it with the slider, and suppresses typing vibration when Android's Touch vibration (`haptic_feedback_enabled`) setting is off. Sliders dim when their master switch is off.
- **First letter no longer ignores your Shift choice.** Auto-capitalize is now an auto-shift state owned by the keyboard: at a sentence start the Shift key lights up and letters show uppercase; **tapping Shift turns auto-shift off so the next letter stays lowercase** (turning Caps Lock off also gives lowercase), and after typing the keyboard returns to normal lowercase. Sentence starts are detected after `.`, `!`, `?` (even when followed by spaces) and newlines; the hard-coded uppercase override in the IME service is gone.
- **Permissions:** added the normal `VIBRATE` permission for custom haptic strength (no runtime prompt, no data access). Privacy policy, Data Safety notes and release checklist updated.
- Both sliders are localised in English, Russian and Ukrainian; values persist in settings and apply instantly to the open keyboard.

### Tests
- Added `KeyFeedbackLevelsTest` for the sound-gain and vibration-amplitude/duration mappings and `AutoCapsTest` for sentence-start detection; suite now **68 unit tests**, lint clean.

## [1.0.5] - 2027-01-02

### Highlights
- **Samsung-inspired typing keyboard.** The typed layout now uses soft charcoal-green keys with 12 dp rounded corners and wider 7 dp gaps, a circular icon toolbar, and a Samsung-style bottom row: `!#1`, globe, **comma**, wide spacebar, **period**, voice-canvas waveform, and Enter. Emoji moved from the bottom row into the toolbar (the old bottom-row language button is now the globe key), and the voice-canvas entry keeps its deliberate ~320 ms hold.
- **Tap sounds.** Every typed key now plays a soft, original synthesized click whose pitch varies across the keyboard — slightly deeper for space, lighter for backspace. A new Setup → *Key sounds* switch (default on) controls it. This works even when the system touch-sound setting is off and falls back to the system key click while the sample first loads.
- **Rainbow taps.** With Setup → *Rainbow taps* on (default), each press fills the key with a bright hue that drifts while you hold it and leaves a fading coloured halo/ripple behind; the key preview bubble matches the tap colour. The next letter, space, punctuation and Enter keys each get a different rainbow colour. Toggle off for the original lime press state.
- **Typing comfort details:** larger key labels (20.5 sp, large mode 23 sp), comma/period keys reachable directly from the letters page, globe icon on the language key, TalkBack descriptions for comma and period, and settings strings translated in English, Russian, and Ukrainian.

### Tests
- Added a layout test asserting the new bottom row (`!#1`, globe, comma, space, period, voice, Enter) and updated the unit suite to **62 tests**.

## [1.0.4] - 2027-01-01

### Fixes
- **Typed mode no longer drops back to the voice canvas.** Root cause: the keyboard service ran in a separate `:ime` process while settings lived in process-private `SharedPreferences`, so the main app's saves reset `typed_preferred` and the IME kept stale values. The IME now runs in the app process, and the persisted mode is applied whenever the input view is created or recreated.
- **Leaving typed mode is now deliberate:** the `◉` voice-canvas key next to the spacebar requires a short hold (~320 ms) to switch back to voice; a stray tap no longer flips the keyboard. Long-press haptic feedback is shown when haptics are on.
- **Dictation reliability:** all native recognizer calls for a dictation now run on one dedicated inference thread (`newSession → push… → finish → freeSession`), fed by a bounded queue, so `nativePush` can never race `nativeFinish`/`nativeFreeSession` and the capture thread never blocks on a decode.
- **The microphone can no longer stay hot:** capture releases the `AudioRecord` on every exit path, reports negative `AudioRecord.read` error codes instead of busy-spinning, and dictation is cancelled when the keyboard window is hidden, input ends, or the service is destroyed.
- **No more dead audio I/O:** the write-only WAV recording that was created and deleted for every dictation is gone from the capture path. Capture uses a 1-second ring buffer and a 6.4-second inference queue.
- **Model handles are reference-counted:** a language pack (or downloaded model) cannot be freed while a dictation session still references it.
- **View recreation mid-dictation** restores the dictation preview instead of leaving the keyboard in a stuck state.
- **Holding the mic before the model is ready** now shows a preparing state, waits for model initialization instead of reporting a missing language pack, and produces no false "Install this language pack" error on first run.
- **Uncaught errors no longer take down the keyboard:** coroutine failures are handled and logged, and `CancellationException` is no longer swallowed as a user-facing error.

### Added
- **Diagnostics tab action (About → Copy diagnostics):** logs errors and state transitions to Logcat and a bounded in-memory ring buffer, and copies a private diagnostic snapshot (app version, device, Android/ABI, recent errors — no text, audio, or voice data) to the clipboard.

### Build, release and repository
- **Release builds are never silently unsigned.** Gradle fails release tasks when no signing configuration is present (`-PallowUnsignedRelease=true` is required for an explicit local unsigned smoke build). The release workflow now requires the `MURMUR_KEYSTORE_BASE64` / `MURMUR_STORE_PASSWORD` / `MURMUR_KEY_ALIAS` / `MURMUR_KEY_PASSWORD` secrets, verifies the tag against `versionName`, runs `apksigner verify --print-certs` and `jarsigner -verify`, and refuses to publish any unsigned artifact.
- **Release artifacts:** sideload release APKs are split per ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`); the AAB stays universal for Play. The workflow also publishes `mapping.txt`, `native-debug-symbols.zip`, `SHA256SUMS.txt`, and derives release notes from this changelog.
- **CI (`Android checks`)** now runs on pull requests and pushes to `main`/`master`, validates the Gradle wrapper, verifies the prebuilt native checksums, runs unit tests, lint, a debug build and an R8 release smoke build, uploads reports, and adds an **advisory** emulator job for `connectedDebugAndroidTest`.
- **Supply chain:** Gradle wrapper distribution checksum pinned, Dependabot config for Gradle and GitHub Actions, the duplicated Compose BOM version consolidated.
- **Native provenance:** upstream TinyASR commit recorded in `third_party/tinyasr.UPSTREAM`, prebuilt archives covered by `third_party/tinyasr/SHA256SUMS`, `rust-toolchain.toml` pins Rust 1.85.0, and `scripts/build_native.ps1` builds with `--locked`.
- **Hygiene:** `.gitignore` covers expanded (un-gzipped) model assets; `.gitattributes` marks the remaining binary formats; the Silero VAD MIT license text is vendored at `third_party/silero-vad/LICENSE`.
- **Docs corrected:** version numbers, pack counts (38 packs total: bundled `en-ru-uk` + 37 additional downloadable, 81 language entries across 76 language codes), TinyASR attribution aligned with `THIRD_PARTY_NOTICES.md`, privacy policy notes the UPI-ID clipboard write, and Play submission placeholders replaced with the repository URLs.

### Tests
- Added JVM tests for the new dictation controller and capture pump (release before ready, release while finishing, cancel during finish, callback failures, ordering/overlap checks), `ModelHandles` ref-counting, `WavWriter`, and extended transcript-event coverage: **61 unit tests**.

## [1.0.3] - 2026-12-31

### Highlights
- **Smart typing from the 36 KB model:** inline ghost word-completion toward the listed word list (accept with space, keep typing to replace), next-letter key hints (three subtle lime dots from the model), and **backspace-undo autocorrect** — pressing backspace right after a correction restores what you typed and adds it to a personal dictionary so it is never "fixed" again. Toggle: Setup → *Word suggestions* / *Autocorrect*.
- **Accessibility:** the canvas keyboard now exposes TalkBack / switch-access virtual nodes for every key, toolbar button, and voice-canvas control; voice-canvas pills raised to 48 dp, language actions to 48 dp; idle waveform contrast raised to ≥3:1; the setup hero collapses while the keyboard is open so the functional voice panel is the single waveform on screen.
- **Languages & About rework:** single-column content-driven pack rows (no fixed heights or character-count layout jumps) with an Installed/Available filter, storage usage line, download error **Retry**, a **protected bundled pack** (no accidental Remove), and the Support/UPI card moved off Setup into a new **About** tab with app version, GitHub source link, privacy card, and full credits.
- **Localization groundwork & RTL:** every user-facing string now lives in `res/values/strings.xml` (ready for translation), and `android:supportsRtl` is enabled for right-to-left locales.
- **Brand:** new Instrument Serif wordmark launcher icon, refreshed `store/icon-512.png` and `store/feature-graphic-1024x500.png`.
- **Release automation:** a tag-triggered GitHub workflow (`.github/workflows/release.yml`) runs unit tests, lint, and all builds, then publishes the release artifacts with checksums.

## [1.0.2] - 2026-12-31

### Highlights
- **On-device autocorrect (English):** ported the 36 KB `makes-sense/keyboard-36kb` character-level model (35,856-param Llama, 5 layers, 43-symbol vocab, Apache-2.0) and its `fix_lm` rules to Kotlin. When a word boundary is typed (space, `. , ! ? ; :`, or Enter), an unlisted word is weighed against every listed word one edit away and retyped only when the model is at least 90% sure (e.g. `i think teh ` → `i think the `, `wrok ` → `work `). Runs fully offline with the bundled 36 KB weights and 15,041-word list; toggle in Setup → *Autocorrect*.
- **Keyboard proportions reworked for typing:** shorter 0.82× number row, full-width home row (wider `a`–`l` keys), 44 dp letter rows, 46 dp toolbar, balanced bottom-row weights (space ≈ 37%, wider Enter) and 5 dp gaps — the keyboard now takes ~35% of the screen instead of ~40%.
- **Typed mode is remembered across input sessions:** switching to typing with the `Type` pill keeps the typed keyboard for the next field/message instead of dropping back to the voice canvas; switching back with the waveform key restores voice. Persisted in settings.

### Fixes
- Fixed the keyboard resetting to the voice canvas after sending or focusing another field.

## [1.0.1] - 2026-12-31

### Highlights
- **Typed keyboard redesign** (original, Samsung-inspired layout): softer rounded key caps with wider 6 dp gaps, floating press-preview bubble above the pressed key, long-press alternate characters with slide-to-select (`q`→`1`, `e`→`3/é/è/ë`, `a`→`@/á/à/ä`, …) and tiny corner hints that advertise them, and a proper IME toolbar (`Hold for dictation` pill + Paste / Language / Settings / Hide buttons).
- **Caps lock:** double-tap Shift locks uppercase (solid lime Shift key + filled arrow); single-tap stays one-shot with a subtle LimeDark highlight.
- **Keyboard height control:** trimmed the default typed-keyboard height (smaller toolbar and 44 dp key rows) and added a `Keyboard height: Compact / Default / Tall` setting in Setup.
- **Spacebar** now shows the active language code instead of the word "space".
- **Brand typography pairing:** bundled **Instrument Serif** for display and headings (`murmur.`, `Say it. See it.`, page titles, card headings) and **Inter** for body, labels, buttons, and keyboard text, so the app no longer inherits the device's custom system font. Both are OFL-licensed and credited in `THIRD_PARTY_NOTICES.md`.
- **Linear Setup flow:** the primary action now follows the real prerequisites (`Enable Murmur → Choose Murmur → Allow microphone → Try voice typing`); the duplicate status-card button and the premature test field are gone.
- **Keyboard icon semantics:** the typed keyboard's voice-canvas key now shows a waveform glyph, reserving the mic glyph for hold-to-dictate.

### Fixes
- Fixed the voice-canvas/typed-keyboard mic glyph collision (both previously used a microphone icon for different actions).
- Replaced the ambiguous gear glyph in the keyboard toolbar with a sliders/settings icon.

## [1.0.0] - 2026-12-31

First public release of Murmur Keyboard.

### Highlights
- Voice-first Android keyboard powered by on-device **TinyASR** (zero cloud transcription, no account, ads, or analytics).
- Bundled English/Russian/Ukrainian pack with 38 total downloadable offline packs covering 81 language variants, verified with SHA-256 checksums.
- Custom voice canvas with live symmetric-envelope waveform, recognition preview, `Type` / language / `Paste` controls, and safe system navigation bar inset handling.
- Full typed keyboard with individual `1`–`0` number row, staggered home row, Shift uppercase/highlight, symbols pages (`123` / `#+=`), emoji grid, cursor slide on space bar, and crisp monochrome vector icons.
- Polished dark tonal UI across Setup (with instant keyboard-selection refresh and compact `Ready to dictate` summary), 2-column Languages grid (with smart full-width spans for long multi-language packs, search, clear, and empty states), and optional UPI Support card.
- Updated 7-bar rounded-capsule app icon (`ic_launcher_foreground.xml`, `store/logo.svg`, `store/icon-512.png`) and feature banner (`store/feature-graphic-1024x500.png`).

### Fixes
- Fixed number row rendering as a single `"1234567890"` key instead of 10 individual digit keys.
- Fixed pressed key text contrast and Shift uppercase visual feedback in `MurmurKeyboardView`.
- Fixed Samsung/Android 15+ gesture navigation keyboard-hide bar overlapping `Type`, `Paste`, and `space` controls.
- Fixed delayed Setup checklist refresh immediately after closing the Android IME picker dialog.
- Fixed secondary symbols page duplicate keys (`/` `©` `®` `™`).
- Fixed Android CI workflow failing on deprecated `sdkmanager` `tools` package.
- Removed unused `Context` reference in `KeyboardViewModel` (`StaticFieldLeak`) and migrated `KeyboardSettings` / `MainActivity` to AndroidX KTX helpers.

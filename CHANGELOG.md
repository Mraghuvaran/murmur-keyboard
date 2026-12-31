# Changelog

All notable changes to Murmur Keyboard are documented in this file.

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

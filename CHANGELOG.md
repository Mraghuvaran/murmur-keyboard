# Changelog

All notable changes to Murmur Keyboard are documented in this file.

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

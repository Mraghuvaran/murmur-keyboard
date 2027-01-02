# Store assets checklist

## Required for Google Play

- [x] `icon-512.png` — 512 × 512 PNG, no alpha, exported from the launcher icon.
- [x] `feature-graphic-1024x500.png` — 1024 × 500, no alpha, readable at small size.
- [x] `logo.svg` — scalable vector source matching the adaptive launcher icon.
- [x] At least two phone screenshots, each 1080 × 1920 or another accepted 9:16 size (four exist under `screenshots/`).
- [x] Privacy-policy URL: https://github.com/Mraghuvaran/murmur-keyboard/blob/main/PRIVACY_POLICY.md
- [x] Support / contact channel: https://github.com/Mraghuvaran/murmur-keyboard/issues — no support email is published; see the `TODO(play-listing)` note in `PLAY_STORE.md` if Play Console requires one.
- [x] Public source repository URL: https://github.com/Mraghuvaran/murmur-keyboard

## Current screenshots

`screenshots/01-voice-keyboard.png`, `screenshots/02-typed-keyboard.png`,
`screenshots/03-setup.png`, and `screenshots/04-languages.png` are captured from
the Android emulator. Before publication:

- [ ] Confirm the images match the release build.
- [ ] Remove any notification, account, clipboard, or personal text.
- [ ] Capture the final setup and Languages screens on the release build.
- [ ] Add concise Play screenshot captions only if they remain readable.

## Icon export

The source icon is defined by:

- `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`
- `app/src/main/res/drawable/ic_launcher_foreground.xml`
- `app/src/main/res/drawable/ic_launcher_background.xml`

Export the same visual identity to a 512 × 512 PNG for Play Console. Do not upload
the Android adaptive-icon XML directly.

## Feature graphic copy

Recommended text:

> **Murmur Keyboard**
> Private voice typing. On-device. Open source.

Use the ink (`#0B100D`) and lime (`#C8F57A`) brand colors with ample contrast.

# Murmur Keyboard v1.0.3 — X/Twitter post kit

## Files
- `murmur-demo-v1.0.3.mp4` — 1080×2340, ~21 s, H.264, no audio (safe for autoplay). Upload as the post video.
- `poster.png` — matching 1080×2340 poster frame (use as cover/thumbnail, or for a still post).
- `../icon-512.png`, `../feature-graphic-1024x500.png` — brand stills for extra posts.

## Main post (single, ~270 chars)
I built murmur — a free, open-source Android keyboard that runs 100% on-device.

🎙 Hold to speak (offline TinyASR)
⌨ Ghost-completing smart typing
🧠 36 KB autocorrect model
🌍 81 language variants
☁️ No cloud, no account, no ads

v1.0.3:
https://github.com/Mraghuvaran/murmur-keyboard

## Thread replies (optional)
2/ The voice canvas: hold anywhere on the panel, speak, release — formatting and punctuation handled by the on-device TinyASR model. Nothing leaves your phone.

3/ The typed keyboard runs a 35,856-parameter character LM in 36 KB: it finishes words ("tomo" → "tomorrow"), hints the three most likely next keys, and fixes typos at space when it's ≥90% sure — press backspace to undo a fix, and murmur learns your word.

4/ Typography is a bundled Instrument Serif + Inter pairing, dark "ink + lime" palette, and the launcher icon is the serif wordmark. Built with Kotlin/Compose; smart typing uses Apache-2.0 makes-sense/keyboard-36kb and on-device speech uses Apache-2.0 TinyASR.

5/ GPL-3.0, no analytics, no tracking — audit or build it yourself:
https://github.com/Mraghuvaran/murmur-keyboard/releases/tag/v1.0.3

## Alt text (for accessibility)
Vertical demo video on a dark ink background with lime accents. It opens with the serif "murmur." wordmark, the line "Private voice typing. On-device. Open source." and a badge "36 KB autocorrect · 81 language variants · zero cloud". It then shows the app's setup screen with the voice keyboard open ("Hold the voice panel — TinyASR transcribes on-device, no cloud"), the typed keyboard with the field reading "See you tomorrow" (the "rrow" completion underlined) and lime hint dots on the next-letter keys, the Languages list with an Installed/About tab, and ends with "Available now — v1.0.3 · github.com/Mraghuvaran/murmur-keyboard".

## Hashtags (optional, put in a reply so the main post stays clean)
#Android #OpenSource #OnDeviceAI #Privacy #Kotlin

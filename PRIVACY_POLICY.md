# Privacy policy

**Effective date:** January 1, 2027

**App:** Murmur Keyboard (`app.murmur.voice`)

## Summary

Murmur Keyboard recognizes speech on your device. It does not require an account,
show ads, include analytics, or send audio or transcripts to a server.

## Information the app accesses

### Microphone audio

Murmur accesses your microphone only after you grant Android's microphone
permission and only while you hold the voice input surface. Audio is processed
locally by the TinyASR speech-recognition engine.

While dictation is active, audio is temporarily written to a WAV file in Murmur's
private app cache so the engine can finish processing the utterance. That file is
deleted after recognition finishes, is cancelled, or encounters an error. Android
or the operating system may independently retain crash dumps or diagnostics.

The resulting text is committed only to the Android input field you are using.
Murmur does not keep a transcript history.

### Clipboard

Murmur reads the clipboard only when you tap **Paste**. Clipboard contents are
inserted into the active input field and are not stored by Murmur.

Murmur writes to the clipboard only when you tap **Copy UPI ID** in the About
tab. That writes the app's own donation ID (`raghuvaranchowdary1@ybl`) to the
clipboard; it never copies your text or any other app's clipboard contents, and
nothing about the clipboard is stored or transmitted.

### App settings

Murmur stores keyboard preferences and your selected language in private Android
app preferences. These settings are not sent to us.

### Downloaded language models

Murmur downloads optional language packs over HTTPS from
`huggingface.co/TelegramMessenger/TinyASR`. Each download is checked against the
SHA-256 digest published in the app's model catalog before installation.

Downloaded models are stored in private app storage. You can remove them in the
Languages screen or by uninstalling the app.

As with any internet connection, Hugging Face and your network provider may
process standard request information such as your IP address, browser/app user
agent, and request time. Murmur does not add account identifiers, audio, or
transcripts to these requests.

## Data sharing and sale

Murmur does not sell personal data, share app-collected data for advertising, or
use third-party analytics. The app has no advertising or tracking SDKs.

## Permissions

- **Microphone:** required only for on-device voice typing.
- **Vibration:** used only for optional tactile feedback on keys and dictation controls; no sensor or vibration data is collected.
- **Display over other apps (`SYSTEM_ALERT_WINDOW`):** optional; used only to draw the floating Murmur dictation bubble on top of other apps when you switch it on in Setup. It does not read screen content.
- **Accessibility (`Murmur overlay typing`):** optional and off by default. Used only to insert your finished bubble dictation into the field you are focused on. Murmur does not read, log, store or share screen content, and inserts text only when you stop a bubble recording. Without it, transcripts are copied to the clipboard instead.
- **Notifications (`POST_NOTIFICATIONS`):** optional; used for the low-importance ongoing notification that keeps the floating bubble visible and lets you hide it.
- **Internet:** required only to download optional language packs.

Typed mode does not require microphone access. You can revoke microphone access
at any time in Android settings.

## Children

Murmur is not designed specifically for children and does not knowingly collect
personal information from children.

## Retention and deletion

- Temporary dictation audio is deleted when recognition ends or is cancelled.
- No transcript history is retained.
- Language packs remain until you remove them or uninstall the app.
- App preferences remain until you clear app data or uninstall the app.

## Security

Murmur uses Android's private app storage and HTTPS for downloads. No method of
storage or transmission is perfectly secure. Report security issues using the
process in [SECURITY.md](SECURITY.md).

## Changes

We will update this policy when the app's data practices change. The effective
date above identifies this version.

## Contact

Use the GitHub repository's issue tracker for non-sensitive privacy and support
questions: https://github.com/Mraghuvaran/murmur-keyboard/issues. Do not post
personal data in public issues. For sensitive reports, use GitHub's private
vulnerability reporting:
https://github.com/Mraghuvaran/murmur-keyboard/security/advisories/new

No dedicated support email address is published yet. If the maintainer adds a
monitored address, it will be listed here (and in the Play listing) together with
the other contact channels above.

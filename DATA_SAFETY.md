# Google Play Data Safety answers

These answers describe Murmur Keyboard version 1.0.9 (`app.murmur.voice`).
Re-check them whenever data handling changes or a dependency is added.

## Summary answers

| Data Safety question | Answer |
| --- | --- |
| Does your app collect or share any of the required user data types? | **No** |
| Is all of the user data collected by your app encrypted in transit? | **Yes**, for optional HTTPS model downloads; no app-collected user data is transmitted |
| Do you provide a way for users to request that their data be deleted? | **No account data is collected**; users can remove language packs, revoke permissions, clear app data, or uninstall |

## Data types

| Data type | Collected | Shared | Processed ephemerally | Notes |
| --- | --- | --- | --- | --- |
| Microphone audio | No | No | Yes | Processed locally and temporarily cached during dictation; never uploaded |
| Voice recordings or transcripts | No | No | Yes | No transcript history; text goes directly to the active input field |
| Clipboard contents | No | No | Yes | Read only when the user taps **Paste**, then inserted into the active field. Murmur writes to the clipboard only when the user taps **Copy UPI ID** in the About tab; that copies the app's own donation ID, not user data. |
| App preferences | No | No | No | Stored locally in private app preferences |
| Language-pack choice | No | No | No | Stored locally |
| IP address / network request metadata | No app collection | No app sharing | Yes | Optional model downloads are ordinary HTTPS requests to Hugging Face |

## Permissions declaration

### Microphone

**Feature:** on-device voice typing.

**User benefit:** converts speech to text without sending audio to a server.

**In-app disclosure and consent:** the Setup screen labels microphone access as
"Allow microphone for voice typing" and the system permission prompt is shown
before access is granted. The microphone is used only while the user holds the
voice surface.

### Internet

**Feature:** optional language-pack downloads.

**User benefit:** enables additional offline recognition languages.

Murmur does not require a network connection for recognition after the selected
language pack is installed.

### Vibration

**Feature:** optional haptic feedback for typed keys and dictation controls.

**User benefit:** tactile confirmation whose strength is set by Murmur's
Vibration strength slider and by the phone's Touch vibration setting.

**Data access:** none. `VIBRATE` is a normal Android permission with no runtime
prompt, and Murmur does not read or transmit sensor or vibration data.

### Display over other apps and notifications

**Feature:** optional floating Murmur bubble for dictating into any app.

**User benefit:** hold or tap a small on-screen orb to dictate without switching keyboards.

**Data access:** none beyond what the bubble displays. The overlay permission only draws the
bubble; the notification is the ongoing "bubble is on" control. Neither collects or transmits
data.

### Accessibility (`Murmur overlay typing`)

**Feature:** optional text insertion for the floating bubble.

**User benefit:** puts the finished transcript into the focused field of whichever app is open.

**Data access:** the accessibility service can see the focused editable field so it can perform
`ACTION_SET_TEXT`. Murmur processes that information only at the moment you stop a bubble
recording, does not store or log screen content, does not share it, and exposes no general
automation actions to other apps. If the service is off, the bubble copies text to the clipboard
instead.

## Privacy policy

Publish `PRIVACY_POLICY.md` at a stable public HTTPS URL and enter that URL in
Google Play Console. The policy must contain a monitored support contact before
submission.

## Review checklist

- [ ] Confirm no analytics, advertising, or crash-reporting SDK has been added.
- [ ] Confirm audio is still processed only on-device.
- [ ] Confirm temporary WAV files are deleted after recognition or cancellation.
- [ ] Confirm clipboard writes remain limited to the app's own donation UPI ID on an explicit Copy action (currently in the About tab) and stay disclosed in `PRIVACY_POLICY.md`.
- [ ] Confirm any new SDK or network endpoint is reflected in this document.
- [ ] Confirm the published privacy-policy URL is reachable without a login.

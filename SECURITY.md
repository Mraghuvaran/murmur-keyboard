# Security policy

## Reporting a vulnerability

Please do not report security vulnerabilities in a public issue or pull request.
Use GitHub's private vulnerability reporting:
https://github.com/Mraghuvaran/murmur-keyboard/security/advisories/new

Include:

- Murmur version and Android version.
- Device model and ABI.
- Steps to reproduce.
- Expected and actual behavior.
- Whether the issue affects audio, transcripts, clipboard contents, permissions,
  storage, network requests, or release signing.

Do not include microphone recordings, passwords, keystores, tokens, or personal
text in a report. Use synthetic data and redact logs.

## Supported versions

Security fixes target the latest released version. Older releases should be
updated to the latest release rather than patched locally.

## Scope

Murmur's security boundary includes:

- On-device audio handling and temporary cache-file deletion.
- JNI lifecycle and native memory ownership.
- Clipboard access after an explicit Paste action.
- HTTPS language-pack downloads and SHA-256 integrity verification.
- Release signing and source-distribution practices, including the tag-triggered release
  workflow. Signing credentials (`MURMUR_KEYSTORE_BASE64`, `MURMUR_STORE_PASSWORD`,
  `MURMUR_KEY_ALIAS`, `MURMUR_KEY_PASSWORD`) belong only in GitHub repository secrets
  (or an untracked `local.properties` locally); the workflow refuses to publish unsigned
  artifacts, verifies release APKs with `apksigner`, and never logs secret values.
- The pinned native engine source (`third_party/tinyasr.UPSTREAM`) and the checked-in
  prebuilt archives (`third_party/tinyasr/SHA256SUMS`) verified by CI.

Google Play, Hugging Face, Android, and device vendors have their own security
policies and are outside this project's control.

## Response

Maintainers should acknowledge a valid report, investigate its impact, and
coordinate a fix and disclosure with the reporter. Public disclosure should wait
until affected users have a reasonable opportunity to update.

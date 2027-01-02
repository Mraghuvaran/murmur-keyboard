# Release checklist

## 1. Source and license

- [ ] Publish the complete source under GPL-3.0-or-later (the app's own code; TinyASR is Apache-2.0 and GPLv3-compatible).
- [ ] Keep `third_party/tinyasr` at the commit recorded in `third_party/tinyasr.UPSTREAM` (`17d480f8b9fba8cce6e46d91e4c66a339df0e00a`, TinyASR v11, Apache-2.0).
- [ ] Verify the prebuilt archives against `third_party/tinyasr/SHA256SUMS` (`sha256sum -c third_party/tinyasr/SHA256SUMS` from the repository root).
- [ ] Include the native build scripts (`scripts/build_native.ps1`, `scripts/copy_native.ps1`), the pinned Rust toolchain (`rust-toolchain.toml`) and the vendored TinyASR license.
- [ ] Include the model source URL and third-party attribution, and keep the Silero VAD MIT text vendored at `third_party/silero-vad/LICENSE`.
- [ ] Confirm the public repository has an issue tracker and a monitored security contact.
- [ ] Confirm `PRIVACY_POLICY.md` is reachable at a public HTTPS URL and has a monitored contact channel.

## 2. Versioning

Current values in `app/build.gradle.kts`:

- `applicationId`: `app.murmur.voice`
- `versionCode`: `10`
- `versionName`: `1.0.9`

Increase `versionCode` for every Google Play upload, bump `versionName`, add the matching
`CHANGELOG.md` section, then tag the release `v<versionName>`. The Release workflow refuses
to publish when the tag and `versionName` disagree. Keep the application ID stable after the
first release.

## 3. Build and test

```powershell
.\gradlew.bat clean testDebugUnitTest
.\gradlew.bat lintDebug
.\gradlew.bat connectedDebugAndroidTest
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:assembleRelease :app:bundleRelease
```

Release tasks require a signing configuration (section 4) and **fail fast** without one.
For an explicitly unsigned local smoke build (R8 + ABI splits, never published) pass
`-PallowUnsignedRelease=true`:

```powershell
.\gradlew.bat :app:assembleRelease -PallowUnsignedRelease=true
```

Use an emulator for the full instrumentation suite and repeat a smoke test on a physical
device. Test typed input, dictation, microphone denial, airplane-mode recognition, language
switching, and model removal.

CI's `Android checks` workflow runs `testDebugUnitTest`, `lintDebug`, `assembleDebug` and an
unsigned R8 `assembleRelease` smoke build on every pull request and on pushes to
`main`/`master`. Its emulator job runs `connectedDebugAndroidTest`, but that job is
**advisory** (`continue-on-error`) until it has a stable track record, so it does not
replace the manual instrumentation run above.

Expected outputs:

- `app/build/outputs/apk/debug/app-debug.apk` — universal, debug-signed (`app.murmur.voice.debug`).
- `app/build/outputs/apk/release/app-<abi>-release.apk` — one signed APK per ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`); ABI splits are active by default for a release-only build, and no universal release APK is produced.
- With `-PallowUnsignedRelease=true`: `app/build/outputs/apk/release/app-<abi>-release-unsigned.apk` — contains `unsigned` in the name on purpose; not installable and never published.
- `app/build/outputs/bundle/release/app-release.aab` — signed bundle carrying all three ABIs.

Run `assembleDebug` and `assembleRelease` as separate Gradle invocations: ABI splits are
enabled only when a release build is requested without a debug assemble/install task, which
keeps the debug APK universal for emulator tests. Override with `-PmurmurAbiSplits=true|false`.

## 4. Release signing

Play App Signing is recommended. Keep the upload keystore and its credentials in secure
storage; never commit them or include them in screenshots.

Create a keystore interactively with `keytool` if one does not already exist. Then provide
these values through `local.properties` (already ignored by Git) or environment variables:

```properties
MURMUR_STORE_FILE=C:\secure\path\murmur-upload.jks
MURMUR_STORE_PASSWORD=...
MURMUR_KEY_ALIAS=upload
MURMUR_KEY_PASSWORD=...
```

The Gradle release signing config is created only when `MURMUR_STORE_FILE` is set. Release
tasks fail when no keystore is configured unless `-PallowUnsignedRelease=true` is passed;
there is no silent fallback to an unsigned APK.

### CI signing secrets

The tag-triggered `Release` workflow signs in CI from four repository secrets:

| Secret | Contents |
| --- | --- |
| `MURMUR_KEYSTORE_BASE64` | Base64 of the upload keystore file (e.g. `base64 -w0 murmur-upload.jks`) |
| `MURMUR_STORE_PASSWORD` | Keystore password |
| `MURMUR_KEY_ALIAS` | Key alias, e.g. `upload` |
| `MURMUR_KEY_PASSWORD` | Key password |

The workflow decodes the keystore into `$RUNNER_TEMP`, exports the `MURMUR_*` values for
Gradle, fails early with a clear message when a secret is missing, and refuses to publish
any unsigned artifact.

Back up the keystore, passwords, and recovery information. Losing the upload key or account
access can prevent future updates.

## 5. Artifact verification

- [ ] Confirm the tag matches `versionName` in `app/build.gradle.kts` (checked by CI).
- [ ] Confirm the AAB contains all three ABIs: `arm64-v8a`, `armeabi-v7a`, `x86_64` (checked by CI).
- [ ] Confirm the AAB includes `models.json` with 39 packs and 82 language entries (verify locally; CI does not assert catalog counts), and that the bundled `en.tzf.gz` matches its `models.json` SHA-256.
- [ ] Confirm the APK/AAB declares `RECORD_AUDIO`, `VIBRATE`, `INTERNET`, `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE` and `POST_NOTIFICATIONS`, plus AndroidX's generated signature-level receiver permission.
- [ ] Confirm every release APK passes `apksigner verify --print-certs` and the bundle passes `jarsigner -verify` (checked by CI).
- [ ] Install a signed release APK and repeat voice and typed input tests.
- [ ] Test with the network disabled after installation.
- [ ] Confirm no debug service, test package, or diagnostic logging is enabled.
- [ ] Record the SHA-256 checksums of the uploaded assets (`SHA256SUMS.txt`), and upload the R8 `mapping.txt` plus native debug symbols for crash deobfuscation.

## 6. Play Console

- [ ] Create the app with application ID `app.murmur.voice`.
- [ ] Complete app access, ads, content rating, target audience, and Data Safety declarations.
- [ ] Upload the privacy-policy URL (`https://github.com/Mraghuvaran/murmur-keyboard/blob/main/PRIVACY_POLICY.md`) and the support channel (`https://github.com/Mraghuvaran/murmur-keyboard/issues`).
- [ ] Add the icon, feature graphic, and phone screenshots.
- [ ] Select a release track and complete staged rollout settings.
- [ ] Review the Play pre-launch report and policy warnings.
- [ ] Submit only after explicit maintainer authorization.

## 7. Post-release

- [ ] Monitor crash reports and support email.
- [ ] Verify the public source archive matches the released tag.
- [ ] Publish release notes and the AAB checksum (the Release workflow publishes `SHA256SUMS.txt`).
- [ ] Roll back or halt a staged rollout if a critical issue appears.

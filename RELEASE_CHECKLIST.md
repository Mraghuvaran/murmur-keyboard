# Release checklist

## 1. Source and license

- [ ] Publish the complete source under GPL-3.0-or-later.
- [ ] Keep `third_party/tinyasr` at the documented upstream commit.
- [ ] Include native build scripts and the vendored TinyASR license.
- [ ] Include the model source URL and third-party attribution.
- [ ] Confirm the public repository has an issue tracker and a monitored security contact.
- [ ] Confirm `PRIVACY_POLICY.md` has a real support contact and public HTTPS URL.

## 2. Versioning

Current values in `app/build.gradle.kts`:

- `applicationId`: `app.murmur.voice`
- `versionCode`: `1`
- `versionName`: `1.0.0`

Increase `versionCode` for every Google Play upload. Keep the application ID
stable after the first release.

## 3. Build and test

```powershell
.\gradlew.bat clean testDebugUnitTest
.\gradlew.bat connectedDebugAndroidTest
.\gradlew.bat lintDebug
.\gradlew.bat :app:assembleRelease :app:bundleRelease
```

Use an emulator for the full instrumentation suite and repeat a smoke test on a
physical device. Test typed input, dictation, microphone denial, airplane-mode
recognition, language switching, and model removal.

Expected outputs:

- `app/build/outputs/apk/release/app-release-unsigned.apk` (or `app-release.apk` when signed)
- `app/build/outputs/bundle/release/app-release.aab`

Without signing properties, the release artifacts are unsigned and cannot be
uploaded to Google Play.

## 4. Optional release signing

Play App Signing is recommended. Keep the upload keystore and its credentials in
secure storage; never commit them or include them in screenshots.

Create a keystore interactively with `keytool` if one does not already exist. Then
provide these values through `local.properties` (already ignored by Git) or
environment variables:

```properties
MURMUR_STORE_FILE=C:\secure\path\murmur-upload.jks
MURMUR_STORE_PASSWORD=...
MURMUR_KEY_ALIAS=upload
MURMUR_KEY_PASSWORD=...
```

The Gradle release signing config is enabled only when `MURMUR_STORE_FILE` is set.
In CI, inject the same values as encrypted secrets.

Back up the keystore, passwords, and recovery information. Losing the upload key
or account access can prevent future updates.

## 5. Artifact verification

- [ ] Confirm the AAB contains all three ABIs: `arm64-v8a`, `armeabi-v7a`, `x86_64`.
- [ ] Confirm the AAB includes `models.json` with 38 packs and 81 language entries.
- [ ] Confirm the APK/AAB declares only `RECORD_AUDIO` and `INTERNET`, plus AndroidX's generated signature-level receiver permission.
- [ ] Install the signed release build and repeat voice and typed input tests.
- [ ] Test with the network disabled after installation.
- [ ] Confirm no debug service, test package, or diagnostic logging is enabled.
- [ ] Record the SHA-256 checksum of the uploaded AAB.

## 6. Play Console

- [ ] Create the app with application ID `app.murmur.voice`.
- [ ] Complete app access, ads, content rating, target audience, and Data Safety declarations.
- [ ] Upload the privacy-policy URL and support contact.
- [ ] Add the icon, feature graphic, and phone screenshots.
- [ ] Select a release track and complete staged rollout settings.
- [ ] Review the Play pre-launch report and policy warnings.
- [ ] Submit only after explicit maintainer authorization.

## 7. Post-release

- [ ] Monitor crash reports and support email.
- [ ] Verify the public source archive matches the released tag.
- [ ] Publish release notes and the AAB checksum.
- [ ] Roll back or halt a staged rollout if a critical issue appears.

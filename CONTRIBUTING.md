# Contributing to KhataSnap

Thanks for helping improve KhataSnap. Bug reports, focused fixes, tests, and documentation improvements are all welcome.

Please keep financial data and payment QR codes private when filing an issue or sharing screenshots. Use synthetic data and redact personal details.

## Development setup

Install:

- JDK 17
- Android SDK Platform 36, Build Tools 35.0.0 or newer, NDK 27.1.12297006, and CMake 3.22.1
- Rust 1.93.1 with the `aarch64-linux-android` and `x86_64-linux-android` targets (`rust-toolchain.toml` records the version; rustup installs it when you run Cargo)
- Git

Point Gradle at your Android SDK with `ANDROID_HOME` or a local `local.properties` file containing `sdk.dir=/path/to/Android/Sdk`.

```sh
git clone https://github.com/<your-username>/KhataSnap.git
cd KhataSnap
./tools/fetch-model.sh
bash tools/fetch-smart-model.sh
./gradlew :app:assembleManualDebug :app:assembleVoiceDebug :app:assembleSmartDebug \
  :app:testManualDebugUnitTest :app:testVoiceDebugUnitTest :app:testSmartDebugUnitTest \
  :app:lintManualDebug :app:lintVoiceDebug :app:lintSmartDebug
```

`./tools/fetch-model.sh` downloads the checksum-verified speech models for Voice and Smart. Build Smart with `bash tools/fetch-smart-model.sh` followed by `./gradlew :app:assembleSmartDebug :app:testSmartDebugUnitTest :app:lintSmartDebug`. Model files are not stored in Git. Find APKs under `app/build/outputs/apk/<edition>/debug/`.

## Project constraints

KhataSnap is an offline, privacy-first ledger. Please preserve these properties:

- **Offline ledger.** The GitHub release updater uses the network to fetch release metadata and APKs. Keep ledger and speech data inside Android app storage and keep analytics, ads, crash reporting, and remote sync out of the app.
- **Minimal permissions.** Voice and Smart request `RECORD_AUDIO`. Release builds declare networking and package installer permissions for updates and ask for notification permission when users enable update alerts. Discuss any new permission in an issue before opening a pull request.
- **Private by default.** Do not store microphone recordings, upload ledgers, or commit QR images, databases, keystores, or signing credentials.
- **Money is exact.** Store amounts as integer paisa. Use Nepal time (`Asia/Kathmandu`) for dates and months, and keep the UI in English.
- **Voice works offline.** Speech recognition runs on-device using the bundled models and local feedback tables.
- **QR sharing is narrow.** Share saved PNG files through the existing `FileProvider` grant and temporary read permission. Keep the fullscreen QR image on a white scanning surface with maximum screen brightness; its header and controls follow the app theme. Removing or cancelling a share must not require granting persistent access.
- **Platform support.** Android 8.0+ (API 26), `arm64-v8a` and `x86_64`, Java 17, compile SDK 36, target SDK 35.

Avoid new dependencies unless they are necessary and license-compatible. The app is intentionally small and uses Android framework APIs, AndroidX Core, WorkManager for scheduled update checks, and ZXing.

## Code style

- Match the existing Java style: four-space indentation, braces on the same line, descriptive names, and concise comments only where behavior is not obvious.
- Build screens programmatically using the existing helpers (`text`, `action`, `iconButton`, `panel`, `shape`, `tappable`) and the `Appearance.Palette` colors so Light and AMOLED Dark themes stay consistent. System resolves to one of those themes using Android's night-mode configuration. The fullscreen QR scanning surface is deliberately white for scan contrast.
- Give icon-only controls a content description and keep touch targets at least 48 dp where practical.
- Keep user-facing text plain and actionable. If you add strings that should be translated later, place them in resources; existing one-off UI strings live inline in the current style.
- Keep changes focused. Do not reformat unrelated code.

## Testing

Run the same checks as CI before opening a pull request:

```sh
./gradlew :app:assembleManualDebug :app:assembleVoiceDebug :app:assembleSmartDebug \
  :app:testManualDebugUnitTest :app:testVoiceDebugUnitTest :app:testSmartDebugUnitTest \
  :app:lintManualDebug :app:lintVoiceDebug :app:lintSmartDebug
```

For a one-off local LLM verification, run the 30-prompt LFM3 regression evaluation and the additional varied-payment cases with the exact native parser used by the app. These are opt-in checks, not CI or release gates. Fetch the models and build the host runner with CMake and a host C++17 compiler:

```sh
cmake -S app/src/main/cpp -B build/smart-host -DCMAKE_BUILD_TYPE=Release \
  -DKHATASNAP_VOICE=OFF -DKHATASNAP_SMART=ON
cmake --build build/smart-host --parallel
KHATASNAP_SMART_TEST_RUNNER="$PWD/build/smart-host/paisa_smart" \
KHATASNAP_SMART_TEST_MODEL="$PWD/app/src/smart/assets/lfm3.gguf" \
  ./gradlew :app:testSmartDebugUnitTest --rerun-tasks
```

These tests run actual model inference and can take several minutes on a CPU. Without both environment variables, the model evaluations are skipped, not passed. Keep expected amounts, categories, and dates independent of the prompt; do not change expected results merely to accommodate a model error. Use additional amounts and wording to check that prompt changes generalize.

Add unit tests for parser, storage, or formatting changes. For UI changes, include a short manual smoke test in the pull request description, for example:

1. Add, rename, and delete a QR image.
2. Open a saved QR in fullscreen, pinch and double-tap to zoom, pan, and share it.
3. Record an expense, review the parsed fields, save it, then edit or delete it in Activity.
4. Switch between Light, Dark, and System. Verify that System follows Android's dark-mode setting, explicit choices ignore it, and the fullscreen viewer has themed controls surrounding a white QR scanning surface.

An emulator or physical device running Android 8.0 or newer is useful for native speech checks. Never attach a real bank QR code to public release notes, issues, or pull requests.

## Pull requests

1. Open an issue first for larger features or behavior changes so the approach can be agreed on.
2. Create a topic branch from `main`.
3. Make focused commits with clear, imperative messages (for example, `Add fullscreen QR zoom viewer`).
4. Include tests, documentation updates, and screenshots or a short recording for UI changes.
5. Confirm that CI passes and describe what you ran locally.

By contributing, you agree that your contributions may be distributed under the repository's license.

## Reporting bugs

Include the device model, Android version, app version, steps to reproduce, expected behavior, and actual behavior. Redact QR images, transaction notes, and any other financial information.

## Release process

Maintainers publish releases from Git tags:

1. Update `versionCode` (increment it) and `versionName` in `app/build.gradle` and commit the change.
2. Create and push a tag matching the version name, for example `v0.3.0`.
3. `.github/workflows/release.yml` verifies that the tag matches `versionName`, runs release tests and lint, and publishes signed APKs and AABs for all three editions, with `updates.json` generated from the APK metadata and checksums.

The release workflow requires these repository secrets:

- `RELEASE_KEYSTORE_BASE64` — base64-encoded release keystore
- `RELEASE_KEYSTORE_PASSWORD` — keystore password
- `RELEASE_KEY_ALIAS` — signing key alias
- `RELEASE_KEY_PASSWORD` — signing key password

To create a keystore locally:

```sh
keytool -genkeypair -keystore release.keystore -alias khatasnap \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 release.keystore > release.keystore.b64
```

Store the keystore and passwords securely outside the repository and back them up. Losing the signing key prevents shipping updates to existing installs. Never commit keystores or passwords; `.gitignore` excludes `*.jks`, `*.keystore`, and `keystore.properties`.

For a local signed release build, export the same values using the Gradle environment variable names:

```sh
export KHATASNAP_KEYSTORE=/absolute/path/to/release.keystore
export KHATASNAP_KEYSTORE_PASSWORD='...'
export KHATASNAP_KEY_ALIAS='khatasnap'
export KHATASNAP_KEY_PASSWORD='...'
./gradlew :app:assembleRelease :app:bundleRelease
```

Without those variables, Gradle produces an unsigned release build, which cannot be installed on a device.

CI runs builds, regular unit tests, and lint on pushes and on every pull request. It does not run LLM inference evaluations. See `.github/workflows/ci.yml`.

## Contributors

See [CONTRIBUTORS.md](CONTRIBUTORS.md).

# KhataSnap

KhataSnap is an offline Android app for recording income and expenses in Nepali rupees and keeping bank payment QR images together. The app uses Nepal time for entry dates and calendar months.

## Use the app

- Tap **Record expense or income** on Home and speak one transaction in English, such as “I spent 250 rupees on lunch.” Pause or tap **Stop recording**. Review the amount, type, category, and date before saving.
- Use **Add manually** for typed entries. **Activity** lets you filter, edit, or delete saved entries. **Insights** shows monthly net balance, weekly cash flow, and spending by category.
- On **Bank QR**, import a QR screenshot or image and label it. You can also share an image from a banking or gallery app directly to KhataSnap. Each saved code has a **Share** button on its row. Tap the row to open a fullscreen viewer with maximum screen brightness, pinch-to-zoom and double-tap zoom, plus an embedded **Share QR** button, rename, and delete controls.
- During voice review, you can remember a corrected type or category for similar phrases and opt in to remembering a single word correction for future transcripts. The app stores those suggestions locally. The gear menu shows and clears learned feedback.

The APK includes everything it needs for English dictation. The app has no network permission, stores no microphone recordings, and keeps data in Android app storage. Sharing a QR grants the receiving app temporary access to the chosen image. The share uses the saved screenshot, so crop out any unrelated information before importing if needed.

## Build locally

Install JDK 17, Android SDK Platform 36, Android NDK 27.1.12297006, CMake 3.22.1, and Rust through rustup. The Rust toolchain file selects the compiler and its two Android targets. The app runs on Android 8.0 and newer with an ARM64 or x86-64 system.

```sh
./tools/fetch-model.sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Set `ANDROID_HOME` to your SDK directory or open the directory in Android Studio to configure the SDK. Build dependencies and model files download during development. The models are checksum-verified and omitted from Git. The installable debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.

## Contributing and releases

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) for setup, testing, privacy constraints, and the release process, and see [CONTRIBUTORS.md](CONTRIBUTORS.md).

CI runs the debug build, unit tests, and lint on pushes and pull requests. Pushing a tag that matches `versionName` (for example `v0.3.0`) runs `.github/workflows/release.yml`, which builds the signed APK and AAB and publishes them to GitHub Releases.

## Speech models

KhataSnap uses [Telegram TinyASR](https://huggingface.co/TelegramMessenger/TinyASR) for English dictation with full-context recognition and bundled Silero VAD. Local feedback updates phrase categorization and spelling corrections without retraining the model.

The parser keeps monetary amounts in integer paisa. When an utterance contains multiple amounts, it suggests an amount only if a unique one is marked by currency. Every voice entry requires confirmation. See the bundled notices under `app/src/main/assets/licenses/`.

## License

KhataSnap is released under the [Apache License 2.0](LICENSE). Bundled third-party notices are in `app/src/main/assets/licenses/`.

## Verification

The emulator smoke test covered manual expense entry, monthly insights, QR import and sharing, and native speech recognition. On a synthetic English expense clip, TinyASR transcribed the phrase as spoken and the parser extracted NPR 250, Expense, and Food & drink in approximately 0.54 seconds of on-device inference. Latency and recognition accuracy on physical Android phones have yet to be measured.

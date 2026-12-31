# KhataSnap

KhataSnap is an offline Android app for recording income and expenses in Nepali rupees and keeping bank payment QR images together. The app uses Nepal time for entry dates and calendar months.

## Use the app

- Tap **Speak to add entry** on Home and speak one transaction in English, such as “I spent 250 rupees on lunch.” Pause or tap **Stop recording**. Review the amount, type, category, and date before saving.
- Use **Add manually** for typed entries. **Activity** lets you filter, edit, or delete saved entries. **Insights** shows monthly net balance, weekly cash flow, and spending by category.
- On **Bank QR**, tap **Add QR** to import and label a screenshot or image. You can also share an image from a banking or gallery app directly to KhataSnap. The featured saved QR has a **Share QR** button, and each saved account has an accessible share control. Tap the preview or an account row to open a fullscreen viewer with maximum screen brightness, pinch-to-zoom and animated double-tap zoom, plus an embedded **Share QR** button, rename, and delete controls. The viewer respects system bars and display cutouts, clips zoomed images to their viewport, and moves controls alongside the image in landscape.
- Tap a tab or drag across the floating navigation dock to switch sections. Pages slide horizontally beneath the dock, which has a spring-settled selection capsule. Each tab retains its scroll position. Android 12+ uses a blurred content backdrop with a thin translucent glass tint; older devices use a more opaque translucent fallback for readability. System-disabled animations are respected.
- Tap the dedicated gear on any main screen to open **Settings**. Under **Theme**, choose **Light**, **Dark**, or **System**. Dark uses true-black AMOLED backgrounds. System follows Android's dark-mode setting and is the default for new installs. Explicit Light and Dark choices override the system setting. **Voice feedback** is a separate settings item. The fullscreen QR viewer's header and controls follow the theme; its QR scanning surface stays white for scan contrast.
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

The content layout is adapted from the [shared UX Pilot reference](https://uxpilot.ai/s/3e28f3f1f144c9029f951fc8d9663096), with bundled Geist typography, warm light colors, neutral AMOLED surfaces, and grouped cash-flow bars. The existing floating glass navigation and page transitions are retained. QR previews use real locally saved images; account details and payment data are never fabricated.

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) for setup, testing, privacy constraints, and the release process, and see [CONTRIBUTORS.md](CONTRIBUTORS.md).

CI runs the debug build, unit tests, and lint on pushes and pull requests. Pushing a tag that matches `versionName` (for example `v0.3.0`) runs `.github/workflows/release.yml`, which builds the signed APK and AAB and publishes them to GitHub Releases.

## Speech models

KhataSnap uses [Telegram TinyASR](https://huggingface.co/TelegramMessenger/TinyASR) for English dictation with full-context recognition and bundled Silero VAD. Local feedback updates phrase categorization and spelling corrections without retraining the model.

The parser keeps monetary amounts in integer paisa. When an utterance contains multiple amounts, it suggests an amount only if a unique one is marked by currency. Every voice entry requires confirmation. See the bundled notices under `app/src/main/assets/licenses/`.

## License

KhataSnap is released under the [Apache License 2.0](LICENSE). Bundled third-party notices are in `app/src/main/assets/licenses/`.

## Verification

The emulator smoke test covered manual expense entry, monthly insights, QR import and sharing, and native speech recognition. On a synthetic English expense clip, TinyASR transcribed the phrase as spoken and the parser extracted NPR 250, Expense, and Food & drink in approximately 0.54 seconds of on-device inference. Latency and recognition accuracy on physical Android phones have yet to be measured.

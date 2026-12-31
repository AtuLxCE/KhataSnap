# KhataSnap

KhataSnap is an Android app for recording income and expenses in Nepali rupees and keeping bank payment QR images together. Manual entry, basic voice entry, and the ledger work offline once Dictation is installed. The app uses Nepal time for entry dates and calendar months.

## Use the app

- **Dictation** downloads offline speech recognition (about 35 MB) from Settings.

- **Add entry** opens the manual form for the amount, type, category, date, title, and payment source.
- **Voice** starts recording one completed transaction in English. For example, say “I spent 250 rupees on lunch yesterday using cash.” Dictation uses the basic transaction parser.
- **Smart entry** starts with **Start recording**. It transcribes speech with TinyASR and sends the text to your configured OpenAI-compatible endpoint for review. Use **Add text or image** to type or choose a bill or transaction screenshot.
- Pause or tap **Stop recording** to finish. Both voice modes show suggestions for review; nothing is saved until you tap **Save**. Review the title, amount, type, category, date, and payment source. Smart reviews multiple suggestions one at a time. The transcript is separate from the entry title. Missing dates use today; missing payment sources use your last saved selection, initially Cash. Existing entries receive Cash as their initial payment source during the non-destructive database upgrade; edit older entries if another source was used.
- **Activity** lets you filter, edit, or delete saved entries. **Insights** shows monthly net balance, weekly cash flow, and spending by category.
- Use the eye button on Home, Activity, or Insights to reveal or hide financial figures. They start hidden at launch.
- On **Bank QR**, tap **Add QR** to import and label a screenshot or image. You can also share an image from a banking or gallery app directly to KhataSnap. The featured saved QR has a **Share QR** button, and each saved account has an accessible share control. Tap the preview or an account row to open a fullscreen viewer with maximum screen brightness, pinch-to-zoom and animated double-tap zoom, plus an embedded **Share QR** button, rename, and delete controls. The viewer respects system bars and display cutouts, clips zoomed images to their viewport, and moves controls alongside the image in landscape.
- Tap a tab or drag across the floating navigation dock to switch sections. Pages slide horizontally beneath the dock, which has a spring-settled selection capsule. Each tab retains its scroll position. Android 12+ uses a blurred content backdrop with a thin translucent glass tint; older devices use a more opaque translucent fallback for readability. System-disabled animations are respected.
- Tap the gear on Home to open **Settings**. Under **Theme**, choose **Light**, **Dark**, or **System**. Dark uses true-black AMOLED backgrounds. System follows Android's dark-mode setting and is the default for new installs. Explicit Light and Dark choices override the system setting. **Voice feedback** is a separate settings item. The fullscreen QR viewer's header and controls follow the theme; its QR scanning surface stays white for scan contrast.
- Use **Settings → Custom categories** to add your own expense or income categories. They appear in the category picker when adding or editing a transaction.
- Use **Settings → Backup & restore** to export a ZIP with transactions, custom categories, saved QR codes, and learned voice suggestions. Importing a backup replaces that data after confirmation. API keys stay on the device.
- Edit one misheard word in the **Transcript** field and save the entry to remember it on this device. **Remember this spelling correction** is selected automatically and can be unchecked before saving. Voice Entry and Smart entry reuse the correction whenever the same misheard word appears. Voice Entry can also remember a corrected type or category for similar phrases. Open **Settings → Voice feedback** to see what the app has learned on this device or clear it.

Voice and Smart entry’s recording option require Dictation. Audio is transcribed on the device and discarded. The ledger stays in Android app storage. Sharing a QR grants the receiving app temporary access to the chosen image.

## Connect Smart entry

From Home, tap the gear and open **OpenAI connection**. Enter an HTTPS API base URL or the full Chat Completions URL, your model or deployment name, and your API key. **Test** sends a sample prompt. Tap **Save** to use the connection for Smart entry. A tested, active connection shows a green **Connected** status in Settings. A failed retest clears it, and a replacement connection needs its own successful test.

For Microsoft Foundry, use `https://<resource>.openai.azure.com/openai/v1/` or `https://<resource>.services.ai.azure.com/openai/v1/` and the exact deployment name. For OpenAI, use `https://api.openai.com/v1/` and the model ID. The app encrypts the saved API key with Android Keystore. Smart entry sends the typed description or transcript to the configured provider. A selected bill or screenshot is previewed before sending and requires a model with image input support, such as GPT Luna.

## App updates

GitHub release builds check for updates on launch at most every six hours and about once a day in the background. KhataSnap downloads the small signed APK on an unmetered connection. Downloaded models stay in the same app-private directory across updates. Open **Settings → App updates** to check now, turn off automatic updates, or enable update alerts.

The first time an update is ready, tap **Install update** and allow KhataSnap to install apps in Android settings. Android 12 and later can then install eligible self-updates automatically. If Android asks for confirmation, open **Settings → App updates** or tap the update alert to finish. Builds published before this feature need one manual update to get it.

## Build locally

Install JDK 17, Android SDK Platform 36, Android NDK 27.1.12297006, CMake 3.22.1, and Rust through rustup. The Rust toolchain file selects the compiler and its two Android targets. The app runs on Android 8.0 and newer with an ARM64 or x86-64 system.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Set `ANDROID_HOME` to your SDK directory or open the directory in Android Studio to configure the SDK. Builds compile the speech runtime without downloading model weights. Downloaded models are checksum-verified and omitted from Git. The APK is under `app/build/outputs/apk/debug/`; release builds shrink resources and compress native libraries to keep the installer small.

## Contributing and releases

The content layout is adapted from the [shared UX Pilot reference](https://uxpilot.ai/s/3e28f3f1f144c9029f951fc8d9663096), with bundled Geist typography, warm light colors, neutral AMOLED surfaces, and grouped cash-flow bars. The existing floating glass navigation and page transitions are retained. QR previews use real locally saved images; account details and payment data are never fabricated.

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) for setup, testing, privacy constraints, and the release process, and see [CONTRIBUTORS.md](CONTRIBUTORS.md).

CI builds, runs regular unit tests, and lints the single app without downloading model weights. Pushing a tag that matches `versionName` runs `.github/workflows/release.yml`, which publishes one small signed APK, an app bundle, and `updates.json` to GitHub Releases.

## Speech models

KhataSnap uses [Telegram TinyASR](https://huggingface.co/TelegramMessenger/TinyASR) for English dictation with full-context recognition and bundled Silero VAD. Local feedback updates phrase categorization and spelling corrections without retraining the model.

The basic parser suggests an amount when there is one candidate or a unique currency-marked amount. Smart entry evaluates amounts in integer paisa in the app and asks for review before saving.

## License

KhataSnap is released under the [Apache License 2.0](LICENSE). Bundled third-party notices are in `app/src/main/assets/licenses/`.

## Verification

The emulator smoke test covered manual expense entry, monthly insights, QR import and sharing, and native speech recognition. On a synthetic English expense clip, TinyASR transcribed the phrase as spoken and the parser extracted NPR 250, Expense, and Food & drink in approximately 0.54 seconds of on-device inference. Latency and recognition accuracy on physical Android phones have yet to be measured.

Parser unit tests cover titles, wallet grounding, dates, and exact arithmetic. The APK contains no model weights.

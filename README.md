# KhataSnap

KhataSnap is an offline Android app for recording income and expenses in Nepali rupees and keeping bank payment QR images together. The app uses Nepal time for entry dates and calendar months.

## Use the app

Three editions share the ledger, Insights, and Bank QR tools. Voice upgrades the original KhataSnap package. Manual and Smart install alongside it and use their own Android app storage.

| Edition | Entry methods |
| --- | --- |
| Manual | Fill out the entry form. |
| Voice | **Manual Entry** with +, or **Voice Entry** with TinyASR and the original basic parser. |
| Smart | All three modes: **Manual Entry**, **Voice Entry**, and **Smart Voice** (TinyASR → LFM3). Optional typed descriptions are also available. |

- **Manual Entry:** tap + and enter the amount, type, category, date, title, and payment source yourself.
- **Voice Entry:** select Voice Entry and tap **Record Voice Entry**. Say one completed transaction in English, such as “I spent 250 rupees on lunch yesterday using cash.” This uses the original parser without the LLM. It rejects unrelated speech, questions, plans, missing amounts, and ambiguous transactions instead of opening a blank transaction form. Use Smart Voice for calculations or multiple payments.
- **Smart Voice:** select Smart Voice and tap **Record Smart Voice**. Say “Yesterday I paid 3 bus fares at NPR 75 each via eSewa.” TinyASR transcribes it and LFM3 extracts transactions; arithmetic is evaluated in the app. A separate naming pass cannot change verified amounts or dates. Payment sources must be grounded in the description, not invented by the model. You can also tap **Describe an entry** to type a description.
- Pause or tap **Stop recording** to finish. Both voice modes show suggestions for review; nothing is saved until you tap **Save**. Review the title, amount, type, category, date, and payment source. Smart reviews multiple suggestions one at a time. The transcript is separate from the entry title. Missing dates use today; missing payment sources use your last saved selection, initially Cash. Existing entries receive Cash as their initial payment source during the non-destructive database upgrade; edit older entries if another source was used.
- Use **Add manually** for typed entries. **Activity** lets you filter, edit, or delete saved entries. **Insights** shows monthly net balance, weekly cash flow, and spending by category.
- Use the eye button on Home, Activity, or Insights to reveal or hide financial figures. They start hidden at launch.
- On **Bank QR**, tap **Add QR** to import and label a screenshot or image. You can also share an image from a banking or gallery app directly to KhataSnap. The featured saved QR has a **Share QR** button, and each saved account has an accessible share control. Tap the preview or an account row to open a fullscreen viewer with maximum screen brightness, pinch-to-zoom and animated double-tap zoom, plus an embedded **Share QR** button, rename, and delete controls. The viewer respects system bars and display cutouts, clips zoomed images to their viewport, and moves controls alongside the image in landscape.
- Tap a tab or drag across the floating navigation dock to switch sections. Pages slide horizontally beneath the dock, which has a spring-settled selection capsule. Each tab retains its scroll position. Android 12+ uses a blurred content backdrop with a thin translucent glass tint; older devices use a more opaque translucent fallback for readability. System-disabled animations are respected.
- Tap the dedicated gear on any main screen to open **Settings**. Under **Theme**, choose **Light**, **Dark**, or **System**. Dark uses true-black AMOLED backgrounds. System follows Android's dark-mode setting and is the default for new installs. Explicit Light and Dark choices override the system setting. **Voice feedback** is a separate settings item. The fullscreen QR viewer's header and controls follow the theme; its QR scanning surface stays white for scan contrast.
- In Voice and Smart, you can opt in to remembering a single word correction for future transcripts. Voice can also remember a corrected type or category for similar phrases. Open **Settings → Voice feedback** to see what the app has learned on this device or clear it.

Voice and Smart include everything they need for English dictation. Smart also bundles about 1.1 GB of LFM3 weights and extracts a local copy on the first parse. The ledger and speech features work offline. The app stores no microphone recordings and keeps ledger data in Android app storage. Sharing a QR grants the receiving app temporary access to the chosen image. The share uses the saved screenshot, so crop out any unrelated information before importing if needed.

## App updates

GitHub release builds check for updates on launch at most every six hours and about once a day in the background. KhataSnap downloads the signed APK for your edition on an unmetered connection. Open **Settings → App updates** to check now, turn off automatic updates, or enable update alerts.

The first time an update is ready, tap **Install update** and allow KhataSnap to install apps in Android settings. Android 12 and later can then install eligible self-updates automatically. If Android asks for confirmation, open **Settings → App updates** or tap the update alert to finish. Builds published before this feature need one manual update to get it.

## Build locally

Install JDK 17, Android SDK Platform 36, Android NDK 27.1.12297006, CMake 3.22.1, and Rust through rustup. The Rust toolchain file selects the compiler and its two Android targets. The app runs on Android 8.0 and newer with an ARM64 or x86-64 system.

```sh
./tools/fetch-model.sh
bash tools/fetch-smart-model.sh
./gradlew :app:assembleDebug :app:testManualDebugUnitTest :app:testVoiceDebugUnitTest :app:testSmartDebugUnitTest
```

Set `ANDROID_HOME` to your SDK directory or open the directory in Android Studio to configure the SDK. Models are checksum-verified and omitted from Git. Use `:app:assembleManualDebug` to build without model files or `:app:assembleVoiceDebug` for a speech-only build. APKs are under `app/build/outputs/apk/<edition>/debug/`.

## Contributing and releases

The content layout is adapted from the [shared UX Pilot reference](https://uxpilot.ai/s/3e28f3f1f144c9029f951fc8d9663096), with bundled Geist typography, warm light colors, neutral AMOLED surfaces, and grouped cash-flow bars. The existing floating glass navigation and page transitions are retained. QR previews use real locally saved images; account details and payment data are never fabricated.

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) for setup, testing, privacy constraints, and the release process, and see [CONTRIBUTORS.md](CONTRIBUTORS.md).

CI builds, tests, and lints all three editions on pushes and pull requests, then runs the bundled LLM regression and varied-payment evaluations. Pushing a tag that matches `versionName` runs `.github/workflows/release.yml`, which builds signed APKs and app bundles, verifies the bundled LLM, and publishes all three editions with `updates.json` to GitHub Releases.

## Speech models

KhataSnap uses [Telegram TinyASR](https://huggingface.co/TelegramMessenger/TinyASR) for English dictation with full-context recognition and bundled Silero VAD. Local feedback updates phrase categorization and spelling corrections without retraining the model.

The basic parser suggests an amount when there is one candidate or a unique currency-marked amount. Smart uses [LiquidAI LFM3-1.7B Q4_K_M](https://huggingface.co/LiquidAI/LFM3-1.7B-GGUF) with llama.cpp for text extraction and evaluates its arithmetic in the app. LFM3 has a bounded reasoning phase before grammar-constrained output; the grammar enforces compatible transaction types and categories, and exact row counts for the separate title/payment-source pass. Relevant accounting rules are included for client income, deductions, returned change, loans, utilities, cinema tickets, and refunds without supplying amounts or expected answers. Smart Voice can take longer than the basic parser. Both parsers keep monetary amounts in integer paisa and require confirmation before saving. Smart model and runtime notices are bundled under `app/src/smart/assets/licenses/`.

## License

KhataSnap is released under the [Apache License 2.0](LICENSE). Bundled third-party notices are in `app/src/main/assets/licenses/`.

## Verification

The emulator smoke test covered manual expense entry, monthly insights, QR import and sharing, and native speech recognition. On a synthetic English expense clip, TinyASR transcribed the phrase as spoken and the parser extracted NPR 250, Expense, and Food & drink in approximately 0.54 seconds of on-device inference. Latency and recognition accuracy on physical Android phones have yet to be measured.

Entry-mode checks cover mode switching, manual form fields and the Cash default, plus rejecting unrelated text without saving. Parser unit tests cover rejection, titles, wallet grounding, dates, and exact arithmetic. The bundled-model/pipeline evaluation passes all 30 original regression cases and 14 additional varied-payment cases, including multi-wallet transactions. It can be enabled with `KHATASNAP_SMART_TEST_RUNNER` and `KHATASNAP_SMART_TEST_MODEL`; it tests actual model extraction and the app's rejection/grounding checks, not just arithmetic. LFM3 can still misclassify or misinterpret an unseen transaction, so review remains required; passing these tests does not guarantee accuracy for every possible description.

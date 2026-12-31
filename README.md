# Paisa Ledger

Paisa Ledger is an offline Android app for recording income and expenses in Nepali rupees and keeping bank payment QR images together. The app uses Nepal time for entry dates and calendar months.

## Use the app

- On **Home**, choose **English** or **नेपाली (preview)**, then tap **Start recording**. Say one transaction and pause, or tap **Stop recording**. Review the transcript, amount, type, category, and date before saving.
- Try “खानामा दुई सय पचास रुपैयाँ खर्च भयो” or “I spent 250 rupees on lunch.” The Nepali preview can recognize some mixed Nepali–English speech. Review the amount closely, especially when switching languages within a sentence.
- Use **Add manually** for typed entries. **Activity** lets you filter, edit, or delete saved entries. **Insights** shows monthly net balance, weekly cash flow, and spending by category.
- On **Bank QR**, import a QR screenshot or image and label it. You can also share an image from a banking or gallery app directly to Paisa Ledger. Tap a saved code to preview it, then use **Share** to send the saved image.
- During voice review, you can remember a corrected type or category for similar phrases and opt in to remembering a single word correction for future transcripts. The app stores those suggestions locally. The gear menu shows and clears learned feedback.

The APK includes both speech models. The app has no network permission, stores no microphone recordings, and keeps data in Android app storage. Sharing a QR grants the receiving app temporary access to the chosen image. The share uses the saved screenshot, so crop out any unrelated information before importing if needed.

## Build locally

Install JDK 17, Android SDK Platform 36, Android NDK 27.1.12297006, CMake 3.22.1, and Rust through rustup. The Rust toolchain file selects the compiler and its two Android targets. The app runs on Android 8.0 and newer with an ARM64 or x86-64 system.

```sh
./tools/fetch-model.sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Set `ANDROID_HOME` to your SDK directory or open the directory in Android Studio to configure the SDK. Build dependencies and model files download during development. The models are checksum-verified and omitted from Git. The installable debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.

## Speech models

English uses [Telegram TinyASR](https://huggingface.co/TelegramMessenger/TinyASR) with its English decoder, full-context recognition, and bundled Silero VAD. The released TinyASR packs do not list Nepali. Nepali uses [Whisper Small tuned on Nepali and quantized to Q4](https://huggingface.co/Anurag9817/whisper-small-nepali-ggml) through whisper.cpp. Local feedback updates phrase categorization and word postprocessing while the speech-model weights stay fixed.

The parser uses Nepali and English transaction cues and keeps monetary amounts in integer paisa. When utterances contain multiple amounts, it suggests an amount only if a unique one is marked by currency. The confirmation screen is required for each voice entry. See the bundled notices under `app/src/main/assets/licenses/`.

## Verification

The emulator smoke test covered manual expense entry, monthly insights, QR import and sharing, and native speech recognition. On a synthetic English expense clip, TinyASR transcribed the phrase as spoken and the parser extracted NPR 250, Expense, and Food & drink in approximately 0.54 seconds of on-device inference. The Nepali preview still struggled with amounts and code-switching in short test clips. Latency and recognition accuracy on physical Android phones have yet to be measured.

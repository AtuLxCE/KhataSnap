package np.paisaledger;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class VoiceEngine implements AutoCloseable {
    enum Language { NEPALI, ENGLISH }
    interface Listener {
        void onProcessing();
        void onResult(String transcript, long inferenceMs);
        void onError(String message);
    }

    private static final String NEPALI_MODEL = "paisa-ne-small-q4.bin";
    private static final String ENGLISH_MODEL = "tinyasr-english.tzf";
    private static final String ENGLISH_VAD = "tinyasr-vad.onnx";
    private static final int RATE = 16_000;
    private static final int CHUNK = 800;
    private static final int MAX_SAMPLES = 10 * RATE;
    private static final Object MODEL_INSTALL = new Object();

    private final Context context;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService microphone = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private volatile boolean stopRequested;
    private volatile boolean cancelled;
    private volatile boolean closed;
    private boolean busy;
    private long nepali;
    private long english;

    VoiceEngine(Context context) {
        this.context = context.getApplicationContext();
    }

    void warmUp(Language language) {
        worker.execute(() -> {
            try {
                loadModel(language);
            } catch (IOException | LinkageError ignored) {
                // Recording can retry and present an actionable error.
            }
        });
    }

    void start(Language language, Listener listener) {
        if (closed || busy) return;
        busy = true;
        stopRequested = false;
        cancelled = false;
        microphone.execute(() -> {
            try {
                short[] audio = capture();
                if (cancelled) {
                    publish(() -> listener.onError("Recording cancelled."));
                } else if (audio.length == 0) {
                    publish(() -> listener.onError("No clear speech heard. Try speaking closer to the microphone."));
                } else {
                    main.post(() -> {
                        if (closed) return;
                        if (cancelled) {
                            busy = false;
                            listener.onError("Recording cancelled.");
                            return;
                        }
                        listener.onProcessing();
                        worker.execute(() -> finish(audio, language, listener));
                    });
                }
            } catch (IOException | RuntimeException error) {
                publish(() -> listener.onError(cancelled ? "Recording cancelled."
                    : "Could not record audio. Try again or enter it manually."));
            }
        });
    }

    private void finish(short[] audio, Language language, Listener listener) {
        try {
            long start = android.os.SystemClock.elapsedRealtime();
            String transcript = recognize(audio, language);
            long elapsed = android.os.SystemClock.elapsedRealtime() - start;
            publish(() -> {
                if (transcript.trim().isEmpty()) {
                    listener.onError("No words recognized. Try again or enter it manually.");
                } else {
                    listener.onResult(transcript, elapsed);
                }
            });
        } catch (IOException | RuntimeException | LinkageError error) {
            publish(() -> listener.onError("Could not transcribe the recording. Try again or enter it manually."));
        }
    }

    void stop() {
        stopRequested = true;
    }

    void cancel() {
        cancelled = true;
        stop();
    }

    private void publish(Runnable update) {
        main.post(() -> {
            busy = false;
            if (!closed) update.run();
        });
    }

    @SuppressLint("MissingPermission")
    private short[] capture() throws IOException {
        int minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT);
        if (minimum <= 0) throw new IOException("16 kHz microphone input unavailable");
        AudioRecord recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(2 * minimum, 4 * CHUNK));
        try {
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED) throw new IOException("Microphone unavailable");
            if (stopRequested) return new short[0];
            recorder.startRecording();
            short[] buffer = new short[MAX_SAMPLES];
            int count = 0;
            int firstVoice = -1;
            int lastVoice = 0;
            int voicedSamples = 0;
            while (!stopRequested && count < buffer.length) {
                int read = recorder.read(buffer, count, Math.min(CHUNK, buffer.length - count));
                if (read <= 0) throw new IOException("Microphone read failed");
                double squares = 0;
                for (int i = count; i < count + read; i++) squares += (double) buffer[i] * buffer[i];
                if (Math.sqrt(squares / read) > 115) {
                    if (firstVoice < 0) firstVoice = count;
                    lastVoice = count + read;
                    voicedSamples += read;
                }
                count += read;
                if (voicedSamples >= RATE / 5 && count - lastVoice >= RATE) break;
                if (firstVoice < 0 && count >= 4 * RATE) break;
            }
            if (voicedSamples < RATE / 5) return new short[0];
            return Arrays.copyOfRange(buffer, Math.max(0, firstVoice - RATE / 4),
                Math.min(count, lastVoice + RATE / 4));
        } finally {
            if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) recorder.stop();
            recorder.release();
        }
    }

    private String recognize(short[] audio, Language language) throws IOException {
        long context = loadModel(language);
        if (context == 0) throw new IOException("Speech engine is closed");
        int threads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors()));
        byte[] utf8 = language == Language.ENGLISH ? transcribeEnglish(context, audio, threads)
            : transcribe(context, audio, threads);
        if (utf8 == null) throw new IOException("Recognition failed");
        String result = new String(utf8, StandardCharsets.UTF_8).trim();
        return language == Language.ENGLISH ? joinWords(result) : result;
    }

    private static String joinWords(String json) throws IOException {
        try {
            JSONArray chunks = new JSONArray(json);
            StringBuilder transcript = new StringBuilder();
            for (int i = 0; i < chunks.length(); i++) {
                JSONArray words = chunks.getJSONArray(i);
                for (int j = 0; j < words.length(); j++) {
                    var word = words.getJSONObject(j);
                    if (transcript.length() > 0 && !word.optBoolean("join")) transcript.append(' ');
                    transcript.append(word.getString("text"));
                }
            }
            return transcript.toString().trim();
        } catch (JSONException error) {
            throw new IOException("Invalid TinyASR transcript", error);
        }
    }

    private long loadModel(Language language) throws IOException {
        if (closed) return 0;
        System.loadLibrary("paisa_speech");
        if (language == Language.ENGLISH) {
            if (english == 0) english = openEnglish(assetFile(ENGLISH_MODEL), assetFile(ENGLISH_VAD));
            if (english == 0) throw new IOException("Could not load the bundled English model");
            return english;
        }
        if (nepali == 0) nepali = openModel(assetFile(NEPALI_MODEL));
        if (nepali == 0) throw new IOException("Could not load the bundled Nepali model");
        return nepali;
    }

    private String assetFile(String name) throws IOException {
        File asset = new File(context.getNoBackupFilesDir(), name);
        synchronized (MODEL_INSTALL) {
            if (!asset.isFile()) {
                File temp = File.createTempFile("paisa-model-", ".tmp", context.getNoBackupFilesDir());
                try (InputStream input = context.getAssets().open(name)) {
                    Files.copy(input, temp.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    Files.move(temp.toPath(), asset.toPath(), StandardCopyOption.ATOMIC_MOVE);
                } finally {
                    Files.deleteIfExists(temp.toPath());
                }
            }
        }
        return asset.getAbsolutePath();
    }

    @Override public void close() {
        cancel();
        closed = true;
        microphone.shutdown();
        worker.execute(() -> {
            if (nepali != 0) closeModel(nepali);
            if (english != 0) closeEnglish(english);
        });
        worker.shutdown();
    }

    private static native long openModel(String path);
    private static native byte[] transcribe(long model, short[] samples, int threads);
    private static native void closeModel(long model);
    private static native long openEnglish(String path, String vadPath);
    private static native byte[] transcribeEnglish(long model, short[] samples, int threads);
    private static native void closeEnglish(long model);
}

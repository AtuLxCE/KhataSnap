package np.paisaledger;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Retains one model per process. Access the native handle only on WORK. */
final class SmartEngine implements AutoCloseable {
    static final SmartEngine INSTANCE = new SmartEngine();
    static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private long model;

    private SmartEngine() {}

    void load(File weights) throws IOException {
        if (model != 0) return;
        System.loadLibrary("paisa_smart");
        model = open(weights.getAbsolutePath());
        if (model == 0) throw new IOException("Could not initialize LFM3");
    }

    List<SmartParser.Suggestion> parse(String entry, LocalDate today, AtomicBoolean cancelled) throws Exception {
        if (cancelled.get() || !VoiceEntryParser.hasFinancialEvidence(entry)) return List.of();
        if (model == 0) throw new IOException("LFM3 is not loaded");
        String json = generate(model, SmartParser.prompt(entry, today).getBytes(StandardCharsets.UTF_8), false, cancelled);
        if (cancelled.get()) return List.of();
        if (json == null) throw new IOException("Could not parse the transaction");
        List<SmartParser.Suggestion> verified = SmartParser.decode(json, today);
        if (verified.isEmpty()) return verified;
        String metadata = generate(model, SmartParser.metadataPrompt(entry, json).getBytes(StandardCharsets.UTF_8),
            true, cancelled);
        if (cancelled.get()) return List.of();
        try {
            if (metadata != null) verified = SmartParser.enrich(verified, metadata);
        } catch (org.json.JSONException | IllegalArgumentException error) {
            // Keep validated financial fields if optional naming fails; use category titles.
        }
        return SmartParser.groundMetadata(verified, entry, today);
    }

    @Override public void close() {
        if (model != 0) {
            close(model);
            model = 0;
        }
    }

    private static native long open(String path);
    private static native String generate(long handle, byte[] prompt, boolean metadata, AtomicBoolean cancelled);
    private static native void close(long handle);
}

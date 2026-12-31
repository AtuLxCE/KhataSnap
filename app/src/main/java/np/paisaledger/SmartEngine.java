package np.paisaledger;

import android.content.Context;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/** Owned by the activity's parser executor. All inference and file I/O run on that thread. */
final class SmartEngine implements AutoCloseable {
    private final Context context;
    private long model;

    SmartEngine(Context context) {
        this.context = context.getApplicationContext();
    }

    List<SmartParser.Suggestion> parse(String entry, LocalDate today) throws Exception {
        if (!VoiceEntryParser.hasFinancialEvidence(entry)) return List.of();
        if (model == 0) {
            System.loadLibrary("paisa_smart");
            model = open(ModelDownloads.file(context, ModelDownloads.LFM).getAbsolutePath());
            if (model == 0) throw new IOException("Could not load the LFM3 model");
        }
        String json = generate(model, SmartParser.prompt(entry, today).getBytes(StandardCharsets.UTF_8), false);
        if (json == null) throw new IOException("Could not parse the transaction");
        List<SmartParser.Suggestion> verified = SmartParser.decode(json, today);
        if (verified.isEmpty()) return verified;
        String metadata = generate(model, SmartParser.metadataPrompt(entry, json).getBytes(StandardCharsets.UTF_8), true);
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
    private static native String generate(long handle, byte[] prompt, boolean metadata);
    private static native void close(long handle);
}

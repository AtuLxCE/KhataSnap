package np.paisaledger;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/** Owned by the activity's parser executor. All inference and file I/O run on that thread. */
final class SmartEngine implements AutoCloseable {
    private static final long MODEL_BYTES = 1_099_627_808L;
    private final Context context;
    private long model;

    SmartEngine(Context context) {
        this.context = context.getApplicationContext();
    }

    List<SmartParser.Suggestion> parse(String entry, LocalDate today) throws Exception {
        if (!VoiceEntryParser.hasFinancialEvidence(entry)) return List.of();
        if (model == 0) {
            System.loadLibrary("paisa_smart");
            model = open(extractModel(context).getAbsolutePath());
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

    private static synchronized File extractModel(Context context) throws IOException {
        File directory = context.getNoBackupFilesDir();
        File target = new File(directory, "lfm3-q4-k-m-3793e1e6.gguf");
        if (target.length() == MODEL_BYTES) return target;

        File partial = new File(directory, target.getName() + ".partial");
        try (InputStream asset = context.getAssets().open("lfm3.gguf")) {
            long size = Files.copy(asset, partial.toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (size != MODEL_BYTES) throw new IOException("Incomplete LFM3 model");
            Files.move(partial.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
            return target;
        } finally {
            Files.deleteIfExists(partial.toPath());
        }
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

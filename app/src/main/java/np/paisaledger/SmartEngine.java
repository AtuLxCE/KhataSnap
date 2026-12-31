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
        if (model == 0) {
            System.loadLibrary("paisa_smart");
            model = open(ModelDownloads.file(context, ModelDownloads.LFM).getAbsolutePath());
            if (model == 0) throw new IOException("Could not load the LFM3 model");
        }
        return SmartParser.parse(entry, today, prompt -> {
            String json = generate(model, prompt.getBytes(StandardCharsets.UTF_8));
            if (json == null) throw new IOException("Could not parse the transaction");
            return json;
        });
    }

    @Override public void close() {
        if (model != 0) {
            close(model);
            model = 0;
        }
    }

    private static native long open(String path);
    private static native String generate(long handle, byte[] prompt);
    private static native void close(long handle);
}

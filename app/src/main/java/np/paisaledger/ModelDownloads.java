package np.paisaledger;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** DownloadManager owns transfers. Only verified files in app-private storage are used for inference. */
final class ModelDownloads {
    static final String SPEECH = "tinyasr-english.tzf";
    static final String VAD = "tinyasr-vad.onnx";
    private static final String TINY_URL = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/"
        + "0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/";
    private static final String DOWNLOAD_FOLDER = "model-downloads";
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();

    private record Part(String name, String url, boolean gzip, long bytes, long downloadBytes, String sha256) {}

    enum Model {
        DICTATION("Dictation", "TinyASR · about 35 MB to download, 40 MB installed", List.of(
            new Part(SPEECH, TINY_URL + "en-ru-uk.tzf.gz?download=true", true, 38_257_705L, 33_400_935L,
                "78ab8bfdf294829dcc804ec9403283bb9ce4e69483ea59812c49ea5934b7ee69"),
            new Part(VAD, TINY_URL + "silero_vad.onnx.gz?download=true", true, 2_204_103L, 1_936_861L,
                "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31")));

        final String label;
        final String sizeLabel;
        private final List<Part> parts;

        Model(String label, String sizeLabel, List<Part> parts) {
            this.label = label;
            this.sizeLabel = sizeLabel;
            this.parts = parts;
        }

        long downloadBytes() {
            long total = 0;
            for (Part part : parts) total += part.downloadBytes;
            return total;
        }
    }

    enum State { MISSING, DOWNLOADING, VERIFYING, READY, FAILED }
    record Status(Model model, State state, String detail, long downloadedBytes, long totalBytes) {
        Status {
            totalBytes = Math.max(0, totalBytes);
            downloadedBytes = Math.max(0, Math.min(downloadedBytes, totalBytes));
        }

        float progress() {
            return totalBytes == 0 ? 0f : (float) (downloadedBytes / (double) totalBytes);
        }

        String megabytes() {
            return String.format(Locale.ROOT, "%.1f / %.1f MB", downloadedBytes / 1_000_000d,
                totalBytes / 1_000_000d);
        }
    }
    private record Transfer(int state, long bytes) {}

    private final Context context;
    private final SharedPreferences preferences;
    private final DownloadManager manager;

    ModelDownloads(Context context) {
        this.context = context.getApplicationContext();
        preferences = this.context.getSharedPreferences("model_downloads", Context.MODE_PRIVATE);
        manager = this.context.getSystemService(DownloadManager.class);
    }

    static File file(Context context, String name) {
        return new File(context.getNoBackupFilesDir(), name);
    }

    boolean ready(Model model) {
        for (Part part : model.parts) if (!installed(part)) return false;
        return true;
    }

    private boolean installed(Part part) {
        return file(context, part.name).length() == part.bytes;
    }

    void download(Model model, Runnable changed) {
        WORK.execute(() -> {
            try {
                if (hasTransfers(model) || ready(model)) return;
                File staging = context.getExternalFilesDir(DOWNLOAD_FOLDER);
                if (staging == null || manager == null) throw new IOException("Android downloads are unavailable.");
                long needed = 0;
                for (Part part : model.parts) if (!installed(part)) needed += part.bytes + part.downloadBytes;
                if (context.getNoBackupFilesDir().getUsableSpace() < needed || staging.getUsableSpace() < needed) {
                    throw new IOException("Free up storage before downloading this model.");
                }
                if (!preferences.edit().putBoolean(requestKey(model), true).remove(errorKey(model)).commit()) {
                    throw new IOException("Could not save the download state.");
                }
                queueMissingParts(model, staging);
            } catch (IOException failure) {
                fail(model, failure.getMessage());
            } catch (RuntimeException failure) {
                fail(model, "Android could not start the model download.");
            } finally {
                changed.run();
            }
        });
    }

    void remove(Model model, Runnable changed) {
        WORK.execute(() -> {
            try {
                preferences.edit().remove(requestKey(model)).commit();
                dropTransfers(model);
                for (Part part : model.parts) {
                    File target = file(context, part.name);
                    Files.deleteIfExists(target.toPath());
                    Files.deleteIfExists(target.toPath().resolveSibling(part.name + ".partial"));
                }
                preferences.edit().remove(errorKey(model)).commit();
            } catch (IOException | RuntimeException failure) {
                preferences.edit().putString(errorKey(model), "Could not remove the model. Try again.").commit();
            } finally {
                changed.run();
            }
        });
    }

    // Clean up only the discontinued model and its pending transfer on upgrades.
    void retireLegacyModel() {
        WORK.execute(() -> {
            String name = "lfm3-q4-k-m-3793e1e6.gguf";
            try {
                long id = preferences.getLong(name, -1);
                File staging = context.getExternalFilesDir(DOWNLOAD_FOLDER);
                if (staging != null) {
                    File download = new File(staging, name + ".download");
                    if (id < 0 && download.exists() && manager != null) id = recoverDownload(download);
                    if (id >= 0 && manager != null) manager.remove(id);
                    Files.deleteIfExists(download.toPath());
                } else if (id >= 0 && manager != null) {
                    manager.remove(id);
                }
                Files.deleteIfExists(file(context, name).toPath());
                Files.deleteIfExists(file(context, name + ".partial").toPath());
                preferences.edit().remove(name).remove("requested_SMART").remove("error_SMART").apply();
            } catch (IOException | RuntimeException ignored) {
                // Retry cleanup at the next launch.
            }
        });
    }

    boolean pending() {
        for (Model model : Model.values()) if (preferences.getBoolean(requestKey(model), false)) return true;
        return false;
    }

    void refresh(Consumer<Status> verifying, Consumer<List<Status>> result) {
        WORK.execute(() -> {
            List<Status> statuses = new ArrayList<>();
            for (Model model : Model.values()) statuses.add(reconcile(model, verifying));
            result.accept(statuses);
        });
    }

    private Status reconcile(Model model, Consumer<Status> verifying) {
        long downloaded = 0;
        long total = 0;
        boolean active = false;
        boolean waiting = false;
        try {
            if (preferences.getBoolean(requestKey(model), false) && !ready(model)) {
                File staging = context.getExternalFilesDir(DOWNLOAD_FOLDER);
                if (staging == null || manager == null) return fail(model, "Android downloads are unavailable.");
                queueMissingParts(model, staging);
            }
            for (Part part : model.parts) {
                total += part.downloadBytes;
                long id = preferences.getLong(part.name, -1);
                if (installed(part)) {
                    forget(part, id);
                    downloaded += part.downloadBytes;
                    continue;
                }
                if (id < 0) continue;
                Transfer transfer = transfer(id);
                switch (transfer.state) {
                    case DownloadManager.STATUS_SUCCESSFUL -> {
                        verifying.accept(new Status(model, State.VERIFYING, "Checking model files…",
                            downloaded + part.downloadBytes, model.downloadBytes()));
                        try (var input = new ParcelFileDescriptor.AutoCloseInputStream(manager.openDownloadedFile(id))) {
                            ModelFiles.install(input, file(context, part.name).toPath(), part.gzip, part.bytes, part.sha256);
                        }
                        forget(part, id);
                        downloaded += part.downloadBytes;
                    }
                    case DownloadManager.STATUS_FAILED -> {
                        return fail(model, "Download failed. Check your connection and try again.");
                    }
                    default -> {
                        active = true;
                        waiting |= transfer.state == DownloadManager.STATUS_PAUSED;
                        downloaded += Math.min(part.downloadBytes, transfer.bytes);
                    }
                }
            }
        } catch (IOException | RuntimeException failure) {
            return fail(model, "Could not install the verified model. Check storage and try again.");
        }
        if (ready(model)) {
            if (preferences.getBoolean(requestKey(model), false)) preferences.edit().remove(requestKey(model)).commit();
            return new Status(model, State.READY, "Installed · works offline", total, total);
        }
        if (active) {
            return new Status(model, State.DOWNLOADING,
                waiting ? "Waiting for a connection" : "Downloading", downloaded, total);
        }
        String error = preferences.getString(errorKey(model), null);
        return new Status(model, error == null ? State.MISSING : State.FAILED,
            error == null ? "Available to download" : error, downloaded, total);
    }

    private void queueMissingParts(Model model, File staging) throws IOException {
        for (Part part : model.parts) {
            if (installed(part) || preferences.contains(part.name)) continue;
            File destination = new File(staging, part.name + ".download");
            long id = recoverDownload(destination);
            if (id < 0) {
                Files.deleteIfExists(destination.toPath());
                DownloadManager.Request request = new DownloadManager.Request(Uri.parse(part.url))
                    .setTitle("KhataSnap · " + model.label)
                    .setDestinationInExternalFilesDir(context, DOWNLOAD_FOLDER, destination.getName());
                id = manager.enqueue(request);
            }
            if (!preferences.edit().putLong(part.name, id).commit()) {
                manager.remove(id);
                throw new IOException("Could not save the download state.");
            }
        }
    }

    private long recoverDownload(File destination) {
        String uri = Uri.fromFile(destination).toString();
        try (Cursor cursor = manager.query(new DownloadManager.Query())) {
            if (cursor == null) return -1;
            int localUri = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI);
            int id = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID);
            while (cursor.moveToNext()) if (uri.equals(cursor.getString(localUri))) return cursor.getLong(id);
        }
        return -1;
    }

    private Transfer transfer(long id) {
        if (manager != null) {
            try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id))) {
                if (cursor != null && cursor.moveToFirst()) {
                    return new Transfer(cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                        Math.max(0, cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))));
                }
            }
        }
        return new Transfer(DownloadManager.STATUS_FAILED, 0);
    }

    private Status fail(Model model, String message) {
        dropTransfers(model);
        preferences.edit().remove(requestKey(model)).putString(errorKey(model), message).commit();
        return new Status(model, State.FAILED, message, 0, model.downloadBytes());
    }

    private boolean hasTransfers(Model model) {
        for (Part part : model.parts) if (preferences.contains(part.name)) return true;
        return false;
    }

    private void dropTransfers(Model model) {
        for (Part part : model.parts) forget(part, preferences.getLong(part.name, -1));
    }

    private void forget(Part part, long id) {
        if (id < 0) return;
        try {
            if (manager != null) manager.remove(id);
        } catch (RuntimeException ignored) {
            File staging = context.getExternalFilesDir(DOWNLOAD_FOLDER);
            if (staging != null) new File(staging, part.name + ".download").delete();
        }
        preferences.edit().remove(part.name).commit();
    }

    private static String requestKey(Model model) { return "requested_" + model.name(); }
    private static String errorKey(Model model) { return "error_" + model.name(); }
}

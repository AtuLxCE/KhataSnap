package np.paisaledger;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

final class LedgerBackup {
    private static final String FORMAT = "khatasnap-backup";
    private static final int VERSION = 2;
    private static final int MAX_MANIFEST = 16 * 1024 * 1024;
    private static final int MAX_IMAGE = 64 * 1024 * 1024;

    private LedgerBackup() {}

    static void exportTo(Context context, Uri destination) throws IOException, JSONException {
        JSONObject data;
        try (LedgerStore store = new LedgerStore(context)) {
            data = store.backupData();
        }
        JSONObject manifest = new JSONObject().put("format", FORMAT).put("version", VERSION).put("ledger", data);
        byte[] metadata = manifest.toString().getBytes(StandardCharsets.UTF_8);
        if (metadata.length > MAX_MANIFEST) throw new IOException("Backup metadata is too large");

        File directory = QrImages.directory(context);
        JSONArray codes = data.getJSONArray("qr");
        OutputStream output = context.getContentResolver().openOutputStream(destination, "wt");
        if (output == null) throw new IOException("Backup destination is unavailable");
        try (ZipOutputStream zip = new ZipOutputStream(output)) {
            zip.putNextEntry(new ZipEntry("ledger.json"));
            zip.write(metadata);
            zip.closeEntry();

            for (int i = 0; i < codes.length(); i++) {
                File image = new File(directory, codes.getJSONObject(i).getString("file"));
                zip.putNextEntry(new ZipEntry(imageEntry(i)));
                try (InputStream input = Files.newInputStream(image.toPath())) {
                    copyLimited(input, zip, MAX_IMAGE);
                }
                zip.closeEntry();
            }
        }
    }

    static void restoreFrom(Context context, Uri source) throws IOException, JSONException {
        File directory = QrImages.directory(context);
        Files.createDirectories(directory.toPath());
        List<File> imported = new ArrayList<>();
        boolean committed = false;
        try {
            JSONObject data = readBackup(context, source, directory, imported);
            List<LedgerStore.Qr> previous;
            try (LedgerStore store = new LedgerStore(context)) {
                previous = store.restoreBackup(data);
                committed = true;
            }
            for (LedgerStore.Qr code : previous) new File(directory, code.file()).delete();
        } finally {
            if (!committed) for (File image : imported) image.delete();
        }
    }

    private static JSONObject readBackup(Context context, Uri source, File directory, List<File> imported)
        throws IOException, JSONException {
        InputStream input = context.getContentResolver().openInputStream(source);
        if (input == null) throw new IOException("Backup file is unavailable");
        try (ZipInputStream zip = new ZipInputStream(input)) {
            requireEntry(zip, "ledger.json");
            ByteArrayOutputStream metadata = new ByteArrayOutputStream();
            copyLimited(zip, metadata, MAX_MANIFEST);
            JSONObject manifest = new JSONObject(new String(metadata.toByteArray(), StandardCharsets.UTF_8));
            int version = manifest.getInt("version");
            if (!FORMAT.equals(manifest.getString("format")) || (version != 1 && version != VERSION)) {
                throw new IOException("Unsupported backup format");
            }
            JSONObject data = manifest.getJSONObject("ledger");
            if (version == 1) data.put("custom_categories", new JSONArray());
            JSONArray codes = data.getJSONArray("qr");
            for (int i = 0; i < codes.length(); i++) {
                requireEntry(zip, imageEntry(i));
                File image = File.createTempFile("restored-qr-", ".png", directory);
                imported.add(image);
                try (OutputStream output = Files.newOutputStream(image.toPath())) {
                    copyLimited(zip, output, MAX_IMAGE);
                }
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(image.getAbsolutePath(), bounds);
                if (!"image/png".equals(bounds.outMimeType) || bounds.outWidth <= 0 || bounds.outHeight <= 0
                        || bounds.outWidth > 4096 || bounds.outHeight > 4096) {
                    throw new IOException("Invalid QR image in backup");
                }
                codes.getJSONObject(i).put("file", image.getName());
            }
            if (zip.getNextEntry() != null) throw new IOException("Unexpected files in backup");
            return data;
        }
    }

    private static String imageEntry(int index) {
        return "qr/" + index + ".png";
    }

    private static void requireEntry(ZipInputStream zip, String name) throws IOException {
        ZipEntry entry = zip.getNextEntry();
        if (entry == null || !name.equals(entry.getName())) throw new IOException("Missing file in backup");
    }

    private static void copyLimited(InputStream input, OutputStream output, int limit) throws IOException {
        byte[] buffer = new byte[16 * 1024];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (count > limit) throw new IOException("Backup entry is too large");
            output.write(buffer, 0, count);
            limit -= count;
        }
    }
}

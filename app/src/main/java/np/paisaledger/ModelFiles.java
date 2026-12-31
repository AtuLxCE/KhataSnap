package np.paisaledger;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

final class ModelFiles {
    private ModelFiles() {}

    static void install(InputStream source, Path target, boolean compressed, long size, String sha256)
            throws IOException {
        Path partial = target.resolveSibling(target.getFileName() + ".partial");
        MessageDigest hash;
        try {
            hash = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        try {
            try (InputStream buffered = new BufferedInputStream(source, 131072);
                 InputStream input = compressed ? new GZIPInputStream(buffered, 131072) : buffered;
                 var output = Files.newOutputStream(partial)) {
                byte[] buffer = new byte[131072];
                long written = 0;
                for (int count; (count = input.read(buffer)) != -1;) {
                    written += count;
                    if (written > size) throw new IOException("Unexpected model size");
                    hash.update(buffer, 0, count);
                    output.write(buffer, 0, count);
                }
                if (written != size || !hex(hash.digest()).equals(sha256)) {
                    throw new IOException("Model integrity check failed");
                }
            }
            Files.move(partial, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(partial);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder value = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) value.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return value.toString();
    }
}

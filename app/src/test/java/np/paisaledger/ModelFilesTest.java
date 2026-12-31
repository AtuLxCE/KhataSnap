package np.paisaledger;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.zip.GZIPOutputStream;
import static org.junit.Assert.*;

public final class ModelFilesTest {
    @Test public void installsOnlyVerifiedModelBytes() throws Exception {
        Path directory = Files.createTempDirectory("model-install-test");
        Path target = directory.resolve("model.gguf");
        byte[] bytes = "synthetic model".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            ModelFiles.install(new ByteArrayInputStream(bytes), target, false, bytes.length, sha(bytes));
            assertArrayEquals(bytes, Files.readAllBytes(target));
            assertFalse(Files.exists(directory.resolve("model.gguf.partial")));
        } finally {
            Files.deleteIfExists(target);
            Files.deleteIfExists(directory);
        }
    }

    @Test public void failedDownloadNeverOverwritesAnInstalledModel() throws Exception {
        Path directory = Files.createTempDirectory("model-retention-test");
        Path target = directory.resolve("model.gguf");
        byte[] installed = "already downloaded model".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] invalid = "broken replacement".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Files.write(target, installed);
        var modified = Files.getLastModifiedTime(target);
        try {
            assertThrows(java.io.IOException.class,
                () -> ModelFiles.install(new ByteArrayInputStream(invalid), target, false, invalid.length, sha(installed)));
            assertArrayEquals(installed, Files.readAllBytes(target));
            assertEquals(modified, Files.getLastModifiedTime(target));
            assertFalse(Files.exists(directory.resolve("model.gguf.partial")));
        } finally {
            Files.deleteIfExists(target);
            Files.deleteIfExists(directory);
        }
    }

    @Test public void verifiesDecompressedSpeechModelRatherThanArchive() throws Exception {
        byte[] bytes = "downloaded speech model".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        ByteArrayOutputStream archive = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(archive)) { gzip.write(bytes); }
        Path directory = Files.createTempDirectory("speech-model-test");
        Path target = directory.resolve("speech.tzf");
        try {
            ModelFiles.install(new ByteArrayInputStream(archive.toByteArray()), target, true, bytes.length, sha(bytes));
            assertArrayEquals(bytes, Files.readAllBytes(target));
        } finally {
            Files.deleteIfExists(target);
            Files.deleteIfExists(directory);
        }
    }

    private static String sha(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder result = new StringBuilder();
        for (byte value : digest) result.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
        return result.toString();
    }
}

package np.paisaledger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ModelFilesTest {
    private static final byte[] CONTENT = "abc".getBytes(StandardCharsets.US_ASCII);
    private static final String SHA256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void installsRawAndCompressedModelsAfterVerification() throws IOException {
        Path folder = temporary.getRoot().toPath();
        Path raw = folder.resolve("raw-model");
        ModelFiles.install(new ByteArrayInputStream(CONTENT), raw, false, CONTENT.length, SHA256);
        assertArrayEquals(CONTENT, Files.readAllBytes(raw));

        ByteArrayOutputStream archive = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(archive)) { gzip.write(CONTENT); }
        Path compressed = folder.resolve("compressed-model");
        ModelFiles.install(new ByteArrayInputStream(archive.toByteArray()), compressed, true, CONTENT.length, SHA256);
        assertArrayEquals(CONTENT, Files.readAllBytes(compressed));
    }

    @Test public void rejectsWrongOrIncompleteDownloadsWithoutReplacingInstalledFiles() throws IOException {
        Path target = temporary.newFile("installed").toPath();
        Files.write(target, CONTENT);
        for (byte[] invalid : new byte[][] { {1, 2, 3}, {1, 2}, {1, 2, 3, 4} }) {
            assertThrows(IOException.class,
                () -> ModelFiles.install(new ByteArrayInputStream(invalid), target, false, CONTENT.length, SHA256));
            assertArrayEquals(CONTENT, Files.readAllBytes(target));
            assertFalse(Files.exists(target.resolveSibling("installed.partial")));
        }
    }
}

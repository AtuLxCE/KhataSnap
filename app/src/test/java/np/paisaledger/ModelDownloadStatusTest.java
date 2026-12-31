package np.paisaledger;

import org.junit.Test;
import static org.junit.Assert.*;

public final class ModelDownloadStatusTest {
    @Test public void reportsDownloadProgressWithoutChangingInstalledModelNames() {
        var status = new ModelDownloads.Status(ModelDownloads.Model.DICTATION,
            ModelDownloads.State.DOWNLOADING, "Downloading", 5_000_000, 10_000_000);
        assertEquals(.5f, status.progress(), .0001f);
        assertEquals("5.0 / 10.0 MB", status.megabytes());
        assertEquals("tinyasr-english.tzf", ModelDownloads.SPEECH);
        assertEquals("tinyasr-vad.onnx", ModelDownloads.VAD);
    }

    @Test public void clampsInvalidProgress() {
        assertEquals(1f, new ModelDownloads.Status(ModelDownloads.Model.DICTATION,
            ModelDownloads.State.READY, "Installed", 200, 100).progress(), .0001f);
        assertEquals(0f, new ModelDownloads.Status(ModelDownloads.Model.DICTATION,
            ModelDownloads.State.MISSING, "Missing", -100, 0).progress(), .0001f);
    }
}

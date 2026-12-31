package np.paisaledger;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class ModelDownloadStatusTest {
    @Test public void sumsCompressedDictationPartsAndSmartDownload() {
        assertEquals(35_337_796L, ModelDownloads.Model.DICTATION.downloadBytes());
        assertEquals(1_099_627_808L, ModelDownloads.Model.SMART.downloadBytes());
    }

    @Test public void reportsTransferredMegabytesAndByteBasedProgress() {
        var status = status(12_500_000, 35_337_796);
        assertEquals("12.5 / 35.3 MB", status.megabytes());
        assertEquals(12_500_000f / 35_337_796f, status.progress(), .000001f);
    }

    @Test public void clampsInvalidAndOverCompleteByteCounts() {
        assertEquals(0f, status(-1, 100).progress(), 0f);
        assertEquals(1f, status(101, 100).progress(), 0f);
        assertEquals(0f, status(100, 0).progress(), 0f);
        assertEquals("0.0 / 0.0 MB", status(1, -1).megabytes());
    }

    @Test public void completedDownloadHasFullRingAndConsistentUnits() {
        assertEquals(1f, status(35_337_796, 35_337_796).progress(), 0f);
        assertEquals("35.3 / 35.3 MB", status(35_337_796, 35_337_796).megabytes());
        assertEquals("250.0 / 1099.6 MB", status(250_000_000, 1_099_627_808).megabytes());
    }

    private ModelDownloads.Status status(long downloaded, long total) {
        return new ModelDownloads.Status(ModelDownloads.Model.DICTATION,
            ModelDownloads.State.DOWNLOADING, "Downloading", downloaded, total);
    }
}

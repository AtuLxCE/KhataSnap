package np.paisaledger;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

public final class UpdateReleaseTest {
    private static final String TAG = "v0.5.0";
    private static final String MANUAL_ID = "np.paisaledger.manual";
    private static final String SHA = "ab".repeat(32);

    @Test public void selectsNewerBuildForInstalledEdition() throws JSONException {
        JSONObject manual = edition("manual", 8);
        JSONObject editions = new JSONObject().put(MANUAL_ID, manual)
            .put("np.paisaledger", edition("voice", 12));
        JSONObject manifest = new JSONObject().put("schemaVersion", 1).put("editions", editions);

        UpdateRelease update = UpdateRelease.select(manifest, TAG, MANUAL_ID, 7);
        assertEquals(new UpdateRelease(TAG, "KhataSnap-v0.5.0-manual.apk", 8, 100L, SHA), update);
        assertEquals(update, UpdateRelease.parse(update.toJson(), TAG, 7));
        assertNull(UpdateRelease.select(manifest, TAG, MANUAL_ID, 8));
        assertNull(UpdateRelease.select(manifest, TAG, MANUAL_ID, 9));
        assertNull(UpdateRelease.select(manifest, TAG, "np.paisaledger.smart", 7));
    }

    @Test public void rejectsFilesOutsideTheReleaseAndMalformedHashes() throws JSONException {
        JSONObject entry = edition("manual", 8);
        assertThrows(JSONException.class, () -> UpdateRelease.parse(entry, "v0.5.0/another", 7));
        entry.put("sha256", "bad");
        assertThrows(JSONException.class, () -> UpdateRelease.parse(entry, TAG, 7));
        entry.put("sha256", SHA).put("apk", "../KhataSnap-v0.5.0-manual.apk");
        assertThrows(JSONException.class, () -> UpdateRelease.parse(entry, TAG, 7));
    }

    @Test public void selectsSmallSingleAppUpdatesForTheOriginalPackage() throws JSONException {
        JSONObject entry = new JSONObject().put("versionCode", 11).put("apk", "KhataSnap-v0.5.1.apk")
            .put("size", 5_000_000L).put("sha256", SHA);
        JSONObject manifest = new JSONObject().put("schemaVersion", 1)
            .put("editions", new JSONObject().put("np.paisaledger", entry));
        var update = UpdateRelease.select(manifest, "v0.5.1", "np.paisaledger", 10);
        assertEquals("KhataSnap-v0.5.1.apk", update.apk());
        assertEquals(11, update.versionCode());
    }

    private static JSONObject edition(String edition, long version) throws JSONException {
        return new JSONObject().put("versionCode", version).put("apk", "KhataSnap-" + TAG + "-" + edition + ".apk")
            .put("size", 100L).put("sha256", SHA);
    }
}

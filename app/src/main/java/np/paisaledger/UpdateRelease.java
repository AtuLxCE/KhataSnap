package np.paisaledger;

import org.json.JSONException;
import org.json.JSONObject;

record UpdateRelease(String tag, String apk, long versionCode, long size, String sha256) {
    static final String REPO = "AtuLxCE/KhataSnap";

    static UpdateRelease select(JSONObject manifest, String tag, String applicationId, long installed)
        throws JSONException {
        if (manifest.getInt("schemaVersion") != 1) throw new JSONException("Unknown update format");
        JSONObject entry = manifest.getJSONObject("editions").optJSONObject(applicationId);
        return entry == null ? null : parse(entry, tag, installed);
    }

    static UpdateRelease parse(JSONObject entry, String tag, long installed) throws JSONException {
        long version = entry.getLong("versionCode");
        if (version <= installed) return null;
        String apk = entry.getString("apk");
        long size = entry.getLong("size");
        String sha256 = entry.getString("sha256");
        if (!tag.matches("v[0-9][A-Za-z0-9._-]*")
            || !apk.matches("KhataSnap-" + java.util.regex.Pattern.quote(tag) + "(?:-(manual|voice|smart))?\\.apk")
            || size <= 0 || !sha256.matches("[a-f0-9]{64}")) {
            throw new JSONException("Invalid update metadata");
        }
        return new UpdateRelease(tag, apk, version, size, sha256);
    }

    JSONObject toJson() throws JSONException {
        return new JSONObject().put("tag", tag).put("apk", apk).put("versionCode", versionCode)
            .put("size", size).put("sha256", sha256);
    }

    String downloadUrl() {
        return "https://github.com/" + REPO + "/releases/download/" + tag + "/" + apk;
    }
}

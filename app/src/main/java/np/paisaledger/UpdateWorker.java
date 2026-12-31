package np.paisaledger;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

public final class UpdateWorker extends Worker {
    private static final AtomicBoolean CHECKING = new AtomicBoolean();
    private static final String LATEST = "https://api.github.com/repos/" + UpdateRelease.REPO + "/releases/latest";

    public UpdateWorker(Context context, WorkerParameters params) {
        super(context, params);
    }

    @Override public Result doWork() {
        Context context = getApplicationContext();
        if (BuildConfig.DEBUG) return Result.success();
        if (getInputData().getBoolean("install", false)) {
            try {
                AppUpdates.stage(context, getInputData().getLong("downloadId", -1),
                    getInputData().getBoolean("manual", false), this::isStopped);
                return Result.success();
            } catch (IOException | SecurityException e) {
                android.util.Log.w("KhataSnapUpdates", "Could not stage update", e);
                AppUpdates.installFailed(context);
                return Result.failure();
            }
        }

        boolean manual = getInputData().getBoolean("manual", false);
        if ((!manual && !AppUpdates.autoEnabled(context)) || !CHECKING.compareAndSet(false, true)) {
            return Result.success();
        }
        SharedPreferences prefs = AppUpdates.prefs(context);
        prefs.edit().putString("checkStatus", "Checking for updates…")
            .putLong("checkedAt", System.currentTimeMillis()).apply();
        try {
            UpdateRelease release = latestRelease(context.getPackageName());
            if (isStopped()) return Result.success();
            AppUpdates.onCheck(context, release, manual);
            return Result.success();
        } catch (IOException | JSONException | IllegalArgumentException | IllegalStateException e) {
            prefs.edit().putString("checkStatus", "Update check failed. Try again later.").apply();
            return e instanceof IOException && getRunAttemptCount() < 2 ? Result.retry() : Result.failure();
        } finally {
            CHECKING.set(false);
        }
    }

    private static UpdateRelease latestRelease(String applicationId) throws IOException, JSONException {
        JSONObject latest = requestJson(LATEST, true);
        if (latest == null) return null;
        String tag = latest.getString("tag_name");
        if (!tag.matches("v[0-9][A-Za-z0-9._-]*")) throw new JSONException("Invalid release tag");
        JSONArray assets = latest.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if ("updates.json".equals(asset.getString("name")) && "uploaded".equals(asset.getString("state"))) {
                JSONObject metadata = requestJson("https://github.com/" + UpdateRelease.REPO
                    + "/releases/download/" + tag + "/updates.json", false);
                return UpdateRelease.select(metadata, tag, applicationId, BuildConfig.VERSION_CODE);
            }
        }
        return null;
    }

    private static JSONObject requestJson(String address, boolean acceptNotFound)
        throws IOException, JSONException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        try {
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(15_000);
            connection.setRequestProperty("User-Agent", "KhataSnap/" + BuildConfig.VERSION_NAME);
            if (acceptNotFound) connection.setRequestProperty("Accept", "application/vnd.github+json");
            int status = connection.getResponseCode();
            if (status == 404 && acceptNotFound) return null;
            if (status != 200) throw new IOException("Update endpoint returned HTTP " + status);
            try (InputStream input = connection.getInputStream()) {
                byte[] bytes = new byte[256 * 1024 + 1];
                int offset = 0;
                int read;
                while (offset < bytes.length && (read = input.read(bytes, offset, bytes.length - offset)) != -1) {
                    offset += read;
                }
                if (offset == bytes.length) throw new IOException("Update metadata is too large");
                return new JSONObject(new String(bytes, 0, offset, StandardCharsets.UTF_8));
            }
        } finally {
            connection.disconnect();
        }
    }
}

package np.paisaledger;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import androidx.core.content.pm.PackageInfoCompat;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

final class AppUpdates {
    static final String OPEN_UPDATES = "np.paisaledger.OPEN_UPDATES";
    private static final String DAILY = "update-daily";
    private static final String CHECK = "update-check";
    private static final String STAGE = "update-stage";
    private static final String CHANNEL = "app-updates";
    private static final int NOTIFICATION = 101;

    private AppUpdates() {}

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("app_updates", Context.MODE_PRIVATE);
    }

    static boolean autoEnabled(Context context) {
        return prefs(context).getBoolean("automatic", true);
    }

    static void onLaunch(Context context) {
        if (BuildConfig.DEBUG) return;
        if (autoEnabled(context)) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.KEEP,
                new PeriodicWorkRequest.Builder(UpdateWorker.class, 1, TimeUnit.DAYS)
                    .setInitialDelay(1, TimeUnit.DAYS).setConstraints(connected()).build());
            long age = System.currentTimeMillis() - prefs(context).getLong("checkedAt", 0);
            if (age < 0 || age >= TimeUnit.HOURS.toMillis(6)) check(context, false);
        }
        downloadCompleted(context, prefs(context).getLong("downloadId", -1));
    }

    static synchronized void setAutomatic(Context context, boolean enabled) {
        SharedPreferences prefs = prefs(context);
        prefs.edit().putBoolean("automatic", enabled).apply();
        if (enabled) {
            prefs.edit().remove("checkedAt").apply();
            onLaunch(context);
        } else {
            WorkManager.getInstance(context).cancelUniqueWork(DAILY);
            if (sessionId(context) < 0 && !prefs.getBoolean("manualDownload", false)) {
                removeDownload(context);
            }
            context.getSystemService(NotificationManager.class).cancel(NOTIFICATION);
        }
    }

    static void check(Context context, boolean manual) {
        WorkManager.getInstance(context).enqueueUniqueWork(CHECK, ExistingWorkPolicy.KEEP,
            new OneTimeWorkRequest.Builder(UpdateWorker.class).setConstraints(connected())
                .setInputData(new Data.Builder().putBoolean("manual", manual).build()).build());
    }

    private static Constraints connected() {
        return new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
    }

    static UpdateRelease release(Context context) {
        String stored = prefs(context).getString("release", null);
        if (stored == null) return null;
        try {
            JSONObject entry = new JSONObject(stored);
            return UpdateRelease.parse(entry, entry.getString("tag"), BuildConfig.VERSION_CODE);
        } catch (JSONException e) {
            return null;
        }
    }

    static synchronized void onCheck(Context context, UpdateRelease latest, boolean manual) throws JSONException {
        if (!manual && !autoEnabled(context)) return;
        SharedPreferences prefs = prefs(context);
        UpdateRelease current = release(context);
        if (current == null && sessionId(context) < 0) {
            removeDownload(context);
            prefs.edit().remove("release").apply();
        }
        if (latest != null && (current == null || latest.versionCode() > current.versionCode())
            && sessionId(context) < 0) {
            removeDownload(context);
            prefs.edit().putString("release", latest.toJson().toString()).remove("installStatus").apply();
        }
        UpdateRelease available = release(context);
        if (available != null && (autoEnabled(context) || manual)) {
            int download = downloadStatus(context);
            if (download == DownloadManager.STATUS_FAILED && sessionId(context) < 0) removeDownload(context);
            if (prefs.getLong("downloadId", -1) < 0) enqueueDownload(context, available, manual);
            downloadCompleted(context, prefs.getLong("downloadId", -1));
        }
        prefs.edit().putLong("checkedAt", System.currentTimeMillis())
            .putString("checkStatus", available == null ? "You're up to date." : "").apply();
    }

    private static void enqueueDownload(Context context, UpdateRelease release, boolean manual) {
        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(release.downloadUrl()))
            .setTitle("KhataSnap " + release.tag())
            .setAllowedOverMetered(false)
            .setAllowedOverRoaming(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, release.apk());
        long id = downloads(context).enqueue(request);
        prefs(context).edit().putLong("downloadId", id).putBoolean("manualDownload", manual)
            .remove("installStatus").apply();
    }

    static synchronized void downloadCompleted(Context context, long id) {
        if (id < 0 || id != prefs(context).getLong("downloadId", -1) || release(context) == null) return;
        int status = downloadStatus(context);
        if (status == DownloadManager.STATUS_SUCCESSFUL) queueInstall(context, id, false);
        if (status == DownloadManager.STATUS_FAILED) {
            prefs(context).edit().putString("installStatus", "downloadFailed").apply();
        }
    }

    private static DownloadManager downloads(Context context) {
        return context.getSystemService(DownloadManager.class);
    }

    private static int downloadStatus(Context context) {
        long id = prefs(context).getLong("downloadId", -1);
        if (id < 0) return 0;
        try (Cursor cursor = downloads(context).query(new DownloadManager.Query().setFilterById(id))) {
            return cursor != null && cursor.moveToFirst()
                ? cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                : DownloadManager.STATUS_FAILED;
        }
    }

    private static void removeDownload(Context context) {
        SharedPreferences prefs = prefs(context);
        long id = prefs.getLong("downloadId", -1);
        if (id >= 0) downloads(context).remove(id);
        prefs.edit().remove("downloadId").remove("manualDownload").remove("installStatus").apply();
    }

    static void requestInstall(Context context) {
        PendingIntent confirmation = confirmation(context);
        if (confirmation != null) {
            try {
                confirmation.send();
                return;
            } catch (PendingIntent.CanceledException ignored) {
                // The worker can rebuild the session from the downloaded APK.
            }
        }
        long id = prefs(context).getLong("downloadId", -1);
        if (id >= 0) queueInstall(context, id, true);
    }

    private static void queueInstall(Context context, long id, boolean manual) {
        WorkManager.getInstance(context).enqueueUniqueWork(STAGE, ExistingWorkPolicy.KEEP,
            new OneTimeWorkRequest.Builder(UpdateWorker.class)
                .setInputData(new Data.Builder().putBoolean("install", true).putLong("downloadId", id)
                    .putBoolean("manual", manual).build()).build());
    }

    private static boolean mayInstall(Context context, long id, boolean manual) {
        SharedPreferences prefs = prefs(context);
        return id == prefs.getLong("downloadId", -1)
            && (manual || autoEnabled(context) || prefs.getBoolean("manualDownload", false));
    }

    static void stage(Context context, long id, boolean manual, BooleanSupplier stopped) throws IOException {
        SharedPreferences prefs = prefs(context);
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        UpdateRelease release;
        synchronized (AppUpdates.class) {
            release = release(context);
            if (!mayInstall(context, id, manual) || release == null
                || downloadStatus(context) != DownloadManager.STATUS_SUCCESSFUL) return;
            String state = prefs.getString("installStatus", "");
            int previous = sessionId(context);
            if (previous >= 0) {
                PackageInstaller.SessionInfo info = installer.getSessionInfo(previous);
                if (info != null) {
                    boolean lostConfirmation = "approval".equals(state) && confirmation(context) == null;
                    if (info.isSealed() && !lostConfirmation) return;
                    installer.abandonSession(previous);
                }
                prefs.edit().remove("sessionId").remove("installStatus").apply();
            }
            if (!manual && "failed".equals(state)) return;
            if (!context.getPackageManager().canRequestPackageInstalls()) {
                if (!"permission".equals(state)) {
                    prefs.edit().putString("installStatus", "permission").apply();
                    notifyUser(context, "Allow app installs to finish updating KhataSnap.");
                }
                return;
            }
            prefs.edit().putString("installStatus", "staging").apply();
        }

        File folder = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        PackageInfo apk = folder == null ? null : context.getPackageManager()
            .getPackageArchiveInfo(new File(folder, release.apk()).getAbsolutePath(), 0);
        if (apk == null || !context.getPackageName().equals(apk.packageName)
            || PackageInfoCompat.getLongVersionCode(apk) != release.versionCode()) {
            discardInvalid(context, id);
            return;
        }

        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());
        params.setSize(release.size());
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int sessionId;
        synchronized (AppUpdates.class) {
            if (stopped.getAsBoolean() || !mayInstall(context, id, manual)) return;
            sessionId = installer.createSession(params);
            prefs.edit().putInt("sessionId", sessionId).apply();
        }
        boolean committed = false;
        try (PackageInstaller.Session session = installer.openSession(sessionId)) {
            MessageDigest digest = sha256();
            long copied = 0;
            try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(
                    downloads(context).openDownloadedFile(id));
                 OutputStream output = session.openWrite("base.apk", 0, release.size())) {
                byte[] buffer = new byte[128 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    if (stopped.getAsBoolean()) return;
                    copied += read;
                    if (copied > release.size()) break;
                    digest.update(buffer, 0, read);
                    output.write(buffer, 0, read);
                }
                if (copied == release.size()) session.fsync(output);
            }
            if (copied != release.size() || !release.sha256().equals(hex(digest.digest()))) {
                discardInvalid(context, id);
                return;
            }
            synchronized (AppUpdates.class) {
                if (stopped.getAsBoolean() || !mayInstall(context, id, manual)) return;
                prefs.edit().putString("installStatus", "installing").apply();
                Intent callback = new Intent(context, UpdateReceiver.class).setAction(UpdateReceiver.INSTALL_STATUS);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                PendingIntent result = PendingIntent.getBroadcast(context, sessionId, callback, flags);
                session.commit(result.getIntentSender());
                committed = true;
            }
        } finally {
            if (!committed) {
                installer.abandonSession(sessionId);
                SharedPreferences.Editor edit = prefs.edit().remove("sessionId");
                if ("staging".equals(prefs.getString("installStatus", ""))) edit.remove("installStatus");
                edit.apply();
            }
        }
    }

    private static synchronized void discardInvalid(Context context, long id) {
        if (id == prefs(context).getLong("downloadId", -1)) {
            removeDownload(context);
            prefs(context).edit().putString("installStatus", "invalid").apply();
            notifyUser(context, "The update could not be verified. Check for updates to try again.");
        }
    }

    static synchronized void installFailed(Context context) {
        prefs(context).edit().putString("installStatus", "failed").remove("sessionId").apply();
        notifyUser(context, "KhataSnap could not install the update.");
    }

    private static int sessionId(Context context) {
        return prefs(context).getInt("sessionId", -1);
    }

    static PendingIntent confirmation(Context context) {
        return PendingIntent.getActivity(context, sessionId(context),
            new Intent(context, UpdateConfirmationActivity.class),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_NO_CREATE);
    }

    static synchronized void installResult(Context context, Intent intent) {
        int session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
        if (session < 0 || session != sessionId(context)) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent system = androidx.core.content.IntentCompat.getParcelableExtra(
                intent, Intent.EXTRA_INTENT, Intent.class);
            if (system == null) {
                installFailed(context);
                return;
            }
            Intent confirmation = new Intent(context, UpdateConfirmationActivity.class)
                .putExtra(Intent.EXTRA_INTENT, system);
            PendingIntent.getActivity(context, session, confirmation,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            prefs(context).edit().putString("installStatus", "approval").apply();
            notifyUser(context, "The update is ready to install.");
            return;
        }
        PendingIntent confirmation = confirmation(context);
        if (confirmation != null) confirmation.cancel();
        if (status == PackageInstaller.STATUS_SUCCESS) {
            removeDownload(context);
            prefs(context).edit().remove("release").remove("sessionId").remove("checkStatus").apply();
            context.getSystemService(NotificationManager.class).cancel(NOTIFICATION);
        } else {
            installFailed(context);
        }
    }

    static String status(Context context) {
        SharedPreferences prefs = prefs(context);
        UpdateRelease release = release(context);
        String check = prefs.getString("checkStatus", "");
        if (release == null) return check.isEmpty() ? "Check for the latest release." : check;
        String status = switch (prefs.getString("installStatus", "")) {
            case "permission" -> "Allow KhataSnap to install this update.";
            case "staging" -> "Verifying the downloaded update…";
            case "installing" -> "Installing…";
            case "approval" -> "Ready to install.";
            case "invalid" -> "Verification failed. Check for updates to download again.";
            case "failed" -> "Installation failed or was canceled. You can try again.";
            case "downloadFailed" -> "Download failed. Check for updates to try again.";
            default -> switch (downloadStatus(context)) {
                case DownloadManager.STATUS_SUCCESSFUL -> "Ready to install.";
                case DownloadManager.STATUS_FAILED -> "Download failed. Check for updates to try again.";
                case 0 -> "Check for updates to download.";
                default -> "Downloading on an unmetered connection when available.";
            };
        };
        return release.tag() + " · " + android.text.format.Formatter.formatFileSize(context, release.size())
            + "\n" + status + (check.isEmpty() ? "" : "\n" + check);
    }

    static boolean readyToInstall(Context context) {
        String state = prefs(context).getString("installStatus", "");
        return release(context) != null && downloadStatus(context) == DownloadManager.STATUS_SUCCESSFUL
            && !"installing".equals(state) && !"staging".equals(state);
    }

    static boolean shouldPrompt(Context context) {
        UpdateRelease release = release(context);
        SharedPreferences prefs = prefs(context);
        String state = prefs.getString("installStatus", "");
        if (release == null || (!autoEnabled(context) && !prefs.getBoolean("manualDownload", false))
            || (!"permission".equals(state) && !"approval".equals(state))) return false;
        String prompt = release.versionCode() + ":" + state;
        if (prompt.equals(prefs.getString("lastPrompt", ""))) return false;
        prefs.edit().putString("lastPrompt", prompt).apply();
        return true;
    }

    // Notification permission is declared only in release; the runtime check below is required on API 33+.
    @SuppressLint("NotificationPermission")
    private static void notifyUser(Context context, String message) {
        if (BuildConfig.DEBUG) return;
        if (Build.VERSION.SDK_INT >= 33
            && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(context, MainActivity.class).setAction(OPEN_UPDATES)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent content = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE);
        manager.notify(NOTIFICATION, new Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("KhataSnap update")
            .setContentText(message).setStyle(new Notification.BigTextStyle().bigText(message))
            .setContentIntent(content).setAutoCancel(true).build());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return result.toString();
    }
}

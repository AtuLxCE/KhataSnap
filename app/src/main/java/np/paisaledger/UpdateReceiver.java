package np.paisaledger;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class UpdateReceiver extends BroadcastReceiver {
    static final String INSTALL_STATUS = "np.paisaledger.INSTALL_STATUS";

    @Override public void onReceive(Context context, Intent intent) {
        if (INSTALL_STATUS.equals(intent.getAction())) AppUpdates.installResult(context, intent);
    }

    public static final class DownloadComplete extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) {
                AppUpdates.downloadCompleted(context, intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1));
            }
        }
    }
}

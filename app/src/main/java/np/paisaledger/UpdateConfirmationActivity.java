package np.paisaledger;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import androidx.core.content.IntentCompat;

public final class UpdateConfirmationActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Intent confirmation = IntentCompat.getParcelableExtra(getIntent(), Intent.EXTRA_INTENT, Intent.class);
        try {
            if (confirmation != null) startActivity(confirmation);
        } catch (ActivityNotFoundException e) {
            AppUpdates.installFailed(this);
        } finally {
            finish();
        }
    }
}

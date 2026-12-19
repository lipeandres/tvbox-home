package local.tvbox.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

/** PackageInstaller status (confirm dialog or failure), and restoring the default home after an update. */
public class UpdateReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        // While the app is being replaced there is no custom home, and the box can fall back to Google TV.
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) {
            if (HomeFixer.wanted(c) && !HomeFixer.isDefault(c)) {
                PendingResult r = goAsync();
                HomeFixer.makeDefault(c, r::finish);
            }
            return;
        }
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1);
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (st != PackageInstaller.STATUS_SUCCESS) {
            Toast.makeText(c, "Update failed: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),
                Toast.LENGTH_LONG).show();
        }
    }
}

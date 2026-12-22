package org.visadahyu.lab.installsource;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/**
 * What Android answers a session of {@link InstallSourceAct}: "act &lt;case&gt; result answer=asks" where the person must
 * confirm, whose screen it opens, then "answer=installed" or "answer=failed status=N".
 */
public final class InstallSourceResult extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String name = String.valueOf(intent.getStringExtra("case"));
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            InstallSourceAct screen = InstallSourceAct.shown.get();
            InstallSourceAct.line(name, "result answer=asks");
            try {
                if (screen != null) screen.startActivity(confirm);
                else context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException e) {
                InstallSourceAct.line(name, "result answer=not-asked " + InstallSourceAct.error(e));
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            InstallSourceAct.line(name, "result answer=installed");
        } else {
            InstallSourceAct.line(name, "result answer=failed status=" + status + " message="
                    + String.valueOf(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)).replaceAll("\\s+", "_"));
        }
    }
}

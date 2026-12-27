package org.visadahyu.lab.opswatch;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;

/**
 * The app's one screen, empty. run.sh opens it with an act (the extras "act" and "case"):
 * - "read": the four ops of each package of the extra "packages" (comma-separated), and when each was installed;
 * - "open": Android's page of the extra "action" for the package "target", as the guided check of ADR 0059 would open it,
 *   and stays behind it, so that Back returns here.
 * Its opening alone starts the process, and with it the watcher (OpsWatchApp).
 */
public final class OpsWatchAct extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Android may create the activity again: an act runs once.
        if (state != null) return;
        String act = String.valueOf(getIntent().getStringExtra("act"));
        String name = String.valueOf(getIntent().getStringExtra("case"));
        try {
            if (act.equals("open")) {
                String target = "package:" + getIntent().getStringExtra("target");
                startActivity(new Intent(getIntent().getStringExtra("action"), Uri.parse(target)));
                OpsWatchApp.out("opened case=" + name + " at=" + System.currentTimeMillis());
            } else if (act.equals("read")) {
                String[] packages = String.valueOf(getIntent().getStringExtra("packages")).split(",");
                OpsWatchApp.READS.execute(() -> {
                    for (String one : packages) {
                        for (String op : OpsWatchApp.FOUR) OpsWatchApp.read(this, "asked", op, one);
                        installed(one);
                    }
                    OpsWatchApp.out("done case=" + name + " act=read");
                });
            }
        } catch (RuntimeException e) {
            OpsWatchApp.out("failed case=" + name + " act=" + act + " error=" + OpsWatchApp.word(e));
        }
    }

    /** When the package was first installed and last updated: what shows a reinstall, which no callback tells. */
    private void installed(String name) {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(name, 0);
            OpsWatchApp.out("installed pkg=" + name + " first=" + info.firstInstallTime + " updated=" + info.lastUpdateTime);
        } catch (PackageManager.NameNotFoundException e) {
            OpsWatchApp.out("installed pkg=" + name + " first=absent updated=absent");
        }
    }
}

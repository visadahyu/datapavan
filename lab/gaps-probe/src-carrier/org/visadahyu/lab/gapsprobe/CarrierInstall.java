package org.visadahyu.lab.gapsprobe;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import java.io.File;

/**
 * adb-trace (M3, the maintainer's decision on the review's M-4, 2026-12-13): the installers control
 * (lab/gaps-probe/build.sh --installers) is also the carrier of the fixture. It carries the fixture's APK as an asset
 * (assets/gaps-fixture.apk, the bytes of build/gaps-fixture/gaps-fixture.apk), and this activity hands it to Android's
 * package installer as a user's file manager does, with a content URI of its own provider and read access (ACTION_VIEW
 * with the APK's type), so that the fixture is a sideloaded app in both ways, to which restricted settings apply from
 * Android 13. Only the installers control's build compiles this source (src-carrier); the probe and its other builds
 * do not hold it. One line, "adb-trace &lt;step&gt; install uri=.. type=.. bytes=N sha256=&lt;hex&gt; can_request=..
 * answer=opened|refused ..", under the probe's tag.
 */
public final class CarrierInstall extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String step = getIntent().getStringExtra("step");
        if (step == null || step.isEmpty()) step = "sideload";
        try {
            File file = CarrierApkProvider.copy(this);
            String head = "install uri=" + CarrierApkProvider.URI + " type=" + CarrierApkProvider.TYPE + " bytes=" + file.length()
                    + " sha256=" + CarrierApkProvider.sha256(file) + " can_request=" + getPackageManager().canRequestPackageInstalls();
            Intent view = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(CarrierApkProvider.URI, CarrierApkProvider.TYPE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivity(view);
                GapsProbe.out("adb-trace", step, head + " answer=opened");
            } catch (Exception e) {
                GapsProbe.out("adb-trace", step, head + " answer=refused " + VpnOwner.error(e));
            }
        } catch (Exception e) {
            GapsProbe.out("adb-trace", step, "install uri=" + CarrierApkProvider.URI + " answer=refused " + VpnOwner.error(e));
        }
    }
}

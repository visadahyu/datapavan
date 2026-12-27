package org.visadahyu.lab.shapesapp;

import android.os.Build;

/** The ordinary build's screen (build.sh): it runs on an emulator alone. */
public final class ShapesRecorderActivity extends ShapesRecorderScreen {
    @Override boolean here() {
        return emulator();
    }

    @Override String elsewhere() {
        return "This app of the lab runs on an emulator only.";
    }

    static boolean emulator() {
        return Build.HARDWARE.equals("ranchu") || Build.HARDWARE.equals("goldfish");
    }
}

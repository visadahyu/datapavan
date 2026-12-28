package org.visadahyu.lab.shapesapp;

import android.os.Build;

/** The phone's build's screen (build-phone.sh): it runs on the lab's one phone, by its model, and on nothing else, an emulator neither. */
public final class ShapesRecorderPhoneActivity extends ShapesRecorderScreen {
    @Override boolean here() {
        return Build.MODEL.equals("SM-A405FN");
    }

    @Override String elsewhere() {
        return "This app of the lab runs on one phone of the lab only.";
    }
}

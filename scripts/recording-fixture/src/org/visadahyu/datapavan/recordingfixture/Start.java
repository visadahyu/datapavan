package org.visadahyu.datapavan.recordingfixture;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.util.Log;

/** Asks Android for a screen projection and hands Android's answer to {@link Record}, which starts it. */
public final class Start extends Activity {
    static final String TAG = "DatapavanRecordingFixture";

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        MediaProjectionManager projections = getSystemService(MediaProjectionManager.class);
        startActivityForResult(projections.createScreenCaptureIntent(), 1);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        Log.i(TAG, "projection answer " + result);
        if (result == RESULT_OK && data != null) {
            startForegroundService(new Intent(this, Record.class).putExtra(Record.EXTRA_RESULT, result).putExtra(Record.EXTRA_DATA, data));
        }
        finish();
    }
}

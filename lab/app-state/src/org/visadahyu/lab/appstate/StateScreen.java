package org.visadahyu.lab.appstate;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

/** The asked app's screen: each step of its life is said with its time. `--es do shown` starts its service, `pip` makes it a small window. */
public class StateScreen extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        App.say("create");
        TextView text = new TextView(this);
        text.setText(getPackageName());
        setContentView(text);
        told(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        told(intent);
    }

    private void told(Intent intent) {
        String what = String.valueOf(intent.getStringExtra("do"));
        if (what.equals("shown")) startForegroundService(new Intent(this, Shown.class));
        if (what.equals("unshown")) stopService(new Intent(this, Shown.class));
        if (what.equals("pip")) getWindow().getDecorView().postDelayed(() -> App.say("pip-" + enterPictureInPictureMode(new PictureInPictureParams.Builder().build())), 1000);
    }

    @Override protected void onStart() { super.onStart(); App.say("start"); }
    @Override protected void onResume() { super.onResume(); App.say("resume"); }
    @Override protected void onPause() { super.onPause(); App.say("pause"); }
    @Override protected void onStop() { super.onStop(); App.say("stop"); }
}

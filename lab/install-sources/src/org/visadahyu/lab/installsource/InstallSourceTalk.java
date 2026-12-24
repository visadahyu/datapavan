package org.visadahyu.lab.installsource;

import android.app.Activity;
import android.os.Bundle;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;

/**
 * The lab's app with a screen (talker/AndroidManifest.xml): sends "count" datagrams of 200 bytes, one each half second, to port 9
 * of the address in "to", where nothing listens. What it sent is one line of logcat.
 */
public final class InstallSourceTalk extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) return;
        String name = String.valueOf(getIntent().getStringExtra("case"));
        String to = String.valueOf(getIntent().getStringExtra("to"));
        int count = getIntent().getIntExtra("count", 10);
        new Thread(() -> {
            int sent = 0;
            try (DatagramSocket socket = new DatagramSocket()) {
                InetAddress address = InetAddress.getByName(to);
                for (int i = 0; i < count; i++) {
                    socket.send(new DatagramPacket(new byte[200], 200, address, 9));
                    sent++;
                    Thread.sleep(500);
                }
                InstallSourceAct.line(name, "talk answer=sent count=" + sent);
            } catch (Throwable t) {
                InstallSourceAct.line(name, "talk answer=failed count=" + sent + " " + InstallSourceAct.error(t));
            }
        }, "install-source-talk").start();
    }
}

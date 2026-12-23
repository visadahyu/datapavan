package org.visadahyu.lab.connfixture;

import android.content.Context;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;

/**
 * This app's role ({@link ConnRole}), one for the process, as the run's extras ask for it. One line for each thing it does goes to
 * the device's log under the tag ConnFixture:
 *
 *   run=R role=N uid=U at=MS up=MS awake=MS kind=open|beat|talk|tick|message|closed|fetched|shown|left|refused ...
 *
 * {@code at} is the wall clock, {@code up} the time since the device started and {@code awake} the part of it the device was
 * awake: their difference grows only while it sleeps.
 */
final class ConnWork implements ConnRole.Phone {
    static final String TAG = "ConnFixture";
    // Linux's own numbers (tcp(7), linux/tcp.h), which Android's SDK does not name.
    private static final int TCP_KEEPIDLE = 4;
    private static final int TCP_KEEPINTVL = 5;

    private static ConnRole running;
    /** How often the app came to the screen: its first time there is no return to it. */
    private static int screens;
    private final String head;

    private ConnWork(Map<String, String> asked) {
        head = "run=" + asked.get("run") + " role=" + asked.get("role") + " uid=" + Process.myUid();
    }

    /** The extras that are words, as the run gives them. */
    static Map<String, String> asked(Bundle extras) {
        Map<String, String> asked = new HashMap<>();
        for (String key : extras.keySet()) {
            String value = extras.getString(key);
            if (value != null) asked.put(key, value);
        }
        return asked;
    }

    /** Starts the role on a thread of its own, once in the life of the process. */
    static synchronized void start(Context context, Map<String, String> asked) {
        ConnWork work = new ConnWork(asked);
        if (!ConnFlags.allowed()) {
            work.out("kind=refused why=not-an-emulator");
            return;
        }
        if (running != null) return;
        // As an app that keeps a connection holds the device awake for it; Doze ignores it for an app it restricts.
        context.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "connfixture:role").acquire();
        running = new ConnRole(asked, certificate(context), SystemClock::elapsedRealtime, work);
        new Thread(running, "fixture-role").start();
        if ("1".equals(asked.get("beside"))) {
            // A player: its buffer filled by large answers on a connection of its own to the same place, numbered from 100.
            Map<String, String> stream = new HashMap<>(asked);
            stream.keySet().removeAll(java.util.List.of("quiet", "every"));
            stream.putAll(Map.of("do", "stream", "every", "10", "size", "160000", "first", "100"));
            new Thread(new ConnRole(stream, certificate(context), SystemClock::elapsedRealtime, work), "fixture-beside").start();
        }
    }

    /** The app is on the screen, for the first time or again. */
    static synchronized void shown(Map<String, String> asked) {
        new ConnWork(asked).out("kind=shown");
        if (screens++ > 0 && running != null) running.visited();
    }

    /** One small request, as an app does that a push woke; on the caller's thread. */
    static void fetch(Context context, Map<String, String> asked) {
        ConnWork work = new ConnWork(asked);
        if (!ConnFlags.allowed()) {
            work.out("kind=refused why=not-an-emulator");
            return;
        }
        try {
            work.out("kind=fetched size=" + new ConnRole(asked, certificate(context), SystemClock::elapsedRealtime, work).fetch());
        } catch (IOException e) {
            work.out("kind=fetched size=0 error=" + ConnRole.error(e));
        }
    }

    /** The app's screen was left. */
    static void left(Map<String, String> asked) {
        new ConnWork(asked).out("kind=left");
    }

    static synchronized void stop() {
        if (running != null) running.stop();
        running = null;
    }

    /** The lab's certificate, which the build put in the APK. */
    private static byte[] certificate(Context context) {
        try (InputStream in = context.getAssets().open("lab.crt")) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) all.write(buffer, 0, n);
            return all.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void out(String line) {
        Log.i(TAG, head + " at=" + System.currentTimeMillis() + " up=" + SystemClock.elapsedRealtime()
                + " awake=" + SystemClock.uptimeMillis() + " " + line);
    }

    @Override
    public void stackKeepsAlive(Socket socket, int seconds) throws IOException {
        socket.setKeepAlive(true);
        // The same socket by another descriptor: its options are the connection's.
        try (ParcelFileDescriptor same = ParcelFileDescriptor.fromSocket(socket)) {
            Os.setsockoptInt(same.getFileDescriptor(), OsConstants.IPPROTO_TCP, TCP_KEEPIDLE, seconds);
            Os.setsockoptInt(same.getFileDescriptor(), OsConstants.IPPROTO_TCP, TCP_KEEPINTVL, seconds);
        } catch (ErrnoException e) {
            throw new IOException(e);
        }
    }
}

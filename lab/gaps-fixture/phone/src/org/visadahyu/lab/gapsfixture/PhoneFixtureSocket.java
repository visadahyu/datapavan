package org.visadahyu.lab.gapsfixture;

import android.system.ErrnoException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * loopback's step by an app without the INTERNET permission: a socket to 127.0.0.1, on the port where the lab's probe listened a
 * moment before. Android refuses such an app the socket itself (EPERM); any other end, a connection refused among them, means
 * that a socket was opened, and is said so. It sends nothing.
 */
final class PhoneFixtureSocket {
    private static final int PORT = 8794;

    private PhoneFixtureSocket() {}

    static void attempt() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), PORT), 5_000);
            PhoneFixture.out("socket v4 answer=opened errno=none");
        } catch (Exception e) {
            // Java names the call that failed: "socket failed: EPERM (Operation not permitted)".
            String message = "";
            for (Throwable t = e; t != null; t = t.getCause()) if (t instanceof ErrnoException) message = String.valueOf(t.getMessage());
            boolean atSocket = message.startsWith("socket failed: ");
            String errno = message.replaceAll("^.*failed: (E[A-Z0-9]+)\\b.*$", "$1");
            PhoneFixture.out("socket v4 answer=" + (atSocket ? "refused" : "opened") + " errno=" + (errno.matches("E[A-Z0-9]+") ? errno : "none")
                    + " error=" + e.getClass().getSimpleName());
        }
    }
}

package org.visadahyu.lab.gapsfixture;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * loopback's step by an app without the INTERNET permission: a socket to 127.0.0.1, on the port where the lab's probe listened a
 * moment before. Android refuses such an app the socket itself (EPERM); a connection that came, or was refused, means that a socket
 * was opened, and is said so. It sends nothing.
 */
final class PhoneFixtureSocket {
    private static final int PORT = 8794;

    private PhoneFixtureSocket() {}

    static void attempt() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), PORT), 5_000);
            PhoneFixture.out("socket v4 answer=opened errno=none");
        } catch (Exception e) {
            PhoneFixture.out("socket v4 " + SocketAnswer.of(e) + " error=" + e.getClass().getSimpleName());
        }
    }
}

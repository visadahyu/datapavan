package android.net.netlink;

import android.net.util.SocketUtils;
import android.system.ErrnoException;
import android.util.Log;
import java.io.FileDescriptor;
import java.io.IOException;
import java.net.InetSocketAddress;

/** A maker's own body: closed by the method that asks, not by the question. */
public class InetDiagMessage {
    public static int getConnectionOwnerUid(int protocol, InetSocketAddress local, InetSocketAddress remote) {
        try {
            final FileDescriptor fd = NetlinkSocket.forProto(4);
            NetlinkSocket.connectToKernel(fd);
            return lookupUid(protocol, local, remote, fd);
        } catch (ErrnoException | IllegalArgumentException e) {
            Log.e("InetDiagMessage", e.toString());
        }
        return -1;
    }

    private static int lookupUid(int protocol, InetSocketAddress local, InetSocketAddress remote, FileDescriptor fd)
            throws ErrnoException {
        try {
            return NetlinkSocket.sendMessage(fd, new byte[protocol]);
        } finally {
            try {
                SocketUtils.closeSocket(fd);
            } catch (IOException e) {
                Log.e("InetDiagMessage", e.toString());
            }
        }
    }
}

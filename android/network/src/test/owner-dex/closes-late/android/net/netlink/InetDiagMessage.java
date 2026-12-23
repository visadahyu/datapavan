package android.net.netlink;

import android.net.util.SocketUtils;
import android.system.ErrnoException;
import android.util.Log;
import java.io.FileDescriptor;
import java.io.IOException;
import java.net.InetSocketAddress;

/** A maker's own body: closed only where the question failed. */
public class InetDiagMessage {
    public static int getConnectionOwnerUid(int protocol, InetSocketAddress local, InetSocketAddress remote) {
        FileDescriptor fd = null;
        try {
            fd = NetlinkSocket.forProto(4);
            NetlinkSocket.connectToKernel(fd);
            return lookupUid(protocol, local, remote, fd);
        } catch (ErrnoException | IllegalArgumentException e) {
            try {
                SocketUtils.closeSocket(fd);
            } catch (IOException ignored) {
                Log.e("InetDiagMessage", e.toString());
            }
        }
        return -1;
    }

    private static int lookupUid(int protocol, InetSocketAddress local, InetSocketAddress remote, FileDescriptor fd)
            throws ErrnoException {
        return NetlinkSocket.sendMessage(fd, new byte[protocol]);
    }
}

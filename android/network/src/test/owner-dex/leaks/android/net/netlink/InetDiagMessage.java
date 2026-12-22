package android.net.netlink;

import android.system.ErrnoException;
import android.util.Log;
import java.io.FileDescriptor;
import java.net.InetSocketAddress;

/** The question as Android 10's first releases ask it (android-10.0.0_r1 to r29): the descriptor is never closed. */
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
        return NetlinkSocket.sendMessage(fd, new byte[protocol]);
    }
}

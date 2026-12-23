package android.net.netlink;

import android.net.util.SocketUtils;
import android.system.ErrnoException;
import android.util.Log;
import java.io.FileDescriptor;
import java.net.InetSocketAddress;

/** A maker's own body: the descriptor goes to a method the reader does not know. */
public class InetDiagMessage {
    public static int getConnectionOwnerUid(int protocol, InetSocketAddress local, InetSocketAddress remote) {
        try {
            final FileDescriptor fd = NetlinkSocket.forProto(4);
            NetlinkSocket.connectToKernel(fd);
            final int uid = lookupUid(protocol, local, remote, fd);
            SocketUtils.giveBack(fd);
            return uid;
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

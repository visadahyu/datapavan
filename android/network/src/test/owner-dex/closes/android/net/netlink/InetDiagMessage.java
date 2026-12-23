package android.net.netlink;

import android.net.util.SocketUtils;
import android.system.ErrnoException;
import android.util.Log;
import java.io.FileDescriptor;
import java.io.IOException;
import java.net.InetSocketAddress;

/** The question as Google fixed it (android-10.0.0_r30 and Android 11): closed in a finally. */
public class InetDiagMessage {
    public static int getConnectionOwnerUid(int protocol, InetSocketAddress local, InetSocketAddress remote) {
        int uid = -1;
        FileDescriptor fd = null;
        try {
            fd = NetlinkSocket.forProto(4);
            NetlinkSocket.connectToKernel(fd);
            uid = lookupUid(protocol, local, remote, fd);
        } catch (ErrnoException | IllegalArgumentException e) {
            Log.e("InetDiagMessage", e.toString());
        } finally {
            if (fd != null) {
                try {
                    SocketUtils.closeSocket(fd);
                } catch (IOException e) {
                    Log.e("InetDiagMessage", e.toString());
                }
            }
        }
        return uid;
    }

    private static int lookupUid(int protocol, InetSocketAddress local, InetSocketAddress remote, FileDescriptor fd)
            throws ErrnoException {
        return NetlinkSocket.sendMessage(fd, new byte[protocol]);
    }
}

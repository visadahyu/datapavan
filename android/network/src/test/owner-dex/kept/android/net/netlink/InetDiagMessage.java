package android.net.netlink;

import android.system.ErrnoException;
import android.util.Log;
import java.io.FileDescriptor;
import java.net.InetSocketAddress;

/** A maker's own body: one descriptor opened once and kept for every question. */
public class InetDiagMessage {
    private static FileDescriptor kept;

    public static int getConnectionOwnerUid(int protocol, InetSocketAddress local, InetSocketAddress remote) {
        try {
            if (kept == null) {
                kept = NetlinkSocket.forProto(4);
                NetlinkSocket.connectToKernel(kept);
            }
            return lookupUid(protocol, local, remote, kept);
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

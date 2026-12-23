package android.net.netlink;

import android.system.ErrnoException;
import android.system.Os;
import java.io.FileDescriptor;

public class NetlinkSocket {
    public static FileDescriptor forProto(int protocol) throws ErrnoException {
        final FileDescriptor fd = Os.socket(16, 2, protocol);
        Os.setsockoptInt(fd, 1, 8, 65536);
        return fd;
    }

    public static void connectToKernel(FileDescriptor fd) throws ErrnoException {
        Os.connect(fd, null);
    }

    public static int sendMessage(FileDescriptor fd, byte[] bytes) throws ErrnoException {
        return Os.write(fd, bytes, 0, bytes.length);
    }
}

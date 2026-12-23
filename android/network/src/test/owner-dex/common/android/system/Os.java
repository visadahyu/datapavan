package android.system;

import java.io.FileDescriptor;
import java.net.SocketAddress;

public class Os {
    public static native FileDescriptor socket(int domain, int type, int protocol) throws ErrnoException;

    public static native void setsockoptInt(FileDescriptor fd, int level, int option, int value) throws ErrnoException;

    public static native void connect(FileDescriptor fd, SocketAddress address) throws ErrnoException;

    public static native int write(FileDescriptor fd, byte[] bytes, int offset, int count) throws ErrnoException;
}

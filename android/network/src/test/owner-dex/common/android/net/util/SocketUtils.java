package android.net.util;

import java.io.FileDescriptor;
import java.io.IOException;

public class SocketUtils {
    public static native void closeSocket(FileDescriptor fd) throws IOException;

    /** A name the reader does not know, for the body that is neither Google's leaking one nor its fixed one. */
    public static native void giveBack(FileDescriptor fd);
}

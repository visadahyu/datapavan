package org.visadahyu.lab.gapsfixture;

/**
 * What a failed connection says of the socket itself, from the words of the failure and of its causes: Android names the call that failed and its
 * errno, "socket failed: EPERM (Operation not permitted)" where no socket was given, and "failed to connect to ...: connect failed: ECONNREFUSED ..."
 * where one was. On Android 11 the first comes as a new SocketException without its cause (seen in the dry visit of 2026-12-22, which took it
 * for a socket opened), so the words are read, not the cause's class. Words that name neither are unknown, and never a socket opened.
 * It has nothing of Android's, so the lab's tools test it (lab/gaps-tools/build.sh), and calls nothing but String's methods, which the phone's build allows.
 */
public final class SocketAnswer {
    private static final String NO_SOCKET = "socket failed: ";
    private static final String[] CONNECTING = {"isConnected failed: ", "connect failed: "};

    private SocketAnswer() {}

    /** "answer=refused errno=EPERM", "answer=opened errno=ECONNREFUSED" (or none: no answer in time), or "answer=unknown errno=none". */
    public static String of(Throwable failure) {
        boolean opened = false;
        String errno = "none";
        for (Throwable t = failure; t != null; t = t.getCause()) {
            String words = String.valueOf(t.getMessage());
            if (words.startsWith(NO_SOCKET) && !errno(words, NO_SOCKET).equals("none")) return "answer=refused errno=" + errno(words, NO_SOCKET);
            opened |= words.startsWith("failed to connect to ");
            for (String call : CONNECTING) {
                opened |= words.startsWith(call);
                if (errno.equals("none")) errno = errno(words, call);
            }
        }
        return opened ? "answer=opened errno=" + errno : "answer=unknown errno=none";
    }

    /** The errno's name after the words of the call, or "none". */
    private static String errno(String words, String call) {
        int at = words.indexOf(call);
        String name = at < 0 ? "" : words.substring(at + call.length()).split(" ", 2)[0];
        return name.matches("E[A-Z0-9]+") ? name : "none";
    }
}

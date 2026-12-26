package org.visadahyu.lab.connfixture;

import java.io.IOException;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The fixture's roles on this computer against the lab's real server (fixture/test.sh), each with short periods until it has
 * done all it must, two minutes at most, so that a slow computer only takes longer: what each says of itself in its log. The server's own log is read by the script. On a computer TCP's keep-alive is
 * set by the JDK's own options, on Android by the socket's (ConnWork).
 */
public final class ConnRolesTest {
    private static final class Said implements ConnRole.Phone {
        final List<String> lines = Collections.synchronizedList(new ArrayList<>());

        private long beatAt;
        /** The least time a connection was held after its server left it, a second after its last answer: a computer that
         * stood still once does not count against the role, and one that holds them all shows. */
        volatile long held = Long.MAX_VALUE;

        @Override
        public synchronized void out(String line) {
            long now = System.nanoTime() / 1_000_000;
            if (line.startsWith("kind=beat")) beatAt = now;
            if (line.contains("server-closed-idle")) held = Math.min(held, now - beatAt - 1000);
            lines.add(line);
        }

        @Override
        public void stackKeepsAlive(Socket socket, int seconds) throws IOException {
            socket.setKeepAlive(true);
            socket.setOption(jdk.net.ExtendedSocketOptions.TCP_KEEPIDLE, seconds);
            lines.add("kind=stack seconds=" + seconds);
        }

        long count(String word) {
            synchronized (lines) {
                return lines.stream().filter(line -> line.contains(word)).count();
            }
        }
    }

    /** What one role must have done. */
    private static final class Check {
        final java.util.function.BooleanSupplier holds;
        final String what;
        final Said said;

        Check(java.util.function.BooleanSupplier holds, String what, Said said) {
            this.holds = holds;
            this.what = what;
            this.said = said;
        }
    }

    private static final List<Check> checks = new ArrayList<>();

    private static void check(java.util.function.BooleanSupplier holds, String what, Said said) {
        checks.add(new Check(holds, what, said));
    }

    public static void main(String[] args) throws Exception {
        String server = args[0];
        byte[] certificate = Files.readAllBytes(Path.of(args[1]));
        byte[] stranger = Files.readAllBytes(Path.of(args[2]));
        List<ConnRole> roles = new ArrayList<>();
        Map<String, Said> said = new java.util.LinkedHashMap<>();
        for (Map<String, String> asked : List.of(
                Map.of("role", "ping", "do", "ws", "beat", "ping", "every", "1", "quiet", "60"),
                Map.of("role", "message", "do", "ws", "beat", "message", "every", "1", "drop", "3"),
                Map.of("role", "empty", "do", "ws", "beat", "empty", "every", "1"),
                // A period all the same, so that a sign of life of its own would show.
                Map.of("role", "irregular", "do", "ws", "beat", "none", "every", "1", "says", "1.2.5"),
                Map.of("role", "stack", "do", "stack", "every", "1"),
                Map.of("role", "poll", "do", "poll", "every", "8", "idle", "1", "size", "2000"),
                Map.of("role", "kept", "do", "poll", "every", "1", "size", "300"),
                Map.of("role", "stream", "do", "stream", "every", "2", "size", "160000"),
                Map.of("role", "download", "do", "download", "pace", "20000"),
                Map.of("role", "idle", "do", "idle", "idle", "2", "again", "1", "size", "2000"),
                Map.of("role", "pool", "do", "pool", "asks", "0.1_0.2.3", "leaves", "1", "again", "1", "size", "400"),
                Map.of("role", "ticks", "do", "ws", "beat", "none", "ticks", "1"),
                Map.of("role", "pinged", "do", "ws", "beat", "none", "pings", "1"),
                Map.of("role", "talks", "do", "ws", "beat", "none", "ticks", "1", "talks", "1.2.4"),
                Map.of("role", "steps", "do", "ws", "beat", "ping", "every", "1", "steps", "4:60"),
                Map.of("role", "rates", "do", "ws", "beat", "ping", "rates", "60.1"),
                Map.of("role", "syncs", "do", "syncs", "beat", "ping", "every", "1", "lasts", "3", "again", "5"),
                Map.of("role", "late", "do", "pool", "asks", "0.1.2.5", "waits", "0.3.0.0", "leaves", "1", "again", "60", "size", "400"),
                Map.of("role", "stranger", "do", "ws", "every", "1"))) {
            Map<String, String> whole = new java.util.HashMap<>(asked);
            whole.put("server", server);
            Said log = new Said();
            said.put(asked.get("role"), log);
            ConnRole role = new ConnRole(whole, asked.get("role").equals("stranger") ? stranger : certificate, () -> System.nanoTime() / 1_000_000, log);
            roles.add(role);
            // Its first period is a minute: only a return to the screen gives it the next.
            if (asked.get("role").equals("rates")) role.visited();
            Thread thread = new Thread(role, asked.get("role"));
            thread.setDaemon(true);
            thread.start();
        }
        check(() -> said.get("ping").count("kind=beat") >= 7 && said.get("ping").count("kind=open") == 1, "a ping each second on one connection", said.get("ping"));
        check(() -> said.get("message").count("kind=open") >= 2 && said.get("message").count("why=EOFException:server-closed") >= 1,
                "opened again after the server dropped it", said.get("message"));
        check(() -> said.get("empty").count("kind=beat") >= 7, "an empty text each second", said.get("empty"));
        check(() -> said.get("irregular").count("kind=message") == 3 && said.get("irregular").count("kind=beat") == 0
                && said.get("irregular").count("kind=open") == 1, "only answers, three times", said.get("irregular"));
        check(() -> said.get("stack").count("kind=stack seconds=1") == 1 && said.get("stack").count("kind=beat") == 0, "TCP's keep-alive alone", said.get("stack"));
        check(() -> said.get("poll").count("kind=open") >= 2 && said.get("poll").count("why=server-closed-idle") >= 1, "a connection for each poll", said.get("poll"));
        // Held until its next request, it would be 7 s.
        check(() -> said.get("poll").held < 5000, "a poll's connection held after the server closed it", said.get("poll"));
        check(() -> said.get("kept").count("kind=open") == 1 && said.get("kept").count("kind=beat") >= 7, "polls on one connection", said.get("kept"));
        check(() -> said.get("stream").count("size=160000") >= 4, "large answers on one connection", said.get("stream"));
        check(() -> said.get("download").count("kind=open") == 1, "one download", said.get("download"));
        check(() -> said.get("idle").count("why=again") >= 2, "left idle, closed by the server, and again", said.get("idle"));
        check(() -> said.get("pool").count("why=left-idle") >= 2 && said.get("pool").count("kind=beat conn=1 ") == 2
                && said.get("pool").count("kind=beat conn=2 ") == 3, "asked at its own times, then let go", said.get("pool"));
        check(() -> said.get("ticks").count("kind=tick") >= 3 && said.get("ticks").count("kind=beat") == 0 && said.get("ticks").count("kind=message") == 0,
                "the server alone speaks", said.get("ticks"));
        check(() -> said.get("pinged").count("kind=message") >= 3 && said.get("pinged").count("kind=open") == 1, "a server's ping is answered", said.get("pinged"));
        check(() -> said.get("talks").count("kind=talk") == 3 && said.get("talks").count("kind=tick") >= 5 && said.get("talks").count("kind=open") == 1,
                "three messages of its own beside the server's", said.get("talks"));
        check(() -> said.get("steps").count("kind=beat") == 4 && said.get("ping").count("kind=beat") >= 7, "four pings, then one a minute", said.get("steps"));
        check(() -> said.get("rates").count("kind=beat") >= 4, "the period of its second time on the screen", said.get("rates"));
        check(() -> said.get("syncs").count("why=enough") >= 2 && said.get("syncs").count("kind=open") >= 2, "a sync on a new connection each time", said.get("syncs"));
        check(() -> said.get("late").count("kind=beat") == 4 && said.get("late").count("why=left-idle") == 1, "an answer that comes late", said.get("late"));
        check(() -> said.get("stranger").count("kind=open") == 0 && said.get("stranger").count("SSLHandshakeException") >= 1,
                "a server with another certificate is refused", said.get("stranger"));
        long until = System.nanoTime() + 120_000_000_000L;
        while (System.nanoTime() < until && !checks.stream().allMatch(check -> check.holds.getAsBoolean())) Thread.sleep(100);
        roles.forEach(ConnRole::stop);
        int failed = 0;
        for (Check check : checks) {
            if (check.holds.getAsBoolean()) continue;
            failed++;
            System.err.println("ConnRolesTest: " + check.what + ": " + check.said.lines);
        }
        System.exit(failed == 0 ? 0 : 1);
    }
}

package org.visadahyu.lab.connfixture;

import java.io.IOException;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * What one app of the lab's does with its connections, for as long as it runs, by its {@code do} (lab/own-connection/
 * check.py's table of roles gives each app's):
 *
 * - {@code ws}: a WebSocket kept open, a sign of life each {@code every} seconds ({@code beat}: {@code ping}, a WebSocket
 *   ping; {@code message}, a text of the app's own; {@code empty}, an empty text, as long as a ping; {@code none}, no sign
 *   of life of its own: it only answers the server's messages and pings), each answered by the
 *   server within 20 s or the connection is given up; opened again when it ends, after 2 s, then 4, up to 60. A server's
 *   {@code tick} is not answered. {@code talks}: a message of the app's own at each of these seconds of the connection as well.
 *   {@code steps} (AT:EVERY.AT:EVERY): from the second AT of the connection on, a sign of life each EVERY seconds;
 *   {@code rates} (EVERY.EVERY): the first until the app comes back to the screen, then the next, and so on;
 * - {@code syncs}: a sign of life each {@code every} seconds for {@code lasts} seconds, then the connection is closed, and a new
 *   one opened {@code again} seconds after the last began;
 * - {@code stack}: a connection on which the app says nothing after its first request, kept open by TCP's own keep-alive;
 * - {@code poll}: a small request each {@code every} seconds, on the connection of the last one while the server keeps it;
 * - {@code stream}: a large answer asked for each {@code every} seconds on one connection, as a player fills its buffer;
 * - {@code download}: one body with no end, {@code pace} bytes a second;
 * - {@code idle}: one request, then nothing until the server ends the connection; again a minute later;
 * - {@code pool}: requests at the uneven seconds of {@code asks} (one list a connection, in turn), as an app's HTTP client
 *   keeps its connection for the next one; the client ends it once nothing was asked for {@code leaves} seconds. {@code waits}
 *   (as long a list): how many seconds the server takes for each answer; a request due meanwhile goes right behind it.
 *
 * Nothing of Android's here: {@link Phone} gives the log and TCP's keep-alive, so that the fixture's test runs it on a
 * computer.
 */
final class ConnRole implements Runnable {
    private static final long ANSWER_MS = 20_000;
    private static final long FOREVER = Long.MAX_VALUE / 4;

    /** What the role needs of the phone. */
    interface Phone {
        /** One line of the fixture's log. */
        void out(String line);

        /** TCP's own keep-alive on the socket, a probe after each {@code seconds} of quiet. */
        void stackKeepsAlive(java.net.Socket socket, int seconds) throws IOException;
    }

    private final Map<String, String> asked;
    private final byte[] certificate;
    private final LongSupplier clock;
    private final Phone phone;
    private volatile boolean stopped;
    /** How often the app came back to the screen ({@code rates}). */
    private volatile int visits;
    private volatile ConnLink now;
    private int conn;
    private long beats;
    /** When the role opens its next connection, where its last one says so; 0 for as soon as an app would try again. */
    private long resumes;

    ConnRole(Map<String, String> asked, byte[] certificate, LongSupplier clock, Phone phone) {
        this.asked = asked;
        this.certificate = certificate;
        this.clock = clock;
        this.phone = phone;
        this.conn = (int) number("first", 0);
    }

    /** The app came back to the screen: the next of its {@code rates} from now on. */
    void visited() {
        visits++;
    }

    /** Ends the role: its connection is closed under it. */
    void stop() {
        stopped = true;
        ConnLink link = now;
        if (link != null) link.close();
    }

    private String word(String key, String otherwise) {
        String value = asked.get(key);
        return value == null ? otherwise : value;
    }

    private long number(String key, long otherwise) {
        String value = asked.get(key);
        return value == null ? otherwise : Long.parseLong(value);
    }

    @Override
    public void run() {
        long wait = 2;
        while (!stopped) {
            long opened = clock.getAsLong();
            String why;
            conn++;
            resumes = 0;
            // Closed as soon as its part ends: an app that held an ended connection open would hold it open in the log too.
            try (ConnLink link = new ConnLink(word("server", ""), word("role", "-") + ".bh7.invalid", certificate, clock)) {
                now = link;
                why = act(link);
            } catch (IOException e) {
                why = error(e);
            } catch (RuntimeException e) {
                why = "fault:" + error(e);
            }
            now = null;
            phone.out("kind=closed conn=" + conn + " why=" + why + " lived=" + (clock.getAsLong() - opened));
            if (stopped) return;
            // A connection that lived a while starts the waits anew.
            if (clock.getAsLong() - opened > 30_000) wait = 2;
            if (resumes > 0) {
                sleep(resumes - clock.getAsLong());
                continue;
            }
            sleep(wait * 1000);
            wait = Math.min(60, wait * 2);
        }
    }

    private String act(ConnLink link) throws IOException {
        long every = number("every", 60) * 1000;
        switch (word("do", "")) {
            case "ws":
                link.upgrade(path("/ws"));
                opened(link);
                return live(link, FOREVER);
            case "syncs":
                long begun = clock.getAsLong();
                link.upgrade(path("/ws"));
                opened(link);
                String why = live(link, begun + number("lasts", 60) * 1000);
                resumes = begun + number("again", 600) * 1000;
                return why;
            case "stack":
                link.get(path("/get") + "&size=200");
                phone.stackKeepsAlive(link.beneath, (int) (every / 1000));
                opened(link);
                return link.ended(FOREVER) ? "server-closed" : "-";
            case "poll":
            case "stream":
                opened(link);
                for (long next = clock.getAsLong(); !stopped; next += every) {
                    beat(link.get(path("/get") + "&size=" + number("size", 2000)));
                    if (link.ended(next + every)) {
                        // The next request is a new connection's, at its own time.
                        resumes = next + every;
                        return "server-closed-idle";
                    }
                }
                return "stopped";
            case "download":
                opened(link);
                long[] moved = new long[1];
                link.endless(path("/down") + "&pace=" + number("pace", 8000), moved);
                return "ended-after-" + moved[0];
            case "idle":
                opened(link);
                beat(link.get(path("/get") + "&size=" + number("size", 2000)));
                if (!link.ended(FOREVER)) return "-";
                resumes = clock.getAsLong() + number("again", 60) * 1000;
                return "again";
            case "pool":
                opened(link);
                String[] lists = word("asks", "0").split("_");
                String[] waits = asked.containsKey("waits") ? word("waits", "").split("_")[(conn - 1) % lists.length].split("\\.") : null;
                long first = clock.getAsLong();
                int n = 0;
                for (String ask : lists[(conn - 1) % lists.length].split("\\.")) {
                    if (link.ended(first + Long.parseLong(ask) * 1000)) return "server-closed";
                    beat(link.get(path("/get") + "&size=" + number("size", 2000) + (waits == null ? "" : "&wait=" + waits[n++])));
                }
                if (link.ended(clock.getAsLong() + number("leaves", 300) * 1000)) return "server-closed";
                resumes = clock.getAsLong() + number("again", 60) * 1000;
                return "left-idle";
            default:
                stopped = true;
                return "not-a-role";
        }
    }

    /** One small request on a connection of its own, as an app woken by a push asks for its message. */
    long fetch() throws IOException {
        conn++;
        try (ConnLink link = new ConnLink(word("server", ""), word("role", "-") + ".bh7.invalid", certificate, clock)) {
            return link.get(path("/get") + "&size=" + number("size", 2000));
        }
    }

    /** The request's path: who asks, on which connection, at what time of the device's clock, and what the server is to do. */
    private String path(String of) {
        StringBuilder path = new StringBuilder(of).append("?role=").append(word("role", "-")).append("&conn=").append(conn)
                .append("&at=").append(System.currentTimeMillis());
        for (String key : new String[] {"drop", "quiet", "push", "says", "idle", "ticks", "pings"}) {
            if (asked.containsKey(key)) path.append('&').append(key).append('=').append(asked.get(key));
        }
        return path.toString();
    }

    /** The period of its sign of life now, {@code lived} milliseconds after the connection opened. */
    private long every(long lived) {
        String now = word("every", "60");
        if (asked.containsKey("rates")) {
            String[] rates = word("rates", "").split("\\.");
            now = rates[Math.min(visits, rates.length - 1)];
        }
        for (String step : word("steps", "").split("\\.")) {
            String[] parts = step.split(":");
            if (parts.length == 2 && lived >= Long.parseLong(parts[0]) * 1000) now = parts[1];
        }
        return Long.parseLong(now) * 1000;
    }

    private String live(ConnLink link, long until) throws IOException {
        long begun = clock.getAsLong();
        long next = word("beat", "ping").equals("none") ? FOREVER : begun + every(0);
        long answerBy = FOREVER;
        String[] talks = asked.containsKey("talks") ? word("talks", "").split("\\.") : new String[0];
        int talked = 0;
        while (!stopped) {
            long talk = talked < talks.length ? begun + Long.parseLong(talks[talked]) * 1000 : FOREVER;
            ConnLink.Frame frame = link.read(Math.min(Math.min(next, talk), Math.min(answerBy, until)));
            long at = clock.getAsLong();
            if (frame == null) {
                if (at >= until) return "enough";
                if (at >= answerBy) return "no-answer";
                if (at >= talk) {
                    link.send(ConnLink.TEXT, String.format(java.util.Locale.ROOT, "{\"beat\":\"%06d\"}", ++talked));
                    phone.out("kind=talk conn=" + conn);
                    answerBy = at + ANSWER_MS;
                    continue;
                }
                if (at < next) continue;
                long every = every(at - begun);
                switch (word("beat", "ping")) {
                    case "message": link.send(ConnLink.TEXT, String.format(java.util.Locale.ROOT, "{\"beat\":\"%06d\"}", beats + 1)); break;
                    case "empty": link.send(ConnLink.TEXT, ""); break;
                    default: link.send(ConnLink.PING, "");
                }
                beat(0);
                answerBy = at + ANSWER_MS;
                // On its own schedule, whatever else came; one missed while the app did not run is not made up for.
                next += every;
                if (next <= at) next = at + every;
            } else if (frame.opcode == ConnLink.CLOSE) {
                return "server-closed";
            } else if (frame.opcode == ConnLink.PING) {
                link.send(ConnLink.PONG, frame.text());
                phone.out("kind=message conn=" + conn);
            } else if (frame.opcode == ConnLink.TEXT && frame.text().startsWith("{\"tick\"")) {
                phone.out("kind=tick conn=" + conn);
            } else if (frame.opcode == ConnLink.TEXT && frame.text().startsWith("{\"msg\"")) {
                link.send(ConnLink.TEXT, "{\"got\":\"" + frame.text().substring(8, 14) + "\"}");
                phone.out("kind=message conn=" + conn);
            } else {
                answerBy = FOREVER;
            }
        }
        return "stopped";
    }

    private void opened(ConnLink link) {
        phone.out("kind=open conn=" + conn + " port=" + link.localPort());
    }

    private void beat(long size) {
        beats++;
        phone.out("kind=beat conn=" + conn + " n=" + beats + " size=" + size);
    }

    private void sleep(long ms) {
        long until = clock.getAsLong() + ms;
        while (!stopped && clock.getAsLong() < until) {
            try {
                Thread.sleep(Math.max(1, Math.min(1000, until - clock.getAsLong())));
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    static String error(Throwable e) {
        return (e.getClass().getSimpleName() + ":" + e.getMessage()).replaceAll("[^A-Za-z0-9_.:()=/-]+", "_");
    }
}

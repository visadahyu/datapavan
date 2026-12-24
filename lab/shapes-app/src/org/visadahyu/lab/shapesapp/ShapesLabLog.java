package org.visadahyu.lab.shapesapp;

/**
 * What the app sent, when, and what it left out (lab/shapes/applog.py says the format): the source of the session's labels. In
 * memory until the session is over, so that keeping it sends and writes nothing meanwhile.
 */
final class ShapesLabLog {
    private final StringBuilder text = new StringBuilder("shapes-log\t1\n");
    private int lines = 1;
    private int sent, late, failed;
    private boolean ended;

    synchronized void head(String session, String planSha256, String family) {
        line("session\t" + session);
        line("plan\t" + planSha256);
        line("family\t" + family);
    }

    /** Both clocks, read together. */
    synchronized void clock(ShapesLabClock clock) {
        line("clock\t" + clock.wallMs() + "\t" + clock.nanos() / 1000);
    }

    /** The phone's state at this moment, as the phone says it ({@link ShapesLabSession.Phone}). */
    synchronized void phone(long us, String state) {
        line("w\t" + us + "\t" + state);
    }

    /** An answer the plan asked for that the socket refused. */
    synchronized void refused(long us, char channel, Exception why) {
        failed++;
        line("q\t" + us + "\t" + channel + "\t" + why.getClass().getSimpleName());
    }

    /** A mark sent before or after the session's own time. */
    synchronized void mark(long us, int size) {
        line("m\t" + us + "\t" + size);
    }

    synchronized void sent(long us, int index) {
        sent++;
        line("s\t" + us + "\t" + index);
    }

    synchronized void late(long us, int index) {
        late++;
        line("k\t" + us + "\t" + index);
    }

    synchronized void failed(long us, int index, Exception why) {
        failed++;
        line("f\t" + us + "\t" + index + "\t" + why.getClass().getSimpleName());
    }

    synchronized void reply(long us, char channel, int size) {
        line("r\t" + us + "\t" + channel + "\t" + size);
    }

    /** A line on what the app did beside its sends: a letter of its own, and numbers. */
    synchronized void beside(String line) {
        if (!line.matches("[aocinx](\\t[0-9-]{1,18}){1,3}(\\t[A-Za-z0-9-]{1,60})?")) throw new IllegalArgumentException("not times and counts");
        line(line);
    }

    synchronized void received(char channel, long count, long bytes) {
        line("d\t" + channel + "\t" + count + "\t" + bytes);
    }

    /** The whole log; nothing that comes after it is kept. */
    synchronized String end() {
        if (!ended) text.append("end\t").append(lines).append('\n');
        ended = true;
        return text.toString();
    }

    synchronized String summary() {
        return "sent=" + sent + " late=" + late + " failed=" + failed;
    }

    private void line(String line) {
        if (ended) return;
        text.append(line).append('\n');
        lines++;
    }
}

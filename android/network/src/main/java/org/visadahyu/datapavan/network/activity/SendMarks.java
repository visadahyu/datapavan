package org.visadahyu.datapavan.network.activity;

/**
 * Which days of an app are marked: a first send in the background, and a day far above the app's own most
 * (ADR 0046, decision 4, and ADR 0061, decision 4, with its amendment of 2026-12-23), as pure functions of
 * numbers. It reads nothing, keeps nothing and knows no app: a caller hands it what an app sent in the
 * background on a day, and what it sent on the other days kept.
 *
 * <p><b>A day is ten numbers</b> (an array of {@link #NUMBERS} longs, in bytes): the total, the same to each of the
 * seven kinds of tracker, to the app's own company group, and to {@link #OFF_LIST}, "not on the tracker list, or
 * no name seen", which are compared as one. A tracker of several kinds counts under each. What the user's switch
 * left out has no kind: it is in the total alone. The places are the log's ({@link DayCounter}).
 *
 * <p><b>The repair</b> ({@link Values#repair}, for trackers alone; accepted on 2026-12-23). A first contact below the
 * least amount would use the first send up, and from then on only 1 MB above the most would be marked: a tracker met
 * with 9 KB and then sent 900 KB a day never. With it a day that reaches the least amount is marked when no other day
 * kept did.
 *
 * <p>In Java, and with nothing but Java's own library, so that Kotlin calls it and the research lane's apps, which are
 * built without Gradle, compile this same file with another set of values that they count beside {@link #S1} and {@link #S3}.
 * {@link Compared} calls it.
 */
public final class SendMarks {
    private SendMarks() {}

    /** The places of a day's ten numbers. The trackers' kinds stand from {@link #FIRST_KIND} to {@link #LAST_KIND}. */
    public static final int TOTAL = 0;
    public static final int ANALYTICS = 1;
    public static final int ADVERTISEMENT = 2;
    public static final int PROFILING = 3;
    public static final int IDENTIFICATION = 4;
    public static final int LOCATION = 5;
    public static final int CRASH_REPORTING = 6;
    public static final int NO_STATED_KIND = 7;
    public static final int SAME_COMPANY = 8;
    public static final int OFF_LIST = 9;
    public static final int NUMBERS = 10;
    public static final int FIRST_KIND = ANALYTICS;
    public static final int LAST_KIND = NO_STATED_KIND;

    private static final long KB = 1000;
    private static final long MB = 1000 * KB;

    /** A first send to a kind of tracker is marked from this many bytes in a day. */
    public static final long FIRST_TRACKER = 10 * KB;

    /** A first send in all, to the app's company or off the list is marked from this many. */
    public static final long FIRST_LEAST = 100 * KB;

    /** A day above the most is marked when it is more than this many times the most ... */
    public static final int MARGIN = 2;

    /** ... and at least this many bytes above it. */
    public static final long ABOVE_LEAST = MB;

    /** A day counts from this many whole hours in which the network part ran and could tell the apps' states. */
    public static final int HOURS_TO_COUNT = 6;

    /** How many days that count a comparison needs besides today. */
    public static final int DAYS_TO_COMPARE = 7;

    /** How many days an app is held back after it was installed or taken back into the tunnel. */
    public static final int DAYS_HELD = 7;

    /** The days that count in one stretch of the baseline, which keeps the most of this stretch and of the one before. */
    public static final int STRETCH_DAYS = 30;

    /** The days the log keeps at the retention the marks need, today among them. */
    public static final int LOG_DAYS = 30;

    /** One set of values. */
    public static final class Values {
        public final String name;
        public final long firstTracker;
        public final long firstLeast;
        public final int margin;
        public final long aboveLeast;
        /** Whether a day that reaches {@link #firstTracker} is marked though smaller days came before. */
        public final boolean repair;

        public Values(String name, long firstTracker, long firstLeast, int margin, long aboveLeast, boolean repair) {
            if (margin < 2) throw new IllegalArgumentException("a margin of " + margin);
            this.name = name;
            this.firstTracker = firstTracker;
            this.firstLeast = firstLeast;
            this.margin = margin;
            this.aboveLeast = aboveLeast;
            this.repair = repair;
        }

        /** The least amount of a first send in the number at {@code place}. */
        public long first(int place) {
            return tracker(place) ? firstTracker : firstLeast;
        }
    }

    /** The marks beside an app, as accepted on 2026-12-23, with the repair. */
    public static final Values S1 = new Values("S1", FIRST_TRACKER, FIRST_LEAST, MARGIN, ABOVE_LEAST, true);

    /**
     * What the opt-in notice takes of them, the strictest set of the research lane's plan (the maintainer, 2026-12-27): a first send to
     * a tracker or anywhere else of 1 MB, and a day above three times the most and 5 MB above it. Each day that it marks {@link #S1} marks too.
     */
    public static final Values S3 = new Values("S3", MB, MB, 3, 5 * MB, false);

    /** Whether the number at {@code place} is a kind of tracker's. */
    public static boolean tracker(int place) {
        return place >= FIRST_KIND && place <= LAST_KIND;
    }

    /** In an answer of {@link #judge}: a first send in the number at {@code place}. */
    public static int first(int place) {
        return 1 << place;
    }

    /** In an answer of {@link #judge}: a day above the most in the number at {@code place}. */
    public static int above(int place) {
        return 1 << (NUMBERS + place);
    }

    /** All ten numbers held back, as for an app just installed: {@link #judge} marks nothing. */
    public static final int ALL_HELD = (1 << NUMBERS) - 1;

    /** The nine kinds held back, as while the destinations of some days were not kept: the total alone is compared. */
    public static final int KINDS_HELD = ALL_HELD & ~1;

    /**
     * What is marked of a day: 0 for nothing, else {@link #first} and {@link #above} of each number marked. Any
     * answer but 0 is one event, whatever it holds.
     *
     * @param today what the app sent in the background today, so far or in all
     * @param most  the most of each number on the other days kept; 0 where nothing was sent
     * @param held  the numbers that cannot be compared now, one bit each at its place: every one of an app that is
     *              held back, or a kind's whose learning began again with a new tracker list
     */
    public static int judge(long[] today, long[] most, int held, Values values) {
        int marks = 0;
        for (int place = 0; place < NUMBERS; place++) {
            long sent = today[place];
            if (sent <= 0 || (held & (1 << place)) != 0) continue;
            long before = most[place];
            long least = values.first(place);
            boolean first = before <= 0 || (values.repair && tracker(place) && before < least);
            if (first && sent >= least) {
                marks |= first(place);
            } else if (before > 0 && sent - before >= values.aboveLeast && (sent - before - 1) / (values.margin - 1) >= before) {
                // More than the margin times the most, by a division, so that no most makes a product run over.
                marks |= above(place);
            }
        }
        // The total says it already.
        if ((marks & above(TOTAL)) != 0) marks &= ~above(OFF_LIST);
        return marks;
    }

    /** The largest amount in all that has no mark beside a most of {@code most}: a day above it is marked. */
    public static long bound(long most, Values values) {
        // A first send of the least amount is marked, and so is one of the amount above the most: the bound is a byte less.
        return most <= 0 ? values.firstLeast - 1 : Math.max(most + values.aboveLeast - 1, most * values.margin);
    }

    /** Takes a day into a most: the larger of the two at each place, written into {@code most}. */
    public static void take(long[] most, long[] day) {
        for (int place = 0; place < NUMBERS; place++) most[place] = Math.max(most[place], day[place]);
    }

    /** What the days before today are remembered by. */
    public enum Past {
        /** The log of {@link #LOG_DAYS} days: every day of the 29 before today. */
        LOG,

        /** The opt-in baseline: the most of this stretch of {@link #STRETCH_DAYS} days that count and of the one before. */
        BASELINE,
    }

    /**
     * The marks of each day of one app's past, by {@link #judge}: what the lab counts by, and the statement of the rules'
     * other half that the product's own store of days is tested against.
     *
     * @param days      each day's ten numbers, oldest first; null for a day on which the app sent nothing
     * @param counts    which days count: the network part ran six hours or more with usage access. A day that does
     *                  not count is marked never, and its bytes still count towards the most
     * @param installed the day the app was installed on, or -1 where that was before the first day
     */
    public static int[] overDays(long[][] days, boolean[] counts, int installed, Past past, Values values) {
        return overDays(days, days, counts, installed, past, values);
    }

    /**
     * The same where a day is judged by one amount and remembered by another, as for a count whose edges are not certain:
     * with the least each day can have held judged against the most the others can, what is marked is marked for certain, and
     * the other way round, what is not marked is certainly not.
     */
    public static int[] overDays(long[][] days, long[][] remembered, boolean[] counts, int installed, Past past, Values values) {
        int[] marks = new int[days.length];
        long[] now = new long[NUMBERS];
        long[] earlier = new long[NUMBERS];
        int stretch = 0;
        int counted = 0;
        for (int day = 0; day < days.length; day++) {
            if (counted / STRETCH_DAYS > stretch) {
                stretch = counted / STRETCH_DAYS;
                earlier = now;
                now = new long[NUMBERS];
            }
            if (days[day] != null && counts[day]) {
                int compared;
                boolean held;
                long[] most = new long[NUMBERS];
                if (past == Past.LOG) {
                    int from = Math.max(0, day - (LOG_DAYS - 1));
                    compared = countedIn(counts, from, day);
                    held = installed >= 0 && countedIn(counts, installed, day) < DAYS_HELD;
                    for (int other = from; other < day; other++) if (remembered[other] != null) take(most, remembered[other]);
                } else {
                    compared = counted;
                    // The baseline keeps no date of an app: Android's own, in days of the calendar.
                    held = installed >= 0 && day - installed < DAYS_HELD;
                    take(most, now);
                    take(most, earlier);
                }
                if (compared >= DAYS_TO_COMPARE) marks[day] = judge(days[day], most, held ? ALL_HELD : 0, values);
            }
            if (remembered[day] != null) take(now, remembered[day]);
            if (counts[day]) counted++;
        }
        return marks;
    }

    private static int countedIn(boolean[] counts, int from, int to) {
        int n = 0;
        for (int day = from; day < to; day++) if (counts[day]) n++;
        return n;
    }

    /** On which days at least one of the apps was marked: the days on which a notice would have come. */
    public static boolean[] daysMarked(int days, Iterable<int[]> apps) {
        boolean[] marked = new boolean[days];
        for (int[] app : apps) {
            for (int day = 0; day < days; day++) marked[day] |= app[day] != 0;
        }
        return marked;
    }

    /** A day's ten numbers of an app of which only the total is known, as Android's own count gives it. */
    public static long[] totalAlone(long sent) {
        long[] day = new long[NUMBERS];
        day[TOTAL] = sent;
        return day;
    }
}

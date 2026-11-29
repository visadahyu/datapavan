package org.visadahyu.lab.gapstools;

import java.util.Locale;

/**
 * Wilson's score interval for a rate (ADR 0048, decision 2): the 95 % interval for k events in n trials,
 * which stays inside 0 to 1 and does not collapse to a point at 0 or n, as the normal approximation does.
 */
final class GapsWilson {
    private static final double Z = 1.959963984540054;

    private GapsWilson() {}

    static double[] interval(int events, int trials) {
        if (trials <= 0 || events < 0 || events > trials) throw new IllegalArgumentException(events + " of " + trials);
        return score(events / (double) trials, trials, Z);
    }

    /** Wilson's score interval for the rate p of n trials (n need not be whole), with the quantile z. */
    static double[] score(double p, double n, double z) {
        double z2 = z * z;
        double centre = (p + z2 / (2 * n)) / (1 + z2 / n);
        double half = z * Math.sqrt(p * (1 - p) / n + z2 / (4 * n * n)) / (1 + z2 / n);
        return new double[] {Math.max(0, centre - half), Math.min(1, centre + half)};
    }

    /** Student's t, its 0.975 quantile for 1 to 30 degrees of freedom. */
    private static final double[] T975 = {12.706205, 4.302653, 3.182446, 2.776445, 2.570582, 2.446912, 2.364624, 2.306004,
        2.262157, 2.228139, 2.200985, 2.178813, 2.160369, 2.144787, 2.131450, 2.119905, 2.109816, 2.100922, 2.093024, 2.085963,
        2.079614, 2.073873, 2.068658, 2.063899, 2.059539, 2.055529, 2.051831, 2.048407, 2.045230, 2.042272};

    /** Student's t's 0.975 quantile: the table to 30 degrees of freedom, then the Cornish-Fisher expansion. */
    static double t975(int df) {
        if (df < 1) throw new IllegalArgumentException("degrees of freedom: " + df);
        if (df <= T975.length) return T975[df - 1];
        double z = Z;
        return z + (z * z * z + z) / (4.0 * df) + (5 * Math.pow(z, 5) + 16 * z * z * z + 3 * z) / (96.0 * df * df);
    }

    /**
     * The design effect of k boots' counts (M1's pre-registration, "The interval over boots"): the cluster-robust
     * variance of the pooled rate, p = sum(y) / sum(m), over its binomial variance, and never below 1. The
     * cluster-robust variance, with the small-sample factor k / (k - 1), is
     *
     *   V = k / (k - 1) * sum_i (y_i - p * m_i)^2 / (sum_i m_i)^2,
     *
     * and the binomial one p (1 - p) / n. At p = 0 or 1 both are 0, and the design effect is 1.
     */
    static double designEffect(int[] events, int[] trials) {
        int k = check(events, trials);
        double n = 0;
        double y = 0;
        for (int i = 0; i < k; i++) {
            n += trials[i];
            y += events[i];
        }
        double p = y / n;
        if (p <= 0 || p >= 1) return 1;
        double residuals = 0;
        for (int i = 0; i < k; i++) residuals += (events[i] - p * trials[i]) * (events[i] - p * trials[i]);
        double robust = k / (k - 1.0) * residuals / (n * n);
        return Math.max(1, robust / (p * (1 - p) / n));
    }

    /**
     * The interval over boots (M1's pre-registration): a Wilson-based design-effect variant of Korn and Graubard's
     * interval (1998). Korn and Graubard adjust the Clopper-Pearson interval with the effective sample size and the
     * degrees of freedom; this one takes Wilson's score interval of the pooled rate with the effective number of
     * trials, n / deff, in place of n, and Student's t with k - 1 degrees of freedom in place of z, so that it is never
     * narrower than Wilson's interval of the same counts. It is not their interval, and the rows never call it theirs.
     */
    static double[] cluster(int[] events, int[] trials) {
        int k = check(events, trials);
        double n = 0;
        double y = 0;
        for (int i = 0; i < k; i++) {
            n += trials[i];
            y += events[i];
        }
        return score(y / n, n / designEffect(events, trials), t975(k - 1));
    }

    static String formatCluster(int[] events, int[] trials) {
        double[] range = cluster(events, trials);
        return String.format(Locale.ROOT, "%.3f-%.3f", range[0], range[1]);
    }

    private static int check(int[] events, int[] trials) {
        if (events.length != trials.length || events.length < 2) throw new IllegalArgumentException("at least 2 boots, each with its counts");
        for (int i = 0; i < events.length; i++) {
            if (trials[i] <= 0 || events[i] < 0 || events[i] > trials[i]) throw new IllegalArgumentException(events[i] + " of " + trials[i] + " in boot " + (i + 1));
        }
        return events.length;
    }

    /** The interval as the CSV writes it: "0.012-0.071". */
    static String format(int events, int trials) {
        double[] range = interval(events, trials);
        return String.format(Locale.ROOT, "%.3f-%.3f", range[0], range[1]);
    }

    static String rate(int events, int trials) {
        return String.format(Locale.ROOT, "%.3f", events / (double) trials);
    }

    /**
     * Newcombe's hybrid score interval (his method 10, 1998) for the difference of two rates, e1/n1 minus e2/n2,
     * built from each rate's Wilson interval: from the counts, never from a rounded interval. M1's agreement rule
     * for timing rows (docs/platform-gaps/M1-PREREGISTRATION.md): two runs are consistent when it contains 0.
     */
    static double[] newcombe(int e1, int n1, int e2, int n2) {
        return mover(e1 / (double) n1, interval(e1, n1), e2 / (double) n2, interval(e2, n2));
    }

    /**
     * The MOVER interval (Zou and Donner, 2008) for the difference p1 - p2 of two rates, from each rate's own 95 %
     * interval: Newcombe's hybrid score interval is the case of Wilson's intervals, and with the intervals over boots
     * it allows for each observer's boots as clusters (M1's pre-registration, "The two observers").
     */
    static double[] mover(double p1, double[] i1, double p2, double[] i2) {
        double d = p1 - p2;
        return new double[] {d - Math.sqrt(sq(p1 - i1[0]) + sq(i2[1] - p2)), d + Math.sqrt(sq(i1[1] - p1) + sq(p2 - i2[0]))};
    }

    private static double sq(double x) {
        return x * x;
    }
}

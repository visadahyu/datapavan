package org.visadahyu.lab.gapstools;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The SHA-256 sums of a snapshot of docs/platform-gaps (ADR 0048, decision 2): what the signed tag
 * platform-gaps-YYYY-MM-DD fixes, so that a report can cite one exact state.
 *
 *   GapsSums write DOCS TAG          writes DOCS/snapshots/TAG.sha256, the sums of results.csv and of every file of
 *                                    every run, in sha256sum's format (sha256sum -c from DOCS checks it), and
 *                                    DOCS/snapshots/TAG.runs, each run's digest; prints what the README records
 *   GapsSums check DOCS              fails if a run file a snapshot lists changed, went, or gained a neighbour:
 *                                    published runs never change. results.csv may change after a tag (the next
 *                                    step's rows); its tagged copy is checked with "results"
 *   GapsSums results SUMS FILE       fails if FILE (results.csv as the tag holds it) is not what SUMS records
 *
 * Every list is sorted by its paths' bytes, as LC_ALL=C sorts them, whatever the computer's locale; a run's digest
 * is the SHA-256 of its files' sums as `(cd RUN && find . -type f -print0 | LC_ALL=C sort -z | xargs -0 sha256sum)`
 * prints them, the way lab/run.sh makes image_files_sha256.
 */
public final class GapsSums {
    /** Paths in the order of their UTF-8 bytes, unsigned: LC_ALL=C's order. */
    static final Comparator<String> BYTES = (a, b) -> {
        byte[] x = a.getBytes(StandardCharsets.UTF_8);
        byte[] y = b.getBytes(StandardCharsets.UTF_8);
        return java.util.Arrays.compareUnsigned(x, y);
    };

    private GapsSums() {}

    public static void main(String[] args) throws IOException {
        if (args.length == 3 && args[0].equals("write")) {
            for (String line : write(Path.of(args[1]), args[2])) System.out.println(line);
        } else if (args.length == 2 && args[0].equals("check")) {
            List<String> problems = check(Path.of(args[1]));
            for (String problem : problems) System.err.println(problem);
            if (!problems.isEmpty()) System.exit(1);
            System.out.println("platform-gaps snapshots: every listed run file is as its snapshot records it");
        } else if (args.length == 3 && args[0].equals("results")) {
            String recorded = recorded(Path.of(args[1])).get("results.csv");
            if (recorded == null || !recorded.equals(sha256(Path.of(args[2])))) {
                System.err.println(args[2] + " is not the results.csv that " + args[1] + " records");
                System.exit(1);
            }
            System.out.println("the tagged results.csv is the one its sums record");
        } else {
            System.err.println("usage: GapsSums write DOCS TAG | check DOCS | results SUMS FILE");
            System.exit(2);
        }
    }

    static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String sha256(Path file) throws IOException {
        return sha256(Files.readAllBytes(file));
    }

    /** The files under dir, as paths relative to it with "/", in byte order. */
    static List<String> files(Path dir) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile).map(p -> dir.relativize(p).toString().replace('\\', '/')).sorted(BYTES).collect(Collectors.toList());
        }
    }

    /** A run's digest: the SHA-256 of "<sum>  ./<path>" lines of its files, in byte order of "./<path>". */
    static String runDigest(Path run) throws IOException {
        StringBuilder list = new StringBuilder();
        List<String> paths = new ArrayList<>();
        for (String f : files(run)) paths.add("./" + f);
        paths.sort(BYTES);
        for (String p : paths) list.append(sha256(run.resolve(p.substring(2)))).append("  ").append(p).append('\n');
        return sha256(list.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** A row held out of a snapshot (M1's pre-registration): a disagreement not yet settled. */
    static List<String> heldOut(Path csv) throws IOException {
        List<String> out = new ArrayList<>();
        int repeatedAt = GapsCsv.COLUMNS.indexOf("repeated");
        for (List<String> row : GapsRows.read(csv)) {
            String repeated = row.get(repeatedAt);
            String[] runs = repeated.split("; ");
            boolean oneTrial = !(row.get(0).equals("short-lived") || row.get(0).equals("carried-by-system") && row.get(1).startsWith("resolver-"));
            if (oneTrial && repeated.contains(": disagrees")) out.add(GapsRows.key(row) + ": a one-trial row whose runs disagree, until it is a timing row");
            if (!oneTrial && runs.length == 1 && repeated.contains(": not consistent")) out.add(GapsRows.key(row) + ": a timing row whose two runs are not consistent, until its third run");
            if (oneTrial && row.get(GapsCsv.COLUMNS.indexOf("boots")).contains("the boots disagree")) {
                out.add(GapsRows.key(row) + ": a one-trial row whose boots disagree, until it is a timing row");
            }
            if (oneTrial && row.get(GapsCsv.COLUMNS.indexOf("boots")).contains("the sessions disagree")) {
                out.add(GapsRows.key(row) + ": a one-trial row whose sessions disagree, until it is a timing row");
            }
        }
        return out;
    }

    static List<String> write(Path docs, String tag) throws IOException {
        if (!tag.matches("platform-gaps-\\d{4}-\\d{2}-\\d{2}")) throw new IllegalArgumentException("a tag is platform-gaps-YYYY-MM-DD: " + tag);
        Path csv = docs.resolve("results.csv");
        List<String> held = heldOut(csv);
        if (!held.isEmpty()) throw new IllegalStateException("rows held out of a snapshot: " + String.join("; ", held));
        List<String> sums = new ArrayList<>();
        sums.add(sha256(csv) + "  results.csv");
        List<String> digests = new ArrayList<>();
        List<String> runs;
        try (Stream<Path> list = Files.list(docs.resolve("runs"))) {
            runs = list.filter(Files::isDirectory).map(p -> p.getFileName().toString()).sorted(BYTES).collect(Collectors.toList());
        }
        List<String> runFiles = new ArrayList<>();
        for (String run : runs) {
            Path dir = docs.resolve("runs").resolve(run);
            for (String f : files(dir)) runFiles.add("runs/" + run + "/" + f);
            digests.add("run runs/" + run + " " + runDigest(dir));
        }
        runFiles.sort(BYTES);
        for (String f : runFiles) sums.add(sha256(docs.resolve(f)) + "  " + f);
        Path snapshots = docs.resolve("snapshots");
        Files.createDirectories(snapshots);
        Path sumsFile = snapshots.resolve(tag + ".sha256");
        Files.write(sumsFile, sums, StandardCharsets.UTF_8);
        Files.write(snapshots.resolve(tag + ".runs"), digests, StandardCharsets.UTF_8);
        return List.of("tag " + tag, "results.csv " + sha256(csv), "sums " + sha256(sumsFile) + " (snapshots/" + tag + ".sha256)",
                "runs " + runs.size());
    }

    /** The sums a sums file records, by path. */
    static Map<String, String> recorded(Path sumsFile) throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        for (String line : Files.readAllLines(sumsFile, StandardCharsets.UTF_8)) {
            if (line.isBlank()) continue;
            if (!line.matches("[0-9a-f]{64}  \\S.*")) throw new IOException(sumsFile + ": not a line of sha256sum: " + line);
            out.put(line.substring(66), line.substring(0, 64));
        }
        return out;
    }

    static List<String> check(Path docs) throws IOException {
        List<String> problems = new ArrayList<>();
        Path snapshots = docs.resolve("snapshots");
        if (!Files.isDirectory(snapshots)) return problems;
        List<Path> sumsFiles;
        try (Stream<Path> list = Files.list(snapshots)) {
            sumsFiles = list.filter(p -> p.getFileName().toString().endsWith(".sha256")).sorted().collect(Collectors.toList());
        }
        for (Path sumsFile : sumsFiles) {
            String tag = sumsFile.getFileName().toString().replaceFirst("\\.sha256$", "");
            Map<String, String> sums = recorded(sumsFile);
            Map<String, List<String>> byRun = new LinkedHashMap<>();
            for (Map.Entry<String, String> e : sums.entrySet()) {
                String path = e.getKey();
                if (path.equals("results.csv")) continue;
                Path file = docs.resolve(path);
                if (!Files.isRegularFile(file)) problems.add(tag + ": " + path + " is gone; a published run never changes");
                else if (!sha256(file).equals(e.getValue())) problems.add(tag + ": " + path + " changed; a published run never changes");
                String[] parts = path.split("/", 3);
                if (parts.length == 3 && parts[0].equals("runs")) byRun.computeIfAbsent(parts[1], k -> new ArrayList<>()).add(parts[2]);
            }
            for (Map.Entry<String, List<String>> e : byRun.entrySet()) {
                Path dir = docs.resolve("runs").resolve(e.getKey());
                if (!Files.isDirectory(dir)) continue;
                for (String f : files(dir)) {
                    if (!e.getValue().contains(f)) problems.add(tag + ": runs/" + e.getKey() + "/" + f + " is not in the snapshot; a published run never changes");
                }
            }
            Path digests = snapshots.resolve(tag + ".runs");
            if (Files.exists(digests)) {
                for (String line : Files.readAllLines(digests, StandardCharsets.UTF_8)) {
                    String[] f = line.split(" ");
                    if (f.length != 3 || !f[0].equals("run")) {
                        problems.add(tag + ".runs: not a run's digest: " + line);
                        continue;
                    }
                    Path dir = docs.resolve(f[1]);
                    try {
                        if (Files.isDirectory(dir) && !runDigest(dir).equals(f[2])) problems.add(tag + ": " + f[1] + "'s digest changed");
                    } catch (UncheckedIOException ex) {
                        problems.add(tag + ": " + f[1] + " cannot be read");
                    }
                }
            }
        }
        return problems;
    }
}

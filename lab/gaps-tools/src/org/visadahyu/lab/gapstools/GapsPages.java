package org.visadahyu.lab.gapstools;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Writes the tables and the figures of the platform gaps' pages from results.csv, never by hand, as GapsTable writes
 * the README's: the pages' words are written by people, the rows' figures only by this tool (the plan GapsPages of
 * 2026-11-29, after its audit).
 *
 *   GapsPages write RESULTS PAGE...   rewrites what lies between the markers, in each page; writes none if any refuses
 *   GapsPages check RESULTS PAGE...   fails if any page is not what RESULTS gives, or if a row of RESULTS is in no
 *                                     block of the pages given together and no "rows left out" marker names it
 *
 * The markers, each on one line, outside fenced code. After the keyword come key=value pairs split on spaces (a
 * value with a space, a comma or a colon of its own in double quotes), and a ':' after the last pair begins free
 * text. A list is split on commas outside double quotes.
 *
 *   <!-- rows behaviour=B part=P,P [android=V,V] [by=part] columns=C,C: free text -->
 *   ...the table...
 *   <!-- rows end -->
 *   <!-- rows left out behaviour=B part=P,P [android=V,V]: the reason -->
 *   <!-- count behaviour=B part=P,P [result=R] [android=V,V] -->7<!-- /count -->
 *   <!-- versions behaviour=B part=P,P [result=R] -->10, 11 and 12<!-- /versions -->
 *   GapsTable's images markers, around the README's images table
 *
 * Every marker selects the emulators' rows alone, so that no sentence or figure of a page changes by itself once a
 * phone has a row; with device=MODEL it selects that phone's rows alone (M6). A phone's rows, too, must each be shown or
 * left out by name.
 */
public final class GapsPages {
    static final String ROWS_END = "<!-- rows end -->";
    private static final String LEFT_OUT = "rows left out";
    private static final String MEASURED = "measured:";
    /** A line that holds count or versions markers. */
    private static final String INLINE = "inline";
    /** The first words that make a comment one of this tool's markers, or GapsTable's images markers. */
    private static final Set<String> KEYWORDS = Set.of("rows", "count", "versions", "/count", "/versions", "images");

    /** The columns a block may show, in no order of their own, with the headers the tool gives them. */
    static final Map<String, String> HEADERS = new LinkedHashMap<>();

    static {
        String[][] headers = {
            {"android", "Android"}, {"part", "Part"}, {"result", "Result"}, {"measured", "Measured"},
            {"trials", "Trials: events, rate (95 % interval; over boots)"}, {"boots", "Boots"}, {"observers", "Observers"},
            {"repeated", "Repeated"}, {"replicated", "Replicated"}, {"resolver", "Resolver"}, {"probe_commit", "Probe commit"},
            {"run", "Run"}, {"date", "Date"}, {"events", "Events"}, {"rate", "Rate"}, {"ci95", "95 % interval"},
            {"ci95_boots", "95 % interval over boots"}, {"source", "Source"}, {"source_read", "Source read"},
            {"advanced", "What Datapavan Advanced does"}, {"image", "Image"}, {"image_revision", "Image revision"},
            {"fingerprint", "Fingerprint"}, {"play_update", "Google Play system update"}, {"capture_sha256", "Capture SHA-256"},
            {"device", "Phone"}, {"maker", "Maker"}, {"maker_version", "Maker's version"},
        };
        for (String[] h : headers) HEADERS.put(h[0], h[1]);
    }

    /** The columns shown as code, as the README shows them; "-" stays plain. */
    private static final Set<String> CODE = Set.of("probe_commit", "capture_sha256", "fingerprint", "resolver", "image");

    /** The keys each marker takes; behaviour and part are required in all, columns in a block. */
    private static final Map<String, Set<String>> KEYS = Map.of(
            "rows", Set.of("behaviour", "part", "android", "by", "columns", "device"),
            LEFT_OUT, Set.of("behaviour", "part", "android", "device"),
            "count", Set.of("behaviour", "part", "result", "android", "device"),
            "versions", Set.of("behaviour", "part", "result", "device"));

    private GapsPages() {}

    public static void main(String[] args) throws IOException {
        if (args.length < 3 || !(args[0].equals("write") || args[0].equals("check"))) {
            System.err.println("usage: GapsPages write|check RESULTS_CSV PAGE...");
            System.exit(2);
        }
        List<Path> pages = new ArrayList<>();
        for (int i = 2; i < args.length; i++) pages.add(Path.of(args[i]));
        System.exit(run(args[0], Path.of(args[1]), pages, System.err));
    }

    /** One write or check over the pages given together; 0 when done, 1 on a refusal or, for check, a drift. */
    static int run(String command, Path csv, List<Path> paths, PrintStream err) throws IOException {
        List<List<String>> rows = GapsRows.read(csv);
        // Every page is read and written in memory first, so that a refusal in one leaves all of them as they were.
        List<Page> pages = new ArrayList<>();
        List<String> refusals = new ArrayList<>();
        for (Path path : paths) {
            try {
                pages.add(write(path.toString(), Files.readString(path, StandardCharsets.UTF_8), rows));
            } catch (IllegalStateException e) {
                refusals.add(e.getMessage());
            }
        }
        if (!refusals.isEmpty()) {
            for (String refusal : refusals) err.println(refusal);
            if (command.equals("write")) err.println("no page written");
            return 1;
        }
        if (command.equals("write")) {
            for (Page page : pages) {
                if (!page.text.equals(page.original)) Files.writeString(Path.of(page.name), page.text, StandardCharsets.UTF_8);
            }
            return 0;
        }
        List<String> problems = new ArrayList<>();
        for (Page page : pages) {
            for (String where : page.drift) {
                problems.add(where + ": not what " + csv + " gives; run lab/gaps-tools/build.sh and java -cp build/gaps-tools/classes "
                        + "org.visadahyu.lab.gapstools.GapsPages write " + csv + " " + page.name);
            }
        }
        problems.addAll(coverage(pages, rows));
        for (String problem : problems) err.println(problem);
        return problems.isEmpty() ? 0 : 1;
    }

    /** A page as the rows write it, beside the text it had, and what its markers select. */
    static final class Page {
        final String name;
        final String original;
        String text;
        /** "page:line" of each marker whose contents are not what the rows give. */
        final List<String> drift = new ArrayList<>();
        /** Each row a block shows, by its key (GapsRows.key), with the "page:line" of the first block that shows it. */
        final Map<String, String> shown = new LinkedHashMap<>();
        /** Each row a "rows left out" marker names, by its key, with the marker's "page:line". */
        final Map<String, String> leftOut = new LinkedHashMap<>();

        Page(String name, String original) {
            this.name = name;
            this.original = original;
        }
    }

    /**
     * The page with every block and inline figure written from the rows. Lines outside the markers are never
     * touched, and fenced code is left as it is, markers and all. A malformed marker, or a selection the rows cannot
     * give, is refused with an IllegalStateException that names the page and the marker's line.
     */
    static Page write(String name, String text, List<List<String>> rows) {
        Page page = new Page(name, text);
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].indexOf('\r') >= 0) throw refused(name + ":" + (i + 1), "a carriage return: write the page with LF line ends alone");
        }
        List<String> out = new ArrayList<>();
        String fence = null;
        int fenceLine = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String where = name + ":" + (i + 1);
            if (fence != null) {
                if (closes(line, fence)) fence = null;
                out.add(line);
                continue;
            }
            fence = opens(line);
            if (fence != null) {
                fenceLine = i + 1;
                out.add(line);
                continue;
            }
            String kind = kind(line, where);
            if (kind == null) {
                out.add(line);
            } else if (kind.equals(INLINE)) {
                out.add(inline(line, where, rows, page));
            } else if (kind.equals(ROWS_END) || kind.equals(GapsTable.IMAGES_END)) {
                throw refused(where, "an end marker without an opening one");
            } else if (kind.equals(LEFT_OUT)) {
                Marker marker = marker(LEFT_OUT, body(line, LEFT_OUT), where);
                for (List<String> row : select(marker, rows, where)) page.leftOut.putIfAbsent(GapsRows.key(row), where);
                out.add(line);
            } else {
                String end = kind.equals("rows") ? ROWS_END : GapsTable.IMAGES_END;
                int last = -1;
                for (int j = i + 1; j < lines.length && last < 0; j++) {
                    String inside = kind(lines[j], name + ":" + (j + 1));
                    if (end.equals(inside)) last = j;
                    else if (inside != null) throw refused(name + ":" + (j + 1), "a marker inside the block opened at line " + (i + 1));
                }
                if (last < 0) throw refused(where, "a block with no " + end);
                String table;
                if (kind.equals("rows")) {
                    Marker marker = marker("rows", body(line, "rows"), where);
                    List<List<String>> selected = select(marker, rows, where);
                    table = table(marker, selected, where);
                    for (List<String> row : selected) page.shown.putIfAbsent(GapsRows.key(row), where);
                } else {
                    table = GapsTable.images(rows);
                }
                List<String> written = Arrays.asList(table.split("\n"));
                if (!written.equals(Arrays.asList(lines).subList(i + 1, last))) page.drift.add(where);
                out.add(line);
                out.addAll(written);
                out.add(lines[last]);
                i = last;
            }
        }
        // A fence left open hides the rest of the page from the check, so it is refused, as CommonMark would not.
        if (fence != null) throw refused(name + ":" + fenceLine, "a fenced code block never closed");
        page.text = String.join("\n", out);
        return page;
    }

    /**
     * The fence a line opens, as CommonMark reads one: at most three spaces, then three or more ` or ~; after
     * backticks, the info string holds no backtick (else the line is inline code). Null for any other line.
     */
    private static String opens(String line) {
        int indent = run(line, ' ');
        if (indent > 3) return null;
        String rest = line.substring(indent);
        for (char c : new char[] {'`', '~'}) {
            int run = run(rest, c);
            if (run >= 3 && !(c == '`' && rest.substring(run).indexOf('`') >= 0)) return String.valueOf(c).repeat(run);
        }
        return null;
    }

    /** Whether a line closes the fence: at most three spaces, the same character at least as many times, no info string. */
    private static boolean closes(String line, String fence) {
        int indent = run(line, ' ');
        if (indent > 3) return false;
        String rest = line.substring(indent);
        int run = run(rest, fence.charAt(0));
        return run >= fence.length() && rest.substring(run).isBlank();
    }

    private static int run(String text, char c) {
        int n = 0;
        while (n < text.length() && text.charAt(n) == c) n++;
        return n;
    }

    /**
     * What a line outside fenced code holds: "rows", "rows left out", the rows end marker, one of GapsTable's images
     * markers, INLINE for a line with count or versions markers, or null for a line with none. Any "<!--" whose first
     * word is one of the markers' keywords, in any case and after any whitespace, must be that marker well formed and
     * in its place, or the line is refused: a near miss is never read as plain text.
     */
    private static String kind(String line, String where) {
        boolean inline = false;
        for (int open = line.indexOf("<!--"); open >= 0; open = line.indexOf("<!--", open + 4)) {
            String word = word(line, open + 4);
            String keyword = word.toLowerCase(Locale.ROOT);
            if (!KEYWORDS.contains(keyword)) continue;
            if (!word.equals(keyword) || !line.startsWith("<!-- " + keyword, open)) {
                throw refused(where, "a " + keyword + " marker begins \"<!-- " + keyword + "\": one space, and the keyword in lower case");
            }
            if (keyword.equals("rows") || keyword.equals("images")) {
                if (open != 0) throw refused(where, "a " + keyword + " marker stands alone on its line, from its first character");
            } else {
                inline = true;
            }
        }
        if (line.equals(GapsTable.IMAGES_START) || line.equals(GapsTable.IMAGES_END)) return line;
        if (line.startsWith("<!-- images")) throw refused(where, "not one of GapsTable's images markers, word for word");
        if (!line.startsWith("<!-- rows")) return inline ? INLINE : null;
        if (!line.endsWith("-->") || line.indexOf("-->") != line.length() - 3 || line.indexOf("<!--", 4) >= 0) {
            throw refused(where, "a rows marker is one line, alone, ending with its only \"-->\"");
        }
        String body = line.substring(4, line.length() - 3).strip().substring(4).strip();
        if (body.equals("end")) {
            if (!line.equals(ROWS_END)) throw refused(where, "the end marker is written " + ROWS_END);
            return ROWS_END;
        }
        if (body.equals("left out") || body.startsWith("left out ") || body.startsWith("left out:")) return LEFT_OUT;
        return "rows";
    }

    /** The words after a line marker's keyword ("rows", or "rows left out"), up to its "-->". */
    private static String body(String line, String keyword) {
        String inside = line.substring(4, line.length() - 3).strip().substring("rows".length()).strip();
        return keyword.equals(LEFT_OUT) ? inside.substring("left out".length()) : inside;
    }

    /** The word (letters, '/' and '_') that begins at or after any whitespace at a position. */
    private static String word(String text, int from) {
        int i = from;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) i++;
        int start = i;
        while (i < text.length() && (Character.isLetter(text.charAt(i)) || text.charAt(i) == '/' || text.charAt(i) == '_')) i++;
        return text.substring(start, i);
    }

    /** A line with its inline count and versions markers written (kind has checked their keywords); other comments are left. */
    private static String inline(String line, String where, List<List<String>> rows, Page page) {
        StringBuilder out = new StringBuilder();
        int from = 0;
        while (true) {
            int open = line.indexOf("<!--", from);
            if (open < 0) break;
            String word = word(line, open + 4);
            if (!KEYWORDS.contains(word)) {
                out.append(line, from, open + 4);
                from = open + 4;
                continue;
            }
            int close = line.indexOf("-->", open + 4);
            if (close < 0) throw refused(where, "a " + word + " marker is one line: no \"-->\" after it");
            if (word.startsWith("/")) throw refused(where, "<!-- " + word + " --> without an opening marker");
            String inside = line.substring(open + 4, close).strip();
            Marker marker = marker(word, inside.substring(word.length()), where);
            String ending = "<!-- /" + word + " -->";
            int end = line.indexOf(ending, close + 3);
            if (end < 0) throw refused(where, "a " + word + " marker without its " + ending + " on the same line");
            String old = line.substring(close + 3, end);
            if (old.contains("<!--")) throw refused(where, "a marker inside the " + word + " marker");
            List<List<String>> selected = select(marker, rows, where);
            String value = escape(word.equals("count") ? Integer.toString(selected.size()) : versions(selected));
            if (!old.equals(value)) page.drift.add(where);
            out.append(line, from, close + 3).append(value).append(ending);
            from = end + ending.length();
        }
        return out.append(line.substring(from)).toString();
    }

    /** One marker: its keyword, its key=value pairs (each value a list), and its free text after ':'. */
    static final class Marker {
        final String keyword;
        final Map<String, List<String>> pairs = new LinkedHashMap<>();
        String text = "";

        Marker(String keyword) {
            this.keyword = keyword;
        }

        String one(String key) {
            return pairs.get(key).get(0);
        }
    }

    /** Reads a marker's pairs and checks them against the keys its keyword takes. */
    static Marker marker(String keyword, String body, String where) {
        Marker marker = new Marker(keyword);
        int i = 0;
        while (true) {
            while (i < body.length() && body.charAt(i) == ' ') i++;
            if (i >= body.length()) break;
            if (body.charAt(i) == ':') {
                marker.text = body.substring(i + 1).strip();
                break;
            }
            int equals = i;
            while (equals < body.length() && " :=\"".indexOf(body.charAt(equals)) < 0) equals++;
            if (equals == i || equals >= body.length() || body.charAt(equals) != '=') {
                throw refused(where, "not a key=value pair: " + body.substring(i));
            }
            String key = body.substring(i, equals);
            List<String> values = new ArrayList<>();
            StringBuilder value = new StringBuilder();
            i = equals + 1;
            while (i < body.length() && body.charAt(i) != ' ' && body.charAt(i) != ':') {
                char c = body.charAt(i);
                if (c == '"') {
                    int quote = body.indexOf('"', i + 1);
                    if (quote < 0) throw refused(where, "an unclosed double quote in " + key + "=");
                    value.append(body, i + 1, quote);
                    i = quote + 1;
                } else if (c == ',') {
                    values.add(value.toString());
                    value.setLength(0);
                    i++;
                } else {
                    value.append(c);
                    i++;
                }
            }
            // An unquoted ':' begins the free text only before a space or the end: "measured:LABEL" must be quoted.
            if (i + 1 < body.length() && body.charAt(i) == ':' && !Character.isWhitespace(body.charAt(i + 1))) {
                throw refused(where, "a ':' inside " + key + "= unquoted: write the value in double quotes, as \"measured:LABEL\"");
            }
            values.add(value.toString());
            if (values.contains("")) throw refused(where, "an empty value in " + key + "=");
            if (marker.pairs.containsKey(key)) throw refused(where, key + "= given twice");
            marker.pairs.put(key, values);
        }
        Set<String> keys = KEYS.get(keyword);
        for (String key : marker.pairs.keySet()) {
            if (!keys.contains(key)) throw refused(where, "an unknown key " + key + "= in a " + keyword + " marker");
        }
        List<String> required = keyword.equals("rows") ? List.of("behaviour", "part", "columns") : List.of("behaviour", "part");
        for (String key : required) {
            if (!marker.pairs.containsKey(key)) throw refused(where, "a " + keyword + " marker without " + key + "=");
        }
        for (String key : List.of("behaviour", "result", "by", "device")) {
            if (marker.pairs.containsKey(key) && marker.pairs.get(key).size() > 1) throw refused(where, key + "= takes one value");
        }
        if (marker.pairs.containsKey("by") && !marker.one("by").equals("part")) throw refused(where, "by= takes only part");
        List<String> parts = marker.pairs.get("part");
        if (parts.contains("-") && parts.size() > 1) throw refused(where, "part=- stands alone");
        if (new LinkedHashSet<>(parts).size() < parts.size()) throw refused(where, "a part named twice in part=");
        if (keyword.equals(LEFT_OUT) && marker.text.isEmpty()) throw refused(where, "a rows left out marker without its reason after ':'");
        if (marker.pairs.containsKey("columns")) {
            for (String column : marker.pairs.get("columns")) {
                boolean extracted = column.startsWith(MEASURED) && column.length() > MEASURED.length();
                if (!HEADERS.containsKey(column) && !extracted) throw refused(where, "an unknown column " + column);
            }
        }
        return marker;
    }

    /**
     * The rows a marker selects, in the CSV's order (GapsRows.ROW_ORDER). A behaviour, a part, a version or a result
     * that selects no row is refused by name, so that a typo never selects nothing silently.
     */
    static List<List<String>> select(Marker marker, List<List<String>> rows, String where) {
        String behaviour = marker.one("behaviour");
        List<String> parts = marker.pairs.get("part");
        List<String> androids = marker.pairs.get("android");
        String result = marker.pairs.containsKey("result") ? marker.one("result") : null;
        List<List<String>> ofBehaviour = new ArrayList<>();
        String device = marker.pairs.containsKey("device") ? marker.one("device") : GapsCsv.EMULATOR;
        for (List<String> row : rows) if (column(row, "behaviour").equals(behaviour) && column(row, "device").equals(device)) ofBehaviour.add(row);
        if (ofBehaviour.isEmpty()) {
            throw refused(where, "behaviour=" + behaviour + (marker.pairs.containsKey("device") ? " device=" + device : "") + " selects no row");
        }
        for (String part : parts) {
            if (ofBehaviour.stream().noneMatch(r -> column(r, "part").equals(part))) {
                throw refused(where, "part=" + part + " selects no row: behaviour " + behaviour + " has no row of that part");
            }
        }
        List<List<String>> ofParts = new ArrayList<>();
        for (List<String> row : ofBehaviour) if (parts.contains(column(row, "part"))) ofParts.add(row);
        if (androids != null) {
            for (String android : androids) {
                if (ofParts.stream().noneMatch(r -> column(r, "android").equals(android))) {
                    throw refused(where, "android=" + android + " selects no row of the parts given");
                }
            }
        }
        List<List<String>> selected = new ArrayList<>();
        for (List<String> row : ofParts) {
            if (androids != null && !androids.contains(column(row, "android"))) continue;
            if (result != null && !column(row, "result").equals(result)) continue;
            selected.add(row);
        }
        if (selected.isEmpty()) throw refused(where, "result=" + result + " selects no row of the parts and versions given");
        selected.sort(GapsRows.ROW_ORDER);
        return selected;
    }

    /**
     * A block's table: a line per row, in the CSV's order; or, with by=part, a line per Android version and image,
     * with every column but android once for each part, in the order of part=, and "-" where a part has no row.
     */
    static String table(Marker marker, List<List<String>> rows, String where) {
        List<String> columns = marker.pairs.get("columns");
        // Two rows of one version and part look the same unless the table shows which image each is from.
        if (!columns.contains("image_revision") && !columns.contains("fingerprint")) {
            Set<String> seen = new LinkedHashSet<>();
            for (List<String> row : rows) {
                if (!seen.add(column(row, "android") + "|" + column(row, "part"))) {
                    throw refused(where, "two rows of Android " + column(row, "android") + ", part " + column(row, "part")
                            + ": show image_revision or fingerprint to tell them apart");
                }
            }
        }
        StringBuilder out = new StringBuilder();
        if (!marker.pairs.containsKey("by")) {
            List<String> headers = new ArrayList<>();
            for (String column : columns) headers.add(header(column));
            out.append(line(headers)).append(separator(headers.size()));
            for (List<String> row : rows) {
                List<String> cells = new ArrayList<>();
                for (String column : columns) cells.add(cell(column, row, where));
                out.append(line(cells));
            }
            return out.toString();
        }
        List<String> parts = marker.pairs.get("part");
        List<String> each = new ArrayList<>(columns);
        each.remove("android");
        List<String> headers = new ArrayList<>();
        if (columns.contains("android")) headers.add(header("android"));
        for (String part : parts) for (String column : each) headers.add(part + ": " + header(column));
        out.append(line(headers)).append(separator(headers.size()));
        // One line per image, in the order of API level, as the README's images table; a row joins its image's line.
        List<List<String>> byApi = new ArrayList<>(rows);
        byApi.sort((a, b) -> Double.compare(GapsTable.api(a), GapsTable.api(b)));
        Map<String, Map<String, List<String>>> lines = new LinkedHashMap<>();
        for (List<String> row : byApi) {
            String image = column(row, "api") + "|" + column(row, "image_revision") + "|" + column(row, "fingerprint");
            Map<String, List<String>> line = lines.computeIfAbsent(image, k -> new LinkedHashMap<>());
            if (line.put(column(row, "part"), row) != null) {
                throw refused(where, "two rows of one image of Android " + column(row, "android") + " for part " + column(row, "part"));
            }
        }
        for (Map<String, List<String>> line : lines.values()) {
            List<String> cells = new ArrayList<>();
            if (columns.contains("android")) cells.add(column(line.values().iterator().next(), "android"));
            for (String part : parts) {
                List<String> row = line.get(part);
                for (String column : each) cells.add(row == null ? "-" : cell(column, row, where));
            }
            out.append(line(cells));
        }
        return out.toString();
    }

    private static String header(String column) {
        return column.startsWith(MEASURED) ? column.substring(MEASURED.length()) : HEADERS.get(column);
    }

    /** One cell, as the README shows it, except the run: a link from the pages' folder, one below the runs' base. */
    private static String cell(String column, List<String> row, String where) {
        Map<String, String> r = GapsTable.named(row);
        if (column.startsWith(MEASURED)) return segment(row, column.substring(MEASURED.length()), where);
        String value = r.get(column);
        if (column.equals("trials")) return GapsTable.timing(r);
        if (column.equals("run")) return value.equals("-") ? "-" : "[" + value.substring(value.lastIndexOf('/') + 1) + "](../" + value + ")";
        if (CODE.contains(column)) {
            // Inside a code span, escapes and entities show as typed, so a value that needs one is refused instead.
            for (char c : "`|<&\\".toCharArray()) {
                if (value.indexOf(c) >= 0) {
                    throw refused(where, "a '" + c + "' in " + column + " of the row of Android " + r.get("android") + ", part " + r.get("part")
                            + ", which a code cell cannot show");
                }
            }
            return GapsTable.code(value);
        }
        return value;
    }

    /**
     * The value of the one segment of "measured" whose label is the label given, or else the one whose label begins
     * with it. "measured" is GapsRows' "label: value" segments joined by "; ", and a segment's label ends at its first
     * ": " outside parentheses (so "hostname (Watch read: strict)" holds no label). None, or several, is refused.
     */
    static String segment(List<String> row, String label, String where) {
        List<String> exact = new ArrayList<>();
        List<String> begins = new ArrayList<>();
        for (String segment : column(row, "measured").split("; ", -1)) {
            int colon = labelEnd(segment);
            if (colon < 0) continue;
            String name = segment.substring(0, colon);
            if (name.equals(label)) exact.add(segment.substring(colon + 2));
            if (name.startsWith(label)) begins.add(segment.substring(colon + 2));
        }
        List<String> found = exact.isEmpty() ? begins : exact;
        if (found.size() != 1) {
            throw refused(where, (found.isEmpty() ? "no" : found.size()) + " segments of measured labelled \"" + label
                    + "\" in the row of Android " + column(row, "android") + ", part " + column(row, "part") + "; one is needed");
        }
        return found.get(0);
    }

    /** Where a segment's label ends: its first ": " outside parentheses, or -1. */
    private static int labelEnd(String segment) {
        int depth = 0;
        for (int i = 0; i + 1 < segment.length(); i++) {
            char c = segment.charAt(i);
            if (c == '(') depth++;
            else if (c == ')' && depth > 0) depth--;
            else if (c == ':' && depth == 0 && segment.charAt(i + 1) == ' ') return i;
        }
        return -1;
    }

    /** The rows' Android versions, each once, in the order of API level: "10, 11 and 12". */
    static String versions(List<List<String>> rows) {
        List<List<String>> byApi = new ArrayList<>(rows);
        byApi.sort((a, b) -> Double.compare(GapsTable.api(a), GapsTable.api(b)));
        List<String> versions = new ArrayList<>();
        for (List<String> row : byApi) if (!versions.contains(column(row, "android"))) versions.add(column(row, "android"));
        if (versions.size() == 1) return versions.get(0);
        return String.join(", ", versions.subList(0, versions.size() - 1)) + " and " + versions.get(versions.size() - 1);
    }

    /**
     * The rows of the CSV that no block of the pages shows and no "rows left out" marker names, and the rows a
     * "rows left out" marker names although a block shows them: each a problem for check.
     */
    static List<String> coverage(List<Page> pages, List<List<String>> rows) {
        Map<String, String> shown = new LinkedHashMap<>();
        Map<String, String> leftOut = new LinkedHashMap<>();
        List<String> names = new ArrayList<>();
        for (Page page : pages) {
            names.add(page.name);
            page.shown.forEach(shown::putIfAbsent);
            page.leftOut.forEach(leftOut::putIfAbsent);
        }
        List<String> problems = new ArrayList<>();
        for (List<String> row : rows) {
            String key = GapsRows.key(row);
            String what = "the row of " + column(row, "behaviour") + ", part " + column(row, "part") + ", Android " + column(row, "android")
                    + (GapsCsv.phone(row) ? " (the phone " + column(row, "device") + ")" : " (image revision " + column(row, "image_revision") + ")");
            if (shown.containsKey(key) && leftOut.containsKey(key)) {
                problems.add(leftOut.get(key) + ": names as left out " + what + ", which the block at " + shown.get(key) + " shows");
            } else if (!shown.containsKey(key) && !leftOut.containsKey(key)) {
                problems.add(String.join(", ", names) + ": no block shows " + what + ", and no rows left out marker names it");
            }
        }
        return problems;
    }

    private static String column(List<String> row, String name) {
        return row.get(GapsCsv.COLUMNS.indexOf(name));
    }

    /**
     * A cell made safe for a page: '&' written "&amp;" and '<' "&lt;", so that no cell opens HTML, a comment or an
     * entity; a backslash doubled, then a pipe escaped, so that neither ends the cell nor escapes what follows.
     */
    static String escape(String cell) {
        return cell.replace("&", "&amp;").replace("<", "&lt;").replace("\\", "\\\\").replace("|", "\\|");
    }

    private static String line(List<String> cells) {
        StringBuilder out = new StringBuilder("|");
        for (String cell : cells) out.append(' ').append(escape(cell)).append(" |");
        return out.append('\n').toString();
    }

    private static String separator(int columns) {
        return "|" + "---|".repeat(columns) + "\n";
    }

    private static IllegalStateException refused(String where, String what) {
        return new IllegalStateException(where + ": " + what);
    }
}

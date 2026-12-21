package org.visadahyu.lab.gapstools;

import java.util.ArrayList;
import java.util.List;

/** The CSV of docs/platform-gaps/results.csv: RFC 4180, one row per line, a field quoted when it must be. */
final class GapsCsv {
    /** The columns, in order; docs/platform-gaps/README.md defines each. */
    static final List<String> COLUMNS = List.of(
            "behaviour", "part", "android", "api", "image", "image_revision", "archive_sha1", "image_files_sha256",
            "fingerprint", "security_patch", "play_update", "resolver", "emulator", "result", "measured", "trials",
            "events", "rate", "ci95", "ci95_boots", "source", "source_read", "advanced", "probe_commit", "date", "run",
            "capture_sha256", "boots", "observers", "repeated", "replicated", "device", "maker", "maker_version");

    /**
     * The columns from M1's boots to M6 (2026-11-29 to 2026-12-22), before the lab's phone: no "device", "maker" or
     * "maker_version". Every row under this header, or an earlier one, is an emulator's.
     */
    static final List<String> COLUMNS_BEFORE_PHONES = COLUMNS.subList(0, COLUMNS.indexOf("device"));

    /** What "device" says of a row that no phone gave. */
    static final String EMULATOR = "emulator";

    /**
     * The columns of M1's first build (2026-11-29), before the boots and the reference observer: no "ci95_boots",
     * "boots" or "observers". A results.csv with this header is still read, and written again with today's columns.
     */
    static final List<String> COLUMNS_M1_FIRST = List.of(
            "behaviour", "part", "android", "api", "image", "image_revision", "archive_sha1", "image_files_sha256",
            "fingerprint", "security_patch", "play_update", "resolver", "emulator", "result", "measured", "trials",
            "events", "rate", "ci95", "source", "source_read", "advanced", "probe_commit", "date", "run",
            "capture_sha256", "repeated", "replicated");

    /**
     * The columns before M1 (2026-11-14 to 2026-11-29): "watch" where "advanced" is now, and no "repeated". A
     * results.csv with this header is still read, and written again with the columns of today.
     */
    static final List<String> COLUMNS_BEFORE_M1 = List.of(
            "behaviour", "part", "android", "api", "image", "image_revision", "archive_sha1", "image_files_sha256",
            "fingerprint", "security_patch", "play_update", "resolver", "emulator", "result", "measured", "trials",
            "events", "rate", "ci95", "source", "source_read", "watch", "probe_commit", "date", "run",
            "capture_sha256", "replicated");

    private GapsCsv() {}

    /** Whether a header is one these tools read: today's, the one before the phones, M1's first build's, or the one before M1. */
    static boolean known(List<String> header) {
        return header.equals(COLUMNS) || header.equals(COLUMNS_BEFORE_PHONES) || header.equals(COLUMNS_M1_FIRST) || header.equals(COLUMNS_BEFORE_M1);
    }

    /**
     * A row read under the header given, in today's columns: "watch" becomes "advanced", "repeated" is "not yet",
     * a row of one boot, before the boots, has "-" in "ci95_boots", "boots" and "observers", and a row before the
     * phones is an emulator's: "device" says so, and "maker" and "maker_version" are "-".
     */
    static List<String> migrate(List<String> header, List<String> row) {
        if (header.equals(COLUMNS)) return row;
        if (!known(header)) throw new IllegalArgumentException("a header of neither today's columns nor those before them: " + header);
        List<String> out = new ArrayList<>();
        for (String column : COLUMNS) {
            String from = column.equals("advanced") && !header.contains("advanced") ? "watch" : column;
            if (header.contains(from)) out.add(row.get(header.indexOf(from)));
            else out.add(column.equals("repeated") ? "not yet" : column.equals("device") ? EMULATOR : "-");
        }
        return out;
    }

    /** Whether a row of today's columns is a phone's. */
    static boolean phone(List<String> row) {
        return !row.get(COLUMNS.indexOf("device")).equals(EMULATOR);
    }

    static List<String> parse(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                fields.add(field.toString());
                field.setLength(0);
            } else {
                field.append(c);
            }
        }
        if (quoted) throw new IllegalArgumentException("an unclosed quote: " + line);
        fields.add(field.toString());
        return fields;
    }

    static String format(List<String> fields) {
        StringBuilder line = new StringBuilder();
        for (String field : fields) {
            if (line.length() > 0) line.append(',');
            if (field.contains("\n")) throw new IllegalArgumentException("a field holds a line break: " + field);
            if (field.contains(",") || field.contains("\"")) {
                line.append('"').append(field.replace("\"", "\"\"")).append('"');
            } else {
                line.append(field);
            }
        }
        return line.toString();
    }
}

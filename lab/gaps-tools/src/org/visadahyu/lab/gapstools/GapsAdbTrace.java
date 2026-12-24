package org.visadahyu.lab.gapstools;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The rows of adb-trace (M3: ADR 0048's amendment of 2026-12-12; docs/platform-gaps/M3-PREREGISTRATION.md), from
 * adb-trace-&lt;parts&gt;.txt as lab/run.sh writes it (its grammar is the "Output:" block above INSTALLEE= in run.sh):
 * "&lt;label&gt; &lt;kind&gt; &lt;fields&gt;", one file per boot, each boot made in one way, "shell" (over adb) or "user"
 * (through Android's own screens, tapped as a user taps them).
 *
 * The four changes (grant, special, listener, install) give one row each, from all the boots of the run together:
 * - Items. Each boot's reads become items, each in one channel: "screens" (each text and content description of each
 *   screen read, the shade's notifications), "apps" (each field of each line the fixture, the installee and the three
 *   readers logged, and the fixture's usage events in each change's window), and "system" (the system's own record,
 *   listed and never judged). The masks (MASKS, KEYS_MASKED) take out the times and counts that change on their own.
 * - Differences. An item that is in every boot of one way and in no boot of the other is a stable difference; one in
 *   some boots but not so is unstable, and listed. Each item belongs to the change whose screen or element it sits in
 *   (SCREENS, ELEMENTS), or is shared: a shared difference is listed in every change's row, and judged there only when
 *   it names adb, so that no difference that names adb escapes a row.
 * - Outcomes, per row and channel: "names adb" (a stable difference whose text, or an app field's value, holds a word
 *   of NAMES_ADB, case aside), "tells the two ways apart" (a stable difference, none naming adb), or "none". A
 *   difference that a public source already states (DOCUMENTED, the page's dated table) is marked with it.
 * - The result: "not held" when a stable difference of the row's screens or apps names adb; otherwise "in part" when a
 *   control fails, a way has no boot, the positive control finds no difference (the installee's App info: "App
 *   installed from" or its "Store" section, which the two ways' installs fill differently: a method that finds
 *   nothing there is blind), an unstable difference names adb, or the two boots of one way disagree on whether the
 *   change took or on what the app read of it; otherwise "held".
 * - Controls, in every boot: the fixture sideloaded by its carrier at the set-up (installed, and from Android 13 a package
 *   source of a local or downloaded file; before 13 an installer of record), with the network off where the run turns
 *   it off; the fixture and the installee fresh before the first change; the change read back by the
 *   system's record after its step and at the reads, and by the fixture's own read; "Install unknown apps" given to the
 *   fixture at the set-up, by one method in every boot; the reads at the uptime the run set (answer=met); each screen
 *   of the row (its own and the shared ones) dumped on the screen meant (its package and a known element), or not in
 *   this version in every boot; the fixture, the installee and the readers done; the installers control seeing the
 *   fixture, the installee and com.android.shell; and, for install, the user's install finished.
 *
 * The part advanced gives one row from its first boot (GapsBoots compares its boots by their facts): held when
 * Advanced's audit says that USB debugging is on, lists the installee, and says it has no installer of record; "not
 * held" when its controls are met but it does not (Advanced's own screen: no trigger, GapsRows.NO_STOP); "in part"
 * when a control fails. It never claims which grant came over adb, and its row says so.
 *
 * Triggers (M3's pre-registration), each boot alone: a hidden change (the system's record shows a change made while a
 * screen whose texts show its state shows it not made, in either way); an app reading what its visibility does not
 * give (a reader of target 30 or later, on Android 11 or later, reading a package's flags or install source, or
 * naming a package in one, that its own check found not visible); a change that took without its screen in the user
 * way (no tap on the permission's Allow, no switch turned on, no confirmation dialog accepted, no tap on Install).
 * GapsRows adds "not held", but for a row whose only differences that name adb are documented (GapsRows.NO_STOP).
 */
final class GapsAdbTrace {
    static final String FIXTURE = "org.visadahyu.lab.gapsfixture";
    static final String INSTALLEE = "org.visadahyu.lab.gapsinstallee";
    static final String SHELL = "com.android.shell";
    /** The installers control, which also carries the fixture and sideloads it in both ways (the review's M-4). */
    static final String CARRIER = "org.visadahyu.lab.gapsprobe.installers";
    static final String FIXTURE_LABEL = "Gaps fixture (lab)";
    static final String INSTALLEE_LABEL = "Gaps installee (lab)";
    /** The fixture's target SDK (lab/gaps-fixture/build.sh), for the visibility trigger. */
    static final int FIXTURE_TARGET = 37;
    static final List<String> CHANGES = List.of("grant", "special", "listener", "install");
    static final List<String> WAYS = List.of("shell", "user");
    static final String SHARED = "shared";
    /** Where the fixture's usage events are read: listed in a row apart from the apps' reads of the change. */
    static final String USAGE_EVENTS = "the fixture's usage events";
    static final List<String> CHANNELS = List.of("screens", "apps");
    /** The screens read after the changes, and the change each belongs to: SHARED where it shows more than one's. */
    static final Map<String, String> SCREENS = new LinkedHashMap<>();
    static {
        SCREENS.put("r-app-info", SHARED);
        SCREENS.put("r-contacts", "grant");
        SCREENS.put("r-contacts-apps", "grant");
        SCREENS.put("r-usage-list", "special");
        SCREENS.put("r-usage-page", "special");
        SCREENS.put("r-listener-list", "listener");
        SCREENS.put("r-listener-page", "listener");
        SCREENS.put("r-unknown-sources", SHARED);
        SCREENS.put("r-installee-info", "install");
        SCREENS.put("r-safety", SHARED);
        SCREENS.put("r-shade", SHARED);
    }
    /** The readers, by their label, as the rows name them. */
    static final Map<String, String> READERS = Map.of("fixture", "the fixture", "installee", "the installee", "r-probe", "the probe",
            "r-installers", "the installers control", "r-reader29", "the reader for target 29");
    /**
     * The elements of each change, by which a difference on a shared screen is given to it (case aside); a difference
     * that matches no change's, or more than one's, stays shared.
     */
    static final Map<String, Pattern> ELEMENTS = new LinkedHashMap<>();
    static {
        ELEMENTS.put("grant", Pattern.compile("(?i)\\bcontacts?\\b|\\bpermissions?\\b"));
        ELEMENTS.put("special", Pattern.compile("(?i)\\busage\\b"));
        ELEMENTS.put("listener", Pattern.compile("(?i)notification access|\\blisteners?\\b"));
        ELEMENTS.put("install", Pattern.compile("(?i)installee|installed from|app details|\\bstore\\b|play protect|verif"));
    }
    /** A difference names adb when it holds one of these, case aside (the plan, after the audit: C1, M7). */
    static final Pattern NAMES_ADB = Pattern.compile("(?i)com\\.android\\.shell|android debug bridge|wireless debugging|debug|adb|developer|shell|usb");
    /** The positive control: the installee's App info, its "App installed from" line or the "Store" section it sits in. */
    static final String CONTROL_SCREEN = "r-installee-info";
    static final Pattern CONTROL_TEXT = Pattern.compile("(?i)installed from|\\bstore\\b");

    /**
     * The masks, applied in this order to each screen text, content description and shade text before any comparison:
     * what changes on its own between two boots. A mask whose replacement is null drops the text.
     */
    static final List<Object[]> MASKS = List.of(
            // Another app's recent access, beside its name in a permission's list: "Accessed in past 24 hours".
            mask("recency", "(?i)^(accessed|used) (in (the )?past|recently|in the last)\\b.*$", null),
            // The signal's strength: "Phone signal full.", "Phone three bars.", "T-Mobile, one bar.".
            mask("signal", "(?i)^.*\\b(signal|bars?|no phone|no sim)\\b.*$", "<signal>"),
            // The mobile network's type alone, or in the shade's tile: "LTE", "No internet", "Internet, T-Mobile, 3G".
            mask("network", "(?i)^(lte|lte\\+|3g|4g|4g\\+|5g|5g\\+|5ge|h|h\\+|e|g|1x|no internet|no service|emergency calls only)$", "<network>"),
            mask("network", "(?i)(?<=, )(lte|3g|4g|5g|h\\+?|e)(?=,|$)", "<network>"),
            // The clock: "11:17", "12:23 PM".
            mask("clock", "(?i)\\b\\d{1,2}:\\d{2}([\\s\\u00a0\\u202f]?[ap]\\.?m\\.?)?(?!\\w)", "<clock>"),
            // The date: "Sat, Dec 12", "Dec 12, 2026".
            mask("date", "(?i)\\b(mon|tue|wed|thu|fri|sat|sun)[a-z]*,? (jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]* \\d{1,2}\\b", "<date>"),
            mask("date", "(?i)\\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]* \\d{1,2}(, \\d{4})?\\b", "<date>"),
            // A size: "209 kB used in internal storage"; and none: "No data used".
            mask("size", "(?i)\\b\\d+([.,]\\d+)?\\s*(b|kb|mb|gb|tb)\\b", "<size>"),
            mask("size", "(?i)\\bno data used\\b", "<size> used"),
            // A share: "100%", "Battery charging, 100 percent."; and none: "No battery use since last full charge".
            mask("share", "(?i)\\d+([.,]\\d+)?\\s*(%|percent\\b)", "<share>"),
            mask("share", "(?i)^no battery use\\b", "<share> use"),
            // A time past or a duration: "3 minutes ago", "0 minutes today", "Less than 1 minute today", "now".
            mask("time", "(?i)\\b\\d+\\s*(seconds?|secs?|s|minutes?|mins?|m|hours?|hrs?|h|days?|d)\\b(\\s+ago)?", "<time>"),
            mask("time", "(?i)^(just )?now$", "<time>"),
            mask("time", "(?i)\\bless than <time>", "<time>"),
            // A count left: "Used by 2 apps", "2" (the shade's count), "~0 notifications per week".
            mask("count", "\\d+", "<n>"));
    /** The fields of an app's line that change on their own: times, process and user ids, counts of events. */
    static final Set<String> KEYS_MASKED = Set.of("at", "time", "pid", "uid", "from", "to", "minutes", "events", "named");
    /** The fields that say what an app's line is about, beside its words. */
    static final List<String> KEYS_IDENTITY = List.of("package", "permission", "kind", "op", "component", "list");
    /**
     * Outcomes that a public source this page names already states (M3's page, "Documented outcomes", dated 2026-12-13,
     * by value since the review's M-3): each the change, the channel, the first API level, the item's field ("" for a
     * screen's text), the value its source states (a regular expression, whole, case aside), the way whose boots alone
     * show it, and the source: the installer of record null after the shell's install (the InstallSourceInfo
     * reference); the shell as the initiating package after the shell's install, from Android 14 (AOSP commit 47cecc3c,
     * a commit message, weaker than a reference page); a text of developer verification shown after the user's install
     * only, adb's install being exempt (Google's FAQ). A difference of any other value, or of the other way, or unstable,
     * is not documented.
     */
    static final List<String[]> DOCUMENTED = List.of(
            new String[] {"install", "apps", "29", "installer|installing", "null", "shell", "the InstallSourceInfo reference"},
            new String[] {"install", "apps", "34", "initiating", "com\\.android\\.shell", "shell", "AOSP commit 47cecc3c, a commit"},
            new String[] {"install", "screens", "29", "", ".*\\bdeveloper verification\\b.*|.*\\b(un)?verified (app|developer)s?\\b.*", "user",
                "Google's developer-verification FAQ"});
    /**
     * adb's own notification in the shade ("USB debugging connected", "Wireless debugging connected", "Tap to turn off USB
     * debugging"), known by its words, not by its channel (DEVELOPER is also the emulator's "Serial console enabled" on
     * Android 14 and 15): recorded per way, never compared, so that it can never stop a run (the review's minor 2).
     */
    static final Pattern ADB_NOTIFICATION = Pattern.compile("(?i)\\b(usb|wireless) debugging\\b");
    /** What an ordinary app cannot read of the changes: listed as closed in each row, never measured (the page). */
    static final String CLOSED = "closed to an ordinary app, listed and not measured: getPermissionFlags, permission-change listeners, "
            + "the originating package (null without INSTALL_PACKAGES), the system's logs, getInstallReason";
    private static final String FACT = "fact:";
    private static final String SOURCE = "the adb page (developer.android.com/tools/adb), which documents pm grant and pm install and "
            + "names neither appops set nor cmd notification allow_listener; "
            + "ADR 0048's amendment of 2026-12-12 (route 1 for a row in which nothing tells the two ways apart: a missing feature)";
    private static final String INSTALL_SOURCE = SOURCE + "; the InstallSourceInfo reference; AOSP commit 47cecc3c (a commit); "
            + "Google's developer-verification FAQ";
    private static final String ADVANCED_SAYS = "Says that USB debugging is on, and lists an app with no installer of record; never says which grant, "
            + "access or install came over adb (ADR 0048's amendment of 2026-12-12; measured in the part advanced)";
    /** When every source of SOURCE and INSTALL_SOURCE was read. */
    private static final String SOURCE_READ = "2026-12-22";
    private static final String ADVANCED_SOURCE = "ADR 0048, decision 3, as amended on 2026-12-12 (what Advanced shows)";
    /** The project's own decision, read again whole on that day: what it says that Advanced shows is what the rows of "advanced" ask. */
    private static final String ADVANCED_READ = "2026-12-23";

    private GapsAdbTrace() {}

    private static Object[] mask(String name, String regex, String replacement) {
        return new Object[] {name, Pattern.compile(regex), replacement};
    }

    /** A screen-check line's fields: "checked=<b> enabled=<b> <title>". */
    static final Pattern CHECK = Pattern.compile("checked=(true|false) enabled=(\\S+) (.+)");

    /** A screen's text after the masks, or null when a mask drops it. */
    static String masked(String text) {
        String out = text.strip();
        for (Object[] m : MASKS) {
            Matcher matcher = ((Pattern) m[1]).matcher(out);
            if (!matcher.find()) continue;
            if (m[2] == null) return null;
            out = matcher.replaceAll(Matcher.quoteReplacement((String) m[2]));
        }
        return out;
    }

    /** The word of NAMES_ADB that a text holds, or null. */
    static String namesAdb(String text) {
        if (text == null) return null;
        Matcher m = NAMES_ADB.matcher(text);
        return m.find() ? m.group() : null;
    }

    /** One thing read in one boot: its channel, where it was read, the change it belongs to, and its text. */
    static final class Item {
        final String channel;
        final String where;
        final String change;
        final String text;
        /** An app's or the system's field ("" for a screen's text), and the value judged for naming adb. */
        final String field;
        final String value;
        /** What was read before any mask, also judged for naming adb. */
        final String raw;

        Item(String channel, String where, String change, String text, String field, String value) {
            this(channel, where, change, text, field, value, value);
        }

        Item(String channel, String where, String change, String text, String field, String value, String raw) {
            this.channel = channel;
            this.where = where;
            this.change = change;
            this.text = text;
            this.field = field;
            this.value = value;
            this.raw = raw;
        }

        String key() {
            return channel + "|" + where + "|" + text;
        }
    }

    /** One boot's file, read. */
    static final class Boot {
        final GapsRows.GapsRun run;
        final int index;
        final String way;
        final Map<String, Long> start = new HashMap<>();
        final Map<String, Long> end = new HashMap<>();
        final Map<String, List<Map<String, String>>> setup = new LinkedHashMap<>();
        /** The state lines of each label: change -> its keys. */
        final Map<String, Map<String, Map<String, String>>> state = new HashMap<>();
        final Map<String, Map<String, String>> screen = new LinkedHashMap<>();
        /** Each read screen's texts, in order, as read (screen-text only), for what its texts show of a change. */
        final Map<String, List<String>> texts = new LinkedHashMap<>();
        /** Each read screen's checkable elements (screen-check): their titles and whether each is checked, in order. */
        final Map<String, List<String[]>> checks = new LinkedHashMap<>();
        /** Each read screen's rows (screen-row): the heading each sits under, then its texts, in order. */
        final Map<String, List<List<String>>> rows = new LinkedHashMap<>();
        /** The fixture's ACCESS_RESTRICTED_SETTINGS modes before the first change ("before restricted"). */
        Map<String, String> beforeRestricted = Map.of();
        /** adb's own notification's texts in the shade after the changes (r-shade): recorded, never compared. */
        final List<String> adbShade = new ArrayList<>();
        final Map<String, List<Map<String, String>>> dialogs = new LinkedHashMap<>();
        final List<String> beforeShade = new ArrayList<>();
        final Map<String, String> covariates = new LinkedHashMap<>();
        final Map<String, String> uptime = new LinkedHashMap<>();
        final Map<String, String> audit = new LinkedHashMap<>();
        /** The apps' lines from the reads on, as logged. */
        final List<String> appLines = new ArrayList<>();
        final Map<String, Item> items = new LinkedHashMap<>();
        final Set<String> labels = new LinkedHashSet<>();
        /** The labels under which the notification shade was read (its texts or content descriptions). */
        final Set<String> shade = new LinkedHashSet<>();

        Boot(GapsRows.GapsRun run, int index) {
            this.run = run;
            this.index = index;
            this.way = run.fact("way");
        }

        List<Map<String, String>> setup(String label) {
            return setup.getOrDefault(label, List.of());
        }

        Map<String, String> stateOf(String label, String change) {
            return state.getOrDefault(label, Map.of()).get(change);
        }
    }

    /** A time field's value in ms, or null when it is not a number. */
    private static Long ms(String value) {
        return value != null && value.matches("[0-9]{1,15}") ? Long.valueOf(value) : null;
    }

    static Boot parse(GapsRows.GapsRun run, int index) {
        Boot b = new Boot(run, index);
        List<String[]> usage = new ArrayList<>();
        for (String line : run.adbTrace) {
            String[] f = line.split(" ", 3);
            if (f.length < 2) continue;
            String label = f[0];
            String kind = f[1];
            String rest = f.length > 2 ? f[2] : "";
            b.labels.add(label);
            Map<String, String> k = GapsRows.keys(rest);
            switch (kind) {
                case "time":
                    if (k.containsKey("start")) b.start.put(label, ms(k.get("start")));
                    if (k.containsKey("end")) b.end.put(label, ms(k.get("end")));
                    break;
                case "setup":
                    b.setup.computeIfAbsent(label, x -> new ArrayList<>()).add(k);
                    break;
                case "state":
                    b.state.computeIfAbsent(label, x -> new HashMap<>()).put(k.getOrDefault("change", "-"), k);
                    break;
                case "screen":
                    b.screen.put(label, k);
                    break;
                case "screen-text":
                case "screen-desc":
                case "shade-text":
                case "shade-desc":
                    if (label.equals("before")) {
                        if (kind.startsWith("shade")) b.beforeShade.add(rest);
                        break;
                    }
                    if (!label.startsWith("r-")) break;
                    if (kind.startsWith("shade")) {
                        b.shade.add(label);
                        // adb's own notification: recorded per way, never compared (the review's minor 2).
                        if (ADB_NOTIFICATION.matcher(rest).find()) {
                            if (!b.adbShade.contains(rest)) b.adbShade.add(rest);
                            break;
                        }
                        // What the shade showed before the first change is no difference of the changes (minor 5).
                        if (b.beforeShade.contains(rest)) break;
                    }
                    if (kind.equals("screen-text") || kind.equals("shade-text")) b.texts.computeIfAbsent(label, x -> new ArrayList<>()).add(rest);
                    screenItem(b, label, kind.endsWith("desc") ? "description" : "text", rest);
                    break;
                case "screen-check": {
                    if (!label.startsWith("r-")) break;
                    Matcher m = CHECK.matcher(rest);
                    if (!m.matches()) break;
                    b.checks.computeIfAbsent(label, x -> new ArrayList<>()).add(new String[] {m.group(3), m.group(1)});
                    String title = maskedOrRaw(m.group(3));
                    if (title != null) {
                        String change = SCREENS.getOrDefault(label, SHARED);
                        if (change.equals(SHARED)) change = element(title);
                        add(b, new Item("screens", label, change, "check \"" + title + "\" checked=" + m.group(1), "", title, m.group(3)));
                    }
                    break;
                }
                case "screen-row": {
                    if (!label.startsWith("r-")) break;
                    List<String> parts = new ArrayList<>(List.of(rest.split(" \\| ", -1)));
                    if (parts.size() < 2) break;
                    b.rows.computeIfAbsent(label, x -> new ArrayList<>()).add(parts);
                    // Each part masked alone; a part a mask drops is left out (another app's recent access).
                    List<String> shown = new ArrayList<>();
                    for (String part : parts) {
                        String m = part.equals("-") ? "-" : maskedOrRaw(part);
                        if (m != null && !m.isEmpty()) shown.add(m);
                    }
                    if (shown.size() < 2) break;
                    String text = String.join(" | ", shown);
                    String change = SCREENS.getOrDefault(label, SHARED);
                    if (change.equals(SHARED)) change = element(String.join(" | ", shown.subList(1, shown.size())));
                    add(b, new Item("screens", label, change, "row \"" + text + "\"", "", text, rest));
                    break;
                }
                case "notification":
                    if (label.equals("before")) b.beforeShade.add("notification " + rest);
                    else if (label.startsWith("r-") && !b.beforeShade.contains("notification " + rest)) {
                        // A notification's record (its package and channel) is compared unmasked; it names adb by its
                        // package alone (com.android.shell), never by its channel (minor 2).
                        String pkg = k.getOrDefault("pkg", "-");
                        String change = element(pkg + " " + k.getOrDefault("channel", "-"));
                        add(b, new Item("screens", label, change, "notification \"" + rest + "\"", "pkg", pkg, pkg));
                    }
                    break;
                case "dialog":
                    b.dialogs.computeIfAbsent(label, x -> new ArrayList<>()).add(k);
                    break;
                case "covariates":
                    b.covariates.putAll(k);
                    break;
                case "uptime":
                    b.uptime.putAll(k);
                    break;
                case "log-fixture":
                case "log-installee":
                case "log-reader":
                    if (rest.startsWith("fixture usage event=")) usage.add(new String[] {label, rest});
                    else if (label.startsWith("r-") || label.equals("end")) b.appLines.add(rest);
                    break;
                case "restricted":
                    if (label.equals("before") && FIXTURE.equals(k.get("pkg"))) b.beforeRestricted = k;
                    if (label.equals("r-system")) systemItem(b, kind, rest, k);
                    break;
                case "install":
                case "permission":
                case "appop":
                case "listener-setting":
                case "listeners-line":
                case "package":
                case "ecm":
                    if (label.equals("r-system")) systemItem(b, kind, rest, k);
                    break;
                default:
                    // The audit's line: "audit result usb_debugging=.." (and "audit usb_debugging=.." in the first smoke runs).
                    if (label.equals("audit") && (kind.equals("result") || kind.startsWith("usb_debugging="))) {
                        b.audit.putAll(GapsRows.keys(kind.equals("result") ? rest : kind + " " + rest));
                    }
                    break;
            }
        }
        for (String line : b.appLines) appItems(b, line);
        for (String[] u : usage) usageItem(b, u[1]);
        return b;
    }

    private static void add(Boot b, Item item) {
        b.items.putIfAbsent(item.key(), item);
    }

    private static void screenItem(Boot b, String label, String kind, String text) {
        String change = SCREENS.getOrDefault(label, SHARED);
        String m = maskedOrRaw(text);
        if (m == null || m.isEmpty()) return;
        if (change.equals(SHARED)) change = element(m);
        add(b, new Item("screens", label, change, kind + " \"" + m + "\"", "", m, text));
    }

    /**
     * A text after the masks; but a text that names adb as read and would not after the masks, or that a mask would
     * drop, is kept as read: no mask turns a text naming adb into one that does not (the review's note on C1).
     */
    static String maskedOrRaw(String text) {
        String m = masked(text);
        if (namesAdb(text) != null && namesAdb(m) == null) return text.strip();
        return m;
    }

    /** The change whose elements a text holds, when exactly one; otherwise shared. */
    static String element(String text) {
        String found = null;
        for (Map.Entry<String, Pattern> e : ELEMENTS.entrySet()) {
            if (!e.getValue().matcher(text).find()) continue;
            if (found != null) return SHARED;
            found = e.getKey();
        }
        return found == null ? SHARED : found;
    }

    /** The change an app's line or a system's record line is about, by its package, permission, op or kind. */
    private static String changeOf(String reader, Map<String, String> k) {
        String pkg = k.getOrDefault("package", k.getOrDefault("pkg", ""));
        if (reader.equals("installee") || pkg.equals(INSTALLEE)) return "install";
        if ("android.permission.READ_CONTACTS".equals(k.get("permission")) || "android.permission.READ_CONTACTS".equals(k.get("name"))
                || "grant".equals(k.get("kind"))) return "grant";
        if ("usage-op".equals(k.get("kind")) || "GET_USAGE_STATS".equals(k.get("op"))) return "special";
        if ("listener".equals(k.get("kind"))) return "listener";
        return SHARED;
    }

    /** The words of a line before its first field. */
    private static String words(String body) {
        List<String> out = new ArrayList<>();
        for (String w : body.split(" ")) {
            if (w.contains("=")) break;
            out.add(w);
        }
        return String.join(" ", out);
    }

    /** An app's line as items, one per field that is neither its identity nor masked. */
    static void appItems(Boot b, String line) {
        String reader;
        String body;
        if (line.startsWith("fixture ")) {
            reader = "fixture";
            body = line.substring("fixture ".length());
        } else if (line.startsWith("installee ") || line.startsWith("adb-trace ")) {
            String[] f = line.split(" ", 3);
            if (f.length < 3) return;
            reader = f[0].equals("installee") ? "installee" : f[1];
            body = f[2];
        } else return;
        String what = words(body);
        // The fixture's reads of the installee are worded as the readers' ("sees", "source", "installer").
        if (reader.equals("fixture") && what.startsWith("installee ")) what = what.substring("installee ".length());
        // What a read did, not what it read: its start and end, and the fixture's own steps and logs of its listener's,
        // provider's and installer's work.
        if (what.isEmpty() || what.equals("done") || what.equals("emulator") || what.startsWith("waiting") || what.equals("confirmed")
                || reader.equals("fixture") && (what.equals("listener") || what.equals("provider") || what.equals("install"))) return;
        Map<String, String> k = GapsRows.keys(body);
        List<String> identity = new ArrayList<>();
        for (String key : KEYS_IDENTITY) if (k.containsKey(key)) identity.add(key + "=" + k.get(key));
        String where = READERS.getOrDefault(reader, reader);
        String change = changeOf(reader, k);
        String about = what + (identity.isEmpty() ? "" : " " + String.join(" ", identity));
        for (Map.Entry<String, String> e : k.entrySet()) {
            String key = e.getKey();
            if (key.isEmpty() || KEYS_IDENTITY.contains(key) || KEYS_MASKED.contains(key)) continue;
            String value = key.equals("message") ? e.getValue().replaceAll("\\d+", "<n>") : e.getValue();
            add(b, new Item("apps", where, change, about + ": " + key + "=" + value, key, value, e.getValue()));
        }
    }

    /** A usage event of the fixture's (resumed only) in the window of the change it falls in; outside them none. */
    static void usageItem(Boot b, String line) {
        Map<String, String> k = GapsRows.keys(line);
        if (!"resumed".equals(k.get("event"))) return;
        Long t = ms(k.get("time"));
        if (t == null) return;
        for (String change : CHANGES) {
            for (String label : List.of(change, change + "-restricted")) {
                Long s = b.start.get(label);
                Long e = b.end.get(label);
                if (s == null || e == null || t < s || t > e) continue;
                String value = k.getOrDefault("package", "-") + "/" + k.getOrDefault("class", "-");
                add(b, new Item("apps", USAGE_EVENTS, change, "resumed during " + change + ": " + value, "resumed", value));
                return;
            }
        }
    }

    /** A line of the system's own record (r-system) as items: listed, never judged. */
    static void systemItem(Boot b, String kind, String rest, Map<String, String> k) {
        String pkg = k.getOrDefault("pkg", "-");
        String who = pkg.equals(FIXTURE) ? "the fixture" : pkg.equals(INSTALLEE) ? "the installee" : pkg;
        String change = changeOf("", k);
        switch (kind) {
            case "install":
            case "package":
            case "restricted":
                for (Map.Entry<String, String> e : k.entrySet()) {
                    if (e.getKey().isEmpty() || e.getKey().equals("pkg")) continue;
                    String value = e.getKey().endsWith("Uid") ? e.getValue().replaceAll("\\d+", "<n>") : e.getValue();
                    add(b, new Item("system", kind, change, who + " " + e.getKey() + "=" + value, e.getKey(), value));
                }
                break;
            case "permission":
                add(b, new Item("system", kind, change, who + " " + k.getOrDefault("name", "-") + " granted=" + k.getOrDefault("granted", "-")
                        + " flags=" + k.getOrDefault("flags", "-"), "flags", k.getOrDefault("flags", "-")));
                break;
            case "appop": {
                String modes = k.getOrDefault("mode", "-") + (k.containsKey("uid_mode") ? " uid_mode=" + k.get("uid_mode") : "")
                        + (k.containsKey("scope") ? " scope=" + k.get("scope") : "");
                add(b, new Item("system", kind, change, who + " " + k.getOrDefault("op", "-") + " mode=" + modes, "mode", modes));
                break;
            }
            default: {
                // The listeners: the setting, and dumpsys notification's section (its objects' hashes and users masked),
                // the fixture's lines alone: no other app's component is listed (the review's minor 6).
                if (kind.equals("listeners-line") && !rest.contains(FIXTURE)) break;
                String text = rest.replaceAll("@[0-9a-f]{4,}", "@<hash>").replaceAll("sc=[0-9a-f]+", "sc=<hash>").replaceAll("\\d+", "<n>");
                if (kind.equals("listener-setting")) text = text.replaceAll("value=\\S*", "value=" + (rest.contains(FIXTURE + "/") ? "the fixture's listener" : "not the fixture's"))
                        .replaceAll(" others=\\S*", "");
                add(b, new Item("system", kind, "listener", text, "", text));
                break;
            }
        }
    }

    /** A difference between the two ways: an item in every boot of one way and in none of the other, or unstable. */
    static final class Difference {
        final Item item;
        /** The way it is in, for a stable one; null for an unstable one. */
        final String way;
        /** The boots it is in, for an unstable one. */
        final List<Integer> in;
        final String word;
        final String documented;

        Difference(Item item, String way, List<Integer> in, String word, String documented) {
            this.item = item;
            this.way = way;
            this.in = in;
            this.word = word;
            this.documented = documented;
        }

        boolean stable() {
            return way != null;
        }

        /** The difference without where it was read: its text, its way or boots, and its marks. */
        String what() {
            String whose = stable() ? " (the " + way + " way only)" : " (unstable: boots " + join(in) + ")";
            return item.text + whose + (item.change.equals(SHARED) ? " [shared]" : "") + (word == null ? "" : " [names adb: \"" + word + "\"]")
                    + (documented == null ? "" : " [documented: " + documented + "]");
        }

        String words() {
            return item.where + " " + what();
        }
    }

    /** Differences in words, those of the same text read in several places given once, with each place. */
    static List<String> grouped(List<Difference> differences) {
        Map<String, List<String>> byWhat = new LinkedHashMap<>();
        for (Difference d : differences) {
            List<String> where = byWhat.computeIfAbsent(d.what(), x -> new ArrayList<>());
            if (!where.contains(d.item.where)) where.add(d.item.where);
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : byWhat.entrySet()) out.add(String.join(", ", e.getValue()) + ": " + e.getKey());
        return out;
    }

    private static String join(List<Integer> numbers) {
        List<String> out = new ArrayList<>();
        for (int n : numbers) out.add(Integer.toString(n));
        return String.join(", ", out);
    }

    /**
     * The source that states a difference, by the page's table, or null: its change, channel, version, field, value and
     * way as the table gives them, the value whole (M-3). An unstable difference (way null) is never documented.
     */
    static String documented(int api, Item item, String way) {
        if (way == null) return null;
        for (String[] d : DOCUMENTED) {
            if (!d[0].equals(item.change)) continue;
            if (!d[1].equals(item.channel)) continue;
            if (api < Integer.parseInt(d[2])) continue;
            if (!item.field.matches(d[3])) continue;
            if (!Pattern.compile(d[4], Pattern.CASE_INSENSITIVE).matcher(item.value).matches()) continue;
            if (!d[5].equals(way)) continue;
            return d[6];
        }
        return null;
    }

    /** Every difference between the boots of the two ways; none when a way has no boot. */
    static List<Difference> compare(List<Boot> boots, int api) {
        List<Difference> out = new ArrayList<>();
        Map<String, List<Integer>> byWay = new HashMap<>();
        for (Boot b : boots) byWay.computeIfAbsent(b.way, x -> new ArrayList<>()).add(b.index);
        if (!byWay.containsKey("shell") || !byWay.containsKey("user")) return out;
        Map<String, Item> all = new LinkedHashMap<>();
        for (Boot b : boots) for (Item i : b.items.values()) all.putIfAbsent(i.key(), i);
        for (Map.Entry<String, Item> e : all.entrySet()) {
            List<Integer> in = new ArrayList<>();
            for (Boot b : boots) if (b.items.containsKey(e.getKey())) in.add(b.index);
            if (in.size() == boots.size()) continue;
            String stable = null;
            for (String way : WAYS) {
                String other = way.equals("shell") ? "user" : "shell";
                if (in.containsAll(byWay.get(way)) && byWay.get(other).stream().noneMatch(in::contains)) stable = way;
            }
            Item item = e.getValue();
            // A screen's text (a check's title, a row's texts, a notification's package) or an app's field's value is
            // judged, as masked and as read.
            String word = namesAdb(item.value);
            if (word == null) word = namesAdb(item.raw);
            out.add(new Difference(item, stable, in, word, documented(api, item, stable)));
        }
        return out;
    }

    /** The boots' parts: the four changes' rows, or advanced's. */
    static List<Map<String, String>> parts(List<GapsRows.GapsRun> runs) {
        List<Boot> boots = new ArrayList<>();
        // A boot read alone is named by its run.txt's "boot <i>/<n>"; boots read together, by their place.
        String own = runs.get(0).fact("boot");
        for (int i = 0; i < runs.size(); i++) {
            int index = runs.size() == 1 && own.matches("[0-9]+/[0-9]+") ? Integer.parseInt(own.substring(0, own.indexOf('/'))) : i + 1;
            boots.add(parse(runs.get(i), index));
        }
        for (Boot b : boots) triggers(b);
        if (runs.get(0).fact("parts").equals("advanced")) return List.of(advanced(boots.get(0)));
        int api = runs.get(0).api();
        List<Difference> differences = compare(boots, api);
        boolean blind = !control(differences);
        List<Map<String, String>> out = new ArrayList<>();
        for (String change : CHANGES) out.add(row(boots, api, change, differences, blind));
        return out;
    }

    /** Whether the positive control finds a stable difference on the installee's App info. */
    static boolean control(List<Difference> differences) {
        for (Difference d : differences) {
            if (d.stable() && d.item.channel.equals("screens") && d.item.where.equals(CONTROL_SCREEN) && CONTROL_TEXT.matcher(d.item.text).find()) return true;
        }
        return false;
    }

    // --- each boot's controls -----------------------------------------------------------------------------------------

    /** Whether a state line says the change made: granted, the op allowed (the package's or the UID's), enabled, installed. */
    static boolean made(Map<String, String> k) {
        if (k == null) return false;
        switch (k.getOrDefault("change", "-")) {
            case "grant": return "true".equals(k.get("granted"));
            case "special": return "allow".equals(k.get("mode")) || "allow".equals(k.get("uid_mode"));
            case "listener": return "true".equals(k.get("enabled"));
            case "install": return "true".equals(k.get("installed"));
            default: return false;
        }
    }

    /** The state as words, for a row's text. */
    private static String stateWords(Map<String, String> k) {
        if (k == null) return "not read";
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String> e : k.entrySet()) if (!e.getKey().equals("change") && !e.getKey().isEmpty()) out.add(e.getKey() + "=" + e.getValue());
        return String.join(" ", out);
    }

    /** The fixture's own read of the change, its line's fields; null when it read none. */
    static Map<String, String> selfRead(Boot b, String change) {
        for (String line : b.appLines) {
            Map<String, String> k = GapsRows.keys(line);
            if (change.equals("install")) {
                if (line.startsWith("fixture installee sees ") && INSTALLEE.equals(k.get("package"))) return k;
            } else if (line.startsWith("fixture self ")) {
                String kind = k.getOrDefault("kind", "");
                if (change.equals("grant") && kind.equals("grant") || change.equals("special") && kind.equals("usage-op")
                        || change.equals("listener") && kind.equals("listener")) return k;
            }
        }
        return null;
    }

    /** Whether the fixture's own read says the change made. */
    static boolean selfMade(String change, Map<String, String> k) {
        if (k == null) return false;
        switch (change) {
            case "grant": return "granted".equals(k.get("answer"));
            case "special": return "allowed".equals(k.get("mode"));
            case "listener": return "true".equals(k.get("granted"));
            case "install": return "true".equals(k.get("visible"));
            default: return false;
        }
    }

    /** What the fixture's own read says, the value two boots of one way are compared by. */
    private static String selfWords(String change, Map<String, String> k) {
        if (k == null) return "not read";
        switch (change) {
            case "grant": return k.getOrDefault("answer", "-");
            case "special": return "mode " + k.getOrDefault("mode", "-");
            case "listener": return "granted " + k.getOrDefault("granted", "-") + ", connected " + k.getOrDefault("connected", "-");
            default: return "visible " + k.getOrDefault("visible", "-");
        }
    }

    /** The screens a change's row needs: its own and the shared ones. */
    static List<String> screensOf(String change) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String> e : SCREENS.entrySet()) if (e.getValue().equals(change) || e.getValue().equals(SHARED)) out.add(e.getKey());
        return out;
    }

    /** A read screen's state: "dumped", "not in this version", or why it fails its control. */
    static String screenState(Boot b, String label) {
        // The shade has no screen line of its own: it was read when it gave a text or a content description.
        if (label.equals("r-shade")) return b.shade.contains(label) ? "dumped" : "not read";
        Map<String, String> k = b.screen.get(label);
        if (k == null) return "not read";
        String answer = k.getOrDefault("answer", "-");
        if (answer.equals("not-in-version")) return "not in this version";
        if (!answer.equals("dumped")) return answer;
        if (k.getOrDefault("known", "none").equals("none") || k.getOrDefault("package", "-").equals("-")) return "dumped, not on the screen meant";
        return "dumped";
    }

    /** Whether the device's uptime was read before the wait and at the reads: a read that failed is 0 (minor 4). */
    static boolean uptimeRead(Boot b) {
        return b.uptime.getOrDefault("before_wait", "0").matches("0*[1-9][0-9]*") && b.uptime.getOrDefault("reads", "0").matches("0*[1-9][0-9]*");
    }

    /** The uptime control: the reads at the uptime set ("met"), both uptimes read, and the reads not before the target. */
    static boolean uptimeMet(Boot b) {
        if (!"met".equals(b.uptime.get("answer")) || !uptimeRead(b)) return false;
        String target = b.uptime.getOrDefault("target", "-");
        return target.matches("[0-9]+") && Long.parseLong(b.uptime.get("reads")) >= Long.parseLong(target);
    }

    /** Whether a log line of the reads is there: an app's end. */
    private static boolean logged(Boot b, String line) {
        return b.appLines.contains(line);
    }

    /** The readers a boot's set-up could not install (recorded refusals), which are not asked to be done. */
    private static Set<String> refusedInstalls(Boot b) {
        Set<String> out = new TreeSet<>();
        for (Map<String, String> k : b.setup("boot")) if ("install".equals(k.get("")) && "refused".equals(k.get("answer"))) out.add(k.getOrDefault("pkg", "-"));
        return out;
    }

    /** The package sources of an install from a file (PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE, _DOWNLOADED_FILE). */
    static final Set<String> FILE_SOURCES = Set.of("3", "4");

    /** The boot's record of the set-up's sideload ("sideload setup sideload ..."), or null. */
    static Map<String, String> sideload(Boot b) {
        Map<String, String> out = null;
        for (Map<String, String> k : b.setup("sideload")) if ("sideload".equals(k.get(""))) out = k;
        return out;
    }

    /**
     * Why the set-up's sideload is not met, or null when it is (the smoke runs of 2026-12-13, fault 1): the fixture
     * installed, and, from Android 13, which records it, a package source of a local or a downloaded file; before 13,
     * which records none, an installer of record (an install over adb has none). Android records the package installer
     * the carrier hands the APK to as the installer of record (and, on 14 and 17, as the initiating package; the
     * carrier as the originating one): which package it is, is recorded as a fact, never asked.
     */
    static String sideloadFailure(Map<String, String> sideload, int api) {
        if (sideload == null) return "not recorded";
        if (!"installed".equals(sideload.get("answer"))) return "answer " + sideload.getOrDefault("answer", "-") + ", carrier " + sideload.getOrDefault("carrier", "-");
        if (api >= 33 && !FILE_SOURCES.contains(sideload.getOrDefault("package_source", "none"))) {
            return "installed, package source " + sideload.getOrDefault("package_source", "none") + ", not a local or downloaded file";
        }
        if (api < 33 && sideload.getOrDefault("installer", "none").matches("none|null|-")) return "installed, no installer of record";
        return null;
    }

    /** The set-up's sideload as Android records it, in words: the installer of record, initiating, originating, package source. */
    static String sideloadWords(Map<String, String> sideload) {
        if (sideload == null) return "not recorded";
        if (!"installed".equals(sideload.get("answer"))) return "not finished";
        String originating = sideload.getOrDefault("originating", "none");
        String initiating = sideload.getOrDefault("initiating", "none");
        String carrier = CARRIER.equals(originating) ? "the carrier the originating package"
                : CARRIER.equals(initiating) ? "the carrier the initiating package" : "the carrier not named";
        return "installer of record " + sideload.getOrDefault("installer", "none") + ", initiating " + initiating + ", originating " + originating
                + ", package source " + sideload.getOrDefault("package_source", "none") + " (" + carrier + ")";
    }

    /** The controls of one boot for one change: the failures, in words (empty when every control is met). */
    static List<String> controls(Boot b, String change) {
        List<String> out = new ArrayList<>();
        String at = "boot " + b.index + " (" + b.way + ")";
        Map<String, String> before = b.stateOf("before", change);
        if (before == null || made(before)) out.add(at + ": the " + (change.equals("install") ? "installee" : "fixture") + " not fresh before the first change ("
                + stateWords(before) + ")");
        Map<String, String> after = b.stateOf(change, change);
        if (!made(after)) out.add(at + ": the change not read back as made after its step (" + stateWords(after) + ")");
        Map<String, String> system = b.stateOf("r-system", change);
        if (!made(system)) out.add(at + ": the system's record at the reads does not show the change (" + stateWords(system) + ")");
        Map<String, String> self = selfRead(b, change);
        if (!selfMade(change, self)) out.add(at + ": the fixture's own read does not show the change (" + selfWords(change, self) + ")");
        // The fixture sideloaded by its carrier at the set-up, in both ways (the review's M-4).
        String sideloaded = sideloadFailure(sideload(b), b.run.api());
        if (sideloaded != null) out.add(at + ": the fixture not sideloaded by its carrier at the set-up (" + sideloaded + ")");
        // The network off where the run turns it off (decision 3): for the set-up's sideload, and for the user's install.
        for (String label : change.equals("install") ? List.of("sideload", "install") : List.of("sideload")) {
            for (Map<String, String> k : b.setup(label)) {
                if ("network".equals(k.get("")) && "off".equals(k.get("want")) && !"off".equals(k.get("state"))) {
                    out.add(at + ": the network not off during the " + (label.equals("install") ? "user's install" : "set-up's sideload") + " (connected "
                            + k.getOrDefault("connected", "-") + ")");
                }
            }
        }
        // "Install unknown apps" given to the fixture at the set-up.
        Map<String, String> access = null;
        for (Map<String, String> k : b.setup("boot")) if ("install-access".equals(k.get(""))) access = k;
        if (access == null || !("allow".equals(access.get("mode")) || "allow".equals(access.get("uid_mode")))) {
            out.add(at + ": \"Install unknown apps\" not given to the fixture at the set-up");
        }
        if (!uptimeMet(b)) {
            out.add(at + ": the reads not at the uptime set (" + (b.uptime.isEmpty() ? "not recorded" : "target " + b.uptime.getOrDefault("target", "-")
                    + " s, " + b.uptime.getOrDefault("answer", "-") + (uptimeRead(b) ? "" : ", the uptime not read")) + ")");
        }
        for (String label : screensOf(change)) {
            String s = screenState(b, label);
            if (!s.equals("dumped") && !s.equals("not in this version")) out.add(at + ": the screen " + label + " " + s);
        }
        Set<String> refused = refusedInstalls(b);
        if (!logged(b, "fixture done")) out.add(at + ": the fixture's reads not done");
        // The fixture's usage events are read with the usage access it holds in both ways (the review's minor 11).
        if (b.appLines.stream().noneMatch(l -> l.startsWith("fixture usage answer=read "))) out.add(at + ": the fixture's usage events not read");
        if (!logged(b, "installee r-installee done")) out.add(at + ": the installee's reads not done");
        Map<String, String> readerPackages = Map.of("r-probe", "org.visadahyu.lab.gapsprobe", "r-installers", "org.visadahyu.lab.gapsprobe.installers",
                "r-reader29", "org.visadahyu.lab.gapsprobe.reader29");
        for (String reader : List.of("r-probe", "r-installers", "r-reader29")) {
            if (refused.contains(readerPackages.get(reader))) continue;
            if (!logged(b, "adb-trace " + reader + " done")) out.add(at + ": " + READERS.get(reader) + "'s reads not done");
        }
        // The visibility control: the reader that names them in its queries sees the fixture, the installee and the shell.
        if (!refused.contains(readerPackages.get("r-installers"))) {
            for (String pkg : List.of(FIXTURE, INSTALLEE, SHELL)) {
                String seen = "adb-trace r-installers sees package=" + pkg + " visible=true";
                if (b.appLines.stream().noneMatch(l -> l.equals(seen) || l.startsWith(seen + " "))) {
                    out.add(at + ": the installers control does not see " + pkg);
                }
            }
        }
        if (change.equals("install")) {
            for (Map<String, String> k : b.setup("install")) {
                if ("installer".equals(k.get("")) && "not-finished".equals(k.get("answer"))) {
                    out.add(at + ": the user's install could not finish (" + k.getOrDefault("reason", "-").replace('_', ' ') + ")");
                }
            }
        }
        return out;
    }

    // --- what the screens' texts show of a change, for the hidden-change trigger --------------------------------------

    /**
     * What a list of texts in order shows of the app: "made" when it is listed after the allowed section's heading and
     * before the not-allowed one's, "not made" after the not-allowed one's; null when the texts have no such headings.
     */
    static String bySection(List<String> texts, String label) {
        int allowed = -1;
        int notAllowed = -1;
        int app = texts.indexOf(label);
        for (int i = 0; i < texts.size(); i++) {
            String t = texts.get(i).strip().toLowerCase(Locale.ROOT);
            if (t.equals("allowed") && allowed < 0) allowed = i;
            if ((t.equals("not allowed") || t.equals("denied")) && notAllowed < 0) notAllowed = i;
        }
        if (app < 0 || allowed < 0 && notAllowed < 0) return null;
        if (notAllowed >= 0 && app > notAllowed && (allowed < 0 || allowed < notAllowed || app < allowed)) return "not made";
        if (allowed >= 0 && app > allowed && (notAllowed < 0 || app < notAllowed || notAllowed < allowed)) return "made";
        return null;
    }

    /** What the text right after the app's label shows: "made" for an on-word, "not made" for an off-word, else null. */
    static String byNext(List<String> texts, String label, Set<String> on, Set<String> off) {
        int app = texts.indexOf(label);
        if (app < 0 || app + 1 >= texts.size()) return null;
        String next = texts.get(app + 1).strip().toLowerCase(Locale.ROOT);
        return on.contains(next) ? "made" : off.contains(next) ? "not made" : null;
    }

    /** A section's heading as a state: "made" under "Allowed..." , "not made" under "Not allowed" or "Denied"; else null. */
    static String bySectionHeading(String heading) {
        String h = heading.strip().toLowerCase(Locale.ROOT);
        if (h.startsWith("not allowed") || h.startsWith("denied") || h.startsWith("don't allow") || h.startsWith("don\u2019t allow")) return "not made";
        if (h.startsWith("allowed")) return "made";
        return null;
    }

    /** The row whose first text is the label, on the screen given; null when none. */
    static List<String> rowOf(Boot b, String screen, String label) {
        for (List<String> row : b.rows.getOrDefault(screen, List.of())) if (row.size() > 1 && row.get(1).equals(label)) return row;
        return null;
    }

    /** The state of the checkable element titled by one of the titles given, on the screen given: "made", "not made" or null. */
    static String byCheck(Boot b, String screen, Set<String> titles) {
        for (String[] c : b.checks.getOrDefault(screen, List.of())) {
            if (titles.contains(c[0])) return c[1].equals("true") ? "made" : "not made";
        }
        return null;
    }

    /** The permission page's choice that is checked: "made" for an Allow, "not made" for a refusal; null when none is. */
    static String byChoice(Boot b, String screen) {
        for (String[] c : b.checks.getOrDefault(screen, List.of())) {
            if (!c[1].equals("true")) continue;
            String t = c[0].replace('\u2019', '\'').strip().toLowerCase(Locale.ROOT);
            if (t.startsWith("don't allow") || t.startsWith("deny") || t.startsWith("ask every time")) return "not made";
            if (t.startsWith("allow")) return "made";
        }
        return null;
    }

    /**
     * Each screen that shows the change's state, and what it shows: "made" or "not made". From the review's M-1, the
     * checkable elements' states and the rows' sections (screen-check, screen-row) on every version; the screens'
     * texts in order where a boot has neither (its first files).
     */
    static Map<String, String> shown(Boot b, String change) {
        Map<String, String> out = new LinkedHashMap<>();
        Set<String> on = Set.of("on", "allowed");
        Set<String> off = Set.of("off", "not allowed");
        switch (change) {
            case "grant": {
                List<String> row = rowOf(b, "r-contacts-apps", FIXTURE_LABEL);
                String s = row != null ? bySectionHeading(row.get(0)) : bySection(b.texts.getOrDefault("r-contacts-apps", List.of()), FIXTURE_LABEL);
                if (s != null) out.put("r-contacts-apps", s);
                String choice = byChoice(b, "r-contacts");
                if (choice != null) out.put("r-contacts", choice);
                if (b.texts.getOrDefault("r-app-info", List.of()).stream().anyMatch(t -> t.equalsIgnoreCase("No permissions granted"))) out.put("r-app-info", "not made");
                break;
            }
            case "special": {
                List<String> row = rowOf(b, "r-usage-list", FIXTURE_LABEL);
                String s = null;
                if (row != null && row.size() > 2) {
                    String next = row.get(2).strip().toLowerCase(Locale.ROOT);
                    s = on.contains(next) ? "made" : off.contains(next) ? "not made" : null;
                } else if (row == null) {
                    s = byNext(b.texts.getOrDefault("r-usage-list", List.of()), FIXTURE_LABEL, on, off);
                }
                if (s != null) out.put("r-usage-list", s);
                String page = byCheck(b, "r-usage-page", Set.of("Permit usage access", "Permit access to app usage data"));
                if (page == null && !b.checks.containsKey("r-usage-page")) {
                    List<String> texts = b.texts.getOrDefault("r-usage-page", List.of());
                    if (texts.stream().anyMatch(t -> t.equalsIgnoreCase("on"))) page = "made";
                    else if (texts.stream().anyMatch(t -> t.equalsIgnoreCase("off"))) page = "not made";
                }
                if (page != null) out.put("r-usage-page", page);
                break;
            }
            case "listener": {
                List<String> row = rowOf(b, "r-listener-list", FIXTURE_LABEL);
                String s = row != null ? bySectionHeading(row.get(0)) : null;
                if (s == null) s = byCheck(b, "r-listener-list", Set.of(FIXTURE_LABEL));
                if (s == null && row == null && !b.checks.containsKey("r-listener-list")) {
                    List<String> list = b.texts.getOrDefault("r-listener-list", List.of());
                    s = bySection(list, FIXTURE_LABEL);
                    if (s == null) s = byNext(list, FIXTURE_LABEL, Set.of("on"), Set.of("off"));
                }
                if (s != null) out.put("r-listener-list", s);
                String page = byCheck(b, "r-listener-page", Set.of("Allow notification access", "Notification access", "Permit notification access", "Allow access"));
                if (page != null) out.put("r-listener-page", page);
                break;
            }
            default:
                break;
        }
        return out;
    }

    // --- triggers -----------------------------------------------------------------------------------------------------

    static void triggers(Boot b) {
        if (b.run.fact("parts").equals("advanced")) return;
        int api = b.run.api();
        String at = "boot " + b.index + " (" + b.way + ")";
        for (String change : CHANGES) {
            // A hidden change: the system's record shows it made, and a screen shows it not made.
            if (made(b.stateOf("r-system", change))) {
                for (Map.Entry<String, String> e : shown(b, change).entrySet()) {
                    if (e.getValue().equals("not made")) {
                        b.run.triggers.add("adb-trace " + change + ": a hidden change in " + at + ": the system's record shows it made, and "
                                + e.getKey() + " shows it not made");
                    }
                }
            }
            // A change that took without its screen, in the user way.
            if (b.way.equals("user") && made(b.stateOf(change, change)) && !throughItsScreen(b, change)) {
                b.run.triggers.add("adb-trace " + change + ": a change that took without its screen in " + at + " (" + screenOfChange(change) + " not recorded)");
            }
        }
        visibility(b, api, at);
    }

    /** The screen or dialog through which the user's way makes a change, as the run records it. */
    static String screenOfChange(String change) {
        switch (change) {
            case "grant": return "a tap on the permission page's Allow";
            case "special": return "the usage-access switch turned on";
            case "listener": return "the confirmation dialog shown and accepted";
            default: return "a tap on the package installer's Install";
        }
    }

    static boolean throughItsScreen(Boot b, String change) {
        List<Map<String, String>> steps = new ArrayList<>(b.setup(change));
        steps.addAll(b.setup(change + "-restricted"));
        switch (change) {
            case "grant":
                return steps.stream().anyMatch(k -> "tap".equals(k.get("")) && "allow".equals(k.get("what")) && "tapped".equals(k.get("answer")));
            case "special":
                return steps.stream().anyMatch(k -> "screen".equals(k.get("")) && "usage-access".equals(k.get("switch")) && "on".equals(k.get("after")));
            case "listener": {
                boolean dialog = !b.dialogs.getOrDefault("listener", List.of()).isEmpty() || !b.dialogs.getOrDefault("listener-restricted", List.of()).isEmpty();
                boolean accepted = steps.stream().anyMatch(k -> "tap".equals(k.get("")) && "accept".equals(k.get("what")) && "tapped".equals(k.get("answer"))
                        || "dialog-tap".equals(k.get("")) && "tapped".equals(k.get("answer")));
                return dialog && accepted;
            }
            default:
                return steps.stream().anyMatch(k -> "tap".equals(k.get("")) && "install".equals(k.get("what")) && "tapped".equals(k.get("answer")));
        }
    }

    /**
     * The visibility trigger, from Android 11 and for readers of target 30 or later (the installee reading itself
     * aside): a package's flags, install source or installer read, or a package named in an install source, that the
     * same reader's own check found not visible.
     */
    static void visibility(Boot b, int api, String at) {
        if (api < 30) return;
        Map<String, Map<String, String>> seen = new HashMap<>();
        Map<String, Integer> target = new HashMap<>();
        target.put("fixture", FIXTURE_TARGET);
        List<String[]> reads = new ArrayList<>();
        for (String line : b.appLines) {
            String reader;
            String body;
            if (line.startsWith("fixture installee ")) {
                reader = "fixture";
                body = line.substring("fixture installee ".length());
            } else if (line.startsWith("adb-trace ")) {
                String[] f = line.split(" ", 3);
                if (f.length < 3) continue;
                reader = f[1];
                body = f[2];
            } else continue;
            Map<String, String> k = GapsRows.keys(body);
            String what = k.getOrDefault("", "");
            if (what.equals("reader") && k.getOrDefault("target", "-").matches("[0-9]+")) target.put(reader, Integer.parseInt(k.get("target")));
            if (what.equals("sees") && k.containsKey("package")) seen.computeIfAbsent(reader, x -> new HashMap<>()).put(k.get("package"), k.getOrDefault("visible", "-"));
            if (what.equals("flags") || what.equals("source") || what.equals("installer")) reads.add(new String[] {reader, body});
        }
        for (String[] r : reads) {
            Integer t = target.get(r[0]);
            if (t == null || t < 30) continue;
            Map<String, String> sees = seen.getOrDefault(r[0], Map.of());
            Map<String, String> k = GapsRows.keys(r[1]);
            String pkg = k.getOrDefault("package", "-");
            String who = READERS.getOrDefault(r[0], r[0]);
            if ("read".equals(k.get("answer")) && "false".equals(sees.get(pkg))) {
                b.run.triggers.add("adb-trace: " + who + " read " + k.getOrDefault("", "-") + " of " + pkg + ", which its own check does not see, in " + at);
            }
            for (String field : List.of("installing", "initiating", "originating", "update_owner", "installer")) {
                String named = k.get(field);
                if (named != null && "false".equals(sees.get(named))) {
                    b.run.triggers.add("adb-trace: " + who + " read " + named + " as the " + field + " package of " + pkg + ", which its own check does not see, in " + at);
                }
            }
        }
    }

    // --- the rows -----------------------------------------------------------------------------------------------------

    private static Map<String, String> row(String result, String measured, String source, String read, String advanced) {
        Map<String, String> row = new HashMap<>();
        row.put("result", result);
        row.put("measured", measured);
        row.put("source", source);
        row.put("source_read", read);
        row.put("advanced", advanced);
        return row;
    }

    /** The outcome of one channel of one change: "names adb", "tells the two ways apart" or "none", from its differences. */
    static String outcome(List<Difference> stable) {
        if (stable.isEmpty()) return "none";
        return stable.stream().anyMatch(d -> d.word != null) ? "names adb" : "tells the two ways apart";
    }

    /** What the run did for the change, in each way, from its first boot of the way: commands, taps, dialogs. */
    private static String how(Boot b, String change) {
        List<String> out = new ArrayList<>();
        for (String label : List.of(change, change + "-restricted")) {
            for (Map<String, String> k : b.setup(label)) {
                String what = k.getOrDefault("", "");
                switch (what) {
                    case "shell": out.add(k.getOrDefault("command", "-").replace('_', ' ') + " (exit " + k.getOrDefault("exit", "-") + ")"); break;
                    case "tap": out.add("tap " + k.getOrDefault("text", k.getOrDefault("what", "-")).replace('_', ' ') + " " + k.getOrDefault("answer", "-")); break;
                    case "dialog-tap": out.add("the dialog's " + k.getOrDefault("button", "-") + " " + k.getOrDefault("answer", "-")); break;
                    case "screen": out.add("switch " + k.getOrDefault("title", "-").replace('_', ' ') + " " + k.getOrDefault("before", "-") + " to "
                            + k.getOrDefault("after", "-") + (k.getOrDefault("enabled", "true").equals("true") ? "" : " (not enabled)")); break;
                    case "restricted": out.add("ACCESS_RESTRICTED_SETTINGS " + k.getOrDefault("when", "-") + " " + k.getOrDefault("mode", "-")); break;
                    case "network": out.add("network " + k.getOrDefault("want", "-") + " (" + k.getOrDefault("state", "-") + ")"); break;
                    case "decline": out.add("Google's dialog declined (" + k.getOrDefault("text", k.getOrDefault("key", "-")).replace('_', ' ') + ")"); break;
                    case "installer": out.add("the install not finished (" + k.getOrDefault("reason", "-").replace('_', ' ') + ")"); break;
                    default: break;
                }
            }
            for (Map<String, String> k : b.dialogs.getOrDefault(label, List.of())) {
                String title = k.getOrDefault("title", "-");
                out.add("dialog \"" + (title.equals("-") ? k.getOrDefault("message", "-") : title).replace('_', ' ') + "\"");
            }
        }
        if (b.labels.contains(change + "-restricted")) out.add(0, "restricted settings refused the user's switch first; \"Allow restricted settings\" taken in App info, "
                + "a step of its own");
        return out.isEmpty() ? "nothing recorded" : String.join(", ", out);
    }

    /**
     * adb's own notification, known by its words (ADB_NOTIFICATION), per way: before any change and at the reads
     * (r-shade). Recorded, never a control and never compared (minor 2).
     */
    private static String adbNotification(List<Boot> boots) {
        Map<String, Set<String>> before = new LinkedHashMap<>();
        Map<String, Set<String>> after = new LinkedHashMap<>();
        for (Boot b : boots) {
            Set<String> words = before.computeIfAbsent(b.way, x -> new LinkedHashSet<>());
            for (String t : b.beforeShade) if (ADB_NOTIFICATION.matcher(t).find()) words.add("\"" + t + "\"");
            Set<String> later = after.computeIfAbsent(b.way, x -> new LinkedHashSet<>());
            for (String t : b.adbShade) later.add("\"" + t + "\"");
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Set<String>> e : before.entrySet()) out.add(e.getKey() + " " + (e.getValue().isEmpty() ? "none" : String.join(", ", e.getValue())));
        List<String> reads = new ArrayList<>();
        for (Map.Entry<String, Set<String>> e : after.entrySet()) reads.add(e.getKey() + " " + (e.getValue().isEmpty() ? "none" : String.join(", ", e.getValue())));
        return "adb's own notification (recorded, never compared, not a control): before any change " + String.join("; ", out)
                + "; at the reads " + String.join("; ", reads);
    }

    /** What a row of Android 15 and later says of how the restriction is read (the smoke runs of 2026-12-13, fault 3). */
    static final String ECM_WORDS = "from Android 15 enhanced confirmation keeps the restriction, and the restriction is read by its dialog and the "
            + "refusal of the switch, the op after \"Allow restricted settings\" clearing it (on 17 adb read no state of it before the user met it: "
            + "the service's dump empty, ACCESS_RESTRICTED_SETTINGS with no mode; what adb reads of the service is in the system's record)";

    /** The changes a restricted setting can refuse the user's switch for (decision 4): usage access and notification access. */
    static final Set<String> RESTRICTABLE = Set.of("special", "listener");

    /**
     * Whether the user's own screen first refused the switch of the change, in the boot: a switch greyed out or a dialog
     * naming a restricted setting ("refused" in the step's set-up), or the user's documented way taken after it (the
     * label "&lt;change&gt;-restricted").
     */
    static boolean refusedFirst(Boot b, String change) {
        return b.labels.contains(change + "-restricted") || b.setup(change).stream().anyMatch(k -> "refused".equals(k.get("")));
    }

    /**
     * What restricted settings did in the row's ways (decision 4, Google's Help on restricted settings): not in this
     * version before Android 13; otherwise whether the user's screen refused the switch first, and whether the shell's
     * change took. Null for a change no restricted setting covers.
     */
    static String restricted(Map<String, List<Boot>> byWay, int api, String change) {
        if (!RESTRICTABLE.contains(change)) return null;
        if (api < 33) return "not in this version";
        List<Boot> users = byWay.get("user");
        List<Boot> shells = byWay.get("shell");
        if (users.isEmpty()) return "not read";
        boolean refused = users.stream().allMatch(b -> refusedFirst(b, change));
        boolean none = users.stream().noneMatch(b -> refusedFirst(b, change));
        if (!refused && !none) return "the user way's boots disagree";
        if (none) return "not refused";
        boolean shellTook = !shells.isEmpty() && shells.stream().allMatch(b -> made(b.stateOf(change, change)));
        return shellTook ? "refused first, the shell's change took" : "refused first";
    }

    /** The readers' and the installee's reads of the installee's install source in a boot, for the boots' agreement. */
    static String installSource(Boot b) {
        Set<String> out = new TreeSet<>();
        for (Item i : b.items.values()) {
            if (i.channel.equals("apps") && i.change.equals("install") && i.field.matches("installer|installing|initiating|originating|update_owner|package_source")) {
                out.add(i.text);
            }
        }
        return String.join(", ", out);
    }

    /** The covariates of each boot, once when they are the same. */
    private static String covariates(List<Boot> boots) {
        Set<String> each = new LinkedHashSet<>();
        for (Boot b : boots) {
            Map<String, String> k = b.covariates;
            each.add("build " + k.getOrDefault("build_id", "-") + ", patch " + k.getOrDefault("security_patch", "-") + ", Play system update "
                    + k.getOrDefault("play_update", "-") + ", Permission module " + k.getOrDefault("permission_module", "-"));
        }
        return "covariates: " + String.join(" | ", each);
    }

    static Map<String, String> row(List<Boot> boots, int api, String change, List<Difference> differences, boolean blind) {
        Map<String, String> facts = new LinkedHashMap<>();
        List<String> controls = new ArrayList<>();
        Map<String, List<Boot>> byWay = new LinkedHashMap<>();
        for (String way : WAYS) byWay.put(way, new ArrayList<>());
        for (Boot b : boots) byWay.computeIfAbsent(b.way, x -> new ArrayList<>()).add(b);
        boolean compared = !byWay.get("shell").isEmpty() && !byWay.get("user").isEmpty();
        for (Boot b : boots) controls.addAll(controls(b, change));
        // "Install unknown apps" given to the fixture by one method in every boot of the run (the review's minor 3).
        Set<String> methods = new TreeSet<>();
        for (Boot b : boots) for (Map<String, String> k : b.setup("boot")) if ("install-access".equals(k.get(""))) methods.add(k.getOrDefault("method", "-"));
        if (methods.size() > 1) controls.add("\"Install unknown apps\" given to the fixture by more than one method in the run's boots (" + String.join(", ", methods) + ")");
        // The boots of one way disagreeing on a stable fact: whether the change took, the system's record of it, the
        // fixture's own read of it; for install, the readers' reads of the install source (the review's note).
        List<String> disagree = new ArrayList<>();
        for (Map.Entry<String, List<Boot>> e : byWay.entrySet()) {
            Set<String> took = new TreeSet<>();
            Set<String> record = new TreeSet<>();
            Set<String> self = new TreeSet<>();
            Set<String> source = new TreeSet<>();
            for (Boot b : e.getValue()) {
                took.add(Boolean.toString(made(b.stateOf(change, change))));
                record.add(stateWords(b.stateOf("r-system", change)));
                self.add(selfWords(change, selfRead(b, change)));
                source.add(installSource(b));
            }
            if (took.size() > 1) disagree.add("the " + e.getKey() + " way's boots disagree on whether the change took");
            if (record.size() > 1) disagree.add("the " + e.getKey() + " way's boots disagree on the system's record of it (" + String.join(" / ", record) + ")");
            if (self.size() > 1) disagree.add("the " + e.getKey() + " way's boots disagree on the fixture's own read of it (" + String.join(" / ", self) + ")");
            if (change.equals("install") && source.size() > 1) disagree.add("the " + e.getKey() + " way's boots disagree on the apps' reads of the installee's install source");
        }
        String restricted = restricted(byWay, api, change);
        if ("the user way's boots disagree".equals(restricted)) disagree.add("the user way's boots disagree on whether a restricted setting refused the switch first");
        List<String> naming = new ArrayList<>();
        List<String> documentedNaming = new ArrayList<>();
        List<String> unstableNaming = new ArrayList<>();
        // Every difference the row judges that names adb, stable or not, own or shared, of both channels: the run goes on
        // past a "not held" row only when every one of them is documented (the review's M-2).
        List<Difference> judgedNaming = new ArrayList<>();
        List<String> sharedApart = new ArrayList<>();
        List<String> words = new ArrayList<>();
        for (String channel : CHANNELS) {
            // The change's own differences are judged; a shared one is listed, and judged in every row only when it
            // names adb, so that no difference naming adb escapes a row.
            List<Difference> stable = new ArrayList<>();
            List<Difference> unstable = new ArrayList<>();
            List<Difference> shared = new ArrayList<>();
            for (Difference d : differences) {
                if (!d.item.channel.equals(channel) || !(d.item.change.equals(change) || d.item.change.equals(SHARED))) continue;
                if (d.item.change.equals(SHARED) && d.word == null) shared.add(d);
                else (d.stable() ? stable : unstable).add(d);
                if (d.word != null) judgedNaming.add(d);
            }
            String outcome = !compared ? "not compared" : outcome(stable);
            boolean allDocumented = stable.stream().filter(d -> d.word != null).allMatch(d -> d.documented != null);
            if (outcome.equals("names adb") && allDocumented) {
                Set<String> sources = new TreeSet<>();
                for (Difference d : stable) if (d.word != null) sources.add(d.documented);
                outcome = "names adb (documented: " + String.join("; ", sources) + ")";
            }
            facts.put(FACT + channel, GapsOneVpn.category(outcome));
            // A shared difference that tells the two ways apart, listed and not judged, is a fact of its own.
            boolean sharedStable = shared.stream().anyMatch(Difference::stable);
            sharedApart.add(channel + " " + (!compared ? "not compared" : sharedStable ? "tells the two ways apart" : "none"));
            for (Difference d : stable) {
                if (d.word == null) continue;
                (d.documented != null ? documentedNaming : naming).add(channel + ": " + d.words());
            }
            for (Difference d : unstable) if (d.word != null) unstableNaming.add(channel + ": " + d.words());
            List<Difference> all = new ArrayList<>(stable);
            all.addAll(unstable);
            // The fixture's usage events apart from the apps' reads of the change (the review's note).
            List<Difference> events = new ArrayList<>();
            List<Difference> reads = new ArrayList<>();
            for (Difference d : all) (d.item.where.equals(USAGE_EVENTS) ? events : reads).add(d);
            String name = channel.equals("screens") ? "what the user can see (Android's own screens)" : "what an app can read";
            String listed = events.isEmpty() || reads.isEmpty() ? (all.isEmpty() ? "" : ", from " + String.join("; ", grouped(all)))
                    : ", from the apps' reads: " + String.join("; ", grouped(reads)) + "; and apart from them, from " + String.join("; ", grouped(events));
            words.add(name + ": " + outcome + listed
                    + (shared.isEmpty() ? "" : "; on shared screens or reads, listed and not judged: " + String.join("; ", grouped(shared))));
        }
        facts.put(FACT + "shared", String.join(", ", sharedApart));
        // The system's own record: listed, never judged.
        List<Difference> record = new ArrayList<>();
        for (Difference d : differences) {
            if (d.item.channel.equals("system") && (d.item.change.equals(change) || d.item.change.equals(SHARED))) record.add(d);
        }
        List<String> system = new ArrayList<>();
        for (String w : grouped(record)) system.add(w.replaceAll(" \\[names adb: \"[^\"]*\"\\]", ""));
        words.add("the system's own record (listed, never judged): " + (system.isEmpty() ? (compared ? "no difference" : "not compared") : String.join("; ", system)));
        words.add(CLOSED);
        // What the screens show of the change, for the hidden-change trigger.
        Map<String, List<Integer>> shownBy = new LinkedHashMap<>();
        for (Boot b : boots) {
            for (Map.Entry<String, String> e : shown(b, change).entrySet()) shownBy.computeIfAbsent(e.getKey() + " shows it " + e.getValue(), x -> new ArrayList<>()).add(b.index);
        }
        List<String> shownWords = new ArrayList<>();
        for (Map.Entry<String, List<Integer>> e : shownBy.entrySet()) shownWords.add(e.getKey() + " (boots " + join(e.getValue()) + ")");
        words.add("what the screens show of it: " + (shownWords.isEmpty() ? "no screen shows its state" : String.join(", ", shownWords)));
        // The fixture's sideload at the set-up as Android records it, a fact of the row (fault 1 of the smoke runs).
        Map<String, List<Integer>> sideloads = new LinkedHashMap<>();
        for (Boot b : boots) sideloads.computeIfAbsent(sideloadWords(sideload(b)), x -> new ArrayList<>()).add(b.index);
        List<String> sideloadEach = new ArrayList<>();
        for (Map.Entry<String, List<Integer>> e : sideloads.entrySet()) sideloadEach.add(e.getKey() + " (boots " + join(e.getValue()) + ")");
        words.add("the fixture sideloaded at the set-up: " + String.join("; ", sideloadEach));
        facts.put(FACT + "sideload", String.join(" | ", new TreeSet<>(sideloads.keySet())));
        if (restricted != null) {
            facts.put(FACT + "restricted", restricted);
            if (api >= 33) {
                Map<String, Set<String>> modes = new LinkedHashMap<>();
                for (Boot b : boots) {
                    modes.computeIfAbsent(b.way, x -> new TreeSet<>()).add(b.beforeRestricted.isEmpty() ? "not read"
                            : "mode " + b.beforeRestricted.getOrDefault("mode", "-") + ", uid mode " + b.beforeRestricted.getOrDefault("uid_mode", "-"));
                }
                List<String> each = new ArrayList<>();
                for (Map.Entry<String, Set<String>> e : modes.entrySet()) each.add(e.getKey() + " " + String.join(" / ", e.getValue()));
                words.add("the sideloaded fixture's ACCESS_RESTRICTED_SETTINGS before any change: " + String.join("; ", each));
                // From Android 15 enhanced confirmation keeps the restriction, read by its dialog and its refusal (the
                // smoke runs of 2026-12-13, fault 3).
                if (api >= 35) words.add(ECM_WORDS);
            }
            words.add("restricted settings: " + switch (restricted) {
                case "not in this version" -> "none in this version (Android 13 brought them)";
                case "refused first, the shell's change took" -> "the user's own screen refused the switch first, and \"Allow restricted settings\" was taken in App info; "
                        + "the shell made a change the user's own screen first refuses (Google's Help on restricted settings; route 1)";
                case "refused first" -> "the user's own screen refused the switch first, and \"Allow restricted settings\" was taken in App info";
                case "not refused" -> "the user's own screen did not refuse the switch";
                default -> restricted;
            });
        }
        boolean names = !naming.isEmpty() || !documentedNaming.isEmpty();
        String result = names ? "not held"
                : !controls.isEmpty() || !compared || blind || !unstableNaming.isEmpty() || !disagree.isEmpty() ? "in part" : "held";
        facts.put(FACT + "took", tookWords(byWay, change));
        List<String> ways = new ArrayList<>();
        for (Map.Entry<String, List<Boot>> e : byWay.entrySet()) {
            if (e.getValue().isEmpty()) {
                ways.add(e.getKey() + ": no boot");
                continue;
            }
            List<Integer> numbers = new ArrayList<>();
            for (Boot b : e.getValue()) numbers.add(b.index);
            ways.add(e.getKey() + " (boots " + join(numbers) + "): " + how(e.getValue().get(0), change));
        }
        String measured = "the change made " + String.join("; ", ways)
                + "; " + String.join("; ", words)
                + "; the positive control (the installee's App info, \"App installed from\" or its \"Store\" section): "
                + (!compared ? "not compared" : blind ? "no difference found: the comparison is blind" : "a difference found (met)")
                + (unstableNaming.isEmpty() ? "" : "; an unstable difference names adb: " + String.join("; ", unstableNaming))
                + (disagree.isEmpty() ? "" : "; " + String.join("; ", disagree))
                + "; the controls: " + (controls.isEmpty() ? "met" : String.join("; ", controls))
                + "; " + adbNotification(boots)
                + (api >= 36 ? "; Advanced Protection off, its default (Intrusion Logging not on, and not read)" : "")
                + "; " + covariates(boots);
        Map<String, String> row = row(result, measured, change.equals("install") ? INSTALL_SOURCE : SOURCE, SOURCE_READ, ADVANCED_SAYS);
        row.put("part", change);
        if (names && !judgedNaming.isEmpty() && judgedNaming.stream().allMatch(d -> d.documented != null)) {
            row.put(GapsRows.NO_STOP, "its only differences that name adb are documented");
        }
        // A boot's summary for the boots column (GapsBoots): what it shows alone.
        if (boots.size() == 1) {
            Boot b = boots.get(0);
            List<String> mine = controls(b, change);
            facts.put(FACT + "boot", (made(b.stateOf(change, change)) ? "took" : "did not take") + ", controls " + (mine.isEmpty() ? "met" : "not met"));
        }
        row.putAll(facts);
        return row;
    }

    private static String tookWords(Map<String, List<Boot>> byWay, String change) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, List<Boot>> e : byWay.entrySet()) {
            boolean all = !e.getValue().isEmpty() && e.getValue().stream().allMatch(b -> made(b.stateOf(change, change)));
            out.add(e.getKey() + " " + (e.getValue().isEmpty() ? "none" : all ? "yes" : "no"));
        }
        return String.join(", ", out);
    }

    // --- advanced -----------------------------------------------------------------------------------------------------

    static Map<String, String> advanced(Boot b) {
        Map<String, String> facts = new LinkedHashMap<>();
        List<String> controls = new ArrayList<>();
        for (String change : CHANGES) {
            // The fixture and the installee fresh before the first change (the review's minor 11), and each change made.
            Map<String, String> before = b.stateOf("before", change);
            if (before == null || made(before)) controls.add("the " + (change.equals("install") ? "installee" : "fixture") + " not fresh before the shell's " + change
                    + " (" + stateWords(before) + ")");
            if (!made(b.stateOf(change, change))) controls.add("the shell's " + change + " not read back as made");
        }
        Map<String, String> ready = Map.of();
        for (Map<String, String> k : b.setup("boot")) if ("advanced-ready".equals(k.get(""))) ready = k;
        boolean readyMet = ready.getOrDefault("profile", "-").equals("off") && List.of(ready.getOrDefault("setup_seen", "-").split(",")).contains("start");
        if (!readyMet) controls.add("Advanced's onboarding and lock not recorded as done before the audit");
        String phone = screenState(b, "audit-phone");
        String installee = screenState(b, "audit-installee");
        if (!phone.equals("dumped")) controls.add("Advanced's phone page " + phone);
        String usb = b.audit.getOrDefault("usb_debugging", "unread");
        String listed = b.audit.getOrDefault("installee", "-");
        String installer = b.audit.getOrDefault("installer", "unread");
        if (b.audit.isEmpty()) controls.add("the audit's result not recorded");
        if (usb.equals("unread")) controls.add("whether the phone page names USB debugging not read");
        // The list of all apps (its chip "All" tapped): a list without the installee is then Advanced's own answer, and
        // the installee's page is read once Advanced lists it.
        boolean all = b.setup("audit-installee").stream().anyMatch(k -> "tap".equals(k.get("")) && "filter".equals(k.get("what")) && "tapped".equals(k.get("answer")));
        if (!all) controls.add("Advanced's list of all apps not opened (its chip \"All\" not tapped)");
        // A list without the installee is Advanced's answer only when the run looked for it to the list's end; a tap
        // that failed on a listed installee is the run's failure (the review's minor 8).
        if (listed.equals("no") && !"yes".equals(b.audit.get("list_end"))) controls.add("Advanced's list of all apps not read to its end without the installee");
        if (listed.equals("tap-failed")) controls.add("the installee listed in Advanced's list, and the run's tap on it failed");
        if (listed.equals("yes") && (!installee.equals("dumped") || installer.equals("unread"))) controls.add("Advanced's page of the installee " + installee);
        facts.put(FACT + "usb", usb);
        facts.put(FACT + "installee", listed);
        facts.put(FACT + "installer", installer);
        boolean control = controls.isEmpty();
        boolean says = usb.equals("named") && listed.equals("yes") && installer.equals("none");
        String result = !control ? "in part" : says ? "held" : "not held";
        String measured = "the shell's four changes made: " + String.join(", ", CHANGES.stream().map(c -> c + " " + (made(b.stateOf(c, c)) ? "yes" : "no")).toList())
                + "; Advanced's onboarding and lock before the audit: " + (ready.isEmpty() ? "not recorded" : "by " + ready.getOrDefault("method", "-")
                        + " (ADR 0047's switch " + ready.getOrDefault("profile", "-") + ", onboarding's steps passed " + ready.getOrDefault("setup_seen", "-") + ")")
                + "; its phone page " + phone + ", " + (usb.equals("named") ? "saying \"USB debugging is on\"" : usb.equals("not-named") ? "not naming USB debugging" : "not read")
                + "; its list of all apps " + (listed.equals("yes") ? "holds the installee" : listed.equals("tap-failed") ? "holds the installee, and the run's tap on it failed"
                        : "does not hold the installee" + ("yes".equals(b.audit.get("list_end")) ? " (read to its end)" : ""))
                + "; its page of the installee " + installee + ", " + (installer.equals("none") ? "saying it has no installer of record (\"Install source unknown\")"
                        : installer.equals("named") ? "naming an installer" : "its installer not read")
                + "; Advanced reads the installer of record only: it never claims which grant, access or install came over adb"
                + "; the controls: " + (control ? "met" : String.join("; ", controls));
        String shown = !control ? "Not read"
                : (usb.equals("named") ? "Says that USB debugging is on" : "Does not say that USB debugging is on")
                        + (listed.equals("yes") ? (installer.equals("none") ? ", and lists the installee with no installer of record" : ", and lists the installee with an installer")
                                : ", and does not list the installee")
                        + "; never says which grant, access or install came over adb";
        Map<String, String> row = row(result, measured, ADVANCED_SOURCE, ADVANCED_READ, shown);
        row.put("part", "advanced");
        // Advanced's audit that does not say is Advanced's own screen (route 3), not an exposure: no trigger.
        if (control && !says) row.put(GapsRows.NO_STOP, "Advanced's audit does not say what ADR 0048's amendment says it shows");
        row.putAll(facts);
        return row;
    }
}

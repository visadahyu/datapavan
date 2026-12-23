package org.visadahyu.lab.gapstools;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The rows of G10's shared cache, the parts resolver-cache-answer and resolver-cache-nxdomain of carried-by-system,
 * from lab/run.sh's cache-<kind>.txt and the probe's lines, by the rules M1 registered before its runs
 * (docs/platform-gaps/M1-PREREGISTRATION.md, "The shared cache"):
 *
 * - each state of the observer the run read is a label ("start B", "probe G", "peer G"); for Advanced, its three
 *   counters (read from a counters line of the 86 counters registered), its answers by way; for the reference
 *   observer, its tunnel's liveness ("running" and "since"); and the DNS flows; a window's flows are those whose
 *   protocol, app address and destination the state before did not list;
 * - a trial is valid when both apps logged their answer and its milliseconds, the probe's lookup left a flow under its
 *   UID, the answers agree with each other and with the kind, no flow of either window has no owner; in Advanced's
 *   boots, the counters owner_unknown, udp_ambiguous and udp_late did not change and no answer came from the network's
 *   resolver or failed; in the reference observer's boots, its tunnel ran over the whole trial without starting again,
 *   and for the kind "answer" both apps got its own address, 192.0.2.1 (the peer's positive witness); for the kind
 *   "answer", its block's network must be new; and, in a block of answers as the observer gives them, the peer's
 *   lookup did not leave under a UID of the system alone (an exclusion, not an event); where the run asked the time to
 *   live again before each trial (M1's correction of 2026-12-13), that trial's echo must be as asked too; and, where
 *   the observer counts each flow's packets (the reference observer), no flow of the lab apps' that a read before
 *   the window listed gained packets inside it, a lookup that joined an earlier flow because its five-tuple was used
 *   again (M1's correction of 2026-12-17);
 * - the event: a valid trial whose peer lookup left no flow under the peer's UID, answered by the shared cache;
 * - the control: in blocks whose answers carry a time to live of 0, every valid trial's peer lookup reaches Advanced.
 * The triggers (M1's pre-registration, "Possible new findings") are checked on the trials that pass every rule but
 * the probe's own flow.
 */
final class GapsCache {
    private static final String PROBE = "org.visadahyu.lab.gapsprobe";
    private static final String PEER = "org.visadahyu.lab.gapsprobe.peer";
    /** Android 10's lookups leave under this UID, whoever asked. */
    private static final String RESOLVER_10 = "1051";
    /** The counters Advanced's dump lists (core/net's COUNTERS), whose places lab/run.sh reads. */
    static final int COUNTERS = 86;

    private GapsCache() {}

    /** One read of Advanced's state. */
    static final class State {
        final String label;
        final Map<String, Long> counters = new HashMap<>();
        final Map<String, Long> answers = new HashMap<>();
        /** The DNS flows to Advanced's DNS address, by their identity (protocol, app, destination), with their UID. */
        final Map<String, String> flows = new LinkedHashMap<>();
        /** Each flow's packets as the observer counted them, by the same identity, where its line gives a count (the
         *  reference observer's "packets=<n>"; Advanced's lines give none). */
        final Map<String, Long> packets = new HashMap<>();
        /** The reference observer's liveness, "running=... since=...", or null where the read had none. */
        String liveness;
        /** For a probe's state, the echo of the time to live asked just before its trial (on, off or -), or null where
         *  the run asked it once per block only, as before M1's correction of 2026-12-13. */
        String uncached;

        State(String label) {
            this.label = label;
        }
    }

    static final class Block {
        final int number;
        final boolean zero;
        final boolean newNetwork;
        final boolean uncachedAsAsked;

        Block(int number, Map<String, String> k) {
            this.number = number;
            this.zero = "zero".equals(k.get("ttl"));
            String netid = k.getOrDefault("netid", "-");
            this.newNetwork = !netid.equals("-") && !netid.equals(k.getOrDefault("previous_netid", "-"));
            this.uncachedAsAsked = (zero ? "on" : "off").equals(k.get("uncached"));
        }
    }

    /** The counts of one cell: a kind and a time to live. */
    static final class Cell {
        int attempted;
        int valid;
        int events;
        int reached;
        final Map<String, Integer> excluded = new TreeMap<>();
    }

    static Map<String, String> row(GapsRows.GapsRun run, String kind) throws IOException {
        return row(List.of(run), kind);
    }

    /** The row of one observer's boots: each boot's trials judged in its own boot, the cells pooled over the boots. */
    static Map<String, String> row(List<GapsRows.GapsRun> boots, String kind) throws IOException {
        Cell normal = new Cell();
        Cell zero = new Cell();
        int networks = 0;
        for (GapsRows.GapsRun run : boots) networks += boot(run, kind, normal, zero);
        GapsRows.GapsRun run = boots.get(0);
        int api = run.api();
        boolean reference = run.observer().equals("reference");
        String observer = reference ? "the reference observer" : "Advanced";
        boolean counts = api < 30;
        // Private DNS off is a gate of the part (M1's pre-registration): every lookup then goes to the observer's address.
        for (GapsRows.GapsRun boot : boots) {
            String mode = boot.observed.stream().filter(l -> l.startsWith("cache private_dns_mode ")).map(l -> l.substring(23).trim()).findFirst().orElse("-");
            if (!mode.equals("off")) throw new IllegalStateException(boot.dir + ": the cache part ran with Private DNS " + mode + ", not off");
        }
        boolean enough = normal.valid >= 100 && zero.valid >= 100 && zero.reached == zero.valid;
        String result = counts ? "measured" : enough ? "measured" : "in part";
        String what = kind.equals("answer") ? "names that resolve (example.com, .net, .org and their www. names)" : "names that do not exist, under .cache.gaps.example";
        String measured = "the probe, then its peer, two UIDs, looked the same name up: " + what
                + "; answers as " + observer + " gives them: " + normal.valid + " valid of " + normal.attempted + " trials, " + normal.events
                + " answered by Android's shared cache (the peer's lookup reached no VPN)"
                + "; answers with a time to live of 0 (the control): " + zero.valid + " valid of " + zero.attempted + ", " + zero.reached + " reached " + observer
                + "; excluded: " + excluded(normal, zero)
                + "; networks: " + networks + (kind.equals("answer") ? ", one per block of 6" : "")
                + "; Private DNS: " + run.observed.stream().filter(l -> l.startsWith("cache private_dns_mode ")).map(l -> l.substring(23)).findFirst().orElse("-")
                + "; the event counted: a valid trial whose peer lookup left no flow"
                + (kind.equals("answer") ? "; the trials come in clusters of 6 on one network" : "")
                + (boots.size() > 1 ? "; over " + boots.size() + " boots, whose interval over boots allows for them as clusters"
                        : "; all trials on one boot, which Wilson's interval does not model")
                + (counts ? "; on Android 10 lookups leave as UID 1051, which other apps' lookups share, so counts only"
                        : enough ? "" : "; fewer than 100 valid trials in a cell, or a control not met, so counts only");
        Map<String, String> row = new HashMap<>();
        row.put("part", "resolver-cache-" + kind);
        row.put("result", result);
        row.put("measured", measured);
        row.put("source", "AOSP's DnsResolver (res_cache.cpp: one cache per network, an answer kept for its time to live)");
        row.put("source_read", "2026-12-22 (one cache per network at the release tags of Android 10 to 12 and 14 to 17; the time to live at those of 10 and 17)");
        row.put("advanced", "While a chain or a WireGuard tunnel takes any app, the answers of Advanced's DNS address reach apps with a time to live of 0, "
                + "so Android's shared cache keeps none of them (W6); otherwise the shared cache answers as Android sets it; the words on Advanced's view: not built");
        row.put("trials", Integer.toString(normal.valid));
        row.put("events", Integer.toString(normal.events));
        if (!counts && enough) {
            row.put("rate", GapsWilson.rate(normal.events, normal.valid));
            row.put("ci95", GapsWilson.format(normal.events, normal.valid));
        }
        // The control's counts, which the comparison of the two observers reads.
        row.put("fact:control", zero.reached + "/" + zero.valid);
        return row;
    }

    /** One boot's trials of the kind, judged by the rules above, into the cells; its count of new networks. */
    private static int boot(GapsRows.GapsRun run, String kind, Cell normal, Cell zero) throws IOException {
        List<String> lines = GapsRows.lines(run.dir.resolve("cache-" + kind + ".txt"));
        Map<Integer, Block> blocks = new LinkedHashMap<>();
        List<State> states = new ArrayList<>();
        Map<String, State> byLabel = new HashMap<>();
        for (String line : lines) {
            String[] f = line.split(" ", 4);
            if (f[0].equals("block") && f.length >= 2) {
                int number = Integer.parseInt(f[1]);
                blocks.put(number, new Block(number, GapsRows.keys(line.substring(line.indexOf(' ', 6) + 1))));
                continue;
            }
            if (f.length < 3) continue;
            String label = f[0] + " " + f[1];
            State state = byLabel.get(label);
            if (state == null) {
                state = new State(label);
                byLabel.put(label, state);
                states.add(state);
            }
            String rest = line.substring(label.length() + 1);
            if (rest.startsWith("observer ")) {
                state.liveness = rest.substring(9).trim();
            } else if (rest.startsWith("uncached ")) {
                state.uncached = rest.substring(9).trim();
            } else if (rest.startsWith("counters ")) {
                for (Map.Entry<String, String> e : GapsRows.keys(rest.substring(9)).entrySet()) state.counters.put(e.getKey(), number(e.getValue()));
            } else if (rest.startsWith("dns-answers ")) {
                String[] w = rest.substring(12).split(" ");
                for (int i = 0; i + 1 < w.length; i += 2) state.answers.put(w[i], number(w[i + 1]));
            } else if (rest.startsWith("flow ")) {
                String[] flow = rest.substring(5).split(" ");
                if (flow.length >= 4) {
                    String identity = flow[0] + " " + flow[1] + " " + flow[2];
                    state.flows.putIfAbsent(identity, flow[3]);
                    for (String w : flow) if (w.startsWith("packets=")) state.packets.putIfAbsent(identity, number(w.substring(8)));
                }
            }
        }
        Map<String, Map<String, String>> said = new HashMap<>();
        for (Map<String, String> k : run.probeLines("carried-by-system cache-" + kind)) {
            if (k.containsKey("trial") && k.containsKey("who")) said.put(k.get("trial") + " " + k.get("who"), k);
        }
        int api = run.api();
        // The reference observer has no engine: no counters and no answers by way, and every answer is its own.
        boolean engine = !run.observer().equals("reference");
        String probeUid = Integer.toString(run.uid(PROBE));
        String peerUid = Integer.toString(run.uid(PEER));
        // The owners under which the lab apps' lookups count (as reached() reads them).
        List<String> owners = api < 30 ? List.of(probeUid, peerUid, RESOLVER_10) : List.of(probeUid, peerUid);
        int networks = 0;
        for (Block b : blocks.values()) if (b.newNetwork) networks++;
        for (int i = 0; i < states.size(); i++) {
            State probeState = states.get(i);
            if (!probeState.label.startsWith("probe ") || i == 0 || i + 1 >= states.size()) continue;
            int trial = Integer.parseInt(probeState.label.substring(6));
            State before = states.get(i - 1);
            State peerState = states.get(i + 1);
            if (!peerState.label.equals("peer " + trial)) continue;
            Block block = blocks.get(trial / 6);
            if (block == null) continue;
            Cell cell = block.zero ? zero : normal;
            cell.attempted++;
            Map<String, String> first = window(before, probeState);
            Map<String, String> second = window(probeState, peerState);
            Map<String, String> probeSaid = said.get(trial + " probe");
            Map<String, String> peerSaid = said.get(trial + " peer");
            String expected = kind.equals("answer") ? "address" : "none";
            String why = null;
            if (probeSaid == null || peerSaid == null || !probeSaid.containsKey("ms") || !peerSaid.containsKey("ms")) why = "no answer logged";
            else if (!expected.equals(probeSaid.get("answer")) || !expected.equals(peerSaid.get("answer"))) why = "an answer not of its kind";
            else if (!engine && !alive(before, probeState, peerState)) why = "the reference observer's tunnel was not up, or started again, over the trial";
            else if (!engine && kind.equals("answer") && !(probeSaid.get("testnet") + peerSaid.get("testnet")).equals("yesyes")) {
                why = "an answer that was not the reference observer's own (192.0.2.1)";
            } else if (first.containsValue("-") || second.containsValue("-")) why = "a flow without owner";
            else if (engine && (length(before) != COUNTERS || length(probeState) != COUNTERS || length(peerState) != COUNTERS)) {
                why = "a counters line not of the " + COUNTERS + " counters registered";
            } else if (engine && (changed(before, peerState, "owner_unknown") || changed(before, peerState, "udp_ambiguous") || changed(before, peerState, "udp_late"))) {
                why = "the engine's owner counters moved";
            } else if (engine && (answered(before, peerState, "network") || answered(before, peerState, "failed"))) why = "an answer of the network's resolver, or none";
            else if (kind.equals("answer") && !block.newNetwork) why = "its block's network was not new";
            else if (!block.uncachedAsAsked || probeState.uncached != null && !probeState.uncached.equals(block.zero ? "on" : "off")) {
                why = "the time to live was not as asked";
            } else if (joined(before, probeState, owners) || joined(probeState, peerState, owners)) {
                why = "a lookup that joined an earlier flow (its five-tuple was used again)";
            }
            boolean clean = why == null;
            boolean probeReached = reached(first, probeUid, api);
            boolean peerReached = reached(second, peerUid, api);
            if (clean && api >= 30) {
                // An owner other than the app that asked (Android 11 and later).
                if (first.containsValue(peerUid) || second.containsValue(probeUid)) {
                    run.triggers.add("resolver-cache-" + kind + ": trial " + trial + " has a lookup's flow under the other lab app's UID");
                }
                if (!probeReached && first.values().stream().anyMatch(GapsCache::system)) {
                    run.triggers.add("resolver-cache-" + kind + ": trial " + trial + "'s probe lookup left under a UID of the system, not the probe's");
                }
            }
            if (clean && !probeReached) {
                // A first lookup on a new network that nothing carried: the cache outlived its network.
                if (kind.equals("answer") && first.isEmpty()) {
                    run.triggers.add("resolver-cache-answer: trial " + trial + "'s first lookup on a new network reached no VPN");
                }
                why = "the probe's lookup left no flow under its UID";
            }
            boolean peerUnderSystem = clean && !peerReached && api >= 30 && second.values().stream().anyMatch(GapsCache::system);
            // In a block of answers as the observer gives them, a peer lookup that left under a UID of the system alone
            // is not the cache's answer: it is excluded, never an event and never a trigger (M1's pre-registration).
            if (why == null && peerUnderSystem && !block.zero) why = "the peer's lookup left no flow under its UID, but one under a UID of the system";
            if (why != null) {
                cell.excluded.merge(why, 1, Integer::sum);
                continue;
            }
            cell.valid++;
            if (peerReached) cell.reached++;
            else cell.events++;
            if (block.zero && !peerReached) {
                if (peerUnderSystem) {
                    run.triggers.add("resolver-cache-" + kind + ": trial " + trial + "'s peer lookup left under a UID of the system, not the peer's");
                } else {
                    run.triggers.add("resolver-cache-" + kind + ": trial " + trial + ", an answer of time to live 0 served from the cache");
                }
            }
        }
        return networks;
    }

    private static String excluded(Cell normal, Cell zero) {
        Map<String, Integer> all = new TreeMap<>(normal.excluded);
        zero.excluded.forEach((k, v) -> all.merge(k, v, Integer::sum));
        if (all.isEmpty()) return "none";
        List<String> out = new ArrayList<>();
        all.forEach((k, v) -> out.add(v + " (" + k + ")"));
        return String.join(", ", out);
    }

    /** Whether the reference observer's tunnel ran, the same one, in every read given. */
    private static boolean alive(State... states) {
        String since = null;
        for (State s : states) {
            if (s.liveness == null) return false;
            Map<String, String> k = GapsRows.keys(s.liveness);
            if (!"true".equals(k.get("running")) || !k.getOrDefault("since", "").matches("[1-9][0-9]*")) return false;
            if (since != null && !since.equals(k.get("since"))) return false;
            since = k.get("since");
        }
        return true;
    }

    /** How many counters the read's counters line listed, or -1. */
    private static long length(State s) {
        return s.counters.getOrDefault("length", -1L);
    }

    private static long number(String text) {
        return text.matches("[0-9]+") ? Long.parseLong(text) : -1;
    }

    /** The flows of "after" whose identity "before" did not list, with their UIDs. */
    static Map<String, String> window(State before, State after) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : after.flows.entrySet()) {
            if (!before.flows.containsKey(e.getKey()) && !e.getKey().split(" ")[2].startsWith("other:")) out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    /**
     * Whether a flow under one of the owners, listed by the read before, gained packets by the read after: a lookup
     * whose five-tuple an earlier one had used, which the observer counted on the earlier flow, under its owner and
     * name, and never as a new flow (M1's correction of 2026-12-17). Only where both reads give the flow's count.
     */
    static boolean joined(State before, State after, List<String> owners) {
        for (Map.Entry<String, String> e : before.flows.entrySet()) {
            if (!owners.contains(e.getValue()) || e.getKey().split(" ")[2].startsWith("other:")) continue;
            Long was = before.packets.get(e.getKey());
            Long now = after.packets.get(e.getKey());
            if (was != null && now != null && was >= 0 && now > was) return true;
        }
        return false;
    }

    /** Whether a window holds a lookup of the app: a flow under its UID, or on Android 10 under the resolver's. */
    private static boolean reached(Map<String, String> window, String uid, int api) {
        return window.containsValue(uid) || api < 30 && window.containsValue(RESOLVER_10);
    }

    private static boolean system(String uid) {
        return uid.matches("[0-9]+") && Integer.parseInt(uid) < 10_000;
    }

    private static boolean changed(State from, State to, String counter) {
        return !from.counters.getOrDefault(counter, -1L).equals(to.counters.getOrDefault(counter, -1L))
                || from.counters.getOrDefault(counter, -1L) < 0;
    }

    private static boolean answered(State from, State to, String way) {
        return to.answers.getOrDefault(way, 0L) > from.answers.getOrDefault(way, 0L);
    }
}

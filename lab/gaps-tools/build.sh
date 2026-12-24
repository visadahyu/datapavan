#!/usr/bin/env bash
# Builds the lab's gaps tools (ADR 0048) with javac alone, into build/gaps-tools/classes, and runs their unit
# tests on the JVM: turning a run's raw output into rows (M1's pre-registered rules and triggers included), Wilson's
# and Newcombe's intervals, the interval over boots, the boots' and the two observers' agreement, a repeat's
# agreement, the README's tables, the pages' tables and figures, a snapshot's sums, and the reference observer's
# reading of packets and DNS answers.
#
#   lab/gaps-tools/build.sh
#
# Then, from the repository's root:
#   java -cp build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsRows row RUN_DIR
#   java -cp build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsRows add RUN_DIR docs/platform-gaps/results.csv
#   java -cp build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsRows repeat RUN_DIR docs/platform-gaps/results.csv
#   java -cp build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsRows triggers RUN_DIR
#   java -cp build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsTable write|check docs/platform-gaps/results.csv docs/platform-gaps/README.md
#   java -cp build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsPages write|check docs/platform-gaps/results.csv docs/platform-gaps/gaps/*.md
#   java -cp build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsSums write docs/platform-gaps platform-gaps-YYYY-MM-DD
#   java -cp build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsSums check docs/platform-gaps
#   lab/gaps-tools/snapshots.sh . build/gaps-tools/classes      (the snapshots against their tags)
#   lab/gaps-tools/release.sh prepare DATE | bundle TAG DIR     (a snapshot's sums and its archive; test-release.sh tests it)
#   python3 -I lab/gaps-tools/check-dataset.py                  (results.csv against its runs, by code of its own)
#   lab/gaps-tools/test-shell.sh                                (lab/run.sh's and lab/promote.sh's shell paths)
#   lab/gaps-tools/test-phone.sh                                (lab/run-phone.sh's, on a fake phone)
#   lab/gaps-tools/test-attended.sh                             (lab/run-phone-attended.sh's, with a person played)
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="$ROOT/build/gaps-tools"

rm -rf "$OUT" && mkdir -p "$OUT/classes"
# With the reference observer's packet code, the probe's rule for a VPN's interface name and the phone's fixture's reading of a failed
# socket, which have nothing of Android's, so that their tests run here too.
javac --release 17 -XDsuppressNotes -d "$OUT/classes" $(find "$HERE/src" "$HERE/test" -name '*.java') \
    "$ROOT/lab/gaps-observer/src/org/visadahyu/lab/gapsobserver/ObserverPackets.java" \
    "$ROOT/lab/gaps-probe/src/org/visadahyu/lab/gapsprobe/TunnelName.java" \
    "$ROOT/lab/gaps-fixture/phone/src/org/visadahyu/lab/gapsfixture/SocketAnswer.java"
# What the tests write goes into one folder of this run's own, under build/, which goes when the script ends, however it
# ends (Java's own is /tmp, which nothing empties: hundreds of folders a run). The tests run in the background, so that a signal
# is acted on at once: it ends them before their folder goes. What a kill leaves goes with the next build.
TMP="$OUT/tmp"
TESTS=""
leave() {
    local status=$?
    trap '' INT TERM HUP
    trap - EXIT
    [ -z "$TESTS" ] || { kill "$TESTS" 2>/dev/null && wait "$TESTS" 2>/dev/null; } || true
    rm -rf "${TMP:?}"
    exit "$status"
}
trap leave EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP
mkdir -p "$TMP/files"
# The tests' stderr holds the tools' own words about the tests' runs ("a smoke run: its rows ... are never promoted"), which
# lab/promote.sh's reader would take for words about the run being promoted: it is shown only when a test fails.
status=0
# The tests read the published results.csv too, from the repository's root.
java -Djava.io.tmpdir="$TMP/files" -Dgaps.root="$ROOT" -cp "$OUT/classes" org.visadahyu.lab.gapstools.GapsToolsTest 2>"$TMP/stderr" &
TESTS=$!
wait "$TESTS" || status=$?
TESTS=""
[ "$status" -eq 0 ] || cat "$TMP/stderr" >&2
exit "$status"

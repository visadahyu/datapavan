#!/usr/bin/env bash
# Builds the lab's gaps tools (ADR 0048) with javac alone, into build/gaps-tools/classes, and runs their unit
# tests on the JVM: turning a run's raw output into rows (M1's pre-registered rules and triggers included), Wilson's
# and Newcombe's intervals, a repeat's agreement, the README's tables and a snapshot's sums.
#
#   lab/gaps-tools/build.sh
#
# Then, from the repository's root:
#   java -cp build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsRows row RUN_DIR
#   java -cp build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsRows add RUN_DIR docs/platform-gaps/results.csv
#   java -cp build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsRows repeat RUN_DIR docs/platform-gaps/results.csv
#   java -cp build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsTable write|check docs/platform-gaps/results.csv docs/platform-gaps/README.md
#   java -cp build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsSums write docs/platform-gaps platform-gaps-YYYY-MM-DD
#   java -cp build/gaps-tools/classes org.visadahyu.lab.gapstools.GapsSums check docs/platform-gaps
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="$ROOT/build/gaps-tools"

rm -rf "$OUT" && mkdir -p "$OUT/classes"
javac --release 17 -XDsuppressNotes -d "$OUT/classes" $(find "$HERE/src" "$HERE/test" -name '*.java')
java -cp "$OUT/classes" org.visadahyu.lab.gapstools.GapsToolsTest

#!/usr/bin/env bash
# Makes the DEX fixtures of OwnerLeakTest (../resources/owner-dex/*.dex.txt) from the sources beside this script, with
# javac and the SDK's d8, and writes each as base64 text: F-Droid's scanner refuses a DEX file in the source, and a text
# can be compared. Each folder but common holds one body of Android's question, whose class and method names are
# AOSP's (android.net.netlink.InetDiagMessage); everything else is a stub of this project's own. Run by hand after a
# change here; the Gradle build does not run it.
#
#   android/network/src/test/owner-dex/build.sh
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SDK=${ANDROID_HOME:-$(sed -n 's/^sdk\.dir=//p' "$HERE/../../../../local.properties")}
D8="$SDK/build-tools/37.0.0/d8"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
for body in "$HERE"/*/; do
    name=$(basename "$body")
    [ "$name" != common ] || continue
    mkdir -p "$WORK/$name/classes" "$WORK/$name/dex"
    mapfile -t sources < <(find "$HERE/common" "$body" -name '*.java' | sort)
    javac -nowarn --release 8 -Xlint:-options -d "$WORK/$name/classes" "${sources[@]}"
    mapfile -t classes < <(find "$WORK/$name/classes" -name '*.class' | sort)
    "$D8" --min-api 29 --no-desugaring --output "$WORK/$name/dex" "${classes[@]}"
    base64 -w 100 "$WORK/$name/dex/classes.dex" >"$HERE/../resources/owner-dex/$name.dex.txt"
    echo "$name: $(stat -c %s "$WORK/$name/dex/classes.dex") bytes"
done

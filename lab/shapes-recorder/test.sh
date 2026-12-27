#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The test of what keeps the recorder's two halves apart (apart.sh), on compiled classes: the recorder as it is passes, in both builds; one whose
# recording class names a socket, a file, the log or the sender, or whose sender names the microphone, does not. Then where each build may run: both are
# built from a copy of the sources, and their dex read (named.py). The ordinary one names no model and never asks for one; the phone's names one model,
# this one, and nothing of the emulator's; and but for that one class the two hold the same strings. And of the class that records, that two apps ask for
# the microphone at their moment, on stand-ins of Android's classes that are slow to make them ready (test/). How a plan is played is tried by
# lab/shapes-app/test.sh, with a microphone that is none.
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
[ -f "$PLATFORM" ] || { echo "the recorder's test: NOT RUN: no $PLATFORM"; exit 0; }
T=$(mktemp -d)
trap 'rm -rf "${T:?}"' EXIT
MIC=org/visadahyu/lab/shapesmic/ShapesMicrophone.java SERVICE=org/visadahyu/lab/shapesapp/ShapesRecorderService.java
# A copy with the line $3 put after the first line of the file $1 that holds $2; then what apart.sh says of it.
apart() {
    rm -rf "${T:?}/src" "${T:?}/classes"; mkdir -p "$T/src" "$T/classes"
    cp -r "$HERE/src/." "$HERE/$PLACE/." "$HERE/../shapes-app/src/." "$T/src/"; rm "$T/src/org/visadahyu/lab/shapesapp/ShapesLabActivity.java"
    if [ $# -gt 0 ]; then
        awk -v after="$2" -v line="$3" '{ print } !done && index($0, after) { print line; done = 1 } END { exit !done }' "$T/src/$1" >"$T/new" && mv "$T/new" "$T/src/$1"
    fi
    javac --release 17 -XDsuppressNotes -cp "$PLATFORM" -d "$T/classes" $(find "$T/src" -name '*.java') 2>"$T/javac" || { cat "$T/javac"; return 2; }
    "$HERE/apart.sh" "$T/classes" 2>"$T/said"
}
for PLACE in phone emulator; do apart || { cat "$T/said"; echo "FAILED: the recorder as it is, $PLACE"; exit 1; }; done
n=0
no() { # FILE AFTER LINE WORD
    local code=0
    apart "$1" "$2" "$3" || code=$?
    [ "$code" = 1 ] && grep -qF -- "$4" "$T/said" || { echo "FAILED: passed, or not for $4: $3"; cat "$T/said"; exit 1; }
    n=$((n + 1))
}
no $MIC "bytes += n;" 'try { new java.net.DatagramSocket().close(); } catch (java.io.IOException e) { }' java/net/DatagramSocket
no $MIC "bytes += n;" 'try { new java.io.FileOutputStream("/x").write(chunk); } catch (java.io.IOException e) { }' java/io/FileOutputStream
no $MIC "bytes += n;" 'android.util.Log.i("x", "" + chunk[0]);' android/util/Log
no $MIC "bytes += n;" 'try { Class.forName("java.net.Socket"); } catch (ClassNotFoundException e) { }' forName
no $MIC "bytes += n;" 'System.setProperty("x", "" + chunk[0]);' java/lang/System
no $SERVICE "beside() {" 'new android.media.MediaRecorder();' android/media/MediaRecorder
# Both builds from a copy, whose outputs are the copy's own, with a change of the source where a case asks for it.
fail() { echo "FAILED: $*"; exit 1; }
copy() { rm -rf "${T:?}/copy"; mkdir -p "$T/copy/lab"; cp -r "$HERE" "$HERE/../shapes-app" "$T/copy/lab/"; }
built() { "$T/copy/lab/shapes-recorder/$1.sh" "${@:2}" >"$T/built" 2>&1; }
where() { { python3 -I "$HERE/named.py" "$T/copy/build/$1/recorder-a.apk" "$T/copy/build/$1/recorder-b.apk" || true; } | sed "s|.*/recorder-||" | paste -sd' '; }
copy
# A word set by a caller chooses no build.
PLACE=phone built build || { cat "$T/built"; fail "build.sh"; }
[ ! -e "$T/copy/build/shapes-recorder-phone" ] || fail "build.sh made the phone's"
built build-phone || { cat "$T/built"; fail "build-phone.sh"; }
! built build-phone SM-A999X || fail "build-phone.sh took a word"
[ "$(where shapes-recorder)" = "a.apk emulator b.apk emulator" ] || fail "the ordinary build: $(where shapes-recorder)"
[ "$(where shapes-recorder-phone)" = "a.apk phone SM-A405FN b.apk phone SM-A405FN" ] || fail "the phone's build: $(where shapes-recorder-phone)"
python3 -I - "$HERE" "$T/copy/build" <<'E' || fail "the two builds differ in more than where they may run"
import sys
sys.dont_write_bytecode = True
sys.path.insert(0, sys.argv[1])
import named
# The compiler's own word on the file, a hash among it, is no part of what it does.
held = lambda name: {s for s in named.strings(f"{sys.argv[2]}/{name}/recorder-a.apk") if not s.startswith("~~D8{")}
ordinary, phone = held("shapes-recorder"), held("shapes-recorder-phone")
one = lambda name, words: {f"Lorg/visadahyu/lab/shapesapp/{name};", f"{name}.java", words}
there = one("ShapesRecorderActivity", "This app of the lab runs on an emulator only.") | {"HARDWARE", "ranchu", "goldfish", "emulator"}
here = one("ShapesRecorderPhoneActivity", "This app of the lab runs on one phone of the lab only.") | {"MODEL", "SM-A405FN"}
for got, want in ((ordinary - phone, there), (phone - ordinary, here)):
    if got != want:
        sys.exit(f"{sorted(got ^ want)}")
E
# And what the reader is there to find, on the strings of the two builds with some more: a second model, the emulator's words in the phone's build, a model in the
# ordinary one, the field alone, and nothing at all.
python3 -I - "$HERE" "$T/copy/build" "$T/made.apk" <<'E' || fail "what the reader takes for a build"
import struct
import sys
import zipfile
sys.dont_write_bytecode = True
sys.path.insert(0, sys.argv[1])
import named

def made(words):
    """An APK whose dex holds these strings and nothing else."""
    table, data, base = b"", b"", 0x70 + 4 * len(words)
    for word in sorted(words):
        table += struct.pack("<I", base + len(data))
        data += bytes([len(word) | 0x80, 1] if len(word) > 127 else [len(word)]) + word.encode() + b"\0"
    with zipfile.ZipFile(sys.argv[3], "w") as z:
        z.writestr("classes.dex", (b"dex\n039\0".ljust(0x38, b"\0") + struct.pack("<II", len(words), 0x70)).ljust(0x70, b"\0") + table + data)
    return sys.argv[3]

ordinary, phone = ({s for s in named.strings(f"{sys.argv[2]}/{name}/recorder-b.apk") if s.isascii()} for name in ("shapes-recorder", "shapes-recorder-phone"))
assert named.place(made(ordinary)) == ("emulator", None) and named.place(made(phone)) == ("phone", "SM-A405FN")
for words in (phone | {"SM-A999X"}, phone | {"ranchu"}, ordinary | {"SM-A405FN"}, ordinary | {"MODEL"}, phone - {"SM-A405FN"}, {"x"}):
    try:
        sys.exit(f"taken for {named.place(made(words))}")
    except ValueError:
        pass
E
mkdir "$T/slow"
javac --release 17 -XDsuppressNotes -d "$T/slow" $(find "$HERE/test" -name '*.java') "$HERE/src/$MIC" "$HERE/../shapes-app/src/org/visadahyu/lab/shapesapp/ShapesLabBeside.java"
java -cp "$T/slow" org.visadahyu.lab.shapesmic.ShapesMicrophoneTest || { echo "FAILED: two that record from one moment"; exit 1; }
echo "the recorder's test passed: it is apart in both builds, each runs where it should and nowhere else, $n ways of joining the two are refused, and two apps ask at their moment"

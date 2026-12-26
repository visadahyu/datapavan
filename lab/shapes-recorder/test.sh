#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The test of what keeps the recorder's two halves apart (apart.sh), on compiled classes: the recorder as it is passes; one whose recording class
# names a socket, a file, the log or the sender, or whose sender names the microphone, does not. And of the class that records, that two apps ask for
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
    cp -r "$HERE/src/." "$HERE/../shapes-app/src/." "$T/src/"; rm "$T/src/org/visadahyu/lab/shapesapp/ShapesLabActivity.java"
    if [ $# -gt 0 ]; then
        awk -v after="$2" -v line="$3" '{ print } !done && index($0, after) { print line; done = 1 } END { exit !done }' "$T/src/$1" >"$T/new" && mv "$T/new" "$T/src/$1"
    fi
    javac --release 17 -XDsuppressNotes -cp "$PLATFORM" -d "$T/classes" $(find "$T/src" -name '*.java') 2>"$T/javac" || { cat "$T/javac"; return 2; }
    "$HERE/apart.sh" "$T/classes" 2>"$T/said"
}
apart || { cat "$T/said"; echo "FAILED: the recorder as it is"; exit 1; }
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
mkdir "$T/slow"
javac --release 17 -XDsuppressNotes -d "$T/slow" $(find "$HERE/test" -name '*.java') "$HERE/src/$MIC" "$HERE/../shapes-app/src/org/visadahyu/lab/shapesapp/ShapesLabBeside.java"
java -cp "$T/slow" org.visadahyu.lab.shapesmic.ShapesMicrophoneTest || { echo "FAILED: two that record from one moment"; exit 1; }
echo "the recorder's test passed: it is apart, $n ways of joining the two are refused, and two apps ask at their moment"

#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Builds the recorder of the microphone's study (AndroidManifest.xml says what it is) twice, under two names, with the SDK's build tools only, as
# lab/shapes-app/build.sh does: nothing fetched, a throwaway key made for the build and the same for both. Output: build/shapes-recorder/recorder-a.apk
# and recorder-b.apk under the repository root. This build runs on an emulator alone.
#
# build-phone.sh sources this file for its own build, which runs on the lab's one phone alone, into build/shapes-recorder-phone. Each has the folder of the one
# class that says where it may run, and the other's is not in it; nothing a caller sets chooses between them.
#
# The build fails where the class that records names anything it does not need, or another class names the microphone (apart.sh); where the source
# names a file, a recognizer or a name to look up; and where an APK asks for a permission beyond its six.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
[ "${BASH_SOURCE[0]}" != "$0" ] || PLACE=emulator
case $PLACE in
    emulator) OUT="$ROOT/build/shapes-recorder" SCREEN=ShapesRecorderActivity ;;
    phone) OUT="$ROOT/build/shapes-recorder-phone" SCREEN=ShapesRecorderPhoneActivity ;;
esac
ALLOWED="android.permission.FOREGROUND_SERVICE
android.permission.FOREGROUND_SERVICE_DATA_SYNC
android.permission.FOREGROUND_SERVICE_MICROPHONE
android.permission.INTERNET
android.permission.RECORD_AUDIO
android.permission.WAKE_LOCK"

if grep -rnE 'getByName|getAllByName|FileOutputStream|openFileOutput|SharedPreferences|SpeechRecognizer|AudioPlaybackCapture' "$HERE/src" "$HERE/$PLACE" "$HERE/../shapes-app/src"; then
    echo "the recorder's code names what it must not use" >&2
    exit 1
fi
mkdir -p "$OUT"
work=$(mktemp -d "$OUT/work.XXXXXX")
trap 'rm -rf "${work:?}"' EXIT
mkdir "$work/classes" "$work/dex"
# The sender's own code, but for the activity that starts it.
javac --release 17 -XDsuppressNotes -cp "$PLATFORM" -d "$work/classes" $(find "$HERE/src" "$HERE/$PLACE" "$HERE/../shapes-app/src" -name '*.java' ! -name ShapesLabActivity.java)
"$HERE/apart.sh" "$work/classes"
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$work/dex" $(find "$work/classes" -name '*.class')
# The manifest names the ordinary build's screen, once.
sed "s/[.]ShapesRecorderActivity\"/.$SCREEN\"/" "$HERE/AndroidManifest.xml" >"$work/AndroidManifest.xml"
[ "$(grep -c "[.]$SCREEN\"" "$work/AndroidManifest.xml")" = 1 ] || { echo "the manifest does not name $SCREEN once" >&2; exit 1; }
keytool -genkeypair -keystore "$work/lab.keystore" -storepass shapeslab -keypass shapeslab \
    -alias lab -keyalg EC -validity 1 -dname "CN=Datapavan lab shapes recorder" >/dev/null 2>&1
for one in a b; do
    "$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$work/AndroidManifest.xml" --rename-manifest-package "org.visadahyu.lab.recorder.$one" \
        --min-sdk-version 29 --target-sdk-version 36 --version-code 1 --version-name lab -o "$work/$one.apk"
    # Read whole: under pipefail, a grep -q that stops reading early would fail the pipe and hide a match.
    asked=$("$TOOLS/aapt2" dump permissions "$work/$one.apk" | sed -n "s/^uses-permission: name='\([^']*\)'.*/\1/p" | LC_ALL=C sort)
    [ "$asked" = "$ALLOWED" ] || { printf 'the recorder asks for other permissions than its six:\n%s\n' "$asked" >&2; exit 1; }
    [ "$("$TOOLS/aapt2" dump packagename "$work/$one.apk")" = "org.visadahyu.lab.recorder.$one" ] || { echo "not the name of $one" >&2; exit 1; }
    (cd "$work/dex" && zip -q "$work/$one.apk" classes.dex)
    "$TOOLS/zipalign" -f 4 "$work/$one.apk" "$work/$one-aligned.apk"
    "$TOOLS/apksigner" sign 2>/dev/null --ks "$work/lab.keystore" --ks-pass pass:shapeslab --out "$OUT/recorder-$one.apk" "$work/$one-aligned.apk"
    rm -f "$OUT/recorder-$one.apk.idsig"
done
echo "$OUT/recorder-a.apk $OUT/recorder-b.apk"

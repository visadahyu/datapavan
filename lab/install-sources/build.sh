#!/usr/bin/env bash
# Builds BH10's install-source fixtures (docs/spikes/2026-12-bh10-install-sources.md) with the SDK's build tools only, as
# lab/sensor-fixture/build.sh does, all signed with one throwaway key made for the build. Output, under the repository root:
#
#   lab/install-sources/build.sh
#
#   build/install-sources/app-1.apk, app-2.apk   org.visadahyu.lab.installsource.app, versions 1 and 2: what is installed
#   build/install-sources/app-3.apk              the same package with a screen that sends datagrams (talker), for "Now"
#   build/install-sources/store.apk              org.visadahyu.lab.installsource.store: an ordinary app that installs it
#   build/install-sources/system.apk             org.visadahyu.lab.installsource.system: the same code, for system-app.sh
#   build/install-sources/preinstalled.apk       org.visadahyu.lab.installsource.preinstalled: the same code, a system app
#                                                without INSTALL_PACKAGES, for device.sh too
#   build/install-sources/reader.apk             org.visadahyu.lab.installsource.reader: reads as Datapavan's audit can
#
# The build fails if an APK asks for a permission beyond its own list below.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
OUT="$ROOT/build/install-sources"
PACKAGE=org.visadahyu.lab.installsource

rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/assets" "$OUT/assets-system"
javac --release 17 -XDsuppressNotes -cp "$PLATFORM" -d "$OUT/classes" $(find "$HERE/src" -name '*.java')
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
# A throwaway key: the fixtures are never distributed, and no build of them is published.
keytool -genkeypair -keystore "$OUT/lab.keystore" -storepass installsource -keypass installsource \
    -alias lab -keyalg EC -validity 1 -dname "CN=Datapavan lab install sources" >/dev/null 2>&1

# $1 the APK's name, $2 the fixture's folder, $3 its version code, $4 the permissions it may ask for; the rest to aapt2.
apk() {
    local name=$1 folder=$2 version=$3 allowed=$4 asked got
    shift 4
    "$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$HERE/$folder/AndroidManifest.xml" "$@" \
        --min-sdk-version 29 --target-sdk-version 37 --version-code "$version" --version-name "lab $version" -o "$OUT/unsigned.apk"
    asked=$("$TOOLS/aapt2" dump permissions "$OUT/unsigned.apk" | sed -n "s/^uses-permission: name='\([^']*\)'.*/\1/p" | sort | paste -sd' ' -)
    [ "$asked" = "$allowed" ] || { echo "$name asks for '$asked', not '$allowed'" >&2; exit 1; }
    got=$("$TOOLS/aapt2" dump packagename "$OUT/unsigned.apk")
    [ "$got" = "$PACKAGE.${folder/talker/app}" ] || { echo "$name is $got, not $PACKAGE.${folder/talker/app}" >&2; exit 1; }
    [ "$folder" = app ] || (cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
    "$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
    "$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/lab.keystore" --ks-pass pass:installsource --out "$OUT/$name.apk" "$OUT/aligned.apk"
    rm -f "$OUT/unsigned.apk" "$OUT/aligned.apk" "$OUT/$name.apk.idsig"
    echo "$OUT/$name.apk"
}
apk app-1 app 1 ""
apk app-2 app 2 ""
apk app-3 talker 3 "android.permission.INTERNET"
cp "$OUT/app-1.apk" "$OUT/app-2.apk" "$OUT/assets/"
# The system fixture alone carries version 3.
cp "$OUT/app-1.apk" "$OUT/app-2.apk" "$OUT/app-3.apk" "$OUT/assets-system/"
apk store store 1 "android.permission.REQUEST_INSTALL_PACKAGES" -A "$OUT/assets"
apk system system 1 "android.permission.INSTALL_PACKAGES android.permission.QUERY_ALL_PACKAGES" -A "$OUT/assets-system"
apk preinstalled preinstalled 1 "android.permission.REQUEST_INSTALL_PACKAGES" -A "$OUT/assets"
apk reader reader 1 "android.permission.QUERY_ALL_PACKAGES"
rm -f "$OUT/lab.keystore"
rm -rf "$OUT/classes" "$OUT/dex" "$OUT/assets" "$OUT/assets-system"

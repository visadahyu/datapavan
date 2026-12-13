#!/usr/bin/env bash
# Builds the lab's gaps probe (ADR 0048) with the SDK's build tools only (javac, d8, aapt2, apksigner), as
# scripts/fixture-app/build.sh does: no Gradle, platform APIs only, and a throwaway key made for each build.
# Output: build/gaps-probe/gaps-probe.apk under the repository root.
#
#   lab/gaps-probe/build.sh [--peer|--reader29|--visible|--installers]
#
# --peer builds the same code as a second app, org.visadahyu.lab.gapsprobe.peer, into build/gaps-probe-peer/:
# the loopback behaviour needs two apps that may open sockets, and the fixture may not (ADR 0048, decision 5).
# It targets API 37, so that the newest version's limits for apps apply to it.
#
# M2's readers (ADR 0048's one-vpn, part "owner"), the same code again under packages of their own:
# --reader29 builds org.visadahyu.lab.gapsprobe.reader29 into build/gaps-probe-reader29/, linked with target SDK 29,
# the last target before package visibility's filtering; if the SDK's tools refuse to link it at 29, the build fails
# and says so, and never raises the target. --visible builds org.visadahyu.lab.gapsprobe.visible into
# build/gaps-probe-visible/, target 37 as the probe, whose <queries> add both lab VPN apps by package: the control
# of what the probe's intent query alone lets it see. Neither reader holds the INTERNET permission (ADR 0048's one-vpn
# amendment): its line is taken out of their manifests, and the build fails if it is still there; the probe keeps it.
#
# M3's readers (ADR 0048's adb-trace): the probe names the installee in its queries, as it names the fixture, and so do
# the builds above. --installers builds org.visadahyu.lab.gapsprobe.installers into build/gaps-probe-installers/, target
# 37 as the probe, whose <queries> also name the shell (com.android.shell) and the two package installers
# (com.android.packageinstaller, com.google.android.packageinstaller): the control of what the visibility of the
# initiating and installing packages changes in what a reader reads of an install. It holds no INTERNET permission
# either (ADR 0048's adb-trace amendment). M2's --reader29 is reused as the reader to which filtering does not apply.
#
# The installers control is also the fixture's carrier (the maintainer's decision on M3's review, M-4, 2026-12-13): the
# fixture is sideloaded in both ways, so that restricted settings apply to it from Android 13. Its build alone adds
# src-carrier (an activity that hands the fixture's APK to the package installer, and a read-only provider of its own),
# REQUEST_INSTALL_PACKAGES, and the fixture's APK as an asset: build/gaps-fixture/gaps-fixture.apk, which
# lab/gaps-fixture/build.sh makes first (it is built here when it is missing), and the same bytes beside this APK, as
# build/gaps-probe-installers/gaps-fixture.apk, the copy a run records; the build fails if the packed asset and that
# copy differ. The chain: the installee, then the fixture that carries it, then the carrier of the fixture. The probe
# and its other builds are unchanged by it.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
NAME=gaps-probe
TARGET=37
case "${1:-}" in
    "") ;;
    --peer) NAME=gaps-probe-peer ;;
    --reader29) NAME=gaps-probe-reader29; TARGET=29 ;;
    --visible) NAME=gaps-probe-visible ;;
    --installers) NAME=gaps-probe-installers ;;
    *) echo "usage: $0 [--peer|--reader29|--visible|--installers]" >&2; exit 2 ;;
esac
OUT="$ROOT/build/$NAME"

rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
SOURCES=("$HERE/src")
ASSETS=()
if [ "$NAME" = gaps-probe-peer ]; then
    sed 's/android:label="Gaps probe (lab)"/android:label="Gaps probe peer (lab)"/' "$HERE/AndroidManifest.xml" >"$OUT/AndroidManifest.xml"
    RENAME=(--rename-manifest-package org.visadahyu.lab.gapsprobe.peer --rename-instrumentation-target-package org.visadahyu.lab.gapsprobe.peer)
elif [ "$NAME" = gaps-probe-reader29 ]; then
    sed -e 's/android:label="Gaps probe (lab)"/android:label="Gaps probe reader 29 (lab)"/' \
        -e '/<uses-permission android:name="android.permission.INTERNET" \/>/d' \
        "$HERE/AndroidManifest.xml" >"$OUT/AndroidManifest.xml"
    RENAME=(--rename-manifest-package org.visadahyu.lab.gapsprobe.reader29 --rename-instrumentation-target-package org.visadahyu.lab.gapsprobe.reader29)
elif [ "$NAME" = gaps-probe-visible ]; then
    sed -e 's/android:label="Gaps probe (lab)"/android:label="Gaps probe visible (lab)"/' \
        -e '/<uses-permission android:name="android.permission.INTERNET" \/>/d' \
        -e 's|^    <queries>$|    <queries>\n        <package android:name="org.visadahyu.lab.gapsobserver" />\n        <package android:name="org.visadahyu.lab.gapsobserver.peer" />|' \
        "$HERE/AndroidManifest.xml" >"$OUT/AndroidManifest.xml"
    [ "$(grep -c '<package android:name="org.visadahyu.lab.gapsobserver\(.peer\)\?" />' "$OUT/AndroidManifest.xml")" = 2 ] ||
        { echo "the visible reader's queries do not name both lab VPN apps" >&2; exit 1; }
    RENAME=(--rename-manifest-package org.visadahyu.lab.gapsprobe.visible --rename-instrumentation-target-package org.visadahyu.lab.gapsprobe.visible)
elif [ "$NAME" = gaps-probe-installers ]; then
    sed -e 's/android:label="Gaps probe (lab)"/android:label="Gaps probe installers (lab)"/' \
        -e '/<uses-permission android:name="android.permission.INTERNET" \/>/d' \
        -e 's|^    <queries>$|    <queries>\n        <package android:name="com.android.shell" />\n        <package android:name="com.android.packageinstaller" />\n        <package android:name="com.google.android.packageinstaller" />|' \
        "$HERE/AndroidManifest.xml" >"$OUT/AndroidManifest.xml"
    [ "$(grep -c '<package android:name="com\.\(android\.shell\|android\.packageinstaller\|google\.android\.packageinstaller\)" />' "$OUT/AndroidManifest.xml")" = 3 ] ||
        { echo "the installers control's queries do not name the shell and both package installers" >&2; exit 1; }
    grep -q '<package android:name="org.visadahyu.lab.gapsinstallee" />' "$OUT/AndroidManifest.xml" ||
        { echo "the installers control's queries do not name the installee" >&2; exit 1; }
    # The fixture's carrier (M-4): "Install unknown apps", its activity and its provider, and the fixture it carries.
    sed -i -e 's|^    <queries>$|    <!-- adb-trace (M3): the fixture'"'"'s carrier, which hands it to the package installer. -->\n    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />\n\n    <queries>|' \
        -e 's|^    </application>$|        <activity android:name="org.visadahyu.lab.gapsprobe.CarrierInstall" android:exported="true" />\n        <provider\n            android:name="org.visadahyu.lab.gapsprobe.CarrierApkProvider"\n            android:authorities="org.visadahyu.lab.gapsprobe.installers.apk"\n            android:exported="false"\n            android:grantUriPermissions="true" />\n    </application>|' \
        "$OUT/AndroidManifest.xml"
    [ "$(grep -c 'REQUEST_INSTALL_PACKAGES\|CarrierInstall\|CarrierApkProvider' "$OUT/AndroidManifest.xml")" = 3 ] ||
        { echo "the installers control's manifest does not name the carrier's permission, activity and provider" >&2; exit 1; }
    FIXTURE_APK="$ROOT/build/gaps-fixture/gaps-fixture.apk"
    [ -f "$FIXTURE_APK" ] || FIXTURE_APK=$("$ROOT/lab/gaps-fixture/build.sh" | tail -1)
    mkdir -p "$OUT/assets"
    cp "$FIXTURE_APK" "$OUT/assets/gaps-fixture.apk"
    cp "$FIXTURE_APK" "$OUT/gaps-fixture.apk"
    SOURCES+=("$HERE/src-carrier")
    ASSETS=(-A "$OUT/assets")
    RENAME=(--rename-manifest-package org.visadahyu.lab.gapsprobe.installers --rename-instrumentation-target-package org.visadahyu.lab.gapsprobe.installers)
else
    cp "$HERE/AndroidManifest.xml" "$OUT/AndroidManifest.xml"
    RENAME=()
fi
# The readers hold no INTERNET permission: checked here, and again by scripts/check.sh lab on the APK.
case $NAME in
    gaps-probe-reader29 | gaps-probe-visible | gaps-probe-installers)
        if grep -q 'android.permission.INTERNET' "$OUT/AndroidManifest.xml"; then
            echo "$NAME: its manifest still names the INTERNET permission" >&2
            exit 1
        fi ;;
esac
javac --release 17 -XDsuppressNotes -cp "$PLATFORM" -d "$OUT/classes" $(find "${SOURCES[@]}" -name '*.java')
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
# Each other build carries a label of its own, on its screen and its instrumentation alike.
if [ "$NAME" != gaps-probe ] && grep -q 'android:label="Gaps probe (lab)"' "$OUT/AndroidManifest.xml"; then
    echo "$NAME: the probe's own label was left in its manifest" >&2
    exit 1
fi
if ! "$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$OUT/AndroidManifest.xml" "${ASSETS[@]}" \
    --min-sdk-version 29 --target-sdk-version "$TARGET" --version-code 1 --version-name lab \
    "${RENAME[@]}" -o "$OUT/unsigned.apk"; then
    echo "$NAME: the SDK's aapt2 did not link it at target SDK $TARGET; the target is not raised" >&2
    exit 1
fi
BADGING=$("$TOOLS/aapt2" dump badging "$OUT/unsigned.apk")
if ! grep -q "^targetSdkVersion:'$TARGET'\$" <<<"$BADGING"; then
    echo "$NAME: the linked APK does not target SDK $TARGET" >&2
    exit 1
fi
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
# A throwaway key: the probe is never distributed, and no build of it is published (ADR 0048, decision 1).
keytool -genkeypair -keystore "$OUT/lab.keystore" -storepass gapslab -keypass gapslab \
    -alias lab -keyalg EC -validity 1 -dname "CN=Datapavan lab gaps probe" >/dev/null 2>&1
"$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/lab.keystore" --ks-pass pass:gapslab --out "$OUT/$NAME.apk" "$OUT/aligned.apk"
rm -f "$OUT/lab.keystore"
# The fixture the carrier carries is the copy beside it, byte for byte.
if [ "$NAME" = gaps-probe-installers ]; then
    carried=$(unzip -p "$OUT/$NAME.apk" assets/gaps-fixture.apk | sha256sum | cut -d' ' -f1)
    beside=$(sha256sum "$OUT/gaps-fixture.apk" | cut -d' ' -f1)
    if [ "$carried" != "$beside" ]; then
        echo "the fixture the carrier carries ($carried) is not the copy beside it ($beside)" >&2
        exit 1
    fi
fi
echo "$OUT/$NAME.apk"

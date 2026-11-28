#!/usr/bin/env bash
# Builds the identity lab's probe (README.md) with the SDK's build tools only, like scripts/proxy-fixture/build.sh.
# Output, under build/identity-probe/ in the repository root, each signed with a throwaway key and an app of its own:
#   identity-probe.apk           targets API 35, no READ_PHONE_STATE
#   identity-probe-target36.apk  targets API 36, no READ_PHONE_STATE
#   identity-probe-target37.apk  targets API 37, no READ_PHONE_STATE
#   identity-probe-phone.apk     targets API 35, asks for READ_PHONE_STATE (denied until `pm grant`)
#   identity-probe-phone37.apk   targets API 37, asks for READ_PHONE_STATE
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
TOOLS="$SDK/build-tools/37.0.0"
PLATFORM="$SDK/platforms/android-37.0/android.jar"
OUT="$ROOT/build/identity-probe"

rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
javac --release 17 -cp "$PLATFORM" -d "$OUT/classes" $(find "$HERE/src" -name '*.java')
"$TOOLS/d8" --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
# A throwaway key: the probe is never distributed.
keytool -genkeypair -keystore "$OUT/probe.keystore" -storepass fixture -keypass fixture \
    -alias probe -keyalg EC -validity 1 -dname "CN=Datapavan identity probe" >/dev/null 2>&1
sed 's|<!-- READ_PHONE_STATE -->|<uses-permission android:name="android.permission.READ_PHONE_STATE" />|' \
    "$HERE/AndroidManifest.xml" >"$OUT/AndroidManifest-phone.xml"
for role in "" target36 target37 phone phone37; do
    name="identity-probe${role:+-$role}"
    case "$role" in
        target36) target=36 ;;
        target37 | phone37) target=37 ;;
        *) target=35 ;;
    esac
    manifest="$HERE/AndroidManifest.xml"
    case "$role" in phone*) manifest="$OUT/AndroidManifest-phone.xml" ;; esac
    rename=()
    [ -z "$role" ] || rename=(--rename-manifest-package "org.visadahyu.datapavan.identityprobe.$role")
    "$TOOLS/aapt2" link -I "$PLATFORM" --manifest "$manifest" "${rename[@]}" \
        --min-sdk-version 29 --target-sdk-version "$target" --version-code 1 --version-name test -o "$OUT/unsigned.apk"
    (cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
    "$TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
    "$TOOLS/apksigner" sign 2>/dev/null --ks "$OUT/probe.keystore" --ks-pass pass:fixture --out "$OUT/$name.apk" "$OUT/aligned.apk"
    rm -f "$OUT/unsigned.apk" "$OUT/aligned.apk"
done
echo "$OUT/identity-probe.apk"

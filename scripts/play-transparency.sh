#!/usr/bin/env bash
# Code transparency for Datapavan Basic on Google Play (ADR 0057): checks that the code Google Play serves is the code
# the project signed with its code transparency key, a key Google never holds. bundletool runs from the jars the build
# already pins (scripts/bundletool.sh). The certificate is keys/datapavan-play-transparency.pem, or the one given with
# --certificate.
#
#   scripts/play-transparency.sh check-bundle BUNDLE [--certificate PEM]
#       after the offline Play boot: the signed bundle's code transparency file is signed with the certificate and
#       lists exactly the bundle's code (its DEX files and native libraries)
#   scripts/play-transparency.sh check-phone [--certificate PEM]
#       Datapavan Basic installed from Google Play (org.visadahyu.datapavan.lite) on the phone in ANDROID_SERIAL, or
#       the only device adb sees: bundletool reads the APKs installed there and checks them
#   scripts/play-transparency.sh check-apks ZIP [--certificate PEM]
#       the same for a phone's APKs already pulled (adb shell pm path, then adb pull each) and zipped under the names
#       the phone gives them, base.apk and split_*.apk
#
# bundletool 1.18.3 exits 0 when a check fails, so each check here passes only on the lines bundletool prints for a pass.
#   scripts/play-transparency.sh rehearse UNSIGNED_BUNDLE
#       the whole path with throwaway keys, made in a temporary folder and deleted with it: the transparency file
#       added as the offline Play boot adds it, then the bundle signed with a throwaway upload key; both checks above
#       on it and on the APKs bundletool makes from it for a phone, as Play would; a changed DEX file refused; and an
#       RSA key under 3072 bits refused by bundletool. Nothing it makes may be published.
#
# What a pass proves, and what it does not, is ADR 0057's: the DEX files and native libraries, not the manifest, the
# resources or the assets.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PACKAGE=org.visadahyu.datapavan.lite
CERTIFICATE="$ROOT/keys/datapavan-play-transparency.pem"
bundletool() { "$ROOT/scripts/bundletool.sh" "$@" 2> >(grep -v '^WARNING' >&2); }
fail() { echo "TRANSPARENCY CHECK FAILED: $*" >&2; exit 1; }

command=${1:-}
shift || true
args=()
while [ $# -gt 0 ]; do
    case $1 in
        --certificate) CERTIFICATE=${2:?--certificate needs a PEM file}; shift ;;
        *) args+=("$1") ;;
    esac
    shift
done

# Runs check-transparency and says what it found; the certificate must be the published one.
check() {
    [ -f "$CERTIFICATE" ] || fail "no $CERTIFICATE: the code transparency certificate is not published yet"
    local output
    output=$(bundletool check-transparency "$@" --transparency-key-certificate="$CERTIFICATE" 2>&1) ||
        fail "bundletool refuses it: $output"
    grep -q "Code transparency signature verified for the provided code transparency key certificate" <<<"$output" ||
        fail "the code transparency file is not signed with $(basename "$CERTIFICATE"): $output"
    grep -q "Code transparency verified: code related file contents match the code transparency file" <<<"$output" ||
        fail "the code does not match its code transparency file: $output"
    echo "ok: signed with the code transparency key of $(basename "$CERTIFICATE"), and the code matches the file:"
    grep -E "fingerprint|verified" <<<"$output" | sed 's/^/  /'
}

case $command in
    check-bundle)
        [ "${#args[@]}" = 1 ] || fail "usage: scripts/play-transparency.sh check-bundle BUNDLE [--certificate PEM]"
        check --mode=bundle --bundle="${args[0]}"
        ;;
    check-phone)
        [ "${#args[@]}" = 0 ] || fail "usage: scripts/play-transparency.sh check-phone [--certificate PEM]"
        check --mode=connected_device --package-name="$PACKAGE"
        ;;
    check-apks)
        [ "${#args[@]}" = 1 ] || fail "usage: scripts/play-transparency.sh check-apks ZIP [--certificate PEM]"
        check --mode=apk --apk-zip="${args[0]}"
        ;;
    rehearse)
        [ "${#args[@]}" = 1 ] || fail "usage: scripts/play-transparency.sh rehearse UNSIGNED_BUNDLE"
        bundle=$(cd "$(dirname "${args[0]}")" && pwd)/$(basename "${args[0]}")
        work=$(mktemp -d)
        trap 'rm -rf "$work"' EXIT
        pass=$(openssl rand -hex 16)
        key() { # $1: keystore, $2: alias, $3: bits
            keytool -genkeypair -keystore "$1" -storetype PKCS12 -alias "$2" -keyalg RSA -keysize "$3" -validity 18250 \
                -dname "CN=Datapavan rehearsal $2, O=Visadahyu" -storepass "$pass" -keypass "$pass" >/dev/null 2>&1
        }
        # As the Play boot makes them: the transparency key apart from the upload key.
        key "$work/transparency.p12" datapavan-play-transparency 4096
        key "$work/upload.p12" datapavan-play-upload 4096
        keytool -exportcert -rfc -keystore "$work/transparency.p12" -alias datapavan-play-transparency -storepass "$pass" \
            >"$work/transparency.pem" 2>/dev/null
        CERTIFICATE="$work/transparency.pem"
        # The offline Play boot: the transparency file added, then the upload key's signature (ADR 0057).
        bundletool add-transparency --bundle="$bundle" --output="$work/transparent.aab" --ks="$work/transparency.p12" \
            --ks-key-alias=datapavan-play-transparency --ks-pass="pass:$pass" --dex-merging-choice=reject >/dev/null
        cp "$work/transparent.aab" "$work/signed.aab"
        jarsigner -keystore "$work/upload.p12" -storepass "$pass" -sigalg SHA256withRSA -digestalg SHA-256 \
            "$work/signed.aab" datapavan-play-upload >/dev/null
        jarsigner -verify "$work/signed.aab" >/dev/null || fail "jarsigner does not verify the upload key's signature"
        jwt=$(unzip -Z1 "$work/signed.aab" | grep -i transparency || true)
        echo "ok: the bundle holds ${jwt:-no transparency file}, and the upload key signed it after"
        [ -n "$jwt" ] || fail "add-transparency wrote no file into the bundle"
        check --mode=bundle --bundle="$work/signed.aab"
        # Against another certificate than the key's (here the upload key's), the same bundle must not pass.
        keytool -exportcert -rfc -keystore "$work/upload.p12" -alias datapavan-play-upload -storepass "$pass" >"$work/upload.pem" 2>/dev/null
        output=$(bundletool check-transparency --mode=bundle --bundle="$work/signed.aab" --transparency-key-certificate="$work/upload.pem" 2>&1 || true)
        grep -q "Code transparency signature verified for the provided" <<<"$output" && fail "the bundle passes against the upload key's certificate"
        grep -q "the provided public key certificate does not match the code transparency file" <<<"$output" ||
            fail "bundletool does not say that the certificate does not match: $output"
        echo "ok: against another certificate, the bundle is refused: the certificate does not match the code transparency file"
        # The APKs a phone gets, made as Play makes them from the bundle (Google re-signs them with its own key; the
        # throwaway upload key stands in for it here), for a phone like the emulators.
        printf '{"supportedAbis":["x86_64","arm64-v8a"],"supportedLocales":["en"],"screenDensity":420,"sdkVersion":35}\n' >"$work/device.json"
        sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}
        aapt2="$sdk/build-tools/$(ls "$sdk/build-tools" | sort -V | tail -1)/aapt2"
        bundletool build-apks --bundle="$work/signed.aab" --output="$work/all.apks" --aapt2="$aapt2" \
            --ks="$work/upload.p12" --ks-key-alias=datapavan-play-upload --ks-pass="pass:$pass" >/dev/null
        mkdir "$work/phone"
        bundletool extract-apks --apks="$work/all.apks" --output-dir="$work/extracted" --device-spec="$work/device.json" >/dev/null
        # Named as a phone names them (pm path): base.apk, and split_config.<what>.apk for each split.
        for apk in "$work/extracted"/*.apk; do
            name=$(basename "$apk" .apk)
            name=${name%_[0-9]*}
            case $name in
                base-master) cp "$apk" "$work/phone/base.apk" ;;
                base-*) cp "$apk" "$work/phone/split_config.${name#base-}.apk" ;;
                *) cp "$apk" "$work/phone/$name.apk" ;;
            esac
        done
        (cd "$work/phone" && zip -q -r "$work/phone.zip" .)
        echo "ok: the phone's APKs: $(cd "$work/phone" && ls | tr '\n' ' ')"
        check --mode=apk --apk-zip="$work/phone.zip"
        # Code changed after the file was signed, and every APK signed again with one key, as Play could: refused. bundletool
        # 1.18.3 exits 0 when a check fails, so what it prints is what counts (check above, and here).
        key "$work/store.p12" store 2048
        mkdir "$work/changed" "$work/x"
        cp "$work/phone/"*.apk "$work/changed/"
        (cd "$work/x" && unzip -q "$work/changed/base.apk" classes.dex && printf '\0' >>classes.dex && zip -q "$work/changed/base.apk" classes.dex)
        tools="$sdk/build-tools/$(ls "$sdk/build-tools" | sort -V | tail -1)"
        for apk in "$work/changed/"*.apk; do
            "$tools/zipalign" -f -p 4 "$apk" "$work/x/aligned.apk"
            "$tools/apksigner" sign --ks "$work/store.p12" --ks-pass "pass:$pass" --out "$apk" "$work/x/aligned.apk" 2>/dev/null
        done
        (cd "$work/changed" && zip -q -r "$work/changed.zip" .)
        output=$(bundletool check-transparency --mode=apk --apk-zip="$work/changed.zip" --transparency-key-certificate="$CERTIFICATE" 2>&1 || true)
        grep -q "Code transparency verified" <<<"$output" && fail "a changed classes.dex passes the check"
        grep -q "code was modified after code transparency metadata generation. Modified files: \[classes.dex\]" <<<"$output" ||
            fail "bundletool does not name the changed classes.dex: $output"
        echo "ok: a changed classes.dex, every APK signed again with one key, is refused: \"$(grep -o 'Verification failed[^.]*' <<<"$output" | head -1)\""
        # bundletool's own floor for the key.
        key "$work/small.p12" small 2048
        if bundletool add-transparency --bundle="$bundle" --output="$work/small.aab" --ks="$work/small.p12" \
            --ks-key-alias=small --ks-pass="pass:$pass" --dex-merging-choice=reject >/dev/null 2>&1; then
            fail "bundletool takes an RSA 2048 key for code transparency"
        fi
        echo "ok: bundletool refuses an RSA 2048 key for code transparency"
        echo "PASS: code transparency rehearsed with throwaway keys; nothing from this run may be published"
        ;;
    *)
        fail "usage: scripts/play-transparency.sh check-bundle|check-phone|check-apks|rehearse …"
        ;;
esac

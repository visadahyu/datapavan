#!/usr/bin/env bash
# CI's system images, pinned (ADR 0039, gate 3; BH1, unit 3). The emulator runner action installs the newest revision
# of an image that sdkmanager offers, so a run could change images with no commit (docs/ci-flakes.md, 2026-12-15).
# scripts/emulator-images.tsv names the one revision of each Android version that CI runs, with its archive's SHA-1.
# As the runner's pre-emulator-launch-script, `pin` leaves the AVD on what sdkmanager installed when that is the pinned
# revision; otherwise it fetches the pinned archive from Google's SDK repository, checks its SHA-1, unpacks it beside
# the SDK's own images and points the AVD at it, with a warning on the run. Each shard then prints the image's
# ro.build.fingerprint (scripts/emulator-shard.sh).
#
#   scripts/emulator-image.sh list            the table's rows: android, api, package, revision, one per line
#   scripts/emulator-image.sh android <api>   the Android version of the runner's api-level <api> (29, 37.0, ...)
#   scripts/emulator-image.sh pin <api> [avd] the AVD <avd> (the runner's "test") boots the pinned image of <api>
#   scripts/emulator-image.sh test            the table's form, and pin against a made-up SDK (no download)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TABLE=${EMULATOR_IMAGES:-$ROOT/scripts/emulator-images.tsv}
REPOSITORY=https://dl.google.com/android/repository/sys-img/google_apis

rows() { awk -F'\t' '!/^#/ && NF' "$TABLE"; }

# The row of the runner's api-level $1, or nothing.
row() { rows | awk -F'\t' -v api="$1" '$2 == api'; }

# Fetches archive $1 into file $2, at most three tries a minute apart.
fetch() {
    local try
    for try in 1 2 3; do
        curl -fsSL --retry 2 -o "$2" "$REPOSITORY/$1" && return 0
        echo "fetching $1 failed (try $try)" >&2
        [ "$try" = 3 ] || sleep 60
    done
    return 1
}

pin() {
    local api=$1 avd=${2:-test} sdk line android package revision archive sha1 bytes dir installed config pinned work zip
    sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
    [ -n "$sdk" ] || { echo "ANDROID_HOME is not set" >&2; return 2; }
    line=$(row "$api")
    [ -n "$line" ] || { echo "no image is pinned for the api-level $api in ${TABLE#"$ROOT/"}" >&2; return 2; }
    IFS=$'\t' read -r android _ package revision archive sha1 bytes <<<"$line"
    dir="system-images/$package/google_apis/x86_64"
    config="${ANDROID_AVD_HOME:-$HOME/.android/avd}/$avd.avd/config.ini"
    [ -f "$config" ] || { echo "no AVD $avd ($config)" >&2; return 1; }
    grep -qx "image.sysdir.1=$dir/\?" "$config" ||
        { echo "the AVD $avd boots $(grep '^image.sysdir.1=' "$config" || echo 'no image'), not $dir" >&2; return 1; }
    installed=$(sed -n 's/^Pkg.Revision=//p' "$sdk/$dir/source.properties" 2>/dev/null | tr -d '\r' || true)
    if [ "${installed%%.*}" = "$revision" ]; then
        echo "Android $android's image: $package google_apis x86_64, revision $revision, as pinned"
        return 0
    fi
    echo "::warning title=Android $android's image::sdkmanager installed revision ${installed:-none} of $package; the AVD boots the pinned revision $revision ($archive)"
    pinned="system-images-pinned/$package/google_apis"
    work=$(mktemp -d)
    zip="$work/$archive"
    fetch "$archive" "$zip" || { rm -rf "$work"; echo "the pinned image $archive could not be fetched" >&2; return 1; }
    if [ "$(stat -c %s "$zip")" != "$bytes" ] || [ "$(sha1sum "$zip" | cut -d' ' -f1)" != "$sha1" ]; then
        echo "the pinned image $archive is not the one pinned: $(stat -c %s "$zip") bytes, SHA-1 $(sha1sum "$zip" | cut -d' ' -f1)" >&2
        rm -rf "$work"
        return 1
    fi
    rm -rf "${sdk:?}/$pinned"
    mkdir -p "$sdk/$pinned"
    unzip -q "$zip" -d "$sdk/$pinned"
    rm -rf "$work"
    installed=$(sed -n 's/^Pkg.Revision=//p' "$sdk/$pinned/x86_64/source.properties" 2>/dev/null | tr -d '\r' || true)
    [ "${installed%%.*}" = "$revision" ] ||
        { echo "the pinned archive $archive unpacked as revision '${installed}', not $revision" >&2; return 1; }
    sed -i "s#^image.sysdir.1=.*#image.sysdir.1=$pinned/x86_64/#" "$config"
    echo "Android $android's image: $package google_apis x86_64, revision $revision, as pinned, from $archive"
}

run_tests() {
    local failed=0 work line out
    # The table: five versions, each field in its form.
    [ "$(rows | wc -l)" = 5 ] || { echo "the table has $(rows | wc -l) rows, not 5" >&2; failed=1; }
    while IFS= read -r line; do
        grep -qP '^\d+\t\d+(\.\d+)?\tandroid-\d+(\.\d+)?\t\d+\tx86_64-\d+(\.\d+)?_r\d+\.zip\t[0-9a-f]{40}\t\d+$' <<<"$line" ||
            { echo "a row of the table is not in its form: $line" >&2; failed=1; }
    done < <(rows)
    [ "$(row 35 | cut -f1)" = 15 ] || { echo "API 35 is not Android 15 in the table" >&2; failed=1; }
    # pin, where the installed image is the pinned one: nothing fetched, the AVD unchanged.
    work=$(mktemp -d)
    trap "rm -rf '$work'" RETURN
    mkdir -p "$work/sdk/system-images/android-35/google_apis/x86_64" "$work/avd/test.avd"
    printf 'Pkg.Revision=9\n' >"$work/sdk/system-images/android-35/google_apis/x86_64/source.properties"
    printf 'image.sysdir.1=system-images/android-35/google_apis/x86_64/\n' >"$work/avd/test.avd/config.ini"
    out=$(ANDROID_HOME="$work/sdk" ANDROID_AVD_HOME="$work/avd" pin 35 2>&1) &&
        grep -q 'revision 9, as pinned$' <<<"$out" && grep -qx 'image.sysdir.1=system-images/android-35/google_apis/x86_64/' "$work/avd/test.avd/config.ini" ||
        { echo "pin with the pinned revision installed: $out" >&2; failed=1; }
    # pin, against an AVD that boots another image: refused, nothing fetched.
    printf 'image.sysdir.1=system-images/android-34/google_apis/x86_64/\n' >"$work/avd/test.avd/config.ini"
    ! out=$(ANDROID_HOME="$work/sdk" ANDROID_AVD_HOME="$work/avd" pin 35 2>&1) && grep -q 'not system-images/android-35' <<<"$out" ||
        { echo "pin against an AVD of another image: $out" >&2; failed=1; }
    # pin, for an api-level the table does not hold.
    ! out=$(ANDROID_HOME="$work/sdk" ANDROID_AVD_HOME="$work/avd" pin 30 2>&1) && grep -q 'no image is pinned' <<<"$out" ||
        { echo "pin for API 30: $out" >&2; failed=1; }
    [ "$failed" = 0 ] || { echo "emulator-image.sh: its tests failed" >&2; return 1; }
    echo "== emulator-image.sh's tests passed"
}

case "${1:-}" in
    list) rows | cut -f1-4 ;;
    android)
        line=$(row "${2:-}")
        [ -n "$line" ] || { echo "no image is pinned for the api-level ${2:-}" >&2; exit 2; }
        cut -f1 <<<"$line"
        ;;
    pin) pin "${2:?an api-level}" "${3:-test}" ;;
    test) run_tests ;;
    *) echo "usage: $0 list | android <api> | pin <api> [avd] | test" >&2; exit 2 ;;
esac

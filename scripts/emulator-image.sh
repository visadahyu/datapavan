#!/usr/bin/env bash
# CI's system images, pinned (ADR 0039, gate 3; BH1, unit 3). The emulator runner action installs the newest revision
# of an image that sdkmanager offers, so a run could change images with no commit (docs/ci-flakes.md, 2026-12-15).
# scripts/emulator-images.tsv names the one revision of each Android version that CI runs, with its archive's SHA-1 and
# size and the build's fingerprint.
#
# What proves an image (BH1 unit 3's fix round): the revision sdkmanager recorded in the image's own package.xml, which
# is the listing's, and the build in its build.prop: the version, build ID and number of ro.system.build.fingerprint,
# which are the device's ro.build.fingerprint's too. The rest may differ: Android 17's system partition says
# google/generic_system_google/generic where the device says google/sdk_gphone64_x86_64/emu64xa (CI run 50013518656),
# so the table holds what the device reports, and the shard compares that whole. Never the archive's source.properties: Google's archives carry a stale Pkg.Revision
# (x86_64-31_r14.zip says 12, x86_64-37.0_r08.zip says 7; CI run 49556583015 failed every Android 12 and 17 job on it).
# An archive fetched here is proved by its size and SHA-1, and then its build.prop's fingerprint must be the table's.
#
# As the runner's pre-emulator-launch-script, `pin` leaves the AVD on what sdkmanager installed when that is the pinned
# revision with the pinned build; otherwise it fetches the pinned archive from Google's SDK repository, checks it, unpacks
# it beside the SDK's own images, points the AVD at it, and warns on the run. Only then does it write its mark ($PIN_MARK). The runner launches the emulator and runs the
# shard even where this script failed, so scripts/emulator-shard.sh refuses to run any check on CI without the mark, and
# fails where the device's fingerprint is not the table's.
#
#   scripts/emulator-image.sh list              the table's rows: android, api, package, revision, one per line
#   scripts/emulator-image.sh android <api>     the Android version of the runner's api-level <api> (29, 37.0, ...)
#   scripts/emulator-image.sh fingerprint <sdk> the build fingerprint pinned for the device's API level <sdk> (37 for 37.0)
#   scripts/emulator-image.sh pin <api> [avd]   the AVD <avd> (the runner's "test") boots the pinned image of <api>
#   scripts/emulator-image.sh test              the table's form, and pin against made-up SDKs and a made-up repository
#                                               of local archives (no download)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TABLE=${EMULATOR_IMAGES:-$ROOT/scripts/emulator-images.tsv}
# Overridable for the tests only, as file:// to a folder of local archives.
REPOSITORY=${EMULATOR_IMAGE_REPOSITORY:-https://dl.google.com/android/repository/sys-img/google_apis}
FETCH_WAIT=${EMULATOR_IMAGE_FETCH_WAIT:-60}
PIN_MARK=${PIN_MARK:-${RUNNER_TEMP:-/tmp}/emulator-image-pinned}

rows() { awk -F'\t' '!/^#/ && NF' "$TABLE"; }

# The row of the runner's api-level $1, or nothing.
row() { rows | awk -F'\t' -v api="$1" '$2 == api'; }

# The revision sdkmanager recorded for the package in the image folder $1 (its package.xml's localPackage revision), or
# nothing; $2 is the package's path ("system-images;android-31;google_apis;x86_64"), which the file must name.
recorded_revision() {
    [ -f "$1/package.xml" ] || return 0
    sed 's/</\n</g' "$1/package.xml" | awk -v path="$2" '
        /^<localPackage / { mine = index($0, "path=\"" path "\"") > 0 }
        mine && /^<revision>/ { inside = 1 }
        mine && inside && /^<major>/ { sub(/^<major>/, ""); print; exit }'
}

# The build's fingerprint in the image folder $1 (build.prop's ro.system.build.fingerprint), or nothing.
built_fingerprint() {
    [ -f "$1/build.prop" ] || return 0
    sed -n 's/^ro\.system\.build\.fingerprint=//p' "$1/build.prop" | tr -d '\r' | head -1
}

# A fingerprint's build: its version, build ID and number ("17/CE2A.260420.051.A3/16571990"), or nothing.
build_of() { sed -n 's#^[^:]*:\([0-9.]*/[^/:]*/[^/:]*\):.*$#\1#p' <<<"$1"; }

# Fetches archive $1 into file $2, at most three tries $FETCH_WAIT seconds apart.
fetch() {
    local try
    for try in 1 2 3; do
        curl -fsSL --retry 2 -o "$2" "$REPOSITORY/$1" && return 0
        echo "fetching $1 failed (try $try)" >&2
        [ "$try" = 3 ] || sleep "$FETCH_WAIT"
    done
    return 1
}

pin() {
    local api=$1 avd=${2:-test} sdk line android package revision archive sha1 bytes fingerprint dir path installed built
    local config pinned work zip got_bytes got_sha1
    rm -f "$PIN_MARK"
    sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
    [ -n "$sdk" ] || { echo "ANDROID_HOME is not set" >&2; return 2; }
    line=$(row "$api")
    [ -n "$line" ] || { echo "no image is pinned for the api-level $api in ${TABLE#"$ROOT/"}" >&2; return 2; }
    IFS=$'\t' read -r android _ package revision archive sha1 bytes fingerprint <<<"$line"
    dir="system-images/$package/google_apis/x86_64"
    path="system-images;$package;google_apis;x86_64"
    config="${ANDROID_AVD_HOME:-$HOME/.android/avd}/$avd.avd/config.ini"
    [ -f "$config" ] || { echo "no AVD $avd ($config)" >&2; return 1; }
    grep -qx "image.sysdir.1=$dir/\?" "$config" ||
        { echo "the AVD $avd boots $(grep '^image.sysdir.1=' "$config" || echo 'no image'), not $dir" >&2; return 1; }
    # Said for the record: the room Android has for its data, as avdmanager and the runner's disk-size wrote it, the
    # last line the one the emulator takes (CI run 49556583015: Android 17's /data was full at its first boot).
    echo "the AVD $avd's data partition: $(grep '^disk.dataPartition.size=' "$config" | cut -d= -f2 | paste -sd' ' - | grep . || echo 'the emulator default')"
    installed=$(recorded_revision "$sdk/$dir" "$path")
    built=$(built_fingerprint "$sdk/$dir")
    if [ "$installed" = "$revision" ]; then
        # sdkmanager's own record says the pinned revision: its build must then be the pinned one, or the table is wrong.
        [ -n "$built" ] && [ "$(build_of "$built")" = "$(build_of "$fingerprint")" ] ||
            { echo "sdkmanager installed revision $revision of $package, whose build is '${built:-none}', not the table's $fingerprint" >&2; return 1; }
        echo "Android $android's image: $package google_apis x86_64, revision $revision, as pinned ($fingerprint)"
        printf '%s revision %s %s\n' "$package" "$revision" "$fingerprint" >"$PIN_MARK"
        return 0
    fi
    echo "::warning title=Android $android's image::sdkmanager installed revision ${installed:-none} of $package (${built:-no build read}); the AVD boots the pinned revision $revision ($archive)"
    pinned="system-images-pinned/$package/google_apis"
    work=$(mktemp -d)
    zip="$work/$archive"
    fetch "$archive" "$zip" || { rm -rf "$work"; echo "the pinned image $archive could not be fetched" >&2; return 1; }
    got_bytes=$(stat -c %s "$zip")
    got_sha1=$(sha1sum "$zip" | cut -d' ' -f1)
    if [ "$got_bytes" != "$bytes" ] || [ "$got_sha1" != "$sha1" ]; then
        echo "the pinned image $archive is not the one pinned: $got_bytes bytes, SHA-1 $got_sha1" >&2
        rm -rf "$work"
        return 1
    fi
    rm -rf "${sdk:?}/$pinned"
    mkdir -p "$sdk/$pinned"
    unzip -q "$zip" -d "$sdk/$pinned"
    rm -rf "$work"
    # The archive is proved by its SHA-1; its build must still be the one the table names, so that a wrong row is told.
    built=$(built_fingerprint "$sdk/$pinned/x86_64")
    [ -n "$built" ] && [ "$(build_of "$built")" = "$(build_of "$fingerprint")" ] ||
        { echo "the pinned archive $archive holds the build '${built:-none}', not the table's $fingerprint" >&2; return 1; }
    sed -i "s#^image.sysdir.1=.*#image.sysdir.1=$pinned/x86_64/#" "$config"
    echo "Android $android's image: $package google_apis x86_64, revision $revision, as pinned, from $archive ($fingerprint)"
    printf '%s revision %s %s\n' "$package" "$revision" "$fingerprint" >"$PIN_MARK"
}

# The fingerprint of the row whose api-level is the device's API level $1 (its whole part: 37.0 for 37).
fingerprint_of() {
    local line
    line=$(rows | awk -F'\t' -v sdk="$1" '$2 == sdk || $2 ~ "^" sdk "\\." { print; exit }')
    [ -n "$line" ] || { echo "no image is pinned for the API level $1" >&2; return 2; }
    cut -f8 <<<"$line"
}

run_tests() {
    local failed=0 work line out sdk35 repo
    work=$(mktemp -d)
    trap "rm -rf '$work'" EXIT
    # The table: four versions in the lane, each field in its form, and Android 17's row kept out of it behind "#17"
    # (docs/ci-flakes.md, run 50055542414), checked here with its mark taken off, so that it is still in its form the day
    # it returns, and read by nothing else: no list, pin or fingerprint answers for it.
    [ "$(rows | wc -l)" = 4 ] || { echo "the table has $(rows | wc -l) rows, not 4" >&2; failed=1; }
    [ "$(grep -c '^#17	37\.0	' "$TABLE")" = 1 ] || { echo "the table does not keep Android 17's row behind its mark" >&2; failed=1; }
    sed 's/^#\(17	37\.0	\)/\1/' "$TABLE" >"$work/with17.tsv"
    while IFS= read -r line; do
        grep -qP '^\d+\t\d+(\.\d+)?\tandroid-\d+(\.\d+)?\t\d+\tx86_64-\d+(\.\d+)?_r\d+\.zip\t[0-9a-f]{40}\t\d+\tgoogle/sdk_gphone[a-z0-9_]*/[a-z0-9_]+:\d+/[A-Z0-9.]+/\d+:userdebug/dev-keys$' <<<"$line" ||
            { echo "a row of the table is not in its form: $line" >&2; failed=1; }
        # The fingerprint's version is the row's Android version.
        grep -qP "^$(cut -f1 <<<"$line")\t.*:$(cut -f1 <<<"$line")/" <<<"$line" ||
            { echo "a row's fingerprint is not of its Android version: $line" >&2; failed=1; }
    done < <(TABLE="$work/with17.tsv" rows)
    [ "$(row 35 | cut -f1)" = 15 ] || { echo "API 35 is not Android 15 in the table" >&2; failed=1; }
    [ -z "$(row 37.0)" ] && ! fingerprint_of 37 >/dev/null 2>&1 && ! rows | grep -q '^17	' ||
        { echo "Android 17's row, kept out of the lane, is read" >&2; failed=1; }
    # An api-level with a minor part, as 37.0, is found by the device's whole API level, 37.
    [ "$(TABLE="$work/with17.tsv" fingerprint_of 37)" = "$(TABLE="$work/with17.tsv" row 37.0 | cut -f8)" ] &&
        [ "$(fingerprint_of 29)" = "$(row 29 | cut -f8)" ] ||
        { echo "fingerprint does not find the rows of API levels 37 (with Android 17's row) and 29" >&2; failed=1; }
    ! fingerprint_of 30 >/dev/null 2>&1 || { echo "fingerprint answers for API level 30, which the table does not hold" >&2; failed=1; }

    sdk35="$work/sdk/system-images/android-35/google_apis/x86_64"
    fake_sdk() { # $1: package.xml's revision, $2: build.prop's fingerprint, $3: source.properties' Pkg.Revision
        rm -rf "$work/sdk" "$work/avd"
        mkdir -p "$sdk35" "$work/avd/test.avd"
        printf '<?xml version="1.0"?><ns2:repository><localPackage path="system-images;android-35;google_apis;x86_64" obsolete="false"><type-details/><revision><major>%s</major></revision><display-name>x</display-name><dependencies><dependency path="emulator"><min-revision><major>31</major></min-revision></dependency></dependencies></localPackage></ns2:repository>\n' "$1" >"$sdk35/package.xml"
        printf 'ro.system.build.fingerprint=%s\n' "$2" >"$sdk35/build.prop"
        printf 'Pkg.Revision=%s\n' "$3" >"$sdk35/source.properties"
        printf 'image.sysdir.1=system-images/android-35/google_apis/x86_64/\n' >"$work/avd/test.avd/config.ini"
    }
    pin_35() { # pin 35 against the fake SDK and a table $1, the repository $2
        EMULATOR_IMAGES="$1" EMULATOR_IMAGE_REPOSITORY="$2" EMULATOR_IMAGE_FETCH_WAIT=0 PIN_MARK="$work/mark" \
            ANDROID_HOME="$work/sdk" ANDROID_AVD_HOME="$work/avd" "$ROOT/scripts/emulator-image.sh" pin 35 2>&1
    }
    sysdir() { sed -n 's/^image.sysdir.1=//p' "$work/avd/test.avd/config.ini"; }
    local fp35 table
    fp35=$(row 35 | cut -f8)

    # pin, where sdkmanager recorded the pinned revision and the build is the pinned one, whatever source.properties says
    # (Google's archives carry a stale one): nothing fetched, the AVD unchanged, the mark written.
    fake_sdk 9 "$fp35" 8
    out=$(pin_35 "$TABLE" "file:///nonexistent") &&
        grep -q 'revision 9, as pinned (' <<<"$out" && [ "$(sysdir)" = system-images/android-35/google_apis/x86_64/ ] &&
        grep -qF "android-35 revision 9 $fp35" "$work/mark" ||
        { echo "pin with the pinned revision recorded: $out" >&2; failed=1; }
    # pin, where the system partition names another product with the same build, as Android 17's does: as pinned.
    fake_sdk 9 "google/generic_system_google/generic:15/AE3A.240806.043/12960925:userdebug/dev-keys" 9
    out=$(pin_35 "$TABLE" "file:///nonexistent") && grep -q 'revision 9, as pinned (' <<<"$out" && [ -s "$work/mark" ] ||
        { echo "pin with the system partition's own product and the pinned build: $out" >&2; failed=1; }
    # pin, where the record says the pinned revision but the build is another: refused, no mark.
    fake_sdk 9 "google/sdk_gphone64_x86_64/emu64xa:15/AE3A.000000.000/1:userdebug/dev-keys" 9
    ! out=$(pin_35 "$TABLE" "file:///nonexistent") && grep -q "not the table's" <<<"$out" && [ ! -e "$work/mark" ] ||
        { echo "pin with the pinned revision recorded and another build: $out" >&2; failed=1; }
    # pin, against an AVD that boots another image: refused, nothing fetched.
    fake_sdk 9 "$fp35" 9
    printf 'image.sysdir.1=system-images/android-34/google_apis/x86_64/\n' >"$work/avd/test.avd/config.ini"
    ! out=$(pin_35 "$TABLE" "file:///nonexistent") && grep -q 'not system-images/android-35' <<<"$out" ||
        { echo "pin against an AVD of another image: $out" >&2; failed=1; }
    # pin, for an api-level the table does not hold.
    ! out=$(EMULATOR_IMAGES="$TABLE" PIN_MARK="$work/mark" ANDROID_HOME="$work/sdk" ANDROID_AVD_HOME="$work/avd" "$ROOT/scripts/emulator-image.sh" pin 30 2>&1) &&
        grep -q 'no image is pinned' <<<"$out" || { echo "pin for API 30: $out" >&2; failed=1; }

    # The fetch: a made-up repository of local archives, and a table whose row 35 names them.
    repo="$work/repo"
    mkdir -p "$repo/build/x86_64"
    printf 'ro.system.build.fingerprint=%s\n' "$fp35" >"$repo/build/x86_64/build.prop"
    # The stale Pkg.Revision of Google's own archives.
    printf 'Pkg.Revision=8\n' >"$repo/build/x86_64/source.properties"
    printf 'system\n' >"$repo/build/x86_64/system.img"
    (cd "$repo/build" && zip -qr "$repo/good.zip" x86_64)
    printf 'ro.system.build.fingerprint=google/sdk_gphone64_x86_64/emu64xa:15/AE3A.000000.000/1:userdebug/dev-keys\n' >"$repo/build/x86_64/build.prop"
    (cd "$repo/build" && zip -qr "$repo/otherbuild.zip" x86_64)
    table_35() { # $1: archive, $2: its SHA-1, $3: its size
        awk -F'\t' -v OFS='\t' -v a="$1" -v s="$2" -v b="$3" '!/^#/ && NF && $2 == 35 { $5 = a; $6 = s; $7 = b } { print }' "$TABLE" >"$work/table.tsv"
        echo "$work/table.tsv"
    }
    # sdkmanager's revision 8: the pinned archive fetched, checked and unpacked, whatever its stale Pkg.Revision says, and
    # the AVD repointed at it.
    fake_sdk 8 "google/sdk_gphone64_x86_64/emu64xa:15/AE3A.000000.000/8:userdebug/dev-keys" 8
    table=$(table_35 good.zip "$(sha1sum "$repo/good.zip" | cut -d' ' -f1)" "$(stat -c %s "$repo/good.zip")")
    out=$(pin_35 "$table" "file://$repo") &&
        grep -q 'as pinned, from good.zip' <<<"$out" && grep -q '::warning' <<<"$out" &&
        [ "$(sysdir)" = system-images-pinned/android-35/google_apis/x86_64/ ] &&
        [ -f "$work/sdk/system-images-pinned/android-35/google_apis/x86_64/system.img" ] &&
        grep -qF "android-35 revision 9 $fp35" "$work/mark" ||
        { echo "pin with another revision installed, the fetch: $out" >&2; failed=1; }
    # A fetched archive whose SHA-1 is not the table's: refused, the AVD unchanged, no mark.
    fake_sdk 8 "$fp35" 8
    table=$(table_35 good.zip 0000000000000000000000000000000000000000 "$(stat -c %s "$repo/good.zip")")
    ! out=$(pin_35 "$table" "file://$repo") && grep -q 'is not the one pinned' <<<"$out" &&
        [ "$(sysdir)" = system-images/android-35/google_apis/x86_64/ ] && [ ! -e "$work/mark" ] ||
        { echo "pin of an archive with another SHA-1: $out" >&2; failed=1; }
    # A fetched archive with the table's SHA-1 but another build inside: refused, the AVD unchanged, no mark.
    fake_sdk 8 "$fp35" 8
    table=$(table_35 otherbuild.zip "$(sha1sum "$repo/otherbuild.zip" | cut -d' ' -f1)" "$(stat -c %s "$repo/otherbuild.zip")")
    ! out=$(pin_35 "$table" "file://$repo") && grep -q "holds the build .*AE3A.000000.000/1.*not the table's" <<<"$out" &&
        [ "$(sysdir)" = system-images/android-35/google_apis/x86_64/ ] && [ ! -e "$work/mark" ] ||
        { echo "pin of an archive with another build: $out" >&2; failed=1; }
    # An archive that cannot be fetched: refused after its three tries, no mark.
    fake_sdk 8 "$fp35" 8
    table=$(table_35 missing.zip 0000000000000000000000000000000000000000 1)
    ! out=$(pin_35 "$table" "file://$repo") && grep -q 'could not be fetched' <<<"$out" && [ "$(grep -c 'failed (try' <<<"$out")" = 3 ] &&
        [ ! -e "$work/mark" ] || { echo "pin of an archive that cannot be fetched: $out" >&2; failed=1; }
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
    fingerprint) fingerprint_of "${2:?an API level}" ;;
    pin) pin "${2:?an api-level}" "${3:-test}" ;;
    test) run_tests ;;
    *) echo "usage: $0 list | android <api> | fingerprint <sdk> | pin <api> [avd] | test" >&2; exit 2 ;;
esac

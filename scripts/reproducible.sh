#!/usr/bin/env bash
# Checks that a commit builds into the same release APKs twice (docs/RELEASE.md, ADR 0024 point 6): those
# of Datapavan Basic and Datapavan Advanced (ADR 0045). It clones the commit into two fresh directories
# with different paths, with the submodule it pins (data/asn-table, ADR 0036), and builds the unsigned release APKs in each with no build cache, each edition in
# a Gradle run of its own, as F-Droid builds each on its own: Basic first in the first directory, and
# Advanced first in the second, so that nothing one edition leaves behind can change the other. It fails
# unless each edition's two files are identical. On a difference it lists the entries that differ;
# diffoscope, where installed, shows how. F-Droid compares in the same way, so a difference here would
# keep it from publishing the project's signed APKs.
#
# Needs what the normal build needs (ANDROID_HOME, the NDK, the pinned Rust toolchain). Builds each
# edition twice.
#
#   scripts/reproducible.sh [commit, default HEAD] [file to keep Basic's APK in] [file to keep Advanced's APK in]
#                           [file to keep the Play bundle in] [file to write SHA256SUMS in]
#
# With a fourth argument, each directory also builds Basic's Google Play bundle (-Pdatapavan.edition=play
# :app:bundleRelease, ADR 0031), last in the first directory and first in the second, and the two bundles must be
# identical too: the method of the closed test's bundle of 2026-11-29, which scripts/prepare-signing.sh uses for a
# release (ADR 0049, decision 6). The Play edition shares Basic's build directory and task history, so each edition's
# file is copied out as soon as its own Gradle run ends. The files are kept only if every pair of builds agrees.
# The fifth file is in sha256sum's format, named for the release's files (datapavan-basic-<version>-unsigned.apk,
# datapavan-advanced-<version>-unsigned.apk, and datapavan-basic-play-<version>-unsigned.aab when the fourth argument
# asked for the bundle), for scripts/compare-hashes.py, which sets them beside CI's and the F-Droid image's hashes
# (ADR 0043, decision 1).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
COMMIT="$(git -C "$ROOT" rev-parse "${1:-HEAD}")"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

# Builds the release APKs into $WORK/<name>-basic.apk and $WORK/<name>-advanced.apk, and the Play bundle into
# $WORK/<name>-play.aab, in the order given after the name.
build() {
    local name=$1
    shift
    local dir="$WORK/$name/datapavan"
    git clone -q --no-local "$ROOT" "$dir"
    git -C "$dir" checkout -q "$COMMIT"
    # The organisation table, the data repository the commit pins as the submodule data/asn-table (ADR 0036), as CI's
    # checkout and F-Droid take it: from this checkout's copy of the data repository when it has one, so that nothing is
    # fetched, else from the URL in .gitmodules. A commit from before the submodule has none.
    if git -C "$dir" ls-files -s -- data/asn-table | grep -q '^160000 '; then
        [ ! -e "$ROOT/data/asn-table/.git" ] || git -C "$dir" config submodule.data/asn-table.url "$ROOT/data/asn-table"
        git -C "$dir" -c protocol.file.allow=always submodule --quiet update --init data/asn-table
    fi
    # Where the SDK is, if this checkout says so rather than ANDROID_HOME.
    [ ! -f "$ROOT/android/local.properties" ] || cp "$ROOT/android/local.properties" "$dir/android/"
    local gradle=(./gradlew -q --no-daemon --no-build-cache --no-configuration-cache)
    for edition in "$@"; do
        case $edition in
            basic)
                (cd "$dir/android" && "${gradle[@]}" -Pdatapavan.edition=basic :app:assembleRelease)
                cp "$dir/android/app/build/outputs/apk/release/app-release-unsigned.apk" "$WORK/$name-basic.apk" ;;
            advanced)
                # Advanced keeps a task history of its own (android/app/build.gradle.kts).
                (cd "$dir/android" && "${gradle[@]}" -Pdatapavan.edition=advanced --project-cache-dir .gradle-advanced :app:assembleRelease)
                cp "$dir/android/app/build-advanced/outputs/apk/release/app-release-unsigned.apk" "$WORK/$name-advanced.apk" ;;
            play)
                (cd "$dir/android" && "${gradle[@]}" -Pdatapavan.edition=play :app:bundleRelease)
                cp "$dir/android/app/build/outputs/bundle/release/app-release.aab" "$WORK/$name-play.aab" ;;
        esac
    done
}

# Compares the two builds of one edition ($1: basic, advanced or play); shows how they differ when they do.
compare() {
    local suffix=apk
    [ "$1" != play ] || suffix=aab
    local first="$WORK/first-$1.$suffix" second="$WORK/second-with-a-longer-path-$1.$suffix"
    local a b
    a=$(sha256sum "$first" | cut -d' ' -f1)
    b=$(sha256sum "$second" | cut -d' ' -f1)
    if [ "$a" = "$b" ]; then
        echo "== $1: reproducible, both builds are $a"
        return 0
    fi
    echo "NOT REPRODUCIBLE ($1): $a and $b" >&2
    rm -rf "$WORK/x" "$WORK/y"
    mkdir -p "$WORK/x" "$WORK/y"
    (cd "$WORK/x" && unzip -q "$first")
    (cd "$WORK/y" && unzip -q "$second")
    diff -rq "$WORK/x" "$WORK/y" >&2 || true
    if command -v diffoscope >/dev/null; then
        diffoscope --text - "$first" "$second" | head -200 >&2 || true
    fi
    return 1
}

echo "== Building $COMMIT twice"
if [ -n "${4:-}" ]; then
    build first basic advanced play
    build second-with-a-longer-path play advanced basic
else
    build first basic advanced
    build second-with-a-longer-path advanced basic
fi

ok=0
compare basic || ok=1
compare advanced || ok=1
[ -z "${4:-}" ] || compare play || ok=1
[ "$ok" = 0 ] || exit 1
# The file that Google Play gets never asks for the record of each app's last use, nor names the calls that read it (ADR 0060).
[ -z "${4:-}" ] || python3 -I "$ROOT/scripts/check-record.py" --absent "$WORK/first-play.aab"
[ -z "${2:-}" ] || cp "$WORK/first-basic.apk" "$2"
[ -z "${3:-}" ] || cp "$WORK/first-advanced.apk" "$3"
[ -z "${4:-}" ] || cp "$WORK/first-play.aab" "$4"
if [ -n "${5:-}" ]; then
    gradle_text=$(git -C "$ROOT" show "$COMMIT:android/app/build.gradle.kts")
    version=$(sed -n 's/^ *versionName = "\(.*\)"$/\1/p' <<<"$gradle_text")
    advanced_version=$(sed -n 's/^ *if (advanced) { versionCode = [0-9]*; versionName = "\(.*\)" }$/\1/p' <<<"$gradle_text")
    play_version=$(sed -n 's/^ *if (play) { versionCode = [0-9]*; versionName = "\(.*\)" }$/\1/p' <<<"$gradle_text")
    if [ -z "$version" ] || [ -z "$advanced_version" ] || { [ -n "${4:-}" ] && [ -z "$play_version" ]; }; then
        echo "the commit's android/app/build.gradle.kts names no version of an edition built here" >&2
        exit 1
    fi
    {
        echo "$(sha256sum "$WORK/first-basic.apk" | cut -d' ' -f1)  datapavan-basic-$version-unsigned.apk"
        echo "$(sha256sum "$WORK/first-advanced.apk" | cut -d' ' -f1)  datapavan-advanced-$advanced_version-unsigned.apk"
        [ -z "${4:-}" ] || echo "$(sha256sum "$WORK/first-play.aab" | cut -d' ' -f1)  datapavan-basic-play-$play_version-unsigned.aab"
    } >"$5"
fi

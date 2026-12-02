#!/usr/bin/env bash
# Builds what a release signs from the checkout it runs in, as CI's release job does (ADR 0043, decision 1; ADR 0039,
# gate 2): the unsigned release APKs of Datapavan Basic and Datapavan Advanced and the unsigned Play bundle of Basic,
# each edition in a Gradle run of its own with no build cache, as scripts/reproducible.sh and F-Droid build them. It
# keeps them under the names the signing scripts expect and writes SHA256SUMS beside them.
#
#   scripts/release-build.sh DIRECTORY     a directory that is missing or empty
#
#   DIRECTORY/datapavan-basic-<version>-unsigned.apk
#   DIRECTORY/datapavan-advanced-<version>-unsigned.apk
#   DIRECTORY/datapavan-basic-play-<version>-unsigned.aab
#   DIRECTORY/SHA256SUMS                   sha256sum's format, the three files
#
# F-Droid's image build makes the two APKs only, since F-Droid publishes no bundle; scripts/reproducible.sh makes the
# bundle too when asked, as scripts/prepare-signing.sh asks (scripts/compare-hashes.py compares the APKs, and the bundle
# where two sources have it).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT=${1:?usage: scripts/release-build.sh DIRECTORY}
mkdir -p "$OUT"
[ -z "$(ls -A "$OUT")" ] || { echo "$OUT is not empty" >&2; exit 1; }
OUT="$(cd "$OUT" && pwd)"

gradle_file="$ROOT/android/app/build.gradle.kts"
version=$(sed -n 's/^ *versionName = "\(.*\)"$/\1/p' "$gradle_file")
advanced_version=$(sed -n 's/^ *if (advanced) { versionCode = [0-9]*; versionName = "\(.*\)" }$/\1/p' "$gradle_file")
play_version=$(sed -n 's/^ *if (play) { versionCode = [0-9]*; versionName = "\(.*\)" }$/\1/p' "$gradle_file")
if [ -z "$version" ] || [ -z "$advanced_version" ] || [ -z "$play_version" ]; then
    echo "android/app/build.gradle.kts: could not read the three editions' versionName" >&2
    exit 1
fi

# The organisation table (ADR 0036): a release's Advanced carries the table the commit pins as the submodule
# data/asn-table, so the checkout must have it at that commit (git clone --recurse-submodules, or git submodule update
# --init; CI's checkout takes it with submodules: true). The build holds the table to data/dbip-asn/SOURCE's SHA-256.
pinned=$(git -C "$ROOT" ls-files -s -- data/asn-table | awk '$1 == "160000" { print $2 }')
if [ -z "$pinned" ] || [ ! -e "$ROOT/data/asn-table/.git" ] || [ "$(git -C "$ROOT/data/asn-table" rev-parse HEAD)" != "$pinned" ]; then
    echo "data/asn-table is not checked out at the commit this tree pins (${pinned:-none}): a release never ships Advanced without its table" >&2
    exit 1
fi

gradle=(./gradlew -q --no-daemon --no-build-cache --no-configuration-cache)
app="$ROOT/android/app"
cd "$ROOT/android"

echo "== Basic $version"
"${gradle[@]}" -Pdatapavan.edition=basic :app:assembleRelease
cp "$app/build/outputs/apk/release/app-release-unsigned.apk" "$OUT/datapavan-basic-$version-unsigned.apk"

echo "== Advanced $advanced_version"
"${gradle[@]}" -Pdatapavan.edition=advanced --project-cache-dir .gradle-advanced :app:assembleRelease
cp "$app/build-advanced/outputs/apk/release/app-release-unsigned.apk" "$OUT/datapavan-advanced-$advanced_version-unsigned.apk"

# Basic and the Play edition share one build directory: the bundle comes last, and is copied at once.
echo "== Basic for Google Play $play_version"
"${gradle[@]}" -Pdatapavan.edition=play :app:bundleRelease
cp "$app/build/outputs/bundle/release/app-release.aab" "$OUT/datapavan-basic-play-$play_version-unsigned.aab"

(cd "$OUT" && sha256sum -- datapavan-*-unsigned.* >SHA256SUMS && cat SHA256SUMS)

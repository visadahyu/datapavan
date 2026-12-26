#!/usr/bin/env bash
# Builds what a release signs from the checkout it runs in, as CI's release job does (ADR 0043, decision 1; ADR 0039,
# gate 2): the unsigned release APKs of Datapavan Basic and Datapavan Advanced and the unsigned Play bundle of Basic,
# each edition in a Gradle run of its own with no build cache, as scripts/reproducible.sh and F-Droid build them. It
# keeps them under the names the signing scripts expect, writes each edition's software bill of materials beside them
# (scripts/sbom.py, from the classpath each edition's own run recorded; ADR 0039, gate 5), and writes SHA256SUMS.
#
#   scripts/release-build.sh DIRECTORY     a directory that is missing or empty
#
#   DIRECTORY/datapavan-basic-<version>-unsigned.apk
#   DIRECTORY/datapavan-advanced-<version>-unsigned.apk
#   DIRECTORY/datapavan-basic-play-<version>-unsigned.aab
#   DIRECTORY/datapavan-basic-<version>.cdx.json, datapavan-advanced-<version>.cdx.json,
#   DIRECTORY/datapavan-basic-play-<version>.cdx.json
#                                          CycloneDX 1.6, each naming its file's SHA-256 and the commit
#   DIRECTORY/SHA256SUMS                   sha256sum's format, the six files
#
# F-Droid's image build makes the two APKs only, since F-Droid publishes no bundle; scripts/reproducible.sh makes the
# bundle too when asked, as scripts/prepare-signing.sh asks. scripts/compare-hashes.py --release compares the APKs of
# all three builders and the bundle of CI and the development computer, and reads past the SBOMs' lines.
#
# With RELEASE_OFFLINE=1, as the release workflow runs it, each Gradle run is offline: every plugin, library and AAPT2
# binary comes from what scripts/check.sh resolve fetched just before, checked against the verification metadata (the
# workflow also fetches the crates first and sets CARGO_NET_OFFLINE, so that cargo asks crates.io nothing either;
# docs/ci-flakes.md, the row of run 47528268463). A module the fetch missed fails the build, named, rather than being
# fetched in the middle of it.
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
[ "${RELEASE_OFFLINE:-}" != 1 ] || gradle+=(--offline)
app="$ROOT/android/app"
classpaths="$(mktemp -d)"
trap 'rm -rf "$classpaths"' EXIT
cd "$ROOT/android"

# Each run's classpath report (checkJvmComponents) is copied with its file: Basic and the Play edition write theirs to
# one path.
echo "== Basic $version"
"${gradle[@]}" -Pdatapavan.edition=basic :app:assembleRelease
cp "$app/build/outputs/apk/release/app-release-unsigned.apk" "$OUT/datapavan-basic-$version-unsigned.apk"
cp "$app/build/reports/jvm-components/release.txt" "$classpaths/basic.txt"

echo "== Advanced $advanced_version"
"${gradle[@]}" -Pdatapavan.edition=advanced --project-cache-dir .gradle-advanced :app:assembleRelease
cp "$app/build-advanced/outputs/apk/release/app-release-unsigned.apk" "$OUT/datapavan-advanced-$advanced_version-unsigned.apk"
cp "$app/build-advanced/reports/jvm-components/release.txt" "$classpaths/advanced.txt"

# Basic and the Play edition share one build directory: the bundle comes last, and is copied at once.
echo "== Basic for Google Play $play_version"
"${gradle[@]}" -Pdatapavan.edition=play :app:bundleRelease
cp "$app/build/outputs/bundle/release/app-release.aab" "$OUT/datapavan-basic-play-$play_version-unsigned.aab"
cp "$app/build/reports/jvm-components/release.txt" "$classpaths/play.txt"
# No release is profileable (W9 part 4, docs/network-memory.md). check.sh android reads Basic's and Advanced's APKs
# and bundles; the Play edition is built only here, so its bundle is read here: its manifest is protobuf, whose
# strings are plain bytes.
manifest=$(unzip -p "$OUT/datapavan-basic-play-$play_version-unsigned.aab" base/manifest/AndroidManifest.xml | tr -c '[:print:]' '\n')
grep -q 'application' <<<"$manifest" || { echo "no manifest could be read from the Play bundle" >&2; exit 1; }
if grep -qi 'profileable' <<<"$manifest"; then
    echo "the Play bundle is profileable: a release never is (W9 part 4)" >&2
    exit 1
fi

# Nor does the Play edition ask for the record of each app's last use, or name the calls that read it (ADR 0060).
python3 -I "$ROOT/scripts/check-record.py" --absent "$OUT/datapavan-basic-play-$play_version-unsigned.aab"

echo "== The software bills of materials"
python3 -I "$ROOT/scripts/sbom.py" "$OUT" \
    --classpath basic="$classpaths/basic.txt" --classpath advanced="$classpaths/advanced.txt" --classpath play="$classpaths/play.txt" \
    --file basic="$OUT/datapavan-basic-$version-unsigned.apk" \
    --file advanced="$OUT/datapavan-advanced-$advanced_version-unsigned.apk" \
    --file play="$OUT/datapavan-basic-play-$play_version-unsigned.aab"

(cd "$OUT" && sha256sum -- datapavan-*-unsigned.* datapavan-*.cdx.json >SHA256SUMS && cat SHA256SUMS)

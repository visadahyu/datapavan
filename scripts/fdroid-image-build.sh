#!/usr/bin/env bash
# Builds both editions' unsigned release APKs of a commit in F-Droid's build-server image, as docs/CHANNELS.md's
# "How to repeat it" does, for the third builder of the hash check before signing (ADR 0043, decision 1; ADR 0039,
# gate 2): CI's, scripts/reproducible.sh's on the development computer, and this. It is the one builder that shares
# nothing with the development computer, so it mounts none of this computer's toolchains: the container gets the
# commit's source as a clone of the repository (read-only), its inner script (read-only), the recipes it builds from, and a folder
# for its results. The Android NDK, the one native toolchain the recipe asks the build server for, the container
# fetches itself and checks against NDK_SHA256 below before it unpacks a byte of it. Everything else, as in F-Droid's
# build, the container fetches fresh: the Rust toolchain (rustup, from F-Droid's source library), cargo-ndk,
# Gradle's distribution and every library, each checked as the build checks them (rust-toolchain.toml, the Gradle
# wrapper's and verification-metadata.xml's hashes).
#
#   scripts/fdroid-image-build.sh COMMIT [--out DIRECTORY] [--ndk-cache DIRECTORY]
#   scripts/fdroid-image-build.sh --ndk-hashes FILE
#
#   --out DIRECTORY        where the APKs and SHA256SUMS go (a missing or empty directory; default build/fdroid-image/<commit>)
#   --ndk-cache DIRECTORY  a new, empty directory that only this container mounts: the NDK's zip is kept there after its
#                          check, and the next run uses it (checked again) instead of fetching 704 MB again
#   --ndk-hashes FILE      prints the SHA-1 and SHA-256 of a downloaded NDK zip, for pinning (below); it runs no container
#
# DOWNLOADS. The image is never pulled by this script (a newer image is a download that waits for the maintainer);
# it stops if the image is not on this computer. Fetching the NDK is a download of about 704 MB from dl.google.com,
# which waits for the maintainer's word every time it is first done on a computer; the script asks nothing and
# fetches only in a run of the build itself.
#
# PINNING THE NDK. NDK_SHA256 holds the SHA-256 of android-ndk-r30-linux.zip. It is empty until someone has fetched the
# zip once (curl -fLO "$NDK_URL" into an empty directory), compared its SHA-1 (--ndk-hashes) with the one in Google's
# own index, https://dl.google.com/android/repository/repository2-3.xml (the <remotePackage path="ndk;30.0.16248370">
# entry's linux archive, <checksum type="sha1">), and written the SHA-256 here in a commit. While it is empty the
# script stops before it starts a container, and says so. A new NDK revision (ndkVersion in android/app/build.gradle.kts)
# stops the script too, until NDK_URL and NDK_SHA256 are those of the new one.
#
# What the image's build makes: docs/fdroid/org.visadahyu.datapavan.yml, with its commit and version set to this
# commit's, builds Basic as F-Droid does; the same recipe with Advanced's package, its edition property and its output
# directory builds Advanced (ADR 0045: F-Droid gets a recipe per edition). The files come out as
# datapavan-<edition>-<version>-unsigned.apk, with SHA256SUMS in sha256sum's format for scripts/compare-hashes.py.
#
# NOT YET RUN. When this was written (2026-11-30) F-Droid's image (registry.gitlab.com/fdroid/fdroidserver:buildserver,
# pulled on 2026-11-05) was no longer on the development computer, the NDK was not fetched and the Advanced recipe's
# details (gradleprops, the project cache directory, output) were written from fdroidserver's documentation, not
# from a run: the first run is where they are checked.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
IMAGE=registry.gitlab.com/fdroid/fdroidserver:buildserver
NDK_URL=https://dl.google.com/android/repository/android-ndk-r30-linux.zip
NDK_SHA256=""

if [ "${1:-}" = --ndk-hashes ]; then
    zip=${2:?usage: scripts/fdroid-image-build.sh --ndk-hashes FILE}
    echo "sha1   $(sha1sum "$zip" | cut -d' ' -f1)   (compare with repository2-3.xml's checksum for ndk;30.0.16248370, linux)"
    echo "sha256 $(sha256sum "$zip" | cut -d' ' -f1)   (the value for NDK_SHA256)"
    exit 0
fi

fail() { echo "FDROID IMAGE BUILD FAILED: $*" >&2; exit 1; }

COMMIT_ARG=${1:-}
[ -n "$COMMIT_ARG" ] || fail "usage: scripts/fdroid-image-build.sh COMMIT [--out DIRECTORY] [--ndk-cache DIRECTORY]"
shift
OUT=""
CACHE=""
while [ $# -gt 0 ]; do
    case $1 in
        --out) OUT=${2:?--out needs a directory}; shift 2 ;;
        --ndk-cache) CACHE=${2:?--ndk-cache needs a directory}; shift 2 ;;
        *) fail "unknown argument $1" ;;
    esac
done

COMMIT="$(git -C "$ROOT" rev-parse --verify "$COMMIT_ARG^{commit}")"
gradle_text=$(git -C "$ROOT" show "$COMMIT:android/app/build.gradle.kts")
NDK_VERSION=$(sed -n 's/^ *ndkVersion = "\(.*\)"/\1/p' <<<"$gradle_text")
[ -n "$NDK_VERSION" ] || fail "no ndkVersion in the commit's android/app/build.gradle.kts"
[ "$NDK_VERSION" = 30.0.16248370 ] ||
    fail "the commit builds with NDK $NDK_VERSION; NDK_URL and NDK_SHA256 here are those of 30.0.16248370 (r30): pin the new one first"
[ -n "$NDK_SHA256" ] ||
    fail "NDK_SHA256 is empty: the NDK has not been fetched and pinned yet (the header says how; the download waits for the maintainer)"

version=$(sed -n 's/^ *versionName = "\(.*\)"$/\1/p' <<<"$gradle_text")
code=$(sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' <<<"$gradle_text")
advanced_version=$(sed -n 's/^ *if (advanced) { versionCode = [0-9]*; versionName = "\(.*\)" }$/\1/p' <<<"$gradle_text")
advanced_code=$(sed -n 's/^ *if (advanced) { versionCode = \([0-9]*\); versionName = ".*" }$/\1/p' <<<"$gradle_text")
[ -n "$version" ] && [ -n "$code" ] && [ -n "$advanced_version" ] && [ -n "$advanced_code" ] ||
    fail "could not read the editions' versionName and versionCode from the commit"

command -v docker >/dev/null || fail "docker is not installed"
docker image inspect "$IMAGE" >/dev/null 2>&1 ||
    fail "$IMAGE is not on this computer; pulling it is a download that waits for the maintainer's word"

OUT=${OUT:-$ROOT/build/fdroid-image/$COMMIT}
mkdir -p "$OUT"
[ -z "$(ls -A "$OUT")" ] || fail "$OUT is not empty"
OUT="$(cd "$OUT" && pwd)"
if [ -n "$CACHE" ]; then
    mkdir -p "$CACHE"
    CACHE="$(cd "$CACHE" && pwd)"
fi

WORK="$(mktemp -d)"
NAME="datapavan-fdroid-image-$$"
cleanup() {
    docker rm -f "$NAME" >/dev/null 2>&1 || true
    rm -rf "$WORK"
}
trap cleanup EXIT

# The commit's source and nothing else of this computer: a clone of the repository at the commit (as scripts/reproducible.sh
# makes), mounted read-only; the container clones it again into a folder of its own.
git clone -q --no-local "$ROOT" "$WORK/source" || fail "could not clone the repository"
git -C "$WORK/source" checkout -q "$COMMIT" || fail "$COMMIT is on no branch or tag of this repository"

# The recipes: the repository's, with the commit and version set; Advanced's from the same, as ADR 0045 asks.
recipe=$ROOT/docs/fdroid/org.visadahyu.datapavan.yml
mkdir -p "$WORK/metadata"
python3 -I - "$recipe" "$WORK/metadata" "$COMMIT" "$version" "$code" "$advanced_version" "$advanced_code" "$NDK_VERSION" <<'PY'
import re
import sys

recipe, out, commit, version, code, adv_version, adv_code, ndk = sys.argv[1:]
lines = open(recipe, encoding="utf-8").read().splitlines()
start = lines.index("Builds:")
end = next(i for i in range(start + 1, len(lines)) if lines[i] and not lines[i].startswith(" "))
head, build, tail = lines[:start], lines[start + 1:end], lines[end:]
# One build item: the recipe's 0.1.2 build, set to this commit. F-Droid's comparison with a published APK (Binaries
# and the item's binary line) cannot be made before the release, and the repository is the container's clone of the commit.
head = [re.sub(r"^Repo: .*", "Repo: /work/repo", l) for l in head if not l.startswith("Binaries:")]
build = [l for l in build if not l.strip().startswith("binary:")]
tail = [l for l in tail if not l.startswith(("AllowedAPKSigningKeys:", "AutoUpdateMode:", "UpdateCheckMode:", "CurrentVersion"))]


def item(version, code, extra_after_gradle=(), extra_prebuild=()):
    result = []
    for l in build:
        l = re.sub(r"(versionName:) .*", rf"\1 {version}", l)
        l = re.sub(r"(versionCode:) .*", rf"\1 {code}", l)
        l = re.sub(r"(commit:) .*", rf"\1 {commit}", l)
        l = re.sub(r"(ndk:) .*", rf"\1 {ndk}", l)
        result.append(l)
        if l.strip() == "- yes" and extra_after_gradle:
            result.extend(extra_after_gradle)
        if l.strip() == "prebuild:":
            result.extend(extra_prebuild)
    return result


def write(name, auto_name, items):
    body = [("AutoName: " + auto_name) if l.startswith("AutoName:") else l for l in head] + ["Builds:"] + items + tail
    open(f"{out}/{name}.yml", "w", encoding="utf-8").write("\n".join(body) + "\n")


write("org.visadahyu.datapavan", "Datapavan", item(version, code))
# Advanced builds in android/app/build-advanced with a task history of its own (android/app/build.gradle.kts): its
# property, the project cache directory (which Gradle reads from gradle.properties), and where its APK is.
write(
    "org.visadahyu.datapavan.advanced", "Datapavan Advanced",
    item(
        adv_version, adv_code,
        extra_after_gradle=["    gradleprops:", "      - datapavan.edition=advanced",
                            "    output: build-advanced/outputs/apk/release/app-release-unsigned.apk"],
        extra_prebuild=["      - echo org.gradle.projectcachedir=.gradle-advanced >> ../gradle.properties"],
    ),
)
PY

cat >"$WORK/config.yml" <<EOF
sdk_path: /opt/android-sdk
ndk_paths:
  "$NDK_VERSION": /opt/android-sdk/ndk/$NDK_VERSION
build_server_always: false
EOF

mounts=(
    -v "$WORK/source:/in/source:ro"
    -v "$WORK/metadata:/in/metadata:ro"
    -v "$WORK/config.yml:/in/config.yml:ro"
    -v "$ROOT/scripts/fdroid-image-inner.sh:/in/inner.sh:ro"
    -v "$OUT:/out"
)
[ -z "$CACHE" ] || mounts+=(-v "$CACHE:/ndk-cache")

echo "== Building $COMMIT in $IMAGE (nothing of this computer's toolchains mounted)"
docker run --name "$NAME" --user root "${mounts[@]}" \
    -e HOST_OWNER="$(id -u):$(id -g)" -e COMMIT="$COMMIT" -e NDK_URL="$NDK_URL" -e NDK_SHA256="$NDK_SHA256" -e NDK_VERSION="$NDK_VERSION" \
    -e VERSION="$version" -e ADVANCED_VERSION="$advanced_version" -e CODE="$code" -e ADVANCED_CODE="$advanced_code" \
    "$IMAGE" bash /in/inner.sh

[ -s "$OUT/SHA256SUMS" ] || fail "the container left no SHA256SUMS"
cat "$OUT/SHA256SUMS"

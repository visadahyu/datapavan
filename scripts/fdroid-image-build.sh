#!/usr/bin/env bash
# Builds both editions' unsigned release APKs of a commit in F-Droid's build-server image, as docs/CHANNELS.md's
# "How to repeat it" does, for the third builder of the hash check before signing (ADR 0043, decision 1; ADR 0039,
# gate 2): CI's, scripts/reproducible.sh's on the development computer, and this. It runs on the development
# computer's Docker, as root in the container, on that computer's daemon and kernel: it is independent of the
# development computer's toolchains, not of the computer itself, and CI is the one builder that does not run here. It
# mounts none of this computer's toolchains: the container gets the commit's source as a clone of the repository
# (read-only), the commit's own inner script (read-only), each edition's own recipe from the commit, and a folder for
# its results. The Android NDK, the one native toolchain the recipe asks the build server for, is the release's zip
# from Google, checked against NDK_SHA256 below before a byte of it is unpacked: the container fetches it itself, or
# takes a copy already fetched and checked (--ndk-zip, mounted read-only), which is the zip and nothing unpacked from
# this computer. Everything else, as in F-Droid's build, the container fetches fresh: the Rust toolchain (rustup, from
# F-Droid's source library), cargo-ndk, the organisation table's data repository (the submodule data/asn-table, from
# GitHub, at the commit's pin, for Advanced), Gradle's distribution and every library, each checked as the build checks
# them (rust-toolchain.toml, the Gradle wrapper's and verification-metadata.xml's hashes, data/dbip-asn/SOURCE's).
#
#   scripts/fdroid-image-build.sh COMMIT [--out DIRECTORY] [--ndk-zip FILE | --ndk-cache DIRECTORY] [--fdroidserver DIRECTORY]
#                                        [--recipes COMMIT]
#   scripts/fdroid-image-build.sh --ndk-hashes FILE
#
#   --out DIRECTORY        where the APKs, SHA256SUMS, BUILDINFO and the recipes as built go (a missing or empty
#                          directory; default build/fdroid-image/<commit>)
#   --ndk-zip FILE         android-ndk-r30-linux.zip as fetched from NDK_URL: checked against NDK_SHA256 here and again in
#                          the container before it is unpacked, mounted read-only; nothing is fetched for the NDK
#   --ndk-cache DIRECTORY  a new, empty directory that only this container mounts: the NDK's zip is fetched into it once,
#                          kept there after its check, and the next run uses it (checked again) instead of fetching 704 MB
#   --fdroidserver DIRECTORY
#                          a clone of fdroidserver at FDROIDSERVER_COMMIT (below), mounted read-only; without it each
#                          container clones FDROIDSERVER_URL and checks out that commit
#   --recipes COMMIT       takes the two editions' recipes (docs/fdroid) from this commit in place of the one built: the source, its
#                          inner script and everything compiled stay COMMIT's. F-Droid keeps its recipes in a repository of its
#                          own, so a recipe repaired after a tag builds the tag there as here. BUILDINFO says which commit's they are.
#                          Made for v0.2.2, whose own recipes did not yet have two files of the tests' data deleted, at which
#                          F-Droid's scanner stops (scripts/fdroid-scan.py holds the recipes to it since)
#   --ndk-hashes FILE      prints the SHA-1 and SHA-256 of a downloaded NDK zip, for pinning (below); it runs no container
#
# Without --ndk-zip or --ndk-cache the container fetches the NDK from NDK_URL on every run and checks it the same way.
#
# DOWNLOADS. The image is never pulled by this script (a newer image is a download that waits for the maintainer);
# it stops if the image is not on this computer. It is used by digest (IMAGE), never by its mutable tag, and checked
# with docker image inspect before each run: the digest is the one `docker image inspect` gave on 2026-12-02 for the
# local registry.gitlab.com/fdroid/fdroidserver:buildserver (image created 2026-10-21), learned offline, not checked
# against the registry. A newer image is pinned the same way, in a commit. Fetching the NDK is a download of about
# 704 MB from dl.google.com, which waits for the maintainer's word every time it is first done on a computer; the
# script asks nothing and fetches only in a run of the build itself. The image holds F-Droid's build server, not
# fdroidserver itself (found on 2026-11-30: no `fdroid` in it): fdroidserver is F-Droid's own tool, fetched at
# FDROIDSERVER_COMMIT, a pinned commit, as docs/CHANNELS.md's "How to repeat it" clones it; its first fetch on a
# computer waits for the maintainer's word as the NDK's does. Its Python libraries are the image's. F-Droid's rustup
# source library (srclibs/rustup.yml) is fetched from fdroiddata's master in each run, not pinned; BUILDINFO records
# its SHA-256.
#
# Each edition builds in a container of its own, as F-Droid builds each app in a fresh build server: in a build with
# sudo lines, `fdroid build --on-server` locks the build server down afterwards (it removes sudo), so a second build in
# the same container could not run its own.
#
# PINNING THE NDK. NDK_SHA256 holds the SHA-256 of android-ndk-r30-linux.zip. It was pinned on 2026-11-30 from a zip
# fetched from NDK_URL whose SHA-1 (--ndk-hashes) matched the one in Google's own index,
# https://dl.google.com/android/repository/repository2-3.xml (the <remotePackage path="ndk;30.0.16248370"> entry's
# linux archive, <checksum type="sha1">5107f898313790e449e87eee2183d9a20602dee9</checksum>). A new NDK revision
# (ndkVersion in android/app/build.gradle.kts) stops the script until NDK_URL and NDK_SHA256 are those of the new one,
# pinned the same way: fetch the zip into an empty directory (curl -fLO "$NDK_URL"), compare its SHA-1 with the index,
# and write its SHA-256 here in a commit.
#
# What the image's build makes: each edition from its own recipe as the commit holds it (docs/fdroid/
# org.visadahyu.datapavan.yml for Basic, org.visadahyu.datapavan.advanced.yml for Advanced; ADR 0045: F-Droid gets a
# recipe per edition), its newest build item set to this commit, version and NDK, without the lines that compare with a
# published APK. The files come out as datapavan-<edition>-<version>-unsigned.apk, with SHA256SUMS in sha256sum's
# format for scripts/compare-hashes.py, BUILDINFO naming the run's inputs (the commit, the image's digest and ID,
# fdroidserver's commit, the NDK's zip, the srclib's SHA-256, each recipe's SHA-256), and the recipes as built.
#
# RUN on 2026-11-30, before the rebase onto 6004490f, at 130bd39, a commit that was never published and is on no
# branch now (to run again on the release commit). That version of this script made Advanced's recipe from Basic's
# (gradleprops, the project cache directory in gradle.properties, the output), the form Advanced's own recipe now
# has. Image created 2026-10-21, the pinned NDK's zip with --ndk-zip, fdroidserver at the pin: Basic
# 89630df8c89b2acdf5dd7b0ef3f318b9ab5229f0eeffa0c2f18743a37c2448b5 and Advanced
# 3878f09cda55405e9d2f05517ae4c07759432950ead7563ea870bac5abad22ad, the same as scripts/reproducible.sh's two builds
# and scripts/release-build.sh's in a clean clone with the submodule (scripts/compare-hashes.py: MATCH); the scanner
# passed the table (scanignore) and removed the fuzzing seeds and the test DEX file (scandelete).
#
# RUN on 2026-12-03 at 6d82226c (main 703e9aca with the recipes' scandelete of scripts/vendor; the same app code). The
# run at 703e9aca itself had stopped at F-Droid's scanner: a package.json without a lock file in scripts/vendor. Image
# created 2026-10-21 by the pinned digest, the pinned NDK's zip with --ndk-cache (fetched once, its SHA-256 checked),
# fdroidserver at the pin with --fdroidserver: Basic 22941690aa8328551460565b9e0a3dc3d6a762ddf34ee1cf92328e5cf2c06f6d and
# Advanced 9cb52c7962c5d7548f7d6e5afa6f504f758cae0da51900e9ac8625273e813bb7, the same as this computer's own Gradle
# release builds of 703e9aca (Basic's :app:assembleRelease, Advanced's with -Pdatapavan.edition=advanced).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# registry.gitlab.com/fdroid/fdroidserver:buildserver as this computer holds it (the header says how it was learned).
IMAGE=registry.gitlab.com/fdroid/fdroidserver@sha256:1ea8bef1820bff06c2974e31b4fc4c79c364cd24231b86e71fa4b926797e0dac
NDK_URL=https://dl.google.com/android/repository/android-ndk-r30-linux.zip
# fdroidserver's master on 2026-11-30, as F-Droid's build servers run it: the last release (2.4.6) has no
# `fdroid fetch_srclibs`, which the build server's procedure (docs/CHANNELS.md, "How to repeat it") runs first.
FDROIDSERVER_URL=https://gitlab.com/fdroid/fdroidserver.git
FDROIDSERVER_COMMIT=fa7b54e637963337877cd31645d364a467f490f7
NDK_SHA256=753611f410d002cfcd3f3dc2ef49aad532089d3180b436c060a90bf0fcb64df2

if [ "${1:-}" = --ndk-hashes ]; then
    zip=${2:?usage: scripts/fdroid-image-build.sh --ndk-hashes FILE}
    echo "sha1   $(sha1sum "$zip" | cut -d' ' -f1)   (compare with repository2-3.xml's checksum for ndk;30.0.16248370, linux)"
    echo "sha256 $(sha256sum "$zip" | cut -d' ' -f1)   (the value for NDK_SHA256)"
    exit 0
fi

fail() { echo "FDROID IMAGE BUILD FAILED: $*" >&2; exit 1; }

COMMIT_ARG=${1:-}
[ -n "$COMMIT_ARG" ] || fail "usage: scripts/fdroid-image-build.sh COMMIT [--out DIRECTORY] [--ndk-zip FILE | --ndk-cache DIRECTORY]"
shift
OUT=""
CACHE=""
NDK_ZIP=""
FDROIDSERVER=""
RECIPES=""
while [ $# -gt 0 ]; do
    case $1 in
        --fdroidserver) FDROIDSERVER=${2:?--fdroidserver needs a directory}; shift 2 ;;
        --out) OUT=${2:?--out needs a directory}; shift 2 ;;
        --ndk-cache) CACHE=${2:?--ndk-cache needs a directory}; shift 2 ;;
        --recipes) RECIPES=${2:?--recipes needs a commit}; shift 2 ;;
        --ndk-zip) NDK_ZIP=${2:?--ndk-zip needs a file}; shift 2 ;;
        *) fail "unknown argument $1" ;;
    esac
done
[ -z "$CACHE" ] || [ -z "$NDK_ZIP" ] || fail "--ndk-zip and --ndk-cache are two ways to the same zip: give one"
if [ -n "$NDK_ZIP" ]; then
    [ -f "$NDK_ZIP" ] || fail "$NDK_ZIP is not a file"
    NDK_ZIP="$(cd "$(dirname "$NDK_ZIP")" && pwd)/$(basename "$NDK_ZIP")"
    echo "$NDK_SHA256  $NDK_ZIP" | sha256sum -c --status - || fail "$NDK_ZIP is not the pinned NDK (NDK_SHA256)"
fi
if [ -n "$FDROIDSERVER" ]; then
    FDROIDSERVER="$(cd "$FDROIDSERVER" && pwd)" || fail "$FDROIDSERVER is not a directory"
    [ "$(git -C "$FDROIDSERVER" rev-parse HEAD 2>/dev/null)" = "$FDROIDSERVER_COMMIT" ] &&
        [ -z "$(git -C "$FDROIDSERVER" status --porcelain --untracked-files=no)" ] ||
        fail "$FDROIDSERVER is not a clean checkout of fdroidserver at $FDROIDSERVER_COMMIT"
fi

COMMIT="$(git -C "$ROOT" rev-parse --verify "$COMMIT_ARG^{commit}")"
RECIPES="$(git -C "$ROOT" rev-parse --verify "${RECIPES:-$COMMIT}^{commit}")"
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
image_digests=$(docker image inspect --format '{{join .RepoDigests " "}}' "$IMAGE")
case " $image_digests " in
    *" $IMAGE "*) ;;
    *) fail "the image found for $IMAGE has the digests $image_digests, not the pinned one" ;;
esac
image_id=$(docker image inspect --format '{{.Id}}' "$IMAGE")
image_created=$(docker image inspect --format '{{.Created}}' "$IMAGE")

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

# The inner script, from the commit itself, and the recipes, from it or from --recipes' commit: each edition's own recipe, its
# newest build item set to this commit and version.
inner="$WORK/source/scripts/fdroid-image-inner.sh"
[ -f "$inner" ] || fail "the commit has no scripts/fdroid-image-inner.sh"
for app in org.visadahyu.datapavan org.visadahyu.datapavan.advanced; do
    mkdir -p "$WORK/recipes"
    git -C "$ROOT" show "$RECIPES:docs/fdroid/$app.yml" >"$WORK/recipes/$app.yml" || fail "$RECIPES has no docs/fdroid/$app.yml"
done
mkdir -p "$WORK/metadata"
python3 -I - "$WORK/recipes" "$WORK/metadata" "$COMMIT" "$NDK_VERSION" \
    org.visadahyu.datapavan "$version" "$code" org.visadahyu.datapavan.advanced "$advanced_version" "$advanced_code" <<'PY'
import re
import sys

source, out, commit, ndk = sys.argv[1:5]
editions = sys.argv[5:]
for app, version, code in zip(editions[0::3], editions[1::3], editions[2::3]):
    lines = open(f"{source}/{app}.yml", encoding="utf-8").read().splitlines()
    start = lines.index("Builds:")
    end = next(i for i in range(start + 1, len(lines)) if lines[i] and not lines[i].startswith(" "))
    head, builds, tail = lines[:start], lines[start + 1:end], lines[end:]
    # The newest build item, set to this commit. F-Droid's comparison with a published APK (Binaries and the item's
    # binary line) cannot be made before the release, and the repository is the container's clone of the commit.
    items = [i for i, l in enumerate(builds) if l.startswith("  - ")]
    if not items:
        sys.exit(f"{app}.yml has no build item")
    build = [l for l in builds[items[-1]:] if l.strip()]
    head = [re.sub(r"^Repo: .*", "Repo: /work/repo", l) for l in head if not l.startswith("Binaries:")]
    tail = [l for l in tail if not l.startswith(("AllowedAPKSigningKeys:", "AutoUpdateMode:", "UpdateCheckMode:", "CurrentVersion"))]
    item = []
    for l in build:
        if l.strip().startswith("binary:"):
            continue
        l = re.sub(r"(versionName:) .*", rf"\1 {version}", l)
        l = re.sub(r"(versionCode:) .*", rf"\1 {code}", l)
        l = re.sub(r"(commit:) .*", rf"\1 {commit}", l)
        l = re.sub(r"(ndk:) .*", rf"\1 {ndk}", l)
        item.append(l)
    open(f"{out}/{app}.yml", "w", encoding="utf-8").write("\n".join(head + ["Builds:"] + item + [""] + tail) + "\n")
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
    -v "$inner:/in/inner.sh:ro"
    -v "$OUT:/out"
)
[ -z "$CACHE" ] || mounts+=(-v "$CACHE:/ndk-cache")
[ -z "$NDK_ZIP" ] || mounts+=(-v "$NDK_ZIP:/in/ndk.zip:ro")
[ -z "$FDROIDSERVER" ] || mounts+=(-v "$FDROIDSERVER:/in/fdroidserver:ro")

# One container per edition (the header says why), each removed when it ends.
for edition in basic:org.visadahyu.datapavan:"$code":"$version" advanced:org.visadahyu.datapavan.advanced:"$advanced_code":"$advanced_version"; do
    IFS=: read -r name app app_code app_version <<<"$edition"
    echo "== Building $COMMIT's $name edition in $IMAGE, on this computer's Docker (none of its toolchains mounted)"
    docker run --rm --name "$NAME" --user root "${mounts[@]}" \
        -e HOST_OWNER="$(id -u):$(id -g)" -e COMMIT="$COMMIT" -e NDK_URL="$NDK_URL" -e NDK_SHA256="$NDK_SHA256" \
        -e NDK_VERSION="$NDK_VERSION" -e FDROIDSERVER_URL="$FDROIDSERVER_URL" -e FDROIDSERVER_COMMIT="$FDROIDSERVER_COMMIT" \
        -e APP="$app" -e APP_CODE="$app_code" -e APK_NAME="datapavan-$name-$app_version-unsigned.apk" -e INPUTS=".inputs-$name" \
        "$IMAGE" bash /in/inner.sh
    [ -s "$OUT/datapavan-$name-$app_version-unsigned.apk" ] || fail "the $name container left no APK"
done

# What the run took, beside its results: the inner script writes a file of inputs for each edition.
mkdir "$OUT/metadata"
cp "$WORK/metadata/"*.yml "$OUT/metadata/"
{
    echo "commit $COMMIT"
    echo "image $IMAGE"
    echo "image-id $image_id"
    echo "image-created $image_created"
    echo "fdroidserver $FDROIDSERVER_URL $FDROIDSERVER_COMMIT"
    echo "ndk $NDK_VERSION $NDK_URL sha256 $NDK_SHA256"
    echo "recipes-from $RECIPES"
    for app in org.visadahyu.datapavan org.visadahyu.datapavan.advanced; do
        echo "recipe $app sha256 $(sha256sum "$OUT/metadata/$app.yml" | cut -d' ' -f1)"
    done
    for name in basic advanced; do
        if [ -f "$OUT/.inputs-$name" ]; then
            sed "s/^/$name /" "$OUT/.inputs-$name"
        else
            echo "$name (the commit's inner script records no inputs)"
        fi
        rm -f "$OUT/.inputs-$name"
    done
} >"$OUT/BUILDINFO"
cat "$OUT/BUILDINFO"
(cd "$OUT" && sha256sum -- datapavan-*-unsigned.apk >SHA256SUMS && cat SHA256SUMS)

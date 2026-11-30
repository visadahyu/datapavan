#!/usr/bin/env bash
# The half of scripts/fdroid-image-build.sh that runs inside F-Droid's build-server image. Not run by hand: the
# outer script mounts it read-only with the commit's source (/in/source, a clone), the two recipes (/in/metadata),
# fdroid's config (/in/config.yml) and the results folder (/out), and gives it the environment below. It fetches the
# NDK and checks it against NDK_SHA256 before it unpacks it, then builds each edition with `fdroid build --on-server`
# and copies each unsigned APK to /out with a SHA256SUMS in sha256sum's format.
#
# Environment: COMMIT, NDK_URL, NDK_SHA256, NDK_VERSION, VERSION, CODE, ADVANCED_VERSION, ADVANCED_CODE.
set -euo pipefail

: "${COMMIT:?}" "${NDK_URL:?}" "${NDK_SHA256:?}" "${NDK_VERSION:?}" "${VERSION:?}" "${CODE:?}" "${ADVANCED_VERSION:?}" "${ADVANCED_CODE:?}"
SDK=${ANDROID_HOME:-/opt/android-sdk}
SUDO=""
[ "$(id -u)" = 0 ] || SUDO=sudo

# 1. The NDK: from the cache folder if it holds the zip and the zip still matches, else fetched; never unpacked unchecked.
zip=/ndk-cache/android-ndk.zip
[ -d /ndk-cache ] || zip=/tmp/android-ndk.zip
if [ -f "$zip" ] && echo "$NDK_SHA256  $zip" | sha256sum -c --status -; then
    echo "== NDK: the cached zip matches the pinned SHA-256"
else
    rm -f "$zip"
    echo "== NDK: fetching $NDK_URL"
    curl -fL --retry 5 --retry-all-errors --retry-delay 10 -o "$zip" "$NDK_URL"
    echo "$NDK_SHA256  $zip" | sha256sum -c - || { rm -f "$zip"; echo "the NDK's zip is not the pinned one: stopped" >&2; exit 1; }
fi
$SUDO mkdir -p "$SDK/ndk"
rm -rf /tmp/ndk-unpack
mkdir /tmp/ndk-unpack
unzip -q "$zip" -d /tmp/ndk-unpack
unpacked=$(find /tmp/ndk-unpack -mindepth 1 -maxdepth 1 -type d)
[ "$(printf '%s\n' "$unpacked" | wc -l)" = 1 ] || { echo "the NDK's zip holds more than one folder" >&2; exit 1; }
grep -qx "Pkg.Revision = $NDK_VERSION" "$unpacked/source.properties" ||
    { echo "the NDK's source.properties is not revision $NDK_VERSION" >&2; exit 1; }
$SUDO rm -rf "$SDK/ndk/$NDK_VERSION"
$SUDO mv "$unpacked" "$SDK/ndk/$NDK_VERSION"

# 2. The commit's source, from the clone, in the place the recipes name.
mkdir -p /work
git config --global --add safe.directory '*'
git clone -q --no-local /in/source /work/repo
git -C /work/repo checkout -q "$COMMIT"
[ "$(git -C /work/repo rev-parse HEAD)" = "$COMMIT" ] || { echo "the clone's checkout is not $COMMIT" >&2; exit 1; }

# 3. fdroid's working folder: the recipes, the config, and F-Droid's rustup source library, which is fetched here, from
# F-Droid's own metadata repository (its hash is printed so that a run's input is on record).
mkdir -p /work/fdroid/metadata /work/fdroid/srclibs
cp /in/metadata/*.yml /work/fdroid/metadata/
cp /in/config.yml /work/fdroid/config.yml
chmod 600 /work/fdroid/config.yml
curl -fL --retry 5 --retry-all-errors -o /work/fdroid/srclibs/rustup.yml \
    https://gitlab.com/fdroid/fdroiddata/-/raw/master/srclibs/rustup.yml
echo "== srclibs/rustup.yml sha256 $(sha256sum /work/fdroid/srclibs/rustup.yml | cut -d' ' -f1)"

# 4. Each edition on its own, as F-Droid builds each.
cd /work/fdroid
for app in org.visadahyu.datapavan:"$CODE" org.visadahyu.datapavan.advanced:"$ADVANCED_CODE"; do
    echo "== fdroid build $app"
    fdroid fetch_srclibs "$app"
    fdroid build --on-server --no-tarball "$app"
done

# 5. The unsigned APKs, under the release's names.
basic=$(ls unsigned/org.visadahyu.datapavan_*.apk)
advanced=$(ls unsigned/org.visadahyu.datapavan.advanced_*.apk)
cp "$basic" "/out/datapavan-basic-$VERSION-unsigned.apk"
cp "$advanced" "/out/datapavan-advanced-$ADVANCED_VERSION-unsigned.apk"
(cd /out && sha256sum -- datapavan-*-unsigned.apk >SHA256SUMS)
# The results belong to whoever ran the outer script, not to the container's root.
[ -z "${HOST_OWNER:-}" ] || chown -R "$HOST_OWNER" /out

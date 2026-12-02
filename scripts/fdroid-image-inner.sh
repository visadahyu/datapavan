#!/usr/bin/env bash
# The half of scripts/fdroid-image-build.sh that runs inside F-Droid's build-server image. Not run by hand: the
# outer script mounts it read-only, as the commit holds it, with the commit's source (/in/source, a clone), the two
# recipes made from the commit's own (/in/metadata),
# fdroid's config (/in/config.yml), the results folder (/out) and, if given, the NDK's zip (/in/ndk.zip, read-only), and
# gives it the environment below. It takes the NDK's zip from /in/ndk.zip, the cache folder or NDK_URL and checks it
# against NDK_SHA256 before it unpacks it, takes fdroidserver from /in/fdroidserver (read-only, if given) or clones it,
# at FDROIDSERVER_COMMIT either way, then builds one edition (APP at APP_CODE) with `fdroid build --on-server` and
# copies its unsigned APK to /out/APK_NAME. It writes the inputs it fetched or found (the srclib's SHA-256,
# fdroidserver's commit, the image's Python) to /out/INPUTS, which the outer script puts into BUILDINFO. The outer
# script runs one container per edition.
#
# Environment: COMMIT, NDK_URL, NDK_SHA256, NDK_VERSION, FDROIDSERVER_URL, FDROIDSERVER_COMMIT, APP, APP_CODE, APK_NAME,
# and INPUTS (a file name in /out; optional).
set -euo pipefail

: "${COMMIT:?}" "${NDK_URL:?}" "${NDK_SHA256:?}" "${NDK_VERSION:?}" "${FDROIDSERVER_URL:?}" "${FDROIDSERVER_COMMIT:?}"
: "${APP:?}" "${APP_CODE:?}" "${APK_NAME:?}"
SDK=${ANDROID_HOME:-/opt/android-sdk}
SUDO=""
[ "$(id -u)" = 0 ] || SUDO=sudo

# 1. The NDK: the zip mounted read-only if there is one (it must match; nothing is fetched then), else from the cache
# folder if it holds the zip and the zip still matches, else fetched; never unpacked unchecked.
zip=/ndk-cache/android-ndk.zip
[ -d /ndk-cache ] || zip=/tmp/android-ndk.zip
if [ -f /in/ndk.zip ]; then
    zip=/in/ndk.zip
    echo "$NDK_SHA256  $zip" | sha256sum -c - || { echo "the mounted NDK zip is not the pinned one: stopped" >&2; exit 1; }
elif [ -f "$zip" ] && echo "$NDK_SHA256  $zip" | sha256sum -c --status -; then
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

# 3. fdroidserver, F-Droid's own tool, which the image does not carry: the mounted clone or a fresh one, at the pin.
if [ -d /in/fdroidserver ]; then
    git clone -q --no-local /in/fdroidserver /work/fdroidserver
else
    git clone -q "$FDROIDSERVER_URL" /work/fdroidserver
fi
git -C /work/fdroidserver checkout -q "$FDROIDSERVER_COMMIT"
[ "$(git -C /work/fdroidserver rev-parse HEAD)" = "$FDROIDSERVER_COMMIT" ] || { echo "fdroidserver is not at $FDROIDSERVER_COMMIT" >&2; exit 1; }
export PATH="/work/fdroidserver:$PATH"
echo "== fdroidserver $FDROIDSERVER_COMMIT"

# 4. fdroid's working folder: the recipes, the config, and F-Droid's rustup source library, which is fetched here, from
# F-Droid's own metadata repository (its hash is printed so that a run's input is on record).
mkdir -p /work/fdroid/metadata /work/fdroid/srclibs
cp /in/metadata/*.yml /work/fdroid/metadata/
cp /in/config.yml /work/fdroid/config.yml
chmod 600 /work/fdroid/config.yml
curl -fL --retry 5 --retry-all-errors -o /work/fdroid/srclibs/rustup.yml \
    https://gitlab.com/fdroid/fdroiddata/-/raw/master/srclibs/rustup.yml
echo "== srclibs/rustup.yml sha256 $(sha256sum /work/fdroid/srclibs/rustup.yml | cut -d' ' -f1)"
if [ -n "${INPUTS:-}" ]; then
    {
        echo "srclib srclibs/rustup.yml from fdroiddata master sha256 $(sha256sum /work/fdroid/srclibs/rustup.yml | cut -d' ' -f1)"
        echo "fdroidserver-checked-out $(git -C /work/fdroidserver rev-parse HEAD)"
        echo "python $(python3 --version 2>&1)"
    } >"/out/$INPUTS"
    [ -z "${HOST_OWNER:-}" ] || chown "$HOST_OWNER" "/out/$INPUTS"
fi

# 5. The one edition, as F-Droid builds each.
cd /work/fdroid
echo "== fdroid build $APP:$APP_CODE"
fdroid fetch_srclibs "$APP:$APP_CODE"
fdroid build --on-server --no-tarball "$APP:$APP_CODE"

# 6. Its unsigned APK, under the release's name.
cp "unsigned/${APP}_$APP_CODE.apk" "/out/$APK_NAME"
# The result belongs to whoever ran the outer script, not to the container's root.
[ -z "${HOST_OWNER:-}" ] || chown "$HOST_OWNER" "/out/$APK_NAME"

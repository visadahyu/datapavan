#!/usr/bin/env bash
# Gathers what a release carries to the offline system (docs/RELEASE.md, "Every release"), from a clean commit that
# is on origin/main. It needs no key and signs nothing. From 0.2.0 one tag holds both editions, from one commit, with
# one notes file (ADR 0049, decision 6), so a release prepares, in DIRECTORY, the three folders that stick A carries
# to the offline system's boots, each with its SHA256SUMS:
#
#   to-sign/            Datapavan Basic's unsigned APK, the data pack's payload and notes.txt, for Basic's boot, which
#                       also signs the notes once Advanced's boot has filled in its block
#   to-sign-advanced/   Datapavan Advanced's unsigned APK, for Advanced's boot, with only Advanced's medium attached
#   to-sign-play/       Basic's Google Play bundle, for the upload key in Basic's boot (ADR 0031)
#
# The APKs and the bundle are kept only once two builds of each from clean checkouts agree (scripts/reproducible.sh),
# the bundle by the method of the closed test's bundle of 2026-11-29, and each kept file has the hash that CI's release
# job gave the same file name in its run on the release tag (ADR 0043, decision 1): the tag v<version> is pushed before
# signing, names this commit, and its run's SHA256SUMS is the second argument. A kept file that differs from CI's, or
# that CI's file does not list, is removed and the run fails. reproducible.sh's own SHA256SUMS is kept beside the
# folders as SHA256SUMS.local, and CI's as SHA256SUMS.ci, for scripts/compare-hashes.py --release with the F-Droid
# image's (docs/RELEASE.md, step 5). The notes keep @@BASIC_APK_SHA256@@,
# @@BASIC_FINGERPRINT@@, @@ADVANCED_APK_SHA256@@ and @@ADVANCED_FINGERPRINT@@ for the offline boots to fill in, since
# a signed APK's hash exists only there. After a rotation (ADR 0049, decision 3) the offline step adds the block's
# "Rotated from:" line.
#
# Basic and Advanced share one version line (ADR 0045), and the Play bundle carries the same version. Advanced has no
# store texts in fastlane/ for 0.2.0 (the place is decided with its F-Droid recipe, which is filed from 2027-01-28,
# docs/CHANNELS.md): its changelog is docs/changelogs/advanced/<versionCode>.txt, which goes into the notes and the
# GitHub release only.
#
#   scripts/prepare-signing.sh DIRECTORY CI_SUMS             a release: both editions and the Play bundle; CI_SUMS is
#                                                            the SHA256SUMS of release-build.yml's run on the tag
#   scripts/prepare-signing.sh DIRECTORY EDITION [CI_SUMS]   a rehearsal of one edition, basic or advanced, without the
#                                                            bundle: to-sign/ with that edition's block alone, and its
#                                                            APK in its own folder; held to CI_SUMS when given
#
# DIRECTORY is missing or empty.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
usage="usage: scripts/prepare-signing.sh DIRECTORY CI_SUMS, or DIRECTORY basic|advanced [CI_SUMS]"
OUT=${1:?$usage}
ONLY="" CI_SUMS=""

fail() { echo "PREPARE FAILED: $*" >&2; exit 1; }

case ${2:-} in
    basic | advanced) ONLY=$2; CI_SUMS=${3:-}; editions=$ONLY ;;
    "") fail "a release needs the SHA256SUMS of CI's run on its tag ($usage)" ;;
    *) [ $# -eq 2 ] || fail "$usage"; CI_SUMS=$2; editions="basic advanced" ;;
esac
if [ -n "$CI_SUMS" ]; then
    [ -f "$CI_SUMS" ] || fail "no file $CI_SUMS"
    CI_SUMS="$(cd "$(dirname "$CI_SUMS")" && pwd)/$(basename "$CI_SUMS")"
fi
name_of() { case $1 in basic) echo "Datapavan Basic" ;; advanced) echo "Datapavan Advanced" ;; esac; }

[ -z "$(git -C "$ROOT" status --porcelain)" ] || fail "the working tree is not clean"
# No string still waits for its translations ("Every release", step 2): strings added in English only sit in
# strings_untranslated.xml, where lint lets them pass, so no build gate can hold this before the translations land
# without failing CI's release builds meanwhile; the release itself is held here.
modules="app shared"
[ "$editions" = basic ] || modules="$modules network"
for module in $modules; do
    waiting="$ROOT/android/$module/src/main/res/values/strings_untranslated.xml"
    [ ! -f "$waiting" ] || ! grep -qE '<(string|plurals|string-array)[ >]' "$waiting" ||
        fail "android/$module still has strings waiting for their translations in strings_untranslated.xml"
done
commit=$(git -C "$ROOT" rev-parse HEAD)
git -C "$ROOT" merge-base --is-ancestor "$commit" origin/main || fail "$commit is not on origin/main"

gradle="$ROOT/android/app/build.gradle.kts"
version=$(sed -n 's/^ *versionName = "\(.*\)"$/\1/p' "$gradle")
basic_code=$(sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' "$gradle")
case $version in
    "" | *-*) fail "\"$version\" is not a release's version" ;;
esac
# From 0.3.0 each release pins the submit key of the public record (ADR 0062), or its own page could confirm nothing.
if [ "$(printf '%s\n' "$version" 0.3.0 | sort -V | head -1)" = 0.3.0 ]; then
    grep -qE 'PROJECT: .*SubmitKey\("[0-9a-f]{64}"' <(tr '\n' ' ' <"$ROOT/android/app/src/main/java/org/visadahyu/datapavan/audit/SubmitKeys.kt") ||
        fail "SubmitKeys.kt pins no submit key of the project's, which $version needs (docs/RELEASE.md, \"Once\", step 11)"
fi
# Advanced's and Play's versions are on lines of their own (app/build.gradle.kts), and must be Basic's.
edition_line() { sed -n "s/^ *if ($1) { versionCode = \\([0-9]*\\); versionName = \"\\(.*\\)\" }\$/\\1 \\2/p" "$gradle"; }
read -r advanced_code advanced_version <<<"$(edition_line advanced)" || true
[ -n "${advanced_code:-}" ] || fail "android/app/build.gradle.kts has no line with Advanced's version"
[ "$advanced_version" = "$version" ] ||
    fail "Advanced's versionName is \"$advanced_version\", Basic's \"$version\": the two share one version line"
if [ -z "$ONLY" ]; then
    read -r play_code play_version <<<"$(edition_line play)" || true
    [ -n "${play_code:-}" ] || fail "android/app/build.gradle.kts has no line with the Play edition's version"
    [ "$play_version" = "$version" ] ||
        fail "the Play edition's versionName is \"$play_version\", Basic's \"$version\": the bundle is released with the editions"
fi
# The app shows this date and counts its age from it (Release.kt), so it must be the changelog's.
date=$(sed -n 's/^ *buildConfigField("String", "RELEASE_DATE", "\\"\([0-9-]*\)\\"")$/\1/p' "$gradle")
grep -qxF "## [$version] - $date" "$ROOT/CHANGELOG.md" || fail "CHANGELOG.md has no \"## [$version] - $date\" for RELEASE_DATE \"$date\""
basic_changes="$ROOT/fastlane/metadata/android/en-US/changelogs/$basic_code.txt"
advanced_changes="$ROOT/docs/changelogs/advanced/$advanced_code.txt"
# The release's own statement in the notes (scripts/release-notes.sh): the preview and the gates of ADR 0039 it has not
# met, named. A release of both editions needs it; a rehearsal of one edition takes it where it exists.
statement="$ROOT/docs/changelogs/notes/$version.txt"
if [ ! -f "$statement" ]; then
    [ -n "$ONLY" ] || fail "no statement for the notes at ${statement#"$ROOT/"} (ADR 0039: a gate not met is named in the notes)"
    statement=""
fi
for edition in $editions; do
    changes=$basic_changes
    [ "$edition" = basic ] || changes=$advanced_changes
    [ -f "$changes" ] || fail "no changelog for $(name_of "$edition") at ${changes#"$ROOT/"}"
    [ "$(wc -m <"$changes")" -le 500 ] || fail "${changes#"$ROOT/"} is longer than a store's 500 characters"
done
# A release is signed from its tag's commit, whose run in CI made CI_SUMS (docs/RELEASE.md, step 5).
if [ -z "$ONLY" ]; then
    tagged=$(git -C "$ROOT" rev-parse -q --verify "refs/tags/v$version^{commit}") ||
        fail "no tag v$version here: the tag is pushed before signing, and CI's run on it gives CI_SUMS"
    [ "$tagged" = "$commit" ] || fail "the tag v$version names $tagged, not this commit $commit"
fi
sequence=$(sed -n 's/^sequence //p' "$ROOT/data/PACK")
[ -n "$sequence" ] || fail "data/PACK has no sequence"

mkdir -p "$OUT"
[ -z "$(ls -A "$OUT")" ] || fail "$OUT is not empty"
mkdir "$OUT/to-sign"
basic_apk="datapavan-basic-$version"
advanced_apk="datapavan-advanced-$version"
play_bundle="datapavan-basic-play-$version-unsigned.aab"
keep_basic="" keep_advanced="" keep_play=""
case " $editions " in *" basic "*) keep_basic="$OUT/to-sign/$basic_apk-unsigned.apk" ;; esac
case " $editions " in *" advanced "*) mkdir "$OUT/to-sign-advanced"; keep_advanced="$OUT/to-sign-advanced/$advanced_apk-unsigned.apk" ;; esac
[ -n "$ONLY" ] || { mkdir "$OUT/to-sign-play"; keep_play="$OUT/to-sign-play/$play_bundle"; }
# reproducible.sh builds both editions (and the bundle when asked) twice, keeps each where it is told, and writes the
# hashes under the release's file names (its fifth argument).
"$ROOT/scripts/reproducible.sh" "$commit" "$keep_basic" "$keep_advanced" "$keep_play" "$OUT/SHA256SUMS.local"
for kept in "$keep_basic" "$keep_advanced" "$keep_play"; do
    [ -z "$kept" ] || [ -f "$kept" ] || fail "no ${kept#"$OUT/"}"
done
# Each kept file must be the file CI built from the same commit, under the same name (ADR 0043, decision 1).
if [ -n "$CI_SUMS" ]; then
    cp "$CI_SUMS" "$OUT/SHA256SUMS.ci"
    differ=0
    for kept in "$keep_basic" "$keep_advanced" "$keep_play"; do
        [ -n "$kept" ] || continue
        name=$(basename "$kept")
        ci=$(awk -v n="$name" 'length($1) == 64 && $1 ~ /^[0-9a-f]+$/ && ($2 == n || $2 == "*" n) { print $1 }' "$OUT/SHA256SUMS.ci")
        here=$(sha256sum "$kept" | cut -d' ' -f1)
        if [ "$(printf '%s\n' "$ci" | grep -c .)" != 1 ] || [ "$ci" != "$here" ]; then
            echo "$name: built here $here, CI's ${ci:-(not listed)}" >&2
            differ=1
        fi
    done
    if [ "$differ" = 1 ]; then
        for kept in "$keep_basic" "$keep_advanced" "$keep_play"; do
            [ -z "$kept" ] || rm -f -- "$kept"
        done
        fail "a kept file is not CI's (above): every kept file was removed, and nothing here is to be signed"
    fi
    echo "== each kept file is the one CI's run listed under its name"
fi

(cd "$ROOT/android" && ./gradlew --quiet --no-daemon :app:dataPayload)
cp "$ROOT/android/app/build/datapack/data/bundled.payload" "$OUT/to-sign/datapavan-data-$sequence.payload"
pack_fingerprint=$(sha256sum "$OUT/to-sign/datapavan-data-$sequence.payload" | cut -d' ' -f1)

# One notes file for the editions of this run (ADR 0049, decision 6): one header, then one block for each edition
# (scripts/release-notes.sh, which the rotation rehearsal fills in as the offline boots do).
# shellcheck source=scripts/release-notes.sh
. "$ROOT/scripts/release-notes.sh"
if [ -n "$ONLY" ]; then title="$(name_of "$ONLY") $version"; else title="Datapavan Basic and Datapavan Advanced $version"; fi
release_notes "$title" "$commit" "$sequence" "$pack_fingerprint" "$version" "$editions" "$basic_changes" "$advanced_changes" \
    "$statement" >"$OUT/to-sign/notes.txt"

for folder in "$OUT"/to-sign*; do
    (cd "$folder" && sha256sum -- * >SHA256SUMS)
done
echo "== ready to sign, from $commit:"
(cd "$OUT" && ls -lR)

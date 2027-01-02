#!/usr/bin/env bash
# What CI must run for a commit: the rule, written once, that ci.yml's scope job applies (ADR 0043).
#
# Every changed path needs one of three things:
#   none      the repository checks only (scripts/check.sh data), which run on every push anyway: documents, the
#             website and its own scripts (SITE_SCRIPTS below);
#   build     also the build and its gates (scripts/check.sh rust and android);
#   emulator  also the emulator checks (scripts/emulator-shard.sh), which need the build's APKs.
# Beside these, the WireGuard checks (W7, part 3a, ADR 0035): the cargo lab against both reference implementations
# (scripts/check.sh wglab, in the build's engine part) and the emulator's wireguard shard. They run where a path they read
# differs from the nearest earlier commit whose run passed them both: a run in which the build and the wireguard
# shard passed, which happens only where the scope said they were needed, since the shard runs only then. The
# other shards prove the emulator checks without it. main moves by fast-forward only, so a weekly run carries them
# whatever changed (ci.yml's schedule), which also catches the runner's kernel moving without a commit.
#
# A commit is compared with the nearest earlier commit whose tree passed that work in CI, not with the
# push before it: a pushed commit whose run failed or was cancelled proves nothing, and a change after it
# is compared with what last passed. A commit needs the build unless its tree differs from a tree that
# passed the build only in paths that need none; it needs the emulator checks unless its tree differs
# from a tree that passed them only in paths that need no emulator. Paths are compared without rename
# detection, so a file moved out of the app counts as removed from it. Anything this rule does not name
# needs everything, and so does a change to the rule or to CI itself. A tree that holds a symbolic link or
# a submodule needs everything too: a path the rule lets off could then be read under another name. The one
# exception is the organisation table's data repository, pinned as the submodule data/asn-table (ADR 0036): its
# path is the only name it has, and a move of its pin needs the emulator checks. Every diff here asks git for
# submodules always (--ignore-submodules=none), so an "ignore" line in .gitmodules cannot hide a move of the pin, and
# scripts/check.sh data holds .gitmodules to each submodule's path and url alone.
#
#   scripts/ci-scope.sh tier <path>...   each path's tier
#   scripts/ci-scope.sh test             the rule against its table of paths, and the choice of the
#                                        earlier pass against a small repository built for the test
#
# The emulator checks run on Android 15 (CI's image of every push) and, in the versions lane, on the other versions of
# scripts/emulator-images.tsv: Android 10, 12 and 14 (ADR 0039, gate 3; BH1, unit 3; Android 17 left it on 2026-12-17,
# docs/ci-flakes.md says why). The versions lane runs on
# pushes to the branch main follows (VERSIONS_BRANCH, gate2) and to main itself, where a path the emulator checks read
# differs from the nearest earlier commit whose run passed every shard on every version, and in the weekly run and a
# run by hand, whatever changed. Every other branch's push runs Android 15 alone: four versions on every push would
# be some forty emulator jobs a push against the organisation's twenty at once, and would hold every other push behind
# them. main moves only to a commit whose run on VERSIONS_BRANCH passed, so every commit of main has passed every
# version, and so has every release tagged on it. The wireguard shard has a proof of its own on the other versions, as on
# Android 15 (wireguard-versions: the build and the wireguard shard passed on each of them), and runs there where a path
# the WireGuard checks read differs from the nearest commit that proved it: so a side branch's proof on Android 15 alone,
# or a failed or missing wireguard job on one other version, never lets a lane push off (BH1 unit 3's review, major 1).
#
#   scripts/ci-scope.sh decide           in the scope job: writes build=, emulator=, wireguard=, versions=,
#                                        wireguard-versions=, shards= (Android 15's shards, as JSON), matrix= (the
#                                        emulator job's matrix: each shard on each version it runs on, as JSON),
#                                        weekly=false and the commits reused to $GITHUB_OUTPUT (or prints them)
#   scripts/ci-scope.sh weekly           the same for the weekly run and a run by hand: every shard on every version
#   scripts/ci-scope.sh matrix <emulator> <wireguard> <versions> <wireguard-versions>
#                                        the matrix for those four answers (true or false), as JSON
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# The branch whose pushes run the versions lane, besides main: the one main follows.
VERSIONS_BRANCH=${VERSIONS_BRANCH:-gate2}

# The website's and the documents' own scripts, which only the repository checks (scripts/check.sh data, on every push) and a
# person at a terminal run: neither the build nor an emulator check reads one, so a page of the site does not wait for the
# emulators because the script that writes or checks it changed (the maintainer, 2026-12-23). Named one by one, never by a
# pattern: a new script needs everything until someone has looked at who reads it, and `test` below fails if anything else
# comes to read one of these. scripts/check.sh is not among them: the build runs it too.
SITE_SCRIPTS=(a11y-site a11y-site.sh check-site.py check-translations.py check-truth-test.py check-truth.py font-fallbacks.mjs
    genuine-page.py guide-labels.py guides.py indexnow.py lastmod.py site-images.sh)

site_script() {
    local name
    for name in "${SITE_SCRIPTS[@]}"; do
        case $1 in "scripts/$name" | "scripts/$name/"*) return 0 ;; esac
    done
    return 1
}

# Who else reads them, in the tree at $1: a "<script>: <reader>" line for each file that names one and is not known below.
# In scripts/check.sh only data_gates may: rust_gates, android_gates and the rest run in the build.
site_script_readers() {
    local name reader
    for name in "${SITE_SCRIPTS[@]}"; do
        while IFS= read -r reader; do
            [ -n "$reader" ] || continue
            ! site_script "$reader" || continue
            case "$name $reader" in
                *" scripts/ci-scope.sh" | *" scripts/build-site.sh") continue ;;
                # Comments that name the check a file is held to.
                "check-truth.py .github/workflows/ci.yml") continue ;;
                "check-translations.py android/app/src/main/res/values/strings_untranslated.xml") continue ;;
                # Comments that name the writer of the website's guides, whose words are the network part's; and another script,
                # whose name ends in this one's.
                "guides.py android/network/src/main/res/values"*"/strings.xml" | "guides.py android/network/src/"*/guides/Guide*.kt) continue ;;
                "guides.py scripts/battery-guides.py" | "guides.py android/network/src/main/java/"*/BatteryGuides.kt) continue ;;
                *" scripts/check.sh")
                    awk '/^data_gates\(\) \{/ { skip = 1 } !skip { print } /^}/ { skip = 0 }' "$1/scripts/check.sh" |
                        grep -qF "scripts/$name" || continue ;;
            esac
            echo "$name: $reader"
        done < <(git -C "$1" grep -l -F "$name" -- android core lab spikes scripts .github rust-toolchain.toml)
    done
}

# The tier of one path.
tier() {
    if site_script "$1"; then
        echo none
        return
    fi
    case $1 in
        # CI's definition and this rule: everything.
        .github/* | scripts/ci-scope.sh) echo emulator ;;
        # The site's builder: the build job reads Hugo's version and hash from it (scripts/ci-fetch.sh), and nothing else.
        scripts/build-site.sh) echo build ;;
        # What the build and the emulator checks read: the apps, the engine, the toolchain, the scripts and
        # their test tools. A document among them can be bundled or compiled (a crate's README in its
        # documentation tests), so it counts as code here.
        android/* | core/* | scripts/* | rust-toolchain.toml) echo emulator ;;
        data/*) data_tier "$1" ;;
        # The lab's reference observer is the onboarding shard's other VPN (scripts/verify-onboarding.sh).
        lab/gaps-observer/*) echo emulator ;;
        # The lab's other tools build with the SDK and have gates in the build; no emulator check runs them.
        lab/*) echo build ;;
        # Documents, brand files and the website, which the repository checks read and nothing else does; and the project's
        # list of the files it entered in the public record (scripts/check-published.py, the monitor), so that a row
        # added on a release's day does not wait for the emulators. What the phone reads of it is data/transparency.
        docs/* | brand/* | site/* | transparency/* | *.md) echo none ;;
        *) echo emulator ;;
    esac
}

# data/: both editions bundle every file of every dataset but the scripts that make them and hidden files
# (BundledDataTask in android/app/build.gradle.kts), and the data pack's header from data/PACK. The audit's
# pack leaves out data/dbip-asn, data/asn-table, data/resolvers and data/messengers, of which the network part's build
# reads only the pinned table (the submodule data/asn-table, a single path in a diff), resolvers.tsv and the messengers'
# three tables (android/network/build.gradle.kts), and data/dbip-asn/SOURCE, whose table-sha256 the build holds the table
# to without bundling it; files at data/'s top other than PACK are not bundled.
data_tier() {
    local rest=${1#data/} name=${1##*/}
    case $rest in
        PACK | asn-table | asn-table/* | resolvers/resolvers.tsv) echo emulator; return ;;
        messengers/clients.tsv | messengers/names.tsv | messengers/telegram-cidr.txt) echo emulator; return ;;
        dbip-asn/* | resolvers/* | messengers/*) echo build; return ;;
        */*) ;;
        *) echo build; return ;;
    esac
    case $name in
        *.py | *.sh | .*) echo build ;;
        *) echo emulator ;;
    esac
}

rank() { case $1 in none) echo 0 ;; build) echo 1 ;; *) echo 2 ;; esac; }

# Whether the WireGuard checks read path $1: the engine and its bridge with their build, the apps (the network screens
# and store run inside Advanced, which the app module builds with Basic's code), the lab's peers, the checks and what
# they share, and CI and this rule. Basic's native library, the fuzz targets, the lab's probe, the datasets and the
# documents they do not read.
wireguard_path() {
    case $1 in
        .github/* | scripts/ci-scope.sh | scripts/check.sh | scripts/emulator-shard.sh | scripts/emulator-stop.sh) return 0 ;;
        scripts/emulator-image.sh | scripts/emulator-images.tsv) return 0 ;;
        core/net/* | core/engine/* | core/network-jni/* | core/Cargo.toml | core/Cargo.lock | rust-toolchain.toml) return 0 ;;
        android/* | spikes/wireguard-core/peer/*) return 0 ;;
        scripts/wglab.sh | scripts/verify-wireguard.sh | scripts/verify-wireguard-import.sh | scripts/import-ui.sh | scripts/app-account.sh | scripts/workload-app/*) return 0 ;;
        scripts/adb-ui.sh | scripts/host-ports.sh | scripts/emulator-networks.sh) return 0 ;;
        *) return 1 ;;
    esac
}

# Whether a path the WireGuard checks read differs between the trees of commits $1 and $2, in repository $3.
diff_wireguard() {
    local path
    while IFS= read -r path; do
        [ -n "$path" ] || continue
        if wireguard_path "$path"; then
            echo true
            return
        fi
    done < <(git -C "$3" diff --no-renames --ignore-submodules=none --name-only "$1" "$2" --)
    echo false
}

# Android 15's shards, as JSON: every shard but wireguard where the emulator checks are needed ($1), and wireguard where
# the WireGuard checks are ($2).
shards_json() {
    local shard list=()
    for shard in $("$ROOT/scripts/emulator-shard.sh" list); do
        if { [ "$shard" = wireguard ] && [ "$2" = true ]; } || { [ "$shard" != wireguard ] && [ "$1" = true ]; }; then
            list+=("\"$shard\"")
        fi
    done
    local IFS=,
    echo "[${list[*]}]"
}

# The other versions' rows of scripts/emulator-images.tsv: "<android> <api>" lines, Android 15 left out.
other_versions() { "$ROOT/scripts/emulator-image.sh" list | awk -F'\t' '$1 != 15 { print $1, $2 }'; }

# The emulator job's matrix, as JSON: Android 15's shards ($1, $2, as shards_json), every shard but wireguard on each
# other version where the versions lane runs them ($3), and wireguard on each other version where its own proof there is
# stale ($4). Each entry names its shard, the runner's api-level, the Android version and the suffix of its job's name
# and artifacts.
matrix_json() {
    local shard android api list=()
    for shard in $("$ROOT/scripts/emulator-shard.sh" list); do
        if { [ "$shard" = wireguard ] && [ "$2" = true ]; } || { [ "$shard" != wireguard ] && [ "$1" = true ]; }; then
            list+=("{\"shard\":\"$shard\",\"api\":\"35\",\"android\":\"15\",\"suffix\":\"\"}")
        fi
    done
    while read -r android api; do
        for shard in $("$ROOT/scripts/emulator-shard.sh" list "$android"); do
            if { [ "$shard" = wireguard ] && [ "${4:-false}" = true ]; } || { [ "$shard" != wireguard ] && [ "$3" = true ]; }; then
                list+=("{\"shard\":\"$shard\",\"api\":\"$api\",\"android\":\"$android\",\"suffix\":\"-android-$android\"}")
            fi
        done
    done < <(other_versions)
    local IFS=,
    echo "[${list[*]}]"
}

# The highest tier among the paths that differ between the trees of commits $1 and $2, in repository $3.
diff_tier() {
    local path highest=none t
    while IFS= read -r path; do
        [ -n "$path" ] || continue
        t=$(tier "$path")
        [ "$(rank "$t")" -le "$(rank "$highest")" ] || highest=$t
        [ "$highest" != emulator ] || break
    done < <(git -C "$3" diff --no-renames --ignore-submodules=none --name-only "$1" "$2" --)
    echo "$highest"
}

# The CI jobs that prove a tree, as "<job name> <conclusion>" lines on stdin, give what they proved, as words:
# build, or emulator (which includes the build), wireguard, versions and wireguard-versions. The emulator checks count
# only if every shard but wireguard passed on Android 15 (jobs "emulator <shard>"); the WireGuard checks if the build
# and the wireguard shard did, which ran only where the build ran the cargo lab; the versions if every shard but
# wireguard passed on each other version (jobs "emulator <shard> on Android <n>") and the build did; wireguard-versions
# if the wireguard shard passed on each other version and the build did. Runs before 2026-11-14 had one job, "checks",
# which built and ran the emulator checks together, runs before W7's part 3a no WireGuard checks, and runs before BH1's
# unit 3 no other version.
proved() {
    local jobs shard all=1 words="" android versions=1 wg_versions=1
    jobs=$(cat)
    if grep -qx 'checks success' <<<"$jobs"; then
        echo emulator
        return
    fi
    while read -r android _; do
        grep -qx "emulator wireguard on Android $android success" <<<"$jobs" || wg_versions=""
    done < <(other_versions)
    for shard in $("$ROOT/scripts/emulator-shard.sh" list); do
        [ "$shard" != wireguard ] || continue
        grep -qx "emulator $shard success" <<<"$jobs" || all=""
    done
    while read -r android _; do
        for shard in $("$ROOT/scripts/emulator-shard.sh" list "$android"); do
            [ "$shard" != wireguard ] || continue
            grep -qx "emulator $shard on Android $android success" <<<"$jobs" || versions=""
        done
    done < <(other_versions)
    if [ -n "$all" ] && grep -qx 'build success' <<<"$jobs"; then
        words=emulator
    elif grep -qx 'build success' <<<"$jobs"; then
        words=build
    fi
    if grep -qx 'build success' <<<"$jobs" && grep -qx 'emulator wireguard success' <<<"$jobs"; then
        words="$words wireguard"
    fi
    if [ -n "$versions" ] && grep -qx 'build success' <<<"$jobs"; then
        words="$words versions"
    fi
    if [ -n "$wg_versions" ] && grep -qx 'build success' <<<"$jobs"; then
        words="$words wireguard-versions"
    fi
    echo $words
}

# The jobs of the completed push runs of commit $1, as "<job name> <conclusion>" lines, one run after
# another. Pull requests are left out: their runs test a merge, not the commit. In the test, a file stands
# in for the API.
jobs_of() {
    if [ -n "${CI_SCOPE_JOBS:-}" ]; then
        sed -n "s/^$1 //p" "$CI_SCOPE_JOBS"
        return
    fi
    local run
    for run in $(grep "^$1 " <<<"$RUNS" | cut -d' ' -f2); do
        gh api "repos/$GITHUB_REPOSITORY/actions/runs/$run/jobs?per_page=100" --jq '.jobs[] | "\(.name) \(.conclusion)"'
        echo "--"
    done
}

# Prints "build=<bool>", "emulator=<bool>", "wireguard=<bool>", "versions=<bool>", "wireguard-versions=<bool>",
# "shards=<JSON>", "matrix=<JSON>", "build-base=<commit or none>", "emulator-base=<...>", "wireguard-base=<...>",
# "versions-base=<...>" and "wireguard-versions-base=<...>" for commit $1 in repository $2, from the proofs jobs_of finds
# among its ancestors, nearest first; $3 is true where the push is to a branch of the versions lane (VERSIONS_BRANCH or
# main), and versions= and wireguard-versions= are false elsewhere.
decide_for() {
    local head=$1 repo=$2 lane=${3:-false} commit word block line build_base="" emulator_base="" wireguard_base="" examined=0
    local build emulator wireguard versions versions_base="" wg_versions wg_versions_base="" links b e w v x
    [ "$lane" = true ] || { versions_base=none; wg_versions_base=none; }
    while IFS= read -r commit; do
        [ -n "$build_base" ] && [ -n "$emulator_base" ] && [ -n "$wireguard_base" ] && [ -n "$versions_base" ] &&
            [ -n "$wg_versions_base" ] && break
        # Only commits CI ran on are asked about, and only so many, to keep to the API's budget.
        if [ -z "${CI_SCOPE_JOBS:-}" ] && ! grep -q "^$commit " <<<"$RUNS"; then continue; fi
        examined=$((examined + 1))
        [ "$examined" -le 25 ] || break
        # Each run's jobs, up to a line "--", are judged apart: two half-runs of one commit do not make a
        # whole one.
        b=""
        e=""
        w=""
        v=""
        x=""
        block=""
        while IFS= read -r line; do
            if [ "$line" != "--" ]; then
                block+="$line"$'\n'
                continue
            fi
            for word in $(proved <<<"$block"); do
                case $word in
                    emulator) e=1; b=1 ;;
                    build) b=1 ;;
                    wireguard) w=1 ;;
                    versions) v=1 ;;
                    wireguard-versions) x=1 ;;
                esac
            done
            block=""
        done < <(jobs_of "$commit"; echo "--")
        [ -z "$b" ] || build_base=${build_base:-$commit}
        [ -z "$e" ] || emulator_base=${emulator_base:-$commit}
        [ -z "$w" ] || wireguard_base=${wireguard_base:-$commit}
        [ -z "$v" ] || versions_base=${versions_base:-$commit}
        [ -z "$x" ] || wg_versions_base=${wg_versions_base:-$commit}
    done < <(git -C "$repo" rev-list --max-count=300 "$head")
    build=true
    emulator=true
    wireguard=true
    versions=$lane
    wg_versions=$lane
    links=$(git -C "$repo" ls-tree -r "$head" | awk '$1 == "120000" || ($1 == "160000" && $4 != "data/asn-table") { print $4 }')
    if [ -n "$links" ]; then
        echo "a symbolic link or a submodule, so everything runs: $(echo $links)" >&2
        emulator_base=""
        build_base=""
        wireguard_base=""
        [ "$lane" != true ] || { versions_base=""; wg_versions_base=""; }
    fi
    if [ -n "$emulator_base" ] && [ "$(diff_tier "$emulator_base" "$head" "$repo")" != emulator ]; then emulator=false; fi
    if [ -n "$build_base" ] && [ "$(diff_tier "$build_base" "$head" "$repo")" = none ]; then build=false; fi
    if [ -n "$wireguard_base" ] && [ "$(diff_wireguard "$wireguard_base" "$head" "$repo")" = false ]; then wireguard=false; fi
    if [ "$lane" = true ] && [ -n "$versions_base" ] && [ "$(diff_tier "$versions_base" "$head" "$repo")" != emulator ]; then
        versions=false
    fi
    if [ "$lane" = true ] && [ -n "$wg_versions_base" ] && [ "$(diff_wireguard "$wg_versions_base" "$head" "$repo")" = false ]; then
        wg_versions=false
    fi
    # The emulator checks run on the build's APKs; the WireGuard checks on them and in the build's engine part.
    [ "$emulator" = false ] || build=true
    [ "$wireguard" = false ] || build=true
    [ "$versions" = false ] || build=true
    [ "$wg_versions" = false ] || build=true
    echo "build=$build"
    echo "emulator=$emulator"
    echo "wireguard=$wireguard"
    echo "versions=$versions"
    echo "wireguard-versions=$wg_versions"
    echo "shards=$(shards_json "$emulator" "$wireguard")"
    echo "matrix=$(matrix_json "$emulator" "$wireguard" "$versions" "$wg_versions")"
    echo "build-base=${build_base:-none}"
    echo "emulator-base=${emulator_base:-none}"
    echo "wireguard-base=${wireguard_base:-none}"
    echo "versions-base=${versions_base:-none}"
    echo "wireguard-versions-base=${wg_versions_base:-none}"
}

run_tests() {
    local failed=0 expected path got
    while read -r expected path; do
        [ -n "$expected" ] || continue
        got=$(tier "$path")
        if [ "$got" != "$expected" ]; then
            echo "tier of $path: $got, expected $expected" >&2
            failed=1
        fi
    done <<'TABLE'
none     README.md
none     CHANGELOG.md
none     keys/README.md
none     docs/RELEASE.md
none     docs/decisions/0043-release-integrity-and-repository-controls.md
none     docs/platform-gaps/results.csv
none     docs/site/index.html
none     brand/logo.svg
none     site/content/_index.en.md
none     site/hugo.toml
none     spikes/notes.md
none     transparency/published.tsv
none     transparency/watch.tsv
none     transparency/proofs/datapavan-basic-0.3.0.apk.proof
none     scripts/check-site.py
none     scripts/check-truth.py
none     scripts/genuine-page.py
none     scripts/a11y-site.sh
none     scripts/a11y-site/run.mjs
build    scripts/build-site.sh
build    lab/gaps/probe/src/Probe.java
build    data/CORRECTIONS.md
build    data/exodus/update.py
build    data/app-signers/from-play.sh
build    data/owners/.gitkeep
build    data/dbip-asn/LICENSE
build    data/dbip-asn/update.py
build    data/dbip-asn/SOURCE
build    data/resolvers/sources.tsv
build    data/resolvers/LICENSE
emulator data/PACK
emulator data/transparency/proofs.txt
emulator data/exodus/trackers.tsv
emulator data/exodus/LICENSE
emulator data/attestation/google-roots.pem.license
emulator data/asn-table
emulator .gitmodules
emulator data/resolvers/resolvers.tsv
emulator data/owners/README.md
emulator data/owners/.hidden/table.tsv
emulator data/tools/tools.tsv
emulator android/app/src/main/java/org/visadahyu/datapavan/MainActivity.kt
emulator android/app/src/main/res/values-fa/strings.xml
emulator android/network/README.md
emulator android/gradle/libs.versions.toml
emulator core/net/src/engine.rs
emulator core/README.md
emulator core/Cargo.lock
emulator rust-toolchain.toml
emulator scripts/verify-network.sh
emulator scripts/verify-identity.sh
emulator scripts/verify-sim.sh
emulator scripts/identity-probe/src/org/visadahyu/datapavan/identityprobe/ProbeActivity.java
emulator scripts/verify-profile.sh
emulator scripts/verify-onboarding.sh
emulator lab/gaps-observer/src/org/visadahyu/lab/gapsobserver/ObserverService.java
emulator scripts/panic-fixture/src/org/visadahyu/datapavan/panicfixture/Send.java
emulator scripts/adb-ui.sh
emulator scripts/emulator-shard.sh
emulator scripts/emulator-image.sh
emulator scripts/emulator-images.tsv
emulator scripts/test-tool/src/Tool.java
emulator scripts/testdata/README.md
emulator scripts/check.sh
emulator scripts/number-page.py
none     scripts/guides.py
none     scripts/guide-labels.py
none     site/guide-labels.tsv
emulator scripts/battery-guides.py
emulator scripts/check-site.py.sh
emulator scripts/a11y-check.py
emulator scripts/a11y-site-next.sh
emulator scripts/a-new-script.py
emulator scripts/ci-scope.sh
emulator .github/workflows/ci.yml
emulator .github/workflows/fuzz.yml
emulator keys/datapavan-data-1.pub
emulator fastlane/metadata/android/en-US/changelogs/3.txt
emulator LICENSE
emulator a-new-directory/file
TABLE
    [ "$failed" = 0 ] && echo "ok: every path in the table has its tier"

    # The site's scripts are read by nothing that the build or an emulator check runs, and a new reader is seen.
    local readers planted
    readers=$(site_script_readers "$ROOT")
    if [ -n "$readers" ]; then
        echo "a script that this rule lets off the build is read by something else (take it out of SITE_SCRIPTS, or say why its reader does not matter):" >&2
        echo "$readers" >&2
        failed=1
    fi
    planted=$(mktemp -d)
    git -C "$planted" init -q
    mkdir -p "$planted/scripts" "$planted/android"
    printf 'python3 "$ROOT/scripts/check-site.py"\n' >"$planted/scripts/verify-something.sh"
    printf 'exec("../scripts/lastmod.py")\n' >"$planted/android/build.gradle.kts"
    printf 'data_gates() {\n    "$ROOT/scripts/check-truth.py"\n}\nandroid_gates() {\n    "$ROOT/scripts/check-translations.py"\n}\n' >"$planted/scripts/check.sh"
    git -C "$planted" add -A
    if [ "$(site_script_readers "$planted")" = "check-site.py: scripts/verify-something.sh
check-translations.py: scripts/check.sh
lastmod.py: android/build.gradle.kts" ]; then
        echo "ok: nothing but the repository checks reads the site's scripts, and a check, a build file or a build gate that came to read one would show"
    else
        echo "readers of the site's scripts planted for the test were not all seen, or too many: $(site_script_readers "$planted")" >&2
        failed=1
    fi
    rm -rf "$planted"

    # Which paths the WireGuard checks read.
    local wanted said
    while read -r wanted path; do
        [ -n "$wanted" ] || continue
        if wireguard_path "$path"; then said=yes; else said=no; fi
        if [ "$said" != "$wanted" ]; then
            echo "the WireGuard checks read $path: $said, expected $wanted" >&2
            failed=1
        fi
    done <<'TABLE'
yes core/net/src/engine/tunnels.rs
yes core/net/tests/wglab.rs
yes core/engine/src/lib.rs
yes core/network-jni/src/lib.rs
yes core/Cargo.lock
yes rust-toolchain.toml
yes android/network/src/main/java/org/visadahyu/datapavan/network/TunnelStore.kt
yes android/app/build.gradle.kts
yes spikes/wireguard-core/peer/Dockerfile
yes scripts/wglab.sh
yes scripts/verify-wireguard.sh
yes scripts/verify-wireguard-import.sh
yes scripts/import-ui.sh
yes scripts/app-account.sh
no scripts/verify-import-locked.sh
yes scripts/workload-app/src/Work.java
yes scripts/adb-ui.sh
yes scripts/check.sh
yes scripts/ci-scope.sh
yes scripts/emulator-shard.sh
yes scripts/emulator-images.tsv
yes .github/workflows/ci.yml
no  core/jni/src/lib.rs
no  core/fuzz/fuzz_targets/dns.rs
no  core/deny.toml
no  scripts/verify-audit.sh
no  scripts/verify-identity.sh
no  scripts/identity-probe/build.sh
no  scripts/screenshots.sh
no  lab/gaps/probe/src/Probe.java
no  data/exodus/trackers.tsv
no  spikes/wireguard-core/lab/src/main.rs
no  docs/decisions/0035-wireguard-upstream.md
no  README.md
TABLE
    [ "$failed" = 0 ] && echo "ok: every path in the WireGuard table is read or not as it says"

    # The table of pinned images the matrix reads.
    "$ROOT/scripts/emulator-image.sh" test || failed=1

    # Each check that a shard names is there and may be run: one without its mode failed every shard that named it, some
    # twenty minutes into the run (2026-12-29, verify-fields.sh).
    local named shard
    for shard in $("$ROOT/scripts/emulator-shard.sh" list 10; "$ROOT/scripts/emulator-shard.sh" list); do
        for named in $("$ROOT/scripts/emulator-shard.sh" checks "$shard"); do
            [ -x "$ROOT/scripts/$named" ] || { echo "the $shard shard's $named is not a file that may be run" >&2; failed=1; }
        done
    done

    # ci.yml's matrix is the shards this rule chose, from scripts/emulator-shard.sh's list, which the proofs read, each on
    # the version's pinned image (scripts/emulator-images.tsv), the versions lane on each version but 15.
    local listed expected android api shard
    listed=$("$ROOT/scripts/emulator-shard.sh" list)
    expected=$(for shard in $listed; do echo "$shard 35 15"; done
        while read -r android api; do
            for shard in $("$ROOT/scripts/emulator-shard.sh" list "$android"); do echo "$shard $api $android"; done
        done < <(other_versions))
    if grep -qx ' *include: \${{ fromJSON(needs.scope.outputs.matrix) }}' "$ROOT/.github/workflows/ci.yml" &&
        grep -qx ' *api-level: \${{ matrix.api }}' "$ROOT/.github/workflows/ci.yml" &&
        grep -qx ' *pre-emulator-launch-script: scripts/emulator-image.sh pin \${{ matrix.api }}' "$ROOT/.github/workflows/ci.yml" &&
        grep -qx ' *run: scripts/emulator-image.sh install \${{ matrix.api }}' "$ROOT/.github/workflows/ci.yml" &&
        grep -qxF "    name: emulator \${{ matrix.shard }}\${{ matrix.suffix != '' && format(' on Android {0}', matrix.android) || '' }}" "$ROOT/.github/workflows/ci.yml" &&
        [ "$(shards_json true true)" = "[$(sed 's/.*/"&"/' <<<"$listed" | paste -sd,)]" ] &&
        [ "$(matrix_json true true true true | python3 -I -c 'import json, sys; [print(e["shard"], e["api"], e["android"]) for e in json.load(sys.stdin)]')" = "$expected" ] &&
        [ "$(other_versions | cut -d' ' -f1 | paste -sd' ')" = "10 12 14" ] &&
        [ "$(matrix_json true true true true | grep -o '"shard":"owners"[^}]*')" = '"shard":"owners","api":"29","android":"10","suffix":"-android-10"' ]; then
        echo "ok: ci.yml's matrix runs the shards this rule chooses from scripts/emulator-shard.sh's list, on Android 15 and in the versions lane on 10, 12 and 14, the owners shard on 10 alone, each on its pinned image installed before the runner asks for it, in jobs named as the proofs read them"
    else
        echo "ci.yml's matrix is not the rule's shards on their pinned images installed first (emulator-image.sh install), its jobs are not named as the proofs read them (\"emulator <shard>\", \"emulator <shard> on Android <n>\"), or they are not scripts/emulator-shard.sh's list ($(echo $listed)) on Android 15, 10, 12 and 14" >&2
        failed=1
    fi

    # The choice of an earlier pass, in a repository made for the test. Each case names the commit to
    # decide, and what must come out.
    local work
    work=$(mktemp -d)
    trap "rm -rf '$work'" EXIT
    git -C "$work" -c init.defaultBranch=main init -q
    commit() { # message, then path=content pairs; prints the new commit
        local message=$1 pair
        shift
        for pair in "$@"; do
            mkdir -p "$work/$(dirname "${pair%%=*}")"
            if [ "${pair#*=}" = "-" ]; then git -C "$work" rm -q "${pair%%=*}"; else printf '%s\n' "${pair#*=}" >"$work/${pair%%=*}"; fi
        done
        git -C "$work" add -A
        git -C "$work" -c user.name=test -c user.email=test@test -c commit.gpgsign=false commit -q -m "$message"
        git -C "$work" rev-parse HEAD
    }
    local full app docs lab moved again failing fixed legacy legacy_docs build_only none_proved half unproved symlink submodule
    local table table_docs ignored ignore_moved
    full=$(commit "a full pass" android/app/Main.kt=1 docs/a.md=1 lab/x=1 data/exodus/trackers.tsv=1)
    docs=$(commit "documents" docs/a.md=2 README.md=2 site/hugo.toml=2)
    lab=$(commit "the lab and unbundled data" lab/x=2 data/exodus/update.py=2)
    app=$(commit "the app" android/app/Main.kt=2)
    again=$(commit "documents after an app change" docs/a.md=3)
    git -C "$work" checkout -q "$full"
    moved=$(commit "a move out of the app" android/app/Main.kt=- docs/Main.kt=1)
    git -C "$work" checkout -q "$full"
    failing=$(commit "an app change whose emulator checks failed" android/app/Main.kt=3)
    fixed=$(commit "documents after it" docs/a.md=4)
    git -C "$work" checkout -q "$full"
    build_only=$(commit "data whose build passed" data/exodus/update.py=5)
    none_proved=$(commit "documents after it" README.md=5)
    git -C "$work" checkout -q "$full"
    ln -s ../android/app/Main.kt "$work/docs/link.kt"
    symlink=$(commit "a documents' link into the app" docs/b.md=1)
    git -C "$work" checkout -q "$full"
    printf '1\n' >"$work/docs/c.md"
    git -C "$work" add -A
    git -C "$work" update-index --add --cacheinfo "160000,$full,docs/module"
    git -C "$work" -c user.name=test -c user.email=test@test -c commit.gpgsign=false commit -q -m "a submodule among the documents"
    submodule=$(git -C "$work" rev-parse HEAD)
    git -C "$work" rm -q --cached docs/module
    git -C "$work" checkout -q "$full"
    # The organisation table's pinned submodule (an empty folder, as in a checkout without it), and documents after a
    # pass with it: the one submodule the rule names lets the documents off.
    mkdir -p "$work/data/asn-table"
    git -C "$work" update-index --add --cacheinfo "160000,$full,data/asn-table"
    table=$(commit "the organisation table's submodule" data/exodus/trackers.tsv=2)
    table_docs=$(commit "documents after it" docs/a.md=6)
    # ignore = all for the table's submodule, in a commit that runs everything and passes, then a move of the pin
    # beside a document: plain git diff leaves such a move out, so the rule asks it for submodules always.
    printf '[submodule "data/asn-table"]\n\tpath = data/asn-table\n\turl = https://example.invalid/asn\n\tignore = all\n' \
        >"$work/.gitmodules"
    ignored=$(commit "ignore = all for the table's submodule")
    git -C "$work" update-index --cacheinfo "160000,$docs,data/asn-table"
    ignore_moved=$(commit "the table's pin moved under ignore = all" docs/a.md=8)
    git -C "$work" checkout -q "$full"
    rm -rf "$work/data/asn-table"
    half=$(commit "an app change passed in two halves" android/app/Main.kt=6)
    git -C "$work" checkout -q "$full"
    local wg_only not_wg wg_failed wg_failed_docs
    wg_only=$(commit "the lab's peers" spikes/wireguard-core/peer/Dockerfile=2)
    git -C "$work" checkout -q "$full"
    not_wg=$(commit "Basic's native library" core/jni/src/lib.rs=2)
    git -C "$work" checkout -q "$full"
    wg_failed=$(commit "an engine change whose WireGuard shard failed" core/net/src/tunnels.rs=2)
    wg_failed_docs=$(commit "documents after it" docs/a.md=5)
    # The versions lane (BH1, unit 3): an app change that passed every shard on every version, then documents and an app
    # change after it; and one that passed every version but one shard on one.
    local vfull vdocs vapp vpart vpart_docs
    git -C "$work" checkout -q "$full"
    vfull=$(commit "an app change that passed every version" android/app/Main.kt=7)
    vdocs=$(commit "documents after it" docs/a.md=10)
    git -C "$work" checkout -q "$vfull"
    vapp=$(commit "an app change after it" android/app/Main.kt=8)
    git -C "$work" checkout -q "$full"
    vpart=$(commit "an app change one version's shard failed" android/app/Main.kt=10)
    vpart_docs=$(commit "documents after it" docs/a.md=11)
    # The wireguard shard on the other versions (BH1 unit 3's review, major 1): an engine change that passed everything on
    # every version but the wireguard shard on Android 12, then documents after it, which must run that leg again.
    local vwg vwg_docs
    git -C "$work" checkout -q "$full"
    vwg=$(commit "an engine change whose wireguard leg on Android 12 failed" core/net/src/tunnels.rs=3)
    vwg_docs=$(commit "documents after it" docs/a.md=12)
    # Android 10's own shard (ADR 0066): one that passed every shard of every version but that one proves no version.
    local vowners vowners_docs
    git -C "$work" checkout -q "$full"
    vowners=$(commit "an app change Android 10's own shard failed" android/app/Main.kt=13)
    vowners_docs=$(commit "documents after it" docs/a.md=13)
    git -C "$work" checkout -q --orphan unproved
    unproved=$(commit "documents on a history CI never passed" docs/a.md=7)
    git -C "$work" checkout -q --orphan legacy
    legacy=$(commit "a run of the workflow before the shards" android/app/Main.kt=9)
    legacy_docs=$(commit "documents" docs/a.md=9)
    {
        echo "$full build success"
        for shard in $listed; do echo "$full emulator $shard success"; done
        echo "$full repository success"
        echo "$failing build success"
        for shard in $listed; do echo "$failing emulator $shard $([ "$shard" = network ] && echo failure || echo success)"; done
        echo "$build_only build success"
        for shard in $listed; do echo "$build_only emulator $shard skipped"; done
        echo "$legacy checks success"
        # Two runs of one commit, each missing a shard the other passed.
        echo "$half build success"
        for shard in $listed; do echo "$half emulator $shard $([ "$shard" = network ] && echo success || echo failure)"; done
        echo "$half --"
        echo "$half build success"
        for shard in $listed; do echo "$half emulator $shard $([ "$shard" = network ] && echo failure || echo success)"; done
        echo "$table build success"
        for shard in $listed; do echo "$table emulator $shard success"; done
        echo "$ignored build success"
        for shard in $listed; do echo "$ignored emulator $shard success"; done
        echo "$wg_failed build success"
        for shard in $listed; do echo "$wg_failed emulator $shard $([ "$shard" = wireguard ] && echo failure || echo success)"; done
        local version
        for commit_ in "$vfull" "$vpart" "$vwg" "$vowners"; do
            echo "$commit_ build success"
            echo "$commit_ emulator owners on Android 10 $([ "$commit_" = "$vowners" ] && echo failure || echo success)"
            for shard in $listed; do
                echo "$commit_ emulator $shard success"
                while read -r version _; do
                    if { [ "$commit_" = "$vpart" ] && [ "$shard" = profile ] && [ "$version" = 12 ]; } ||
                        { [ "$commit_" = "$vwg" ] && [ "$shard" = wireguard ] && [ "$version" = 12 ]; }; then
                        echo "$commit_ emulator $shard on Android $version failure"
                    else
                        echo "$commit_ emulator $shard on Android $version success"
                    fi
                done < <(other_versions)
            done
        done
    } >"$work/jobs"
    # Each case: the commit, whether its push is in the versions lane, and what must come out, the matrix by its count.
    local case_head lane expected_out out decided
    while read -r case_head lane expected_out; do
        [ -n "$case_head" ] || continue
        # As in CI, the working tree is at the commit decided on: its .gitmodules is the one git reads.
        git -C "$work" checkout -q "${!case_head}"
        decided=$(CI_SCOPE_JOBS="$work/jobs" decide_for "${!case_head}" "$work" "$lane")
        out="$(grep -E '^(build|emulator|wireguard|versions|wireguard-versions|shards)=' <<<"$decided" | paste -sd' ') matrix=$(grep '^matrix=' <<<"$decided" | { grep -o '"shard"' || true; } | wc -l)"
        if [ "$out" = "$expected_out" ]; then
            echo "ok: $case_head ($([ "$lane" = true ] && echo "versions lane" || echo "another branch")): $out"
        else
            echo "$case_head ($lane): $out, expected $expected_out" >&2
            failed=1
        fi
    done <<'CASES'
full           false build=false emulator=false wireguard=false versions=false wireguard-versions=false shards=[] matrix=0
docs           false build=false emulator=false wireguard=false versions=false wireguard-versions=false shards=[] matrix=0
lab            false build=true emulator=false wireguard=false versions=false wireguard-versions=false shards=[] matrix=0
app            false build=true emulator=true wireguard=true versions=false wireguard-versions=false shards=["network","chain","chain-off","activity","audit","audit-data","screens","dns","proxies","second","blocking","locked-import","profile","onboarding","wireguard"] matrix=15
again          false build=true emulator=true wireguard=true versions=false wireguard-versions=false shards=["network","chain","chain-off","activity","audit","audit-data","screens","dns","proxies","second","blocking","locked-import","profile","onboarding","wireguard"] matrix=15
moved          false build=true emulator=true wireguard=true versions=false wireguard-versions=false shards=["network","chain","chain-off","activity","audit","audit-data","screens","dns","proxies","second","blocking","locked-import","profile","onboarding","wireguard"] matrix=15
failing        false build=true emulator=true wireguard=false versions=false wireguard-versions=false shards=["network","chain","chain-off","activity","audit","audit-data","screens","dns","proxies","second","blocking","locked-import","profile","onboarding"] matrix=14
fixed          false build=true emulator=true wireguard=false versions=false wireguard-versions=false shards=["network","chain","chain-off","activity","audit","audit-data","screens","dns","proxies","second","blocking","locked-import","profile","onboarding"] matrix=14
build_only     false build=false emulator=false wireguard=false versions=false wireguard-versions=false shards=[] matrix=0
none_proved    false build=false emulator=false wireguard=false versions=false wireguard-versions=false shards=[] matrix=0
half           false build=true emulator=true wireguard=false versions=false wireguard-versions=false shards=["network","chain","chain-off","activity","audit","audit-data","screens","dns","proxies","second","blocking","locked-import","profile","onboarding"] matrix=14
symlink        false build=true emulator=true wireguard=true versions=false wireguard-versions=false shards=["network","chain","chain-off","activity","audit","audit-data","screens","dns","proxies","second","blocking","locked-import","profile","onboarding","wireguard"] matrix=15
submodule      false build=true emulator=true wireguard=true versions=false wireguard-versions=false shards=["network","chain","chain-off","activity","audit","audit-data","screens","dns","proxies","second","blocking","locked-import","profile","onboarding","wireguard"] matrix=15
table_docs     false build=false emulator=false wireguard=false versions=false wireguard-versions=false shards=[] matrix=0
ignore_moved   false build=true emulator=true wireguard=false versions=false wireguard-versions=false shards=["network","chain","chain-off","activity","audit","audit-data","screens","dns","proxies","second","blocking","locked-import","profile","onboarding"] matrix=14
unproved       false build=true emulator=true wireguard=true versions=false wireguard-versions=false shards=["network","chain","chain-off","activity","audit","audit-data","screens","dns","proxies","second","blocking","locked-import","profile","onboarding","wireguard"] matrix=15
legacy         false build=true emulator=false wireguard=true versions=false wireguard-versions=false shards=["wireguard"] matrix=1
legacy_docs    false build=true emulator=false wireguard=true versions=false wireguard-versions=false shards=["wireguard"] matrix=1
wg_only        false build=true emulator=true wireguard=true versions=false wireguard-versions=false shards=["network","chain","chain-off","activity","audit","audit-data","screens","dns","proxies","second","blocking","locked-import","profile","onboarding","wireguard"] matrix=15
not_wg         false build=true emulator=true wireguard=false versions=false wireguard-versions=false shards=["network","chain","chain-off","activity","audit","audit-data","screens","dns","proxies","second","blocking","locked-import","profile","onboarding"] matrix=14
wg_failed      false build=true emulator=false wireguard=true versions=false wireguard-versions=false shards=["wireguard"] matrix=1
wg_failed_docs false build=true emulator=false wireguard=true versions=false wireguard-versions=false shards=["wireguard"] matrix=1
full           true  build=true emulator=false wireguard=false versions=true wireguard-versions=true shards=[] matrix=46
vfull          true  build=false emulator=false wireguard=false versions=false wireguard-versions=false shards=[] matrix=0
vdocs          true  build=false emulator=false wireguard=false versions=false wireguard-versions=false shards=[] matrix=0
vdocs          false build=false emulator=false wireguard=false versions=false wireguard-versions=false shards=[] matrix=0
vapp           true  build=true emulator=true wireguard=true versions=true wireguard-versions=true shards=["network","chain","chain-off","activity","audit","audit-data","screens","dns","proxies","second","blocking","locked-import","profile","onboarding","wireguard"] matrix=61
vapp           false build=true emulator=true wireguard=true versions=false wireguard-versions=false shards=["network","chain","chain-off","activity","audit","audit-data","screens","dns","proxies","second","blocking","locked-import","profile","onboarding","wireguard"] matrix=15
vpart_docs     true  build=true emulator=false wireguard=false versions=true wireguard-versions=false shards=[] matrix=43
vpart_docs     false build=false emulator=false wireguard=false versions=false wireguard-versions=false shards=[] matrix=0
vowners_docs   true  build=true emulator=false wireguard=false versions=true wireguard-versions=false shards=[] matrix=43
vwg            true  build=true emulator=false wireguard=false versions=false wireguard-versions=true shards=[] matrix=3
vwg_docs       true  build=true emulator=false wireguard=false versions=false wireguard-versions=true shards=[] matrix=3
vwg_docs       false build=false emulator=false wireguard=false versions=false wireguard-versions=false shards=[] matrix=0
CASES
    [ "$failed" = 0 ] || { echo "ci-scope.sh: the rule's tests failed" >&2; return 1; }
    echo "== the scope rule's tests passed"
}

case "${1:-}" in
    tier)
        shift
        for path in "$@"; do echo "$(tier "$path") $path"; done
        ;;
    test) run_tests ;;
    decide)
        : "${GITHUB_REPOSITORY:?}" "${GITHUB_SHA:?}"
        # The newest completed push runs of this workflow, as "<commit> <run>" lines.
        RUNS=$(gh api "repos/$GITHUB_REPOSITORY/actions/workflows/ci.yml/runs?event=push&status=completed&per_page=100" \
            --jq '.workflow_runs[] | "\(.head_sha) \(.id)"')
        lane=false
        case ${GITHUB_REF:-} in refs/heads/main | "refs/heads/$VERSIONS_BRANCH") lane=true ;; esac
        result="$(decide_for "$GITHUB_SHA" "$ROOT" "$lane")
weekly=false"
        echo "$result"
        [ -z "${GITHUB_OUTPUT:-}" ] || echo "$result" >>"$GITHUB_OUTPUT"
        ;;
    weekly)
        # The weekly run, and one started by hand: every shard on every version, the WireGuard checks with their long
        # ones among them, whatever changed (ADR 0039, gate 3: a run by hand on a release's commit is its gate). Until
        # BH1's unit 3 it carried the WireGuard checks alone.
        result="build=true
emulator=true
wireguard=true
versions=true
wireguard-versions=true
shards=$(shards_json true true)
matrix=$(matrix_json true true true true)
weekly=true"
        echo "$result"
        [ -z "${GITHUB_OUTPUT:-}" ] || echo "$result" >>"$GITHUB_OUTPUT"
        ;;
    matrix) matrix_json "${2:?}" "${3:?}" "${4:?}" "${5:?}" ;;
    *) echo "usage: $0 tier <path>... | test | decide | weekly | matrix <emulator> <wireguard> <versions> <wireguard-versions>" >&2; exit 2 ;;
esac

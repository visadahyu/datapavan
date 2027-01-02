#!/usr/bin/env bash
# Runs every quality gate. CI calls this script; run it locally before pushing.
#
#   scripts/check.sh          all gates
#   scripts/check.sh rust     Rust gates only
#   scripts/check.sh android  Android gates only (builds the Rust library as part of it)
#   scripts/check.sh android-basic, android-advanced
#                             one edition's part of them, as CI runs them, each on a runner of its own: Basic's with the
#                             gates that read the sources and with Basic for Google Play, or Advanced's. What needs both
#                             editions' builds is bills
#   scripts/check.sh bills    each edition's bill of materials against the classpaths that both editions' builds wrote,
#                             the last part of android; no build
#   scripts/check.sh data     bundled datasets, published keys, the documents' truth, translations and
#                             the website: no build, so CI runs it on every push, documents only included
#   scripts/check.sh lab      the lab's gaps probe and fixture (ADR 0048): their build with the SDK's build
#                             tools, the fixture's missing INTERNET permission, the tools' unit tests, the
#                             README's tables against results.csv, and the published runs' privacy; seconds,
#                             so CI runs it on every push too
#   scripts/check.sh labtests the tests of the labs whose tools build nothing for Android: the shapes lab's offline tools
#                             (lab/shapes), its sender and the chain to the table (lab/shapes-app), and the network check's lab,
#                             quick (lab/network-check); in five minutes; needs a user and network namespace,
#                             nftables, tcpdump, a JDK and Cargo. lab-tests.yml runs them where a push touches one of the three
#   scripts/check.sh wglab    W7's interoperation lab: the engine's WireGuard tunnels against peers of both
#                             reference implementations, the Linux kernel's WireGuard and wireguard-go, in the
#                             Compose project datapavan-wglab (scripts/wglab.sh); needs Docker, the wireguard module
#                             and /dev/net/tun; about a minute, stopped at the end; WGLAB_LONG=1 adds the checks that
#                             take minutes
#   scripts/check.sh resolve  Gradle's plugins and dependencies of both editions, resolved and fetched, nothing built,
#                             tried up to three times, 60 s then 180 s apart, saying what the repositories answer after
#                             each failed try: the two editions' parts of CI's build run it before their gates
#   scripts/check.sh prepush  right before a push, three things CI's run fetches from outside that can move while the
#                             repository stands still: cargo-deny at CI's version, its advisory database and crates.io's
#                             yanked list fetched afresh; every lab image's install steps, the installs simulated
#                             (scripts/lab-pins.py, Docker); Gradle's plugins and dependencies of both editions, asked of
#                             the repositories again. No build, no emulator, a minute or two; each part is reported, and
#                             the check fails if any did. LABPINS=skip leaves out the lab images and says so
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WHAT="${1:-all}"

# The organisation table (ADR 0036, "Where the table lives"): the data repository visadahyu/datapavan-asn, pinned as the
# submodule data/asn-table, is checked out at the commit this tree pins, and its asn.bin is the table that table-sha256
# names in both its own SOURCE and data/dbip-asn/SOURCE (the one the build checks it against).
asn_table() {
    local dir="$ROOT/data/asn-table" pinned head actual source said failed=0
    pinned=$(git -C "$ROOT" ls-files -s -- data/asn-table | awk '$1 == "160000" { print $2 }')
    if [ -z "$pinned" ]; then
        echo "data/asn-table is not a submodule of this tree" >&2
        return 1
    fi
    if [ ! -e "$dir/.git" ] || [ ! -f "$dir/asn.bin" ]; then
        echo "data/asn-table is not checked out: git submodule update --init data/asn-table" >&2
        return 1
    fi
    head=$(git -C "$dir" rev-parse HEAD)
    if [ "$head" != "$pinned" ]; then
        echo "data/asn-table is at $head, but this tree pins $pinned: git submodule update data/asn-table, or pin the new one" >&2
        failed=1
    fi
    actual=$(sha256sum "$dir/asn.bin" | cut -d' ' -f1)
    for source in "$dir/SOURCE" "$ROOT/data/dbip-asn/SOURCE"; do
        said=$(sed -n 's/^table-sha256: \([0-9a-f]\{64\}\)$/\1/p' "$source" 2>/dev/null)
        if [ "$said" != "$actual" ]; then
            echo "data/asn-table/asn.bin is $actual, but ${source#"$ROOT/"} gives table-sha256 ${said:-(none)}" >&2
            failed=1
        fi
    done
    [ "$failed" -eq 0 ] && echo "ok: data/asn-table is at the pinned $pinned, its asn.bin the table both SOURCE files name"
}

# The checks clear logcat's main buffer only, through adb-ui.sh's clear_log, and never the crash buffer, which logcat -c
# with no buffer named clears too: a crash before such a clear is gone from the check and its evidence (docs/ci-flakes.md,
# "A check keeps the crash buffer"). Any other logcat with -c (alone or among other flags, as -cb) or --clear in a
# script under scripts/ fails here; comments aside. The gaps lab (lab/run.sh) clears main alone too, outside this guard.
log_clears() {
    local found
    found=$(cd "$ROOT" && grep -rnE --include='*.sh' --include='*.py' -- \
        'logcat([^|;&]*[[:space:]"'\''])?(-[A-Za-z]*c[A-Za-z]*|--clear)([[:space:]"'\'',);|&}]|$)' scripts |
        grep -vE '^[^:]+:[0-9]+:[[:space:]]*#' |
        grep -vE '^scripts/adb-ui\.sh:[0-9]+:    adb logcat -b "\$buffers" -[c] </dev/null 2>/dev/null \|\| adb logcat -b "\$buffers" -[c] </dev/null 2>/dev/null \|\| true$' || true)
    [ -z "$found" ] && return 0
    echo "logcat is cleared outside adb-ui.sh's clear_log, which keeps the crash buffer (docs/ci-flakes.md):" >&2
    printf '%s\n' "$found" >&2
    return 1
}

# A data gate that failed, named where it ends and once more after the last of them, since what they print between is long. $1 is its
# line in this file; `failed` and `reds` are data_gates' own.
red() {
    local gate
    gate=$(sed -n "$1{s/^ *//;s/ || red .*//;p;}" "$ROOT/scripts/check.sh")
    failed=1
    reds+="    scripts/check.sh:$1: $gate"$'\n'
    echo "RED: scripts/check.sh:$1: $gate" >&2
}
data_gates() {
    echo "== Data: licence and source of every bundled dataset (ADR 0015)"
    local failed=0 reds="" dir file
    echo "== no file holds the marks of a merge that was not finished"
    if git -C "$ROOT" grep -nE '^(<{7}|>{7}) ' -- . >&2; then echo "RED: marks of an unfinished merge (above)" >&2; failed=1; fi
    for dir in "$ROOT"/data/*/; do
        for file in LICENSE SOURCE; do
            if ! grep -q 'SPDX-License-Identifier:' "$dir$file" 2>/dev/null; then
                echo "${dir#"$ROOT/"}$file is missing or has no SPDX-License-Identifier" >&2
                failed=1
            fi
        done
        # Every other file names its licence in its first lines or in a REUSE sidecar file.
        for file in "$dir"*; do
            # The organisation table's data repository's README (data/asn-table) is its own front page, bundled nowhere.
            case "$file" in */LICENSE | */SOURCE | *.license | "$ROOT/data/asn-table/README.md") continue ;; esac
            if ! head -n 5 "$file" | grep -q 'SPDX-License-Identifier:' && [ ! -f "$file.license" ]; then
                echo "${file#"$ROOT/"} names no licence" >&2
                failed=1
            fi
        done
    done
    asn_table || red "$LINENO"
    # .gitmodules gives each submodule its path and url and nothing else: an "ignore" line would hide a move of the
    # pin from git diff and so from the scope rule (scripts/ci-scope.sh), and "update", "branch" or "shallow" would
    # change what a checkout takes.
    local extra
    extra=$(git config -f "$ROOT/.gitmodules" --name-only --list | grep -vE '^submodule\..+\.(path|url)$' || true)
    if [ -n "$extra" ]; then
        echo ".gitmodules may give a submodule only its path and url, not: $(echo $extra)" >&2
        failed=1
    fi
    # The data pack's header (docs/DATA-PACKS.md); the Gradle build checks its values.
    if ! grep -q 'SPDX-License-Identifier:' "$ROOT/data/PACK" 2>/dev/null ||
        ! grep -qE '^sequence [1-9][0-9]*$' "$ROOT/data/PACK" || ! grep -qE '^date [0-9]{4}-[0-9]{2}-[0-9]{2}$' "$ROOT/data/PACK"; then
        echo "data/PACK is missing, or lacks its licence, sequence or date" >&2
        failed=1
    fi
    # Every published copy of the project's keys (ADR 0024), both editions' (ADR 0049), and the check's own test with a
    # throwaway certificate for Advanced, whose real one is made offline.
    python3 -I "$ROOT/scripts/check-keys.py" || red "$LINENO"
    python3 -I "$ROOT/scripts/check-keys-test.py" || red "$LINENO"
    # A rotated release's lineage as verify-signed.py reads it (ADR 0049, decision 3): apksigner's own output, each
    # capability and the old signer's row checked, with each fault planted.
    python3 -I "$ROOT/scripts/verify-signed.py" --self-test || red "$LINENO"
    # The proofs of the public record (ADR 0062): a second reading in Python with OpenSSL, apart from the engine's, gives
    # the verdict that the tables hold for every vector; and two tools of others, asked before, agree with the tables.
    python3 -I "$ROOT/scripts/sigsum_ref.py" --self-test || red "$LINENO"
    python3 -I "$ROOT/scripts/proof-verdicts.py" --recorded || red "$LINENO"
    # The project's list of the files it entered there, their proofs, and the list the data pack carries.
    python3 -I "$ROOT/scripts/check-published.py" --self-test || red "$LINENO"
    python3 -I "$ROOT/scripts/check-published.py" || red "$LINENO"
    # The release's entry in the record, from the offline system's requests (docs/RELEASE.md, step 8), on a made-up release.
    "$ROOT/scripts/log-submit.sh" --self-test || red "$LINENO"
    # The monitor of the public logs (.github/workflows/log-monitor.yml), against logs of the test's own that lie.
    python3 -I "$ROOT/scripts/log-monitor.py" --self-test || red "$LINENO"
    # The split backup of the signing keys (ADR 0049, decision 4): fixed vectors and round trips of key-shares.mjs, with
    # the vendored library it pins. Node is the one the offline system carries too (Debian's nodejs).
    if command -v node >/dev/null; then
        node "$ROOT/scripts/key-shares-test.mjs" || red "$LINENO"
    else
        echo "no node here: scripts/key-shares-test.mjs needs Node.js" >&2
        failed=1
    fi
    # What the public documents say, against the code and the record (ADR 0039), and the check's own test.
    python3 -I "$ROOT/scripts/check-truth.py" || red "$LINENO"
    python3 -I "$ROOT/scripts/check-truth-test.py" || red "$LINENO"
    # The screens' accessibility check measures what it is for: contrast as ATF does, the raw capture, large text and
    # the keyboard walk, on made-up screens (docs/ACCESSIBILITY.md).
    python3 -I "$ROOT/scripts/a11y-check-test.py" || red "$LINENO"
    # The per-tool guides for proxy mode against the table of tools and the network part's strings (W8, part 3b), and
    # the check's own test; build-site.sh below writes their pages from the same data.
    python3 -I "$ROOT/scripts/guides.py" || red "$LINENO"
    python3 -I "$ROOT/scripts/guides.py" --self-test || red "$LINENO"
    # The page "Your number and your SIM" (ADR 0050): every claim with its source and the day it was read, the same words in
    # the app and on the website, and the check's own test.
    python3 -I "$ROOT/scripts/number-page.py" || red "$LINENO"
    python3 -I "$ROOT/scripts/number-page.py" --self-test || red "$LINENO"
    # The page "Is this VPN app genuine?" (ADR 0018): its rows from data/app-signers, and the words each needs.
    python3 -I "$ROOT/scripts/genuine-page.py" || red "$LINENO"
    python3 -I "$ROOT/scripts/genuine-page.py" --self-test || red "$LINENO"
    # The judge of the SIM's card on an emulator (scripts/verify-sim.sh): right cards pass, and wrong ones do not.
    python3 -I "$ROOT/scripts/sim-card.py" --self-test || red "$LINENO"
    # The phone makers' battery guides of Advanced's setup checklist (W9, part 2): every step with its source and licence.
    python3 -I "$ROOT/scripts/battery-guides.py" || red "$LINENO"
    python3 -I "$ROOT/scripts/battery-guides.py" --self-test || red "$LINENO"
    # Android's own labels (ADR 0054): the rows of data/android-labels and every android_label_* fallback, in eight
    # languages, against AOSP's text as scripts/testdata/android-labels-aosp.tsv records it, and the check's own test.
    python3 -I "$ROOT/scripts/android-labels.py" || red "$LINENO"
    python3 -I "$ROOT/scripts/android-labels.py" --self-test || red "$LINENO"
    # Telegram's ranges' fetcher refuses too wide a range (ADR 0052, fix round).
    python3 -I "$ROOT/data/messengers/update.py" --self-test || red "$LINENO"
    python3 -I "$ROOT/data/app-signers/update.py" --self-test || red "$LINENO"
    # What a translation can break without anyone reading it (ADR 0030).
    python3 -I "$ROOT/scripts/check-translations.py" || red "$LINENO"
    # The emulator checks read "Now" from the screen with now-screen.py, which must see a row's places.
    python3 -I "$ROOT/scripts/now-screen.py" --self-test || red "$LINENO"
    # What verify-sends.sh sends and reads: the hello that names a place, and the sentences found by their strings.
    python3 -I "$ROOT/scripts/sends-lab.py" --self-test || red "$LINENO"
    # How long the emulator's Wi-Fi stood still while the proxies check made a request, on made-up answers.
    python3 -I "$ROOT/scripts/proxy-measure/way.py" --self-test || red "$LINENO"
    # The speed budget's verdict for direct apps' names (ADR 0039), on made-up numbers: the measure itself needs the
    # public operators and runs before each release (docs/RELEASE.md).
    python3 -I "$ROOT/scripts/dns-latency.py" --self-test || red "$LINENO"
    # The A40 real-apps lab's tools (scripts/real-apps): PREREG-2b's features on synthetic traces, the lane-2 gate, the
    # call check on synthetic dumps, the pool, the cover, the crossing, the split and the aggregate; no device.
    python3 -I -B -m unittest discover -s "$ROOT/scripts/real-apps" -p 'test_*.py' || red "$LINENO"
    # The WireGuard import check finds a button on the network screen by half screens that do not fling (CI run
    # 51278494701), on a made-up list with adb stubbed: past none, at the gesture bar, at the list's foot, on a lost dump.
    "$ROOT/scripts/tap-tag-test.sh" || red "$LINENO"
    # A row of "Now" is found and tapped the same way (adb-ui.sh's tap_holding; CI run 51326479041), on the same list.
    "$ROOT/scripts/tap-holding-test.sh" || red "$LINENO"
    # Android's own focus record says where its input has no window for the screen in front (adb-ui.sh's focus_waits; CI
    # run 51682613265, Android 15) and when the home screen has settled after a restart, on lines kept from the runs.
    "$ROOT/scripts/input-focus-test.sh" || red "$LINENO"
    # The emulator checks ask in one way whether a tunnel is up (adb-ui.sh's vpn_is_up), where one look decides and the
    # failure says what it read (CI run 51326479041): with an adb made up for the test, and no script asking its own way.
    "$ROOT/scripts/vpn-up-test.sh" || red "$LINENO"
    # The emulator checks read a screen whole before they search it (adb-ui.sh's screen_has, has_id, selected_id), with an adb
    # that writes in two parts.
    "$ROOT/scripts/screen-has-test.sh" || red "$LINENO"
    "$ROOT/scripts/in-recents-test.sh" || red "$LINENO"
    "$ROOT/scripts/process-over-test.sh" || red "$LINENO"
    # The steps of "Only Oblivious DoH" that the review of 2026-12-26 found no phone had seen fail on a phone that says nothing, or
    # too much, or that cannot be read: with a phone made up for the test and a fault of its own each time. Half a minute.
    "$ROOT/scripts/only-odoh-test.sh" || red "$LINENO"
    # What the page "This app does not work" says that Datapavan saw (ADR 0073), as the chain's second check reads it: on screens made up for the test; and
    # the four servers that an app tries there.
    "$ROOT/scripts/app-account-test.sh" || red "$LINENO"
    python3 -I "$ROOT/scripts/account-lab.py" --self-test || red "$LINENO"
    # An element is tapped once it is whole on the screen (adb-ui.sh's tap_whole_id), one that the dump has with an empty place
    # below the foot among them (CI run 52101487227).
    "$ROOT/scripts/tap-whole-test.sh" || red "$LINENO"
    # The proxies check makes a request again only where the emulator's Wi-Fi itself stood still while it ran, and never
    # hides the engine's own failure (CI run 51799159416): with an adb and a fixture made up for the test.
    "$ROOT/scripts/over-wifi-test.sh" || red "$LINENO"
    # The onboarding check taps the "Datapavan" tile once SystemUI shows it as its service drew it (CI run 51376831548), on
    # looks at the panel made up for the test.
    "$ROOT/scripts/tile-shown-test.sh" || red "$LINENO"
    "$ROOT/scripts/kept-files-test.sh" || red "$LINENO"
    # The emulator checks that need root ask for it in one way (adb-ui.sh's adb_as_root), which reads adb's shell and not
    # what adb root returned (CI runs 51237755030 and 51278494701): with an adb made up for the test.
    "$ROOT/scripts/adb-root-test.sh" || red "$LINENO"
    # The emulator checks unlock a phone by its PIN in one way (adb-ui.sh's unlock_by_pin), which sees it unlocked and gets
    # past a keyguard Android left on its way out (CI run 51297487823): with a phone made up for the test.
    "$ROOT/scripts/unlock-test.sh" || red "$LINENO"
    # The emulator checks find the ports of this computer their test servers take free before they start.
    "$ROOT/scripts/host-ports.sh" --self-test || red "$LINENO"
    # The pre-push check of the lab images' packages reads every Dockerfile: one it cannot read fails here, in CI,
    # rather than going unchecked before a push (check.sh prepush).
    python3 -I "$ROOT/scripts/lab-pins.py" --self-test || red "$LINENO"
    # The release's gates that need no build (ADR 0039, gate 5; ADR 0043): the SBOM's check on made-up inputs, where a
    # library added to one edition fails until it is listed (the real classpath's check runs in the android gates), the
    # hash comparison's own test with a planted difference, and the shell scripts' syntax; and every action of every
    # workflow pinned by a full commit SHA.
    python3 -I "$ROOT/scripts/sbom.py" --self-test || red "$LINENO"
    python3 -I "$ROOT/scripts/compare-hashes.py" --self-test || red "$LINENO"
    # What F-Droid's scanner refuses in the source, against each edition's recipe, before a tag and not on its day (v0.2.2).
    python3 -I "$ROOT/scripts/fdroid-scan.py" --self-test || red "$LINENO"
    python3 -I "$ROOT/scripts/fdroid-scan.py" || red "$LINENO"
    # The A56 battery windows' script reads dumps in the forms of Android 11 and 17 (docs/battery-windows.md): its parsing, on made-up dumps.
    "$ROOT/scripts/battery-window.sh" --self-test || red "$LINENO"
    # The network part's memory (W9 part 4): reading `dumpsys meminfo` in the forms of Android 11 (the A40's) and 15 and
    # with a "Swap Dirty" column, the medians, the baseline's rule (a rise, another image not compared, an environment
    # value not read, the ratchet), the return after the load, the screen-open bursts' re-run, and the relative gate's
    # exact rank-sum p-values and Holm's correction, on made-up runs; the wait at `open` (BH1), its decisions, report
    # and verdicts, and the shell's loop with adb stubbed; and the baseline beside the scripts readable.
    python3 -I "$ROOT/scripts/network-memory.py" --self-test || red "$LINENO"
    "$ROOT/scripts/network-memory.sh" --self-test || red "$LINENO"
    python3 -I - "$ROOT/scripts/testdata/network-memory-baseline.tsv" <<'PY' || red "$LINENO"
import importlib.util, sys
spec = importlib.util.spec_from_file_location("network_memory", sys.argv[1].rsplit("/testdata/", 1)[0] + "/network-memory.py")
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)
rows = module.read_baseline(sys.argv[1])
missing = [p for p in module.GATED_POINTS if (p, "footprint") not in rows]
if missing:
    sys.exit(f"the network part's memory baseline has no footprint at {missing}")
PY
    local script
    for script in release-build.sh fdroid-image-build.sh fdroid-image-inner.sh battery-window.sh reproducible.sh \
        network-memory.sh verify-network-release.sh verify-signed-release.sh; do
        bash -n "$ROOT/scripts/$script" || red "$LINENO"
    done
    log_clears || red "$LINENO"
    if grep -hn 'uses:' "$ROOT"/.github/workflows/*.yml | grep -vE 'uses: [^ ]+@[0-9a-f]{40}( |$)'; then
        echo "an action in .github/workflows is not pinned by a full commit SHA (above)" >&2
        failed=1
    fi
    # The website in docs/site is what site/ builds, and it keeps the site's rules.
    "$ROOT/scripts/build-site.sh" --check || red "$LINENO"
    [ -z "$reds" ] || printf '== The data gates that are red:\n%s' "$reds" >&2
    [ "$failed" -eq 0 ]
}

# The engine in its network lab (core/net/tests/netlab.rs, ADR 0044): a real tun device in an
# unprivileged user and network namespace. A machine that cannot make one fails here, with the reason,
# rather than passing without the tests; NETLAB=skip runs the other gates and says plainly that these
# did not run.
netlab_gate() {
    echo "== Rust: the engine in its network lab"
    if [ "${NETLAB:-}" = skip ]; then
        echo "!! NETLAB=skip: the network lab tests were NOT RUN" >&2
        return 0
    fi
    local probe
    if ! probe=$(unshare --user --map-root-user --net sh -c 'ip link set lo up && ip tuntap add mode tun dev probe0' 2>&1); then
        echo "no network lab here (a user namespace with a tun device): $probe" >&2
        echo "set NETLAB=skip to run the other gates without it" >&2
        return 1
    fi
    cargo test -p datapavan-net --test netlab --locked -- --ignored
    # The packet trace against the kernel's own tap on the tunnel: its feature's one test here (packettrace.rs).
    cargo test -p datapavan-net --test netlab --locked --features lab-trace -- --ignored --exact \
        the_packet_trace_holds_what_the_tunnel_carried
}

# The lab's probe of Android's platform gaps (ADR 0048, decision 7): its apps built with the SDK's build tools
# alone, the fixture, the reference observer and its peer, the probe's three readers, and the installee the fixture
# carries without the INTERNET permission (decision 5; M1; M2's and M3's amendments), the JVM tests of
# the tools that turn a run into rows, and the README's and the pages' tables, which only the tools write, against
# results.csv.
lab_gates() {
    mkdir -p "$ROOT/build"
    # Under the lab's build lock, as lab/run.sh and lab/promote.sh build: a run copies these builds at its start.
    (
        flock 9
        echo "== Lab: the gaps probe, its peer and readers, the fixture with the installee it carries, and the reference observer and its peer build with the SDK's tools alone"
        "$ROOT/lab/gaps-probe/build.sh" >/dev/null
        "$ROOT/lab/gaps-probe/build.sh" --peer >/dev/null
        "$ROOT/lab/gaps-probe/build.sh" --reader29 >/dev/null
        "$ROOT/lab/gaps-probe/build.sh" --visible >/dev/null
        # The fixture's build builds the installee first (lab/gaps-installee/build.sh) and carries it (M3); the installers
        # control carries the fixture so built (M3's review, M-4): the installee, the fixture, then its carrier.
        "$ROOT/lab/gaps-fixture/build.sh" >/dev/null
        # The fixture for a lab phone, another app of its own sources (M6), whose build refuses what a phone's may not read.
        python3 -I "$ROOT/lab/gaps-fixture/check-phone-build.py" --self-test
        "$ROOT/lab/gaps-fixture/build.sh" --lab-phone >/dev/null
        "$ROOT/lab/gaps-probe/build.sh" --installers >/dev/null
        "$ROOT/lab/gaps-observer/build.sh" >/dev/null
        "$ROOT/lab/gaps-observer/build.sh" --peer >/dev/null
        echo "== Lab: the fixture, the installee it carries, the reference observer and its peer, and the probe's three readers hold no INTERNET permission (ADR 0048, decision 5; M1, M2, M3)"
        no_internet "$ROOT/lab/gaps-fixture/AndroidManifest.xml" "$ROOT/build/gaps-fixture/gaps-fixture.apk" "the lab's fixture"
        no_internet "$ROOT/lab/gaps-fixture/phone/AndroidManifest.xml" "$ROOT/build/gaps-fixture-lab-phone/gaps-fixture-lab-phone.apk" \
            "the lab's fixture for a phone"
        no_internet "$ROOT/lab/gaps-observer/AndroidManifest.xml" "$ROOT/build/gaps-observer/gaps-observer.apk" "the lab's reference observer"
        no_internet "$ROOT/build/gaps-probe-reader29/AndroidManifest.xml" "$ROOT/build/gaps-probe-reader29/gaps-probe-reader29.apk" \
            "the probe's reader for target SDK 29"
        no_internet "$ROOT/build/gaps-probe-visible/AndroidManifest.xml" "$ROOT/build/gaps-probe-visible/gaps-probe-visible.apk" \
            "the probe's visible control"
        no_internet "$ROOT/build/gaps-observer-peer/AndroidManifest.xml" "$ROOT/build/gaps-observer-peer/gaps-observer-peer.apk" \
            "the lab's reference observer's peer"
        no_internet "$ROOT/build/gaps-probe-installers/AndroidManifest.xml" "$ROOT/build/gaps-probe-installers/gaps-probe-installers.apk" \
            "the probe's installers control, the fixture's carrier"
        # The installee as the fixture carries it and a run installs it over adb: the copy beside the fixture's APK.
        no_internet "$ROOT/lab/gaps-installee/AndroidManifest.xml" "$ROOT/build/gaps-fixture/gaps-installee.apk" "the lab's installee"
        echo "== Lab: the gaps tools' unit tests, and the README's tables against results.csv"
        "$ROOT/lab/gaps-tools/build.sh"
    ) 9>"$ROOT/build/gaps-build.lock"
    java -cp "$ROOT/build/gaps-tools/classes" org.visadahyu.lab.gapstools.GapsTable check \
        "$ROOT/docs/platform-gaps/results.csv" "$ROOT/docs/platform-gaps/README.md"
    # The gaps' public pages, once they are in the repository: their tables and figures, and every row in a block or
    # left out by name (GapsPages).
    local pages=("$ROOT"/docs/platform-gaps/gaps/*.md)
    if [ -e "${pages[0]}" ]; then
        echo "== Lab: the gaps' pages' tables and figures against results.csv, every row shown or left out by name"
        java -cp "$ROOT/build/gaps-tools/classes" org.visadahyu.lab.gapstools.GapsPages check \
            "$ROOT/docs/platform-gaps/results.csv" "${pages[@]}"
    else
        echo "== Lab: no public pages of the gaps yet (docs/platform-gaps/gaps/*.md), so no pages' tables to check"
    fi
    echo "== Lab: the platform gaps' snapshots: published runs unchanged, each tag's sums file and results.csv as the tag holds them"
    "$ROOT/lab/gaps-tools/snapshots.sh" "$ROOT" "$ROOT/build/gaps-tools/classes"
    echo "== Lab: a snapshot's release: the same bundle twice, what it refuses, and the dataset's own check (on a throwaway clone)"
    "$ROOT/lab/gaps-tools/test-release.sh"
    echo "== Lab: lab/run.sh's and lab/promote.sh's shell paths, on a fake SDK and a throwaway repository (no emulator)"
    "$ROOT/lab/gaps-tools/test-shell.sh"
    echo "== Lab: lab/run-phone.sh's paths, a phone's run through lab/promote.sh, and what neither ever writes, on a fake phone (M6)"
    "$ROOT/lab/gaps-tools/test-phone.sh"
    echo "== Lab: lab/run-phone-attended.sh's visit, its refusals and its ends, on the fake phone with a person played (M6)"
    "$ROOT/lab/gaps-tools/test-attended.sh"
    echo "== Lab: no published run holds an address or a name of the network that ran it"
    python3 -I "$ROOT/scripts/check-lab-privacy.py" --self-test
    python3 -I "$ROOT/scripts/check-lab-privacy.py"
    echo "== Lab: lockdown's capture summary prints windows, classes and names, never an address (M4)"
    python3 -I "$ROOT/lab/lockdown-flows.py" --self-test
    python3 -I "$ROOT/lab/capture-summary.py" --self-test
    echo "== Lab: no lab app references a keepalive offload or a QUIC close-payload method (ADR 0048's lockdown, M4)"
    python3 -I "$ROOT/scripts/check-lab-offload.py" --self-test
    # Every lab APK the gate built, M4's observer and probe among them: each run installs only these builds.
    python3 -I "$ROOT/scripts/check-lab-offload.py" "$ROOT"/build/gaps-probe/gaps-probe.apk "$ROOT"/build/gaps-probe-peer/gaps-probe-peer.apk \
        "$ROOT"/build/gaps-probe-reader29/gaps-probe-reader29.apk "$ROOT"/build/gaps-probe-visible/gaps-probe-visible.apk \
        "$ROOT"/build/gaps-fixture/gaps-fixture.apk "$ROOT"/build/gaps-fixture/gaps-installee.apk \
        "$ROOT"/build/gaps-fixture-lab-phone/gaps-fixture-lab-phone.apk \
        "$ROOT"/build/gaps-probe-installers/gaps-probe-installers.apk \
        "$ROOT"/build/gaps-observer/gaps-observer.apk "$ROOT"/build/gaps-observer-peer/gaps-observer-peer.apk
    echo "== Lab: the release check's lab strings cover every lab app"
    python3 -I "$ROOT/scripts/check-lab-classes.py" --self-test --lab "$ROOT/lab"
    # BH4's spike of Android's count against the tunnel (docs/spikes/2026-12-bh4-byte-count.md): its fixture asks for nothing
    # beyond its list (its build refuses more); the check of a run, on made-up runs, each expectation broken once; the lab's
    # server, on this computer's loopback; the run script on made-up devices, a minute.
    echo "== Lab: BH4's byte fixture builds with the SDK's tools alone, and the spike's tools pass their self-tests"
    "$ROOT/lab/byte-count/fixture/build.sh" >/dev/null
    python3 -I "$ROOT/scripts/check-lab-offload.py" "$ROOT"/build/byte-fixture/*.apk
    python3 -I "$ROOT/lab/byte-count/check.py" --self-test
    python3 -I "$ROOT/lab/byte-count/product.py" --self-test
    python3 -I "$ROOT/lab/byte-count/server.py" --self-test
    "$ROOT/lab/byte-count/test-run.sh"
    bash -n "$ROOT/lab/byte-count/build.sh"
    # What leaves outside the tunnel while it is replaced or gone (lab/handover, ADR 0044; handover.yml runs it): its fixture
    # asks for nothing beyond its list (its build refuses more); the check of a run, on made-up runs, each expectation
    # broken once; the lab's server, on this computer's loopback; the run script on a made-up device, a minute.
    echo "== Lab: the handover fixture builds with the SDK's tools alone, and the handover check's tools pass their self-tests"
    "$ROOT/lab/handover/fixture/build.sh" >/dev/null
    python3 -I "$ROOT/scripts/check-lab-offload.py" "$ROOT"/build/handover-fixture/handover-fixture-routed.apk \
        "$ROOT"/build/handover-fixture/handover-fixture-straight.apk "$ROOT"/build/handover-fixture/handover-fixture-other.apk
    python3 -I "$ROOT/lab/handover/check.py" --self-test
    python3 -I "$ROOT/lab/handover/server.py" --self-test
    python3 -I "$ROOT/lab/handover/phone_setups.py" --self-test
    "$ROOT/lab/handover/test-run.sh"
    bash -n "$ROOT/lab/handover/build.sh"
    # BH2's spike of the sensor log (docs/spikes/2026-12-bh2-sensor-log.md): its fixture, built both ways, asks for nothing
    # beyond its list and its traffic names no recording (its build refuses both); the check of a run, on made-up runs; the
    # lab's peer, on this computer's loopback; the run script's syntax.
    echo "== Lab: BH2's sensor fixture builds with the SDK's tools alone, and the spike's tools pass their self-tests"
    "$ROOT/lab/sensor-fixture/build.sh" >/dev/null
    "$ROOT/lab/sensor-fixture/build.sh" --lab-phone >/dev/null
    python3 -I "$ROOT/scripts/check-lab-offload.py" "$ROOT"/build/sensor-fixture/sensor-fixture.apk \
        "$ROOT"/build/sensor-fixture/sensor-fixture-second.apk
    python3 -I "$ROOT/lab/sensor-log/check.py" --self-test
    python3 -I "$ROOT/lab/sensor-log/check_pages.py" --self-test
    python3 -I "$ROOT/lab/sensor-log/peer.py" --self-test
    bash -n "$ROOT/lab/sensor-log/run.sh"
    # The run's reading of the screen, on a made-up device: what it opens, where it gives up, what it leaves as it was.
    "$ROOT/lab/sensor-log/test-pages.sh"
    # BH3's spike of Android's record of use, by the same run and fixture (docs/spikes/2026-12-bh3-ops-record.md): the
    # check of a run, each of its expectations broken once, and its scripts' syntax.
    python3 -I "$ROOT/lab/sensor-log/check_ops.py" --self-test
    bash -n "$ROOT/lab/sensor-log/build-ops.sh"
    # Option B's runs (ADR 0058, point 9; BH8; .github/workflows/standins-spike.yml): the check of a run, each of its
    # expectations broken once, its scripts' syntax, and the workflow's jobs as its driver names them.
    echo "== Lab: option B's runs are judged by a check whose every expectation can fail"
    python3 -I "$ROOT/lab/android10-dns/b_check.py" --self-test
    bash -n "$ROOT/lab/android10-dns/b-run.sh"
    bash -n "$ROOT/lab/android10-dns/lib.sh"
    bash -n "$ROOT/lab/android10-dns/b-job.sh"
    "$ROOT/lab/android10-dns/b-job.sh" matrix all | python3 -I -m json.tool >/dev/null
    # BH3's build: whose each use was, as the product's log tells it (run.sh --record), each expectation broken once.
    python3 -I "$ROOT/lab/sensor-log/check_record.py" --self-test
    # What a question to Android costs its system process (lab/owner-descriptors): the measurement on a made-up phone,
    # each of its expectations broken once.
    python3 -I "$ROOT/lab/owner-descriptors/test_measure.py"
    bash -n "$ROOT/lab/owner-descriptors/build.sh"
    # BH10's rows of what Android records of an install (docs/spikes/2026-12-bh10-install-sources.md): the fixtures, each
    # with the permissions of its own list (their build refuses any other); the check of a run, each of its expectations
    # broken once; the scripts' syntax, the emulator's own one under sh.
    echo "== Lab: BH10's install-source fixtures build with the SDK's tools alone, and the check of a run passes its self-test"
    "$ROOT/lab/install-sources/build.sh" >/dev/null
    python3 -I "$ROOT/scripts/check-lab-offload.py" "$ROOT"/build/install-sources/store.apk \
        "$ROOT"/build/install-sources/system.apk "$ROOT"/build/install-sources/reader.apk \
        "$ROOT"/build/install-sources/app-3.apk
    python3 -I "$ROOT/lab/install-sources/check.py" --self-test
    bash -n "$ROOT/lab/install-sources/run.sh"
    bash -n "$ROOT/lab/install-sources/now.sh"
    sh -n "$ROOT/lab/install-sources/device.sh"
    # Whether an ordinary app is told on Android 10 that another app's special access changed (lab/ops-watch, ADR 0059's later
    # step; ops-watch.yml runs it): its watcher asks for no permission (its build refuses any); the check of a run, on
    # made-up runs, each expectation broken; the run script on made-up devices, half a minute.
    echo "== Lab: the ops watcher builds with the SDK's tools alone and asks for nothing, and its run's tools pass their self-tests"
    "$ROOT/lab/ops-watch/build.sh" >/dev/null
    python3 -I "$ROOT/scripts/check-lab-offload.py" "$ROOT"/build/ops-watch/ops-watch.apk \
        "$ROOT"/build/opwatch-probe-peer/opwatch-probe-peer.apk
    python3 -I "$ROOT/lab/ops-watch/check.py" --self-test
    "$ROOT/lab/ops-watch/test-run.sh"
    # BH7's spike of apps that keep a connection of their own (docs/spikes/2026-12-bh7-own-connection.md): its fixtures, built
    # both ways, ask for nothing beyond their lists (their build refuses more); their roles on this computer against the
    # lab's server; the check of a night, on made-up nights, each expectation broken once; the run script on a made-up
    # device. The servers take free ports of this computer's loopback.
    echo "== Lab: BH7's connection fixtures build with the SDK's tools alone, and the spike's tools pass their self-tests"
    "$ROOT/lab/own-connection/fixture/build.sh" --lab-phone >/dev/null
    "$ROOT/lab/own-connection/fixture/build.sh" >/dev/null
    python3 -I "$ROOT/scripts/check-lab-offload.py" "$ROOT"/build/connection-fixture/*.apk
    python3 -I "$ROOT/lab/own-connection/server.py" --self-test
    "$ROOT/lab/own-connection/fixture/test.sh"
    python3 -I "$ROOT/lab/own-connection/cases.py" --check
    python3 -I "$ROOT/lab/own-connection/check.py" --self-test
    python3 -I "$ROOT/lab/own-connection/pages.py" --self-test
    "$ROOT/lab/own-connection/test-run.sh"
    bash -n "$ROOT/lab/own-connection/build.sh"
}

# The labs' tests that no other gate ran until 2026-12-23. The two that only wait and count run side by side; the sender's comes
# after them, alone, since its chain fails where one packet left late, and beside the others on a busy computer one did. Each
# one's words are printed once it ended, and a test that says it was not run fails here.
lab_tests() {
    local said failed=0
    said=$(mktemp -d)
    lab_test_said() {
        if [ "$2" -eq 0 ] && ! grep -q 'NOT RUN' "$said/$1"; then
            echo "ok: lab/$1: $(tail -1 "$said/$1")"
        else
            echo "lab/$1 failed, or did not run whole:" >&2
            tail -60 "$said/$1" >&2
            failed=1
        fi
    }
    echo "== Lab: the shapes lab's tools and the network check's lab (quick), side by side, then the shapes lab's sender and its chain"
    "$ROOT/lab/shapes/test.sh" >"$said/shapes" 2>&1 &
    local shapes=$! check status
    "$ROOT/lab/network-check/test.sh" quick >"$said/network-check" 2>&1 &
    check=$!
    status=0; wait "$shapes" || status=$?
    lab_test_said shapes "$status"
    status=0; wait "$check" || status=$?
    lab_test_said network-check "$status"
    # The count beside the registered one, called from here and not from the lab's own test.sh, which belongs to the registration.
    status=0; python3 -B "$ROOT/lab/network-check/classifier/after/test_after.py" >"$said/network-check-after" 2>&1 || status=$?
    lab_test_said network-check-after "$status"
    status=0; "$ROOT/lab/shapes-app/test.sh" >"$said/shapes-app" 2>&1 || status=$?
    lab_test_said shapes-app "$status"
    rm -r "$said"
    [ "$failed" -eq 0 ]
}

# A lab app's manifest $1, and the APK $2 its build made, name no INTERNET permission: the fixture never uploads
# anything, the reference observer forwards nothing and opens no socket, and the probe's readers (M2, M3) and the
# installee (M3) only read.
# Their build scripts refuse the same;
# this check holds even if a script is changed. Read whole: under pipefail, a grep -q that stops reading early
# fails the pipe.
no_internet() {
    local manifest permissions
    manifest=$(cat "$1")
    permissions=$("${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}/build-tools/37.0.0/aapt2" dump permissions "$2")
    if grep -q 'android.permission.INTERNET' <<<"$manifest$permissions"; then
        echo "$3 names the INTERNET permission (ADR 0048, decision 5; M1's pre-registration)" >&2
        return 1
    fi
}

# No release build holds anything of the lab (ADR 0048, decision 1): scripts/check-lab-classes.py reads every
# release APK and bundle under $1's build outputs, every archive and dex inside them, and every release
# mapping.txt, R8's record of the original names, paired with each dex by its pg-map-id, against the classes
# compiled from lab/ and the strings of its sources. Each further argument is a release file the build must
# have made.
lab_class_check() {
    local android=${1:-$ROOT/android} sdk work standins status=0 apart=() others=()
    shift $(($# < 1 ? 0 : 1))
    sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
    work=$(mktemp -d)
    # A test folder that holds stand-ins for Android's own classes (test/android) is compiled apart and without Android's
    # own, with the lab's sources that it names: among the others a stand-in took the real class's place for every lab (CI
    # run 51913217630). The stand-ins themselves are left out.
    for standins in $(find "$ROOT/lab" -type d -path '*/test/android'); do
        apart+=("${standins%/android}")
        others+=(! -path "${standins%/android}/*")
    done
    javac --release 17 -XDsuppressNotes -nowarn -cp "$sdk/platforms/android-37.0/android.jar" \
        -d "$work/classes" $(find "$ROOT/lab" -name '*.java' "${others[@]}") >/dev/null
    for standins in "${apart[@]}"; do
        javac --release 17 -XDsuppressNotes -nowarn -implicit:class -cp "$work/none" \
            -sourcepath "$(find "$ROOT/lab" -type d -name src | paste -sd:)" -d "$work/apart" $(find "$standins" -name '*.java') >/dev/null
        rm -rf "$work/apart/android"
        cp -r "$work/apart/." "$work/classes/"
        rm -rf "$work/apart"
    done
    python3 -I "$ROOT/scripts/check-lab-classes.py" --android "$android" --lab "$ROOT/lab" --lab-classes "$work/classes" \
        --dexdump "$sdk/build-tools/37.0.0/dexdump" "$@" || status=$?
    rm -rf "$work"
    return "$status"
}

rust_gates() {
    echo "== Rust: format, lint, test, dependency policy"
    cd "$ROOT/core"
    cargo fmt --all --check
    cargo clippy --workspace --all-targets --locked -- -D warnings
    # The A40 real-apps lab's burst trace and the shapes lab's packet trace (core/net/src/engine/labtrace.rs and
    # packettrace.rs, and the JNI crate's entry for them), which only the lab's debug build turns on
    # (-Pdatapavan.labTrace=true): linted and tested here, since no other build compiles them. The network crate's whole
    # suite runs with them, since their hooks sit where every flow's bytes are counted.
    cargo clippy -p datapavan-net --all-targets --locked --features lab-trace -- -D warnings
    cargo clippy -p datapavan-network-jni --all-targets --locked --features lab-trace -- -D warnings
    # Option B's prototype (ADR 0058, point 9; core/net/src/engine/standins_b.rs and the JNI crate's entry), which only
    # the lab's debug build turns on (-Pdatapavan.standInsB=true): linted and tested here, alone and with the trace, as
    # a lab build may carry both.
    cargo clippy -p datapavan-net --all-targets --locked --features standins-b -- -D warnings
    cargo clippy -p datapavan-network-jni --all-targets --locked --features standins-b -- -D warnings
    cargo clippy -p datapavan-network-jni --all-targets --locked --features lab-trace,standins-b -- -D warnings
    # For Android through cargo-ndk, as Gradle builds the library: since W7, GotaTun's aws-lc-sys compiles C
    # for the target, which needs the NDK's clang (ADR 0035). The NDK is the version the app builds with.
    local ndk
    ndk=$(sed -n 's/^ *ndkVersion = "\(.*\)"/\1/p' "$ROOT/android/app/build.gradle.kts")
    export ANDROID_NDK_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}/ndk/$ndk"
    for abi in arm64-v8a armeabi-v7a x86_64; do
        cargo ndk -t "$abi" --platform 29 clippy --workspace --all-targets --locked -- -D warnings
        cargo ndk -t "$abi" --platform 29 clippy -p datapavan-network-jni --all-targets --locked --features lab-trace -- -D warnings
        cargo ndk -t "$abi" --platform 29 clippy -p datapavan-network-jni --all-targets --locked --features standins-b -- -D warnings
    done
    cargo test --workspace --locked
    cargo test -p datapavan-net --locked --features lab-trace
    cargo test -p datapavan-network-jni --locked --features lab-trace
    cargo test -p datapavan-net --locked --features standins-b
    cargo test -p datapavan-network-jni --locked --features standins-b
    # The fuzz crate has a lockfile of its own, which a new dependency of the engine must reach too
    # (CI's fuzz run, 2026-11-12: nix came in and only the workspace's lockfile had it).
    (cd "$ROOT/core/fuzz" && cargo metadata --locked --format-version 1 >/dev/null)
    # And its targets must still build against the engine's API, which only CI's fuzz run used to find
    # (W5's first part, 2026-11-18: the DNS cache came to take the time since start). On stable Rust a
    # check is enough; the sanitizers and cargo-fuzz stay in CI.
    echo "== Rust: the fuzz targets build against the engine"
    (cd "$ROOT/core/fuzz" && cargo check --locked --bins --quiet)
    # The fuzz crate builds the engine with option B's prototype by default (its stand-in map's target checks the floor
    # there); without it, the targets must build against main's engine too.
    (cd "$ROOT/core/fuzz" && cargo check --locked --bins --quiet --no-default-features)
    # Basic's native code (core/jni) holds no network crate (ADR 0045, decision 9): Android keeps an app
    # without INTERNET off the network, and this keeps the code from even trying. Read whole: under
    # pipefail, a grep that stops reading early fails the pipe.
    echo "== Rust: Basic's native library holds no network crate"
    local crates network
    crates=$(cargo tree --locked -p datapavan-jni -e normal --prefix none --target all | sed 's/ .*//' | sort -u)
    network=$(grep -xE 'datapavan-net|socket2|mio|tokio|nix|hyper|h2|reqwest|ureq|rustls|native-tls|openssl|quinn|smoltcp' <<<"$crates" || true)
    [ -z "$network" ] || { echo "Basic's native library depends on network crates: $network" >&2; exit 1; }
    netlab_gate
    # The licence texts of the native libraries' crates, which the APKs carry (W7's fix round, review M4): what
    # core/Cargo.lock gives, and no crate without one.
    echo "== Rust: licences/ holds the texts of every crate inside the native libraries (scripts/licences.py)"
    python3 -I "$ROOT/scripts/licences.py" --check
    # Needs network access to fetch the RustSec advisory database.
    cargo deny --locked check
}

# Fails when the library $2 in the APK $1 is missing for one of the app's ABIs or larger than $3 bytes in it.
native_budget() {
    local apk=$1 lib=$2 budget=$3 x86_64_budget=${4:-$3} abi size listing limit
    listing=$(unzip -l "$apk")
    for abi in arm64-v8a armeabi-v7a x86_64; do
        size=$(awk -v path="lib/$abi/$lib" '$4 == path {print $1}' <<<"$listing")
        [ -n "$size" ] || { echo "$apk has no lib/$abi/$lib" >&2; exit 1; }
        limit=$budget
        [ "$abi" != x86_64 ] || limit=$x86_64_budget
        echo "  $abi: $size bytes (budget $limit)"
        [ "$size" -le "$limit" ] || { echo "lib/$abi/$lib is $size bytes, over its budget of $limit" >&2; exit 1; }
    done
}

# Fails unless the network part's library $2 in the release APK $1 keeps its unwind tables as the size pass left them
# (ADR 0053): x86_64's is linked without their index (core/network-jni/build.rs), so a crash's tombstone finds the
# tables through the section headers alone, and nothing may strip those; arm64-v8a's keeps the index. $3 is the NDK.
unwind_tables() {
    local apk=$1 lib=$2 readelf="$3/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf" work sections segments
    work=$(mktemp -d)
    unzip -p "$apk" "lib/x86_64/$lib" >"$work/x86_64.so"
    unzip -p "$apk" "lib/arm64-v8a/$lib" >"$work/arm64-v8a.so"
    sections=$("$readelf" -SW "$work/x86_64.so")
    segments=$("$readelf" -lW "$work/x86_64.so")
    grep -qE ' \.eh_frame +PROGBITS' <<<"$sections" || { echo "lib/x86_64/$lib has no .eh_frame section" >&2; exit 1; }
    ! grep -q GNU_EH_FRAME <<<"$segments" || { echo "lib/x86_64/$lib has its unwind index again" >&2; exit 1; }
    segments=$("$readelf" -lW "$work/arm64-v8a.so")
    grep -q GNU_EH_FRAME <<<"$segments" || { echo "lib/arm64-v8a/$lib has lost its unwind index" >&2; exit 1; }
    rm -rf "$work"
    echo "  x86_64: .eh_frame, read through the section headers, no index; arm64-v8a: .eh_frame with its index"
}

# Fails when a native library of the APK $1, $2 on each ABI, names crates.io's sources by their directory: both
# native tasks remap it to /c (the cold paths' third pass, ADR 0053), and a cargo that named the directory otherwise
# would bring back about 5.6 KB per ABI unseen. Read from a file, not a pipe that grep could close early.
registry_paths() {
    local apk=$1 lib=$2 abi work
    work=$(mktemp -d)
    for abi in arm64-v8a armeabi-v7a x86_64; do
        unzip -p "$apk" "lib/$abi/$lib" >"$work/lib.so" 2>/dev/null || true
        [ -s "$work/lib.so" ] || { echo "$apk has no lib/$abi/$lib" >&2; exit 1; }
        ! grep -qaF /cargo/registry/src/index.crates.io- "$work/lib.so" ||
            { echo "lib/$abi/$lib names crates.io's sources by their directory: the remap to /c is lost" >&2; exit 1; }
    done
    rm -rf "$work"
    echo "  $(basename "$apk"): $lib, crates.io's sources as /c on every ABI"
}

# Fails when the APK $1 does not carry, under assets/licences/, each of the files $2... as the repository has
# them (NOTICE, W7's fix round, review M4).
licence_texts() {
    local apk=$1 file
    shift
    for file in "$@"; do
        cmp -s <(unzip -p "$apk" "assets/licences/$(basename "$file")") "$ROOT/$file" ||
            { echo "$apk does not carry $file as assets/licences/$(basename "$file")" >&2; exit 1; }
    done
    echo "  $(basename "$apk"): $*"
}

# Fails when a release APK or bundle among $@ declares <profileable>: on a user build a profiler could then attach to
# the release on any phone. A diagnostic variant for heapprofd may be profileable; it never reaches a release, and its
# numbers are not the release's (W9 part 4, the network part's memory; audit finding 7). An APK's manifest is read
# with aapt2; a bundle's is a protocol buffer whose element names are plain strings.
not_profileable() {
    local tools file manifest
    tools=$(find "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}/build-tools" -maxdepth 1 -mindepth 1 -type d | sort -V | tail -1)
    for file in "$@"; do
        case $file in
            *.apk) manifest=$("$tools/aapt2" dump xmltree --file AndroidManifest.xml "$file") ;;
            *.aab) manifest=$(unzip -p "$file" base/manifest/AndroidManifest.xml | tr -c '[:print:]' '\n') ;;
            *) echo "not_profileable: $file is neither an APK nor a bundle" >&2; exit 1 ;;
        esac
        grep -q 'application' <<<"$manifest" || { echo "no manifest could be read from $file" >&2; exit 1; }
        if grep -qi 'profileable' <<<"$manifest"; then
            echo "$file is profileable: a release never is (W9 part 4)" >&2
            exit 1
        fi
        echo "  ${file#"$ROOT/"}: not profileable"
    done
}

# What reads the sources alone, whichever edition is built.
android_source_gates() {
    echo "== Android: plain English strings (scripts/plain-language.py)"
    python3 -I "$ROOT/scripts/plain-language.py" "$ROOT/android/app/src/main/res/values/strings.xml"
    python3 -I "$ROOT/scripts/plain-language.py" "$ROOT/android/network/src/main/res/values/strings.xml"
    # The shared module's strings, checked from their untranslated file until round B moved them here (W9 part 4).
    python3 -I "$ROOT/scripts/plain-language.py" "$ROOT/android/shared/src/main/res/values/strings.xml"
    # Strings in English only until ADR 0030's translation and review moves them into strings.xml.
    for pending in "$ROOT"/android/*/src/main/res/values/strings_untranslated.xml; do
        [ ! -f "$pending" ] || python3 -I "$ROOT/scripts/plain-language.py" "$pending"
    done
    # Every copy to the clipboard goes through SensitiveCopy, which marks it sensitive under ADR 0047's profile and a
    # secret always (W9, part 1, decision 7): the platform's clipboard is reached in SensitiveCopy.kt alone, and
    # Compose's (a selection's or a text field's Copy) in ProtectedContent.kt alone, which hands every screen one that
    # copies through SensitiveCopy (review C3 and K9). Kotlin and Java, the build folders aside by name. Read from a
    # file list, not a pipe that grep could close early.
    # No permission of the editions' own, so that a key rotation takes from a key that leaked every capability but
    # installed data, on each phone that installs the rotated release (ADR 0049, decision 3, as decided on
    # 2026-11-30): receivers registered at run time take only protected system broadcasts, through
    # SystemBroadcasts.kt alone; the release APKs are checked below.
    echo "== Android: receivers registered at run time take only protected system broadcasts (scripts/check-receivers.py)"
    python3 -I "$ROOT/scripts/check-receivers.py"
    python3 -I "$ROOT/scripts/check-receivers.py" --self-test
    echo "== Android: the record of each app's last use is read in one place, one operation a call (scripts/check-record.py)"
    python3 -I "$ROOT/scripts/check-record.py"
    python3 -I "$ROOT/scripts/check-record.py" --self-test
    echo "== Android: the clipboard is written in one place (shared/.../safety/SensitiveCopy.kt)"
    local copies clipboards safety="android/shared/src/main/java/org/visadahyu/datapavan/safety"
    local excluded=(--exclude-dir=build --exclude-dir=build-advanced --exclude-dir=.gradle --exclude-dir=.gradle-advanced)
    copies=$(grep -rl --include='*.kt' --include='*.java' "${excluded[@]}" 'setPrimaryClip' "$ROOT/android" | sed "s|^$ROOT/||" | sort || true)
    if [ "$copies" != "$safety/SensitiveCopy.kt" ]; then
        echo "setPrimaryClip outside SensitiveCopy.kt: $copies" >&2
        exit 1
    fi
    clipboards=$(grep -rlE --include='*.kt' --include='*.java' "${excluded[@]}" \
        'ClipboardManager(::|\.)class|CLIPBOARD_SERVICE|LocalClipboard|nativeClipboard|setClipEntry|clipboardManager' "$ROOT/android" |
        sed "s|^$ROOT/||" | sort || true)
    if [ "$clipboards" != "$(printf '%s\n' "$safety/ProtectedContent.kt" "$safety/SensitiveCopy.kt")" ]; then
        echo "The clipboard reached outside SensitiveCopy.kt and ProtectedContent.kt: $clipboards" >&2
        exit 1
    fi
    # Every text goes through its module's own Text, which marks it with the language its strings are in, so that
    # TalkBack reads it with that language's voice when the phone speaks another (the accessibility unit, part 2):
    # Material's own Text is reached in those three files alone, and in Settings for each language's name in its own
    # language. W9 part 4's round B walk found six files that imported it directly once their strings were translated.
    echo "== Android: texts go through each module's own Text (the language TalkBack reads them in)"
    local texts expected
    texts=$(grep -rlE --include='*.kt' "${excluded[@]}" \
        'androidx\.compose\.(material3?\.(Text([^A-Za-z0-9_]|$)|\*)|foundation\.text\.(BasicText|ClickableText)([^A-Za-z0-9_]|$))' "$ROOT/android" |
        sed "s|^$ROOT/||" | sort || true)
    expected=$(printf '%s\n' android/app/src/main/java/org/visadahyu/datapavan/ui/Settings.kt \
        android/app/src/main/java/org/visadahyu/datapavan/ui/Text.kt \
        android/network/src/main/java/org/visadahyu/datapavan/network/ui/Text.kt \
        "$safety/SafetyText.kt" | sort)
    if [ "$texts" != "$expected" ]; then
        echo "Material's Text used outside each module's own Text: $(comm -23 <(printf '%s\n' "$texts") <(printf '%s\n' "$expected") | tr '\n' ' ')" >&2
        echo "Expected to use it and does not (update this list): $(comm -13 <(printf '%s\n' "$texts") <(printf '%s\n' "$expected") | tr '\n' ' ')" >&2
        exit 1
    fi
    echo "== Android: the network part's colours are the audit app's (network/.../ui/Theme.kt)"
    diff <(grep -o 'Color(0x[0-9A-F]*)' "$ROOT/android/app/src/main/java/org/visadahyu/datapavan/ui/Theme.kt") \
        <(grep -o 'Color(0x[0-9A-F]*)' "$ROOT/android/network/src/main/java/org/visadahyu/datapavan/network/ui/Theme.kt")
}

basic_builds() {
    # Basic for Google Play shares Basic's build directory, so it goes first and Basic's own build writes over it. Until
    # BH3 no gate built it before the release's own build (ADR 0060: it never reads the record of use).
    echo "== Android: Basic for Google Play: its allowlist, and nothing in its APK that reads the record of use (ADR 0060)"
    cd "$ROOT/android"
    ./gradlew --no-daemon --stacktrace -Pdatapavan.edition=play :app:verifyApkRelease
    python3 -I "$ROOT/scripts/check-record.py" --absent "$ROOT/android/app/build/outputs/apk/release/app-release-unsigned.apk"
    echo "== Android: lint, unit tests, APK and bundle builds of Basic, its allowlist, native-library check"
    ./gradlew --no-daemon --stacktrace \
        lintDebug lintRelease testDebugUnitTest \
        assembleDebug assembleRelease bundleRelease \
        verifyApkDebug verifyApkRelease
}

advanced_builds() {
    # Advanced builds in android/app/build-advanced, with a task history of its own; lint covers the network part's
    # library through the app.
    echo "== Android: lint, APK and bundle builds of Advanced, its allowlist, native-library check (ADR 0045)"
    cd "$ROOT/android"
    ./gradlew --no-daemon --stacktrace -Pdatapavan.edition=advanced --project-cache-dir .gradle-advanced \
        :app:lintDebug :app:lintRelease :app:testDebugUnitTest \
        :app:assembleDebug :app:assembleRelease :app:bundleRelease \
        :app:verifyApkDebug :app:verifyApkRelease
}

# The gates of the editions named, basic or advanced or both: their builds, then what is read out of the release APKs and
# bundles these made. CI gives each edition a runner of its own (since 2026-12-27, when both editions and the engine one
# after another reached the build job's 45 minutes); here `check.sh android` takes both.
android_gates() {
    local edition out="$ROOT/android/app" apks=() bundles=() made=()
    for edition in "$@"; do
        case $edition in
            basic)
                android_source_gates
                basic_builds
                edition=$out/build/outputs
                ;;
            advanced)
                advanced_builds
                edition=$out/build-advanced/outputs
                ;;
            *) echo "no edition named $edition" >&2; exit 2 ;;
        esac
        apks+=("$edition/apk/release/app-release-unsigned.apk")
        bundles+=("$edition/bundle/release/app-release.aab")
        made+=("$edition/apk/release/app-release-unsigned.apk" "$edition/bundle/release/app-release.aab" "$edition/mapping/release/mapping.txt")
    done
    echo "== Android: no release APK defines or uses a permission of its own (ADR 0049)"
    python3 -I "$ROOT/scripts/check-receivers.py" --apk "${apks[@]}"
    echo "== Android: the record of each app's last use is read by one call of each kind in each release APK (ADR 0060)"
    python3 -I "$ROOT/scripts/check-record.py" --apk "${apks[@]}"
    echo "== Android: no release APK or bundle is profileable (W9 part 4, the network part's memory)"
    not_profileable "${apks[@]}" "${bundles[@]}"
    # The table of the Java and Kotlin libraries comes along with the licence texts, held by the build to each variant's
    # classpath (checkJvmComponents): the licence screen reads its list from these files (W7, part 2).
    for edition in "$@"; do
        "${edition}_release_gates"
    done
    echo "== Android: no release APK or bundle holds a class or a package of the lab (ADR 0048)"
    lab_class_check "$ROOT/android" "${made[@]}"
}

basic_release_gates() {
    local apk="$ROOT/android/app/build/outputs/apk/release/app-release-unsigned.apk"
    echo "== Android: Basic's native library names crates.io's sources by the short remap (ADR 0053, the third pass)"
    registry_paths "$apk" libdatapavan.so
    echo "== Android: Basic's release APK carries NOTICE, its native library's licence texts and its libraries' table (licences/)"
    licence_texts "$apk" NOTICE LICENSE licences/native-core.txt licences/jvm-components.tsv
}

advanced_release_gates() {
    local apk="$ROOT/android/app/build-advanced/outputs/apk/release/app-release-unsigned.apk"
    # The network part's native library, as Advanced's release APK ships it (stripped), stays within its budget per ABI:
    # 2 MB, set by the maintainer on 2026-11-19 after W7's spike measured 1.22 to 1.59 MB today and about 1.35 to
    # 1.80 with WireGuard's core (ADR 0035, question 3; VPN.md). Nothing held the earlier target of 1 MB, and the
    # library grew past it unnoticed.
    # x86_64's is 2.25 MB since 2026-12-09 (the maintainer, «x86_64 روی 2.25»), when ADR 0058's build brought it to
    # 2,126,160 bytes: x86_64 serves emulators and a few Chromebooks, and the phones' ABIs keep 2 MB.
    echo "== Android: the network part's native library within 2 MB on arm64 and armv7, 2.25 MB on x86_64 (ADR 0035)"
    native_budget "$apk" libdatapavan_network.so 2097152 2359296
    echo "== Android: the network part's unwind tables, for tombstones (ADR 0053, the size pass)"
    unwind_tables "$apk" libdatapavan_network.so \
        "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}/ndk/$(sed -n 's/^ *ndkVersion = "\(.*\)"/\1/p' "$ROOT/android/app/build.gradle.kts")"
    echo "== Android: the network part's native library names crates.io's sources by the short remap (ADR 0053, the third pass)"
    registry_paths "$apk" libdatapavan_network.so
    echo "== Android: Advanced's release APK carries NOTICE, its native libraries' licence texts and its libraries' table (licences/)"
    licence_texts "$apk" NOTICE LICENSE licences/native-core.txt licences/native-network.txt licences/MPL-2.0.txt \
        licences/gotatun-BSD-3-Clause.txt licences/jvm-components.tsv
}

# The release's software bill of materials, one per edition, against the classpaths the builds just wrote (ADR 0039,
# gate 5): a library added to one edition fails until it is listed; the files themselves are made at the release.
bills_gate() {
    echo "== Android: each edition's software bill of materials (CycloneDX 1.6) against its classpath (scripts/sbom.py)"
    python3 -I "$ROOT/scripts/sbom.py" --check
}

# Gradle's plugins and the external modules of every configuration Gradle can resolve, of both editions, resolved and
# fetched where missing, with nothing built (scripts/prepush-resolve.init.gradle.kts). Its arguments go to both runs.
# The libraries read no edition, so Advanced's run resolves only the app, whose graph takes the network part.
gradle_resolve() {
    local init="$ROOT/scripts/prepush-resolve.init.gradle.kts"
    (cd "$ROOT/android" &&
        ./gradlew --no-daemon --quiet --no-configuration-cache --init-script "$init" "$@" prepushResolve &&
        ./gradlew --no-daemon --quiet --no-configuration-cache --init-script "$init" "$@" \
            -Pdatapavan.edition=advanced --project-cache-dir .gradle-advanced :app:prepushResolve)
}

# What each repository answers now for the modules that the failed resolution in the file $1 names: Gradle reports a
# plugin's marker as "not found" whatever the repository answered, at every log level, so the run asks the two itself
# (a HEAD of each module's POM: an HTTP status, the address that gave it, the time), and Google's mirror of Maven
# Central, which the release workflow turns to when Maven Central fails it.
repository_answers() {
    local coordinates coordinate group artifact version base url
    coordinates=$(grep -oE "(plugin artifact '|Could not (find|resolve) )[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:[A-Za-z0-9_.+-]+" "$1" |
        grep -oE "[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:[A-Za-z0-9_.+-]+$" | sed 's/\.$//' | sort -u | head -n 5 || true)
    for coordinate in $coordinates; do
        IFS=: read -r group artifact version <<<"$coordinate"
        for base in https://dl.google.com/dl/android/maven2 https://repo.maven.apache.org/maven2 \
            https://maven-central.storage-download.googleapis.com/maven2; do
            url="$base/${group//.//}/$artifact/$version/$artifact-$version.pom"
            echo "  $url: $(curl -sS -o /dev/null -I --max-time 20 -w '%{http_code} from %{remote_ip} in %{time_total} s' "$url" 2>&1 || true)" >&2
        done
    done
}

# The editions' parts of CI's build, before their gates: what they resolve, fetched first and tried up to three times, so that a
# repository's blip during the run (the Compose plugin's marker, docs/ci-flakes.md) is retried where it happens, with a
# warning on the run, rather than failing a gate. Three tries 30 s apart did not ride out the marker's fourth failure,
# so the waits are 60 s, then 180 s. The second try asks again only for what is missing, since an error answer is not
# kept and a refresh would ask again for every module, which a rate limit would only make worse; the third asks the
# repositories again for everything, since Gradle keeps a 404 as "missing". After each failed try the run says what the
# repositories answer for the modules it names (repository_answers). In the weekly run of main it also fills the cache
# entry that main saves with every module of both editions.
resolve_gate() {
    echo "== Android: Gradle's plugins and dependencies of both editions, resolved before the gates"
    local try wait log
    log=$(mktemp)
    for try in 1 2 3; do
        if [ "$try" -lt 3 ]; then
            gradle_resolve >"$log" 2>&1 && break
        else
            gradle_resolve --refresh-dependencies >"$log" 2>&1 && break
        fi
        cat "$log" >&2
        echo "What the repositories answer now:" >&2
        repository_answers "$log"
        if [ "$try" -eq 3 ]; then
            rm -f "$log"
            echo "Gradle's plugins and dependencies did not resolve in three tries" >&2
            return 1
        fi
        wait=$((try == 1 ? 60 : 180))
        echo "${GITHUB_ACTIONS:+::warning::}Gradle's plugins and dependencies did not resolve (try $try of 3): again in $wait s" >&2
        sleep "$wait"
    done
    cat "$log"
    rm -f "$log"
}

# Right before a push, three things CI's run will fetch from outside that can move while nothing in the repository
# changes. What each part finds: a new RustSec advisory or a yanked crate (cargo-deny, CI's failure of 2026-11-24); a lab
# pin the image's sources do not hold, before CI meets it (Alpine dropped one that day; the labs now read fixed Debian
# snapshots, so this finds a pin edited wrong, or the snapshot service down); a plugin or a library the repositories do
# not give now. A blip of a repository during CI's own run is beyond it: resolve_gate retries Gradle's in CI. Left out,
# most fixed by a checksum or a digest and so able to blip but not to drift: lint's Play SDK Index, which CI's lint reads;
# what the lab images' build stages fetch (odoh-server-go's git clone at a commit, which can drift if its
# history is rewritten, the crates and Go modules) and their base images; the Android SDK's packages, Gradle's
# distribution, the Rust toolchain and the emulator's system image.
prepush_gates() {
    local failed=0
    # CI's own command at CI's own version, its warnings of crates in two versions left to CI's log: the advisory
    # database's format moves, and two versions of cargo-deny can read it differently.
    echo "== Pre-push: cargo-deny as CI runs it, its advisory database and crates.io's yanked list fetched afresh"
    local want have
    want=$(sed -n 's/^ *CARGO_DENY_VERSION: "\(.*\)"$/\1/p' "$ROOT/.github/workflows/ci.yml")
    have=$(cargo deny --version 2>/dev/null || true)
    have=${have#cargo-deny }
    if [ -z "$want" ] || [ "$have" != "$want" ]; then
        echo "cargo-deny is ${have:-missing} here and ${want:-not named} in CI (ci.yml's CARGO_DENY_VERSION):" \
            "cargo install cargo-deny --version $want --locked" >&2
        failed=1
    else
        (cd "$ROOT/core" && cargo deny --log-level error --locked check) || failed=1
    fi
    echo "== Pre-push: every lab image's install steps, run as written with the installs simulated (scripts/lab-pins.py)"
    if [ "${LABPINS:-}" = skip ]; then
        echo "!! LABPINS=skip: the lab images' packages were NOT CHECKED" >&2
    else
        python3 -I "$ROOT/scripts/lab-pins.py" || failed=1
    fi
    # Asked of the repositories again, never answered from the cache alone, which would pass here whatever they hold.
    echo "== Pre-push: Gradle's plugins and dependencies, Basic and Advanced, asked of the repositories again"
    gradle_resolve --refresh-dependencies || failed=1
    [ "$failed" -eq 0 ]
}

case "$WHAT" in
    rust) rust_gates ;;
    android) android_gates basic advanced; bills_gate ;;
    android-basic) android_gates basic ;;
    android-advanced) android_gates advanced ;;
    bills) bills_gate ;;
    data) data_gates ;;
    lab) lab_gates ;;
    labtests) lab_tests ;;
    wglab)
        echo "== Rust: the engine's WireGuard against the kernel's and wireguard-go (scripts/wglab.sh)"
        "$ROOT/scripts/wglab.sh"
        ;;
    resolve) resolve_gate ;;
    prepush) prepush_gates ;;
    all) data_gates; lab_gates; lab_tests; rust_gates; android_gates basic advanced; bills_gate ;;
    *) echo "usage: $0 [all|rust|android|android-basic|android-advanced|bills|data|lab|labtests|wglab|resolve|prepush]" >&2; exit 2 ;;
esac

echo "== all requested gates passed"

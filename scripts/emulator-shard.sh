#!/usr/bin/env bash
# The emulator checks in shards, each for an emulator of its own: CI runs one job per shard and Android version
# (scripts/ci-scope.sh's matrix: Android 15, and 10, 12 and 14 in its versions lane), and
# scripts/emulator-shards.sh runs them on local emulators side by side. Which check is in which shard is
# written only here. Each shard starts on a freshly booted emulator and installs what it tests; within a
# shard the checks run in this order, each resetting what it changed, as they did in one job before
# 2026-11-14.
#
#   scripts/emulator-shard.sh list [ANDROID]
#                                        the shards of Android 15, or of that version, one per line: every version's,
#                                        and after them its own alone
#   scripts/emulator-shard.sh check      only says whether the device in ANDROID_SERIAL may run a shard,
#                                        reading two of its properties and nothing else
#   scripts/emulator-shard.sh checks <shard>
#                                        the shard's checks, one per line
#   scripts/emulator-shard.sh zone       the time zone for an emulator booted now (below)
#   scripts/emulator-shard.sh <shard>    runs the shard's checks on the device in ANDROID_SERIAL
#   scripts/emulator-shard.sh <shard>:<check>[,<check>...]
#                                        runs only those checks of the shard, in the shard's order, as the
#                                        shard runs them: one check measured alone, as network:verify-activity.sh;
#                                        a check that relies on an earlier one is named with it, as
#                                        audit-data:smoke.sh,verify-plan.sh
#
# Each check's time is logged. A check that fails keeps its evidence (scripts/adb-ui.sh's keep_evidence: the screen,
# the task stack, the windows, the log) in build/emulator-shards/evidence/<run>/<shard>/, the run named by
# EVIDENCE_RUN (scripts/emulator-shards.sh sets one for all its shards) or by the time the shard starts; CI uploads
# that folder when a shard fails (docs/ci-flakes.md, "What a failed check keeps").
#
# The device's day must not end during a shard: the connection log files its records by the device's local day, and
# the history opens at it. So the emulator is booted in the time zone that puts its local time nearest midday
# ("zone", read by scripts/emulator-shards.sh and by CI's emulator step), which leaves a shard about eleven hours, and
# each check that reads the device's day fails, named, if its midnight is less than two hours away (adb-ui.sh's
# check_day_guard).
#
# The shard fails, naming it, when either edition crashed on its emulator since the shard began, after its last check
# whatever that check's result (shard_crashes): each check reads its own window, from its start to its last step, and
# this one also holds the checks' cleanups and the time between checks (docs/ci-flakes.md, "A check keeps the crash
# buffer").
#
# A shard installs apps, changes settings, sets a PIN and taps: it runs only on an emulator, named by its
# serial (ANDROID_SERIAL=emulator-NNNN) and saying so itself, never on a phone or on "the only device adb
# sees", since a phone may be attached beside the emulators.
#
# The APKs come from the build (scripts/check.sh android, or CI's build): Basic's and Advanced's debug
# builds and Advanced's unsigned release build, at Gradle's output paths.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# Its log helpers (log_mark, no_crash_since); sourcing it changes nothing else.
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
# shellcheck source=scripts/emulator-networks.sh
. "$ROOT/scripts/emulator-networks.sh"
SHARDS="network chain chain-off activity audit audit-data screens dns proxies second blocking locked-import profile onboarding wireguard"

# The shards of Android version $1, one per line: every version's, and Android 10's own, which is about an error that only
# that version has.
shards_of() {
    tr ' ' '\n' <<<"$SHARDS"
    [ "$1" != 10 ] || echo owners
}

# The checks of shard $1, in order.
checks_of() {
    case $1 in
        # The network part in Datapavan Advanced: its smoke test, which installs it, the fields its user types in against the
        # keyboard, and its engine end to end.
        network) echo smoke-network.sh verify-fields.sh verify-network.sh ;;
        # Its chaining through a test tool, which walks the long network screen some twenty times: out of the network shard since
        # CI run 51958581811, where it was cut at the shard's 44 minutes on Android 14 with every step passing; 0.3.0's texts make
        # that screen longer, and on Android 10 it took 38 minutes by itself. Its second half, with the chain off, an app left out
        # and the profile, has a shard of its own since run 51979512863, where Android 10 took the whole past 44 minutes again.
        chain) echo verify-chain.sh ;;
        # Since ADR 0073 it also reads the page "This app does not work" four times (scripts/app-account.sh), some six minutes by reckoning: the shard took 16 to
        # 22 minutes of its 44 before it (run 53196155096), and it has the app, the tool and the chain that the page is asked about. The wireguard and dns
        # shards, with 19 to 29 and 11 to 13 minutes, read it once each, a minute or so.
        chain-off) echo verify-chain-off.sh ;;
        # The network part's live counters by the apps' states, its connection log, and its release build as users get
        # it: out of the network shard since W9 parts 3 and 3b, whose CI run (46591677927) reached the emulator step's 35
        # minutes in it with every check passing (the chain's check alone takes 18).
        activity) echo verify-activity.sh verify-log.sh verify-network-release.sh ;;
        # Basic: its smoke test, which installs it, then the audit with its fixture, which alone takes 32 to 37 minutes of the
        # shard's 44 on CI's Android 10.
        audit) echo smoke.sh verify-audit.sh ;;
        # Basic again from its smoke test, then the remediation plan and the launcher shortcuts (out of the audit shard since CI
        # run 51473170970 cut it at its 44 minutes with every check passing), the data pack import, the public record of
        # releases with the app's file byte for byte (ADR 0062), and Android's own labels with the screens that
        # quote them (ADR 0054), which also installs Advanced for its names' section; each skip there fails the shard
        # where LABELS_REQUIRED=1, as on CI. Then the phone's identity against the identity lab's probe (ADR 0056), and the
        # SIM's lines against Android's own properties, with airplane mode off and on (ADR 0050). Out of the audit shard
        # since the threat model's fixes: it took 34 min 21 s as a CI job on e2420480, the emulator step's bound being
        # 35, and the data pack's trust warning added to it.
        audit-data) echo smoke.sh verify-plan.sh verify-shortcuts.sh verify-datapack.sh verify-proofs.sh verify-labels.sh verify-identity.sh verify-sim.sh ;;
        # Basic's screens in every language with the accessibility check.
        screens) echo screenshots.sh ;;
        # The network part's WireGuard upstream against the lab's peers of the kernel's WireGuard, and the import of its
        # configurations through Android's own documents screen, photo picker and camera (W7; a shard of their own
        # since part 3a, which CI runs where the WireGuard code or its checks changed, and every week): each skipped,
        # and saying so, where no peer can start, unless WGLAB_REQUIRED=1, as on CI.
        wireguard) echo verify-wireguard.sh verify-wireguard-import.sh ;;
        # The network part's encrypted resolver for direct apps' names against the DNS lab (W8, part 1; a shard of its
        # own since the fix round, review R-M4): the network part asks the lab's resolver as the network's through a
        # debug command, so any emulator serves; skipped, and saying so, where Docker does not run, unless
        # DNSLAB_REQUIRED=1, as on CI. Then Android's Private DNS in strict mode with an app routed the user's way, to the
        # lab's DNS over TLS (ADR 0058, decision 2), which makes the lab's test CA one of the system's for the run alone.
        # Each ends with a step of "Only Oblivious DoH" (scripts/only-odoh.sh): airplane mode, some two minutes, and a provider whose
        # own name has no answer, some four, and on Android 12 and 15 some four more; then that provider set before its network came, three
        # at the most.
        dns) echo verify-dns.sh verify-private-dns.sh ;;
        # Apps' built-in proxies named (W8, part 2a, ADR 0052): the proxy lab's own check, then the project's proxy
        # fixture through the lab's SOCKS5, HTTP and MTProto proxies on this computer, skipped, and saying so, where
        # Docker cannot start the lab, unless PROXYLAB_REQUIRED=1, as on CI. Then the tool's port held by another app
        # (W9, the threat model's fixes, C1): the project's port stranger receives no byte of the chain's sessions. Then
        # Android 17's local-network rule kept through the VPN per app (M1), NOT RUN below Android 17, so on CI's image:
        # the lab's dp-api37-16k runs it. Then, of another subject and here since this shard is the shortest (9 to 11 minutes in run
        # 52951399778), the check from a second phone (ADR 0071): both editions installed anew by their smoke tests, in the place of
        # two phones, the answer from end to end and the pages of both roles.
        proxies) echo verify-proxies.sh verify-tool-port.sh verify-local-network.sh smoke.sh smoke-network.sh verify-second-phone.sh ;;
        # What both phones remember of that check (ADR 0071, unit 3), with both editions again in the place of two phones: a shard of its own, since its
        # pages alone took 23 to 25 minutes in the proxies shard at their first run (53132625354), beside that shard's other checks. NOT RUN on Android
        # 10, whose emulator makes no result that could be remembered.
        second) echo smoke.sh smoke-network.sh verify-second-memory.sh ;;
        # Tracker blocking and its undo (W8, part 3a, ADR 0053): the project's blocking fixture against the blocking lab
        # on this computer (scripts/blocklab.py, Python's standard library alone), skipped, and saying so, where it cannot
        # start, unless BLOCKING_REQUIRED=1, as on CI, where a table with no code-dependent grade fails too. Then internet per
        # app (ADR 0067) with the same fixture and lab, which says that nothing of a cut app reached it; and
        # apps installed from now on (ADR 0070), each refused from its first packet.
        blocking) echo verify-blocking.sh verify-internet.sh verify-new-apps.sh verify-maker-letter.sh ;;
        # The ways to add a WireGuard configuration with "Keep nothing on this phone" on (ADR 0047), some 20 minutes: a shard of its own, since it
        # brought the wireguard shard to 42 of its 44 minutes, and the blocking shard has internet per app and its two neighbours.
        locked-import) echo verify-import-locked.sh ;;
        # ADR 0047's profile for phones that may be searched, its wipes, the PanicKit responder against the project's own
        # fixture (scripts/panic-fixture) and Advanced's own lock (W9, part 1), in both editions; it sets and removes
        # a PIN, so it has an emulator of its own. Then N5 (ADR 0047, decision 7): Android's always-on start after a
        # wipe holds every app until onboarding's start step, which restarts the emulator twice. Then decision 8's limit
        # for Basic in Android's private space (from Android 15; NOT RUN before, and where Android refuses the space,
        # unless PRIVATE_SPACE_REQUIRED=1, as on CI), whose user it makes and removes. Then
        # the network part's small settings sealed under key A (W9, part 3b): migrated from the plain files, unreadable
        # on disk, kept across a restart, and gone with key A, every app held until the user has read so.
        profile) echo verify-profile.sh verify-held-start.sh verify-private-space.sh verify-sealed-settings.sh ;;
        # Datapavan Advanced's onboarding, its setup checklist, the summary notification and the two Quick Settings tiles
        # (W9, part 2) against the lab's reference observer (lab/gaps-observer). A shard of its own: its eight minutes took
        # the network shard to 34 here, too near CI's 40; it also sets and removes a PIN and restarts the emulator. Then
        # ADR 0040 decision 4's signals on the page about Datapavan's own copy (W9's threat model's fixes, M8): a
        # debugger, a tracer, a screenshot, a recording and Advanced's network part reading itself, three minutes, here
        # since the audit shard takes about 30 minutes locally and 34 of CI's 35, and the screens shard 25 locally with
        # its screenshots alone; each step that does not run fails the shard where OWN_COPY_REQUIRED=1, as on CI. The page
        # first, on the fresh emulator: after onboarding's tiles, Android 14's SystemUI started the pause tile's service, in
        # the network part's process, once Advanced was installed again, and the page then rightly read the network part
        # as running where the check needs it stopped (dp-api34, 2026-12-17).
        onboarding) echo verify-own-copy.sh verify-onboarding.sh ;;
        # What the network part still asks an Android 10 that loses a descriptor at each question whose a connection is, and
        # where flows without a name go once it asks no more (ADR 0066), with the lab's test tool. On Android 10 alone, the one
        # version it holds on, which is also where the phone's own code is read as losing them. In it, what the row of "Only
        # Oblivious DoH" says once the tool is out of the VPN (scripts/only-odoh.sh), some two minutes.
        owners) echo verify-owner-stages.sh ;;
        *) return 1 ;;
    esac
}

# The time zone that puts a device booted now nearest midday, from this computer's clock in UTC, whatever its own zone:
# one named zone for each whole hour from UTC, none with summer time. Not Etc/GMT-N: the emulator hands its zone to
# Android in the radio's time signal (NITZ), and Android reads the name there only up to a + or -, so Etc/GMT-5 arrives
# as Etc/GMT (the Android 15 emulator, 2026-11-27). Twelve hours behind UTC is the same time of day as twelve ahead.
zone() {
    local now offset
    now=$(date -u +%H:%M)
    # Minutes from now to midday in UTC, -719 to 720, rounded to whole hours, -12 to 12.
    offset=$(( (720 - (10#${now%:*} * 60 + 10#${now#*:}) + 30 + 1440) / 60 - 24 ))
    case $offset in
        12 | -12) echo Pacific/Tarawa ;;
        11) echo Pacific/Guadalcanal ;;
        10) echo Pacific/Port_Moresby ;;
        9) echo Asia/Tokyo ;;
        8) echo Asia/Singapore ;;
        7) echo Asia/Bangkok ;;
        6) echo Asia/Dhaka ;;
        5) echo Asia/Karachi ;;
        4) echo Asia/Dubai ;;
        3) echo Asia/Riyadh ;;
        2) echo Africa/Johannesburg ;;
        1) echo Africa/Lagos ;;
        0) echo Africa/Abidjan ;;
        -1) echo Atlantic/Cape_Verde ;;
        -2) echo Atlantic/South_Georgia ;;
        -3) echo America/Cayenne ;;
        -4) echo America/La_Paz ;;
        -5) echo America/Bogota ;;
        -6) echo America/Costa_Rica ;;
        -7) echo America/Phoenix ;;
        -8) echo Pacific/Pitcairn ;;
        -9) echo Pacific/Gambier ;;
        -10) echo Pacific/Honolulu ;;
        -11) echo Pacific/Pago_Pago ;;
    esac
}

# Whether ANDROID_SERIAL names an emulator, by its serial and by what the device says of itself. Only
# getprop is run on the device.
emulator_guard() {
    local serial=${ANDROID_SERIAL:-} qemu kernel
    if [ -z "$serial" ]; then
        echo "refused: ANDROID_SERIAL is not set; a shard runs only on an emulator named by its serial" >&2
        return 1
    fi
    qemu=$(adb -s "$serial" shell getprop ro.boot.qemu </dev/null 2>/dev/null | tr -d '\r') || qemu=""
    kernel=$(adb -s "$serial" shell getprop ro.kernel.qemu </dev/null 2>/dev/null | tr -d '\r') || kernel=""
    case $serial in
        emulator-[0-9]*) ;;
        *)
            echo "refused: $serial is not an emulator's serial (ro.boot.qemu '${qemu}', ro.kernel.qemu '${kernel}')" >&2
            return 1
            ;;
    esac
    if [ "$qemu" != 1 ] && [ "$kernel" != 1 ]; then
        echo "refused: $serial does not say it is an emulator (ro.boot.qemu '${qemu}', ro.kernel.qemu '${kernel}')" >&2
        return 1
    fi
    echo "ok: $serial is an emulator"
}

# Whether neither edition crashed on the emulator since the shard's mark (SHARD_MARK), and Android ended no process of
# either for a synchronous call that reached it while frozen (adb-ui.sh's no_frozen_sync_kill_since: an am_kill, which is
# no crash, so the crash buffer never shows it; BH1 unit 3's review, major 2): read once, after the shard's last check,
# whatever its result; each is printed. Fails when one happened, or when the crash or events buffer could not be read.
shard_crashes() {
    local pkg status bad=0
    [ -z "${SHARD_CRASHES_READ:-}" ] && [ -n "${SHARD_MARK:-}" ] || return 0
    SHARD_CRASHES_READ=1
    for pkg in org.visadahyu.datapavan org.visadahyu.datapavan.advanced; do
        status=0
        no_crash_since "$SHARD_MARK" "$pkg" || status=$?
        if [ "$status" = 2 ]; then
            echo "== Emulator shard $shard: the crash buffer could not be read, so a crash of $pkg during the shard cannot be ruled out" >&2
            bad=1
        elif [ "$status" != 0 ]; then
            echo "== Emulator shard $shard: $pkg crashed during the shard, in a check, a cleanup or between checks (above)" >&2
            bad=1
        fi
        status=0
        no_frozen_sync_kill_since "$SHARD_MARK" "$pkg" || status=$?
        if [ "$status" = 2 ]; then
            echo "== Emulator shard $shard: Android's events could not be read, so an end of $pkg for a synchronous call while frozen cannot be ruled out" >&2
            bad=1
        elif [ "$status" != 0 ]; then
            echo "== Emulator shard $shard: Android ended a process of $pkg for a synchronous call while frozen (above)" >&2
            bad=1
        fi
    done
    [ "$bad" = 0 ]
}

# On CI, the image the emulator booted is the one pinned for its Android version: scripts/emulator-image.sh's pin, which
# runs before the emulator starts, leaves its mark ($PIN_MARK) only once the AVD is on the pinned image, and the device's
# ro.build.fingerprint must be the one the table holds for it. The emulator runner launches the emulator and runs the
# shard even where that script failed, so a failed pin is caught here, before any check, not after a whole shard on
# another image (BH1 unit 3's review, minor 7). Elsewhere the fingerprint is only printed: local AVDs may boot other
# images, as dp-api37-16k does.
pinned_image() {
    local fingerprint=$1 mark sdk expected
    [ "${GITHUB_ACTIONS:-}" = true ] || return 0
    mark=${PIN_MARK:-${RUNNER_TEMP:-/tmp}/emulator-image-pinned}
    [ -s "$mark" ] ||
        { echo "== Emulator shard $shard: the AVD was not set on the pinned image (scripts/emulator-image.sh pin failed before the emulator started: its lines above); no check runs on another image" >&2; return 1; }
    sdk=$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')
    expected=$("$ROOT/scripts/emulator-image.sh" fingerprint "$sdk") ||
        { echo "== Emulator shard $shard: no image is pinned for API level $sdk" >&2; return 1; }
    [ "$fingerprint" = "$expected" ] ||
        { echo "== Emulator shard $shard: the emulator booted $fingerprint, not the pinned image of API level $sdk ($expected)" >&2; return 1; }
    echo "== its image is the one pinned for API level $sdk ($(cat "$mark"))"
}

# Each NOT RUN and KNOWN FAILURE line of the check $1's output $2, with the check and the device's Android version: on
# stdout after the check, and on CI in the job's summary, so that a green run still shows what it did not establish
# (ADR 0039: a gate not met is never silently skipped; BH1 unit 3's review, minor 6).
not_established() {
    local lines release line
    lines=$(grep -E '^(NOT RUN|KNOWN FAILURE)' "$2" || true)
    [ -n "$lines" ] || return 0
    release=$(adb shell getprop ro.build.version.release </dev/null 2>/dev/null | tr -d '\r' || true)
    while IFS= read -r line; do
        echo "== $1 on Android ${release:-?}: $line"
        [ -z "${GITHUB_STEP_SUMMARY:-}" ] || printf -- '- `%s`, shard %s, Android %s: %s\n' "$1" "$shard" "${release:-?}" "$line" >>"$GITHUB_STEP_SUMMARY"
    done <<<"$lines"
}

# The last line a check must end with where its switch is on, as on CI ("re:" before a pattern that the whole line must
# match): a check that ends without it has not checked everything (W7, part 3a). Nothing for the other checks.
last_line_rule() {
    case $1 in
        verify-wireguard.sh | verify-wireguard-import.sh) [ "${WGLAB_REQUIRED:-}" != 1 ] || echo 're:== WireGuard .* checked on the emulator' ;;
        verify-dns.sh) [ "${DNSLAB_REQUIRED:-}" != 1 ] || echo '== the DNS check passed' ;;
        verify-private-dns.sh) [ "${DNSLAB_REQUIRED:-}" != 1 ] || echo '== Private DNS in strict mode checked on the emulator' ;;
        verify-proxies.sh) [ "${PROXYLAB_REQUIRED:-}" != 1 ] || echo "== Apps' built-in proxies checked on the emulator" ;;
        verify-labels.sh) [ "${LABELS_REQUIRED:-}" != 1 ] || echo "== Android's own labels checked on the emulator" ;;
        verify-proofs.sh) echo "== the public record's check passed" ;;
        verify-blocking.sh) [ "${BLOCKING_REQUIRED:-}" != 1 ] || echo '== the blocking check passed' ;;
        verify-internet.sh) [ "${BLOCKING_REQUIRED:-}" != 1 ] || echo '== the check of internet per app passed' ;;
        verify-maker-letter.sh) [ "${BLOCKING_REQUIRED:-}" != 1 ] || echo "== the check of the letter to an app's maker passed" ;;
        verify-import-locked.sh) echo '== the import with "Keep nothing on this phone" on checked on the emulator' ;;
    esac
}

# At the shard's end: how long the check that ended it ran, and the evidence this shard kept. A TERM or an INT is a
# failure.

shard_end() {
    local status=$1
    [ -z "${SHARD_SIGNAL:-}" ] || [ "$status" != 0 ] || status=143
    if [ "$status" != 0 ] && [ -n "${check:-}" ]; then
        echo "== $check failed after $((SECONDS - check_began)) s (exit $status${SHARD_SIGNAL:+, stopped by SIG$SHARD_SIGNAL})" >&2
    fi
    # After a failed check too, unless the runner stopped the shard, which leaves no time for it; the shard has failed
    # already there, and a pass read it before its last line.
    [ -n "${SHARD_SIGNAL:-}" ] || shard_crashes || true
    if [ -d "$EVIDENCE_DIR" ] && [ -n "$(ls -A "$EVIDENCE_DIR")" ]; then
        echo "== evidence kept in ${EVIDENCE_DIR#"$ROOT/"}/: $(ls "$EVIDENCE_DIR" | paste -sd ' ' -)" >&2
    fi
}

case "${1:-}" in
    list) shards_of "${2:-15}" ;;
    check) emulator_guard ;;
    checks) checks_of "${2:-}" | tr ' ' '\n' || { echo "no shard named ${2:-}; the shards are: $(shards_of 10 | paste -sd ' ' -)" >&2; exit 2; } ;;
    zone) zone ;;
    "") echo "usage: $0 list [ANDROID] | check | zone | <shard>[:<check>[,<check>...]]" >&2; exit 2 ;;
    *)
        shard=${1%%:*}
        checks=$(checks_of "$shard") || { echo "no shard named $shard; the shards are: $(shards_of 10 | paste -sd ' ' -)" >&2; exit 2; }
        case $1 in
            *:*)
                only=" ${1#*:} "
                only=${only//,/ }
                # Each name exactly as the shard has it, as scripts/emulator-shards.sh checks them:
                # network:verify-network or network:sh would run nothing and pass.
                for check in $only; do
                    grep -qxF -- "$check" <<<"$(tr ' ' '\n' <<<"$checks")" ||
                        { echo "no check $check in the shard $shard; its checks are: $checks" >&2; exit 2; }
                done
                kept=""
                for check in $checks; do
                    case $only in *" $check "*) kept="$kept $check" ;; esac
                done
                [ -n "$kept" ] || { echo "no check named after $1; the shard's checks are: $checks" >&2; exit 2; }
                checks=${kept# }
                ;;
        esac
        emulator_guard >/dev/null || exit 2
        EVIDENCE_DIR="$ROOT/build/emulator-shards/evidence/${EVIDENCE_RUN:-$(date -u +%Y%m%dT%H%M%SZ)}/$shard"
        export EVIDENCE_DIR
        check=""
        trap 'shard_end $?' EXIT
        # The runner's TERM at its timeout reaches the check too, in the shard's process group, and the check keeps its
        # evidence and cleans up (adb-ui.sh's check_exit). Bash runs these traps only once the check has ended, so the
        # shard waits for it, as long as the runner's timeout -k leaves, and then names it and lists its evidence.
        trap 'SHARD_SIGNAL=TERM; exit 143' TERM
        trap 'SHARD_SIGNAL=INT; exit 130' INT
        echo "== Emulator shard $shard on $ANDROID_SERIAL, its time $(adb shell "date '+%H:%M %Z'" </dev/null | tr -d '\r'): $checks"
        # The system image's build, so that a run names the image it ran on: CI's are pinned by their revision since BH1's
        # unit 3 (scripts/emulator-image.sh), after four runs that could not tell (docs/ci-flakes.md, 2026-12-15).
        fingerprint=$(adb shell getprop ro.build.fingerprint </dev/null | tr -d '\r')
        echo "== its image: $fingerprint"
        pinned_image "$fingerprint" || exit 1
        # The device's time before the shard's first check, from which shard_crashes reads.
        SHARD_MARK=$(log_mark) || { echo "== Emulator shard $shard: the device's clock could not be read for its crash mark" >&2; exit 1; }
        wait=30
        for check in $checks; do
            wifi_whole "$wait"
            wait=0
            check_began=$SECONDS
            # Each check's output is kept for its NOT RUN and KNOWN FAILURE lines and its last line, whatever its result.
            log=$(mktemp)
            status=0
            case $check in
                screenshots.sh)
                    # The screenshots shard has Basic to itself: installed fresh here, as smoke.sh does in
                    # the audit shard.
                    adb install -r "$ROOT/android/app/build/outputs/apk/debug/app-debug.apk" >/dev/null
                    "$ROOT/scripts/screenshots.sh" "$ROOT/build/screenshots" | tee "$log" || status=$?
                    ;;
                *) "$ROOT/scripts/$check" | tee "$log" || status=$? ;;
            esac
            not_established "$check" "$log"
            last=$(tail -n 1 "$log")
            skipped=$(grep -c '^skipped:' "$log" || true)
            rm -f "$log"
            [ "$status" = 0 ] || exit "$status"
            # With its switch on, as on CI, a check that ends without its last line fails the shard, whatever its own
            # status said, and the labels check also fails on any step it skipped (ADR 0054).
            rule=$(last_line_rule "$check")
            if [ -n "$rule" ]; then
                case $rule in
                    re:*) grep -qx -- "${rule#re:}" <<<"$last" || status=1 ;;
                    *) [ "$last" = "$rule" ] || status=1 ;;
                esac
                [ "$check" != verify-labels.sh ] || [ "$skipped" = 0 ] || status=1
                if [ "$status" != 0 ]; then
                    echo "$check skipped $skipped steps or ended without its last line, with its switch on: '$last'" >&2
                    exit 1
                fi
            fi
            echo "== $check passed in $((SECONDS - check_began)) s"
        done
        check=""
        shard_crashes || exit 1
        echo "== Emulator shard $shard passed"
        ;;
esac

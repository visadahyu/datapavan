#!/usr/bin/env bash
# The A40 real-apps lab's emulator check (T-PLAN "Checks", with audit-T-plan K-1 and K-2): the lab build's burst trace,
# its blocking commands, the session runner and the lane-2 gate, on an emulator only, against two labs on this
# computer's loopback, which the emulator reaches as 10.0.2.2: the burst lab (scripts/real-apps/burstlab.py) and the
# blocking lab (scripts/blocklab.py). The project's own fixtures make the traffic: the lab fixture
# (scripts/real-apps/fixture), the blocking fixture (scripts/blocking-fixture) and the audit's fixture app
# (scripts/fixture-app), whose inert class is named like Pawns's package. It checks:
#   1. the trace (scripts/real-apps/verify_lab.py): every event on a flow the log's export names; the trace's bytes
#      equal the segments' for every flow inside it; the burst lab's schedule cut into the counts its gaps give under
#      g = 5, 20 and 50 ms; the relay-shaped pair coupled with its 20 ms lag within 5 ms; the 20 ms two-way ticker's
#      chance rate; and the TCP down lag of audit A4, measured; no event dropped;
#   2. blocking: `blocking-force` of a keep row (firebaseinstallations.googleapis.com) refuses its lookup, which no
#      resolver is asked, and its connection, which carries no byte; `blocking-force-clear` ends it;
#      `blocking-allow-entries` lets the lab row's lookup through in one app and `blocking-block-entries` stops it again;
#   3. the runner: a `launch` and a `background` session of the lab fixture (with --check-run, a 3-minute background)
#      complete, write their records and kept folders, and leave the battery's simulated state reset;
#   4. the lane-2 path: `lab.py scan` of the fixture app finds its traffic-sharing class, deletes every file it pulled,
#      uninstalls it, and writes one line to the lane-2 queue.
# It runs on an emulator named by ANDROID_SERIAL (emulator-N) only, as the shards do (scripts/emulator-shard.sh's guard),
# never on a phone. It is a local step beside the blocking shard, not CI's.
#
#   scripts/verify-lab.sh [path/to/the-lab-APK]       (VERIFY_LAB_KEEP=DIR keeps the run's files there)
# The lab APK is Advanced's debug variant built with -Pdatapavan.edition=advanced -Pdatapavan.rustRelease=true
# -Pdatapavan.labTrace=true.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HERE="$ROOT/scripts/real-apps"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
LABFIX=org.visadahyu.datapavan.labfixture
BLOCKFIX=org.visadahyu.datapavan.blockfixture.a
AUDITFIX=org.visadahyu.datapavan.fixture
HOST=10.0.2.2
KEEP=firebaseinstallations.googleapis.com
TRACKER=tracker.blocklab.home.arpa
LAB_DIR=no_backup/lab
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

"$ROOT/scripts/emulator-shard.sh" check >/dev/null || { echo "verify-lab.sh runs on an emulator named by ANDROID_SERIAL only" >&2; exit 2; }
WORK="$(mktemp -d)"
BURSTLAB=""
BLOCKLAB=""

cleanup() {
    adb shell dumpsys battery reset >/dev/null 2>&1 || true
    dump lab-trace stop >/dev/null 2>&1 || true
    dump blocking-force-clear >/dev/null 2>&1 || true
    dump blocking-set off >/dev/null 2>&1 || true
    adb shell run-as "$PKG" rm -rf "$LAB_DIR" >/dev/null 2>&1 || true
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    for app in "$LABFIX" "$BLOCKFIX" "$AUDITFIX"; do adb uninstall "$app" >/dev/null 2>&1 || true; done
    if [ -n "$BURSTLAB" ]; then kill "$BURSTLAB" 2>/dev/null || true; fi
    if [ -n "$BLOCKLAB" ]; then kill "$BLOCKLAB" 2>/dev/null || true; fi
    # VERIFY_LAB_KEEP=DIR keeps the run's traces, export and lab logs there, for a failure's analysis.
    if [ -n "${VERIFY_LAB_KEEP:-}" ]; then mkdir -p "$VERIFY_LAB_KEEP" && cp -r "$WORK"/. "$VERIFY_LAB_KEEP"/ || true; fi
    rm -rf "$WORK"
}
check_evidence_on cleanup
check_day_guard

dump() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" | tr -d '\r' | sed 's/^ *//'; }

# Runs the lab command $@ that answers at once and works on (scripts/real-apps/FORMAT.md 2: a drain, an export, a
# blocking change), polls it about every second for up to a minute, and prints the poll's lines once it is done; fails
# when it printed no started line, or the app knows no such job.
lab_job() {
    local out n poll done
    out=$(dump "$@")
    case $1 in
        lab-trace)
            n=$(sed -n 's/^lab-trace drain-started \([0-9]*\) .*/\1/p' <<<"$out")
            poll="lab-trace poll"
            done="^lab-trace (drained|drain-failed) $n( |$)"
            ;;
        log-json)
            n=$(sed -n 's/^log-json-started \([0-9]*\)$/\1/p' <<<"$out")
            poll=log-json-poll
            done="^log-json(-failed)? $n( |$)"
            ;;
        *)
            n=$(sed -n 's/^blocking-started \([0-9]*\)$/\1/p' <<<"$out")
            poll=blocking-poll
            done="^blocking-done $n$"
            ;;
    esac
    [ -n "$n" ] || return 1
    for _ in $(seq 1 60); do
        # shellcheck disable=SC2086 # "lab-trace poll" is two words
        out=$(dump $poll "$n")
        if grep -qE "$done" <<<"$out"; then
            printf '%s\n' "$out"
            return 0
        fi
        ! grep -qE -- "-lost $n$" <<<"$out" || return 1
        sleep 1
    done
    return 1
}
fail() {
    check_failed "$*"
    echo "LAB CHECK FAILED: $*" >&2
    tail -20 "$WORK/burst-events.log" >&2 2>/dev/null || true
    exit 1
}
ok() { echo "ok: $*"; }
uid_of() { adb shell cmd package list packages -U "$1" | tr -d '\r' | sed -n "s/^package:$1 uid:\([0-9]*\)$/\1/p"; }
vpn_up() {
    local uid
    uid=$(uid_of "$PKG")
    [ -n "$uid" ] && grep -qE "OwnerUid: $uid " <<<"$(adb shell dumpsys connectivity | tr -d '\r')"
}
uptime_ms() { adb shell cat /proc/uptime | tr -d '\r' | awk '{ printf "%d\n", $1 * 1000 }'; }
fixture_log() { adb logcat -d -s "$1" | tr -d '\r' | sed -n "s/.*$1: //p"; }

# Starts the fixture package $1 (its activity $2, its log tag $3) afresh with the action $4 and the extras after, and
# prints its result line once it has one, waiting up to $5 seconds.
run_fixture() {
    local package=$1 activity=$2 tag=$3 action=$4 wait=$5 line=""
    shift 5
    adb logcat -c
    adb shell am force-stop "$package"
    adb shell am start -n "$package/$activity" --es action "$action" "$@" >/dev/null
    for _ in $(seq 1 $((wait * 2))); do
        line=$(fixture_log "$tag" | grep -E "^$action " | tail -1 || true)
        [ -n "$line" ] && break
        sleep 0.5
    done
    printf '%s\n' "${line#"$action "}"
}
lab_fixture() { run_fixture "$LABFIX" "$LABFIX.LabActivity" DatapavanLabFixture "$@"; }
block_fixture() {
    run_fixture "$BLOCKFIX" org.visadahyu.datapavan.blockfixture.BlockActivity DatapavanBlockingFixture "$1" 15 "${@:2}"
}
lookup() { block_fixture lookup --es name "$1"; }
block_events() { grep -cE "$1" "$WORK/block-events.log" || true; }

# Pulls the lab file $1 of the app into $2 and removes it from the phone.
pull_lab() {
    adb exec-out run-as "$PKG" cat "$LAB_DIR/$1" >"$2"
    adb shell run-as "$PKG" rm "$LAB_DIR/$1"
}

# The labs on this computer.
python3 -I -B "$HERE/burstlab.py" "$WORK/burst-events.log" >"$WORK/burstlab.out" 2>"$WORK/burstlab.err" &
BURSTLAB=$!
python3 -I "$ROOT/scripts/blocklab.py" "$WORK/block-events.log" >"$WORK/blocklab.out" 2>"$WORK/blocklab.err" &
BLOCKLAB=$!
for _ in $(seq 1 20); do
    grep -q '^BURSTLAB ' "$WORK/burstlab.out" && grep -q '^BLOCKLAB ' "$WORK/blocklab.out" && break
    sleep 0.25
done
line=$(grep '^BURSTLAB ' "$WORK/burstlab.out") || fail "the burst lab did not start: $(cat "$WORK/burstlab.err")"
port() { sed -n "s/.* $1=\([0-9]*\).*/\1/p" <<<"$line "; }
BURST_DNS=$(port dns)
BURSTS=$(port bursts)
RELAY_IN=$(port relay-in)
RELAY_OUT=$(port relay-out)
TICK_DOWN=$(port tick-down)
TICK_UP=$(port tick-up)
read -r BLOCK_DNS BLOCK_TCP _ < <(sed -n 's/^BLOCKLAB dns=\([0-9]*\) tcp=\([0-9]*\) udp=\([0-9]*\)$/\1 \2 \3/p' "$WORK/blocklab.out")
[ -n "${TICK_UP:-}" ] && [ -n "${BLOCK_TCP:-}" ] || fail "the labs did not say their ports"
ok "the burst lab and the blocking lab answer on this computer's loopback"

# The apps.
"$HERE/fixture/build.sh" >/dev/null
"$ROOT/scripts/blocking-fixture/build.sh" >/dev/null
"$ROOT/scripts/fixture-app/build.sh" >/dev/null
adb install -r "$APK" >/dev/null
adb shell pm clear "$PKG" >/dev/null
adb uninstall "$LABFIX" >/dev/null 2>&1 || true
adb install "$ROOT/build/lab-fixture/lab-fixture.apk" >/dev/null
adb uninstall "$BLOCKFIX" >/dev/null 2>&1 || true
adb install "$ROOT/build/blocking-fixture/blocking-fixture-a.apk" >/dev/null
LAB_UID=$(uid_of "$LABFIX")
[ -n "$LAB_UID" ] && [ -n "$(uid_of "$BLOCKFIX")" ] || fail "the fixtures did not install"
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
# ADR 0047's switch as a user who answered "No" has it (W9, part 1; adb-ui.sh's profile_off).
profile_off "$PKG"
[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
adb shell am start -W -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 20 vpn_up || fail "the network part's tunnel did not come up"
status=$(dump lab-trace status | grep '^lab-trace ' | head -1)
case $status in "lab-trace on"* | "lab-trace off"*) ;; *) fail "the build is not the lab build: '$status'" ;; esac
ok "the lab build runs ($status)"

# 1. The trace, against the burst lab.
[ "$(dump dns-network-resolver "$HOST:$BURST_DNS" | sed -n 's/^dns-network-resolver-set //p')" = "/$HOST:$BURST_DNS" ] ||
    fail "the network part did not take the burst lab as the network's resolver"
# The connection log keeps nothing on a fresh install (0 days) until its retention is set, and the trace's flows
# join their names and spans only through it.
grep -qx 'log-retention 7 set' <<<"$(dump log-retention 7)" || fail "the connection log's retention could not be set"
lab_job blocking-switch off >/dev/null || fail "blocking-switch off did not complete"
grep -q '^lab-trace started ' <<<"$(dump lab-trace start)" || fail "lab-trace start did not answer 'lab-trace started'"
result=$(lab_fixture bursts 30 --es name bursts.burstlab-a.home.arpa --es port "$BURSTS")
[[ $result == ok\ * ]] || fail "the fixture's bursts: '$result'"
result=$(lab_fixture relay 40 --es in in.burstlab-a.home.arpa --es inport "$RELAY_IN" --es out out.burstlab-b.home.arpa --es outport "$RELAY_OUT")
[ "$result" = "ok 30" ] || fail "the fixture's relay: '$result'"
result=$(lab_fixture ticker 40 --es in tick.burstlab-a.home.arpa --es inport "$TICK_DOWN" --es out tock.burstlab-b.home.arpa --es outport "$TICK_UP" --es seconds 10)
[[ $result == ok\ * ]] || fail "the fixture's ticker: '$result'"
# The engine writes a TCP flow's last segment only after its close linger (30 s, `Limits::close_linger`), so the
# fixture's flows end in the log, inside the trace, only once that has passed.
sleep 35
drained=$(lab_job lab-trace drain | sed -n 's/^lab-trace drained \([0-9]*\) \([0-9]*\) \([0-9]*\)$/\1 \2 \3/p') || drained=""
read -r n events dropped <<<"$drained"
[ -n "${n:-}" ] || fail "lab-trace drain did not answer"
[ "$dropped" = 0 ] || fail "the trace dropped $dropped events"
mkdir -p "$WORK/trace" "$WORK/log"
pull_lab "trace-$n.bin" "$WORK/trace/trace-00000.bin"
stop_up=$(uptime_ms)
dump lab-trace stop >/dev/null
read -r wall boot _ <<<"$(python3 -I -B "$HERE/bursttrace.py" header "$WORK/trace/trace-00000.bin")"
exported=""
for _ in 1 2 3; do
    out=$(lab_job log-json $((wall - 1000)) $((wall + stop_up - boot + 2000))) || out=""
    exported=$(sed -n 's/^log-json \([0-9]*\) \([0-9]*\)$/\1/p' <<<"$out")
    [ -n "$exported" ] && break
    sleep 5
done
[ -n "$exported" ] || fail "log-json did not export the trace's window"
pull_lab "log-$exported.jsonl" "$WORK/log/log-0.jsonl"
ok "traced $events events, none dropped; the log's export pulled"
python3 -I -B "$HERE/verify_lab.py" --traces "$WORK/trace" --logs "$WORK/log" --events "$WORK/burst-events.log" \
    --uid "$LAB_UID" --stop-uptime-ms "$stop_up" \
    --ports "bursts=$BURSTS,relay-in=$RELAY_IN,relay-out=$RELAY_OUT,tick-down=$TICK_DOWN,tick-up=$TICK_UP" ||
    fail "the trace's analysis (above)"

# 2. Blocking: the forced arm, then rows allowed in one app and blocked again.
awk -F'\t' -v host="$KEEP" '$1 == host && $4 == "keep" { found = 1 } END { exit !found }' "$ROOT/data/blocking/hosts.tsv" ||
    fail "$KEEP is no keep row of the table"
[ "$(dump dns-network-resolver "$HOST:$BLOCK_DNS" | sed -n 's/^dns-network-resolver-set //p')" = "/$HOST:$BLOCK_DNS" ] ||
    fail "the network part did not take the blocking lab as the network's resolver"
lab_job blocking-switch on >/dev/null || fail "blocking-switch on did not complete"
handed_over() { grep -qE '^blocking on .* covered [1-9][0-9]*$' <<<"$(dump)"; }
within 10 handed_over || fail "blocking did not come on"
out=$(lab_job blocking-force "$KEEP") || fail "blocking-force did not complete"
! grep -q '^blocking-force-failed' <<<"$out" || fail "blocking-force: the engine refused the rewritten table"
grep -qx "blocking-forced $KEEP" <<<"$out" || fail "blocking-force did not answer 'blocking-forced $KEEP'"
asked=$(block_events "^dns $KEEP ")
[ "$(lookup "$KEEP")" = none ] || fail "the forced keep row's lookup got an address"
[ "$(block_events "^dns $KEEP ")" = "$asked" ] || fail "the lab was asked the forced row's name"
bytes=$(block_events '^tcp-bytes ')
hello=$(block_fixture hello --es name "$KEEP" --es host "$HOST" --es port "$BLOCK_TCP")
case $hello in reset | closed) ;; *) fail "a hello naming the forced keep row: '$hello'" ;; esac
sleep 1
[ "$(block_events '^tcp-bytes ')" = "$bytes" ] || fail "a byte of the forced row's connection reached the lab"
ok "blocking-force of a keep row refused its lookup and its connection; nothing reached the lab"
grep -qx 'blocking-forced-cleared' <<<"$(lab_job blocking-force-clear)" || fail "blocking-force-clear did not answer"
! grep -q '^blocking-forced ' <<<"$(dump)" || fail "a forced row is still told after blocking-force-clear"
[ "$(lookup "$TRACKER")" = none ] || fail "the lab row's lookup got an address with blocking on"
grep -qx "blocking-allowed-entry $BLOCKFIX $TRACKER" <<<"$(lab_job blocking-allow-entries "$BLOCKFIX" "$TRACKER")" ||
    fail "blocking-allow-entries did not tell the allowed row"
through=""
for _ in $(seq 1 20); do [ "$(lookup "$TRACKER")" = "ok $HOST" ] && { through=yes; break; }; done
[ -n "$through" ] || fail "the row allowed in the app did not let its lookup through"
out=$(lab_job blocking-block-entries "$BLOCKFIX" "$TRACKER") || fail "blocking-block-entries did not complete"
! grep -q "^blocking-allowed-entry $BLOCKFIX $TRACKER" <<<"$out" ||
    fail "blocking-block-entries still tells the row allowed"
stopped=""
for _ in $(seq 1 20); do [ "$(lookup "$TRACKER")" = none ] && { stopped=yes; break; }; done
[ -n "$stopped" ] || fail "the row blocked again still let its lookup through"
lab_job blocking-switch off >/dev/null || fail "blocking-switch off did not complete"
ok "blocking-allow-entries let the row through in one app, and blocking-block-entries stopped it again"

# 3. The session runner, on the lab fixture.
lab() { python3 -I -B "$HERE/lab.py" --raw "$WORK/raw" --record "$WORK/record" --lane2-queue "$WORK/queue.tsv" "$@"; }
# The runner launches only an app whose lane-2 gate passed on the version installed (the review's R2).
lab scan "$LABFIX" >/dev/null || fail "the lab fixture's scan did not pass the lane-2 gate"
lab session launch "$LABFIX" --arm off --check-run --backup-off-checked || fail "the launch session did not complete"
ls "$WORK/record/$LABFIX/1/"*-launch-off-1.json >/dev/null 2>&1 || fail "the launch session wrote no record"
lab session background "$LABFIX" --arm off --minutes 3 --check-run --backup-off-checked ||
    fail "the background session did not complete"
ls "$WORK/record/$LABFIX/1/"*-background-off-1.json >/dev/null 2>&1 || fail "the background session wrote no record"
# The tripwire runs in a check run too; only its action is spared on an emulator for the project's own app (R6).
grep -qE '"runs": [1-9]' "$WORK/record/$LABFIX/1/"*-background-off-1.json || fail "the background session's tripwire never ran"
[ "$(find "$WORK/raw/keep" -name features.tsv | wc -l)" = 2 ] || fail "the sessions' kept folders lack their features"
! grep -q 'UPDATES STOPPED' <<<"$(adb shell dumpsys battery | tr -d '\r')" ||
    fail "the battery's simulated state was not reset after the background session"
ok "a launch and a background session completed, with their records and kept data, and the battery reset"

# 4. The lane-2 path, on the fixture app's inert class named like Pawns's package.
adb uninstall "$AUDITFIX" >/dev/null 2>&1 || true
adb install "$ROOT/build/fixture/fixture.apk" >/dev/null
set +e
out=$(lab scan "$AUDITFIX")
status=$?
set -e
[ "$status" = 3 ] && grep -qx "lane 2: $AUDITFIX" <<<"$out" || fail "the scan of the fixture app did not stop at lane 2 ($status: $out)"
[ -z "$(find "$WORK/raw/scans" -mindepth 1 -maxdepth 1 -name "*-$AUDITFIX-*" 2>/dev/null)" ] ||
    fail "the scan left files of the lane-2 app on this computer"
! installed "$AUDITFIX" || fail "the lane-2 app is still installed"
[ "$(cut -f2,3,4 "$WORK/queue.tsv")" = "$AUDITFIX"$'\t1\tpawns' ] || fail "the lane-2 queue holds '$(cat "$WORK/queue.tsv")'"
ok "the lane-2 gate stopped the fixture app, deleted its files, uninstalled it, and queued one line"
echo "== the lab check passed"

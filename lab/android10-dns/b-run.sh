#!/usr/bin/env bash
# The harness of option B's prototype (ADR 0058, point 9; the strategy repository's
# research/2026-11-w9/b-prototype-plan-2026-12-10.md, section 4): experiments 4, 5, 6, 7, 10 and 11 of the frontier
# research of 2026-12-10, each by one command, on an Android 10 emulator (.github/workflows/standins-spike.yml, or
# dp-api29 here), and experiments 5, 7 and 11 on the A40 (Android 11) in `auto` and `forced-all`. Each writes its raw
# results to a folder, B_OUT (build/android10-b/<UTC time>/ by default): results.txt (every `result` line it prints),
# env.tsv, status.tsv (B's status line and the resolver's lines at each step), fetches.tsv (each try of the workload
# app), and an experiment's own files (memory.tsv, cpu.tsv, screenshots, the lab's logs). It prints the numbers each
# settle criterion needs on `result` lines; lab/android10-dns/b_check.py judges a run's folder by the criteria.
#
# B's modes since BH8's unit 1 (2026-12-22): `auto`, B for each lookup Android names no app for and A's way for every
# lookup an app makes under its own UID, decided lookup by lookup; and `forced-all`. Until then `auto` turned B off for a
# minute at any app's own lookup (so whenever a browser was used), and `forced` was today's `auto`.
#
#   ANDROID_SERIAL=emulator-5554 lab/android10-dns/b-run.sh EXPERIMENT...
#
#   4        time to first byte: ways direct (A's way the encrypted one, the default tunnel, or its presets' rung with
#            ODoH censored), the lab peer's tunnel and the test tool; A, B fetch on, B fetch off (fetch off on the
#            encrypted way, the tunnel and the tool only); fresh and warm names, B_TRIES tries each (20). The fresh ones, which
#            follow one another at once, begin START_MS after the app's screen was made, in every case alike
#   5        breakage: the image's apps (Chrome, YouTube, Maps, GMS, which need the engine's own resolvers, so this part
#            runs first) and the project's fixtures (the workload app's TCP, UDP and two names of one address, WebView,
#            ping, the tunnel, and the gate's case: an app's own lookup, as a browser's DNS client makes one, then a
#            fetch by name within the same minute), directly and through the tool, under A and B auto (B_MODES); the auto
#            runs record the share of lookups B answered, how many flows of lookups were apps' own, and their UIDs
#   6        engine restart: a handover (setup-again; addresses-force spare), the network process killed with
#            always-on set, and ADR 0047's profile on with the screen off and on; A against B
#   7        stale stand-ins after the tunnel stops the user's way: a fetch each second for 90 s; A against B
#   10       the tool reconnecting, and which names go plain: its own connection, again, with the encrypted ways
#            censored and a direct app fetching, after a handover, after the process dies; A, B fetch on, B fetch off
#   11       memory and CPU: core/net/tests/standins_memory.rs (bytes per name, B_NO_CARGO=1 skips it); the network
#            process's footprint with 0, 1,024 and 18,432 names (both rooms of the map) and after `clear`, B_CYCLES cycles (5),
#            each from a force-stop, its 0-name point read once the app gave its freed pages back and its heap settled;
#            the network process's CPU over B_CPU_ROUNDS rounds (10) under A and B in turn, of B_CPU_TRIES connections
#            by name (300) and of B_CPU_MB MB downloaded by name (200)
#            B_PARTS ("memory cpu") runs one part alone
#   smoke    11 shortened (one cycle, one round of ten fetches and 20 MB, no cargo): the harness end to end
#
# On an emulator (B_VENUE=emulator, the default): it is started with `-dns-server 10.153.53.1`, the DNS lab's resolver,
# but for experiment 5 and experiment 4's way direct-censored, which need a network Android validates: without it. The
# network part must be the lab's build, installed by the operator from its literal path (the lane
# guard), this script installs no build of it:
#   (cd android && ./gradlew --offline --no-daemon -Pdatapavan.edition=advanced --project-cache-dir .gradle-advanced \
#       -Pdatapavan.standInsB=true -Pdatapavan.rustRelease=true :app:assembleDebug)
#   adb install -r android/app/build-advanced/outputs/apk/debug/app-debug.apk
# It builds and installs the project's own lab apps (the workload app and its copy .b and .c, the test tool, the proxy
# fixture), clears the network part's data, starts the DNS lab (scripts/dnslab.sh: every name under b-lab.test answers
# 198.51.100.1, this computer's own address on the lab's network b-lab, TTL 300 under warm.b-lab.test) and, for the
# tunnel, the WireGuard lab's kernel peers (their names under b-lab.test answer 203.0.113.N for a first label aN-...,
# 198.51.100.1 for h..., their HTTP on 8080 and UDP echo on 7007 naming the address reached), and the test server of
# scripts/host-ports.sh, which listens on every address of this computer. Routes are set the user's way (the chain's
# stored setting, the tunnel store), and a second own app (the workload app's copy .b) stays routed while the measured
# one goes directly, so that Android's lookups reach option A's ways and B's gate. At the end it puts back what it
# changed, removes its lab apps, and stops the labs it started (stop, not down).
#
# On the A40 (B_VENUE=a40; lab/android10-dns/A40.md holds the commands): nothing is installed or cleared. The lab build,
# its tunnel running, the encrypted resolver on, an app routed for `auto` (B answers lookups only while a tunnel or the
# tool carries some app), and for experiments 7 and 11 the workload app are the maintainer's, installed from his
# terminal. The call state is read before every input (adb-ui.sh's call_idle); it never taps. Experiment 5 runs the apps
# of B_A40_APPS (packages, by commas) under A, `auto` and `forced-all`, each started from its launcher and left 30 s, the
# screen kept, stopping at nothing because it answers nothing; experiment 7 fetches B_A40_FETCH (example.com:80);
# experiment 11 force-stops the lab build and starts it again in each cycle, and its CPU part, only with
# B_A40_CPU_FETCH (a server of the project's own, NAME:PORT), makes the connections alone.
#
#   B_TRIES (20), B_CYCLES (5), B_CPU_ROUNDS (10), B_CPU_TRIES (300), B_CPU_MB (200), B_PARTS, B_MODES, B_WAYS (experiment 4's),
#   B_OUT, B_NO_CARGO, B_KEEP_LABS=1
#   (leave the labs running), B_CHROME=1 (experiments 6 and 7 also reload a lab page in Chrome, once it is past its
#   first-run screen, which this script never answers)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
STOPPED_SAYS="B RUN STOPPED"
# shellcheck source=lab/android10-dns/lib.sh
. "$ROOT/lab/android10-dns/lib.sh"

# Every command on the device ends, and one that does not says which it was: in run 52090211580 one in experiment 6's profile
# case never came back while the engine went on for 41 minutes, and the job ended by its time without a word.
adb() {
    local status=0
    if [ "${1:-}" != shell ]; then
        command adb "$@"
        return
    fi
    timeout -k 5 "${ADB_BOUND:-180}" adb "$@" || status=$?
    [ "$status" != 124 ] && [ "$status" != 137 ] || echo "no end after ${ADB_BOUND:-180} s: adb $*" >&2
    return "$status"
}

APK_NAMED=android/app/build-advanced/outputs/apk/debug/app-debug.apk
WB=$WORKLOAD.b
WC=$WORKLOAD.c
FIXTURE=org.visadahyu.datapavan.proxyfixture
CHROME=com.android.chrome
VENUE=${B_VENUE:-emulator}
TRIES=${B_TRIES:-20}
CYCLES=${B_CYCLES:-5}
CPU_TRIES=${B_CPU_TRIES:-300}
CPU_ROUNDS=${B_CPU_ROUNDS:-10}
CPU_MB=${B_CPU_MB:-200}
# How long after its screen was made the workload app begins experiment 4's fresh tries, in ms: Android starts the app and
# draws it meanwhile, which slows whatever is timed then. Without it the cases were not alike: with the oblivious way censored
# A's first lookup waits that out (11.5 s on 2026-12-11), so that its other tries ran on a quiet device, and B's 20 began with
# the app's start (docs/spikes/2026-12-bh8-stand-ins.md, run 52082536132). b_check.py asks for it, as its START_MS.
START_MS=5000
# This computer's address on the DNS lab's network b-lab, which every name under b-lab.test answers.
B_HOST=198.51.100.1
ENCRYPTED_FRONTS=(relay target-a target-b doh dot)
RUN=$((RANDOM % 9000 + 1000))

usage() { sed -n '2,/^set -euo/p' "$0" | sed '$d' >&2; exit 2; }
[ $# -ge 1 ] || usage
for e in "$@"; do
    case $e in 4 | 5 | 6 | 7 | 10 | 11 | smoke) ;; *) usage ;; esac
done
[ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL: this script never guesses the device" >&2; exit 2; }
case $VENUE in
    emulator) is_emulator || { echo "B_VENUE=emulator: $ANDROID_SERIAL does not say it is an emulator" >&2; exit 2; } ;;
    a40)
        is_emulator && { echo "B_VENUE=a40: $ANDROID_SERIAL is an emulator" >&2; exit 2; }
        for e in "$@"; do
            case $e in 5 | 7 | 11) ;; *) echo "on the A40 only experiments 5, 7 and 11 run (auto and forced-all)" >&2; exit 2 ;; esac
        done
        ;;
    *) echo "B_VENUE is emulator or a40" >&2; exit 2 ;;
esac

OUT=${B_OUT:-$ROOT/build/android10-b/$(date -u +%Y%m%dT%H%M%SZ)}
mkdir -p "$OUT"
WORK="$(mktemp -d)"
result() { echo "result $*" | tee -a "$OUT/results.txt"; }
say() { echo "== $*"; }

# What the run changed, for the cleanup.
DNSLAB_STARTED=0
WGLAB_STARTED=0
SERVER=""
PRIVATE_MODE=""
ALWAYS_ON=""
CENSORED=0
INSTALLED=0
LAB_DNS=0
TUNNEL_SLOT=""

cleanup() {
    local status=$?
    set +e
    if [ "$CENSORED" = 1 ]; then censor_encrypted pass >/dev/null 2>&1; fi
    if [ "$VENUE" = emulator ]; then
        dump standins-b mode off >/dev/null 2>&1
        dump chain-stored off >/dev/null 2>&1
        [ -z "$ALWAYS_ON" ] || adb shell settings delete secure always_on_vpn_app >/dev/null 2>&1
        [ -z "$PRIVATE_MODE" ] || adb shell settings put global private_dns_mode "${PRIVATE_MODE/null/off}" >/dev/null 2>&1
        adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez stop true >/dev/null 2>&1 </dev/null
        adb shell am force-stop "$PKG" >/dev/null 2>&1
        adb shell run-as "$PKG" rm -rf files/dnslab files/wg1.conf >/dev/null 2>&1
        if [ "$INSTALLED" = 1 ]; then
            for app in "$TOOL" "$WORKLOAD" "$WB" "$WC" "$FIXTURE"; do adb uninstall "$app" >/dev/null 2>&1; done
        fi
    elif [ -n "$(b_status 2>/dev/null)" ]; then
        # The A40: B back to off, nothing else touched.
        dump standins-b mode off >/dev/null 2>&1
    fi
    [ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null
    if [ "${B_KEEP_LABS:-}" != 1 ]; then
        [ "$WGLAB_STARTED" = 0 ] ||
            docker compose -f "$ROOT/spikes/wireguard-core/peer/compose.yaml" -f "$ROOT/spikes/wireguard-core/peer/compose.publish.yaml" stop >/dev/null 2>&1
        [ "$DNSLAB_STARTED" = 0 ] || "$LAB" stop >/dev/null 2>&1
    fi
    rm -rf "$WORK"
    echo "== results in $OUT"
    exit "$status"
}
trap cleanup EXIT

# --- B's switch and status ------------------------------------------------------------------------------------------

# B's status line (`standins-b mode ... own N`), or nothing when the network part is not the lab's build or not running.
b_status() { dump standins-b status | sed -n 's/^ *\(standins-b mode .*\)$/\1/p' | head -1; }
# The value after the word $1 on B's status line $2.
b_field() { awk -v k="$1" '{ for (i = 2; i < NF; i += 2) if ($i == k) { print $(i + 1); exit } }' <<<"$2"; }
# B's mode $1 (off, auto, forced-all) and fetch $2 (on, off), checked on its status line.
b_set() {
    local line
    dump standins-b mode "$1" >/dev/null
    dump standins-b fetch "$2" >/dev/null
    line=$(b_status)
    [ "$(b_field mode "$line")" = "$1" ] && [ "$(b_field fetch "$line")" = "$2" ] || fail "B did not take mode $1 fetch $2: ${line:-no status}"
}
# The mode and fetch of a case's label: A, B-fetch-on, B-fetch-off, B-auto, B-forced-all.
mode_of() {
    case $1 in
        A) echo "off on" ;;
        B-fetch-on | B-auto) echo "auto on" ;;
        B-fetch-off) echo "auto off" ;;
        B-forced-all) echo "forced-all on" ;;
        *) fail "no such mode label: $1" ;;
    esac
}
set_label() {
    local mode fetch
    read -r mode fetch <<<"$(mode_of "$1")"
    if [ "$VENUE" = a40 ]; then call_idle || fail "the phone is in a call"; fi
    b_set "$mode" "$fetch"
}
# One row of status.tsv: the experiment, the case, the moment, B's line, and the resolver's way, unnamed counts and
# Private DNS.
note_status() {
    local all
    all=$(dump)
    printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$1" "$2" "$3" "$(b_status)" \
        "$(sed -n 's/^ *dns-way //p' <<<"$all" | head -1)" "$(sed -n 's/^ *dns-unnamed //p' <<<"$all" | head -1)" \
        "$(sed -n 's/^ *private-dns //p' <<<"$all" | head -1)" >>"$OUT/status.tsv"
    [ "$VENUE" != emulator ] || [ "$3" = before ] || standin_failures "$1" "$2" <<<"$all"
}
# The flows of the dump on stdin to stand-ins that did not open, new since the last call: rows of standin-failures.tsv
# (the experiment $1, the case $2, protocol, UID, package, outcome, the flow's name), so that B's `failed` count says
# whose connections it counts. The emulator's only: on the A40 they would name its apps' real destinations.
standin_failures() {
    sed -n 's/^ *flow //p' | awk 'BEGIN { OFS = "\t" } { split($3, d, ":"); if (d[1] ~ /^198\.1[89]\./ && $5 != "opened") {
            n = $11; for (i = 12; i <= NF; i++) n = n " " $i; print $1, $4, $5, n } }' | sort -u >"$WORK/failures.now"
    touch "$WORK/failures.seen"
    [ -s "$WORK/packages" ] || adb shell cmd package list packages -U </dev/null | tr -d '\r' >"$WORK/packages"
    comm -13 "$WORK/failures.seen" "$WORK/failures.now" | while IFS=$'\t' read -r protocol uid outcome name; do
        printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$1" "$2" "$protocol" "$uid" \
            "$(sed -n "s/^package:\([^ ]*\) uid:$uid\$/\1/p" "$WORK/packages" | head -1)" "$outcome" "$name"
    done >>"$OUT/standin-failures.tsv"
    sort -u "$WORK/failures.seen" "$WORK/failures.now" -o "$WORK/failures.seen"
}

# --- the labs and the device's setup --------------------------------------------------------------------------------

# Every encrypted front of the DNS lab to the mode $1, or only the fronts named after it; `pass` always lets every one
# pass again.
censor_encrypted() {
    local front fronts=("${ENCRYPTED_FRONTS[@]}")
    [ "$1" = pass ] || [ $# -lt 2 ] || fronts=("${@:2}")
    for front in "${fronts[@]}"; do "$LAB" censor "$front" "$1" >/dev/null; done
    if [ "$1" = pass ]; then CENSORED=0; else CENSORED=1; fi
}

dnslab_start() {
    "$LAB" fronts >/dev/null 2>&1 || DNSLAB_STARTED=1
    dnslab_up "$WORK"
    local said
    said=$(dig +short +tries=1 +time=3 @10.153.53.1 "check$RUN.b-lab.test" A 2>/dev/null || true)
    [ "$said" = "$B_HOST" ] || fail "the DNS lab does not answer b-lab.test with $B_HOST (got '${said:-nothing}'): its responders predate option B's lab; scripts/dnslab.sh stop, then run again"
    said=$(dig +short +tries=1 +time=3 @10.153.53.1 "check$RUN.far.b-lab.test" A 2>/dev/null || true)
    [ "$said" = 198.51.100.77 ] || fail "the DNS lab does not answer far.b-lab.test with an address nothing has (got '${said:-nothing}'): its responders predate BH8's review; scripts/dnslab.sh stop, then run again"
    ip -4 address | grep -q "inet $B_HOST/" || fail "this computer has no address $B_HOST on the lab's network b-lab"
}

free_udp() {
    python3 -I -c 'import socket,sys
for p in range(int(sys.argv[1]), int(sys.argv[1]) + 200):
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.bind(("127.0.0.1", p)); print(p); break
    except OSError: pass
    finally: s.close()' "$1"
}

# The WireGuard lab's kernel peers, and the first one's configuration kept in the network part's store as a slot.
tunnel_lab() {
    [ -z "$TUNNEL_SLOT" ] || return 0
    [ -d /sys/module/wireguard ] || fail "the wireguard module is not loaded on this computer, which the tunnel's lab needs"
    local compose=(docker compose -f "$ROOT/spikes/wireguard-core/peer/compose.yaml")
    [ -n "$("${compose[@]}" ps -q --status running peer 2>/dev/null)" ] || WGLAB_STARTED=1
    export WGLAB_PORT WGLAB_PORT2
    WGLAB_PORT=$(free_udp 51820)
    WGLAB_PORT2=$(free_udp $((WGLAB_PORT + 1)))
    local settings line
    settings=$("$ROOT/scripts/wglab.sh" --peers 2>"$WORK/peers.err") || { cat "$WORK/peers.err" >&2; fail "the WireGuard lab's peers did not start"; }
    while IFS= read -r line; do
        [[ $line == WGLAB_*=* ]] && export "${line%%=*}=${line#*=}"
    done <<<"$settings"
    local said
    said=$("${compose[@]}" exec -T peer python3 -I -c 'import urllib.request; print(urllib.request.urlopen("http://203.0.113.9:8080/", timeout=3).read().decode().strip())' 2>/dev/null || true)
    [ "$said" = "reached 203.0.113.9 8080" ] || fail "the lab peer does not serve option B's addresses (got '${said:-nothing}'): its image predates option B's lab"
    printf '[Interface]\nPrivateKey = %s\nAddress = 10.77.0.2/32, fd77::2/128\nDNS = 10.77.0.1\n\n[Peer]\nPublicKey = %s\nAllowedIPs = 0.0.0.0/0, ::/0\nEndpoint = 10.0.2.2:%s\n' \
        "$WGLAB_PLAIN" "$WGLAB_PEER_PUBLIC" "$WGLAB_PORT" | adb shell run-as "$PKG" sh -c "'mkdir -p files && cat > files/wg1.conf'"
    dump tunnel-store-add wg1.conf - - >"$WORK/set" || true
    adb shell run-as "$PKG" rm -f files/wg1.conf </dev/null
    TUNNEL_SLOT=$(sed -n 's/^ *tunnel-store-added \([0-9]*\)$/\1/p' "$WORK/set" | head -1)
    [ -n "$TUNNEL_SLOT" ] || fail "the lab's configuration was not kept: $(grep -E 'tunnel-store' "$WORK/set" | tr '\n' ' ')"
}

# The setup on dp-api29, once per run.
setup_emulator() {
    sdk_below 30 || echo "  note: this is not Android 10 (SDK $DEVICE_SDK): the experiments are for Android 10"
    installed "$PKG" || fail "the network part is not installed: build the lab's build and install it from its literal path, $APK_NAMED (see the top)"
    dnslab_start
    say "the DNS lab runs: b-lab.test answers $B_HOST"
    # shellcheck source=scripts/host-ports.sh
    . "$ROOT/scripts/host-ports.sh"
    host_server --tool || fail "the test server could not start"
    say "the test server listens on every address of this computer from port $PORT (HTTP $PORT, UDP echo $((PORT + 1)), the tool's own server $((PORT + 4)))"
    "$ROOT/scripts/workload-app/build.sh" >/dev/null
    "$ROOT/scripts/test-tool/build.sh" >/dev/null
    "$ROOT/scripts/proxy-fixture/build.sh" >/dev/null
    INSTALLED=1
    local app
    for app in "$TOOL" "$WORKLOAD" "$WB" "$WC" "$FIXTURE"; do adb uninstall "$app" >/dev/null 2>&1 || true; done
    adb install "$ROOT/build/workload-app/workload-app.apk" >/dev/null
    adb install "$ROOT/build/workload-app/workload-app-b.apk" >/dev/null
    adb install "$ROOT/build/workload-app/workload-app-c.apk" >/dev/null
    adb install "$ROOT/build/test-tool/test-tool.apk" >/dev/null
    adb install "$ROOT/build/proxy-fixture/proxy-fixture.apk" >/dev/null
    adb shell pm clear "$PKG" >/dev/null </dev/null
    PRIVATE_MODE=$(adb shell settings get global private_dns_mode </dev/null | tr -d '\r')
    adb shell settings put global private_dns_mode off </dev/null
    local before
    before=$(workload_lookup "probe.dnslab.test")
    EMULATOR_DNS=${before% *}
    [ "$EMULATOR_DNS" = 10.53.5.5 ] || echo "  note: the emulator's own resolver is not the lab's (probe.dnslab.test: $before); experiment 7 needs it: start the emulator with -dns-server 10.153.53.1"
    tool_start
    # The lab's CA alone before the network part's first exchange, which builds its trust once (use_lab_dns): the lab's
    # tables then take whenever they are applied, and the shipped ones answer until then (the probe of 2026-12-11).
    dnslab_push_ca "$WORK"
    tunnel_start
    [ -n "$(b_status)" ] || fail "the network part answers no standins-b status: it is not the lab's build (-Pdatapavan.standInsB=true); install it from $APK_NAMED"
    b_set off on
    say "the tunnel is up, the lab's build answers: $(b_status)"
    write_env
}

# Whether the engine's encrypted resolver answers by a way of the DNS lab's.
lab_way() { sed -n 's/^ *dns-way //p' <<<"$(dump)" | grep -qE '^(odoh|doh|dot) lab-'; }
# The same after a lookup of the shell's, a fresh name of the lab's (UID 1051's on Android 10 with nothing routed: A's
# encrypted ladder): the way is shown only once a lookup went through it, and a quiet emulator asks none (`none` for
# 50 s in experiment 7's first run of 2026-12-11).
lab_way_asked() { shell_lookup "$(fresh)"; lab_way; }
# The network part's tables read from the DNS lab; experiment 5's apps part runs before it. Waits until a way of the
# lab answers. The service's exchanger builds its trust once, at its first exchange, with the lab's CA only if the
# network part's files held it then (NetworkVpnService.labRoots, debug builds alone): tables applied after the shipped
# ones had been used fail at TLS, and the engine falls back, until the service starts again, which reads the CA anew
# (the probe of 2026-12-11: with the CA alone pushed before the start, the same apply took at the first lookup). B's
# mode is then off: callers set it after.
use_lab_dns() {
    [ "$LAB_DNS" = 0 ] || return 0
    dnslab_push "$WORK"
    dns_lab_apply
    if ! within 20 lab_way_asked; then
        echo "  note: the engine stays on '$(sed -n 's/^ *dns-way //p' <<<"$(dump)" | head -1)' after the lab's tables: its tunnel is started again"
        adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez stop true >/dev/null </dev/null
        for _ in $(seq 1 20); do vpn_up || break; sleep 1; done
        start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
        within 30 vpn_up || fail "the tunnel did not start again"
        dump dns-network-resolver "10.0.2.2:${FRONT_resolver_alt##*:}" >/dev/null
        within 30 lab_way_asked || fail "no way of the DNS lab answers the engine after its tables were applied: $(sed -n 's/^ *dns-way //p' <<<"$(dump)" | head -1)"
    fi
    LAB_DNS=1
}

# On the A40: what the maintainer set up, read, nothing changed but B's mode.
setup_a40() {
    installed "$PKG" || fail "the network part is not installed on the A40"
    vpn_up || fail "the network part's tunnel does not run on the A40: the maintainer starts it"
    [ -n "$(b_status)" ] || fail "the network part on the A40 is not the lab's build: the maintainer installs it from his terminal"
    local way
    way=$(sed -n 's/^ *dns-way //p' <<<"$(dump)" | head -1)
    case $way in
        "" | off*) fail "the encrypted resolver is off on the A40 (dns-way '${way:-none}'): forced-all would change nothing and the run would measure option A; turn it on first" ;;
    esac
    PRIVATE_MODE=""
    result "a40 private-dns-mode $(adb shell settings get global private_dns_mode </dev/null | tr -d '\r') dns-way ${way%% *}"
    write_env
}

write_env() {
    {
        printf 'venue\t%s\n' "$VENUE"
        printf 'commit\t%s\n' "$(git -C "$ROOT" rev-parse HEAD)"
        printf 'apk_sha256\t%s\n' "$( [ -f "$ROOT/$APK_NAMED" ] && sha256sum "$ROOT/$APK_NAMED" | cut -d' ' -f1 || echo -)"
        printf 'installed_apk_path\t%s\n' "$(adb shell pm path "$PKG" </dev/null | tr -d '\r' | head -1)"
        printf 'sdk\t%s\n' "$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')"
        printf 'fingerprint\t%s\n' "$(adb shell getprop ro.build.fingerprint </dev/null | tr -d '\r')"
        printf 'huge_pages\t%s\n' "$(huge_pages)"
        printf 'private_dns_mode_before\t%s\n' "${PRIVATE_MODE:-unchanged}"
        printf 'emulator_dns_probe\t%s\n' "${EMULATOR_DNS:--}"
        printf 'test_server_port\t%s\n' "${PORT:--}"
        printf 'b_status_start\t%s\n' "$(b_status)"
    } >"$OUT/env.tsv"
}

# (Experiment 11 starts its processes afresh by a force-stop instead: `fresh_network_process`.)
# The network process ended as Android's low-memory killer ends one, always-on set; where Android does not start the
# tunnel again within 15 s (Android 10 did not within 60 s, 2026-12-11, dp-api29), the service is started again from
# its screen. Prints how it came back ("always-on N s" or "started N s"), and the lab's tables are read again.
network_restart() {
    local began
    ALWAYS_ON=1
    adb shell settings put secure always_on_vpn_app "$PKG" </dev/null
    sleep 2
    kill_app_process "$PKG" "$(adb shell pidof "$PKG:network" </dev/null | tr -d '\r')" || return 1
    began=$SECONDS
    sleep 2
    LAB_DNS=0
    if within 15 vpn_up; then
        echo "always-on $((SECONDS - began)) s"
        return 0
    fi
    start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
    within 30 vpn_up || return 1
    echo "started $((SECONDS - began)) s"
}

# --- routes ---------------------------------------------------------------------------------------------------------

# The apps of the package list $1 (by commas) through the tool, the user's way, and no other app.
via_tool() {
    grep -q "chain-stored on" <<<"$(dump chain-stored on "$1")" || fail "the chain's stored setting could not be turned on for $1"
    within 40 chained || fail "the service's search did not chain through the tool"
}
# The package $1 sent through slot $2, or its other way with 0.
via_slot() {
    grep -q "tunnel-store-routed $1 $2" <<<"$(dump tunnel-store-route "$1" "$2")" || fail "$1 was not routed to slot $2"
}
# The routes of a way: who the measured app (the workload app) is routed through, and the second own app (.b) that
# keeps Android's lookups on option A's way of that column.
route_way() {
    dump chain-stored off >/dev/null
    if [ -n "$TUNNEL_SLOT" ]; then
        via_slot "$WORKLOAD" 0
        via_slot "$WB" 0
    fi
    case $1 in
        direct-enc | direct-censored | direct) via_tool "$WB" ;;
        direct-tunnel) tunnel_lab; via_slot "$WB" "$TUNNEL_SLOT" ;;
        tunnel) tunnel_lab; via_slot "$WORKLOAD" "$TUNNEL_SLOT"; via_slot "$WB" "$TUNNEL_SLOT" ;;
        tool) via_tool "$WORKLOAD,$WB" ;;
        *) fail "no such way: $1" ;;
    esac
    sleep 3
}

# --- the workload app's fetches -------------------------------------------------------------------------------------

# Fetches each name of $3 (by commas) at port $4, $5 times over, $6 ms apart, each connection within $7 ms, the first
# FETCH_WAIT ms after the app's screen was made (at once without it); each try a row of fetches.tsv under the experiment $1
# and case $2, the last case's in $WORK/rows too. Prints how many tries were ok, out of how many.
fetch_case() {
    local exp=$1 case=$2 names=$3 port=$4 repeat=${5:-1} gap=${6:-0} timeout=${7:-8000} count wait
    count=$(tr ',' '\n' <<<"$names" | grep -c . || true)
    # Every try may run into its timeout; ten minutes at most, so that an app that hangs ends in this run's own words.
    wait=$((count * repeat * (gap / 1000 + timeout / 1000 + 7) + 30 + ${FETCH_WAIT:-0} / 1000))
    [ "$wait" -le 600 ] || wait=600
    WORKLOAD_WAIT=$wait \
        workload --es fetch "$names:$port" --ei fetch-repeat "$repeat" --ei fetch-gap "$gap" --ei fetch-timeout "$timeout" ${FETCH_PATH:+--es fetch-path "$FETCH_PATH"} \
            ${FETCH_WAIT:+--ei fetch-wait "$FETCH_WAIT"} ||
        echo "  note: the workload app did not finish case $case in time" >&2
    { workload_log | grep '^fetch ' || true; } | awk -v e="$exp" -v c="$case" 'BEGIN { OFS = "\t" } {
        last = $12; for (i = 13; i <= NF; i++) last = last " " $i
        print e, c, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, last }' >"$WORK/rows"
    workload_log | sed -n 's/^fetch-waited //p' >"$WORK/waited" || true
    cat "$WORK/rows" >>"$OUT/fetches.tsv"
    awk -F'\t' '$11 == "ok" { ok++ } END { printf "%d/%d\n", ok, NR }' "$WORK/rows"
}
# The last case's tries in their order, each its lookup and its connection by a plus and the whole after a slash, in ms, or
# how it failed: a slow stretch, or one that waited for a held way, shows in the log itself.
each_try() { awk -F'\t' '{ printf "%s%s", (NR > 1 ? " " : ""), ($11 == "ok" ? $7 "+" $8 "/" $10 : $11) }' "$WORK/rows"; }
# The tries of the last case that were not answered, each a result line after $1: its number, how it failed, after how many
# ms, and its last line, which for a download says how many bytes came. On the emulator the network part's dump beside them,
# with what became of each flow, in $OUT/$2; not on a phone, whose dump names its apps' real destinations.
lost_tries() {
    local line
    awk -F'\t' '$11 != "ok" { print "try " $3 " " $11 " after " $10 " ms, " $13 }' "$WORK/rows" |
        while IFS= read -r line; do result "$1 not answered: $line"; done
    [ "$VENUE" != emulator ] || dump >"$OUT/$2" || true
}
# The median and the 90th percentile of the column $3 (resolve 7, connect 8, first byte 9, total 10) over the tries of
# the experiment $1 and case $2 that were ok: "MEDIAN P90", or "- -".
stats() {
    awk -F'\t' -v e="$1" -v c="$2" -v k="$3" '$1 == e && $2 == c && $11 == "ok" && $k ~ /^[0-9]+$/ { print $k }' "$OUT/fetches.tsv" |
        sort -n | awk '{ a[NR] = $1 } END {
            if (NR == 0) { print "- -"; exit }
            m = (NR % 2) ? a[(NR + 1) / 2] : (a[NR / 2] + a[NR / 2 + 1]) / 2
            p = int(NR * 0.9); if (p < NR * 0.9) p++; if (p < 1) p = 1
            print m, a[p] }'
}
case_line() {
    local r c f t
    r=$(stats "$1" "$2" 7) c=$(stats "$1" "$2" 8) f=$(stats "$1" "$2" 9) t=$(stats "$1" "$2" 10)
    echo "resolve ${r/ //} connect ${c/ //} first-byte ${f/ //} total ${t/ //} (median/p90 ms)"
}
# How many connections to port $1 the test tool's own log says it opened since the workload app started, which clears the
# log; with $2, those asked of it by that name. A chained app's connection that leaves another way is in no line of it.
tool_opened() { tool_log | awk -v p="$1" -v n="${2:-}" '$1 == "connect" && NF == 3 && $3 == p && (n == "" || $2 == n) { k++ } END { print k + 0 }'; }
# The rows of the experiment $1 and case $2 whose answer named another address than $3 (the tunnel's cross-mapping).
crossed() {
    awk -F'\t' -v e="$1" -v c="$2" '$1 == e && $2 == c && $11 == "ok" { print $4, $13 }' "$OUT/fetches.tsv" |
        awk '{ n = $1; sub(/-.*/, "", n); sub(/^a/, "", n); at = ""
            for (i = 2; i < NF; i++) if ($i == "reached") at = $(i + 1)
            if (at != "203.0.113." n) bad++ } END { print bad + 0 }'
}

uptime_ms() { adb shell cat /proc/uptime </dev/null | tr -d '\r' | awk '{ printf "%d\n", $1 * 1000 }'; }
# After the moment $3 (ms on the boot clock) in the experiment $1's case $2: tries that failed, how they failed, and
# the time to the first ok try ("never" when none).
# That first ok try may still be one from before the event took hold (the tunnel's stop, run 51026981333): the recovery
# b_check.py judges is the longest time without an answer, read from the tries themselves.
recovery() {
    awk -F'\t' -v e="$1" -v c="$2" -v t="$3" '$1 == e && $2 == c && $12 + 0 >= t + 0 {
            if ($11 == "ok") { if (first == "") first = $12 - t } else { failed++; kinds[$11]++ } }
        END {
            k = ""; for (x in kinds) k = k (k == "" ? "" : ",") x ":" kinds[x]
            printf "failed %d (%s) first-ok-after %s ms\n", failed, (k == "" ? "-" : k), (first == "" ? "never" : first) }' "$OUT/fetches.tsv"
}
# Starts a fetch loop of the workload app without waiting for it.
fetch_loop_start() {
    adb shell am force-stop "$WORKLOAD" </dev/null
    clear_log
    start_w -n "$WORKLOAD/.WorkActivity" --es fetch "$1" --ei fetch-repeat "$2" --ei fetch-gap 1000 --ei fetch-timeout "$3" >/dev/null
}
fetch_lines() { workload_log | grep -c '^fetch ' || true; }
# Waits for the loop's end ($1 seconds at most), and keeps its rows under the experiment $2 and case $3.
fetch_loop_end() {
    local deadline=$((SECONDS + $1))
    while [ "$SECONDS" -lt "$deadline" ]; do
        grep -qx done <<<"$(workload_log)" && break
        sleep 2
    done
    { workload_log | grep '^fetch ' || true; } | awk -v e="$2" -v c="$3" 'BEGIN { OFS = "\t" } {
        last = $12; for (i = 13; i <= NF; i++) last = last " " $i
        print e, c, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, last }' >>"$OUT/fetches.tsv"
}

# The flows the engine keeps of the UID $1, by outcome, and how many went to a stand-in: "opened N failed N standin N".
flows_of_uid() {
    flows | awk -v u="$1" '$4 == u { if ($5 == "opened") o++; else f++; split($3, d, ":"); if (d[1] ~ /^198\.1[89]\./) s++ }
        END { printf "opened %d failed %d standin %d\n", o, f, s }'
}
screenshot() { adb exec-out screencap -p >"$OUT/$1.png" 2>/dev/null || true; }
chrome_first_run() {
    dump_screen || return 1
    adb shell cat "$DUMP" </dev/null 2>/dev/null | grep -qE 'text="(Accept & continue|Welcome to Chrome|Use without an account)'
}
chrome_open() {
    adb shell am start -a android.intent.action.VIEW -d "$1" -n "$CHROME/com.google.android.apps.chrome.Main" </dev/null >/dev/null 2>&1
}

# --- experiment 4: time to first byte --------------------------------------------------------------------------------

# The names of a case of experiment 4, by commas: WAY KIND MODE-INDEX. Each way and mode has names of its own, so that
# no case finds another's in a cache or in B's map; the lab peer's answer them by their first label.
names_of() {
    local way=$1 kind=$2 m=$3 i out="" code
    case $way in direct-enc) code=e ;; direct-censored) code=c ;; tool) code=t ;; *) code=x ;; esac
    case $way/$kind in
        direct-tunnel/fresh) for i in $(seq 1 "$TRIES"); do out+="h$RUN-$m-$i.b-lab.test,"; done ;;
        direct-tunnel/warm) out="h$RUN-$m-w.b-lab.test," ;;
        tunnel/fresh) for i in $(seq 1 "$TRIES"); do out+="a$((30 + i))-$RUN-$m.b-lab.test,"; done ;;
        tunnel/warm) out="a29-$RUN-$m-w.b-lab.test," ;;
        */fresh) for i in $(seq 1 "$TRIES"); do out+="f$RUN-$code$m-$i.b-lab.test,"; done ;;
        */warm) out="w$RUN-$code$m.warm.b-lab.test," ;;
    esac
    echo "${out%,}"
}

experiment_4() {
    use_lab_dns
    local ways=(${B_WAYS:-direct-enc direct-tunnel direct-censored tunnel tool}) way modes mode m port kind names got map=""
    # The tool resolves at its far end, as real tools do: every name of its cases in its map.
    for m in 1 2 3; do
        for kind in fresh warm; do
            for names in $(names_of tool "$kind" "$m" | tr ',' ' '); do map+="$names=$B_HOST,"; done
        done
    done
    for way in "${ways[@]}"; do
        case $way in
            direct-tunnel | direct-censored) modes=(A B-fetch-on) ;;
            *) modes=(A B-fetch-on B-fetch-off) ;;
        esac
        if [ "$way" = tool ]; then
            adb shell am force-stop "$TOOL" </dev/null
            tool_start --es map "${map%,}"
        fi
        route_way "$way"
        # ODoH censored (the relay and both targets, whose fronts also serve the targets' own DoH): A's way is then
        # its lowest encrypted rung, the presets. Not every encrypted front, which would leave A no rung at all here:
        # its next one, the tool's path, reaches the same censored fronts in this lab, unlike a real tool's far end.
        if [ "$way" = direct-censored ]; then
            censor_encrypted drop relay target-a target-b
            result "4 direct-censored censors relay target-a target-b (drop): A's way is the presets' rung; the tool's rung is not measured here"
        fi
        port=$PORT
        [ "$way" != tunnel ] || port=8080
        m=0
        for mode in "${modes[@]}"; do
            m=$((m + 1))
            set_label "$mode"
            sleep 2
            note_status 4 "$way/$mode" before
            got=$(FETCH_WAIT=$START_MS fetch_case 4 "$way/$mode/fresh" "$(names_of "$way" fresh "$m")" "$port")
            [ "$way" != tool ] || result "4 $way $mode fresh through-tool $(tool_opened "$port")"
            result "4 $way $mode fresh ok $got $(case_line 4 "$way/$mode/fresh")"
            result "4 $way $mode fresh begun $(cat "$WORK/waited") ms after the app's start, each lookup+connection/whole: $(each_try)"
            names=$(names_of "$way" warm "$m")
            fetch_case 4 "$way/$mode/warm-up" "$names" "$port" >/dev/null
            # Java keeps an answer 2 s (libcore's AddressCache): 2.1 s apart, each try asks Android's resolver.
            got=$(fetch_case 4 "$way/$mode/warm" "$names" "$port" "$TRIES" 2100)
            [ "$way" != tool ] || result "4 $way $mode warm through-tool $(tool_opened "$port")"
            result "4 $way $mode warm ok $got $(case_line 4 "$way/$mode/warm")"
            if [ "$way" = tunnel ]; then
                result "4 $way $mode cross-mapped $(( $(crossed 4 "$way/$mode/fresh") + $(crossed 4 "$way/$mode/warm") )) (answers naming another address than their name's)"
            fi
            note_status 4 "$way/$mode" after
        done
        [ "$way" != direct-censored ] || censor_encrypted pass
        # The settle numbers: B's added time over A's, at the median of the whole fetch and of the lookup.
        for mode in "${modes[@]:1}"; do
            for kind in fresh warm; do
                local a b ar br
                read -r a _ <<<"$(stats 4 "$way/A/$kind" 10)"
                read -r b _ <<<"$(stats 4 "$way/$mode/$kind" 10)"
                read -r ar _ <<<"$(stats 4 "$way/A/$kind" 7)"
                read -r br _ <<<"$(stats 4 "$way/$mode/$kind" 7)"
                result "4 settle $way $kind $mode-minus-A total $(awk -v a="$a" -v b="$b" 'BEGIN { if (a == "-" || b == "-") print "-"; else printf "%+.1f", b - a }') ms resolve $(awk -v a="$ar" -v b="$br" 'BEGIN { if (a == "-" || b == "-") print "-"; else printf "%+.1f", b - a }') ms (bar: under 5 ms warm; at most one lookup on the way cold)"
            done
        done
    done
    adb shell am force-stop "$TOOL" </dev/null
    tool_start
}

# --- experiment 5: breakage ------------------------------------------------------------------------------------------

app_present() { installed "$1" && echo yes || echo no; }

# The image's apps, under the engine's own resolvers (no lab tables yet).
experiment_5_apps() {
    local modes=(${B_MODES:-A B-auto}) way mode app uid sites site n verdict line
    sites=(${B_SITES:-https://www.wikipedia.org/ https://www.bbc.com/ https://github.com/ https://www.openstreetmap.org/ https://www.cloudflare.com/})
    if [ "$LAB_DNS" = 1 ]; then
        result "5 apps skipped: the engine reads the lab's tables already; run experiment 5 first or alone"
        return 0
    fi
    result "5 present chrome $(app_present "$CHROME") youtube $(app_present com.google.android.youtube) maps $(app_present com.google.android.apps.maps) gms $(app_present com.google.android.gms)"
    # After a lookup of the shell's: the way is shown only once a lookup went through it (`lab_way_asked`).
    # Any encrypted way of the engine's (core/net/src/engine/resolver.rs: `odoh RELAY TARGET`, `doh-target TARGET`,
    # `preset ID`). Until 2026-12-22 `doh-target` was not among them, and run 51026981333, whose oblivious way did not
    # answer from GitHub, skipped this part on a resolver that did.
    own_way() { shell_lookup "$(fresh)"; sed -n 's/^ *dns-way //p' <<<"$(dump)" | grep -qE '^(odoh|doh-target|preset) '; }
    if ! within 30 own_way; then
        result "5 apps skipped: the engine's own resolvers do not answer here (dns-way $(sed -n 's/^ *dns-way //p' <<<"$(dump)" | head -1)), and real sites need them"
        return 0
    fi
    result "5 dns-way $(sed -n 's/^ *dns-way //p' <<<"$(dump)" | head -1) (the engine's own resolvers: real sites need them)"
    for way in direct tool; do
        if [ "$way" = direct ]; then via_tool "$WB"; else via_tool "$CHROME,com.google.android.youtube,com.google.android.apps.maps,$WB"; fi
        sleep 3
        for mode in "${modes[@]}"; do
            set_label "$mode"
            note_status 5 "apps/$way/$mode" before
            if installed "$CHROME"; then
                uid=$(uid_of "$CHROME")
                n=0
                for site in "${sites[@]}"; do
                    n=$((n + 1))
                    chrome_open "$site"
                    sleep "${B_PAGE_WAIT:-15}"
                    if chrome_first_run; then
                        result "5 apps $way $mode chrome blocked by its first-run screen (terms): the maintainer's; Chrome is skipped"
                        screenshot "5-$way-$mode-chrome-first-run"
                        adb shell am force-stop "$CHROME" </dev/null
                        break
                    fi
                    screenshot "5-$way-$mode-chrome-$n"
                    verdict=shown
                    adb shell cat "$DUMP" </dev/null 2>/dev/null | grep -qE "site can.t be reached|ERR_[A-Z_]+|No internet" && verdict=error-page
                    result "5 apps $way $mode chrome $site $verdict, flows $(flows_of_uid "$uid")"
                done
                adb shell am force-stop "$CHROME" </dev/null
            fi
            for app in com.google.android.youtube com.google.android.apps.maps; do
                installed "$app" || continue
                adb shell monkey -p "$app" -c android.intent.category.LAUNCHER 1 </dev/null >/dev/null 2>&1 || true
                sleep 25
                screenshot "5-$way-$mode-${app##*.}"
                result "5 apps $way $mode ${app##*.} shown, flows $(flows_of_uid "$(uid_of "$app")") (marked from its screen and A's)"
                adb shell am force-stop "$app" </dev/null
            done
            line=$(adb shell dumpsys activity service com.google.android.gms/.gcm.GcmService </dev/null 2>/dev/null | tr -d '\r' | grep -m1 -iE 'connected|connection' | sed 's/^ *//' || true)
            result "5 apps $way $mode gms-fcm ${line:-unknown}, flows $(flows_of_uid "$(uid_of com.google.android.gms)")"
            auto_line 5 "apps/$way/$mode" "$mode"
            note_status 5 "apps/$way/$mode" after
        done
    done
}

# The auto runs: the share of lookups Android names no app for that B gave a stand-in, and beside them the flows of
# lookups apps made under their own UIDs (`named`), which stay A's and turn nothing off, with the last of those UIDs.
# Each count is the case's own: B's counters run on through the cases, so what they read before it (its row `before` of
# status.tsv) is taken off.
auto_line() {
    [ "$3" = B-auto ] || return 0
    local line before key said=""
    line=$(b_status)
    before=$(awk -F'\t' -v e="$1" -v c="$2" '$1 == e && $2 == c && $3 == "before" { row = $4 } END { print row }' "$OUT/status.tsv")
    for key in named asked given real off full; do
        said+="$key $(( $(b_field "$key" "$line") - $(b_field "$key" "$before") )) "
    done
    result "$1 auto $2 ${said}share-given $(awk '{ print ($4 > 0) ? sprintf("%.2f", $6 / $4) : "-" }' <<<"$said") asked-by $(b_field asked-by "$line")"
}

# The project's own fixtures, under the lab's resolvers.
experiment_5_fixtures() {
    use_lab_dns
    local modes=(${B_MODES:-A B-auto}) way mode name said line dns
    # The network part's own DNS address, as Android's resolver asks it (the dump's third address).
    dns=$(sed -n 's/^ *addresses [^ ]* [^ ]* \([^ ]*\) .*/\1/p' <<<"$(dump)")
    [ -n "$dns" ] || fail "the dump names no DNS address of the network part's"
    for way in direct tool tunnel; do
        # The tool alone knows where the names under far.b-lab.test are (scripts/dnslab/py/dnsserver.py).
        if [ "$way" = tool ]; then
            adb shell am force-stop "$TOOL" </dev/null
            tool_start --es map "$(for mode in "${modes[@]}"; do printf 'x%s-%s-tool.far.b-lab.test=%s,' "$RUN" "${mode,,}" "$B_HOST"; done | sed 's/,$//')"
        fi
        route_way "$way"
        for mode in "${modes[@]}"; do
            set_label "$mode"
            note_status 5 "fixtures/$way/$mode" before
            name="t$RUN-${mode,,}-$way.b-lab.test"
            [ "$way" != tunnel ] || name="a40-$RUN-${mode,,}.b-lab.test"
            if [ "$way" = tunnel ]; then
                said=$(fetch_case 5 "fixtures/$way/$mode/tcp" "$name" 8080 1 0 8000)
                result "5 fixtures $way $mode workload-tcp ok $said"
                workload --es udp "a41-$RUN-${mode,,}.b-lab.test:7007" || true
                result "5 fixtures $way $mode workload-udp $(workload_log | grep '^udp ' | tail -1 | awk '{ $1 = ""; $2 = ""; sub(/^ +/, ""); print }')"
                # Two names of one address, one app port (M2): both carried through the tunnel.
                workload --es udp-pair "a42-$RUN-${mode,,}-x.b-lab.test,a42-$RUN-${mode,,}-y.b-lab.test:7007" || true
            else
                workload --es tcp "$name:$PORT" || true
                result "5 fixtures $way $mode workload-tcp $(workload_log | grep '^tcp ' | tail -1 | awk '{ $1 = ""; $2 = ""; sub(/^ +/, ""); print }')"
                workload --es udp "u$RUN-${mode,,}-$way.b-lab.test:$((PORT + 1))" || true
                result "5 fixtures $way $mode workload-udp $(workload_log | grep '^udp ' | tail -1 | awk '{ $1 = ""; $2 = ""; sub(/^ +/, ""); print }')"
                # Two names of one address from one socket: B's direct UDP collision (step 6's gap), counted.
                workload --es udp-pair "c$RUN-${mode,,}-$way-x.b-lab.test,c$RUN-${mode,,}-$way-y.b-lab.test:$((PORT + 1))" || true
            fi
            result "5 fixtures $way $mode udp-pair $(workload_log | grep '^udp-pair ' | tail -1 | awk '{ print $NF }') of 2 (two names of one address, one socket)"
            if [ "$way" != tunnel ]; then
                adb shell am force-stop "$FIXTURE" </dev/null
                clear_log
                start_w -n "$FIXTURE/.ProxyActivity" --es action webview --es url "http://v$RUN-${mode,,}-$way.b-lab.test:$PORT/ping" >/dev/null
                for _ in $(seq 1 30); do grep -qx done <<<"$(tag_log DatapavanProxyFixture)" && break; sleep 1; done
                result "5 fixtures $way $mode webview $(tag_log DatapavanProxyFixture | grep '^webview ' | tail -1 | cut -d' ' -f2-)"
                said=$(adb shell "ping -c 2 -W 2 p$RUN-${mode,,}-$way.b-lab.test >/dev/null 2>&1 && echo answered || echo no-answer" </dev/null | tr -d '\r')
                result "5 fixtures $way $mode ping $said (ICMP to a stand-in is refused by design: B's gap, not its breakage)"
            fi
            # A name whose server only the tool knows: by the address every other resolver gives it, nothing answers, directly
            # or through the tool. Under B a chained app's connection carries the name to the tool, and is answered.
            if [ "$way" != tunnel ]; then
                name="x$RUN-${mode,,}-$way.far.b-lab.test"
                workload --es tcp "$name:$PORT" || true
                result "5 fixtures $way $mode far through-tool $(tool_opened "$PORT" "$name") $(workload_log | grep '^tcp ' | tail -1 | awk '{ $1 = ""; $2 = ""; sub(/^ +/, ""); print }')"
            fi
            # The gate per lookup: the app's own lookup, from its own socket and so under its own UID, as Chrome's DNS
            # client makes one on Android 10, then at once a fetch by name through Android's resolver. The first is A's
            # (a real address for a direct app), and the second still gets B's stand-in and is answered.
            name="n$RUN-${mode,,}-$way.b-lab.test"
            [ "$way" != tunnel ] || name="a43-$RUN-${mode,,}.b-lab.test"
            workload --es own-dns "own-$name@$dns" --es fetch "$name:$([ "$way" = tunnel ] && echo 8080 || echo "$PORT")" || true
            result "5 fixtures $way $mode gate own-lookup $(workload_log | awk '$1 == "own-dns" { print ($3 == "failed:") ? "failed" : $3 }' | tail -1) then fetch $(workload_log | awk '$1 == "fetch" { print $5, $10 }' | tail -1)"
            auto_line 5 "fixtures/$way/$mode" "$mode"
            note_status 5 "fixtures/$way/$mode" after
            line=$(b_status)
            result "5 fixtures $way $mode b held $(b_field held "$line") dialled $(b_field dialled "$line") failed $(b_field failed "$line") tunnelled $(b_field tunnelled "$line") v6only $(b_field v6only "$line") collision $(b_field collision "$line") udp-direct $(b_field udp-direct "$line") udp-collision $(b_field udp-collision "$line") full $(b_field full "$line") unknown $(b_field unknown "$line") refused-stranger $(b_field refused-stranger "$line")"
        done
    done
}

# On the A40: the maintainer's apps under A, auto and forced-all, each from its launcher, no input past that.
experiment_5_a40() {
    [ -n "${B_A40_APPS:-}" ] || fail "B_A40_APPS names the A40's apps for experiment 5 (packages, by commas)"
    local mode app uid modes=(${B_MODES:-A B-auto B-forced-all})
    for mode in "${modes[@]}"; do
        set_label "$mode"
        note_status 5 "a40/$mode" before
        for app in ${B_A40_APPS//,/ }; do
            installed "$app" || { result "5 a40 $mode $app not installed"; continue; }
            uid=$(uid_of "$app")
            call_idle || fail "the phone is in a call"
            adb shell monkey -p "$app" -c android.intent.category.LAUNCHER 1 </dev/null >/dev/null 2>&1 || true
            sleep 30
            screenshot "5-a40-$mode-$app"
            result "5 a40 $mode $app flows $(flows_of_uid "$uid") b $(b_status | cut -d' ' -f2-)"
            call_idle || fail "the phone is in a call"
            adb shell am force-stop "$app" </dev/null
        done
        auto_line 5 "a40/$mode" "$mode"
        note_status 5 "a40/$mode" after
    done
}

# --- experiment 6: engine restart ------------------------------------------------------------------------------------

experiment_6() {
    use_lab_dns
    route_way direct
    local events=(${B_EVENTS:-handover spare kill profile}) event mode name at before after end lost came
    for event in "${events[@]}"; do
        for mode in A B-fetch-on; do
            set_label "$mode"
            name="r$RUN-$event-${mode,,}.b-lab.test"
            fetch_loop_start "$name:$PORT" 50 2000
            for _ in $(seq 1 40); do [ "$(fetch_lines)" -ge 8 ] && break; sleep 1; done
            [ "${B_CHROME:-}" != 1 ] || chrome_open "http://k$RUN-$event.b-lab.test:$PORT/ping"
            before=$(b_status)
            note_status 6 "$event/$mode" before
            at=$(uptime_ms)
            case $event in
                handover) dump setup-again >/dev/null ;;
                spare) dump addresses-force spare >/dev/null ;;
                kill)
                    came=$(network_restart) || came="never"
                    # Set in network_restart's subshell: kept here too.
                    ALWAYS_ON=1
                    LAB_DNS=0
                    result "6 $event $mode the tunnel came back: $came"
                    # A real B keeps its setting: the new engine is given the lab's tables and the case's mode again.
                    use_lab_dns
                    set_label "$mode"
                    ;;
                profile)
                    profile_while_running "$PKG" on || result "6 $event $mode ADR 0047's switch was not applied"
                    screen_off_on
                    ;;
            esac
            after=$(b_status)
            note_status 6 "$event/$mode" after
            fetch_loop_end 200 6 "$event/$mode"
            # The flows that met a stand-in the map did not hold, over the whole loop: read at its end, since they come after
            # the event. A new engine counts from 0, so its count is taken whole; the clear leaves the engine.
            end=$(b_status)
            lost=$(b_field unknown "$end")
            [ "$event" != profile ] || lost=$((lost - $(b_field unknown "$before")))
            result "6 $event $mode $(recovery 6 "$event/$mode" "$at"); b before held $(b_field held "$before") mode $(b_field mode "$before"), after held $(b_field held "$after") mode $(b_field mode "$after"), at the end held $(b_field held "$end") full $(b_field full "$end") unknown +$lost"
            [ "${B_CHROME:-}" != 1 ] || { chrome_open "http://k$RUN-$event.b-lab.test:$PORT/ping"; sleep 10; screenshot "6-$event-$mode-chrome"; }
            case $event in
                spare) dump addresses-force auto >/dev/null; within 20 vpn_up || true ;;
                profile) profile_while_running "$PKG" off || true ;;
            esac
            sleep 5
        done
    done
}

# --- experiment 7: stale stand-ins after the tunnel stops ------------------------------------------------------------

experiment_7() {
    local mode name target at modes after_route
    if [ "$VENUE" = emulator ]; then
        [ "${EMULATOR_DNS:-}" = 10.53.5.5 ] || fail "experiment 7 needs the emulator's own resolver to be the lab's: start it with -dns-server 10.153.53.1"
        use_lab_dns
        route_way direct
        modes=(A B-fetch-on)
        result "7 host-route-198.18.0.1 $(ip route get 198.18.0.1 2>/dev/null | head -1 | sed 's/ uid [0-9]*//')"
    else
        installed "$WORKLOAD" || fail "experiment 7 on the A40 needs the workload app, which the maintainer installs from his terminal"
        modes=(A B-forced-all)
    fi
    for mode in "${modes[@]}"; do
        vpn_up || {
            [ "$VENUE" = a40 ] && call_idle
            start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
            within 20 vpn_up || fail "the tunnel did not come back for experiment 7"
            if [ "$VENUE" = emulator ]; then LAB_DNS=0; use_lab_dns; route_way direct; fi
        }
        set_label "$mode"
        if [ "$VENUE" = emulator ]; then target="s$RUN-${mode,,}.warm.b-lab.test:$PORT"; else target=${B_A40_FETCH:-example.com:80}; fi
        [ "$VENUE" = emulator ] || call_idle || fail "the phone is in a call"
        fetch_loop_start "$target" 100 1000
        for _ in $(seq 1 40); do [ "$(fetch_lines)" -ge 10 ] && break; sleep 1; done
        [ "${B_CHROME:-}" != 1 ] || chrome_open "http://c$RUN-${mode,,}.warm.b-lab.test:$PORT/ping"
        note_status 7 "$mode" before
        at=$(uptime_ms)
        [ "$VENUE" = emulator ] || call_idle || fail "the phone is in a call"
        adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez stop true >/dev/null </dev/null
        for _ in $(seq 1 20); do vpn_up || break; sleep 1; done
        after_route=$(adb shell ip route get 198.18.0.1 </dev/null 2>/dev/null | tr -d '\r' | head -1)
        fetch_loop_end 200 7 "$mode"
        result "7 $mode tunnel stopped at the 10th fetch: $(recovery 7 "$mode" "$at"); the device's route for 198.18.0.1 after: ${after_route:-none} (bound: Java 2 s, Chromium 60 s)"
        if [ "${B_CHROME:-}" = 1 ]; then chrome_open "http://c$RUN-${mode,,}.warm.b-lab.test:$PORT/ping"; sleep 10; screenshot "7-$mode-chrome"; fi
    done
    vpn_up || {
        [ "$VENUE" = a40 ] && call_idle
        start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
        within 20 vpn_up || true
    }
    if [ "$VENUE" = emulator ]; then LAB_DNS=0; use_lab_dns; fi
}

# --- experiment 10: the tool reconnecting, and what goes plain -------------------------------------------------------

resolver_lines() { "$LAB" log resolver 2>/dev/null | tr -d '\000' | grep -c '^query ' || true; }
# The roles of the names under b-lab.test the lab's network resolver was asked in plain since its line $1: the tool's
# names (o...), the direct app's (p...), others; "none" when none.
plain_roles() {
    "$LAB" log resolver 2>/dev/null | tr -d '\000' | grep '^query ' | tail -n +$(($1 + 1)) |
        sed -n 's/.* name=\([^ ]*\.b-lab\.test\) .*/\1/p' | sort -u |
        awk '{ r = ($1 ~ /^o/) ? "tool" : ($1 ~ /^p/) ? "app" : "other"; seen[r] = 1 } END {
            s = ""; for (x in seen) s = s (s == "" ? "" : ",") x; print (s == "" ? "none" : s) }'
}
# The tool's own connection to $1, as `own` opens it: "open", "failed ...", or "no-answer".
own_to() {
    clear_log
    adb shell am start-foreground-service -n "$TOOL/.ToolService" --ez stop-own true </dev/null >/dev/null
    sleep 1
    clear_log
    adb shell am start-foreground-service -n "$TOOL/.ToolService" --es own "$1" </dev/null >/dev/null
    local line=""
    for _ in $(seq 1 25); do
        line=$(tool_log | grep -E '^own .* (open|failed|refused)' | tail -1 || true)
        [ -n "$line" ] && break
        sleep 1
    done
    case $line in
        *" open") echo open ;;
        "") echo no-answer ;;
        *) echo "failed:$(sed 's/.*failed: //; s/.*refused: //; s/[^A-Za-z]*$//; s/ /-/g' <<<"$line" | cut -c1-60)" ;;
    esac
}

experiment_10() {
    use_lab_dns
    local modes=(${B_MODES:-A B-fetch-on B-fetch-off}) mode tool_name mark own case
    # The measured app goes through the tool, so that it is chained and the gate holds; the copy .c fetches directly.
    route_way tool
    for mode in "${modes[@]}"; do
        set_label "$mode"
        tool_name="o$RUN-${mode,,}.b-lab.test:$((PORT + 4))"
        for case in first again censored handover process; do
            mark=$(resolver_lines)
            note_status 10 "$mode/$case" before
            case $case in
                censored)
                    censor_encrypted drop
                    adb shell am force-stop "$WC" </dev/null
                    adb shell am start -n "$WC/org.visadahyu.datapavan.workload.WorkActivity" --es fetch "p$RUN-${mode,,}.b-lab.test:$PORT" </dev/null >/dev/null
                    ;;
                handover) dump setup-again >/dev/null; sleep 5 ;;
                process)
                    network_restart >/dev/null || result "10 $mode $case the tunnel did not come back"
                    use_lab_dns
                    set_label "$mode"
                    within 40 chained || true
                    ;;
            esac
            own=$(own_to "$tool_name")
            sleep 4
            [ "$case" != censored ] || censor_encrypted pass
            note_status 10 "$mode/$case" after
            result "10 $mode $case own $own plain $(plain_roles "$mark")"
        done
        if [ "$mode" = B-fetch-off ]; then
            # Fetch off, the ways censored, the tool's name not yet learned: its first connection is refused, and
            # nothing goes plain, as under A, where its lookup fails.
            mark=$(resolver_lines)
            censor_encrypted drop
            own=$(own_to "o$RUN-unlearned.b-lab.test:$((PORT + 4))")
            sleep 4
            censor_encrypted pass
            result "10 $mode unlearned-censored own $own plain $(plain_roles "$mark") (wanted: refused, none)"
        fi
    done
    # The settle numbers: in each case B's plain roles within A's, and within the tool's alone.
    awk '$1 == "result" && $2 == "10" && $5 == "own" { plain[$3 " " $4] = $NF }
        END {
            n = split("first again censored handover process", cases, " ")
            for (i = 1; i <= n; i++) for (m in plain) {
                split(m, w, " "); if (w[2] != cases[i] || w[1] == "A") continue
                a = plain["A " cases[i]]; b = plain[m]; ok = "yes"
                k = split(b, roles, ","); for (j = 1; j <= k; j++) if (roles[j] != "none" && index("," a ",", "," roles[j] ",") == 0) ok = "NO"
                tool = (b == "none" || b == "tool") ? "yes" : "NO"
                printf "result 10 settle %s %s plain %s within A (%s) %s, the tool'"'"'s alone %s\n", w[1], cases[i], b, a, ok, tool
            }
        }' "$OUT/results.txt" | tee -a "$OUT/results.txt"
}

# --- experiment 11: memory and CPU ---------------------------------------------------------------------------------

# The kernel's transparent huge pages, as set now: "always", "madvise", "never", or "-" where it cannot be read. Android
# 10's pinned image has "always", under which the release build's footprint read 37.3 MB with the service alone, and 27.2
# with "never", for the same live memory (run 51026981333; docs/spikes/2026-12-bh8-stand-ins.md).
huge_pages() {
    local said
    said=$({ adb shell su 0 cat /sys/kernel/mm/transparent_hugepage/enabled </dev/null 2>/dev/null || true; } | sed -n 's/.*\[\([a-z]*\)\].*/\1/p')
    echo "${said:--}"
}
# The network process's footprint, native heap, native heap allocated (the Native Heap row's Heap Alloc, the live memory
# the allocator handed out, whatever pages it keeps) and huge pages (its AnonHugePages, by the image's root), in KB:
# "FOOTPRINT NATIVE ALLOC HUGE", "-" for what could not be read.
footprint_kb() {
    local pid huge dump=$WORK/meminfo
    pid=$(adb shell pidof "$PKG:network" </dev/null | tr -d '\r')
    [ -n "$pid" ] || { echo "- - - -"; return; }
    huge=""
    [ "$VENUE" != emulator ] || huge=$({ adb shell su 0 cat "/proc/$pid/smaps_rollup" </dev/null 2>/dev/null || true; } | tr -d '\r' | awk '$1 == "AnonHugePages:" { print $2; exit }')
    { adb shell dumpsys meminfo -d "$pid" </dev/null || true; } | tr -d '\r' >"$dump"
    python3 -I "$ROOT/scripts/network-memory.py" read "$dump" |
        awk -v alloc="$(awk '$1 == "Native" && $2 == "Heap" && NF >= 9 { print $(NF - 1); exit }' "$dump")" -v huge="${huge:--}" \
            '{ v[$1] = $2 } END { print v["footprint"], v["native_heap"], (alloc == "" ? "-" : alloc), huge }'
}
# How often the network part gave its freed pages back (FreedPages, 5 s after the last of its screens stops): the state
# docs/network-memory.md's `alone` is read in, so that a read here is one of what the process holds, not of its start.
given_back() { sed -n 's/^ *freed-pages given \([0-9]*\) .*/\1/p' <<<"$(dump)" | head -1; }
# The network screen opened (and the tunnel started, with $1 = start) and left by Home, until the freed pages were given
# back once more.
screen_and_back() {
    local before
    before=$(given_back)
    if [ "$VENUE" = a40 ]; then call_idle || fail "the phone is in a call"; fi
    if [ "${1:-}" = start ]; then
        start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
        within 30 vpn_up || fail "the tunnel did not come up in a new process"
        before=0
    else
        start_w -n "$PKG/$NETWORK_SCREEN" >/dev/null
    fi
    if [ "$VENUE" = a40 ]; then call_idle || fail "the phone is in a call"; fi
    adb shell input keyevent KEYCODE_HOME </dev/null
    more_given() { local now; now=$(given_back); [ "${now:-0}" -gt "${before:-0}" ]; }
    within 40 more_given || fail "the network part did not give its freed pages back within 40 s of its screen's close"
}
# A network process of its own for a cycle, as the release check's cycles have (scripts/network-memory.sh): a
# force-stop, then the tunnel started from its screen and the screen left. The allocator keeps what a clear freed, and a
# later fill reuses it. Its 0-name point is read only once the process settled: its freed pages given back, then two
# reads 5 s apart within 256 KB of native heap. The runs of 2026-12-11 and 12 read it before that, over a moving start.
fresh_network_process() {
    if [ "$VENUE" = a40 ]; then call_idle || fail "the phone is in a call"; fi
    adb shell am force-stop "$PKG" </dev/null
    LAB_DNS=0
    sleep 2
    screen_and_back start
    local before after
    before=$(footprint_kb)
    for _ in $(seq 1 18); do
        sleep 5
        after=$(footprint_kb)
        awk -v a="$(cut -d' ' -f2 <<<"$before")" -v b="$(cut -d' ' -f2 <<<"$after")" 'BEGIN { d = b - a; exit !(a != "-" && b != "-" && d < 256 && d > -256) }' && return 0
        before=$after
    done
    echo "  note: the network process's native heap did not settle within 90 s"
}
# Three reads 3 s apart, the median of each column: "FOOTPRINT NATIVE ALLOC HUGE".
settled_kb() {
    local reads="" k out=""
    for _ in 1 2 3; do
        reads+="$(footprint_kb)"$'\n'
        sleep 3
    done
    for k in 1 2 3 4; do out+="$(awk -v k="$k" 'NF { print $k }' <<<"$reads" | { grep -v '^-$' || true; } | median_of) "; done
    echo "${out% }"
}
cpu_ticks() {
    local pid
    pid=$(adb shell pidof "$PKG:network" </dev/null | tr -d '\r')
    [ -n "$pid" ] || { echo 0; return; }
    adb shell cat "/proc/$pid/stat" </dev/null | tr -d '\r' | awk '{ print $14 + $15 }'
}
median_of() { sort -n | awk '{ a[NR] = $1 } END { if (NR == 0) print "-"; else print (NR % 2) ? a[(NR + 1) / 2] : (a[NR / 2] + a[NR / 2 + 1]) / 2 }'; }
# The median over the cycles of the point $1's growth over its own cycle's 0 names, in the column $2 of memory.tsv.
growth() {
    awk -F'\t' -v p="$1" -v k="$2" '$2 == "0" { z[$1] = $k } $2 == p && z[$1] != "" && z[$1] != "-" && $k != "-" { print $k - z[$1] }' "$OUT/memory.tsv" | median_of
}

experiment_11() {
    local cycles=$1 rounds=$2 cargo=$3 line
    if [ "$cargo" = 1 ]; then
        say "11 (a): core/net/tests/standins_memory.rs, with B's feature"
        (cd "$ROOT/core" && timeout 2400 cargo test -q -p datapavan-net --features standins-b --test standins_memory --locked -- --ignored --nocapture) \
            >"$OUT/standins-memory.txt" 2>&1 || fail "standins_memory failed: $OUT/standins-memory.txt"
        grep '^standins-memory ' "$OUT/standins-memory.txt" | while IFS= read -r line; do result "11 here ${line#standins-memory }"; done
    fi
    case " ${B_PARTS:-memory cpu} " in *" memory "*) experiment_11_memory "$cycles" ;; esac
    case " ${B_PARTS:-memory cpu} " in *" cpu "*) experiment_11_cpu "$rounds" ;; esac
}

experiment_11_memory() {
    local cycles=$1 c point kb line
    say "11 (b): the network process's footprint and native heap with B's map filled, $cycles cycles, each in a new process"
    # `full-given`: the full map again once a screen's close gave the freed pages back, as `alone` is read; `cleared`: the
    # same after `clear`. `18432`, both rooms of the map (B's 2,048 names and the chain's 16,384), is read as it stands after
    # the fill, the pages the allocator took on the way with it.
    printf 'cycle\tpoint\tfootprint_kb\tnative_heap_kb\tnative_alloc_kb\tanon_huge_kb\theld\n' >"$OUT/memory.tsv"
    result "11 device huge pages $(huge_pages)"
    for c in $(seq 1 "$cycles"); do
        fresh_network_process
        for point in 0 1024 18432 full-given cleared; do
            case $point in
                0) dump standins-b clear >/dev/null ;;
                full-given) screen_and_back ;;
                cleared) dump standins-b clear >/dev/null; screen_and_back ;;
                *) dump standins-b fill "$point" >/dev/null ;;
            esac
            sleep 3
            kb=$(settled_kb)
            line=$(b_field held "$(b_status)")
            printf '%s\t%s\t%s\t%s\n' "$c" "$point" "${kb// /$'\t'}" "${line:--}" >>"$OUT/memory.tsv"
            echo "  cycle $c, $point: footprint, native heap, allocated, huge pages ${kb// /, } KB, held ${line:--}"
        done
    done
    dump standins-b clear >/dev/null
    local column=2 what
    for what in footprint native-heap native-alloc anon-huge; do
        column=$((column + 1))
        result "11 device $what growth over 0 names, median of $cycles cycles: 1024 names $(growth 1024 "$column") KB, 18432 (both rooms full) $(growth 18432 "$column") KB, full once freed pages were given back $(growth full-given "$column") KB, cleared $(growth cleared "$column") KB"
    done
}

experiment_11_cpu() {
    local rounds=$1
    [ "$VENUE" = emulator ] || [ -n "${B_A40_CPU_FETCH:-}" ] || { result "11 cpu not run: B_A40_CPU_FETCH names no server"; return 0; }
    # A and B in turn on one process, A B, B A, ..., so that what drifts over the run falls on both.
    say "11 (c): the network process's CPU, $rounds rounds of A and B in turn"
    local mode order m t0 t1 got names port=${PORT:-} modes=(A B-auto) work works=(connections download)
    if [ "$VENUE" = emulator ]; then
        use_lab_dns
        route_way direct
    else
        # The A40's connections: the workload app's own lookups, which only forced-all gives stand-ins.
        modes=(A B-forced-all) works=(connections)
        names=${B_A40_CPU_FETCH%:*} port=${B_A40_CPU_FETCH##*:}
    fi
    printf 'round\torder\twork\tmode\tticks\tok\ttries\n' >"$OUT/cpu.tsv"
    for m in $(seq 1 "$rounds"); do
        if [ $((m % 2)) = 1 ]; then order=("${modes[@]}"); else order=("${modes[1]}" "${modes[0]}"); fi
        for work in "${works[@]}"; do
            for mode in "${order[@]}"; do
                set_label "$mode"
                [ "$VENUE" = a40 ] || names="cpu$RUN-${mode,,}.warm.b-lab.test"
                fetch_case 11 "cpu/$work/$mode/warm-up" "$names" "$port" >/dev/null
                t0=$(cpu_ticks)
                case $work in
                    connections) got=$(fetch_case 11 "cpu/$work/$mode" "$names" "$port" "$CPU_TRIES" 0) ;;
                    # Four downloads one after another.
                    download) got=$(FETCH_PATH="/bytes/$((CPU_MB * 250000))" fetch_case 11 "cpu/$work/$mode" "$names" "$port" 4 0 30000) ;;
                esac
                t1=$(cpu_ticks)
                [ "${got%/*}" = "${got#*/}" ] || lost_tries "11 cpu $work $mode round $m" "lost-$work-$mode-$m.txt"
                printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$m" "${order[*]}" "$work" "$mode" "$((t1 - t0))" "${got%/*}" "${got#*/}" >>"$OUT/cpu.tsv"
            done
        done
    done
    for work in "${works[@]}"; do
        for mode in "${modes[@]}"; do
            result "11 cpu $work $mode ticks median $(awk -F'\t' -v w="$work" -v m="$mode" '$3 == w && $4 == m { print $5 }' "$OUT/cpu.tsv" | median_of) over $rounds rounds, tries ok $(awk -F'\t' -v w="$work" -v m="$mode" '$3 == w && $4 == m { o += $6; n += $7 } END { print o + 0 "/" n + 0 }' "$OUT/cpu.tsv")"
        done
    done
    note_status 11 cpu after
}

# --- the run ---------------------------------------------------------------------------------------------------------

if [ "$VENUE" = emulator ]; then
    setup_emulator
    # The lab's tables at once, as run.sh reads them, unless experiment 5's apps part needs the engine's own first.
    case " $* " in *" 5 "*) ;; *) use_lab_dns ;; esac
else
    setup_a40
fi
# Experiment 5's apps part needs the engine's own resolvers, before the lab's tables: 5 runs first.
ordered=()
for e in "$@"; do [ "$e" != 5 ] || ordered+=(5); done
for e in "$@"; do [ "$e" = 5 ] || ordered+=("$e"); done
for e in "${ordered[@]}"; do
    started=$SECONDS
    say "experiment $e"
    case $VENUE/$e in
        emulator/4) experiment_4 ;;
        emulator/5) experiment_5_apps; experiment_5_fixtures ;;
        a40/5) experiment_5_a40 ;;
        emulator/6) experiment_6 ;;
        */7) experiment_7 ;;
        emulator/10) experiment_10 ;;
        emulator/11) experiment_11 "$CYCLES" "$CPU_ROUNDS" "$([ "${B_NO_CARGO:-}" = 1 ] && echo 0 || echo 1)" ;;
        a40/11) experiment_11 "$CYCLES" "$CPU_ROUNDS" 0 ;;
        emulator/smoke) CPU_TRIES=10 CPU_MB=20; experiment_11 1 1 0 ;;
    esac
    note_status "$e" end end
    result "time $e $((SECONDS - started)) s"
done
say "the experiments ran: ${ordered[*]}"

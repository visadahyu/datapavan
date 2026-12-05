#!/usr/bin/env bash
# M1's emulator check (W9, the threat model's fixes; ADR 0034, point 5; the audit's J4 to J6, m-l): Android 17's
# local-network rule holds through Advanced's VPN, per app. The project's local probe (scripts/local-probe) is installed
# three times: one copy targeting API 37 with ACCESS_LOCAL_NETWORK granted, one targeting 37 with it denied, and one
# targeting 36 with the grant Android gives it implicitly (a split grant), and one targeting 36 that asks for the
# permission, was granted it and had it revoked: Android blocks it by the permission, not by its target, which a rule by
# target would let through (the audit's J4). The split grant itself is not revoked: `pm revoke` leaves it granted
# (REVOKE_WHEN_REQUESTED, dp-api37-16k, 2026-12-01). Each tries the same
# destinations: an on-link host (the test server on this computer, 10.0.2.2, scripts/host-ports.sh) by TCP and by UDP to
# its echo, the network's own DNS server at port 53, multicast, the limited and the directed broadcast, an off-link IPv4
# link-local address and another private subnet. First with the VPN off, as Android's own answer; then through
# Advanced's VPN, whose engine must refuse, for an app without its own grant, exactly the destinations Android refused
# it (a TCP connection gets a reset; a UDP flow goes nowhere, so the echo never answers; each counted, and the flows
# recorded under the app as refused or unreachable), and leave alone the DNS exemption, the off-link addresses and the
# apps that hold the grant. Multicast and broadcast never enter the VPN's interface: Android refuses them itself, VPN or
# not (dp-api37-16k, 2026-12-01). Below Android 17, or where the permission does not resolve, it says NOT RUN and passes.
# Nothing is left: the tunnel stops and the probes are uninstalled.
#
# With Advanced's unsigned release APK (a path ending in -unsigned.apk), as users get it (the threat model's fixes,
# K-1: R8 once removed the engine's ask of the app's grant, and every local flow was refused), the APK is signed with a
# key made for this run and thrown away, the network part is turned on from its screen as a user does, and the release
# build's dump, which says only whether the tunnel runs, is not read: the probes' own results decide, and the app is
# uninstalled at the end.
#
#   scripts/verify-local-network.sh [path/to/Datapavan-Advanced-debug.apk | path/to/app-release-unsigned.apk]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
RELEASE=""
case $APK in *-unsigned.apk) RELEASE=1 ;; esac
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
PROBE=org.visadahyu.datapavan.localprobe
PERMISSION=android.permission.ACCESS_LOCAL_NETWORK
COPIES="granted denied legacy revoked"
# The engine's counter of local-network refusals, by its place counting from 1 as the dump prints it (core/net/src/
# engine.rs: TOOL_PORT_STRANGER + 2, the 89th).
REFUSED_PLACE=89
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
# shellcheck source=scripts/host-ports.sh
. "$ROOT/scripts/host-ports.sh"
SERVER=""

is_emulator || { echo "verify-local-network.sh runs on an emulator only" >&2; exit 2; }
SDK=$(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')
# Whether the permission resolves, read whole: grep -q under pipefail would fail the pipe it closes early.
DEFINED=$(adb shell dumpsys package permission "$PERMISSION" </dev/null 2>/dev/null | tr -d '\r')
if [ "$SDK" -lt 37 ] || ! grep -qF "Permission [$PERMISSION]" <<<"$DEFINED"; then
    echo "NOT RUN: Android 17's local-network rule does not hold here (API $SDK); nothing to keep through the VPN"
    exit 0
fi

dump() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" </dev/null | tr -d '\r'; }
counter() { dump | awk -v n="$1" '/^ *counters /{sub(/^ *counters /, ""); split($0, c, " ")} END{print c[n] + 0}'; }
uid_of() { adb shell cmd package list packages -U "$1" </dev/null | tr -d '\r' | sed -n "s/^package:$1 uid:\([0-9]*\)$/\1/p"; }
vpn_up() {
    local uid vpns
    uid=$(uid_of "$PKG")
    vpns=$(adb shell dumpsys connectivity </dev/null | tr -d '\r')
    [ -n "$uid" ] && grep -qE "OwnerUid: $uid " <<<"$vpns"
}
fail() {
    check_failed "$*"
    echo "LOCAL NETWORK CHECK FAILED: $*" >&2
    adb logcat -d -b crash </dev/null 2>/dev/null | tail -20 >&2 || true
    exit 1
}
cleanup() {
    [ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true
    if [ -n "$RELEASE" ]; then
        adb uninstall "$PKG" >/dev/null 2>&1 </dev/null || true
        [ -z "${WORK:-}" ] || rm -rf "$WORK"
    else
        adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez stop true >/dev/null 2>&1 </dev/null || true
        adb shell am force-stop "$PKG" >/dev/null 2>&1 </dev/null || true
    fi
    for copy in $COPIES; do adb uninstall "$PROBE.$copy" >/dev/null 2>&1 </dev/null || true; done
}
check_evidence_on cleanup
host_server || exit 1
# What each probe tries: local ones first, by Android 17's rule on the emulator's network (10.0.2.0/24, DNS 10.0.2.3).
ECHO="udp 10.0.2.2 $((PORT + 1))"
LOCAL="tcp 10.0.2.2 $PORT,$ECHO,udp 224.0.0.251 5353,udp 255.255.255.255 9,udp 10.0.2.255 9"
NOT_LOCAL="udp 10.0.2.3 53,udp 169.254.1.1 9,udp 192.168.77.1 9"

# Runs every copy's probes as run $1 and prints their lines, `COPY KIND HOST PORT RESULT`.
probe() {
    local run=$1 copy
    for copy in $COPIES; do
        adb shell am start-foreground-service -n "$PROBE.$copy/$PROBE.ProbeService" --es run "$run-$copy" \
            --es probes "'$LOCAL,$NOT_LOCAL'" >/dev/null </dev/null
    done
    for _ in $(seq 1 60); do
        [ "$(adb logcat -d -s DatapavanLocalProbe </dev/null | grep -c "done $run-")" -ge 4 ] && break
        sleep 1
    done
    adb logcat -d -s DatapavanLocalProbe </dev/null | tr -d '\r' |
        sed -n "s/.*DatapavanLocalProbe: probe $run-\([a-z]*\) /\1 /p"
}
# Whether a result is a refusal by the rule: Android's own (a TCP timeout, EPERM) or the engine's (a reset, an ICMP
# "unreachable"), as against connected, answered or sent.
refused() { case $1 in timeout | EPERM | EACCES | refused | unreachable | unanswered) return 0 ;; *) return 1 ;; esac; }
result_of() { awk -v c="$2" -v k="$3" -v h="$4" -v p="$5" '$1 == c && $2 == k && $3 == h && $4 == p { print $5 }' <<<"$1"; }

"$ROOT/scripts/local-probe/build.sh" "$PROBE.granted" 37 >/dev/null
"$ROOT/scripts/local-probe/build.sh" "$PROBE.denied" 37 >/dev/null
"$ROOT/scripts/local-probe/build.sh" "$PROBE.legacy" 36 split >/dev/null
"$ROOT/scripts/local-probe/build.sh" "$PROBE.revoked" 36 >/dev/null
# The device's time before the install: a crash of the app from here on fails the check.
run_mark=$(log_mark)
if [ -n "$RELEASE" ]; then
    # Signed for this run only, as scripts/verify-network-release.sh signs it, never with the project's key.
    WORK=$(mktemp -d)
    tools=$(find "${ANDROID_HOME:-$ANDROID_SDK_ROOT}/build-tools" -maxdepth 1 -mindepth 1 -type d | sort -V | tail -1)
    keytool -genkeypair -keystore "$WORK/throwaway.jks" -storepass throwaway -keypass throwaway -alias throwaway \
        -keyalg RSA -keysize 2048 -validity 1 -dname "CN=Advanced local network check" >/dev/null 2>&1
    "$tools/zipalign" -f -p 16 "$APK" "$WORK/aligned.apk"
    "$tools/apksigner" sign --ks "$WORK/throwaway.jks" --ks-pass pass:throwaway --out "$WORK/release.apk" "$WORK/aligned.apk" 2>/dev/null
    adb uninstall "$PKG" >/dev/null 2>&1 </dev/null || true
    adb install "$WORK/release.apk" >/dev/null </dev/null
else
    adb install -r "$APK" >/dev/null </dev/null
    adb shell pm clear "$PKG" >/dev/null </dev/null
fi
# Fresh copies: a grant revoked by an earlier run would stay through a reinstall.
for copy in $COPIES; do adb uninstall "$PROBE.$copy" >/dev/null 2>&1 </dev/null || true; done
adb install -g "$ROOT/build/local-probe/$PROBE.granted.apk" >/dev/null </dev/null
adb install -g "$ROOT/build/local-probe/$PROBE.denied.apk" >/dev/null </dev/null
adb install "$ROOT/build/local-probe/$PROBE.legacy.apk" >/dev/null </dev/null
adb install -g "$ROOT/build/local-probe/$PROBE.revoked.apk" >/dev/null </dev/null
adb shell pm revoke "$PROBE.revoked" "$PERMISSION" </dev/null
adb shell pm revoke "$PROBE.denied" "$PERMISSION" </dev/null
granted_of() { adb shell dumpsys package "$1" </dev/null | tr -d '\r' | grep -m1 -oE "$PERMISSION: granted=(true|false)" | sed 's/.*=//'; }
[ "$(granted_of "$PROBE.granted")" = true ] || fail "the granted copy does not hold the permission"
[ "$(granted_of "$PROBE.denied")" = false ] || fail "the denied copy holds the permission"
[ "$(granted_of "$PROBE.legacy")" = true ] || fail "the copy targeting 36 was not given the split grant"
[ "$(granted_of "$PROBE.revoked")" = false ] || fail "the copy targeting 36 whose grant was revoked holds it"
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
if [ -n "$RELEASE" ]; then
    profile_off_by_taps "$PKG" || fail "the switch could not be turned off by taps in the release build"
else
    profile_off "$PKG"
fi
adb shell pm grant "$PKG" "$PERMISSION" </dev/null
clear_log

echo "== Android's own answer, the VPN off"
off=$(probe off)
echo "$off" | sed 's/^/  /'
if [ -n "$RELEASE" ]; then
    # The release build's network screen is not exported (ADR 0045): reached from the audit's network page.
    start_audit "$PKG" || fail "the audit of the release build did not show its summary"
    open_tab network || fail "no network page in the release build's audit"
    tap_id open-network || fail "no way to the network part on the release build's network page"
    within 15 screen_has "Turn on" || true
    tap_text "Turn on" || fail "no \"Turn on\" button on the release build's network screen"
else
    adb shell am start -W -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null </dev/null
fi
within 20 vpn_up || fail "the network part's tunnel did not come up"
sleep 3
before=0
[ -n "$RELEASE" ] || before=$(counter "$REFUSED_PLACE")
echo "== through Advanced's VPN"
on=$(probe on)
echo "$on" | sed 's/^/  /'
IFS=, read -r -a locals <<<"$LOCAL"
IFS=, read -r -a others <<<"$NOT_LOCAL"
for copy in $COPIES; do
    for item in "${locals[@]}" "${others[@]}"; do
        read -r kind host port <<<"$item"
        a=$(result_of "$off" "$copy" "$kind" "$host" "$port")
        b=$(result_of "$on" "$copy" "$kind" "$host" "$port")
        [ -n "$a" ] && [ -n "$b" ] || fail "$copy $item: no result ($a / $b)"
        # The echo answers whatever it gets: unanswered through the VPN, the datagram went nowhere.
        if [ "$item" = "$ECHO" ] && [ "$b" = sent ]; then b=unanswered; fi
        if refused "$a"; then
            refused "$b" || fail "$copy $item: Android refused it ($a), the VPN let it through ($b)"
        else
            refused "$b" && fail "$copy $item: Android let it through ($a), the VPN refused it ($b)"
        fi
    done
done
if [ -n "$RELEASE" ]; then
    echo "ok: through the release build's VPN each copy is refused exactly where Android refuses it with the VPN off (its dump, which says only whether the tunnel runs, is not read)"
else
    refusals=$(( $(counter "$REFUSED_PLACE") - before ))
    [ "$refusals" -ge 2 ] || fail "the engine counted $refusals local-network refusals, not the denied copy's TCP and UDP"
    denied_uid=$(uid_of "$PROBE.denied")
    flows=$(dump | sed -n 's/^ *flow //p')
    grep -qE "^tcp [^ ]+ 10\.0\.2\.2:$PORT $denied_uid refused" <<<"$flows" || fail "the denied copy's TCP is not recorded as refused"
    grep -qE "^udp [^ ]+ 10\.0\.2\.2:$((PORT + 1)) $denied_uid unreachable" <<<"$flows" || fail "the denied copy's UDP is not recorded as unreachable"
    echo "ok: through the VPN each copy is refused exactly where Android refuses it with the VPN off; $refusals refusals counted, recorded under the app"
fi

for copy in legacy revoked; do
    b=$(result_of "$on" "$copy" tcp 10.0.2.2 "$PORT")
    case $copy:$b in legacy:connected | revoked:refused) ;; *) fail "$copy, targeting 36: its TCP through the VPN went $b" ;; esac
done
echo "ok: an app targeting 36 goes by its grant, the split one let through and a revoked one refused, as Android does"
no_crash_since "$run_mark" || fail "verify-local-network.sh: $PKG crashed during the check"
echo "ok: no crash"
echo "== local network check passed"

#!/usr/bin/env bash
# The test of adb-ui.sh's vpn_is_up, vpn_is_down and vpn_still_up, which ask Android whether it lists a VPN of a package's:
# no device, adb stubbed with the answers of one look after another. It also holds the scripts to that one way of asking.
#
#   scripts/vpn-up-test.sh [path/to/adb-ui.sh]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/adb-ui.sh
. "${1:-$ROOT/scripts/adb-ui.sh}"
T=$(mktemp -d)
trap 'rm -rf "${T:?}"' EXIT
PKG=org.example.vpn
# One look's answers: the packages' list, then the dump. $T/looks names a look a line; the last answers every look after it.
adb() {
    local look n
    n=$(($(cat "$T/asked") + 1))
    look=$(sed -n "$(((n + 1) / 2))p" "$T/looks")
    [ -n "$look" ] || look=$(tail -n 1 "$T/looks")
    echo "$n" >"$T/asked"
    case "$*" in
        "shell cmd package list packages -U $PKG")
            [ "$look" = no-uid ] || printf 'package:%s.other uid:10999\r\npackage:%s uid:10192\r\n' "$PKG" "$PKG"
            [ "$look" != no-uid ] || echo "cmd: Can't find service: package"
            ;;
        "shell dumpsys connectivity")
            [ "$look" != empty ] || return 1
            [ "$look" != cut ] || { printf 'NetworkProviders for:\r\n'; return 0; }
            printf 'Active default network: 101\r\n\r\nCurrent Networks:\r\n'
            printf '  NetworkAgentInfo{network{101}  handle{1}  ni{WIFI CONNECTED extra: }  nc{[ Transports: WIFI OwnerUid: 10192 ]}}\r\n'
            case $look in
                up | no-uid) printf '  NetworkAgentInfo{network{102}  handle{2}  ni{VPN CONNECTED extra: }  nc{[ Transports: WIFI|VPN OwnerUid: 10192 AdminUids: [10192] ]}}\r\n' ;;
                ten) printf '  NetworkAgentInfo{ ni{[type: VPN[], state: CONNECTED/CONNECTED]}  network{102}  nc{[ Transports: VPN EstablishingAppUid: 10192]}}\r\n' ;;
                other) printf '  NetworkAgentInfo{network{102}  handle{2}  ni{VPN CONNECTED extra: }  nc{[ Transports: WIFI|VPN OwnerUid: 10193 ]}}\r\n' ;;
            esac
            ;;
        *) echo "vpn-up-test.sh: adb was asked for \"$*\"" >&2; return 9 ;;
    esac
}
# Unset, SECONDS is an ordinary variable that this alone moves: the shell's own counts the runner's seconds too.
unset SECONDS
SECONDS=0
sleep() { SECONDS=$((SECONDS + $1)); }

failed=0
# $1 the case, $2 the status wanted, $3 how many looks it must take ("many" for ten at least), $4 what $VPN_READ must hold (a pattern), $5 the looks,
# then the command.
try() {
    local name=$1 want=$2 count=$3 said=$4 status=0 looks
    tr ' ' '\n' <<<"$5" >"$T/looks"
    shift 5
    echo 0 >"$T/asked"
    VPN_READ=""
    "$@" || status=$?
    looks=$(($(cat "$T/asked") / 2))
    [ "$count" != many ] || [ "$looks" -lt 10 ] || count=$looks
    if [ "$status" != "$want" ] || [ "$looks" != "$count" ] || ! grep -qE -- "$said" <<<"$VPN_READ"; then
        echo "vpn-up-test.sh: $name: status $status (wanted $want) after $looks looks (wanted $count); it read: $VPN_READ" >&2
        failed=1
    fi
}
try "a tunnel that is up" 0 1 'UID 10192;.* default network 101, VPNs: network\{102\} ni\{VPN CONNECTED extra: \} OwnerUid: 10192$' up vpn_is_up "$PKG"
try "Android 10's way to name the owner" 0 1 'EstablishingAppUid: 10192$' ten vpn_is_up "$PKG"
try "no VPN, and a Wi-Fi that names the UID" 1 1 'VPNs: none$' none vpn_is_up "$PKG"
try "another app's VPN" 1 1 'OwnerUid: 10193$' other vpn_is_up "$PKG"
try "no UID" 2 1 "UID none, from .cmd: Can't find service: package" no-uid vpn_is_up "$PKG"
try "no dump" 2 1 'gave 0 lines and no default network' empty vpn_is_up "$PKG"
try "a dump cut short" 2 1 'gave 1 lines .*the last "NetworkProviders for:"' cut vpn_is_up "$PKG"
# The run's: the look that saw the tunnel is the last.
try "a wait ends on the look that saw it" 0 2 'OwnerUid: 10192$' "none up none" within 20 vpn_is_up "$PKG"
try "a wait that never sees it" 1 many 'VPNs: none$' none within 20 vpn_is_up "$PKG"
try "gone" 0 1 'VPNs: none$' none vpn_is_down "$PKG"
try "a look that read nothing is not gone" 1 1 'UID none' no-uid vpn_is_down "$PKG"
try "up is not gone" 1 1 'OwnerUid: 10192$' up vpn_is_down "$PKG"
try "still up" 0 1 'OwnerUid: 10192$' up vpn_still_up "$PKG"
try "a tunnel that went is not waited for" 1 1 'VPNs: none$' "none up" vpn_still_up "$PKG"
try "still up, after a look that read nothing" 0 2 'OwnerUid: 10192$' "empty up" vpn_still_up "$PKG"
try "nothing read, three times" 2 3 'gave 0 lines' "empty empty empty up" vpn_still_up "$PKG"

# No script asks in a way of its own, and none asks twice.
own=$(grep -nE 'vpn_owned_by|(vpn_[a-z_]+)( "[^"]*")? (&&|\|\|) break|! *vpn_(is_)?up' "$ROOT"/scripts/*.sh "$ROOT"/scripts/network-lab/*.sh |
    grep -vE '/(adb-ui|vpn-up-test)\.sh:' || true)
[ -z "$own" ] || { echo "vpn-up-test.sh: a tunnel asked for outside vpn_is_up, or in a loop of its own:" >&2; echo "$own" >&2; failed=1; }
# Every failure on such a look says what was read.
mute=$(grep -nE 'vpn_(up|down|off|is_up|is_down|still_up|owner_is)( "[^"]*")? \|\| (fail|\{ echo)' "$ROOT"/scripts/*.sh "$ROOT"/scripts/network-lab/*.sh |
    grep -vF '$VPN_READ' || true)
[ -z "$mute" ] || { echo "vpn-up-test.sh: a failure that does not say what was read (\$VPN_READ):" >&2; echo "$mute" >&2; failed=1; }
[ "$failed" = 0 ] || { echo "vpn-up-test.sh: FAILED" >&2; exit 1; }
echo "vpn-up-test.sh: passed"

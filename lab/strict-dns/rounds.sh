# shellcheck shell=bash
# Strict Private DNS set and unset, round after round, in place of the strict step of scripts/verify-private-dns.sh, on the
# footing that check has made: the DNS lab, its CA among the system's certificates, the network part's tunnel, an app sent
# through the test tool. That check sources this file where PRIVATE_DNS_ROUNDS names it, with its functions (lookup, dump,
# vpn_up, fail); lab/strict-dns/run.sh runs it so. lab/strict-dns/read.py says why each round went as it did, and holds the
# question and the reading the rounds try to break.
#
# Each round: what the emulator's networks are (before.txt), a TCP connection of the shell's to a server on this computer,
# strict mode on, connections and lookups until the round's time is over (early.txt after the first of them, during.txt at the
# end), strict mode off, and connections until one passes again (after.txt). The kinds:
#   as-is      the emulator as it is: as it came up until the first round that changes it, then with its Wi-Fi brought back
#   dead       its Wi-Fi made what the failures' evidence shows: connected, with no IPv4 route of it in the kernel from the
#              moment it connects, so that Android never validates it and mobile data is the default network
#   off        as-is, the network part stopped: Android alone. Its app's names are not asked: nothing but the lab knows the
#              provider's name there, so none can resolve
#   dead-off   dead, the network part stopped
# Nothing here sets Android's always-on VPN or "Block connections without VPN", and the run refuses to begin with either set.
#
#   STRICT_DNS_OUT      the folder the rounds are kept in
#   STRICT_DNS_UNTIL    no round is begun after this many seconds (1980)
#   STRICT_DNS_KINDS    the rounds' kinds in order, the ones without the network part last

ROUNDS_OUT=${STRICT_DNS_OUT:?the folder the rounds are kept in}
ROUNDS_UNTIL=$((SECONDS + ${STRICT_DNS_UNTIL:-1980}))
read -ra ROUNDS_KINDS <<<"${STRICT_DNS_KINDS:-as-is as-is as-is dead as-is as-is as-is dead as-is as-is as-is dead as-is as-is as-is dead off dead-off off dead-off}"
# How long strict mode is given in a round, in seconds, where nothing resolves: as the check's own step waits, about, for the
# emulator as it is, and less where the round is made to fail.
ROUNDS_WINDOW=${STRICT_DNS_WINDOW:-60} ROUNDS_WINDOW_SHORT=${STRICT_DNS_WINDOW:-25}
PART=$PKG
# shellcheck source=scripts/emulator-networks.sh
. "$ROOT/scripts/emulator-networks.sh"
# shellcheck source=scripts/host-ports.sh
. "$ROOT/scripts/host-ports.sh"
# shellcheck source=lab/strict-dns/observe.sh
. "$ROOT/lab/strict-dns/observe.sh"

ROUNDS_LOG="" SERVER=""
rounds_cleanup() {
    [ -z "$ROUNDS_LOG" ] || kill "$ROUNDS_LOG" 2>/dev/null || true
    [ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true
    adb shell touch /data/local/tmp/strict-dns-stop >/dev/null 2>&1 </dev/null || true
    cleanup
}
CHECK_CLEANUP=rounds_cleanup

mkdir -p "$ROUNDS_OUT"
said() { printf '%s\n' "$(IFS=$'\t'; echo "$*")" >>"$ROUND/said.tsv"; }

# A TCP connection of the shell's own UID (adb's shell is root here, whose flows are no app's), IPv4, to the server on this
# computer: said by phase, with its time in ms. Inside the tunnel it is the network part's connection that must reach it. By
# the address of the lab's provider, which only a default route reaches: 10.0.2.2 is on the emulator's own link, and Android
# 14 keeps the link's routes in a second table too, by which an unbound socket could reach it on a network with no other.
connects() {
    local began answer ms
    began=$(date +%s%3N)
    answer=$(timeout -k 2 12 adb shell "su 2000 sh -c 'printf \"GET /ping HTTP/1.0\r\n\r\n\" | toybox nc -w 6 $PROVIDER $PORT' 2>&1" </dev/null | tr -d '\r' || true)
    ms=$(($(date +%s%3N) - began))
    if [[ $answer == *pong* ]]; then
        said tcp "$1" ok "$ms"
    else
        said tcp "$1" failed "$ms" "$(tr '\n\t' '  ' <<<"$answer" | cut -c1-160)"
        return 1
    fi
}

# A fresh name through the routed app, which only the strict provider can give its address: outside strict mode the app gets
# a stand-in. Fresh, so that no cache of Android's answers it from the round before.
names_resolve() {
    local n=$((1000 + RANDOM)) got
    got=$(lookup "name-$n.dnslab.test")
    if [ "$got" = "10.53.0.$((n % 256))" ]; then said name during ok "$got"; else said name during failed "$got"; return 1; fi
}

strict() {
    adb shell settings put global private_dns_specifier resolver.dnslab.test </dev/null
    adb shell settings put global private_dns_mode "$1" </dev/null
}

# Whether the emulator's Wi-Fi is Android's default network, validated and with its IPv4 routes in the kernel.
wifi_whole() {
    observe "$ROUND/state.txt"
    [ "$(fact "$ROUND/state.txt" transport)" = WIFI ] && [ "$(fact "$ROUND/state.txt" validated)" = true ] &&
        [ "$(fact "$ROUND/state.txt" kernel_v4_default)" = true ]
}
# With the tunnel up the default network Android names is the network beneath, so the same reading serves both.
mobile_default() {
    observe "$ROUND/state.txt"
    [ "$(fact "$ROUND/state.txt" transport)" = CELLULAR ] && [ "$(fact "$ROUND/state.txt" validated)" = true ]
}
no_wifi() { ! up WIFI; }
# Android joins the emulator's network by itself, but not one it found without internet a moment ago: then by its name.
wifi_joins() {
    adb shell svc wifi enable </dev/null
    within 20 up WIFI && return 0
    said note "Wi-Fi joined by name"
    adb shell cmd wifi connect-network AndroidWifi open >/dev/null 2>&1 </dev/null || true
    within 25 up WIFI
}
wifi_back() {
    adb shell touch /data/local/tmp/strict-dns-stop </dev/null
    wifi_whole && return 0
    adb shell svc wifi disable </dev/null
    within 20 no_wifi || true
    wifi_joins || true
    within 40 wifi_whole
}
# From before the Wi-Fi connects until its first probes have failed, the device itself takes every IPv4 route netd adds to the
# Wi-Fi's own tables within some 50 ms: 1000 and the interface's number, and since Android 14 a thousand million and it (AOSP,
# RouteController). Android's account keeps them.
wifi_dead() {
    adb shell svc wifi disable </dev/null
    within 20 no_wifi || { said not-made "Wi-Fi did not go off"; return 1; }
    within 60 mobile_default || { said not-made "mobile data did not become the default network"; return 1; }
    adb shell "rm -f /data/local/tmp/strict-dns-stop; nohup sh -c 'i=0; while [ \$i -lt 2400 ] && [ ! -e /data/local/tmp/strict-dns-stop ]; do n=\$(cat /sys/class/net/wlan0/ifindex); ip -4 route flush table \$((1000 + n)); ip -4 route flush table \$((1000000000 + n)); i=\$((i + 1)); sleep 0.05; done' >/dev/null 2>&1 </dev/null &" </dev/null
    wifi_joins || { said not-made "Wi-Fi did not connect"; return 1; }
    sleep "${STRICT_DNS_SETTLE:-10}"
    adb shell touch /data/local/tmp/strict-dns-stop </dev/null
    mobile_default || { said not-made "mobile data was not the default network beside the Wi-Fi"; return 1; }
    [ "$(fact "$ROUND/state.txt" wifi_v4_default)" = false ] || { said not-made "the Wi-Fi had its IPv4 routes"; return 1; }
}

part_off() {
    [ -n "$PART" ] || return 0
    adb shell am force-stop "$PART" </dev/null
    PART=""
    sleep 3
}

# Everything of a round that fails, while it does: Android's whole account of its networks, netd's and the Wi-Fi stack's.
keep_all() {
    seen 15 shell dumpsys connectivity >"$ROUND/connectivity.txt"
    seen 15 shell dumpsys netd >"$ROUND/netd.txt"
    seen 15 shell dumpsys network_stack >"$ROUND/network-stack.txt"
    seen 15 shell dumpsys wifi | head -c 1000000 >"$ROUND/wifi.txt"
    gzip -9 -f "$ROUND/connectivity.txt" "$ROUND/netd.txt" "$ROUND/network-stack.txt" "$ROUND/wifi.txt"
}

round() {
    local kind=$1 until ok connected window=$ROUNDS_WINDOW
    said kind "$kind"
    case $kind in *off) part_off ;; esac
    case $kind in
        dead*)
            CHANGED=1
            wifi_dead || { said end; return 0; }
            ;;
        *) [ -z "$CHANGED" ] || wifi_back || said note "Wi-Fi did not come back whole" ;;
    esac
    observe "$ROUND/before.txt"
    connects before || said note "no connection before strict mode"

    [ "$kind" = as-is ] || window=$ROUNDS_WINDOW_SHORT
    strict hostname
    until=$((SECONDS + window)) ok=""
    while :; do
        # At once, then on: the connection first, then a name where the network part serves the app.
        connects during || true
        [ -e "$ROUND/early.txt" ] || observe "$ROUND/early.txt"
        if [ -n "$PART" ]; then
            if names_resolve; then ok=1; fi
        fi
        # A name by the provider ends the round's wait, once a connection after it is said too.
        if [ -n "$ok" ] || [ "$SECONDS" -ge "$until" ]; then
            connected=1
            connects during || connected=""
            break
        fi
        sleep 2
    done
    observe "$ROUND/during.txt"
    if [ -z "$connected" ] || { [ -n "$PART" ] && [ -z "$ok" ]; }; then keep_all; fi

    strict off
    until=$((SECONDS + 45))
    until connects after || [ "$SECONDS" -ge "$until" ]; do sleep 2; done
    observe "$ROUND/after.txt"
    said end
}

for setting in always_on_vpn_app always_on_vpn_lockdown; do
    held=$(adb shell settings get secure "$setting" </dev/null | tr -d '\r')
    case $held in null | "" | 0) ;; *) fail "Android's $setting is set ($held): the rounds are for a phone without an always-on VPN" ;; esac
done
host_server || fail "the server the rounds connect to did not start"
{
    echo "planned ${#ROUNDS_KINDS[@]}"
    echo "kinds ${ROUNDS_KINDS[*]}"
    echo "build $(adb shell getprop ro.build.fingerprint </dev/null | tr -d '\r')"
    echo "always-on-mobile-data $(adb shell settings get global mobile_data_always_on </dev/null | tr -d '\r')"
} >"$ROUNDS_OUT/run.txt"
# Android's log of the whole run, followed as it comes: each lookup clears the buffer the check reads.
adb logcat -v epoch -b main,system,crash </dev/null >"$ROUNDS_OUT/logcat.txt" 2>/dev/null &
ROUNDS_LOG=$!

CHANGED="" ROUND_NUMBER=0
for kind in "${ROUNDS_KINDS[@]}"; do
    if [ "$SECONDS" -ge "$ROUNDS_UNTIL" ]; then
        echo "  no round is begun after $ROUND_NUMBER: the run's time is over"
        break
    fi
    ROUND_NUMBER=$((ROUND_NUMBER + 1))
    ROUND=$(printf '%s/round-%02d-%s' "$ROUNDS_OUT" "$ROUND_NUMBER" "$kind")
    mkdir "$ROUND"
    began=$SECONDS
    round "$kind"
    echo "  round $ROUND_NUMBER, $kind, $((SECONDS - began)) s: $(cut -f1-3 "$ROUND/said.tsv" | grep -E '^(tcp|name|not-made|note)' | tr '\t' ' ' | uniq -c | awk '{ n = $1; $1 = ""; printf "%s%s;", $0, (n > 1 ? " x" n : "") }')"
done
kill "$ROUNDS_LOG" 2>/dev/null || true
ROUNDS_LOG=""
gzip -9 -f "$ROUNDS_OUT/logcat.txt"

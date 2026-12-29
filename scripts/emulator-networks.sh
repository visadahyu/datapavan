#!/usr/bin/env bash
# The emulator's networks, for the checks that switch the network beneath the network part (scripts/verify-network.sh,
# and since W7's fix round scripts/verify-wireguard.sh): Android's default network and its list, whether a type is up,
# waits until mobile data and Wi-Fi are up and settled, and Wi-Fi brought back where the emulator lost it. Sourced; uses
# adb on the device ANDROID_SERIAL names.
#
#   . scripts/emulator-networks.sh

# Its helpers read the device's API level and Wi-Fi's state through adb-ui.sh's (sdk_below, wifi_status).
# shellcheck source=scripts/adb-ui.sh
declare -F wifi_status >/dev/null || . "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/adb-ui.sh"

# Android's default network, and its networks as `id TYPE STATE` by semicolons. Read whole: under pipefail, a
# grep -q that stops reading early fails the pipe. Android 12 and later write "NetworkAgentInfo{network{N} ...
# ni{TYPE STATE ...", Android 10 and 11 "NetworkAgentInfo{ ni{[type: TYPE[subtype], state: STATE/DETAILED, ...}
# network{N} ..." (2026-12-09, seen on dp-api29/dp-api30): both give the same three fields.
default_network() {
    adb shell dumpsys connectivity | tr -d '\r' | sed -n 's/^Active default network: //p'
}
networks() {
    adb shell dumpsys connectivity | tr -d '\r' |
        sed -n -e 's/^ *NetworkAgentInfo{network{\([0-9]*\)}.*ni{\([^ ]*\) \([A-Z]*\).*/\1 \2 \3/p' \
            -e 's/^ *NetworkAgentInfo{ ni{\[type: \([A-Z_]*\)[^,]*, state: \([A-Z_]*\).* network{\([0-9]*\)}.*/\3 \1 \2/p' |
        paste -sd ';'
}
# Whether the network type $1 is connected, in the list $2 or in Android's list now.
up() {
    grep -qE "(^|;)[0-9]+ $1[^ ;]* CONNECTED" <<<"${2:-$(networks)}"
}
# Waits up to $1 seconds for mobile data, and for Wi-Fi too when $2 is "wifi".
wait_up() {
    for _ in $(seq 1 $(($1 / 2))); do
        up MOBILE && { [ "${2:-}" != wifi ] || up WIFI; } && return 0
        sleep 2
    done
    up MOBILE && { [ "${2:-}" != wifi ] || up WIFI; }
}
# Waits up to $1 seconds until mobile data and Wi-Fi are both up and Android's list of networks has
# stayed the same over four reads two seconds apart. After airplane mode the radios came back and then
# replaced their networks once more while the network part ran (CI, 2026-11-14); the network part starts over networks
# that have stopped changing.
wait_settled() {
    local deadline=$((SECONDS + $1)) last="" now steady=0
    while :; do
        now=$(networks)
        if up MOBILE "$now" && up WIFI "$now" && [ "$now" = "$last" ]; then
            steady=$((steady + 1))
            [ "$steady" -ge 3 ] && return 0
        else
            steady=0
        fi
        last=$now
        [ "$SECONDS" -lt "$deadline" ] || return 1
        sleep 2
    done
}
# What the emulator's Wi-Fi says of itself, on one line: on or off, and the network it is joined to (adb-ui.sh's
# wifi_status, which Android 10 makes from `dumpsys wifi`).
wifi_state() {
    wifi_status 2>/dev/null | tr -d '\r' | grep -E '^Wifi is (enabled|disabled|connected|not connected)' |
        paste -sd ';' || true
}
# The emulator's Wi-Fi did not come up before the network part started once (CI, 2026-11-14), and did not come back
# after the switch turned it on again three times (CI, 2026-11-16, 2026-11-18 and 2026-11-19): Android
# listed mobile data and no Wi-Fi, and the next attempt passed. So before either check fails, Wi-Fi is
# brought back, waited for again within the same bound, and the run says so (docs/ci-flakes.md). Only when
# Wi-Fi is not up: networks that are up and still changing are waited for, not toggled. Turning Wi-Fi off
# and on alone did not bring it back on 2026-11-19; on the emulator, Wi-Fi on but joined to no network
# stays so through that, and comes back within seconds when told to join the emulator's own open access
# point, AndroidWifi, by name (`cmd wifi connect-network`, Android 11 and later). So it joins that network
# first, and only if Wi-Fi is still not up 20 s later turns it off and on and joins once more. Android 10 has neither
# `cmd wifi set-wifi-enabled` nor `connect-network` (2026-12-09, seen on dp-api29): there Wi-Fi is turned on by `svc
# wifi` alone and left to join its saved network by itself, and the run says so.
wifi_again() {
    up WIFI && return 0
    echo "  no Wi-Fi after $1 s ($(networks); $(wifi_state)): joining the emulator's own Wi-Fi network"
    if sdk_below 30; then
        echo "  Android 10 cannot be told to join a network by name: Wi-Fi turned on by svc, left to join AndroidWifi itself"
    fi
    adb shell cmd wifi set-wifi-enabled enabled >/dev/null 2>&1 || adb shell svc wifi enable
    adb shell cmd wifi connect-network AndroidWifi open >/dev/null 2>&1 || true
    for _ in $(seq 1 10); do
        up WIFI && return 0
        sleep 2
    done
    echo "  still no Wi-Fi ($(networks); $(wifi_state)): turning it off and on, and joining once more"
    adb shell svc wifi disable
    sleep 2
    adb shell svc wifi enable
    sleep 3
    adb shell cmd wifi connect-network AndroidWifi open >/dev/null 2>&1 || true
}

# Whether the kernel holds an IPv4 default route for the emulator's Wi-Fi. Android's own account of the network lists one
# whether it is there or not.
wifi_routed() { [[ "$(adb shell ip -4 route show table all dev wlan0 </dev/null 2>/dev/null | tr -d '\r')" == *"default via "* ]]; }
# The emulator's Wi-Fi made whole where it came up without its IPv4 routes (docs/ci-flakes.md, "Known failures of Android": 3 of
# 55 boots in CI run 51072597085). Its image runs a DHCP client of its own on wlan0 beside Android's; where that one is first,
# Android adds the link's route by its address, then sets the address anew from its own lease, which takes every IPv4 route of
# wlan0 with it, and adds none again. The network then stays connected and never validates, and Android falls back to it when
# mobile data loses its validation. Joining again brings the routes, the other client holding its lease by then. Nothing where
# Wi-Fi is not up or has its routes; fails where it has none after joining again. The state is printed as known, never hidden.
wifi_routes_again() {
    up WIFI && ! wifi_routed || return 0
    echo "KNOWN FAILURE (the emulator's, API level $(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')): its Wi-Fi is connected with no IPv4 route in the kernel ($(networks)): turning it off and on"
    adb shell svc wifi disable </dev/null
    for _ in $(seq 1 10); do
        up WIFI || break
        sleep 2
    done
    adb shell svc wifi enable </dev/null
    for _ in $(seq 1 10); do
        up WIFI && break
        sleep 2
    done
    # Android does not join by itself a network it found without internet a moment ago.
    up WIFI || adb shell cmd wifi connect-network AndroidWifi open >/dev/null 2>&1 </dev/null || true
    for _ in $(seq 1 15); do
        if up WIFI && wifi_routed; then
            echo "  its Wi-Fi has its IPv4 routes ($(networks))"
            return 0
        fi
        sleep 2
    done
    return 1
}

# Before each check of a shard (scripts/emulator-shard.sh): waits at most $1 seconds until the emulator's Wi-Fi is connected, and brings it back whole where
# the kernel has no IPv4 route for it (wifi_routes_again). On such an emulator nothing reaches the test's server by any app, and each check failed at a step
# of its own, none of which named the cause (docs/ci-flakes.md: runs 51209061008, 51959399251, 52498142332 and 52556814405). Never fails: a check that turned
# Wi-Fi off by itself, or an emulator that will not have it, is the check's to judge.
wifi_whole() {
    local deadline=$((SECONDS + $1))
    until up WIFI; do
        [ "$SECONDS" -lt "$deadline" ] || return 0
        sleep 2
    done
    # The routes come a moment after Android's "connected".
    for _ in 1 2 3; do
        ! wifi_routed || return 0
        sleep 2
    done
    wifi_routes_again || echo "  its Wi-Fi still has no IPv4 route in the kernel ($(networks))"
}

# The emulator came up with Wi-Fi and without its mobile data network, and turning mobile data off and on did not
# bring it, four runs out of five (CI, 2026-11-20 and 2026-11-21: runs 44796928789, 44877347782, 44899858955 and
# 44905337897, in the WireGuard check; docs/ci-flakes.md). So before a check fails for it, the radios are restarted
# with airplane mode, as verify-network.sh has done since 2026-11-12; then the emulator's modem is told to register
# again through the emulator's console (`gsm voice home`, `gsm data home`); and only if mobile data is still not up
# is the emulator booted anew, once, and waited for. Only where mobile data is not up, and only before the network part
# starts: nothing of the network part's state is lost by it. Returns whether mobile data came up.
mobile_again() {
    up MOBILE && return 0
    echo "  no mobile data ($(networks)): restarting the radios with airplane mode"
    adb shell cmd connectivity airplane-mode enable
    sleep 5
    adb shell cmd connectivity airplane-mode disable
    wait_up 60 && return 0
    echo "  still no mobile data ($(networks)): registering the emulator's modem again"
    adb emu gsm voice home >/dev/null 2>&1 || true
    adb emu gsm data home >/dev/null 2>&1 || true
    adb shell svc data enable
    wait_up 60 && return 0
    echo "  still no mobile data ($(networks)): booting the emulator anew"
    adb reboot
    adb wait-for-device
    for _ in $(seq 1 90); do
        [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
        sleep 2
    done
    adb shell svc data enable
    wait_up 120
}

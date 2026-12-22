# shellcheck shell=bash
# One observation of the emulator's networks for lab/strict-dns/read.py, which says what each part of it means. Sourced by
# rounds.sh and boots.sh; adb's shell is root, on the device ANDROID_SERIAL names.
#
#   observe FILE         writes the observation; the network part's own state too, where PART names its package and it runs
#   fact FILE NAME       one of its facts, as read.py prints it ("-" where it is not told)

STRICT_DNS_LAB="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# Every adb call is bounded and none stops the run: what is missing is read as not told.
seen() { timeout -k 2 "$1" adb "${@:2}" </dev/null 2>/dev/null | tr -d '\r' || true; }

observe() {
    local account default uid
    account=$(seen 15 shell dumpsys connectivity | grep -E 'Active default network:|NetworkAgentInfo *\{' || true)
    default=$(sed -n 's/^ *Active default network: \([0-9][0-9]*\).*/\1/p' <<<"$account" | head -1)
    {
        echo "== time"
        seen 5 shell "date +%s; cut -d' ' -f1 /proc/uptime"
        seen 10 shell 'for of in "rule" "-4 route show table all" "-6 route show table all" "neigh" "addr"; do echo "== ip $of"; ip $of 2>&1; done; echo "== /proc/net/dev"; cat /proc/net/dev'
        # How the kernel routes a socket an app protected from its own VPN, on Android's default network, to the lab's address
        # beyond the emulator's link: netd marks it with the network's number and the bit 0x20000 (AOSP, Fwmark.h).
        echo "== route get"
        [ -z "$default" ] || seen 5 shell "ip route get 10.153.53.1 mark $(printf '0x%x' $((0x20000 | default))) 2>&1"
        echo "== connectivity"
        echo "$account"
        if [ -n "${PART:-}" ]; then
            uid=$(seen 5 shell cmd package list packages -U "$PART" | sed -n "s/^package:$PART uid:\([0-9]*\).*/\1/p")
            echo "== filter"
            if [ -n "$uid" ]; then
                # Android's firewall by UID: the connectivity service prints it from Android 13, netd before.
                { seen 10 shell dumpsys connectivity trafficcontroller; seen 10 shell dumpsys netd trafficcontroller; } | grep -E "^ *$uid .*IIF_MATCH" | head -1 || true
            fi
            echo "== network part"
            seen 10 shell dumpsys activity service "$PART/org.visadahyu.datapavan.network.NetworkVpnService"
        fi
    } >"$1"
}

fact() { python3 -I "$STRICT_DNS_LAB/read.py" facts "$1" | sed -n "s/^$2 //p"; }

# On CI the emulator boots the image pinned for its version, as scripts/emulator-shard.sh requires of the shards; elsewhere
# any image serves.
pinned_image_here() {
    [ "${GITHUB_ACTIONS:-}" = true ] || return 0
    local root mark=${PIN_MARK:-${RUNNER_TEMP:-/tmp}/emulator-image-pinned} expected got
    root="$(cd "$STRICT_DNS_LAB/../.." && pwd)"
    [ -s "$mark" ] || { echo "the AVD was not set on the pinned image (scripts/emulator-image.sh pin's lines above)" >&2; return 1; }
    expected=$("$root/scripts/emulator-image.sh" fingerprint "$(seen 10 shell getprop ro.build.version.sdk)") || return 1
    got=$(seen 10 shell getprop ro.build.fingerprint)
    [ "$got" = "$expected" ] || { echo "the emulator booted $got, not the pinned $expected" >&2; return 1; }
}

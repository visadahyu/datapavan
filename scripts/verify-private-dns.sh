#!/usr/bin/env bash
# ADR 0058's check of Android's Private DNS in strict mode (decision 2), on an emulator, against the DNS lab
# (scripts/dnslab.sh, Compose project datapavan-dnslab): with an app routed the user's way, Android's own encrypted DNS
# still names every name. The workload app (scripts/workload-app) is sent through the test tool (scripts/test-tool) by
# the chain's stored setting, as the chain screen keeps it, which hands the engine every installed app's UID with the
# routes (the debug builds' `chain-stored on PACKAGE`); then Private DNS is set to strict, to the lab's DNS over TLS,
# resolver.dnslab.test on the lab's bridge (10.153.53.1:853), whose certificate the lab's test CA signs. Android's resolver
# then asks the provider itself, from its own UID (1051) or root's, on port 853: before ADR 0058 the engine refused those
# flows, as of an app the network part did not name, and the phone resolved no name at all (the audit's reading).
#
# Android's resolver trusts only the system's certificates, so the check makes the lab's test CA one of them for this
# emulator's run alone: as root (adb root, which the google_apis images allow), a copy of the system's certificates
# with the lab's CA beside them is mounted over the system's folder (and over the Conscrypt module's from Android 14),
# and unmounted at the end; nothing on disk changes, and a read-only emulator keeps nothing of it.
#
# The check: the lab's names resolve for the routed app through the strict provider (probe.dnslab.test is 10.53.5.5
# there, the resolver's own answer, never another way's), the engine has Android's flows to the provider's port 853
# open and none refused, and none of them reached the network part's own address. Where no Docker answers the check is
# skipped, and says so, unless DNSLAB_REQUIRED=1.
#
# Before it, with Private DNS off, a case of the network part's own ladder, here since this check has the lab and a tool:
# Oblivious DoH through the user's tool, for an app that goes directly, where the network resets the relay.
#
# After it, "Only Oblivious DoH" under a provider (ADR 0042; scripts/only-odoh.sh, since 2026-12-26): with the switch on and the relay
# reset as the VPN is turned on, Android learns no address of the provider's and no app has a name. The screen says so and the
# notification comes, the screen's button gives names back, and after the pause's end they are gone once Android asks anew. How long
# Android takes to ask for the provider's name again is measured and said. Then, on Android 12 and 15, the relay answers again and nobody
# but the engine asks it: names are back within 75 s, and with the screen off it asked nothing. Last, the same provider with the network made
# anew after it was set, which then may never name it: the network part reads it from Android's setting, and its end. Neither with
# PRIVATE_DNS_DOH=1, whose names are not the lab's.
#
#   scripts/verify-private-dns.sh [path/to/Datapavan-Advanced-debug.apk]
#
#   PRIVATE_DNS_DOH=1            the provider is dns.google instead of the lab: Android 13 and later ask it by DNS over
#                                HTTPS (TCP, or QUIC on UDP, to port 443), which the lab cannot stand in for (Android
#                                uses it only for providers it lists, by name and address); the emulator must reach the
#                                internet, and the lab, its CA and root are not needed. It passes where names resolve and
#                                no flow of Android's resolver to the provider was refused, and says which ports it used
#                                (ADR 0058, decision 2, as the coordinator extended it on 2026-12-09)
#   PRIVATE_DNS_EXPECT=nothing   expects the phone to resolve nothing, for the run before ADR 0058's change that
#                                confirms the audit's reading; it then passes where no name resolves and the engine
#                                refused Android's flows to port 853
#   PRIVATE_DNS_STANDINS_B=auto  option B's prototype in its mode `auto` (the lab's build of it given as the APK,
#                                -Pdatapavan.standInsB=true; ADR 0058, point 9; .github/workflows/standins-spike.yml): Android
#                                looks the provider's own name up at the network part's DNS address, gets a stand-in for it
#                                and holds that address, so its flows to port 853 go to the stand-in, which the engine dials
#                                by name. Then the map is cleared, as ADR 0047's profile clears it at each screen-off, and
#                                the lab cuts Android's connection to its provider: Android opens another to the address it
#                                holds, and names must resolve over it. The provider must answer at an address outside the
#                                private ranges, which B gives no stand-in: DNSLAB_RESOLVER_ADDR=198.51.100.1, option B's
#                                lab's own network
#   PRIVATE_DNS_STANDINS_B=off   the same on the same build with B off: its control, the cut connection included
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
WORKLOAD=org.visadahyu.datapavan.workload
TOOL=org.visadahyu.datapavan.testtool
TOOL_PORT=10870
LAB="$ROOT/scripts/dnslab.sh"
EXPECT="${PRIVATE_DNS_EXPECT:-names}"
DOH="${PRIVATE_DNS_DOH:-}"
STANDINS_B="${PRIVATE_DNS_STANDINS_B:-}"
case $STANDINS_B in "" | off | auto) ;; *) echo "PRIVATE_DNS_STANDINS_B is auto, off or unset, not $STANDINS_B" >&2; exit 2 ;; esac
[ -z "$STANDINS_B" ] || [ "$EXPECT$DOH" = names ] || { echo "PRIVATE_DNS_STANDINS_B goes with neither PRIVATE_DNS_DOH nor PRIVATE_DNS_EXPECT=nothing" >&2; exit 2; }
case $EXPECT in names | nothing) ;; *) echo "PRIVATE_DNS_EXPECT is nothing or unset, not $EXPECT" >&2; exit 2 ;; esac
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
# shellcheck source=scripts/emulator-networks.sh
. "$ROOT/scripts/emulator-networks.sh"
# shellcheck source=scripts/only-odoh.sh
. "$ROOT/scripts/only-odoh.sh"

[ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL to the emulator's serial" >&2; exit 2; }
is_emulator || { echo "verify-private-dns.sh runs on an emulator only" >&2; exit 2; }
WORK="$(mktemp -d)"
PRIVATE_MODE=""
PRIVATE_HOST=""
MOUNTED=""
ROOTED=""
# The forwarder that leads the test tool to the lab's relay past its censor.
BESIDE=""

cleanup() {
    asks_end
    [ -z "$DATA_OFF" ] || data_on
    [ -z "$BESIDE" ] || kill "$BESIDE" 2>/dev/null || true
    if [ -n "$PRIVATE_MODE" ]; then
        adb shell settings put global private_dns_mode "${PRIVATE_MODE/null/off}" >/dev/null 2>&1 || true
        if [ "$PRIVATE_HOST" = null ]; then
            adb shell settings delete global private_dns_specifier >/dev/null 2>&1 || true
        else
            adb shell settings put global private_dns_specifier "$PRIVATE_HOST" >/dev/null 2>&1 || true
        fi
    fi
    [ -z "$MOUNTED" ] || unmount_certificates || true
    dump chain-stored off >/dev/null 2>&1 || true
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    adb shell am force-stop "$TOOL" >/dev/null 2>&1 || true
    adb uninstall "$TOOL" >/dev/null 2>&1 || true
    adb uninstall "$WORKLOAD" >/dev/null 2>&1 || true
    adb shell run-as "$PKG" rm -rf files/dnslab >/dev/null 2>&1 || true
    if [ -n "$ROOTED" ]; then
        adb unroot >/dev/null 2>&1 || true
        timeout 60 adb wait-for-device >/dev/null 2>&1 || true
    fi
    "$LAB" stop >/dev/null 2>&1 || true
    rm -rf "$WORK"
}
check_evidence_on cleanup

dump() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" | tr -d '\r'; }
workload_log() { tag_log DatapavanWorkload; }
tool_log() { tag_log DatapavanTestTool; }
flows() { dump | sed -n 's/^ *flow //p'; }
fail() {
    check_failed "$*"
    echo "PRIVATE DNS CHECK FAILED: $*" >&2
    echo "the network part's state:" >&2
    grep -E '^ *(running|private-dns|dns-|known-apps|chain-tool|flow tcp .*:853 )' <<<"$(dump chain-tool)" >&2 || true
    echo "Android's resolver: $(android_private_dns)" >&2
    adb logcat -d -b crash 2>/dev/null | tail -30 >&2 || true
    exit 1
}
ok() { echo "ok: $1"; }
way() { sed -n 's/^ *dns-way //p' <<<"$(dump)"; }
vpn_up() { vpn_is_up "$PKG"; }
# What Android's connectivity service says of Private DNS on its networks: the provider's name and its validation.
android_private_dns() {
    adb shell dumpsys connectivity </dev/null 2>/dev/null | tr -d '\r' | grep -oE 'PrivateDnsServerName: [^ ]*|ValidatedPrivateDnsServers: \[[^]]*\]|Private DNS [^,]*' |
        sort | uniq -c | tr '\n' ';' || true
}
# Android's networks, for a failure: its default network, and each network's id, transports and whether Android
# validated it (its capabilities' VALIDATED, and PRIVATE_DNS_BROKEN where strict mode could not reach the provider on
# it). On CI run 50458609334 (Android 12) every TCP flow the network part sent after strict mode began was unreachable,
# and its ladder had been reset as on a change of network: the next failure says which networks Android then held.
android_networks() {
    adb shell dumpsys connectivity </dev/null 2>/dev/null | tr -d '\r' | awk '
        /Active default network:/ { printf "default %s; ", $NF }
        /NetworkAgentInfo *\{ *network *\{/ && !seen[$0]++ {
            line = $0
            id = line; sub(/.*NetworkAgentInfo *\{ *network *\{/, "", id); sub(/\}.*/, "", id)
            transports = "?"
            if (match(line, /Transports: [A-Z_|]+/)) transports = substr(line, RSTART + 12, RLENGTH - 12)
            capabilities = ""
            if (match(line, /Capabilities: [A-Z_&]+/)) capabilities = "&" substr(line, RSTART + 14, RLENGTH - 14) "&"
            state = index(capabilities, "&VALIDATED&") ? "validated" : "not-validated"
            if (index(capabilities, "&PARTIAL_CONNECTIVITY&")) state = state " partial"
            if (index(capabilities, "&PRIVATE_DNS_BROKEN&")) state = state " private-dns-broken"
            printf "%s %s %s; ", id, transports, state
        }' || true
}
# Looks $1 up in the workload app, through Android's resolver; prints the address, or "failed".
lookup() {
    # A new process each time: Android's libcore keeps an answer for two seconds in the app's own memory.
    adb shell am force-stop "$WORKLOAD"
    clear_log
    start_w -n "$WORKLOAD/.WorkActivity" --es name "$1" >/dev/null
    for _ in $(seq 1 30); do
        grep -qx done <<<"$(workload_log)" && break
        sleep 1
    done
    local line
    line=$(grep -E "^(resolved|resolve) $1 " <<<"$(workload_log)" | tail -1)
    case $line in
        "resolved $1 "*) echo "${line##* }" ;;
        *) echo failed ;;
    esac
}
# The system's certificate folders this Android reads, as `adb shell` names them.
certificate_folders() {
    echo /system/etc/security/cacerts
    sdk_below 34 || echo /apex/com.android.conscrypt/cacerts
}
# The lab's test CA among the system's certificates, for this run: a copy of the folder with it added, mounted over each
# folder, in the mount namespace Android's resolver (netd) runs in.
mount_certificates() {
    local hash folder
    hash=$(openssl x509 -subject_hash_old -noout -in "$ROOT/scripts/dnslab/certs/ca.pem")
    adb push "$ROOT/scripts/dnslab/certs/ca.pem" "/data/local/tmp/$hash.0" >/dev/null
    adb shell "rm -rf /data/local/tmp/dp-cacerts && mkdir -p /data/local/tmp/dp-cacerts && cp /system/etc/security/cacerts/* /data/local/tmp/dp-cacerts/ && mv /data/local/tmp/$hash.0 /data/local/tmp/dp-cacerts/" ||
        return 1
    MOUNTED=1
    for folder in $(certificate_folders); do
        # netd's namespace where toybox has nsenter, else adbd's own, which is netd's on these images.
        adb shell "ns=; command -v nsenter >/dev/null && ns=\"nsenter --mount=/proc/\$(pidof netd)/ns/mnt --\"; \
            \$ns mount -t tmpfs tmpfs $folder && \$ns cp /data/local/tmp/dp-cacerts/* $folder/ && \
            \$ns chmod 644 $folder/* && \$ns chcon u:object_r:system_file:s0 $folder/* 2>/dev/null; \$ns ls $folder/$hash.0" >/dev/null ||
            return 1
    done
}
unmount_certificates() {
    local folder
    for folder in $(certificate_folders); do
        adb shell "ns=; command -v nsenter >/dev/null && ns=\"nsenter --mount=/proc/\$(pidof netd)/ns/mnt --\"; \$ns umount $folder" >/dev/null 2>&1 || true
    done
    adb shell rm -rf /data/local/tmp/dp-cacerts >/dev/null 2>&1 || true
    MOUNTED=""
}

# A Play image is a user build (ro.debuggable 0) and refuses adb root, which the lab's CA needs (dp-api37-16k in the F.2
# full run, 2026-12-09). There, from Android 13, the check takes PRIVATE_DNS_DOH's way, which needs no CA, and says so;
# below Android 13 Android asks no DoH provider, and the check fails.
if [ -z "$DOH" ] && [ "$(adb shell getprop ro.debuggable </dev/null | tr -d '\r')" != 1 ]; then
    sdk_below 33 && fail "this image refuses adb root (ro.debuggable is not 1), which the lab's CA needs, and below Android 13 Android asks no DoH provider"
    DOH=1
    echo "  note: this image refuses adb root, which the lab's CA needs: the provider is dns.google, by DNS over HTTPS (PRIVATE_DNS_DOH=1's way)"
fi

if ! command -v docker >/dev/null 2>&1 || ! docker info >/dev/null 2>&1; then
    if [ "${DNSLAB_REQUIRED:-}" = 1 ]; then
        echo "PRIVATE DNS CHECK FAILED: it would skip, with DNSLAB_REQUIRED=1: no Docker answers here" >&2
        exit 1
    fi
    echo "SKIPPED verify-private-dns.sh: no Docker answers here; nothing of ADR 0058's decision 2 was checked on the emulator"
    exit 0
fi

if [ -z "$DOH" ]; then
"$LAB" up >"$WORK/fronts" || fail "the DNS lab did not start"
. <(sed -n 's/^\([a-z-]*\)=\(.*\)$/FRONT_\1=\2/p' "$WORK/fronts" | tr '-' '_')
"$LAB" data "$WORK/data" >/dev/null || fail "the lab's datasets were not written"
PROVIDER=${FRONT_resolver_dot%:*}
[ "${FRONT_resolver_dot##*:}" = 853 ] || fail "the lab's DoT resolver is not on port 853: $FRONT_resolver_dot"
echo "ok: the DNS lab runs; its DoT resolver, resolver.dnslab.test, at $FRONT_resolver_dot"
if [ "$STANDINS_B" = auto ] && [[ $PROVIDER =~ ^(10|127|192\.168|172\.(1[6-9]|2[0-9]|3[01]))\. ]]; then
    fail "the provider's address $PROVIDER is local, which option B gives no stand-in: set DNSLAB_RESOLVER_ADDR=198.51.100.1"
fi
fi

"$ROOT/scripts/workload-app/build.sh" >/dev/null
# Built where no check built it yet: its build starts afresh, and the chain's check on another emulator may be building it.
[ -f "$ROOT/build/test-tool/test-tool.apk" ] || "$ROOT/scripts/test-tool/build.sh" >/dev/null
run_mark=$(log_mark)
adb install -r "$APK" >/dev/null
clear_data "$PKG" || fail "the data of $PKG was not cleared"
adb uninstall "$WORKLOAD" >/dev/null 2>&1 || true
adb install "$ROOT/build/workload-app/workload-app.apk" >/dev/null
adb uninstall "$TOOL" >/dev/null 2>&1 || true
adb install "$ROOT/build/test-tool/test-tool.apk" >/dev/null
if [ -z "$DOH" ]; then
# The lab's tables and root in the network part's files, in place of the pack's (debug builds only), so that its own
# encrypted ways are the lab's.
adb push "$WORK/data/." /data/local/tmp/dnslab >/dev/null
adb shell run-as "$PKG" sh -c "'mkdir -p files/dnslab && cp /data/local/tmp/dnslab/* files/dnslab/'"
adb shell rm -rf /data/local/tmp/dnslab
# As root only now: what adb pushes as root, the app's run-as cannot read (seen on dp-api35-ci, 2026-12-09).
ROOTED=1
adb_as_root || fail "adb could not run as root on this emulator, which the lab's CA needs: ${ADB_ROOT_SAID:-adb root said nothing}"
mount_certificates || fail "the lab's test CA could not be put among the system's certificates"
echo "ok: the lab's test CA is among the system's certificates for this run"
# Strict mode takes the validation of both networks here, since neither's resolver knows the lab's provider, and Android then
# prefers Wi-Fi: one without routes leaves the phone no way out, whoever asks (docs/ci-flakes.md, runs 49556583015, 50458609334,
# 50974600898 and 51033554064). PRIVATE_DNS_WIFI_AS_IS=1 leaves it as it came up, for lab/strict-dns, which measures it.
if [ -z "${PRIVATE_DNS_WIFI_AS_IS:-}" ]; then
    wifi_routes_again || fail "the emulator's Wi-Fi has no IPv4 route in the kernel, after it was turned off and on too ($(networks)); this is the emulator, not the network part"
fi
fi
PRIVATE_MODE=$(adb shell settings get global private_dns_mode | tr -d '\r')
PRIVATE_HOST=$(adb shell settings get global private_dns_specifier | tr -d '\r')
adb shell settings put global private_dns_mode off

clear_log
# What the tool is asked for on this computer (10.0.2.2) it asks for on the lab's bridge instead: there a forwarder on the
# relay's port leads to the relay itself, past the censor's front, as a user's tool passes the network's block.
to_bridge=()
if [ -z "$DOH" ]; then
    relay_port=${FRONT_relay##*:}
    relay_at=$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' datapavan-dnslab-relay-1)
    [ -n "$relay_at" ] || fail "the lab's relay has no address on the lab's bridge"
    python3 -I "$ROOT/scripts/dnslab/beside.py" "$PROVIDER" "$relay_port" "$relay_at" 443 >"$WORK/beside" 2>&1 &
    BESIDE=$!
    beside_listens() { grep -q '^listening' "$WORK/beside"; }
    within 10 beside_listens || fail "the forwarder beside the censor does not listen: $(cat "$WORK/beside")"
    to_bridge=(--es map "10.0.2.2=$PROVIDER")
fi
adb shell am start-foreground-service -n "$TOOL/.ToolService" --ei port "$TOOL_PORT" "${to_bridge[@]}" >/dev/null </dev/null
listening() { grep -q "^listening $TOOL_PORT" <<<"$(tool_log)"; }
within 10 listening || fail "the test tool does not listen"
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
profile_off "$PKG"
[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 25 vpn_up || fail "the network part's tunnel did not come up: $VPN_READ"
if [ -z "$DOH" ]; then
    applied=$(sed -n 's/^ *dns-applied //p' <<<"$(dump dns-apply)")
    [ "$applied" = "1 2 2 2" ] || fail "the network part did not read the lab's tables: '$applied'"
    dump dns-network-resolver "10.0.2.2:${FRONT_resolver_alt##*:}" >/dev/null
fi

# Whether the service's own search chained through the test tool.
chained() { [ "$(dump chain-tool | sed -n 's/^ *chain-tool //p')" = "$TOOL_PORT" ]; }

# Oblivious DoH through the user's tool, for an app that goes directly (ADR 0042, point 6): the network resets the relay,
# and the tool reaches it. First with no tool on, the control: ODoH is not the way. Then with adb's shell sent through the tool,
# the user's way (the chain's stored setting and the service's own search), so that the workload app still goes directly: the way is ODoH through the tool, and the tool's own log says
# that it was asked for the relay, which the network part asked for directly until this case was written.
if [ -z "$DOH" ]; then
    # A change of pairs starts the ways afresh, no hold left.
    ways_afresh() {
        dump dns-pairs "'lab-relay>lab-target-b'" >/dev/null
        dump dns-pairs default >/dev/null
    }
    "$LAB" censor relay reset >/dev/null
    ways_afresh
    lookup "tool-$RANDOM.dnslab.test" >/dev/null
    without=$(way)
    case $without in doh-target* | preset*) ;; *) fail "the relay reset and no tool on, a direct app's name did not go by a way below ODoH: '$without'" ;; esac
    # Not handed to the engine past the setting, as until CI run 51571135198: the service hands the engine its chain again from
    # the setting at each install it hears of, the workload app's and the tool's own of seconds before among them, and a chain
    # that the setting does not hold is gone with it. On Android 10 and 12 the engine then planned no way through the tool.
    grep -q "chain-stored on" <<<"$(dump chain-stored on com.android.shell)" || fail "the chain's stored setting could not be turned on for the shell"
    within 40 chained || fail "the service's search did not chain the shell through the tool: $(dump chain-tool | grep chain-tool)"
    ways_afresh
    # The lookup clears the log first. On Android 10 every app's names go this way, Android's own too, and one of them can have
    # had the tool open its connection to the relay before, which ODoH keeps and the lookup then goes over (CI run
    # 51631735068). So what the tool said since the chain came on is counted with it, and its connection that stands open: the
    # network part's own to the relay never are among the tunnel's flows.
    before=$(grep -c "^connect 10\.0\.2\.2 $relay_port$" <<<"$(tool_log)" || true)
    lookup "tool-$RANDOM.dnslab.test" >/dev/null
    with=$(way)
    asked_tool=$(grep -c "^connect 10\.0\.2\.2 $relay_port$" <<<"$(tool_log)" || true)
    held_open=$(grep -cE "^tcp [^ ]+ [^ ]+:$relay_port [0-9]+ opened " <<<"$(flows)" || true)
    asked_tool=$((before + asked_tool + held_open))
    [[ "$with" == "odoh-tool lab-relay lab-target-"[ab] ]] || fail "the relay reset and the tool on, a direct app's name did not go by ODoH through the tool: '$with'; the tool was asked for the relay $asked_tool times; $(dump chain-tool | grep -E '^ *(chain-tool|dns-holds|known-apps) ' | tr '\n' ';')"
    [ "$asked_tool" -ge 1 ] || fail "the way is '$with', but the tool was never asked for the relay: $(tool_log | tail -5 | tr '\n' ';')"
    grep -q "chain-stored off" <<<"$(dump chain-stored off)" || fail "the chain's stored setting could not be turned off again"
    "$LAB" censor relay pass >/dev/null
    ways_afresh
    echo "ok: the relay reset, a direct app's names go by '$without' without the tool, and with it by '$with', the tool asked for the relay $asked_tool times"
fi

# The workload app through the tool, the user's way: the chain's stored setting for that app, handed with every
# installed app's UID.
grep -q "chain-stored on" <<<"$(dump chain-stored on "$WORKLOAD")" || fail "the chain's stored setting could not be turned on"
within 40 chained || fail "the service's search did not chain through the tool: $(dump chain-tool | grep chain-tool)"
known=$(dump | sed -n 's/^ *known-apps //p')
[[ $known =~ ^[0-9]+$ ]] && [ "$known" -gt 0 ] || fail "the engine was handed no known apps with the route: '$known'"
echo "ok: the workload app goes through the tool, the user's way, and the engine knows $known installed apps"

if [ -n "$DOH" ]; then
    # Strict Private DNS to dns.google, which Android 13 and later ask by DNS over HTTPS where it can.
    adb shell settings put global private_dns_specifier dns.google
    adb shell settings put global private_dns_mode hostname
    google_read() { grep -q 'private-dns strict dns.google' <<<"$(dump)"; }
    within 30 google_read || fail "the network part does not read strict Private DNS: $(dump | grep private-dns)"
    got=""
    for _ in $(seq 1 12); do
        got=$(lookup dns.google)
        case $got in 8.8.8.8 | 8.8.4.4) break ;; esac
        sleep 5
    done
    case $got in 8.8.8.8 | 8.8.4.4) ;; *) fail "under strict Private DNS to dns.google with an app routed, dns.google did not resolve: '$got' (Android: $(android_private_dns))" ;; esac
    google='(8\.8\.8\.8|8\.8\.4\.4|\[2001:4860:4860::88(88|44)\])'
    list=$(flows)
    if grep -qE "^(tcp|udp) [^ ]+ $google:(443|853) (1051|0) refused" <<<"$list"; then
        fail "the engine refused a flow of Android's resolver to dns.google: $(grep -E "^(tcp|udp) [^ ]+ $google:(443|853) (1051|0) refused" <<<"$list" | head -3 | tr '\n' ';')"
    fi
    used=$(grep -E "^(tcp|udp) [^ ]+ $google:(443|853) (1051|0) opened" <<<"$list" | awk '{ split($3, at, ":"); print $1, at[length(at)], $4 }' | sort | uniq -c | tr '\n' ';' || true)
    [ -n "$used" ] || fail "the engine has no flow of Android's resolver to dns.google opened"
    echo "ok: under strict Private DNS to dns.google with an app routed, names resolve, and Android's resolver's flows to it went directly, none refused: $used"
    no_crash_since "$run_mark" || fail "$(crash_said $? verify-private-dns.sh "$PKG")"
    echo "== Private DNS in strict mode checked on the emulator, by dns.google"
    exit 0
fi

# The step's precondition, waited for and named: the network part's encrypted ways answer through the lab, started
# afresh for this check, before strict mode depends on them for the provider's own name. In CI run 49556583015 (Android
# 14) and on 2026-12-13 (Android 15) the step failed with every way failing as strict mode began; on Android 14 no way
# had answered at all since the network part started (its dump: odoh 0 doh 0 dot 0, 56 failed), the relay's one line
# after the lab's start a TLS handshake its client ended (docs/ci-flakes.md). Read from the network part's own count of
# answers by an encrypted way, a lookup made each try: the routed app itself gets a stand-in address for a name
# (198.18.0.1 in CI run 50013518656), never a way's answer, so the lookup is the shell's, which no choice routes through
# the tool, and which the network part answers by its encrypted way (ADR 0058, decision 4). Until CI run 50483287424 it
# was the routed workload app's, which reaches no way: the count grew only by other apps' lookups, and on Android 14
# nothing else looked a name up in the 60 s (its dump: odoh 0 doh 0 dot 0, failed 0, nothing asked at all). From then
# until 2026-12-22 it was root's, adb's shell being root by now: root is no app the network part was told of, so while any
# app is routed its lookups are refused, and the count still grew only by other apps' (CI runs 50974600898 and 51033554064:
# four lookups of UID 0 unreachable, no "ways-" name in the lab's logs, some 20 s of ping's waiting); where no other app
# looked a name up, the check failed (runs 50782128928 and 51055719753). It is the shell's own UID's now.
encrypted_answers() {
    sed -n 's/^ *dns-answers odoh \([0-9]*\) doh \([0-9]*\) dot \([0-9]*\) .*/\1 \2 \3/p' <<<"$(dump)" | awk '{ print $1 + $2 + $3 }'
}
ways_answer() {
    # The name need not exist: the way's answer that it does not is an answer, and ping only resolves it.
    adb shell su 2000 ping -c 1 -W 2 "ways-$RANDOM.dnslab.test" </dev/null >/dev/null 2>&1 || true
    [ "$(encrypted_answers)" -gt 0 ] 2>/dev/null && return 0
    sleep 4
    return 1
}
within 60 ways_answer ||
    fail "the network part's encrypted ways did not answer through the lab within 60 s of its start, before strict mode: $(dump | grep -E '^ *dns-(way|answers|validated|held) ' | sed 's/^ *//' | tr '\n' ';')"
echo "ok: the network part's encrypted ways answer through the lab before strict mode ($(encrypted_answers) answers)"

# Where Android's flows to the provider go, as a pattern: its address, or under option B a stand-in's.
PROVIDER_AT="${PROVIDER//./\\.}"
if [ -n "$STANDINS_B" ]; then
    b_status() { dump standins-b status | sed -n 's/^ *\(standins-b mode .*\)$/\1/p' | head -1; }
    dump standins-b mode "$STANDINS_B" >/dev/null
    [[ $(b_status) == "standins-b mode $STANDINS_B fetch on "* ]] || fail "option B did not take its mode $STANDINS_B: '$(b_status)' (the lab's build of it, -Pdatapavan.standInsB=true?)"
    [ "$STANDINS_B" = off ] || PROVIDER_AT='198\.1[89]\.[0-9]+\.[0-9]+'
    echo "ok: option B is set to $STANDINS_B: $(b_status)"
fi

# Strict Private DNS, to the lab's DoT resolver by its name.
adb shell settings put global private_dns_specifier resolver.dnslab.test
adb shell settings put global private_dns_mode hostname
strict_read() { grep -q 'private-dns strict resolver.dnslab.test' <<<"$(dump)"; }
within 30 strict_read || fail "the network part does not read strict Private DNS: $(dump | grep private-dns)"
own_dns=$(sed -n 's/^ *addresses [^ ]* [^ ]* \([^ ]*\) .*/\1/p' <<<"$(dump)")

if [ "$EXPECT" = nothing ]; then
    # Before ADR 0058: the phone resolves nothing, and the engine refused Android's flows to the provider's port 853.
    got=""
    for _ in $(seq 1 6); do
        got=$(lookup probe.dnslab.test)
        [ "$got" = failed ] || break
        sleep 5
    done
    [ "$got" = failed ] || fail "before ADR 0058, the phone resolved probe.dnslab.test ($got) under strict Private DNS with an app routed"
    refused=$(grep -cE "^tcp [^ ]+ ${PROVIDER//./\\.}:853 (1051|0) refused" <<<"$(flows)" || true)
    [ "$refused" -ge 1 ] || fail "no flow of Android's resolver to $PROVIDER:853 was refused: the phone resolved nothing for another reason"
    echo "ok: before ADR 0058, strict Private DNS with an app routed: the phone resolved nothing, and the engine refused $refused flows of Android's resolver to the provider's port 853"
    echo "   $(grep -E "^tcp [^ ]+ ${PROVIDER//./\\.}:853 " <<<"$(flows)" | awk '{print $4, $5}' | sort | uniq -c | tr '\n' ';')"
    echo "== Private DNS in strict mode: nothing resolves before ADR 0058"
    exit 0
fi

got=""
for _ in $(seq 1 12); do
    got=$(lookup probe.dnslab.test)
    [ "$got" = 10.53.5.5 ] && break
    sleep 5
done
# The failure names Android's resolver's flows to the provider's port 853 too, which the engine's state below it does not
# (docs/ci-flakes.md, 2026-12-13: the engine's ways failed as strict mode began, and no query reached the provider).
[ "$got" = 10.53.5.5 ] || fail "under strict Private DNS with an app routed, probe.dnslab.test did not resolve by the provider: '$got' (Android: $(android_private_dns); its networks: $(android_networks); flows to $PROVIDER:853: $(grep -E "^tcp [^ ]+ ${PROVIDER//./\\.}:853 " <<<"$(flows)" | awk '{print $4, $5}' | sort | uniq -c | tr '\n' ';'); the network part's TCP flows by outcome: $(awk '$1 == "tcp" { print $5 }' <<<"$(flows)" | sort | uniq -c | tr '\n' ';'))"
# A fresh name, which every way of the lab answers alike: by the provider, or, where Android 10's resolver sent it to the
# network part's DNS address (seen once on dp-api29, 2026-12-09), by the network part's encrypted way (ADR 0058,
# decision 4); never by the network's resolver in plain.
unnamed() { sed -n 's/^ *dns-unnamed encrypted \([0-9]*\) tool \([0-9]*\) plain \([0-9]*\) failed \([0-9]*\)$/\1 \2 \3 \4/p' <<<"$(dump)"; }
unnamed_before=$(unnamed)
name="name-$RANDOM.dnslab.test"
expected="10.53.0.$(( ${name//[^0-9]/} % 256 ))"
[ "$(lookup "$name")" = "$expected" ] || fail "a fresh name, $name, did not resolve"
unnamed_after=$(unnamed)
[ "$(awk '{ print $3 }' <<<"$unnamed_after")" = "$(awk '{ print $3 }' <<<"$unnamed_before")" ] ||
    fail "a lookup went to the network's resolver in plain ($unnamed_before, then $unnamed_after)"
resolver_log=$("$LAB" log resolver 2>/dev/null | tr -d '\000' || true)
if grep -qF "$name" <<<"$resolver_log"; then
    way="by the provider"
else
    way="by the network part's encrypted way (encrypted tool plain failed: $unnamed_before, then $unnamed_after)"
fi
echo "ok: under strict Private DNS with an app routed, the routed app's names resolve: probe.dnslab.test by the provider the user chose, a fresh name $way"

list=$(flows)
opened=$(grep -cE "^tcp [^ ]+ $PROVIDER_AT:853 (1051|0) opened" <<<"$list" || true)
[ "$opened" -ge 1 ] || fail "the engine has no flow of Android's resolver to $PROVIDER:853 opened (looked for at $PROVIDER_AT; $(android_private_dns))"
if grep -qE "^tcp [^ ]+ $PROVIDER_AT:853 (1051|0) refused" <<<"$list"; then
    fail "the engine refused a flow of Android's resolver to the provider's port 853"
fi
if [ -n "$own_dns" ] && grep -qE "^tcp [^ ]+ ${own_dns//./\\.}:853 [0-9]+ opened" <<<"$list"; then
    fail "a flow to port 853 of the network part's own address was let through"
fi
echo "ok: Android's resolver's flows to the provider's port 853 went directly ($opened opened, none refused)"

if [ -n "$STANDINS_B" ]; then
    # Every stand-in let go but the provider's, as at a screen-off under ADR 0047's profile. Then Android's connection to
    # its provider is cut: the lab's front resets it at its next segment, which a lookup makes, and passes again. Waiting
    # for it to end by itself did not do: in run 51026981333 the other apps' lookups kept it open for the 25 s given it,
    # and the name asked after the clear came over the connection from before it, which showed nothing.
    provider_flows() { grep -cE "^tcp [^ ]+ $PROVIDER_AT:853 (1051|0) opened" <<<"$(flows)" || true; }
    dump standins-b clear >/dev/null
    before=$(provider_flows)
    "$LAB" censor resolver-dot reset >/dev/null || fail "the lab's front of the provider did not take 'reset'"
    lookup "cut-$RANDOM.dnslab.test" >/dev/null
    "$LAB" censor resolver-dot pass >/dev/null || fail "the lab's front of the provider did not pass again"
    got="" expected=none
    for _ in $(seq 1 12); do
        name="name-$RANDOM.dnslab.test"
        expected="10.53.0.$(( ${name//[^0-9]/} % 256 ))"
        got=$(lookup "$name")
        [ "$got" = "$expected" ] && break
        sleep 5
    done
    after=$(provider_flows)
    [ "$got" = "$expected" ] || fail "once Android's connection to its provider was cut$([ "$STANDINS_B" = off ] || echo ", option B's map cleared before it"), no name resolves under strict Private DNS any more: '$got' ($before flows to it before, $after after; $(android_private_dns); $(b_status))"
    [ "$after" -gt "$before" ] || fail "Android opened no new flow to its provider after its connection was cut ($before before, $after after): what a clear leaves was not put to the test"
    if grep -qE "^tcp [^ ]+ $PROVIDER_AT:853 (1051|0) refused" <<<"$(flows)"; then
        fail "the engine refused a flow of Android's resolver to its provider after the clear"
    fi
    echo "ok: with option B $STANDINS_B, its map cleared and Android's connection to its provider cut, Android opened $((after - before)) more to the address it holds, none refused, and a fresh name resolves over it"
fi

# "Only Oblivious DoH" under the same provider, with no app sent through the tool any more, whose relay's pairs would answer.
grep -q "chain-stored off" <<<"$(dump chain-stored off)" || fail "the chain's stored setting could not be turned off"
only_odoh_under_a_provider resolver.dnslab.test "$TOOL"
provider_before_the_network resolver.dnslab.test

no_crash_since "$run_mark" || fail "$(crash_said $? verify-private-dns.sh "$PKG")"
echo "ok: no crash"
echo "== Private DNS in strict mode checked on the emulator"

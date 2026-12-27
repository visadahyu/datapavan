# Helpers of the Android 10 lookup studies (ADR 0058): run.sh, the part without stand-ins, and b-run.sh, option B's
# prototype. Sourced, not executed, after ROOT is set; they read ANDROID_SERIAL's device through adb.
# shellcheck shell=bash

PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
WORKLOAD=org.visadahyu.datapavan.workload
TOOL=org.visadahyu.datapavan.testtool
TOOL_PORT=10870
LAB="$ROOT/scripts/dnslab.sh"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

# The words a failure starts with: each script names itself.
STOPPED_SAYS=${STOPPED_SAYS:-STUDY STOPPED}

dump() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" </dev/null | tr -d '\r'; }
flows() { dump | sed -n 's/^ *flow //p'; }
workload_log() { tag_log DatapavanWorkload; }
tool_log() { tag_log DatapavanTestTool; }
fail() { echo "$STOPPED_SAYS: $*" >&2; exit 1; }
result() { echo "result $*"; }
# The UID of the package $1, or nothing.
uid_of() { adb shell cmd package list packages -U "$1" </dev/null | tr -d '\r' | sed -n "s/^package:$1 uid:\([0-9]*\)$/\1/p"; }
vpn_up() {
    local uid
    uid=$(uid_of "$PKG")
    [ -n "$uid" ] && vpn_owned_by "$uid" "$(adb shell dumpsys connectivity </dev/null | tr -d '\r')"
}
# The engine's count of lookups Android names no app for, by the way each went: "encrypted tool plain failed".
unnamed() { sed -n 's/^ *dns-unnamed encrypted \([0-9]*\) tool \([0-9]*\) plain \([0-9]*\) failed \([0-9]*\)$/\1 \2 \3 \4/p' <<<"$(dump)"; }
unnamed_total() { awk '{ t = $1 + $2 + $3 + $4 } END { print t + 0 }' <<<"$(unnamed)"; }
# The lab's queries for the name $1, of the type $2, over every server whose log holds queries.
lab_count() {
    local service total=0 n
    for service in resolver doh dot target-a target-b; do
        n=$("$LAB" log "$service" 2>/dev/null | tr -d '\000' | grep -c "^query .* name=$1 type=$2 " || true)
        total=$((total + n))
    done
    echo "$total"
}
# A fresh name of the lab, which answers it with 10.53.0.(N mod 256).
fresh() { echo "name-$((RANDOM * 32768 + RANDOM)).dnslab.test"; }
# The workload app, in its own process, with the extras given, until it logs "done" (at most $WORKLOAD_WAIT seconds,
# 30 by default).
workload() {
    adb shell am force-stop "$WORKLOAD" </dev/null
    clear_log
    start_w -n "$WORKLOAD/.WorkActivity" "$@" >/dev/null
    local deadline=$((SECONDS + ${WORKLOAD_WAIT:-30}))
    while [ "$SECONDS" -lt "$deadline" ]; do
        grep -qx done <<<"$(workload_log)" && return 0
        sleep 1
    done
    return 1
}
# The workload app looks up $1, once; prints the address or "failed", and its time in ms after a space.
workload_lookup() {
    workload --es name "$1" || true
    local log line ms
    log=$(workload_log)
    line=$(grep -E "^(resolved|resolve) $1 " <<<"$log" | tail -1)
    ms=$(sed -n "s/^resolve-ms $1 //p" <<<"$log" | tail -1)
    case $line in
        "resolved $1 "*) echo "${line##* } ${ms:--}" ;;
        *) echo "failed ${ms:--}" ;;
    esac
}
# The shell (UID 2000) looks up $1 by ping, which needs no answer from the address.
shell_lookup() { adb shell "ping -c 1 -W 1 $1 >/dev/null 2>&1; true" </dev/null; }
# Waits until the engine's count of unnamed lookups has not moved for three seconds, so that a case starts quiet.
settle() {
    local before after
    for _ in $(seq 1 10); do
        before=$(unnamed_total)
        sleep 3
        after=$(unnamed_total)
        [ "$before" = "$after" ] && return 0
    done
    echo "  note: the engine's unnamed lookups kept moving; the counts below may hold other lookups"
}

# The DNS lab started (or found running), its fronts read into FRONT_<name> (FRONT_resolver_alt, ...) and its datasets
# written into $1/data.
dnslab_up() {
    command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1 || fail "no Docker answers here, which the DNS lab needs"
    "$LAB" up >"$1/fronts" || fail "the DNS lab did not start"
    # shellcheck disable=SC1090
    . <(sed -n 's/^\([a-z-]*\)=\(.*\)$/FRONT_\1=\2/p' "$1/fronts" | tr '-' '_')
    "$LAB" data "$1/data" >/dev/null || fail "the lab's datasets were not written"
}
# The lab's datasets of $1/data put in the network part's private storage, for `dns-apply`.
dnslab_push() {
    adb push "$1/data/." /data/local/tmp/dnslab >/dev/null
    adb shell run-as "$PKG" sh -c "'mkdir -p files/dnslab && cp /data/local/tmp/dnslab/* files/dnslab/'" </dev/null
    adb shell rm -rf /data/local/tmp/dnslab </dev/null
}
# The lab's CA alone of $1/data, where the network part's lab trust reads it (NetworkVpnService.labRoots, debug builds).
dnslab_push_ca() {
    adb push "$1/data/ca.pem" /data/local/tmp/dnslab-ca.pem >/dev/null
    adb shell run-as "$PKG" sh -c "'mkdir -p files/dnslab && cp /data/local/tmp/dnslab-ca.pem files/dnslab/ca.pem'" </dev/null
    adb shell rm -f /data/local/tmp/dnslab-ca.pem </dev/null
}
# The network part's tunnel started from its screen, with ADR 0047's switch off as a user who answered "No" has it.
tunnel_start() {
    allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
    profile_off "$PKG"
    start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
    within 20 vpn_up || fail "the network part's tunnel did not come up"
}
# The network part's tables read from the lab's datasets (dnslab_push), and its network resolver set to the lab's.
dns_lab_apply() {
    local applied
    applied=$(sed -n 's/^ *dns-applied //p' <<<"$(dump dns-apply)")
    [ "$applied" = "1 2 2 2" ] || fail "the network part did not read the lab's tables: '$applied'"
    dump dns-network-resolver "10.0.2.2:${FRONT_resolver_alt##*:}" >/dev/null
}
# The test tool's proxy started on TOOL_PORT, with the extras given (a `map`).
tool_start() {
    clear_log
    adb shell am start-foreground-service -n "$TOOL/.ToolService" --ei port "$TOOL_PORT" "$@" >/dev/null </dev/null
    tool_listening() { grep -q "^listening $TOOL_PORT" <<<"$(tool_log)"; }
    within 10 tool_listening || fail "the test tool does not listen"
}
chained() { [ "$(dump chain-tool | sed -n 's/^ *chain-tool //p')" = "$TOOL_PORT" ]; }

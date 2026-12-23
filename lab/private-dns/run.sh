#!/usr/bin/env bash
# Strict Private DNS turned off and on again with the same provider, on Android alone: no app of this project's is on the
# emulator. The question, the rounds' kinds and what is made of them are read.py's.
#
#   ANDROID_SERIAL=emulator-NNNN lab/private-dns/run.sh --host DIR --out DIR [--kinds "KIND ..."]
#
#   --host   host.sh's folder: the provider's log, and its mode, which the rounds change
#   --out    where the run's files go (made; an existing run there is refused); summary.txt is what it came to
#   --kinds  other rounds than the run's own
#
# The emulator is one that adb may make root, started with -dns-server 10.153.53.1 once host.sh runs. The run makes the lab's
# test CA one of its system certificates, by a mount that a restart takes away (as scripts/verify-private-dns.sh), and turns its
# mobile data off, so that Wi-Fi is its one network. Every name is looked up by `ping` in adb's shell, by Android's own resolver,
# and is asked only once, so that no cache answers it. Exit status: read.py's; 2 where the run could not be made.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
PROVIDER=resolver.dnslab.test ADDRESS=10.153.53.1
IMAGES=${EMULATOR_IMAGES:-$ROOT/lab/sensor-log/emulator-images.tsv}
# How long a round is watched after the provider answers, in seconds, where no name resolves; the long round's; how long Android
# waited between two refused tests before strict mode is turned off (its next wait is then 8 s: 1, 2, 4, 8, ...); how long it
# stays off; when the run begins no more rounds.
WATCH=${PRIVATE_DNS_WATCH:-45} LONG=${PRIVATE_DNS_LONG:-480} WAITED=${PRIVATE_DNS_WAITED:-4} OFF=${PRIVATE_DNS_OFF:-2} UNTIL=${PRIVATE_DNS_UNTIL:-2280}

HOST="" OUT="" KINDS=""
usage() { sed -n '5,9p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2; }
while [ $# -gt 0 ]; do
    case $1 in
        --host) HOST=${2:-}; shift 2 ;;
        --out) OUT=${2:-}; shift 2 ;;
        --kinds) KINDS=${2:-}; shift 2 ;;
        *) usage ;;
    esac
done
[ -n "${ANDROID_SERIAL:-}" ] && [ -n "$HOST" ] && [ -n "$OUT" ] || usage
[ -s "$HOST/provider.log" ] || { echo "no provider runs in $HOST: lab/private-dns/host.sh" >&2; exit 2; }
[ ! -e "$OUT/run.txt" ] || { echo "$OUT already holds a run" >&2; exit 2; }
mkdir -p "$OUT"

# shellcheck source=scripts/emulator-networks.sh
. "$ROOT/scripts/emulator-networks.sh"
is_emulator || { echo "this runs on an emulator only" >&2; exit 2; }
LOGCAT=""
finish() {
    [ -z "$LOGCAT" ] || kill "$LOGCAT" 2>/dev/null || true
    ad shell settings put global private_dns_mode off >/dev/null 2>&1 || true
    # A run cut short is read as far as it went.
    cp "$HOST/provider.log" "$OUT/provider.log" || true
    rm -f "$OUT/account.txt"
}
trap finish EXIT
die() { echo "!! $*" | tee -a "$OUT/run.log" >&2; exit 2; }
ad() { timeout -k 2 40 adb "$@" </dev/null; }
prop() { ad shell getprop "$1" | tr -d '\r'; }
now() { date +%s%3N; }
event() { printf '%s\t%s\t%s\n' "$(now)" "$ROUND" "$(IFS=$'\t'; echo "$*")" >>"$OUT/events.tsv"; }
# A step of a round, said in Android's log and in the run's events, and then done by the command after it, if there is one.
step() {
    event "$1"
    ad shell "log -t private-dns-lab 'round $ROUND $1'; ${2:-true}" >/dev/null
}
provider() { echo "$1" >"$HOST/mode"; }
STRICT="settings put global private_dns_mode hostname" PLAIN="settings put global private_dns_mode off"

# The account of Android's connectivity service, and in a word what it says of the default network.
now_state() {
    ad shell dumpsys connectivity 2>/dev/null | tr -d '\r' | grep -E 'Active default network:|NetworkAgentInfo *\{' >"$OUT/account.txt" || true
    python3 -I "$HERE/read.py" state "$OUT/account.txt"
}
validated() { [[ "$(now_state)" == *$'\tvalidated=true\t'* ]]; }
# Android's answer to a fresh name: its address, or "none".
NAMES=1000
lookup() {
    NAMES=$((NAMES + 1))
    LOOKED_UP=$(ad shell "ping -c 1 -W 1 name-$NAMES.dnslab.test 2>&1" | tr -d '\r' | sed -n "s/^PING name-$NAMES\.dnslab\.test (\([0-9.]*\)).*/\1/Ip" | head -1) || true
    [ "$LOOKED_UP" = "10.53.0.$((NAMES % 256))" ]
}
name() { if lookup; then event name "$1" ok "$LOOKED_UP"; else event name "$1" none "${LOOKED_UP:--}"; return 1; fi; }
refused() { [ "$(python3 -I "$HERE/read.py" waited "$OUT/logcat.txt" "$ROUND" "$NETWORK")" -ge "$WAITED" ]; }

no_wifi() { ! up WIFI; }
wifi_up() { up WIFI; }
wifi_off_on() {
    ad shell svc wifi disable
    within 20 no_wifi || event note "Wi-Fi did not go off"
    ad shell svc wifi enable
    within 15 wifi_up && return 0
    ad shell cmd wifi connect-network AndroidWifi open >/dev/null 2>&1 || true
    within 25 wifi_up
}
# Strict mode off, and the network validated without it: where each round starts.
footing() {
    ad shell "$PLAIN"
    # The modem's network can come after mobile data was turned off (run 51318186767, Android 15).
    ! up MOBILE || { event note "mobile data turned off again"; ad shell svc data disable; }
    within 90 validated && return 0
    event note "Wi-Fi turned off and on before the round"
    wifi_off_on && within 60 validated
}
# Lookups until one resolves and Android has validated the network, for up to $2 seconds.
watch() {
    local until=$((SECONDS + $2)) ok=""
    while :; do
        if name "$1"; then ok=1; fi
        [ -z "$ok" ] || ! validated || break
        [ "$SECONDS" -lt "$until" ] || break
        sleep 3
    done
    [ -n "$ok" ]
}
keep_state() {
    local said
    said=$(now_state)
    NETWORK=${said#network=} NETWORK=${NETWORK%%$'\t'*}
    event state "$1" "$said"
    mv "$OUT/account.txt" "$ROUND_OUT/$1-connectivity.txt"
    ad shell dumpsys dnsresolver 2>/dev/null | tr -d '\r' | gzip -9 >"$ROUND_OUT/$1-dnsresolver.txt.gz" || true
}

round() {
    local kind=$1 seconds=$WATCH
    event begin "$kind"
    footing || { event not-made "the network was not validated with strict mode off"; return 0; }
    if [ "$kind" = answered ]; then provider answer; else provider refuse; fi
    step on "$STRICT"
    if [ "$kind" = answered ]; then
        watch before 60 && validated || { event not-made "Android did not validate the network by a provider that answers"; return 0; }
        keep_state before
    else
        name before || true
        keep_state before
        # From here to strict mode's return nothing may wait: Android tries again twice as long after its last refusal.
        within 90 refused || { event not-made "Android never waited $WAITED s between two refused tests"; return 0; }
        provider answer
    fi
    if [ "$kind" = untouched ]; then
        step answers
    else
        step off "$PLAIN"
        sleep "$OFF"
        step on-again "$STRICT"
    fi
    [ "$kind" != toggled-long ] || seconds=$LONG
    watch watch "$seconds" || true
    keep_state watched
    step watched
    case $kind in
        toggled-off)
            step ending-off "$PLAIN"
            within 150 validated || event note "Android did not validate the network with strict mode off"
            step strict-again "$STRICT"
            event ending off
            watch after "$WATCH" || true
            keep_state after
            ;;
        toggled-* | async)
            wifi_off_on || event note "Wi-Fi did not come back"
            event ending wifi
            watch after "$WATCH" || true
            keep_state after
            ;;
    esac
    event end
}

# The lab's test CA among the system's certificates, where Android's resolver reads them: in netd's own mounts.
certificates() {
    local hash folder folders=/system/etc/security/cacerts
    hash=$(openssl x509 -subject_hash_old -noout -in "$ROOT/scripts/dnslab/certs/ca.pem")
    sdk_below 34 || folders="$folders /apex/com.android.conscrypt/cacerts"
    ad push "$ROOT/scripts/dnslab/certs/ca.pem" "/data/local/tmp/$hash.0" >/dev/null || return 1
    ad shell "rm -rf /data/local/tmp/lab-cacerts && mkdir /data/local/tmp/lab-cacerts && cp /system/etc/security/cacerts/* /data/local/tmp/lab-cacerts/ && mv /data/local/tmp/$hash.0 /data/local/tmp/lab-cacerts/" || return 1
    for folder in $folders; do
        ad shell "ns=; command -v nsenter >/dev/null && ns=\"nsenter --mount=/proc/\$(pidof netd)/ns/mnt --\"
            \$ns mount -t tmpfs tmpfs $folder && \$ns cp /data/local/tmp/lab-cacerts/* $folder/ && \$ns chmod 644 $folder/* &&
            { \$ns chcon u:object_r:system_file:s0 $folder/* 2>/dev/null; \$ns ls $folder/$hash.0; }" >/dev/null || return 1
    done
}

ROUND=0 NETWORK=none
SDK_INT=$(prop ro.build.version.sdk)
if [ "${GITHUB_ACTIONS:-}" = true ]; then
    # On CI, the image is the one pinned for its version, as scripts/emulator-shard.sh requires of the shards.
    mark=${PIN_MARK:-${RUNNER_TEMP:-/tmp}/emulator-image-pinned}
    [ -s "$mark" ] || die "the AVD was not set on the pinned image (scripts/emulator-image.sh pin's lines above)"
    expected=$(EMULATOR_IMAGES="$IMAGES" "$ROOT/scripts/emulator-image.sh" fingerprint "$SDK_INT")
    [ "$(prop ro.build.fingerprint)" = "$expected" ] || die "the emulator booted $(prop ro.build.fingerprint), not the pinned $expected"
fi
[ -z "$(ad shell pm list packages | tr -d '\r' | grep -F org.visadahyu)" ] || die "an app of this project's is on the emulator"
adb_as_root || die "adb could not run as root: ${ADB_ROOT_SAID:-adb root said nothing}"
certificates || die "the lab's test CA could not be put among the system's certificates"

if [ -z "$KINDS" ]; then
    KINDS="answered toggled-off untouched toggled-wifi toggled-off toggled-wifi answered toggled-off untouched toggled-wifi toggled-off toggled-wifi answered untouched toggled-long"
    # From Android 15 the monitor has another way to look the provider up, off unless this flag says otherwise.
    [ "$SDK_INT" -lt 35 ] || KINDS="$KINDS async async"
fi
stack=""
for package in com.google.android.networkstack com.android.networkstack; do
    stack="$stack$(ad shell dumpsys package "$package" 2>/dev/null | tr -d '\r' | sed -n "s/^ *versionName=/$package /p" | sort -u | paste -sd ' ') " || true
done
flag() { ad shell device_config get connectivity networkmonitor_async_privdns_resolution | tr -d '\r'; }
{
    echo "android $(prop ro.build.version.release)"
    echo "sdk $SDK_INT"
    echo "fingerprint $(prop ro.build.fingerprint)"
    echo "network-stack $stack"
    echo "async $(flag)"
    echo "kinds $KINDS"
    echo "watch $WATCH s, long $LONG s, off $OFF s, after a wait of $WAITED s"
    [ -z "${GITHUB_RUN_ID:-}" ] || echo "github-run $GITHUB_RUN_ID ${GITHUB_SHA:-}"
} >"$OUT/run.txt"

# Android's log from here on: its network monitor, its connectivity service and its resolver, and the rounds' marks.
adb logcat -b main,system -v epoch -T 1 </dev/null 2>/dev/null > >(grep --line-buffered -E 'private-dns-lab|NetworkMonitor/|DnsManager|ConnectivityService|resolv *:|netd *:' >"$OUT/logcat.txt") &
LOGCAT=$!
ad shell svc data disable
ad shell settings put global private_dns_mode off
ad shell settings put global private_dns_specifier "$PROVIDER"
one_network() { ! up MOBILE && up WIFI && validated; }
within 60 one_network || { wifi_off_on && within 60 one_network; } || die "the emulator's Wi-Fi is not its one validated network ($(networks))"
got=$(ad shell "ping -c 1 -W 1 $PROVIDER 2>&1" | tr -d '\r' | head -1) || true
[[ $got == *"($ADDRESS)"* ]] || die "the emulator does not know the provider's name by its own network: $got (started with -dns-server $ADDRESS?)"

for kind in $KINDS; do
    [ "$SECONDS" -lt "$UNTIL" ] || { echo "no round is begun after $ROUND: the run's time is over" | tee -a "$OUT/run.log"; break; }
    if [ "$kind" = async ] && [ "$(flag)" != 1 ]; then
        ad shell device_config put connectivity networkmonitor_async_privdns_resolution 1
        # A monitor reads the flag when its network comes.
        wifi_off_on || true
    fi
    ROUND=$((ROUND + 1)) began=$SECONDS
    ROUND_OUT=$(printf '%s/round-%02d-%s' "$OUT" "$ROUND" "$kind")
    mkdir "$ROUND_OUT"
    round "$kind"
    echo "round $ROUND, $kind: $((SECONDS - began)) s" | tee -a "$OUT/run.log"
done
sleep 1
cp "$HOST/provider.log" "$OUT/provider.log"
status=0
python3 -I "$HERE/read.py" run "$OUT" || status=$?
exit "$status"

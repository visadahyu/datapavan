#!/usr/bin/env bash
# BH10, unit 3, on a screen (ADR 0050, decision 4 and its amendment of 2026-12-23): what Datapavan Advanced's "Now" and an
# app's history say of how the app came. On an emulator only, after run.sh on the same boot, whose system fixture installs
# the lab's app here; the fixtures and Advanced's debug build are built first.
#
#   lab/install-sources/now.sh --serial emulator-NNNN --out DIR
#
# Three cases (check.py's NOW says what each must show, on every version), each read from the row in "Now" and from the
# history that a tap on it opens:
#   adb      the lab's app as version 3, installed over adb: the control, of which neither says anything
#   system   the same APK, installed by the system fixture: both say that the phone's own software installed it, from
#            Android 11 on. Android 10 names no app that ran an install, so there neither does
#   shell    Android's own shell, an app that came with the phone: its history alone says so
#
# The lab's app sends ten datagrams of 200 bytes to a port of this computer where nothing listens, and the shell asks the
# checks' test server for a page, so that each has a row. DIR/now.txt names the run; for each case it holds now-CASE.txt
# (what ran, and what now-screen.py read of the row), row-CASE.xml and history-CASE.xml (the screens' dumps) and a picture of
# each. check.py --now DIR judges them; this script judges nothing itself.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
P=org.visadahyu.lab.installsource
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
HOST=10.0.2.2

SERIAL="" OUT=""
while [ $# -gt 0 ]; do
    case $1 in
        --serial) SERIAL=${2:-}; shift 2 ;;
        --out) OUT=${2:-}; shift 2 ;;
        *) SERIAL="" && break ;;
    esac
done
[ -n "$SERIAL" ] && [ -n "$OUT" ] || { sed -n '6p' "${BASH_SOURCE[0]}" | sed 's/^# *//' >&2; exit 2; }
[ ! -e "$OUT/now.txt" ] || { echo "$OUT already holds a run" >&2; exit 2; }
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd)"
export ANDROID_SERIAL=$SERIAL
# Where run.sh keeps its own dumps: the framework started again under it, and /sdcard with it.
export DATAPAVAN_UI_DUMP=/data/local/tmp/install-sources/now-ui.xml
export EVIDENCE_DIR=${EVIDENCE_DIR:-$OUT/evidence}
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
# shellcheck source=scripts/host-ports.sh
. "$ROOT/scripts/host-ports.sh"

is_emulator || { echo "now.sh runs on an emulator only: it installs apps and lets one be the VPN" >&2; exit 2; }
SERVER=""
cleanup() {
    adb shell am force-stop "$PKG" </dev/null >/dev/null 2>&1 || true
    adb uninstall "$P.app" </dev/null >/dev/null 2>&1 || true
    adb shell svc power stayon false </dev/null >/dev/null 2>&1 || true
    [ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true
}
check_evidence_on cleanup
fail() {
    check_failed "$*"
    echo "NOW CHECK FAILED: $*" >&2
    exit 1
}
# run.sh's last case takes the shell's own package away and puts it back.
installed "$P.system" && installed "$P.reader" && installed com.android.shell ||
    fail "the system fixture, the reader or the shell's own package is not on the emulator: run.sh first, on this boot"
host_server || exit 1
# The APKs below are named from the repository's root.
cd "$ROOT"

# The shell asks the test server for a page.
shell_asks() {
    local answer
    answer=$(timeout 15 adb shell "printf 'GET /ping HTTP/1.0\r\n\r\n' | nc -w 5 $HOST $PORT" </dev/null | tr -d '\r') || true
    grep -q '^pong$' <<<"$answer"
}
vpn_up() {
    local uid
    uid=$(adb shell cmd package list packages -U "$PKG" </dev/null | tr -d '\r' | sed -n "s/^package:$PKG uid:\([0-9]*\)$/\1/p")
    vpn_owned_by "$uid" "$(adb shell dumpsys connectivity </dev/null | tr -d '\r' | grep -E 'ni\{(VPN |\[type: VPN)' || true)"
}
# A line of the fixtures' own for the case $1 that holds $2.
fixture_said() { grep -F "act $1 " <<<"$(tag_log InstallSource)" | grep -F "$2" >/dev/null; }

echo "== \"Now\" on how an app came, on Android $(adb shell getprop ro.build.version.release </dev/null | tr -d '\r')"
{
    echo "sdk $(adb shell getprop ro.build.version.sdk </dev/null | tr -d '\r')"
    echo "android $(adb shell getprop ro.build.version.release </dev/null | tr -d '\r')"
    echo "fingerprint $(adb shell getprop ro.build.fingerprint </dev/null | tr -d '\r')"
    echo "commit ${GITHUB_SHA:-$(git -C "$ROOT" rev-parse HEAD)}"
    echo "date $(date -u +%Y-%m-%d)"
    [ -z "${GITHUB_RUN_ID:-}" ] || echo "github-run $GITHUB_RUN_ID"
    sha256sum android/app/build-advanced/outputs/apk/debug/app-debug.apk build/install-sources/app-3.apk | sed 's/^/apk /'
} >"$OUT/now.txt"

run_mark=$(log_mark)
adb shell mkdir -p /data/local/tmp/install-sources </dev/null
adb install -r android/app/build-advanced/outputs/apk/debug/app-debug.apk </dev/null >/dev/null
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
profile_off "$PKG"
adb shell appops set "$PKG" GET_USAGE_STATS allow </dev/null
adb shell svc power stayon true </dev/null
adb shell input keyevent KEYCODE_WAKEUP </dev/null
adb shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
within 60 shell_asks || fail "no answer from the test server before the tunnel: the emulator has no network"
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 30 vpn_up || fail "the network part's tunnel did not come up"
echo "ok: the tunnel is up"

# The lab's app sends its datagrams, for the case $1. The kernel can refuse the first of an app's process that just started,
# before Android has its network rules (Android 10, CI run 50523083300), so it is started up to three times.
talks() {
    local _
    for _ in 1 2 3; do
        clear_log
        start_w -f 0x10008000 -n "$P.app/$P.InstallSourceTalk" --es case "$1" --es to "$HOST" --ei count 10 >/dev/null
        within 30 fixture_said "$1" " talk answer=" || true
        ! fixture_said "$1" " talk answer=sent " || break
    done
    tag_log InstallSource | grep -F "act $1 talk " | tail -1 | sed "s/^act $1 /log 1 /" >>"$FILE" || true
}

# The row in "Now" of the package $2, for the case $1, and the history its tap opens. Read as the other checks read it, then
# opened once more with debug builds' switch for pictures, from which the tap goes on to the history.
screens() {
    network_now "$PKG" "$2" "$OUT/row-$1.xml" | grep -v '^texts ' | sed 's/^/now /' >>"$FILE" || true
    adb shell am start -n "$PKG/$NETWORK_SCREEN" --activity-clear-top --ez now true --es now_package "$2" \
        --ez screenshots_for_tests true </dev/null >/dev/null
    if within 20 screen_has_holding "$2"; then
        adb exec-out screencap -p </dev/null >"$OUT/row-$1.png" 2>/dev/null || true
        tap_holding "$2" || echo "  $1: no row to tap" >&2
        if within 20 screen_has "History of"; then
            adb exec-out cat "$DUMP" </dev/null >"$OUT/history-$1.xml"
            adb exec-out screencap -p </dev/null >"$OUT/history-$1.png" 2>/dev/null || true
        fi
    fi
    echo end >>"$FILE"
}
# How Android says the lab's app came, by the lab's reader, as run.sh's rows have it.
record() {
    adb shell am broadcast -f 0x20 -n "$P.reader/$P.InstallSourceReader" --es what app </dev/null | tr -d '\r' |
        sed -n '/data="/,$p' | sed 's/^.*data="//; s/"$//' | grep . | sed 's/^/reader /' >>"$FILE" || true
}

echo "== adb: the lab's app over adb, the control"
FILE=$OUT/now-adb.txt
: >"$FILE"
adb uninstall "$P.app" </dev/null >/dev/null 2>&1 || true
adb install -r build/install-sources/app-3.apk </dev/null >/dev/null
install_told
record
talks adb
screens adb "$P.app"

echo "== system: the same APK, by an app of the phone's own software"
FILE=$OUT/now-system.txt
: >"$FILE"
adb uninstall "$P.app" </dev/null >/dev/null
clear_log
adb shell am start -f 0x10008000 -n "$P.system/$P.InstallSourceAct" --es case system --es act session --ei version 3 \
    --ei reason 3 --ei source 0 </dev/null >/dev/null
within 90 fixture_said system " result answer=installed" || fail "the system fixture did not install the lab's app: $(tag_log InstallSource | tr '\n' ';')"
install_told
record
talks system
screens system "$P.app"

echo "== shell: an app that came with the phone"
FILE=$OUT/now-shell.txt
: >"$FILE"
within 60 shell_asks || echo "  the shell got no answer through the tunnel" >&2
screens shell com.android.shell

no_crash_since "$run_mark" || fail "$(crash_said $? now.sh "$PKG")"
python3 -I "$HERE/check.py" --now "$OUT" || fail "\"Now\" or a history does not say how an app came as ADR 0050 has it: the lines above"

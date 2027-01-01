#!/usr/bin/env bash
# W7's second emulator check (part 2, ADR 0035): the way in a user has, against the lab's two peers of the Linux
# kernel's WireGuard (Compose project datapavan-wglab, as scripts/verify-wireguard.sh has them). A configuration is
# imported through Android's own documents screen and another from a picture of its QR code through the photo
# picker, each confirmed on the network screen, which proposes the app the first names; the workload app goes through
# the first, is moved to the second through "Each app's way" and back, and reaches each peer from that
# configuration's address. The first confirmation survives the screen made anew for a rotation, a dark-mode switch
# and a larger font, with the name typed into it. The network process is killed and started again: the tunnels come back
# from the store. The workload app is installed again, so that it has a new UID, and still goes through its
# configuration, never directly. No file of the network part's holds a key or a configuration's text in plain form,
# which a search that finds the store's own word proves it can see. The camera path: the phone's own camera takes a
# photo for the network part with the virtual scene's wall showing the second configuration's QR code, which the network
# part reads in the decoder's isolated process; the scene's picture is small and seen at an angle, so either the
# confirmation shows, and is cancelled, or the network part says it found no code; the photo is deleted either way and
# leaves no copy in MediaStore. Where the emulator has no camera, the cancel path alone is checked, and the run says so.
# ADR 0047's profile, turned on through the debug builds' dump, puts the configurations under key B: the network part
# started again on a locked phone holds the app and asks for the unlock in one notification, and the tunnel comes back
# at the unlock. A configuration removed with its apps waiting holds the app: nothing of it leaves directly. Then the
# measure ADR 0035 asks of setUnlockedDeviceRequired: a key that needs an unlocked phone does not open while the phone
# is locked, the network part's own key does, and the time each takes. With the package receiver off, the app installed
# again is asked of the network part at its first packet and goes through its configuration. Last, key A deleted: the
# network part holds every app with one notification until the user lets them go on its screen. At the end the three ways in once more, with "Keep
# nothing on this phone" on (step 9).
#
# Skipped, with a line that says so, only where no lab peer can start (no Docker, Docker not answering, or no
# wireguard module), as verify-wireguard.sh is, and failed then too with WGLAB_REQUIRED=1, which CI sets (W7, part
# 3a).
#
#   scripts/verify-wireguard-import.sh [path/to/Datapavan-Advanced-debug.apk]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
PKG=org.visadahyu.datapavan.advanced
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
WORKLOAD=org.visadahyu.datapavan.workload
CAMERA_SHUTTER=com.android.camera2:id/shutter_button
CAMERA_DONE=com.android.camera2:id/done_button
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

is_emulator || { echo "verify-wireguard-import.sh runs on an emulator only" >&2; exit 2; }
HOST=10.0.2.2
# shellcheck source=scripts/host-ports.sh
. "$ROOT/scripts/host-ports.sh"
PEER_DIR="$ROOT/spikes/wireguard-core/peer"
compose=(docker compose -f "$PEER_DIR/compose.yaml" -f "$PEER_DIR/compose.publish.yaml")
WORK="$(mktemp -d)"
# The dumps of tap_tag's searches that found nothing, which a failure keeps (adb-ui.sh's keep_evidence).
CHECK_DUMPS=$WORK/dumps
mkdir "$CHECK_DUMPS"
SERVER=""
PIN=""

cleanup() {
    local status=$?
    [ -z "$PIN" ] || adb shell locksettings clear --old "$PIN" >/dev/null 2>&1 || true
    adb shell "rm -f /sdcard/Download/wg-import-one.conf /sdcard/Pictures/wg-import-two-*.png" >/dev/null 2>&1 || true
    adb shell "content delete --uri content://media/external/file --where \"_display_name LIKE 'wg-import-%'\"" >/dev/null 2>&1 || true
    adb emu virtualscene-image wall >/dev/null 2>&1 || true
    # The network part's data goes with the run: a route left waiting for a removed configuration would hold the
    # workload app, which the checks after this one install again, as it holds any app the user left so.
    adb shell pm clear "$PKG" >/dev/null 2>&1 || true
    adb uninstall "$WORKLOAD" >/dev/null 2>&1 || true
    [ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true
    # The peers' logs, which CI keeps when a check fails (W7, part 3a).
    if [ "$status" != 0 ]; then
        mkdir -p "$ROOT/build/wglab"
        "${compose[@]}" logs --no-color --timestamps >"$ROOT/build/wglab/peers-$(basename "$0" .sh).log" 2>&1 || true
    fi
    "${compose[@]}" stop >/dev/null 2>&1 || true
    rm -rf "$WORK"
}
check_evidence_on cleanup

dump() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" | tr -d '\r'; }
workload_log() { tag_log DatapavanWorkload; }
device() {
    local seconds=$1
    shift
    timeout "$seconds" adb shell "$@" 2>&1 | tr -d '\r' || true
}
in_peer() { local service=$1; shift; "${compose[@]}" exec -T "$service" "$@"; }
seen() { in_peer "$1" cat /run/wglab/seen 2>/dev/null || true; }
state_of() { sed -n "s/^ *tunnel $1 //p" <<<"$(dump)"; }
store_line() { grep -E "^ *tunnel-(slot|waiting) $1 " <<<"$(dump tunnel-store)" | sed 's/^ *//' || true; }
flows_of() {
    local count
    count=$(awk -v uid="$1" -v route="$2" '$1 == "flow-route" && $2 == uid && $3 == route { print $4 }' <<<"$(dump)")
    echo "${count:-0}"
}
# What the screen shows, the isolates around names and addresses dropped; nothing after a dump that wrote nothing, which
# the caller's own fail then names.
screen_text() { dump_screen >/dev/null 2>&1 || true; adb shell cat "$DUMP" 2>/dev/null | LC_ALL=C sed 's/\xe2\x81[\xa6-\xa9]//g' || true; }
fail() {
    check_failed "$*"
    echo "WIREGUARD IMPORT CHECK FAILED: $*" >&2
    echo "The last tap: ${LAST_TAP:-none}; the screen's navigation: $(adb shell cmd overlay list 2>/dev/null | tr -d '\r' | grep -o '\[x\] [^ ]*navbar[^ ]*' | head -1)" >&2
    echo "the network part's store, tunnels and flows' routes:" >&2
    grep -E '^ *(tunnel|flow-route)' <<<"$(dump tunnel-store)" >&2 || true
    echo "On screen:" >&2
    screen_text | grep -o 'text="[^"]\+"' | head -30 >&2 || true
    workload_log | tail -10 >&2 || true
    echo "The peers' clients (keys cut short):" >&2
    for service in peer peer2; do
        in_peer "$service" wg show wg0 dump 2>/dev/null | tail -n +2 | awk -v s="$service" '{print s, substr($1, 1, 8), $3, $4, $5, $6, $7}' >&2 || true
    done
    adb logcat -d -b crash 2>/dev/null | tail -30 >&2 || true
    exit 1
}
vpn_up() { vpn_is_up "$PKG"; }
workload() {
    clear_log
    start_w -n "$WORKLOAD/.WorkActivity" "$@" >/dev/null
    for _ in $(seq 1 30); do
        grep -qx done <<<"$(workload_log)" && return 0
        sleep 1
    done
}
network_screen() {
    adb shell input keyevent KEYCODE_WAKEUP
    start_w -n "$PKG/$NETWORK_SCREEN" --activity-clear-top >/dev/null
    sleep 1
    scroll_to_top
}
# Scrolls the network screen down until the element whose resource-id is $1 shows, and taps it. scripts/tap-tag-test.sh
# holds it to what follows, on a made-up list.
# - It goes by drag_up's half screens, which do not fling, never by swipe_up, whose flings went past the first
#   configuration's Remove, drawn on the screen, to the list's foot (CI run 51278494701, Android 15: one of the two Remove
#   buttons was seen just above the list's top, and none of the 30 dumps held the first's), as in scroll_to and
#   verify-chain.sh's tap_tag before. At most 40, as scroll_to's: part 3a's blocking section put the tunnels' buttons
#   past ten.
# - No step is made on a dump that was not written: what that screen held is not known.
# - An element in the screen's lowest eighth is moved up first, once, as tap_text does: CI's emulator has Android's
#   gesture bar at the bottom edge, which takes a tap there, where the local AVD has none (W7, part 3a: the check's first
#   runs on CI failed at a way to choose and, on an emulator like CI's, at the button that lets the apps go).
# - One that lies wholly below the list's edge is in the dump with empty bounds, "0 0 0 0" (CI run 50988501718, Android
#   10: the button under the one the screen ended on): it is scrolled to, never taken for tapped.
# - The search ends where two half screens in a row changed nothing: the list's foot.
# The tap is kept in $LAST_TAP for the failure's account; a search that found nothing says so on stderr, and its dumps
# stay in $CHECK_DUMPS as tap-SEARCH-TAG.STEP.xml.
LAST_TAP=""
SEARCHES=0
tap_tag() {
    local bounds height step screen last="" same=0 raised="" read=0 kept
    SEARCHES=$((SEARCHES + 1))
    kept="tap-$SEARCHES-$1"
    height=$(adb shell wm size | tr -d '\r' | sed -n 's/.*x\([0-9]*\)$/\1/p' | tail -1)
    for step in $(seq 1 40); do
        if ! dump_screen || ! screen=$(adb shell cat "$DUMP" 2>/dev/null) || [ -z "$screen" ]; then
            sleep 1
            continue
        fi
        read=$((read + 1))
        printf '%s\n' "$screen" >"$CHECK_DUMPS/$kept.$step.xml"
        if grep -qF "resource-id=\"$1\"" <<<"$screen"; then
            bounds=$(id_bounds "$1")
            if [ -z "$raised" ] && [ -n "$bounds" ] && [ "$(cut -d' ' -f4 <<<"$bounds")" -gt $((height * 7 / 8)) ]; then
                raised=1
                drag_up
                continue
            fi
            LAST_TAP="$1 at $bounds on a screen $height high"
            if tap_dumped_id "$1"; then
                rm -f "${CHECK_DUMPS:?}/$kept".*.xml
                return 0
            fi
        fi
        if [ "$screen" = "$last" ]; then same=$((same + 1)); else same=0; fi
        [ "$same" -lt 2 ] || break
        last=$screen
        drag_up
    done
    echo "tap_tag: no $1 to tap in $read dumps, from where the search began down$([ "$same" -lt 2 ] || echo " to the list's foot")" >&2
    return 1
}
# The bounds of the element whose resource-id is $1 in the last dump, as "left top right bottom".
id_bounds() {
    adb shell cat "$DUMP" | grep -o "resource-id=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o 'bounds="[^"]*"' |
        grep -o '[0-9]\+' | tr '\n' ' ' | sed 's/ $//'
}
# Taps the first element whose content description starts with $1.
tap_desc_prefix() {
    local bounds
    dump_screen || return 1
    bounds=$(adb shell cat "$DUMP" | grep -o "content-desc=\"$1[^\"]*\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ')
    [ -n "$bounds" ] || return 1
    set -- $bounds
    adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}
# Whether the element whose resource-id is $1 is ticked.
ticked() { grep -o "<node[^>]*resource-id=\"$1\"[^>]*>" <<<"$(screen_text)" | grep_whole -q 'checked="true"'; }
config() {
    # $1 key, $2 IPv4, $3 IPv6, $4 port on this computer, $5 the peer's public key, $6 more [Interface] lines
    printf '[Interface]\nPrivateKey = %s\nAddress = %s/32, %s/128\nDNS = 10.77.0.1\n%s\n[Peer]\nPublicKey = %s\nAllowedIPs = 0.0.0.0/0, ::/0\nEndpoint = %s:%s\n' \
        "$1" "$2" "$3" "${6:-}" "$5" "$HOST" "$4"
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
sentinel_since() { tail -n +$((SENTINEL_MARK + 1)) "$WORK/sentinel.log"; }
# Whether the store's line for slot $1 matches the pattern $2; whether the engine's state of tunnel $1 has $3 at field $2.
store_has() { grep -qE "$2" <<<"$(store_line "$1")"; }
state_field() { [ "$(awk -v f="$2" '{print $f}' <<<"$(state_of "$1")")" = "$3" ]; }
capture_left() { adb shell run-as "$PKG" ls cache/qr-capture 2>/dev/null | tr -d '\r' || true; }
no_capture() { [ -z "$(capture_left)" ]; }
confirmation_or_refusal() { screen_has "No QR code could be read" || has_id tunnel-confirm; }
images() { adb shell content query --uri content://media/external/images/media --projection _id 2>/dev/null | tr -d '\r' | grep -c '^Row' || true; }
# The confirmation's Save, once its screen shows.
# The confirmation's last button, Cancel, once on screen: Save, above it, is then clear of the navigation bar, under
# which an element at the screen's bottom edge lies, and which takes a tap there.
confirmation_end() {
    for _ in $(seq 1 15); do has_id tunnel-cancel && return 0; swipe_up; done
    return 1
}
save_confirmation() {
    within 20 has_id tunnel-confirm || fail "the confirmation did not show"
    confirmation_end && has_id tunnel-save || fail "the confirmation has no Save"
    tap_dumped_id tunnel-save
    within 10 gone_id tunnel-confirm || fail "the confirmation stayed after Save"
}

why_not=""
if ! command -v docker >/dev/null 2>&1; then
    why_not="no Docker"
elif ! docker info >/dev/null 2>&1; then
    why_not="Docker does not answer"
elif [ ! -d /sys/module/wireguard ]; then
    why_not="the wireguard module is not loaded"
fi
if [ -n "$why_not" ]; then
    # On CI the switch is on (WGLAB_REQUIRED=1, W7's part 3a): there a skip would pass without checking, so it fails.
    if [ "${WGLAB_REQUIRED:-}" = 1 ]; then
        echo "WIREGUARD CHECK FAILED: WGLAB_REQUIRED=1, and no WireGuard lab peer can start here ($why_not; Linux $(uname -r))" >&2
        exit 1
    fi
    echo "SKIPPED verify-wireguard-import.sh: no WireGuard lab peer can start here ($why_not); nothing of W7's import was checked on the emulator"
    [ -z "${GITHUB_ACTIONS:-}" ] || echo "::notice title=W7's import check skipped::$why_not: nothing of W7's import was checked on the emulator"
    exit 0
fi
# The QR code's picture is drawn with the ZXing jar the app is built with, from Gradle's cache, checked against the
# verification metadata's SHA-256: nothing is downloaded for it.
zxing_sum=$(grep -A2 '<artifact name="core-3.5.4.jar">' "$ROOT/android/gradle/verification-metadata.xml" | sed -n 's/.*sha256 value="\([0-9a-f]*\)".*/\1/p')
ZXING=""
for jar in $(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/com.google.zxing/core/3.5.4" -name core-3.5.4.jar 2>/dev/null); do
    [ "$(sha256sum "$jar" | cut -d' ' -f1)" = "$zxing_sum" ] && ZXING=$jar
done
[ -n "$ZXING" ] || { echo "WIREGUARD IMPORT CHECK FAILED: ZXing's jar is not in Gradle's cache with its recorded hash; build the app first" >&2; exit 1; }

export WGLAB_PORT WGLAB_PORT2
WGLAB_PORT=$(free_udp 51820)
WGLAB_PORT2=$(free_udp $((WGLAB_PORT + 1)))
settings=$("$ROOT/scripts/wglab.sh" --peers 2>"$WORK/peers.err") ||
    { cat "$WORK/peers.err" >&2; echo "WIREGUARD IMPORT CHECK FAILED: the lab's peers did not start" >&2; exit 1; }
while IFS= read -r line; do
    [[ $line == WGLAB_*=* ]] && export "${line%%=*}=${line#*=}"
done <<<"$settings"
echo "ok: the lab's two kernel WireGuard peers answer on this computer's loopback, ports $WGLAB_PORT and $WGLAB_PORT2"

host_server --sentinel "$WORK/sentinel.log" || exit 1
"$ROOT/scripts/workload-app/build.sh" >/dev/null
# The device's time before the install: the log's scan below starts from it, and a crash of the app from here on fails
# the check.
run_mark=$(log_mark)
adb install -r "$APK" >/dev/null
clear_data "$PKG" || fail "the data of $PKG was not cleared"
adb uninstall "$WORKLOAD" >/dev/null 2>&1 || true
adb install "$ROOT/build/workload-app/workload-app.apk" >/dev/null
WORKLOAD_UID=$(adb shell cmd package list packages -U "$WORKLOAD" | tr -d '\r' | sed -n "s/^package:$WORKLOAD uid:\([0-9]*\)$/\1/p")
[ -n "$WORKLOAD_UID" ] || fail "the workload app did not install"
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
# ADR 0047's switch as a user who answered "No" has it (W9, part 1; adb-ui.sh's profile_off).
profile_off "$PKG"
[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
adb shell cmd locale set-app-locales "$PKG" --locales en >/dev/null 2>&1 || true
adb shell am force-stop "$PKG"
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 20 vpn_up || fail "the network part's tunnel did not come up: $VPN_READ"
routes_settled "$PKG" || fail "the tunnel's routes were not made whole"

# 1. A file, through Android's documents screen: the confirmation says what it does and proposes the app it names.
config "$WGLAB_PLAIN" 10.77.0.2 fd77::2 "$WGLAB_PORT" "$WGLAB_PEER_PUBLIC" "IncludedApplications = $WORKLOAD" >"$WORK/wg-import-one.conf"
adb push "$WORK/wg-import-one.conf" /sdcard/Download/wg-import-one.conf >/dev/null
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/wg-import-one.conf >/dev/null
rm -f "$WORK/wg-import-one.conf"
network_screen
# Another app's screen, as Android's picker is one, has come over the network screen.
picker_came() { case $(resumed_and_focused | sed -n 1p) in "" | none | "$PKG/"*) return 1 ;; esac; }
# Opens Android's picker by the button $1. The sections above it grow while the screen reads the phone, so that the button can move from under
# the tap: on Android 12 it stood 180 pixels lower a moment later, and nothing opened (CI run 52238563087). Where the network screen still
# stands, the button is looked for and tapped again, three times at most.
opens_picker() {
    local _
    for _ in 1 2 3; do
        tap_tag "$1" || return 1
        if within 8 picker_came; then return 0; fi
        echo "  note: the tap on $1 opened nothing: the button is looked for again" >&2
    done
    return 1
}
opens_picker tunnel-add-file || fail "the network screen has no way to add a file, or its button opened nothing in three taps"
# Android 11's documents screen opens on Recent, which lists no file that adb put in Download, "No items" with the
# file there and scanned (seen on dp-api30, 2026-12-09; Android 10's, 15's and 17's Recent list it): there the file is
# reached as a user reaches one that Recent does not list, from the roots' drawer ("Show roots") and its Downloads.
# And its list of files takes no tap that `input tap` sends: with the file shown in Downloads, such taps on its name,
# its picture or its row picked nothing, while a touch at the same point from the emulator's own touch screen (the
# console's "event mouse" on device 0, which the input dump lists as device 7, where `input tap`'s is -1) picked it
# (seen on dp-api30, 2026-12-09). There the file is touched so, as a finger touches it; the drawer's own items take
# `input tap`.
android_11=""
[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" != 30 ] || android_11=1
# Touches the middle of the element whose text is exactly $1 through the emulator's touch screen, as above.
touch_text() {
    local bounds x y
    dump_screen || return 1
    bounds=$(text_bounds "$1")
    [ -n "$bounds" ] || return 1
    set -- $bounds
    x=$((($1 + $3) / 2))
    y=$((($2 + $4) / 2))
    adb emu event mouse "$x" "$y" 0 1 >/dev/null && adb emu event mouse "$x" "$y" 0 0 >/dev/null
}
# Picks the configuration's file on the documents screen: from where it opened, or from Downloads, as on Android 11 and where the screen opens
# on the folder it was last left in (step 9, after a picture from Pictures).
pick_file() {
    if [ -n "$android_11" ] || ! within 20 screen_has "wg-import-one.conf"; then
        within 20 has_id com.google.android.documentsui:id/dir_list || has_id com.android.documentsui:id/dir_list ||
            fail "the documents screen did not open"
        LAST_TAP="the documents screen's Show roots"
        tap_desc "Show roots" || fail "the documents screen has no drawer of its roots"
        within 10 screen_has "Downloads" || fail "the documents screen's roots have no Downloads"
        LAST_TAP="the documents screen's Downloads"
        tap_text "Downloads" || fail "the documents screen's Downloads could not be opened"
    fi
    within 20 screen_has "wg-import-one.conf" || fail "the documents screen does not show the configuration's file"
    if [ -n "$android_11" ]; then
        LAST_TAP="the configuration's file, touched through the emulator's touch screen"
        touch_text "wg-import-one.conf" || fail "the configuration's file could not be touched"
    else
        tap_text "wg-import-one.conf" || fail "the configuration's file could not be picked"
    fi
}
pick_file
within 20 has_id tunnel-confirm || fail "no confirmation after the file was picked"
shown=$(screen_text)
grep -q "Server: $HOST, port $WGLAB_PORT\." <<<"$shown" || fail "the confirmation does not name the server"
grep -q "10.77.0.2/32, fd77::2/128" <<<"$shown" || fail "the confirmation does not name the addresses"
grep -q 'text="wg-import-one"' <<<"$shown" || fail "the configuration's name is not the file's"
! grep -qF "$WGLAB_PLAIN" <<<"$shown" || fail "the confirmation shows the private key"
for _ in $(seq 1 16); do has_id "tunnel-app-$WORKLOAD" && break; drag_up; done
ticked "tunnel-app-$WORKLOAD" || fail "the app the file names is not proposed"
screen_has "Its way now: Directly" || fail "the proposed app's way now is not shown"
# The confirmation survives the screen made anew (review M1 of the fix round): a name typed into it, then a rotation,
# dark mode and a larger font, each of which makes the network screen anew; the confirmation, the name and the tick
# stay.
scroll_to_top
tap_tag tunnel-name || fail "the confirmation has no name field"
adb shell input keyevent KEYCODE_MOVE_END
adb shell input text "-kept"
# The keyboard goes, Back only while it shows: Back without it cancels the confirmation. A screen made anew gives the
# name its focus, and the keyboard, back; a swipe over it would type.
keyboard_away() {
    grep -q "mInputShown=true" <<<"$(adb shell dumpsys input_method | tr -d '\r')" || return 0
    adb shell input keyevent KEYCODE_BACK
    sleep 1
}
keyboard_away
within 5 screen_has 'wg-import-one-kept' || fail "the name typed into the confirmation does not show"
# The confirmation and its name; with "ticked", the proposed app's tick too, which takes scrolling (half screens that do
# not fling, as tap_tag's), and drag_up's lengths are the portrait screen's, so not in landscape.
recreated() {
    within 20 has_id tunnel-confirm || return 1
    keyboard_away
    screen_has 'wg-import-one-kept' || return 1
    [ "${1:-}" = ticked ] || return 0
    for _ in $(seq 1 16); do has_id "tunnel-app-$WORKLOAD" && break; drag_up; done
    ticked "tunnel-app-$WORKLOAD"
}
rotation=$(adb shell settings get system user_rotation | tr -d '\r')
auto_rotation=$(adb shell settings get system accelerometer_rotation | tr -d '\r')
font=$(adb shell settings get system font_scale | tr -d '\r')
night=$(adb shell cmd uimode night | tr -d '\r' | sed -n 's/^Night mode: //p')
restore_display() {
    adb shell settings put system user_rotation "${rotation/null/0}" >/dev/null 2>&1 || true
    adb shell settings put system accelerometer_rotation "${auto_rotation/null/0}" >/dev/null 2>&1 || true
    adb shell settings put system font_scale "${font/null/1.0}" >/dev/null 2>&1 || true
    adb shell cmd uimode night "${night:-no}" >/dev/null 2>&1 || true
}
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
sleep 2
recreated || { restore_display; fail "the confirmation or its name did not survive a rotation to landscape"; }
adb shell settings put system user_rotation 0
sleep 2
recreated ticked || { restore_display; fail "the confirmation, its name or its tick did not survive a rotation back"; }
adb shell cmd uimode night yes >/dev/null
sleep 2
recreated ticked || { restore_display; fail "the confirmation, its name or its tick did not survive dark mode"; }
adb shell settings put system font_scale 1.3
sleep 2
recreated ticked || { restore_display; fail "the confirmation, its name or its tick did not survive a larger font"; }
restore_display
sleep 2
recreated ticked || fail "the confirmation did not survive the display put back"
echo "ok: the confirmation, the name typed into it and its tick survived a rotation, dark mode and a larger font"
save_confirmation
within 15 store_has 1 "^tunnel-slot 1 default - name known set routes 1$" ||
    fail "the first configuration is not kept and set with its app: $(store_line 1)"
workload --es name lab.test --es tcp 10.77.0.1:80 --es udp 10.77.0.1:7
lines=$(workload_log)
grep -qx "resolved lab.test 10.77.0.1" <<<"$lines" || fail "the lookup did not go to the peer's DNS server"
grep -qx "tcp 10.77.0.1:80 pong" <<<"$lines" || fail "TCP did not reach the peer"
grep -qx "udp 10.77.0.1:7 echo" <<<"$lines" || fail "UDP did not reach the peer"
grep -qE "^http 10\.77\.0\.2 " <<<"$(seen peer)" || fail "the peer saw nothing from the configuration's address 10.77.0.2"
[ "$(flows_of "$WORKLOAD_UID" direct)" = 0 ] || fail "the routed app has flows that went directly"
echo "ok: a file picked on the documents screen, confirmed with the app it named, and that app's traffic through it to the peer"

# 2. A picture of a QR code, through the photo picker (the documents screen where Android has none for the app's
# request), in the decoder's isolated process.
# An MTU of this run's own, which the confirmation shows, tells this run's picture from any other the picker holds.
MTU=$((1300 + RANDOM % 150))
config "$WGLAB_SECOND" 10.77.0.4 fd77::4 "$WGLAB_PORT2" "$WGLAB_PEER2_PUBLIC" "MTU = $MTU" >"$WORK/two.conf"
# A name of this run's own: the picker keeps what it read of a path, also after the file there was replaced.
PICTURE=wg-import-two-$RANDOM.png
java -cp "$ZXING" "$ROOT/scripts/qr-picture/QrPicture.java" "$WORK/two.conf" "$WORK/$PICTURE" 6
rm -f "$WORK/two.conf"
adb push "$WORK/$PICTURE" "/sdcard/Pictures/$PICTURE" >/dev/null
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/$PICTURE" >/dev/null
# The activity manager's lines from here on: the decoder's start below must be this step's, not an older line's.
picker_mark=$(log_mark)
clear_log
network_screen
# No keyboard on the network screen once the confirmation has closed: on Android 11, once a name was typed into it,
# the screen showed the keyboard each time it came to the front, with no field on it (dp-api30, 2026-12-09:
# mShowExplicitlyRequested=true with no served view). The confirmation now asks Android to hide it while the name
# field still has the focus, before it closes (Tunnels.kt, ImportConfirmation); checked on every version, after a
# moment for a keyboard that is still going.
keyboard_shown() { grep -q 'mInputShown=true' <<<"$(adb shell dumpsys input_method </dev/null | tr -d '\r')"; }
if keyboard_shown; then
    sleep 2
    ! keyboard_shown || fail "the network screen shows the keyboard with no field on it, after the confirmation closed"
fi
opens_picker tunnel-add-picture || fail "the network screen has no way to choose a picture, or its button opened nothing in three taps"
# The picker names each picture by when it was taken, which for a pushed file is its time: this run's is the one
# taken at its file's time, whatever else the picker holds. Android 17's picker (com.google.android.photopicker) names
# it to the minute only, "Photo taken on Dec 9, 2026 11:51 AM" (seen on dp-api37-16k, 2026-12-09, the run's picture
# the only one on the grid): there the minute, and a character that is not a digit or a colon after it; the newest such
# picture comes first, and the confirmation's MTU below still tells this run's from another of the same minute.
taken=$(adb shell stat -c %Y "/sdcard/Pictures/$PICTURE" | tr -d '\r')
zone=$(adb shell getprop persist.sys.timezone | tr -d '\r')
if sdk_below 37; then
    at=$(TZ="${zone:-UTC}" date -d "@$taken" +%-I:%M:%S)
    taken_at=$at
else
    at=$(TZ="${zone:-UTC}" date -d "@$taken" +%-I:%M)
    taken_at="$at[^:0-9]"
fi
# Where Android has no photo picker for the app's request, PickVisualMedia opens the documents screen for image/*
# instead (the Android 10 and 11 images, seen on dp-api29 and dp-api30 on 2026-12-09), which names each picture by its
# file: there this run's is picked by its name, $PICTURE, in Pictures, where it was put (documents_pick below). The
# screen that opened says which: the documents screen's package, or the photo picker's, whatever its package.
picker=""
picker_opened() {
    picker=$(window_dump_now | sed -n 's/.*mCurrentFocus=Window{[^ ]* [^ ]* \([^/ }]*\)\/.*/\1/p' | head -1)
    [ -n "$picker" ] && [ "$picker" != "$PKG" ]
}
within 20 picker_opened || fail "the network screen's picture button opened no picker"
# The bounds of the first element whose description starts with $1 in the last dump, as "left top right bottom".
desc_bounds() {
    adb shell cat "$DUMP" | grep -o "content-desc=\"$1[^\"]*\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o 'bounds="[^"]*"' |
        grep -o '[0-9]\+' | tr '\n' ' '
}
# Picks the documents screen's item whose text is exactly $1, or, with $1 empty, whose description starts with $2 (a
# picture in the grid has no text of its own: "<its name>, <size>, <time>"): a tap, and on Android 11 a touch through
# the emulator's touch screen, whose list takes no tap that `input tap` sends (touch_text, step 1).
documents_item() {
    local bounds
    dump_screen || return 1
    if [ -n "$1" ]; then bounds=$(text_bounds "$1"); else bounds=$(desc_bounds "$2"); fi
    [ -n "$bounds" ] || return 1
    set -- $bounds
    if [ -n "$android_11" ]; then
        adb emu event mouse $((($1 + $3) / 2)) $((($2 + $4) / 2)) 0 1 >/dev/null &&
            adb emu event mouse $((($1 + $3) / 2)) $((($2 + $4) / 2)) 0 0 >/dev/null
    else
        adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
    fi
}
documents_listed() { dump_screen && grep -qE 'resource-id="com(\.google)?\.android\.documentsui:id/dir_list"' <<<"$(adb shell cat "$DUMP")"; }
picture_listed() { dump_screen && [ -n "$(desc_bounds "$PICTURE, ")$(text_bounds "$PICTURE")" ]; }
# Android 10's menu item for the phone's storage, either way it stands.
storage_choice() { screen_has "Show internal storage" || screen_has "Hide internal storage"; }
# The picture as a user reaches it on the documents screen: the roots' drawer, the phone's own storage (named as the
# phone is, Settings' device_name), its Pictures, the picture. Android 10's drawer lists that storage only once "Show
# internal storage" in its menu is chosen, and lists no Images either (its picker's roots for image/*: Recent, Downloads
# and Documents; Recent lists no image put there by adb). While that storage shows, each dump written to /sdcard makes
# the screen load it again, and the dumps of a screen loading lose and repeat its folders ("Pictures" in none of three,
# seen on dp-api29, 2026-12-09): the dumps go to /data/local/tmp meanwhile, which adb-ui.sh's DATAPAVAN_UI_DUMP names
# for the real-apps lab, where no app reads them.
documents_pick() {
    local device kept=$DUMP
    DUMP=/data/local/tmp/datapavan-ui.xml
    device=$(adb shell settings get global device_name | tr -d '\r')
    within 20 documents_listed || fail "the documents screen did not show its list for the picture"
    if sdk_below 30; then
        LAST_TAP="the documents screen's More options"
        tap_desc "More options" || fail "the documents screen has no menu"
        within 10 storage_choice || fail "the documents screen's menu has no Show internal storage"
        if screen_has "Show internal storage"; then
            LAST_TAP="the documents screen's Show internal storage"
            tap_text "Show internal storage" || fail "Show internal storage could not be chosen"
        else
            adb shell input keyevent KEYCODE_BACK
        fi
        sleep 1
    fi
    LAST_TAP="the documents screen's Show roots, for the picture"
    tap_desc "Show roots" || fail "the documents screen has no drawer of its roots for the picture"
    within 10 screen_has "$device" || fail "the documents screen's roots do not list the phone's storage, $device"
    LAST_TAP="the documents screen's $device"
    tap_text "$device" || fail "the phone's storage could not be opened on the documents screen"
    within 15 screen_has "Pictures" || fail "the phone's storage on the documents screen shows no Pictures"
    LAST_TAP="the documents screen's Pictures"
    documents_item "Pictures" "" || fail "Pictures could not be opened on the documents screen"
    within 15 picture_listed || fail "the documents screen's Pictures do not show $PICTURE"
    LAST_TAP="$PICTURE on the documents screen"
    documents_item "" "$PICTURE, " || documents_item "$PICTURE" "" || fail "$PICTURE could not be picked on the documents screen"
    DUMP=$kept
}
# Picks this run's picture on the screen that opened.
pick_picture() {
    case $picker in
        *documentsui) documents_pick ;;
        *)
            within 20 tap_desc_prefix "Photo taken on [^\"]*$taken_at" || fail "the photo picker shows no picture taken at $at"
            # Android 17's picker does not hand the picture over at the tap, though the app asks for one alone
            # (PickVisualMedia; the picker's log says selectionLimit=1): the tap selects it ("Selected Photo taken on ...")
            # and shows the selection bar, "1 photos or videos selected" with Preview and Done, and the picture goes to the
            # app at Done (seen on dp-api37-16k, 2026-12-09, the picker left open for 30 s after the tap). There Done is
            # tapped once this run's picture shows as the one selected.
            picture_selected() {
                dump_screen && grep -q "content-desc=\"Selected Photo taken on [^\"]*$taken_at" <<<"$(adb shell cat "$DUMP")"
            }
            if ! sdk_below 37; then
                within 15 picture_selected || fail "Android 17's photo picker does not show the picture taken at $at as selected"
                LAST_TAP="the photo picker's Done"
                tap_text Done || fail "Android 17's photo picker has no Done once the picture was selected"
            fi
            ;;
    esac
}
pick_picture
# Where no confirmation came, the screen's own words say which of the decoder's outcomes it was (QrDecode.Failure, one
# sentence each: no code, not a picture, too large, too long, too slow, the reader stopped); on CI runs 45591465112 and
# 50533802716 it was no code, which ZXing's detector gave for about one clean code in a hundred (the decoder's fix).
within 30 has_id tunnel-confirm ||
    fail "no confirmation after the picture was picked; the screen says: $(screen_text | grep -oE 'text="(No QR code could be read|This is not a picture|This picture is too large|This QR code holds more text|Reading this picture took|Datapavan[^"]*picture reader)[^"]*"' | head -1)"
shown=$(screen_text)
grep -q "10.77.0.4/32, fd77::4/128" <<<"$shown" && grep -q "Server: $HOST, port $WGLAB_PORT2\." <<<"$shown" &&
    grep -q "Largest packet inside it: $MTU bytes\." <<<"$shown" ||
    fail "the picture's configuration is not this run's: the picker gave another picture"
# An isolated UID, as Android 15 writes it: i and its offset, or for the first isolated UID since boot, 99000, ai9000
# (UserHandle.formatUid takes the isolated range from above it), which the decoder takes on a fresh emulator where it is
# the first isolated process (W7, part 3a). Android 17 names the start "for bound-service" where Android 15 says "for
# service", its isolated UID written alike ("Start proc 7554:<package>:qr:<the service's class>/u0ai9000 for
# bound-service", seen on dp-api37-16k, 2026-12-09).
grep -qE "Start proc [0-9]+:$PKG:qr.*/u[0-9]+a?i[0-9]+ for (bound-)?service" <<<"$(adb logcat -d -T "$picker_mark" | tr -d '\r')" ||
    fail "the QR decoder did not run in an isolated process"
save_confirmation
within 15 store_has 2 "^tunnel-slot 2 other - name known set routes 0$" ||
    fail "the second configuration is not kept and set: $(store_line 2)"
echo "ok: a picture of a QR code, read in an isolated process, confirmed and set"

# Each app's way: the workload app moves to the second configuration and back.
# The list and the app's choices stay open across visits of the screen, as the user left them.
route_to() {
    network_screen
    tap_tag "route-choice-$WORKLOAD-$1" && return 0
    network_screen
    if ! tap_tag "route-$WORKLOAD"; then
        network_screen
        tap_tag routes-open || fail "no list of each app's way"
        tap_tag "route-$WORKLOAD" || fail "the workload app is not in the list of ways"
    fi
    tap_tag "route-choice-$WORKLOAD-$1" || fail "no way $1 for the workload app"
}
second_before=$(grep -c "^udp-echo 10.77.0.4 " <<<"$(seen peer2)" || true)
first_before=$(grep -c "^udp-echo 10.77.0.2 " <<<"$(seen peer)" || true)
route_to tunnel-2
within 10 store_has 2 "routes 1$" || fail "the app's way did not move to the second configuration"
# The second tunnel's first handshake starts with this datagram; a lost initiation is sent again after five seconds
# (REKEY_TIMEOUT), past the workload's wait, so the datagram is sent up to three times, and the run says how many.
tries=0
for tries in 1 2 3; do
    workload --es udp 10.77.0.1:7
    grep -qx "udp 10.77.0.1:7 echo" <<<"$(workload_log)" && break
    sleep 3
done
grep -qx "udp 10.77.0.1:7 echo" <<<"$(workload_log)" || fail "UDP did not pass through the second configuration"
[ "$tries" = 1 ] || echo "note: the second configuration's first handshake answered at the workload's try $tries"
[ "$(grep -c "^udp-echo 10.77.0.4 " <<<"$(seen peer2)" || true)" -gt "$second_before" ] || fail "the second peer saw no echo from 10.77.0.4"
[ "$(grep -c "^udp-echo 10.77.0.2 " <<<"$(seen peer)" || true)" = "$first_before" ] || fail "the first peer still saw the app"
route_to tunnel-1
within 10 store_has 1 "routes 1$" || fail "the app's way did not move back to the first configuration"
echo "ok: the app moved to the second configuration under Each app's way, reached the second peer from 10.77.0.4, and moved back"

# Starts the network part again from its screen's debug extra, the check's stand-in for Android's own start of the VPN
# at a boot. Android 10 to 12 let no app start a service while its screen is behind the keyguard ("Not allowed to start
# service ... app is in background", which crashed the network process at step 5b on dp-api29 and dp-api30, 2026-12-09,
# and on CI's Android 12 in run 50013518656, BackgroundServiceStartNotAllowedException); Android's own start needs no such
# call, so there the app is put on the temporary allowlist for the start. Android 14, 15 and 17 started it so.
start_network_part() {
    if sdk_below 33; then adb shell cmd deviceidle tempwhitelist -d 60000 "$PKG" >/dev/null; fi
    start_w -S -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
}

# 3. The network process killed and started again: the tunnels come back from the store, and the app through its own.
end_network_process "$PKG" || fail "the network process could not be ended"
start_network_part
within 20 vpn_up || fail "the network part's tunnel did not come up again: $VPN_READ"
routes_settled "$PKG" || fail "the tunnel's routes were not made whole after the process died"
within 10 store_has 1 " set routes 1$" && within 10 store_has 2 " set " ||
    fail "the configurations did not come back from the store: $(store_line 1); $(store_line 2)"
workload --es tcp 10.77.0.1:80
grep -qx "tcp 10.77.0.1:80 pong" <<<"$(workload_log)" || fail "after the restart the app's TCP did not reach the peer"
echo "ok: the network process killed and started again, the configurations came back from the store and the app went through again"

# 3b. The workload app installed again (review M1 of the fix round): Android gives it a new UID, and the network part,
# which routes by UID, hands the engine its route again when the app comes, so that it goes through its configuration,
# never its other way.
adb uninstall "$WORKLOAD" >/dev/null
adb install "$ROOT/build/workload-app/workload-app.apk" >/dev/null
again=$(adb shell cmd package list packages -U "$WORKLOAD" | tr -d '\r' | sed -n "s/^package:$WORKLOAD uid:\([0-9]*\)$/\1/p")
[ -n "$again" ] || fail "the workload app did not install again"
[ "$again" != "$WORKLOAD_UID" ] || fail "Android gave the workload app its old UID $again again: this step proves nothing"
engine_route() { grep -qE "^ *tunnel-engine-route $1 $2$" <<<"$(dump tunnel-store)"; }
within 10 engine_route "$again" 1 ||
    fail "the engine has no route for the app's new UID $again: $(grep tunnel-engine-route <<<"$(dump tunnel-store)" | tr '\n' ' ')"
! engine_route "$WORKLOAD_UID" 1 || fail "the engine still routes the app's old UID $WORKLOAD_UID"
WORKLOAD_UID=$again
peer_before=$(grep -c "^http 10\.77\.0\.2 " <<<"$(seen peer)" || true)
workload --es tcp 10.77.0.1:80
grep -qx "tcp 10.77.0.1:80 pong" <<<"$(workload_log)" || fail "installed again, the app's TCP did not reach the peer"
[ "$(grep -c "^http 10\.77\.0\.2 " <<<"$(seen peer)" || true)" -gt "$peer_before" ] || fail "installed again, the peer saw nothing from 10.77.0.2"
[ "$(flows_of "$WORKLOAD_UID" direct)" = 0 ] || fail "installed again, the app has flows that went directly"
echo "ok: the workload app installed again had a new UID ($WORKLOAD_UID), which the network part routed at once, and went through its configuration to the peer"

# 3c. The same with the package receiver off (the maintainer's word of 2026-11-20): no hand-over names the new UID,
# and the engine, at the app's first packet, asks the network part where it goes and holds the flow until the network
# part answers its configuration; nothing of it goes on a default way meanwhile.
grep -qE "^ *packages-follow off$" <<<"$(dump packages-follow off)" || fail "the package receiver could not be turned off"
adb uninstall "$WORKLOAD" >/dev/null
adb install "$ROOT/build/workload-app/workload-app.apk" >/dev/null
asked=$(adb shell cmd package list packages -U "$WORKLOAD" | tr -d '\r' | sed -n "s/^package:$WORKLOAD uid:\([0-9]*\)$/\1/p")
[ -n "$asked" ] && [ "$asked" != "$WORKLOAD_UID" ] || fail "the workload app did not get a new UID: $asked"
sleep 2
! engine_route "$asked" 1 || fail "with the receiver off the engine was handed the new UID's route: this step proves nothing"
peer_before=$(grep -c "^http 10\.77\.0\.2 " <<<"$(seen peer)" || true)
workload --es tcp 10.77.0.1:80
grep -qx "tcp 10.77.0.1:80 pong" <<<"$(workload_log)" || fail "with the receiver off, the app installed again did not reach the peer"
[ "$(grep -c "^http 10\.77\.0\.2 " <<<"$(seen peer)" || true)" -gt "$peer_before" ] || fail "with the receiver off, the peer saw nothing from 10.77.0.2"
[ "$(flows_of "$asked" direct)" = 0 ] || fail "with the receiver off, the app installed again had flows that went directly"
grep -qE "^ *tunnel-asked $asked tunnel:1$" <<<"$(dump tunnel-store)" || fail "the engine did not ask the network part where the new UID goes"
! engine_route "$asked" 1 || fail "the engine was handed the new UID's route meanwhile: this step proves nothing"
grep -qE "^ *packages-follow on$" <<<"$(dump packages-follow on)" || fail "the package receiver could not be turned on again"
WORKLOAD_UID=$asked
echo "ok: with the receiver off, the app installed again (UID $WORKLOAD_UID) was asked of the network part at its first packet and went through its configuration, none of it directly"

# 4. No file of the network part's holds a key or a configuration's text in plain form, nor, in the store, an app it
#   routes: the
# state is wrapped under key A. The search must first find a file of its own among the network part's (review m4 of the
# fix round): a search that cannot read the network part's files finds nothing either.
adb shell run-as "$PKG" sh -c "'mkdir -p no_backup/tunnels-control && echo datapavan-search-control > no_backup/tunnels-control/file'"
control=$(adb shell run-as "$PKG" sh -c "'grep -rlF -- datapavan-search-control . 2>/dev/null'" | tr -d '\r' || true)
adb shell run-as "$PKG" rm -r no_backup/tunnels-control
grep -q "no_backup/tunnels-control/file" <<<"$control" || fail "the search for keys cannot see a file it put among the network part's: it would prove nothing"
for plain in "$WORKLOAD" "route " "order "; do
    found=$(adb shell run-as "$PKG" sh -c "'grep -rlF -- \"$plain\" no_backup/tunnels 2>/dev/null'" | tr -d '\r' || true)
    [ -z "$found" ] || fail "the store holds what decides a route in plain form ($plain): $found"
done
for secret in "$WGLAB_PLAIN" "$WGLAB_SECOND" "PrivateKey" "Endpoint = $HOST"; do
    found=$(adb shell run-as "$PKG" sh -c "'grep -rlF -- \"$secret\" . 2>/dev/null'" | tr -d '\r' || true)
    [ -z "$found" ] || fail "the network part's files hold a key or a configuration in plain form: $found"
done
no_capture || fail "a photo is left in the network part's cache: $(capture_left)"
# The log read: the system and crash buffers since this check began, so that another check's lines in the same shard
# can neither fail nor pass it, and the main buffer since the check's last clear_log. adbd's own lines are left out:
# Android 17 logs each shell command adbd runs (seen on dp-api37-16k, 2026-12-09), and the search of the files above
# hands it the keys on its command line, which is the check's, not the network part's.
shown_log="$(dump tunnel-store)
$(adb logcat -d -T "$run_mark" | grep -v ' adbd *: ' | tr -d '\r')"
for secret in "$WGLAB_PLAIN" "$WGLAB_SECOND" "$HOST:$WGLAB_PORT" "$HOST:$WGLAB_PORT2"; do
    ! grep -qF -- "$secret" <<<"$shown_log" || fail "the network part's dump or the device's log shows a key or the endpoint"
done
echo "ok: no file of the network part's, its dump or the device's log holds a key or a configuration's text"

# 5. The camera path: the phone's own camera writes the photo to the network part's file, which is read in the isolated
#   decoder and
# deleted, with no copy in MediaStore. The scene's wall shows the second configuration's QR code, small and at an
# angle, so the network part either shows its confirmation, which is cancelled, or says no code could be read; with no
# camera, the cancel deletes the file.
before=$(images)
adb emu virtualscene-image wall "$WORK/$PICTURE" >/dev/null 2>&1 || true
network_screen
tap_tag tunnel-add-camera || fail "the network screen has no way to take a photo"
# Read again by step 9: where the camera showed here, it has to show there too.
camera_there=""
if within 15 has_id "$CAMERA_SHUTTER"; then
    camera_there=1
    tap_dumped_id "$CAMERA_SHUTTER"
    within 15 has_id "$CAMERA_DONE" || fail "the camera did not offer its photo"
    [ -n "$(capture_left)" ] || fail "no file of the network part's waits for the camera's photo"
    tap_dumped_id "$CAMERA_DONE"
    within 30 confirmation_or_refusal || fail "the network part did not read the camera's photo"
    if has_id tunnel-confirm; then
        # Cancel at the screen's bottom edge would lie under the navigation bar: one swipe more lifts it.
        confirmation_end && swipe_up && has_id tunnel-cancel && tap_dumped_id tunnel-cancel
    fi
    echo "ok: the phone's camera wrote the photo to the network part's own file, which was read in the isolated decoder"
else
    echo "SKIPPED the camera's photo: this emulator has no camera (CI's and the shards' run with -camera-back none); the cancel path alone is checked"
    adb shell input keyevent KEYCODE_BACK
    sleep 2
    # The camera app, with no camera, stops; Android hands the network part its answer when the network screen is in
    # front again (an emulator of Android 15 showed the launcher instead), and only then is the photo's file deleted.
    network_screen
fi
within 10 no_capture || fail "the camera's photo was not deleted: $(capture_left)"
[ "$(images)" = "$before" ] || fail "the camera left a copy in MediaStore ($before images before, $(images) after)"
echo "ok: the photo was deleted, and MediaStore holds no copy ($before images before and after)"

# 5b. ADR 0047's profile, the maintainer's decision of 2026-11-20 (ADR 0035): the configurations go under key B, which
# opens only on an unlocked phone, and what decides the routes stays under key A. The network part started again on a
# locked phone holds the routed app, which sends nothing directly, and one notification, naming no configuration, asks
# for the unlock; at the unlock the tunnel comes back and the notification goes. W9 wires the profile's switch; the
# debug builds' dump turns it on and off here.
[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -lt 33 ] || adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
key_mark=$(log_mark)
moved=$(sed -n 's/^ *tunnel-profile on moved //p' <<<"$(dump tunnel-profile on)")
keys=$(grep -E '^ *tunnel-key-of ' <<<"$(dump tunnel-store)" | sed 's/^ *//' | tr '\n' ' ')
key_b_later=""
# Android 12 to 14 refuse key B, which needs an unlocked phone, while the phone has no screen lock (adb-ui.sh's
# keystore_refused_unlocked_key_since; CI's Android 12 and 14, run 49556583015). The store then does as it is built
# to: both configurations stay under key A, listed as not moved, and a later call moves them. That is a known failure of
# Android's, printed as such; the move is then asserted once the phone has its PIN, below. Anywhere else it fails.
if [ "$moved" = "0 unmoved 2" ] && keystore_refused_unlocked_key_since "$key_mark"; then
    [ "$keys" = "tunnel-key-of 1 a tunnel-key-of 2 a " ] || fail "with key B refused, the configurations are not kept under key A: $keys"
    echo "KNOWN FAILURE (Android's, API level $(adb shell getprop ro.build.version.sdk | tr -d '\r')): with no screen lock, the Keystore refused key B, which needs an unlocked phone (\"User ECDH key missing\"); the profile kept both configurations under key A and listed them as not moved, and moves them once the phone has a screen lock (asserted below)"
    key_b_later=1
else
    [ "$moved" = "2 unmoved 0" ] || fail "the profile did not move both configurations under key B: ${moved:-nothing said}"
    [ "$keys" = "tunnel-key-of 1 b tunnel-key-of 2 b " ] || fail "the configurations are not under key B: $keys"
fi
PIN=4927
adb shell locksettings set-pin "$PIN" >/dev/null
if [ -n "$key_b_later" ]; then
    moved=$(sed -n 's/^ *tunnel-profile on moved //p' <<<"$(dump tunnel-profile on)")
    [ "$moved" = "2 unmoved 0" ] || fail "with the phone's PIN set, the profile did not move both configurations under key B: ${moved:-nothing said}"
    keys=$(grep -E '^ *tunnel-key-of ' <<<"$(dump tunnel-store)" | sed 's/^ *//' | tr '\n' ' ')
    [ "$keys" = "tunnel-key-of 1 b tunnel-key-of 2 b " ] || fail "with the phone's PIN set, the configurations are not under key B: $keys"
    echo "ok: with the phone's PIN set, the profile moved both configurations under key B"
fi
adb shell input keyevent KEYCODE_SLEEP
sleep 3
# ADR 0047's switch itself on (W9, part 1): the network process brings the store's own flag into line with it at its
# start, so the dump's turning on alone would be undone. Before the process ends, since the next one may start by itself.
adb shell run-as "$PKG" sh -c "'printf on > /data/data/$PKG/no_backup/profile'" </dev/null
end_network_process "$PKG" || fail "the network process could not be ended"
start_network_part
within 20 vpn_up || fail "the network part's tunnel did not come up on the locked phone: $VPN_READ"
within 10 store_has 1 "name locked unset routes 1$" ||
    fail "on the locked phone the first configuration is not held unset with its app: $(store_line 1)"
within 10 state_field 1 8 0 || fail "the engine does not hold the app for the configuration it cannot open: $(state_of 1)"
notice() { sed -n 's/^ *tunnel-profile on notice //p' <<<"$(dump tunnel-store)"; }
notice_is() { [ "$(notice)" = "$1" ]; }
within 10 notice_is shown || fail "no notification asks for the unlock: $(notice)"
record=$(adb shell dumpsys notification --noredact | tr -d '\r' | grep -A30 "NotificationRecord.*pkg=$PKG.*id=7201" || true)
grep -qF "Unlock your phone to connect again" <<<"$record" || fail "the notification does not say to unlock"
for word in wg-import "WireGuard" "$HOST" 10.77.0; do
    ! grep -qF -- "$word" <<<"$record" || fail "the notification names a configuration or a server ($word)"
done
SENTINEL_MARK=$(wc -l <"$WORK/sentinel.log")
direct_before=$(flows_of "$WORKLOAD_UID" direct)
workload --es tcp "$HOST:$((PORT + 3))" --es udp "$HOST:$((PORT + 3))"
sleep 3
[ -z "$(sentinel_since)" ] || fail "on the locked phone the app whose configuration waits reached this computer directly"
[ "$(flows_of "$WORKLOAD_UID" direct)" = "$direct_before" ] || fail "on the locked phone the waiting app has flows that went directly"
grep -qx done <<<"$(workload_log)" || fail "the workload app did not run on the locked phone: the step above proves nothing"
unlock_by_pin "$PIN" || fail "the phone's keyguard stayed after its PIN (it shows, it is on its way out: $(keyguard_state))"
within 20 store_has 1 "name known set routes 1$" || fail "after the unlock the first configuration was not set: $(store_line 1)"
within 10 notice_is none || fail "the notification stayed after the unlock: $(notice)"
workload --es tcp 10.77.0.1:80
grep -qx "tcp 10.77.0.1:80 pong" <<<"$(workload_log)" || fail "after the unlock the app's TCP did not reach the peer"
adb shell run-as "$PKG" sh -c "'printf off > /data/data/$PKG/no_backup/profile'" </dev/null
moved=$(sed -n 's/^ *tunnel-profile off moved //p' <<<"$(dump tunnel-profile off)")
[ "$moved" = "2 unmoved 0" ] || fail "the profile turned off did not move both configurations back under key A: ${moved:-nothing said}"
adb shell locksettings clear --old "$PIN" >/dev/null && PIN=""
echo "ok: under key B, the network part started again on the locked phone held the app, which sent nothing directly, and asked for the unlock in one notification naming no configuration; at the unlock the tunnel came back and the notification went"

# 6. A configuration removed with its apps waiting holds the app: nothing of it leaves directly.
network_screen
tap_tag tunnel-remove-1 || fail "no way to remove the first configuration"
within 10 has_id tunnel-remove-wait || fail "the removal does not ask what its apps do"
tap_dumped_id tunnel-remove-wait
tap_id tunnel-remove-confirm || fail "the removal could not be confirmed"
within 10 store_has 1 "^tunnel-waiting 1 routes 1$" || fail "the removed configuration's app does not wait: $(store_line 1)"
within 10 state_field 1 8 0 || fail "the engine does not hold the app for the removed configuration: $(state_of 1)"
SENTINEL_MARK=$(wc -l <"$WORK/sentinel.log")
direct_before=$(flows_of "$WORKLOAD_UID" direct)
workload --es tcp "$HOST:$((PORT + 3))" --es udp "$HOST:$((PORT + 3))"
sleep 3
[ -z "$(sentinel_since)" ] || fail "with its configuration removed, the waiting app reached this computer directly"
[ "$(flows_of "$WORKLOAD_UID" direct)" = "$direct_before" ] || fail "with its configuration removed, the app has flows that went directly"
device 10 "echo control | toybox nc -w 4 $HOST $((PORT + 3))" >/dev/null
grep -q '^tcp$' <<<"$(sentinel_since)" || fail "the sentinel did not see the control's direct connection: the step above proves nothing"
echo "ok: removed with its apps waiting, the configuration's app sent nothing out directly; the control's direct connection reached the sentinel"

# 7. The measure of setUnlockedDeviceRequired (ADR 0035, W7, part 2): a key that needs an unlocked phone, and the
#   network part's. The probe's key is made once the phone has its PIN: Android 12 to 14 refuse such a key while the
#   phone has no screen lock (step 5b's known failure), and the debug dump's make then ended the network process (CI's
#   Android 14, run 50013518656: "No key for the configurations").
probe() { sed -n "s/^ *tunnel-key-probe //p" <<<"$(dump tunnel-key-probe "$1")"; }
PIN=4927
adb shell locksettings set-pin "$PIN" >/dev/null
made=$(probe make)
opened=$(sed -n 's/^ *tunnel-opened 2 //p' <<<"$(dump tunnel-key-time)")
adb shell input keyevent KEYCODE_SLEEP
sleep 3
locked=$(probe open)
own_locked=$(sed -n 's/^ *tunnel-opened 2 //p' <<<"$(dump tunnel-key-time)")
unlock_by_pin "$PIN" || fail "the phone's keyguard stayed after its PIN (it shows, it is on its way out: $(keyguard_state))"
unlocked=$(probe open)
probe clear >/dev/null
adb shell locksettings clear --old "$PIN" >/dev/null && PIN=""
echo "measure: a key that needs an unlocked phone: $made; locked: $locked; unlocked again: $unlocked"
echo "measure: the network part's own key opens a configuration in ${opened:-?} ms unlocked, ${own_locked:-?} ms locked"
[[ $locked == "open locked "* ]] || fail "a key that needs an unlocked phone opened while it was locked: $locked"
[[ $unlocked == "open ok "* ]] || fail "a key that needs an unlocked phone did not open once it was unlocked: $unlocked"
[ -n "$own_locked" ] || fail "the network part's own key did not open a configuration while the phone was locked"

# 8. Key A lost for good (the maintainer's word of 2026-11-20), deleted through the debug dump as a Keystore reset
# would: the marker says the store held routes (step 6 left the app waiting), so the network part started again holds
# every app, sends nothing directly, and shows one notification, naming no configuration, that opens its screen; there
# the user lets the apps go their way, which forgets the store, and the app goes directly again. Since W9's threat
# model's fixes (m2) the sealed settings are lost with key A too, and say so first: their card, then the configurations'.
grep -qE "^ *tunnel-key-deleted a$" <<<"$(dump tunnel-key-delete a)" || fail "key A could not be deleted"
end_network_process "$PKG" || fail "the network process could not be ended"
start_network_part
within 20 vpn_up || fail "the network part's tunnel did not come up with key A gone: $VPN_READ"
lost_state() { grep -qE "^ *tunnel-state lost$" <<<"$(dump tunnel-store)"; }
lost_notice() { [ "$(sed -n 's/^ *tunnel-lost notice //p' <<<"$(dump tunnel-store)")" = "$1" ]; }
# A notification of the network part's, by its id, as the notification service holds it: 7202 the configurations' loss
# (Notices.Kind.LOST), 7204 the sealed settings' (SETTINGS_LOST).
notice_record() {
    adb shell dumpsys notification --noredact </dev/null | tr -d '\r' |
        awk -v pkg="$PKG" -v id="id=$1" '/NotificationRecord/ { inside = ($0 ~ ("pkg=" pkg) && index($0, id)) } inside'
}
notice_shown() { [ -n "$(notice_record "$1")" ]; }
# Each notification says the apps are held and names no configuration or server.
notice_says_held() {
    local record
    record=$(notice_record "$1")
    grep -qF "Datapavan is holding your apps" <<<"$record" || fail "the notification $1 does not say the network part holds the apps"
    for word in wg-import "WireGuard" "$HOST" 10.77.0; do
        ! grep -qF -- "$word" <<<"$record" || fail "the notification $1 names a configuration or a server ($word)"
    done
}
within 10 lost_state || fail "with key A gone the store's state is not lost: $(dump tunnel-store | grep -E 'tunnel-(state|slot)' | tr '\n' ' ')"
# Since W9's threat model's fixes (m2) the network part's own state is one of the settings sealed under key A, written at
# every start, so the key's loss loses those settings too: their own card and notification come first and hold every
# app, and the configurations' card comes once the user read that loss, as the card's note says (W9, part 3b).
within 10 notice_shown 7204 || fail "no notification says the network part holds the apps"
notice_says_held 7204
SENTINEL_MARK=$(wc -l <"$WORK/sentinel.log")
direct_before=$(flows_of "$WORKLOAD_UID" direct)
workload --es tcp "$HOST:$((PORT + 3))" --es udp "$HOST:$((PORT + 3))"
sleep 3
[ -z "$(sentinel_since)" ] || fail "with key A gone, an app reached this computer directly"
[ "$(flows_of "$WORKLOAD_UID" direct)" = "$direct_before" ] || fail "with key A gone, the app has flows that went directly"
grep -qx done <<<"$(workload_log)" || fail "the workload app did not run: the step above proves nothing"
network_screen
tap_tag settings-lost-seen || fail "the network screen does not say that its settings were lost"
notice_gone() { ! notice_shown "$1"; }
within 10 notice_gone 7204 || fail "the settings' notification stayed after the user read of their loss"
within 10 lost_notice shown || fail "once the settings' loss was read, no notification says the configurations' loss holds the apps"
notice_says_held 7202
network_screen
tap_tag tunnel-lost-let-go || fail "the network screen does not offer to let the apps go their way"
within 10 lost_notice none || fail "the notification stayed after the choice"
lost_state && fail "the store was not forgotten after the choice"
SENTINEL_MARK=$(wc -l <"$WORK/sentinel.log")
workload --es tcp "$HOST:$((PORT + 3))"
sentinel_saw_tcp() { grep -q '^tcp$' <<<"$(sentinel_since)"; }
within 10 sentinel_saw_tcp || fail "after the choice the app did not go its way: nothing reached the sentinel directly"
echo "ok: with key A gone and the marker present, the network part held every app with one notification at a time naming no configuration, the settings' then the configurations'; let go on its screen, the app went its way"

# 9. The three ways in with "Keep nothing on this phone" on (ADR 0047, "As built", 2027-01-01). Until then a configuration could not be added with it
# on: Android's documents screen stands in Advanced's own task, and the lock that closed as the network screen left for it ended that task (run
# 53154274473, Android 12 and 15). From an empty store, on the audit's screen as a user has it, with the tunnel running:
#   a. the documents screen stays, with the lock closed beneath it; Home from it leaves it where it was; the file picked there, the code is asked
#      first, with no word of a file, also once the phone was turned and the page made anew; a wrong code says none either; the right one brings the
#      confirmation;
#   b. a picture, by the same way where Android's screen covers the page whole, and by the picker's sheet, which covers it in part: the lock is
#      open beneath that one until the user leaves;
#   c. a photo, where the emulator has a camera, which step 5 found out;
#   d. the screen turned off ends every task, with Android's screen on top and with a file waiting for the code. What comes after the code is a new
#      page's, so that this shows the end of the tasks; that a page which lives on forgets the request is AskedTest's and AskedWiringTest's;
#   e. Home from the code with a file waiting ends everything too;
#   f. the network process ended while the documents screen stands: the file is not taken, and the page says so after the code;
#   g. the switch turned on while the documents screen stands ends both;
#   h. from Android 14 on, the screen turned off with the VPN off, where Android may tell the network part only later: what stands then is said, and a
#      file that is picked there must not be taken.
# The phone has a PIN meanwhile, as such a user's has: with the setting on, a configuration is kept under a key that needs an unlocked phone, and
# Android 12 to 14 make none without a screen lock (step 5b). On Android 12 the PIN comes only after a first try without one, whose refusal has to
# say so. The panic app's lock and a wipe end every task by one call (ScreenProtection.finishTasks);
# verify-profile.sh has them, with no screen of Android's on top.
LOCK_CODE=482913
locked_began=$SECONDS
types() { tap_id "$1" && sleep 1 && adb shell input text "$2" </dev/null && sleep 1 && keyboard_away; }
gives_code() { within 15 has_id lock-code && types lock-code "$1" && tap_id lock-open; }
opens_lock() { gives_code "$LOCK_CODE" && within 20 gone_id lock-code; }
# The network screen with the lock open, the code given where it is asked.
unlocked_screen() {
    network_screen
    if within 3 has_id lock-code; then opens_lock || fail "the right code did not open the network screen"; fi
    scroll_to_top
}
lock_closed() { [ "$(sed -n 's/^ *profile-lock //p' <<<"$(dump profile-state)" | cut -d' ' -f4)" = false ]; }
# What the page was read as at its last leaves, in the debug builds' own words.
leaves_said() { tag_log DatapavanLeave | tail -3 | paste -sd';' -; }
# Whether the screen in front is another app's than Advanced and the home screen: Android's for a file or a picture, whatever its package (a picker can
# come with Google Play services), or the camera's. The home screen's package is read from the home screen.
androids_screen() {
    local front
    front=$(resumed_and_focused | sed -n 1p)
    case ${front%%/*} in "" | none | "$PKG" | "$HOME_PKG") return 1 ;; esac
}
# It is in front, and Advanced's screens are still beneath it.
androids_screen_stands() { androids_screen && ! no_screen_listed "$PKG"; }
# Nothing of Advanced's is left on any task, nor what stood on top of one.
# Asked for 25 s at each place: where the audit's process is frozen, Android waits 10 s for its screen to end before it takes the record away
# (run 53179830781, Android 14: every screen was finished 15 ms after the page's leave, the last record went 9 s later).
all_ended() { no_screen_listed "$PKG" && ! androids_screen; }
# The code's page says nothing of what was chosen, by name or in words.
nothing_told() {
    local text
    text=$(screen_text)
    [ -n "$text" ] && ! grep -qiE 'wg-import|tunnel-confirm|tunnel-message|your choice|WireGuard|QR' <<<"$text"
}
code_or_confirmation() { has_id lock-code || has_id tunnel-confirm; }
# After the right code, no confirmation, which would take the whole screen, and no photo's file: nothing of what was chosen before.
nothing_waits() {
    unlocked_screen
    sleep 3
    gone_id tunnel-confirm && no_capture
}
# The screen turned off and on, and the phone unlocked as its user does.
off_and_unlocked() {
    adb shell input keyevent KEYCODE_SLEEP </dev/null
    sleep 3
    unlock_by_pin "$PIN" || fail "the phone's keyguard stayed after its PIN (it shows, it is on its way out: $(keyguard_state))"
}
# What Android's list of recent tasks holds of Advanced: whether its task is still marked as left out of it, and whether the part Android calls
# visible, where the version prints one, names it. Said, not judged.
recents_said() {
    local recents visible
    recents=$(adb shell dumpsys activity recents </dev/null | tr -d '\r')
    visible=$(sed -n '/Visible recent tasks/,$p' <<<"$recents")
    echo "measure: $1, Advanced's task is $(in_recents "$PKG" && echo "NOT left out of" || echo "left out of") Android's recent tasks; among those Android calls visible it is $(
        if [ -z "$visible" ]; then echo "not said"; elif grep -qF "$PKG" <<<"$visible"; then echo "listed"; else echo "not listed"; fi)"
    # Which of its tasks, with the flags of each: 0x00800000 is the mark that leaves one out.
    grep -E "Recent #[0-9]+:|intent=\{" <<<"$recents" | grep -B1 -F "cmp=$PKG/" | sed 's/^ */    /' | cut -c1-200 | head -8 || true
}
opens_files() { opens_picker tunnel-add-file || fail "$1: the network screen's button for a file opened nothing in three taps"; }
picks_file() {
    opens_files "$1"
    pick_file
    within 15 has_id lock-code || fail "$1: the code was not asked after the file was picked ($(leaves_said))"
}

clear_data "$PKG" || fail "the data of $PKG was not cleared"
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
sdk_below 37 || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK </dev/null
adb shell cmd locale set-app-locales "$PKG" --locales en >/dev/null 2>&1 </dev/null || true
adb shell input keyevent KEYCODE_HOME </dev/null
sleep 2
HOME_PKG=$(resumed_and_focused | sed -n 1p)
HOME_PKG=${HOME_PKG%%/*}
case $HOME_PKG in "" | none | "$PKG") fail "the home screen could not be read: '$HOME_PKG'" ;; esac
phone_gets_pin() {
    PIN=4927
    adb shell locksettings set-pin "$PIN" >/dev/null </dev/null
}
lockless=""
if ! sdk_below 31 && sdk_below 33; then lockless=1; else phone_gets_pin; fi
setup_done "$PKG"
adb shell run-as "$PKG" sh -c "'printf on > /data/data/$PKG/no_backup/profile'" </dev/null
clear_log
# As the app's icon starts it, which also brings its task back as it was left.
by_icon() { start_w -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$PKG/org.visadahyu.datapavan.MainActivity" >/dev/null; }
by_icon
within 60 has_id nav-summary || fail "the audit did not open with the setting on"
start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
within 20 vpn_up || fail "the tunnel did not come up with the setting on: $VPN_READ"
within 15 has_id lock-set-code || fail "with the setting on and no code, the network screen asks for none"
types lock-set-code "$LOCK_CODE" && types lock-set-again "$LOCK_CODE" && tap_id lock-set-save || fail "the code could not be set"
within 20 gone_id lock-set-code || fail "the code was not set"

# a.
unlocked_screen
opens_files "with the setting on"
sleep 5
androids_screen_stands || fail "with the setting on, the documents screen did not stay: $(resumed_and_focused | paste -sd' ' -) ($(leaves_said))"
lock_closed || fail "the lock is open while the documents screen stands"
recents_said "with the documents screen in front"
adb shell input keyevent KEYCODE_HOME </dev/null
sleep 3
! no_screen_listed "$PKG" || fail "Home from the documents screen ended Advanced's task: the record says that it lies behind until the screen turns off"
lock_closed || fail "the lock is open after Home from the documents screen"
recents_said "after Home from the documents screen"
by_icon
within 10 androids_screen_stands || fail "the app's icon did not bring the documents screen back: $(resumed_and_focused | paste -sd' ' -)"
pick_file
within 15 has_id lock-code || fail "the code is not asked after the file was picked ($(leaves_said))"
nothing_told || fail "before the code, the page tells of what was chosen"
# The page made anew at the code, by a turn of the phone and back: the file waits on, and nothing tells of it.
adb shell settings put system accelerometer_rotation 0 </dev/null
adb shell settings put system user_rotation 1 </dev/null
sleep 2
within 15 has_id lock-code && nothing_told || { restore_display; fail "turned at the code, the page does not ask for it, or tells of what was chosen"; }
restore_display
sleep 2
within 15 has_id lock-code || fail "turned back at the code, the page does not ask for it"
gives_code 000000 || fail "the wrong code could not be typed"
within 10 has_id lock-said || fail "the wrong code was not refused"
nothing_told || fail "after a wrong code, the page tells of what was chosen"
opens_lock || fail "the right code did not open the network screen"
within 25 has_id tunnel-confirm || fail "with the setting on, no confirmation after the file was picked and the code given ($(leaves_said))"
grep -q 'text="wg-import-one"' <<<"$(screen_text)" || fail "the confirmation is not the picked file's"
if [ -n "$lockless" ]; then
    save_confirmation
    scroll_to "Not saved. This phone has no screen lock" || fail "on a phone with no screen lock, the refusal to save does not say so"
    echo "ok: with the setting on and no screen lock on the phone, nothing was saved, and the page said why"
    phone_gets_pin
    unlocked_screen
    picks_file "once the phone has a PIN"
    opens_lock || fail "the right code did not open the network screen once the phone has a PIN"
    within 25 has_id tunnel-confirm || fail "no confirmation once the phone has a PIN ($(leaves_said))"
fi
save_confirmation
within 15 store_has 1 "^tunnel-slot 1 default - name known set routes 1$" || fail "with the setting on, the configuration is not kept and set: $(store_line 1)"
echo "ok: with the setting on, a file picked on the documents screen, after Home and back, waited through a turn of the phone for the right code, told nothing before it, and was added"

# b.
unlocked_screen
opens_picker tunnel-add-picture || fail "with the setting on, the picture's button opened nothing in three taps"
within 20 picker_opened || fail "with the setting on, the picture's button opened no picker"
sleep 5
androids_screen_stands || fail "with the setting on, the picture's screen did not stay ($(leaves_said))"
case $picker in
    *documentsui) lock_closed || fail "the lock is open while the documents screen stands for a picture" ;;
    *)
        # The picker's sheet covers the page in part, so the page leaves only at Home, and Home ends everything where Android says that the page's
        # task left the screen (Android 12L and later; before, as after Home from the documents screen).
        adb shell input keyevent KEYCODE_HOME </dev/null
        if sdk_below 32; then
            sleep 3
            echo "  note: after Home from the picker on this version, Advanced's task is $(no_screen_listed "$PKG" && echo ended || echo "still there")"
        else
            within 25 all_ended || fail "Home from the photo picker did not end Advanced's tasks ($(leaves_said))"
        fi
        unlocked_screen
        opens_picker tunnel-add-picture || fail "the picture's button opened nothing the second time"
        within 20 picker_opened || fail "the picture's button opened no picker the second time"
        ;;
esac
pick_picture
within 30 code_or_confirmation || fail "after the picture was picked, neither the code nor the confirmation ($(leaves_said))"
case $picker in
    *documentsui) has_id lock-code || fail "the documents screen covered the page whole, and the code is not asked after the picture ($(leaves_said))" ;;
esac
if has_id lock-code; then
    nothing_told || fail "before the code, the page tells of the picture"
    opens_lock || fail "the right code did not open the network screen after the picture"
fi
within 30 has_id tunnel-confirm || fail "with the setting on, no confirmation after the picture was picked ($(leaves_said))"
confirmation_end && swipe_up && has_id tunnel-cancel && tap_dumped_id tunnel-cancel || fail "the picture's confirmation could not be cancelled"
echo "ok: with the setting on, a picture picked on $picker came to its confirmation"

# c.
unlocked_screen
tap_tag tunnel-add-camera || fail "with the setting on, the network screen has no way to take a photo"
if within 15 has_id "$CAMERA_SHUTTER"; then
    sleep 3
    androids_screen_stands || fail "with the setting on, the camera's screen did not stay ($(leaves_said))"
    [ -n "$(capture_left)" ] || fail "no file waits for the camera's photo"
    tap_dumped_id "$CAMERA_SHUTTER"
    within 15 has_id "$CAMERA_DONE" || fail "the camera did not offer its photo"
    tap_dumped_id "$CAMERA_DONE"
    within 15 has_id lock-code || fail "the code is not asked after the photo ($(leaves_said))"
    nothing_told || fail "before the code, the page tells of the photo"
    opens_lock || fail "the right code did not open the network screen after the photo"
    within 30 confirmation_or_refusal || fail "with the setting on, the camera's photo was not read after the code"
    if has_id tunnel-confirm; then confirmation_end && swipe_up && has_id tunnel-cancel && tap_dumped_id tunnel-cancel; fi
    echo "ok: with the setting on, the camera's photo was read after the code"
else
    [ -z "$camera_there" ] || fail "with the setting on, the camera's screen did not come or did not stay, and in step 5 it did ($(leaves_said))"
    echo "SKIPPED the camera's photo with the setting on: this emulator has no camera (step 5); that its file goes is checked"
    adb shell input keyevent KEYCODE_BACK </dev/null
    sleep 2
    unlocked_screen
fi
within 10 no_capture || fail "with the setting on, the camera's photo was not deleted: $(capture_left)"

# d.
unlocked_screen
opens_files "before the screen turns off"
sleep 3
androids_screen_stands || fail "the documents screen did not stay before the screen's turning off ($(leaves_said))"
off_and_unlocked
within 20 all_ended || fail "the screen's turning off did not end Advanced's tasks with the documents screen on top: $(resumed_and_focused | paste -sd' ' -)"
nothing_waits || fail "after the screen turned off on the documents screen, something of the request is still there"
picks_file "before the screen turns off at the code"
off_and_unlocked
within 20 all_ended || fail "the screen's turning off did not end Advanced's tasks with a file waiting for the code"
nothing_waits || fail "a file chosen before the screen turned off came after the code"
echo "ok: the screen's turning off ended everything, with the documents screen on top and with a file waiting for the code, and the code then brought nothing"

# e.
picks_file "before Home at the code"
adb shell input keyevent KEYCODE_HOME </dev/null
within 25 all_ended || fail "Home at the code, with a file waiting, did not end Advanced's tasks ($(leaves_said))"
nothing_waits || fail "a file chosen before Home at the code came after it"
echo "ok: Home at the code ended everything, and the file did not come after it"

# f.
opens_files "before the network process ends"
sleep 3
end_network_process "$PKG" || fail "the network process could not be ended"
within 30 vpn_up || fail "the tunnel did not come back after its process ended: $VPN_READ"
androids_screen_stands || fail "the documents screen did not outlive the network process"
pick_file
within 20 has_id lock-code || fail "after the process ended, the page made anew does not ask for the code"
nothing_told || fail "before the code, the page made anew tells of what was chosen"
opens_lock || fail "the right code did not open the page made anew"
scroll_to "Android closed Datapavan while you were choosing" || fail "the page made anew does not say that the choice was not kept"
! has_id tunnel-confirm || fail "a file chosen for a process that had ended was taken"
echo "ok: the network process ended while the documents screen stood, the file was not taken, and the page said so after the code"

# g.
profile_while_running "$PKG" off || fail "the setting could not be turned off"
unlocked_screen
opens_files "before the setting is turned on"
sleep 3
# As the switch itself does it: its file, then a broadcast to each process's receiver. These are not exported, so a shell reaches them as root alone,
# which the userdebug images have; elsewhere the debug builds' dump stands in for the network part's.
switch_on() {
    local to sent=0
    adb shell run-as "$PKG" sh -c "'printf on > /data/data/$PKG/no_backup/profile'" </dev/null
    for to in org.visadahyu.datapavan.ProfileReceiver org.visadahyu.datapavan.network.ProfileReceiver; do
        ! grep -q "Broadcast completed" <<<"$(adb shell su 0 am broadcast --user 0 -a org.visadahyu.datapavan.profile.APPLY -n "$PKG/$to" </dev/null 2>&1)" ||
            sent=$((sent + 1))
    done
    how="its receivers"
    [ "$sent" = 2 ] || { how="the debug builds' dump, with no root shell here"; profile_while_running "$PKG" on; }
}
switch_on || fail "the setting could not be turned on"
within 25 all_ended || fail "the setting turned on did not end the documents screen and its task: $(resumed_and_focused | paste -sd' ' -)"
nothing_waits || fail "a request made before the setting was turned on is still there"
recents_said "at the end"
echo "ok: the setting turned on while the documents screen stood, by $how, ended both"

# h. With the VPN off, Android 14 and later hold the screen-off for a process they keep cached, until it is active again (verify-profile.sh, 3b). Two
# looks: right after the leave, while the network part's process was the last one in use; and once Android froze it, after the user looked into another
# app and came back by the icon. Settings' task is made first and only brought back then, since under the profile Android ends a hidden task of
# Advanced's where another is added. Nothing here dumps the app's own services, which would lift the freezer. What is seen is said ("saw:"); only a
# file that is taken, or shown, fails.
NETWORK_PROCESS=$PKG:network
settings_in_front() { adb shell am start -a android.settings.SETTINGS </dev/null >/dev/null 2>&1; sleep 2; }
after_screen_off() {
    local held code="the code was not asked"
    sleep 3
    held=$(held_screen_broadcasts "$PKG" | paste -sd, -) || held="not read"
    if ! androids_screen_stands; then
        echo "saw: $1, everything of Advanced's had ended once the phone was unlocked again (Android holds for it: ${held:-nothing})"
        return 0
    fi
    echo "saw: $1, Android's screen still stood once the phone was unlocked again (Android holds for Advanced: ${held:-nothing})"
    pick_file
    if within 10 has_id lock-code; then
        code="the code was asked"
        nothing_told || fail "$1, the page at the code tells of the file"
        if opens_lock; then code="the code was asked and opened the page"; fi
    fi
    ! within 20 has_id tunnel-confirm || fail "$1, a file picked after the screen had been off was taken"
    echo "saw: $1, a file picked there was not taken: $code; in front after it: $(resumed_and_focused | sed -n 1p)"
}
if sdk_below 34; then
    echo "NOT RUN on this Android: the screen-off with the VPN off, which Android holds for a cached process from Android 14 on"
else
    settings_in_front
    adb shell input keyevent KEYCODE_HOME </dev/null
    sleep 1
    by_icon
    start_w -n "$PKG/$NETWORK_SCREEN" --ez stop true >/dev/null
    within 20 vpn_is_down "$PKG" || fail "the tunnel did not stop: $VPN_READ"
    unlocked_screen
    opens_files "with the VPN off"
    sleep 3
    androids_screen_stands || fail "with the VPN off, the documents screen did not stay"
    off_and_unlocked
    after_screen_off "with the VPN off, right after the leave"
    adb shell input keyevent KEYCODE_HOME </dev/null
    sleep 1
    by_icon
    unlocked_screen
    opens_files "with the VPN off, a second time"
    sleep 3
    settings_in_front
    by_icon
    if ! within 10 androids_screen_stands; then
        echo "  note: Android ended Advanced's task while Settings was in front; the documents screen is opened again, and not left"
        unlocked_screen
        opens_files "with the VPN off, a third time"
        sleep 3
    fi
    pid=$(adb shell pidof "$NETWORK_PROCESS" </dev/null | tr -d '\r' || true)
    if [ -z "$pid" ]; then state="with no network process"; elif within 100 frozen "$pid"; then state="with the network process frozen"; else
        state="with the network process not frozen within 100 s"; fi
    off_and_unlocked
    after_screen_off "with the VPN off, $state"
fi
adb shell locksettings clear --old "$PIN" >/dev/null </dev/null && PIN=""
echo "  (step 9 took $((SECONDS - locked_began)) s)"
no_crash_since "$run_mark" || fail "$(crash_said $? verify-wireguard-import.sh "$PKG")"
echo "ok: no crash"

echo "== WireGuard import checked on the emulator"

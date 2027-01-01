#!/usr/bin/env bash
# W7's second emulator check (part 2, ADR 0035): the way in a user has, against the lab's two peers of the Linux
# kernel's WireGuard (Compose project datapavan-wglab, as scripts/verify-wireguard.sh has them). A configuration is
# imported through Android's own documents screen and another from a picture of its QR code through the photo
# picker, each confirmed on the network screen, which proposes the app the first names; the workload app goes through
# the first, is moved to the second through "Each app's way" and back, and reaches each peer from that
# configuration's address. The first confirmation survives the screen made anew for a rotation, a dark-mode switch
# and a larger font, with the name typed into it. The network process is killed and started again: the tunnels come back
# from the store. The workload app is installed again, so that it has a new UID, and still goes through its
# configuration, never directly. The button that deletes the chosen file (ADR 0072) stands after the configuration's first
# handshake and not before, and the file is then gone; one written anew at its place is left alone, and one from a place that an
# installed app offers has no button. No file of the network part's holds a key or a configuration's text in plain form,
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
# network part holds every app with one notification until the user lets them go on its screen.
# The ways in with "Keep nothing on this phone" on are scripts/verify-import-locked.sh's.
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
# shellcheck source=scripts/import-ui.sh
. "$ROOT/scripts/import-ui.sh"
in_peer() { local service=$1; shift; "${compose[@]}" exec -T "$service" "$@"; }
seen() { in_peer "$1" cat /run/wglab/seen 2>/dev/null || true; }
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
zxing_jar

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

# Whether the first configuration's tunnel has a handshake, as the engine says it.
had_handshake() { [[ $(state_of 1) =~ ^[0-9]+\  ]]; }
no_handshake() { [[ $(state_of 1) == "- "* ]]; }
# Walks the network screen from its top to the first configuration's last button, Remove, and leaves in $WALKED whether the button for its file, which stands
# above that one, was on any screen of the way. Half screens overlap, so that none is passed over, and no step is made on a dump that was not written.
walk_first_card() {
    local _ screen
    WALKED=""
    network_screen
    for _ in $(seq 1 50); do
        if ! dump_screen || ! screen=$(adb shell cat "$DUMP" 2>/dev/null </dev/null) || [ -z "$screen" ]; then
            sleep 1
            continue
        fi
        if grep -qF 'resource-id="tunnel-file-1"' <<<"$screen"; then WALKED=button; return 0; fi
        if grep -qF 'resource-id="tunnel-remove-1"' <<<"$screen"; then WALKED=none; return 0; fi
        drag_up
    done
    fail "$1: the first configuration does not show on the network screen"
}
# No button for the file while there is no handshake. Where Android's own traffic began the tunnel meanwhile, the step says that it asked nothing.
no_file_button() {
    walk_first_card "$1"
    if [ "$WALKED" = none ]; then
        echo "ok: $1, no button for the file (its tunnel: $(state_of 1))"
    elif no_handshake; then
        fail "$1, the button that deletes the file stands"
    else
        echo "NOT RUN: $1: the tunnel has a handshake already ($(state_of 1)), so its button may stand"
    fi
}
# The network screen in front as it was left, or at its top where the element $1 is not on it: tap_tag goes down from there.
network_screen_near() {
    adb shell input keyevent KEYCODE_WAKEUP </dev/null
    start_w -n "$PKG/$NETWORK_SCREEN" --activity-clear-top >/dev/null
    sleep 1
    has_id "$1" || scroll_to_top
}
# Whether the last dump of the screen, $1, shows the file's name $2 on its own line, which is no part of a sentence of Datapavan's.
names_file() { grep -o '<node[^>]*resource-id="tunnel-file-name"[^>]*>' <<<"$1" | grep_whole -qF "text=\"$2\""; }
# Replaces the first configuration from the file $1 in the place $2, and waits for the engine to have it: a new tunnel, no handshake.
replaces_first() {
    network_screen_near tunnel-replace-1
    opens_picker tunnel-replace-1 || fail "the configuration has no way to replace it, or its button opened nothing in three taps"
    pick_file "$@"
    within 20 has_id tunnel-confirm || fail "no confirmation after the file was picked to replace the first configuration"
    names_file "$(screen_text)" "$1" || fail "the confirmation is not that of $1"
    save_confirmation
    within 15 no_handshake || echo "  note: the replaced configuration's tunnel has a handshake already, or is not set: $(state_of 1)"
}
# The app's traffic through the first configuration, until it had its handshake.
first_handshake() {
    local _
    for _ in 1 2 3; do
        workload --es tcp 10.77.0.1:80
        if grep -qx "tcp 10.77.0.1:80 pong" <<<"$(workload_log)" && had_handshake; then return 0; fi
        sleep 3
    done
    fail "$1: no handshake in three tries of the workload app's: $(state_of 1)"
}

# 1. A file, through Android's documents screen: the confirmation says what it does and proposes the app it names.
config "$WGLAB_PLAIN" 10.77.0.2 fd77::2 "$WGLAB_PORT" "$WGLAB_PEER_PUBLIC" "IncludedApplications = $WORKLOAD" >"$WORK/wg-import-one.conf"
file_put
network_screen
opens_picker tunnel-add-file || fail "the network screen has no way to add a file, or its button opened nothing in three taps"
# From Downloads itself: what "Recent" lists can come from Android's provider for media, whose documents have no button that deletes them (ADR 0072).
pick_file wg-import-one.conf Downloads
within 20 has_id tunnel-confirm || fail "no confirmation after the file was picked"
shown=$(screen_text)
grep -q "Server: $HOST, port $WGLAB_PORT\." <<<"$shown" || fail "the confirmation does not name the server"
grep -q "10.77.0.2/32, fd77::2/128" <<<"$shown" || fail "the confirmation does not name the addresses"
grep -q 'text="wg-import-one"' <<<"$shown" || fail "the configuration's name is not the file's"
! grep -qF "$WGLAB_PLAIN" <<<"$shown" || fail "the confirmation shows the private key"
# What to compare it with (ADR 0072, decision 5), and, where the button to save lies below the screen, the line that says so.
names_file "$shown" wg-import-one.conf && grep -q 'text="Any app can save a file under any name' <<<"$shown" || fail "the confirmation does not name the file on a line of its own, or does not say that the name proves nothing"
grep -q 'text="Compare the server.\{1,6\}s address with the text on the page' <<<"$shown" || fail "the confirmation does not say what to compare the server's address with"
grep -qE 'resource-id="tunnel-(save|more-below)"' <<<"$shown" || fail "the confirmation's first look has neither its button to save nor the line that more follows"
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
no_file_button "before the first handshake"
workload --es name lab.test --es tcp 10.77.0.1:80 --es udp 10.77.0.1:7
lines=$(workload_log)
grep -qx "resolved lab.test 10.77.0.1" <<<"$lines" || fail "the lookup did not go to the peer's DNS server"
grep -qx "tcp 10.77.0.1:80 pong" <<<"$lines" || fail "TCP did not reach the peer"
grep -qx "udp 10.77.0.1:7 echo" <<<"$lines" || fail "UDP did not reach the peer"
grep -qE "^http 10\.77\.0\.2 " <<<"$(seen peer)" || fail "the peer saw nothing from the configuration's address 10.77.0.2"
[ "$(flows_of "$WORKLOAD_UID" direct)" = 0 ] || fail "the routed app has flows that went directly"
echo "ok: a file picked on the documents screen, confirmed with the app it named, and that app's traffic through it to the peer"

# 1b. The button that deletes the file (ADR 0072, decision 1): it stands now that the configuration had its first handshake,
# and did not before. The file is then gone from Downloads and from MediaStore.
FILE=/sdcard/Download/wg-import-one.conf
file_there() { [ "$(adb shell "[ -e $FILE ] && echo there" </dev/null | tr -d '\r')" = there ]; }
file_gone() { [ "$(adb shell "[ -e $FILE ] || echo gone" </dev/null | tr -d '\r')" = gone ]; }
file_rows() {
    adb shell "content query --uri content://media/external/file --projection _id --where \"_display_name='${FILE##*/}'\"" </dev/null 2>&1 | tr -d '\r' | grep -c '^Row' || true
}
no_file_rows() { [ "$(file_rows)" = 0 ]; }
# What the decision asks to be measured first, said and not judged: the leaves that Android holds for documents, the app that answers for each, and
# what its provider says of it (flag 4 is the one for deleting; a shell that may not ask is told so).
document_leaves() {
    local said address source system row
    said=$(adb shell dumpsys activity permissions </dev/null 2>/dev/null | tr -d '\r' | grep -A4 -E 'UriPermission\{.*/document/' | sed 's/^ */    /' | cut -c1-200 | head -15 || true)
    echo "measure: $1, Android's leaves for documents: ${said:-none}"
    address=$(grep -o 'content://[^ }]*' <<<"$said" | head -1 || true)
    if [ "${2:-}" != asked ] || [ -z "$address" ]; then return 0; fi
    source=$(sed -n 's/.*sourcePkg=\([^ ]*\).*/\1/p' <<<"$said" | head -1)
    system="no system app by Android's list"
    ! grep -qx "package:$source" <<<"$(adb shell pm list packages -s </dev/null | tr -d '\r')" || system="a system app"
    row=$(adb shell "content query --uri '$address' --projection flags:mime_type" </dev/null 2>&1 | tr -d '\r' | grep -v '^ *at ' | head -2 | cut -c1-200 | paste -sd ' ' - || true)
    echo "measure: ${source:-an app not named} answers for it, $system; its provider says: $row"
}
# The button for the file, which asks about it by its name.
asks_about_file() {
    network_screen_near tunnel-file-1
    tap_tag tunnel-file-1 || fail "$1: the configuration had its handshake ($(state_of 1)), and no button for its file stands"
    within 10 has_id tunnel-file-question || fail "$1: the button for the file asks nothing"
    names_file "$(screen_text)" wg-import-one.conf || fail "$1: the question does not name the file"
}
# The same, answered with yes.
deletes_file() {
    asks_about_file "$1"
    tap_id tunnel-file-confirm || fail "$1: the question has no yes"
    within 20 has_id tunnel-file-said-1 || fail "$1: nothing is said of what came of it"
}
rows=$(file_rows)
[ "$rows" != 0 ] || echo "NOT RUN: MediaStore has no row for the file before its deletion, so that none after it says nothing"
file_there || fail "the file was not in Downloads before its deletion: the step proves nothing"
document_leaves "with the file picked and the page open" asked
# Cancel first, and then Back: each keeps the file and its button, and says nothing of a deletion.
for answer in Cancel Back; do
    asks_about_file "the file as it was, $answer"
    if [ "$answer" = Cancel ]; then tap_id tunnel-file-keep || fail "the question about the file has no Cancel"; else adb shell input keyevent KEYCODE_BACK </dev/null; fi
    within 10 gone_id tunnel-file-question || fail "the question about the file stayed after $answer"
    sleep 2
    file_there || fail "$answer at the question deleted the file"
    has_id tunnel-file-1 && gone_id tunnel-file-said-1 || fail "after $answer at the question, the button for the file is gone, or something is said of a deletion"
done
deletes_file "the file as it was"
screen_has "Android says it deleted the file from where you picked it." || fail "the deletion is not said: $(screen_text | grep -o 'text="[^"]*file[^"]*"' | head -3)"
within 10 file_gone || fail "the file is still in Downloads after Android said that it deleted it"
within 10 no_file_rows || fail "MediaStore still lists the file after its deletion"
document_leaves "after the deletion"
has_id tunnel-file-said-1 && gone_id tunnel-file-1 || fail "the button stands after the file was deleted"
echo "ok: the button for the file came with the configuration's first handshake; Cancel and Back at its question kept the file; after the yes it is gone from Downloads and from MediaStore ($rows rows before)"

# 1c. The configuration replaced from a file of the same name, whose button comes with a handshake of its own. That the handshake of the tunnel before does
# not count is PickedFilesTest's: the engine's new tunnel has none by the time the screen is read. Then the file is written anew at the same place, and left alone.
network_screen_near tunnel-replace-1
opens_picker tunnel-replace-1 || fail "the configuration has no way to replace it, or its button opened nothing in three taps"
sleep 3
echo "measure: after the deletion Android's documents screen, as it opens, $(screen_has wg-import-one.conf && echo "still lists the file" || echo "does not list the file"): $(screen_text | grep -o 'text="[^"]\+"' | head -8 | paste -sd ' ' -)"
adb shell input keyevent KEYCODE_BACK </dev/null
sleep 2
# An MTU of its own, so that the engine makes a new tunnel: with the same text it would keep the one it has.
config "$WGLAB_PLAIN" 10.77.0.2 fd77::2 "$WGLAB_PORT" "$WGLAB_PEER_PUBLIC" "MTU = 1390" >"$WORK/wg-import-one.conf"
file_put
replaces_first wg-import-one.conf Downloads
no_file_button "with the configuration replaced and no handshake of its own yet"
first_handshake "the configuration replaced"
adb shell "echo '# written anew' >>$FILE" </dev/null
deletes_file "a file written anew"
screen_has "Not deleted. The file is no longer the one you added" || fail "a file written anew is not said to be another one: $(screen_text | grep -o 'text="[^"]*file[^"]*"' | head -3)"
sleep 2
file_there && grep -q 'written anew' <<<"$(adb shell cat "$FILE" </dev/null)" || fail "a file written anew at the same place was deleted"
document_leaves "with a file left alone and the page open"
adb shell input keyevent KEYCODE_BACK </dev/null
sleep 3
document_leaves "3 s after the page was left ($(grep -q "u0 $PKG/$NETWORK_SCREEN" <<<"$(adb shell dumpsys activity activities </dev/null)" && echo "Android still lists its screen" || echo "its screen is gone"))"
echo "ok: a configuration replaced waited for a handshake of its own, and its file, written anew at the same place meanwhile, was left alone"

# 1d. A file from a place that an installed app offers, and that says it lets it be deleted, as a cloud folder's does: no button, and it stays. The app has an
# authority of its own and is no system app: either would do, and no app but Android's can have Android's authority here. Each alone is PickedFilesTest's.
config "$WGLAB_PLAIN" 10.77.0.2 fd77::2 "$WGLAB_PORT" "$WGLAB_PEER_PUBLIC" "MTU = 1380" >"$WORK/wg-import-own.conf"
workload --es document "$(base64 -w 0 "$WORK/wg-import-own.conf")"
rm -f "$WORK/wg-import-own.conf"
grep -q '^document kept ' <<<"$(workload_log)" || fail "the workload app did not take the file for its own place"
replaces_first wg-import-own.conf "Datapavan workload files"
document_leaves "with a file picked from an app's own place" asked
first_handshake "the configuration from an app's own place"
walk_first_card "the configuration from an app's own place"
[ "$WALKED" = none ] || fail "a file from an installed app's own place has the button that deletes it"
workload --ez document-there true
grep -qx "document there" <<<"$(workload_log)" || fail "the file in the installed app's own place is gone"
echo "ok: a file picked from a place of an installed app's own, which says that it lets it be deleted, has no button and is still there"

# 2. A picture of a QR code, through the photo picker (the documents screen where Android has none for the app's
# request), in the decoder's isolated process.
# An MTU of this run's own, which the confirmation shows, tells this run's picture from any other the picker holds.
MTU=$((1300 + RANDOM % 150))
config "$WGLAB_SECOND" 10.77.0.4 fd77::4 "$WGLAB_PORT2" "$WGLAB_PEER2_PUBLIC" "MTU = $MTU" >"$WORK/two.conf"
picture_put
# The activity manager's lines from here on: the decoder's start below must be this step's, not an older line's.
picker_mark=$(log_mark)
clear_log
network_screen
# No keyboard on the network screen once the confirmation has closed: on Android 11, once a name was typed into it,
# the screen showed the keyboard each time it came to the front, with no field on it (dp-api30, 2026-12-09:
# mShowExplicitlyRequested=true with no served view). The confirmation now asks Android to hide it while the name
# field still has the focus, before it closes (Tunnels.kt, ImportConfirmation); checked on every version, after a
# moment for a keyboard that is still going.
if keyboard_shown; then
    sleep 2
    ! keyboard_shown || fail "the network screen shows the keyboard with no field on it, after the confirmation closed"
fi
opens_picker tunnel-add-picture || fail "the network screen has no way to choose a picture, or its button opened nothing in three taps"
within 20 picker_opened || fail "the network screen's picture button opened no picker"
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
grep -q 'text="If the page where this code was made shows the server.\{1,6\}s address too' <<<"$shown" && ! grep -q 'resource-id="tunnel-file-name"' <<<"$shown" ||
    fail "the confirmation of a picture does not say what to compare, or speaks of a file's name"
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
if within 15 has_id "$CAMERA_SHUTTER"; then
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

no_crash_since "$run_mark" || fail "$(crash_said $? verify-wireguard-import.sh "$PKG")"
echo "ok: no crash"

echo "== WireGuard import checked on the emulator"

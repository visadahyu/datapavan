#!/usr/bin/env bash
# What the two checks of the WireGuard import share (scripts/verify-wireguard-import.sh, the ways in and what comes after; scripts/verify-import-locked.sh, the
# same ways with "Keep nothing on this phone" on): how a file and a picture are put on the phone and picked on Android's own screens, and what is read of
# the network part. Sourced, after adb-ui.sh, by a check that has set PKG, NETWORK_SCREEN, WORKLOAD, WORK and CHECK_DUMPS.
dump() { adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" | tr -d '\r'; }
workload_log() { tag_log DatapavanWorkload; }
device() {
    local seconds=$1
    shift
    timeout "$seconds" adb shell "$@" 2>&1 | tr -d '\r' || true
}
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
# Taps the place $1 in the drawer of the documents screen's roots, and waits until the drawer is away. Where the screen stands at that place already, its
# title beneath the drawer is the same text, and comes first in the dump: a tap there meets the drawer's head, the drawer stays, and the tap
# for the file beneath it meets the drawer too (CI run 53216320618, Android 10).
tap_in_drawer() {
    local bounds previous="" x
    for _ in 1 2 3 4 5; do
        bounds=$(adb shell cat "$DUMP" </dev/null | grep -o "<node[^>]* text=\"$1\"[^>]*>" | tail -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | paste -sd ' ')
        [ -n "$bounds" ] && [ "$bounds" = "$previous" ] && break
        previous=$bounds
        sleep 1
        dump_screen || true
    done
    [ -n "$bounds" ] && [ "$bounds" = "$previous" ] || return 1
    set -- $bounds
    x=$((($1 + $3) / 2))
    adb shell input tap "$x" $((($2 + $4) / 2)) </dev/null
    within 10 drawer_away || echo "  note: \"Open from\", the head of the roots' drawer, is still on the screen 10 s after the tap at $x, $((($2 + $4) / 2))"
}
opens_place() {
    LAST_TAP="the documents screen's Show roots"
    tap_desc "Show roots" || fail "the documents screen has no drawer of its roots"
    within 10 screen_has "$1" || fail "the documents screen's roots have no $1"
    LAST_TAP="the documents screen's $1"
    tap_in_drawer "$1" || fail "the documents screen's $1 could not be opened"
}
drawer_away() { dump_screen && ! screen_text | grep_whole -q 'text="Open from"'; }
# Picks the configuration's file on the documents screen: from where it opened, or from Downloads, as on Android 11 and where the screen opens
# on the folder it was last left in (after a picture from Pictures). With a name $1 and a place $2, that file from that place of the
# roots' drawer, wherever the screen opened.
pick_file() {
    local name=${1:-wg-import-one.conf} place=${2:-Downloads}
    if [ -n "$android_11" ] || [ -n "${2:-}" ] || ! within 20 screen_has "$name"; then
        within 20 has_id com.google.android.documentsui:id/dir_list || has_id com.android.documentsui:id/dir_list ||
            fail "the documents screen did not open"
        opens_place "$place"
        # Android may read its places anew while the drawer is open, and the rows move under the tap: then another place opens (Android 12, the same run).
        within 10 screen_has "$name" || opens_place "$place"
    fi
    within 20 screen_has "$name" || fail "the documents screen does not show the configuration's file"
    if [ -n "$android_11" ]; then
        LAST_TAP="the configuration's file, touched through the emulator's touch screen"
        touch_text "$name" || fail "the configuration's file could not be touched"
    else
        tap_text "$name" || fail "the configuration's file could not be picked"
    fi
}
# Puts the configuration in $WORK/wg-import-one.conf where the documents screen shows it.
file_put() {
    adb push "$WORK/wg-import-one.conf" /sdcard/Download/wg-import-one.conf >/dev/null
    adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/wg-import-one.conf >/dev/null
    rm -f "$WORK/wg-import-one.conf"
}
# The keyboard goes, Back only while it shows: Back without it cancels the confirmation. A screen made anew gives the
# name its focus, and the keyboard, back; a swipe over it would type.
keyboard_away() {
    grep -q "mInputShown=true" <<<"$(adb shell dumpsys input_method | tr -d '\r')" || return 0
    adb shell input keyevent KEYCODE_BACK
    sleep 1
}
# The display as it was, after a check turned it or made it dark.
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
keyboard_shown() { grep -q 'mInputShown=true' <<<"$(adb shell dumpsys input_method </dev/null | tr -d '\r')"; }
# The QR code's picture is drawn with the ZXing jar the app is built with, from Gradle's cache, checked against the
# verification metadata's SHA-256: nothing is downloaded for it.
zxing_jar() {
    local zxing_sum jar
    zxing_sum=$(grep -A2 '<artifact name="core-3.5.4.jar">' "$ROOT/android/gradle/verification-metadata.xml" | sed -n 's/.*sha256 value="\([0-9a-f]*\)".*/\1/p')
    ZXING=""
    for jar in $(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/com.google.zxing/core/3.5.4" -name core-3.5.4.jar 2>/dev/null); do
        [ "$(sha256sum "$jar" | cut -d' ' -f1)" = "$zxing_sum" ] && ZXING=$jar
    done
    [ -n "$ZXING" ] || { echo "THE IMPORT'S CHECK FAILED: ZXing's jar is not in Gradle's cache with its recorded hash; build the app first" >&2; exit 1; }
}
# Puts the configuration in $WORK/two.conf as the picture of its QR code where the picker shows it, and says by what the picker names it: $PICTURE, $taken_at.
picture_put() {
    local taken zone
    # A name of this run's own: the picker keeps what it read of a path, also after the file there was replaced.
    PICTURE=wg-import-two-$RANDOM.png
    java -cp "$ZXING" "$ROOT/scripts/qr-picture/QrPicture.java" "$WORK/two.conf" "$WORK/$PICTURE" 6
    rm -f "$WORK/two.conf"
    adb push "$WORK/$PICTURE" "/sdcard/Pictures/$PICTURE" >/dev/null
    adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/$PICTURE" >/dev/null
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
}
# Where Android has no photo picker for the app's request, PickVisualMedia opens the documents screen for image/*
# instead (the Android 10 and 11 images, seen on dp-api29 and dp-api30 on 2026-12-09), which names each picture by its
# file: there this run's is picked by its name, $PICTURE, in Pictures, where it was put (documents_pick below). The
# screen that opened says which: the documents screen's package, or the photo picker's, whatever its package.
picker=""
picker_opened() {
    picker=$(window_dump_now | sed -n 's/.*mCurrentFocus=Window{[^ ]* [^ ]* \([^/ }]*\)\/.*/\1/p' | head -1)
    [ -n "$picker" ] && [ "$picker" != "$PKG" ]
}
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

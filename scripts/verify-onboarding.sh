#!/usr/bin/env bash
# W9 part 2's emulator check (docs/VPN.md, "Onboarding, the checklist and the tiles"): Advanced's onboarding, its setup
# checklist, the summary notification and the two Quick Settings tiles, in the onboarding shard: CI runs it on the
# Android 15 emulator, and scripts/emulator-shards.sh --avd on the emulators of Android 11 and 17 too before a push.
# Nothing names a real app or server: the other VPN is the lab's own reference observer (lab/gaps-observer), which
# forwards nothing.
#   1. a first start opens onboarding's first step, a tile's tap before the question opens onboarding, nothing is posted;
#      the checklist opened before the question asks for Advanced's code first (W9 part 1's review K1);
#   2. "I'm not sure" asks for Advanced's own code first, shows what it costs, and skips the retention; the summary is off;
#      Home on its screen of costs closes the lock under the profile (review O4), and so does Home after a rotation of
#      a guarded step (review O2);
#   3. "No": the retention is asked; with the lab's VPN up the start step's first tap asks before it takes the slot; the
#      notifications are asked in the start's context (Android 13 and later), a refusal of the VPN consent is said and
#      onboarding goes on to the checklist; with no consent held, the tile's tap asks for it on the network screen, after
#      the unlock (review T2); with consent held and the lab's VPN up, the checklist's notifications button starts nothing
#      and takes no slot (review O1);
#   4. Android 17: the local-network grant is asked from the checklist, with "Now"'s flag that it was asked once;
#   5. the VPN settings, the battery list and "Pause app activity if unused" open;
#   6. "Pause app activity if unused" (Android 12 and later; PermissionController's hibernation job with a threshold of a
#      second, run by hand, never by waiting): a running tunnel is skipped, a stopped Advanced is hibernated, the user's
#      switch off keeps it, as the checklist says;
#   7. the tiles, added and clicked through cmd statusbar: "Datapavan" starts and stops the tunnel, "Pause blocking"
#      pauses blocking for ten minutes and a second tap resumes; a long press's activity opens "Now"; the summary is
#      posted hidden on the lock screen, local only, low, naming no app;
#   8. with a PIN set (locksettings, removed after): the tile shows no count once the screen went off, in its own log and
#      in SystemUI's own text, and a tap on the locked phone stops nothing until the phone is unlocked;
#   9. with the lab's VPN up after it took the slot from Datapavan's, the tile and the network screen's switch start
#      nothing: the screen says what starting would do, and the lab's VPN keeps the slot; with the lab's VPN gone, the
#      slot taken from the last run still has the tile ask first, and the confirmed start clears it (review T2);
#  10. a restart without always-on leaves the tile at "Off until you turn it on" and the checklist's always-on at "needs
#      a look"; always-on with lockdown turned on in Android's VPN settings while the tunnel runs: the tunnel reads both
#      again, and the tile's Off asks first (review T1); then after a reboot: Android starts the tunnel, the tile's
#      Off opens the stop's confirmation, and Android does not start the tunnel again once Advanced stopped it (AOSP's
#      Vpn); the settings cleared and the emulator restarted after, so that no lockdown outlives the check.
#
#   scripts/verify-onboarding.sh [Advanced's debug APK]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT/android/app/build-advanced/outputs/apk/debug/app-debug.apk}"
OBSERVER_APK="$ROOT/build/gaps-observer/gaps-observer.apk"
PKG=org.visadahyu.datapavan.advanced
AUDIT=org.visadahyu.datapavan.MainActivity
NETWORK_SCREEN=org.visadahyu.datapavan.network.MainActivity
SETUP=org.visadahyu.datapavan.network.setup.SetupActivity
SERVICE=org.visadahyu.datapavan.network.NetworkVpnService
TILE=$PKG/org.visadahyu.datapavan.network.tiles.NetworkTile
PAUSE=$PKG/org.visadahyu.datapavan.network.tiles.PauseTile
OBSERVER=org.visadahyu.lab.gapsobserver
CODE=246813
PIN=1111
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

[ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL to the emulator's serial" >&2; exit 2; }
is_emulator || { echo "verify-onboarding.sh runs on an emulator only" >&2; exit 2; }
SDK=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
PIN_SET=""
ALWAYS_ON_SET=""

cleanup() {
    adb shell cmd statusbar collapse >/dev/null 2>&1 || true
    adb shell settings put system user_rotation 0 >/dev/null 2>&1 || true
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    if [ -n "$PIN_SET" ]; then adb shell locksettings clear --old "$PIN" >/dev/null 2>&1 || true; fi
    if [ -n "$ALWAYS_ON_SET" ]; then
        adb shell settings delete secure always_on_vpn_app >/dev/null 2>&1 || true
        adb shell settings put secure always_on_vpn_lockdown 0 >/dev/null 2>&1 || true
    fi
    adb shell device_config delete permissions auto_revoke_unused_threshold_millis2 >/dev/null 2>&1 || true
    adb shell device_config delete permissions auto_revoke_check_frequency_millis >/dev/null 2>&1 || true
    adb shell device_config set_sync_disabled_for_tests none >/dev/null 2>&1 ||
        adb shell device_config set_sync_disabled_for_tests false >/dev/null 2>&1 || true
    adb shell appops set "$PKG" AUTO_REVOKE_PERMISSIONS_IF_UNUSED default >/dev/null 2>&1 || true
    adb shell appops set "$PKG" GET_USAGE_STATS default >/dev/null 2>&1 || true
    remove_tiles "$TILE" "$PAUSE" || echo "note: Quick Settings still list a tile of $PKG after the check: $(adb shell settings get secure sysui_qs_tiles </dev/null | tr -d '\r')" >&2
    adb uninstall "$OBSERVER" >/dev/null 2>&1 || true
    adb shell pm clear "$PKG" >/dev/null 2>&1 || true
}
check_evidence_on cleanup

# Clears the main buffer, where the tiles' own lines are, and marks the time, from which systemui_tile_lines reads the
# system buffer, never cleared with the crash buffer beside it (adb-ui.sh's clear_log).
clear_tile_log() {
    TILE_LOG_MARK=$(log_mark)
    clear_log
}
# SystemUI's own lines for the "Datapavan" tile since the last click (click clears the log), for a failure: whether it
# started the tile's screen (AOSP's CustomTile says "The activity is starting", or why not; ActivityTaskManager's START
# and its background-start verdict), and, from Android 13, its QS logs' creation, clicks and drawn states of the tile.
# In CI run 46373252641 the service took the click after the second reboot and asked SystemUI to open the stop's
# confirmation, and SystemUI still showed the tile "Unavailable" with its panel open, which only these lines can explain
# (docs/ci-flakes.md, 2026-11-30).
systemui_tile_lines() {
    local qs
    echo "SystemUI's lines for the tile:"
    adb logcat -d ${TILE_LOG_MARK:+-T "$TILE_LOG_MARK"} </dev/null 2>/dev/null | tr -d '\r' |
        grep -E "Tile\.CustomTile|TileServices|TileLifecycleManager|START u0 .*$PKG|Background activity launch blocked|Abort background activity" |
        grep -v wellbeing | cut -c19- | tail -8 || true
    qs=$(timeout 30 adb shell dumpsys activity service com.android.systemui/.SystemUIService buffers </dev/null 2>/dev/null | tr -d '\r' || true)
    grep -E "QS(TileList)?Log: .*NetworkTile.*(created|destroyed|removed|clicked|handling|updated)" <<<"$qs" |
        sed "s|$PKG/org.visadahyu.datapavan.network.tiles.||g" | tail -10 || true
}

fail() {
    check_failed "$*"
    echo "ONBOARDING CHECK FAILED: $*" >&2
    echo "the service's lines:" >&2
    dump 2>/dev/null | grep -E '^ *(running|always-on|tiles|summary|blocking )' >&2 || true
    echo "onboarding's file: $(setup_file)" >&2
    echo "the tiles' last lines:" >&2
    tile_log | tail -8 >&2 || true
    systemui_tile_lines >&2 || true
    if adb shell uiautomator dump "$DUMP" >/dev/null 2>&1; then
        echo "On screen:" >&2
        adb shell cat "$DUMP" | grep -o 'text="[^"]\+"' | head -20 >&2 || true
    fi
    adb logcat -d -b crash 2>/dev/null | tail -30 >&2 || true
    exit 1
}
ok() { echo "ok: $*"; }

dump() { adb shell dumpsys activity service "$PKG/$SERVICE" "$@" </dev/null | tr -d '\r'; }
running() { grep -q '^ *running true$' <<<"$(dump 2>/dev/null)"; }
stopped() { ! running; }
setup_file() { adb shell run-as "$PKG" cat no_backup/setup </dev/null 2>/dev/null | tr -d '\r' | paste -sd ' ' -; }
tile_log() { tag_log DatapavanTile; }
last_tile() { tile_log | grep "^tile $1 state" | tail -1; }
# The window with the focus, as "package/class", from the window manager's dump, which Android 11 to 17 all print
# (adb-ui.sh's resumed_and_focused reads topResumedActivity, which Android 11's dump lacks).
focused() { window_dump_now | sed -n 's/.*mCurrentFocus=Window{[^ ]* [^ ]* \([^ }]*\)}.*/\1/p' | head -1; }
top_is() { [ "$(focused)" = "$1" ]; }
# Presses Back and waits until the window $1 has the focus.
back_to_window() {
    adb shell input keyevent KEYCODE_BACK </dev/null
    within "${2:-15}" top_is "$1"
}
# Whether the VPN that runs is the package $1's: Android names a VPN's owner in its network's dump, as OwnerUid from
# Android 11 on and as EstablishingAppUid on Android 10 (vpn_owner_pattern; 2026-12-09, seen on dp-api29); Android 12 and
# later also in dumpsys vpn_management, which Android 11 has not.
vpn_owner_is() { vpn_is_up "$1"; }
summary_posted() { grep -q "id=7301" <<<"$(adb shell dumpsys notification --noredact </dev/null | tr -d '\r' | grep "pkg=$PKG")"; }

# Types the code into the field tagged $1, as verify-profile.sh does.
type_into() {
    tap_id "$1" || fail "no field $1 on the screen"
    sleep 1
    adb shell input text "$2"
    adb shell input keyevent KEYCODE_ESCAPE >/dev/null 2>&1 || true
}
# Opens Advanced's own lock with the code.
unlock_app() {
    type_into lock-code "$CODE"
    tap_id lock-open || fail "no button to open Advanced's lock"
}
# Turns the screen to $1 quarter-turns (0 or 1), so that the screen on top is made again.
rotate() {
    adb shell settings put system accelerometer_rotation 0 </dev/null
    adb shell settings put system user_rotation "$1" </dev/null
    sleep 4
}
# Leaves the screen with Home and opens onboarding again: under the profile, the lock asks for the code.
home_and_back() {
    adb shell input keyevent KEYCODE_HOME
    sleep 3
    adb shell am start -n "$PKG/$SETUP" >/dev/null </dev/null
}
# The lab's own VPN, up with its slot; and gone.
observer_up() {
    adb shell appops set "$OBSERVER" ACTIVATE_VPN allow </dev/null
    adb shell am start -n "$OBSERVER/.GapsObserver" --es routes lab --es apps every >/dev/null </dev/null
    within 20 vpn_owner_is "$OBSERVER" || fail "the lab's VPN did not come up: $VPN_READ"
}
observer_gone() { vpn_is_down "$OBSERVER"; }
observer_down() {
    adb shell am force-stop "$OBSERVER" </dev/null
    within 20 observer_gone || fail "the lab's VPN did not go: $VPN_READ"
}
tile_said() { grep -q "$1" <<<"$(tile_log)"; }
# SystemUI's own drawing of "Datapavan" in the open panel, read from its node ("Datapavan, On, ..."): 0 where it shows a
# state its service drew, 1 while it shows the tile "Unavailable", 2 where no such node is on the screen (another page
# of the panel, or an Android that names it otherwise), where nothing can be read.
tile_in_panel() {
    local xml
    fresh_dump || return 2
    xml=$(adb shell cat "$DUMP" </dev/null 2>/dev/null)
    grep -q '="Datapavan, Unavailable' <<<"$xml" && return 1
    grep -q '="Datapavan, ' <<<"$xml" && return 0
    return 2
}
# The page of the open panel SystemUI shows, as its page indicator says it ("Page 3 of 3"), or nothing where it shows one
# page alone or none can be read; from the last dump.
panel_page() { adb shell cat "$DUMP" </dev/null 2>/dev/null | grep -oE 'content-desc="Page [0-9]+ of [0-9]+"' | head -1 | sed 's/content-desc="//; s/"$//' || true; }
# The "Datapavan" tile's node on the open panel, from a dump of it: on the page SystemUI shows, else on the panel's first
# page, the panel closed and opened again at most twice, else on the page it is on, the panel's pager swiped a page at a
# time, first back to the first page and then on to the last, each page read once it shows, twelve readings in all.
# Datapavan's two tiles stand at the panel's first places (SystemUI's own record of the panel, positions 0 and 1), and
# yet on CI's Android 14 the locked panel showed "Page 3 of 3" (run 50533802716) and "Page 2 of 3" (run 51647120277).
# SystemUI scrolls it there by itself: half a second after the panel opened with a tile in it that is new to SystemUI, it
# scrolls to the last page in 750 ms and stays there (AOSP's QSTileRevealController and PagedTileLayout.startTileReveal,
# android14-release; in the second run's log the scroll runs from 0.53 to 1.33 s after the panel opened, before any
# swipe). It does so once for a new tile, and closing the panel puts it back to its first page (QSPanel.setExpanded).
# Twelve swipes back did not reach the first page in that run, so swiping is the last resort, and each page read is said.
datapavan_tile_node() {
    local xml node page pages pager y left right back=1 look
    for look in $(seq 1 12); do
        xml=$(adb shell cat "$DUMP" </dev/null 2>/dev/null | tr '>' '\n')
        node=$(grep -E 'text="Datapavan, |content-desc="Datapavan"' <<<"$xml" | head -1 || true)
        [ -n "$node" ] && { echo "$node"; return 0; }
        page="" pages=""
        read -r page pages < <(grep -oE 'content-desc="Page [0-9]+ of [0-9]+"' <<<"$xml" | head -1 | grep -oE '[0-9]+' | tr '\n' ' ') || true
        [ -n "$pages" ] && [ "$pages" -gt 1 ] || return 1
        echo "  note: the panel shows page $page of $pages, with no Datapavan tile on it (look $look)" >&2
        if [ "$look" -le 2 ]; then
            panel
            dump_screen >/dev/null || return 1
            continue
        fi
        [ "$page" -gt 1 ] || back=""
        [ -n "$back" ] || [ "$page" -lt "$pages" ] || return 1
        pager=$(grep 'resource-id="com.android.systemui:id/qs_pager"' <<<"$xml" | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ')
        [ -n "$pager" ] || return 1
        set -- $pager
        y=$((($2 + $4) / 2))
        left=$(($1 + ($3 - $1) / 6))
        right=$(($3 - ($3 - $1) / 6))
        # Back towards the first page, the finger moves to the right; on towards the last, to the left.
        if [ -n "$back" ]; then
            adb shell input swipe "$left" "$y" "$right" "$y" 300 </dev/null
        else
            adb shell input swipe "$right" "$y" "$left" "$y" 300 </dev/null
        fi
        sleep 1
        dump_screen >/dev/null || return 1
    done
    return 1
}
# Opens the panel until SystemUI shows the "Datapavan" tile as its service drew it. After a boot, Android 15's SystemUI
# can create its tiles twice (its QS log says "Tile C(...NetworkTile) created" twice, with no destruction between), and
# the service, bound for the first tile while the panel showed it, keeps that tile's token for the second: Android hands
# a bound service's binder to the next bind without calling onBind again. The panel then shows the tile "Unavailable"
# whatever the service draws (AOSP's TileServiceManager keeps its bind pending until the service draws with its token),
# and the service's startActivityAndCollapse lands on the first tile, which had no click ("Launching activity before
# click"), so nothing opens: CI run 46373252641, and reproduced on dp-api35-ci with the panel held open across the
# second creation (docs/ci-flakes.md, 2026-11-30). Opening the panel again at once can leave it so for minutes; closed
# past SystemUI's unbind delay (TileServiceManager.UNBIND_DELAY, 30 s), the service goes, and the next opening binds a
# new one with the shown tile's token. A user taps the tile once it shows its state, and so does the check: while
# SystemUI shows the tile "Unavailable" for 10 s, the panel closes for 35 s and opens again, at most three times, and the
# check fails as that otherwise. A look that finds no such node says nothing yet: the panel may not be drawn. Only an
# opening whose every look found none ends the wait, for the panel's other pages and for an Android that names the tile
# otherwise. On CI run 51376831548 the first look after the boot found none, and the click went out at once, half a second
# after SystemUI had created the tile for the second time.
panel_shows_tile() {
    local round state unavailable
    for round in 1 2 3; do
        panel
        unavailable=""
        for _ in $(seq 1 10); do
            state=0
            tile_in_panel || state=$?
            [ "$state" != 0 ] || return 0
            [ "$state" != 1 ] || unavailable=yes
            sleep 1
        done
        [ -n "$unavailable" ] || return 0
        echo "  note: SystemUI shows the Datapavan tile Unavailable (opening $round of the panel); it closes for 35 s" >&2
        adb shell cmd statusbar collapse </dev/null >/dev/null
        sleep 35
    done
    return 1
}
# A click on "Datapavan" that its service saw, once SystemUI shows the tile (panel_shows_tile; 2 where it never did): after
# a boot SystemUI binds the tile only as the panel shows it, and a click sent before that is dropped (seen on the Android
# 17 emulator), so it is sent again only while none was seen.
click_network_seen() {
    for _ in 1 2 3; do
        panel_shows_tile || return 2
        clear_tile_log
        adb shell cmd statusbar click-tile "$TILE" </dev/null >/dev/null
        sleep 4
        tile_said '^tile network click' && return 0
    done
    return 1
}
# Whether Android's list of Quick Settings tiles (the secure setting sysui_qs_tiles) names the tile $1.
tile_listed() { grep -qF "custom($1)" <<<"$(adb shell settings get secure sysui_qs_tiles </dev/null | tr -d '\r')"; }
# Adds the tiles named to Quick Settings, each once Android's list names the one before. Android 10's SystemUI adds a
# tile to its own copy of the list, which it takes again from the setting only after it saw its own write there
# (AOSP's QSTileHost.addTile): a second add-tile sent at once wrote a list without the first tile. The pause tile alone
# was then in the panel, and the "Datapavan" tile's service never saw step 1's tap (2026-12-09, seen on dp-api29:
# sysui_qs_tiles named only the pause tile). There each tile is waited for in the list, added again while it is not,
# and the step fails if it never is; from Android 11 on, add-tile is sent as before.
add_tiles() {
    local tile
    for tile in "$@"; do
        adb shell cmd statusbar add-tile "$tile" </dev/null >/dev/null
        sdk_below 30 || continue
        within 10 tile_listed "$tile" || return 1
    done
    sdk_below 30 || return 0
    for _ in 1 2 3; do
        for tile in "$@"; do
            tile_listed "$tile" || { adb shell cmd statusbar add-tile "$tile" </dev/null >/dev/null; sleep 2; }
        done
        for tile in "$@"; do tile_listed "$tile" || continue 2; done
        return 0
    done
    return 1
}
# Removes the tiles named from Quick Settings, each once the list no longer names the one before, sent again while it
# still does, at most three times. A tile left in the list keeps SystemUI binding its service, which starts the network
# part's process: on dp-api34 (2026-12-17) the pause tile's service started it right after this check, and the next
# check of the shard, verify-own-copy.sh, found the network part running where it must not ("Start proc ...:network for
# service ...PauseTile"). Removals sent at once can be lost as additions are on Android 10 (add_tiles).
remove_tiles() {
    local tile
    for _ in 1 2 3; do
        for tile in "$@"; do
            tile_listed "$tile" || continue
            adb shell cmd statusbar remove-tile "$tile" </dev/null >/dev/null 2>&1 || true
            within 5 sh -c "! adb shell settings get secure sysui_qs_tiles </dev/null | tr -d '\r' | grep -qF 'custom($tile)'" || true
        done
        for tile in "$@"; do tile_listed "$tile" && continue 2; done
        return 0
    done
    return 1
}
reads_lockdown() { grep -q '^ *always-on true lockdown true' <<<"$(dump)"; }
# The network part's state preferences (TunnelState), which the service's dump cannot show once it stopped.
state_file() { adb shell run-as "$PKG" cat shared_prefs/network_state.xml </dev/null 2>/dev/null | tr -d '\r'; }
# Taps the settings button of the row titled $1 in Android's VPN settings: the button whose middle is nearest the
# title's, from the screen's dump.
tap_gear_of() {
    local xy
    dump_screen || return 1
    xy=$(adb shell cat "$DUMP" </dev/null | python3 -I -c '
import re, sys
nodes = re.findall(r"<node [^>]*>", sys.stdin.read())
def box(node):
    m = re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", node)
    return tuple(map(int, m.groups())) if m else None
titles = [box(n) for n in nodes if ("text=\"%s\"" % sys.argv[1]) in n and box(n)]
gears = [box(n) for n in nodes if "id/settings_button" in n and box(n)]
pairs = [(abs((t[1] + t[3]) / 2 - (g[1] + g[3]) / 2), g) for t in titles for g in gears]
pairs = [p for p in pairs if p[0] < 160]
if pairs:
    g = min(pairs)[1]
    print((g[0] + g[2]) // 2, (g[1] + g[3]) // 2)
' "$1")
    [ -n "$xy" ] || return 1
    # shellcheck disable=SC2086
    adb shell input tap $xy
}
# Turns on the switch titled $1 on Android's settings page on screen, and answers Android's confirmation if it asks.
settings_switch_on() {
    tap_text "$1" || fail "Android's VPN page has no \"$1\""
    sleep 2
    if has_id android:id/button1; then tap_id android:id/button1; sleep 2; fi
}
# Taps a button of Android's own dialog by its resource id, waiting for it.
tap_android() { within 20 has_id "$1" || fail "Android's dialog did not show $1"; tap_id "$1"; }
first_start() {
    adb shell input keyevent KEYCODE_WAKEUP
    adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
    adb shell cmd locale set-app-locales "$PKG" --locales en >/dev/null 2>&1 || true
    adb shell am force-stop "$PKG"
    # Android 14 killed the process started for the new screen while it removed the old task, after a clear (CI run
    # 49556583015: the splash stayed with no process): the old screens are let go first (adb-ui.sh's old_screens_gone).
    old_screens_gone "$PKG"
    adb shell am start -n "$PKG/$AUDIT" >/dev/null </dev/null
}
# Quick Settings opened afresh: the tiles are not active ones, so SystemUI binds them, and takes their clicks, while it
# shows them, and they draw from the phone's state as it opens.
panel() {
    adb shell cmd statusbar collapse </dev/null >/dev/null
    sleep 1
    adb shell cmd statusbar expand-settings </dev/null >/dev/null
    sleep 3
}
click() {
    panel
    clear_tile_log
    adb shell cmd statusbar click-tile "$1" </dev/null >/dev/null
    sleep 4
}
reboot_and_unlock() {
    # A restart empties the crash buffer: a crash before it is read now.
    no_crash_since "$run_mark" || fail "$(crash_said $? verify-onboarding.sh "$PKG"), before a restart"
    # Android keeps its app-ops in memory and writes them 30 minutes after a change, or when it shuts down, as a user's
    # restart from the power menu does; `adb reboot` stops it without that shutdown. On the Android 14 emulator, booted
    # fresh for the shard, nothing had been written then, and the boot after it read "No existing app ops
    # /data/system/appops.xml; starting empty": the VPN consent the check gave lapsed, and step 10's start met Android's
    # consent dialog (dp-api34, 2026-12-15 and 2026-12-17). They are written first, as a user's restart writes them.
    adb shell cmd appops write-settings </dev/null >/dev/null 2>&1 || adb shell appops write-settings </dev/null >/dev/null 2>&1 ||
        fail "Android's app-ops could not be written before the restart"
    adb shell sync
    adb reboot
    sleep 20
    timeout 300 adb wait-for-device
    for _ in $(seq 1 120); do
        [ "$(adb shell getprop sys.boot_completed </dev/null 2>/dev/null | tr -d '\r')" = 1 ] && break
        sleep 2
    done
    sleep 5
    for _ in 1 2 3; do
        adb shell input keyevent KEYCODE_WAKEUP
        adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
        sleep 3
        grep -q 'RUNNING_UNLOCKED' <<<"$(adb shell dumpsys user </dev/null | tr -d '\r')" && { home_settled; return 0; }
    done
    fail "the emulator did not unlock after its reboot"
}

"$ROOT/lab/gaps-observer/build.sh" >/dev/null
# The device's time before the install: a crash of the app from here on, across the restarts too, fails the check.
run_mark=$(log_mark)
adb install -r "$APK" >/dev/null
clear_data "$PKG" || fail "the data of $PKG was not cleared"
adb uninstall "$OBSERVER" >/dev/null 2>&1 || true
adb install "$OBSERVER_APK" >/dev/null

echo "== 1. a first start opens onboarding"
first_start
within 30 has_id setup-what || fail "Advanced's first start did not open onboarding's first step"
# The window's focus comes a moment after the screen draws: on CI's Android 14 (run 50034443557, the page about this copy
# run before, Basic's screen in front) onboarding was resumed and drawn, and its window took the focus 1.1 s after it was
# resumed, after a single read had found it elsewhere. Waited for, at most 10 s, and named.
within 10 top_is "$PKG/$SETUP" || fail "onboarding is not the screen on top at the first start (the focus: $(focused))"
summary_posted && fail "a summary was posted before the question"
add_tiles "$TILE" "$PAUSE" ||
    fail "Android's Quick Settings list does not name both tiles after they were added: $(adb shell settings get secure sysui_qs_tiles </dev/null | tr -d '\r')"
adb shell input keyevent KEYCODE_HOME
# The tile was added a moment ago, and SystemUI can show it "Unavailable" while it binds the tile's service: a tap then
# lands on no click ("Launching activity before click"; CI run 46981266974, docs/ci-flakes.md, 2026-12-02). It is
# tapped once SystemUI shows it as its service drew it, as after step 10's reboot.
seen=0
click_network_seen || seen=$?
[ "$seen" != 2 ] ||
    fail "SystemUI showed the Datapavan tile Unavailable at each of three openings of the panel before the question, 35 s apart"
[ "$seen" = 0 ] || fail "the tile's service saw no tap before the question: $(tile_log | tail -2)"
grep -q '^tile network click ONBOARDING' <<<"$(tile_log)" || fail "a tap before the question did not choose onboarding: $(tile_log | tail -2)"
within 15 has_id setup-what || fail "a tap of the tile before the question did not open onboarding"
grep -qE '^tile network state .* subtitle (Off|On)$' <<<"$(last_tile network)" || fail "the tile drew more than its state before the question: $(last_tile network)"
ok "onboarding at the first start and from the tile, nothing posted"
# The checklist, which the audit's settings open too, is a network screen as the others are: before the question it asks
# for Advanced's code first, as they do (W9 part 1's review K1); only onboarding's first two steps are outside the lock.
adb shell am force-stop "$PKG" </dev/null
old_screens_gone "$PKG"
adb shell am start -n "$PKG/$SETUP" --ez checklist true >/dev/null </dev/null
within 15 has_id lock-set-code || fail "the checklist before the question did not ask for Advanced's code first"
has_id setup-checklist && fail "the checklist showed before the question, around the lock"
first_start
within 30 has_id setup-what || fail "onboarding's first step did not show again after the checklist's check"
ok "the checklist before the question asks for Advanced's code first"

echo "== 2. \"I'm not sure\": the code first, its costs, no retention, the summary off"
tap_id setup-next || fail "no Next on the first step"
within 15 has_id setup-profile || fail "the question did not follow the first step"
choose_answer unsure || fail "no answer I'm not sure"
tap_last_id profile-question-continue || fail "no Continue under the question"
within 15 has_id lock-set-code || fail "I'm not sure with no code did not ask for Advanced's code first"
[ "$(adb shell run-as "$PKG" cat no_backup/profile </dev/null 2>/dev/null | tr -d '\r')" != on ] || fail "the switch turned on before the code was set"
type_into lock-set-code "$CODE"
type_into lock-set-again "$CODE"
tap_id lock-set-save || fail "no button to set the code"
# The screen after "I'm not sure" is read by its first line: its Continue sits below its costs and decision 8's limits,
# which W9 part 3 put there, off the screen until it is scrolled to.
unsure_shown() { screen_has "When you are not sure, Datapavan keeps nothing"; }
within 30 unsure_shown || fail "the screen after I'm not sure did not show"
[ "$(adb shell run-as "$PKG" cat no_backup/profile </dev/null | tr -d '\r')" = on ] || fail "I'm not sure did not turn the switch on"
# Review O4: the screen of costs, whose switch turns the profile off, is behind the lock from the answer's storing on:
# Home there closes the lock under the profile, and onboarding asks for the code on its return.
home_and_back
within 15 has_id lock-code || fail "Home on the screen after I'm not sure left Advanced's lock open"
unsure_shown && fail "the screen after I'm not sure showed around the lock"
unlock_app
within 20 has_id setup-profile || fail "the question did not show again once the lock was open"
choose_answer unsure || fail "no answer I'm not sure the second time"
tap_last_id profile-question-continue || fail "no Continue the second time"
within 30 unsure_shown || fail "the screen after I'm not sure did not show the second time"
ok "Home on the screen after I'm not sure closed the lock"
tap_last_id profile-unsure-continue || fail "no way on from the screen after I'm not sure"
within 30 has_id setup-tool || fail "the profile on did not go on to the tool's step"
# Review O2: a rotation of a guarded step hands its count over to the screen made again, so that Home after it still
# closes the lock under the profile.
rotate 1
within 20 has_id setup-tool || fail "the tool's step did not come back after a rotation"
rotate 0
within 20 has_id setup-tool || fail "the tool's step did not come back after the rotation back"
home_and_back
within 15 has_id lock-code || fail "Home after a rotation of a guarded onboarding step left Advanced's lock open"
unlock_app
within 20 has_id setup-tool || fail "the tool's step did not show once the lock was open"
ok "a rotation of a guarded step, then Home: the lock closed"
grep -q 'summary=off' <<<"$(setup_file)" || fail "the summary is not off under the profile: $(setup_file)"
grep -q 'retention' <<<"$(setup_file)" && fail "the retention was passed under the profile: $(setup_file)"
ok "the code first, the retention skipped, the summary off: $(setup_file)"

echo "== 3. \"No\": the retention, the notifications in the start's context, a consent refused"
clear_data "$PKG" || fail "the data of $PKG was not cleared"
# No VPN consent held, as on a phone where Advanced was never started: Android's dialog asks.
adb shell appops set "$PKG" ACTIVATE_VPN ignore </dev/null
[ "$SDK" -lt 33 ] || adb shell pm revoke "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
first_start
onboard_no() {
    within 30 has_id setup-what || fail "onboarding did not open after a clear"
    tap_id setup-next
    within 15 has_id setup-profile || fail "the question did not show"
    choose_answer no || fail "no answer No"
    tap_last_id profile-question-continue || fail "no Continue"
    within 15 has_id setup-retention || fail "No did not ask the retention"
    tap_id setup-retention-1 || fail "no choice of one day"
    scroll_to_id setup-next && tap_id setup-next || fail "no Next under the retention"
    within 30 has_id setup-tool-found || fail "the tool's step did not say what it found"
    scroll_to_id setup-next && tap_id setup-next || fail "no Next on the tool's step"
    within 15 has_id setup-start || fail "the start did not follow the tool's step"
}
onboard_no
grep -q 'summary=on' <<<"$(setup_file)" || fail "No with the switch left on did not keep the summary on: $(setup_file)"
# What the summary may say of the microphone and the cameras is a yes of its own, never given by leaving a switch as it was (ADR 0060).
if grep -qE '^(sensors|events)=' <<<"$(setup_file)"; then fail "a yes on the sensors that nobody gave: $(setup_file)"; fi
# Another VPN up as the start step shows (the claims review's minor): its first tap says so and waits for a second.
observer_up
tap_id setup-start-button || fail "no start button"
within 15 has_id other-vpn-confirm || fail "the start step with the lab's VPN up did not ask before taking its slot"
has_id other-vpn-up || fail "the start step's ask does not say that another VPN is on"
vpn_still_up "$OBSERVER" || fail "the start step's first tap took the lab's VPN's slot: $VPN_READ"
adb shell input keyevent KEYCODE_BACK
# The dialog is a window of its own; the step's words under it are read once it is gone.
within 15 has_id setup-other-vpn || fail "the start step does not say that another VPN is on"
observer_down
ok "the start step's first tap with the lab's VPN up asked first"
tap_id setup-start-button || fail "no start button"
if [ "$SDK" -ge 33 ]; then
    # Refused once, so that Android asks again from the checklist's button below.
    within 20 has_id com.android.permissioncontroller:id/permission_deny_button || fail "the start did not ask for notifications"
    tap_id com.android.permissioncontroller:id/permission_deny_button
fi
tap_android android:id/button2
within 15 has_id setup-refused || fail "a refused consent was not said"
tap_id setup-skip || fail "no Not now after the refusal"
within 15 has_id setup-checklist || fail "onboarding did not go on to the checklist after the refusal"
grep -q 'start' <<<"$(setup_file)" || fail "onboarding is not done after Not now: $(setup_file)"
ok "the retention asked, the notifications in context, the refusal said, the checklist after it"
# Review T2: the tile decides a start without VpnService.prepare and prepares only after the unlock; with no consent
# held, the network screen asks for it.
adb shell input keyevent KEYCODE_HOME
click "$TILE"
tile_said '^tile network click START' || fail "the tile's tap with no consent held was not a start: $(tile_log | tail -2)"
within 15 tile_said '^tile network unlocked CONSENT' || fail "after the unlock, the tile did not find the consent missing: $(tile_log | tail -2)"
within 20 has_id android:id/button2 || fail "the tile's start with no consent held did not ask for it: $(focused)"
tap_id android:id/button2
stopped || fail "the tunnel started with no consent"
adb shell input keyevent KEYCODE_HOME
ok "with no consent held, the tile asked for it after the unlock"
# Review O1: the checklist's notifications button asks Android's dialog alone. With consent held and the lab's VPN up,
# it starts nothing and takes no slot. Android 13 and later only: before, notifications need no grant, and the
# checklist offers no button.
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
if [ "$SDK" -ge 33 ]; then
    observer_up
    adb shell am start -n "$PKG/$SETUP" --ez checklist true >/dev/null </dev/null
    within 20 has_id setup-checklist || fail "the checklist did not open"
    tap_whole_id setup-notifications || fail "the checklist offers no notifications button"
    sleep 3
    if has_id com.android.permissioncontroller:id/permission_allow_button; then
        tap_id com.android.permissioncontroller:id/permission_allow_button
    else
        # Android's notification settings for Advanced, where it asks no more.
        back_to_window "$PKG/$SETUP" 15 || fail "Back from the notification settings did not return to the checklist: $(focused)"
    fi
    sleep 5
    stopped || fail "the checklist's notifications button started Datapavan"
    vpn_still_up "$OBSERVER" || fail "the checklist's notifications button took the lab's VPN's slot: $VPN_READ"
    observer_down
    adb shell input keyevent KEYCODE_HOME
    ok "the checklist's notifications button took no slot"
else
    echo "skipped: Android $SDK asks no notifications grant, and the checklist offers no button"
fi
# The checklist again, for the steps that follow.
adb shell am start -n "$PKG/$SETUP" --ez checklist true >/dev/null </dev/null
within 20 has_id setup-checklist || fail "the checklist did not open again"

echo "== 4. the local network, Android 17"
if [ "$SDK" -ge 37 ]; then
    tap_whole_id setup-local-network || fail "the checklist offers no local-network grant"
    within 15 has_id com.android.permissioncontroller:id/grant_dialog || fail "Android was not asked for the local-network grant"
    tap_id com.android.permissioncontroller:id/permission_deny_button || adb shell input keyevent KEYCODE_BACK
    sleep 2
    grep -q 'name="asked_local_network" value="true"' <<<"$(adb shell run-as "$PKG" cat shared_prefs/now_screen.xml </dev/null | tr -d '\r')" ||
        fail "the checklist's ask did not set Now's flag that Android was asked once"
    ok "the grant asked once, the flag shared with Now"
else
    echo "skipped: Android $SDK has no local-network grant"
fi

echo "== 5. the VPN settings, the battery list and Pause app activity if unused open"
for item in setup-vpn-settings setup-battery-list setup-unused; do
    # "Pause app activity if unused" is offered from Android 12: Android 11's takes back only runtime permissions.
    if [ "$item" = setup-unused ] && [ "$SDK" -lt 31 ]; then continue; fi
    # Tapped once it is whole on the screen: on CI runs 51631735068 and 51668848340 (Android 10) the list's foot showed the
    # top 15 pixels of the button alone, and three taps at the middle of that strip opened nothing. Where the checklist
    # still stands after a tap, the item is looked for and tapped again: the list grows while it reads the phone.
    for try in 1 2 3; do
        tap_whole_id "$item" || fail "the checklist has no $item, or it could not be tapped"
        sleep 3
        case $(focused) in "$PKG"/*) echo "  note: $item opened nothing on try $try" >&2 ;; *) break ;; esac
    done
    case $(focused) in
        com.android.settings/* | com.google.android.permissioncontroller/* | com.android.permissioncontroller/*) ;;
        *) fail "$item opened $(focused), not Android's settings" ;;
    esac
    back_to_window "$PKG/$SETUP" 15 || fail "Back from $item did not return to the checklist: $(focused)"
done
ok "Android's VPN, battery and unused-app settings open from the checklist"

allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
[ "$SDK" -lt 33 ] || adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
[ "$SDK" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK

echo "== 6. Pause app activity if unused: Android exempts no VPN app"
if [ "$SDK" -ge 31 ]; then
    CONTROLLER=$(adb shell pm list packages </dev/null | tr -d '\r' | sed -n 's/^package:\(com\(\.google\)\{0,1\}\.android\.permissioncontroller\)$/\1/p' | head -1)
    [ -n "$CONTROLLER" ] || fail "no permission controller on this emulator"
    hibernation_run() {
        # The job skips its first run after it was scheduled (HibernationPolicy's SKIP_NEXT_RUN): run it three times.
        for _ in 1 2 3; do
            adb shell cmd jobscheduler run -f "$CONTROLLER" 2 </dev/null >/dev/null
            sleep 8
        done
        adb shell cmd app_hibernation get-state "$PKG" </dev/null | tr -d '\r'
    }
    # Google Play services' DeviceConfig sync can rewrite every namespace at once in the middle of this step, the
    # permissions one included, which puts the threshold back and hibernates nothing: seen twice on dp-api35-ci on
    # 2026-11-30, RescueParty's "updated namespace" for every namespace within a second, between the puts and the job's
    # runs, then "Done hibernating apps []". The sync stays off until the next reboot (step 10's reboots, or cleanup).
    if [ "$SDK" -ge 33 ]; then
        adb shell device_config set_sync_disabled_for_tests until_reboot </dev/null ||
            echo "  note: DeviceConfig's sync could not be turned off" >&2
    else
        adb shell device_config set_sync_disabled_for_tests true </dev/null >/dev/null 2>&1 ||
            echo "  note: DeviceConfig's sync could not be turned off" >&2
    fi
    adb shell device_config put permissions auto_revoke_unused_threshold_millis2 1000 </dev/null
    adb shell device_config put permissions auto_revoke_check_frequency_millis 1000 </dev/null
    adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null </dev/null
    within 30 running || fail "the tunnel did not start for the hibernation run"
    adb shell input keyevent KEYCODE_HOME
    sleep 3
    [ "$(hibernation_run)" = false ] || fail "a running tunnel's app was hibernated"
    running || fail "the hibernation run stopped the running tunnel"
    adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez stop true >/dev/null </dev/null
    within 20 stopped || fail "the tunnel did not stop"
    adb shell input keyevent KEYCODE_HOME
    adb shell am force-stop "$PKG"
    sleep 3
    [ "$(hibernation_run)" = true ] || fail "Advanced, stopped and unused, was not hibernated: a VPN app is not exempt"
    adb shell cmd app_hibernation set-state "$PKG" false </dev/null
    adb shell appops set "$PKG" AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore </dev/null
    [ "$(hibernation_run)" = false ] || fail "the user's switch off did not keep Advanced from hibernation"
    adb shell device_config delete permissions auto_revoke_unused_threshold_millis2 </dev/null >/dev/null
    adb shell device_config delete permissions auto_revoke_check_frequency_millis </dev/null >/dev/null
    adb shell device_config set_sync_disabled_for_tests none </dev/null >/dev/null 2>&1 || true
    adb shell am start -n "$PKG/$NETWORK_SCREEN" >/dev/null </dev/null
    within 20 has_id setup-open || fail "the network screen has no way to the checklist"
    tap_id setup-open
    within 20 has_id setup-checklist || fail "the network screen's way in did not open the checklist"
    scroll_to_id_from_top setup-unused-off || fail "the checklist does not say that Pause app activity if unused is off"
    adb shell appops set "$PKG" AUTO_REVOKE_PERMISSIONS_IF_UNUSED default </dev/null
    ok "a running tunnel skipped, a stopped Advanced hibernated, the user's switch keeps it, the checklist says so"
else
    echo "skipped: Android $SDK revokes only runtime permissions, of which Advanced has none there"
fi

echo "== 7. the tiles"
adb shell am force-stop "$PKG"
click "$TILE"
within 30 running || fail "the Datapavan tile did not start the tunnel: $(tile_log | tail -2)"
grep -q '^tile network click START' <<<"$(tile_log)" || fail "the tile's tap was not a start"
click "$TILE"
within 20 stopped || fail "the Datapavan tile did not stop the tunnel"
adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null </dev/null
within 30 running || fail "the tunnel did not start again"
dump blocking-set on >/dev/null
click "$PAUSE"
paused=$(dump | sed -n 's/^ *blocking on paused-ms \([0-9]*\) .*/\1/p')
[ "${paused:-0}" -gt 590000 ] && [ "$paused" -le 600000 ] || fail "the pause tile did not pause blocking for ten minutes: ${paused:-none}"
grep -q 'subtitle Paused, 10 minutes left' <<<"$(last_tile pause)" || fail "the pause tile does not count ten minutes: $(last_tile pause)"
click "$PAUSE"
[ "$(dump | sed -n 's/^ *blocking on paused-ms \([0-9]*\) .*/\1/p')" = 0 ] || fail "a second tap did not resume blocking"
dump blocking-set off >/dev/null
adb shell cmd statusbar collapse >/dev/null
# A long press: SystemUI resolves the activity of the tile's package that answers QS_TILE_PREFERENCES (with no default
# category, which am start would add) and starts it by its name with that action, as adb does here.
adb shell am start -a android.service.quicksettings.action.QS_TILE_PREFERENCES \
    -n "$PKG/org.visadahyu.datapavan.network.tiles.TilePreferencesActivity" >/dev/null </dev/null
within 15 top_is "$PKG/org.visadahyu.datapavan.network.NowActivity" || fail "a long press's activity did not open Now: $(focused)"
adb shell input keyevent KEYCODE_BACK
# Without usage access the apps' states are not known, and the summary says nothing of what they sent; nor of the microphone and the
# cameras, which needs a yes of its own that was not given here (ADR 0046, check 6; ADR 0060). With it, as the user
# grants it in Settings (ADR 0022), the summary comes.
summary_posted && fail "a summary was posted without usage access"
adb shell appops set "$PKG" GET_USAGE_STATS allow </dev/null
states_known() { dump activity-read >/dev/null && grep -q '^ *activity-states states ' <<<"$(dump)"; }
within 60 states_known || fail "the apps' states are not known with usage access: $(grep 'activity-states' <<<"$(dump)")"
# What an app sent before the access has no state, and while it stands in the ten minutes nothing is said (NowRows.senders), as
# on Android 10 in CI run 51555118924, where a system app had sent 976 bytes: it is forgotten here, not waited out.
grep -q '^ *activity-cleared' <<<"$(dump activity-clear)" || fail "the live view's memory was not cleared"
within 90 summary_posted || fail "no summary was posted after No with the summary on"
notice=$(adb shell dumpsys notification --noredact </dev/null | tr -d '\r' | awk -v pkg="pkg=$PKG" 'index($0, "NotificationRecord(") { inside = index($0, pkg) > 0 && index($0, "id=7301") > 0 } inside')
grep -q 'importance=2' <<<"$notice" || fail "the summary is not of low importance"
# Android 15 names the flags; Android 11 prints them in hex (LOCAL_ONLY is 0x100).
flags=$(sed -n 's/^ *flags=\([^ ]*\).*/\1/p' <<<"$notice" | head -1)
case $flags in
    *LOCAL_ONLY*) ;;
    0x*) [ $((flags & 0x100)) -ne 0 ] || fail "the summary is not local only: flags $flags" ;;
    *) fail "the summary is not local only: flags ${flags:-none}" ;;
esac
grep -qE 'vis=(-1|SECRET)' <<<"$notice" || fail "the summary is not hidden on the lock screen"
text=$(sed -n 's/.*android.text=String (\(.*\))$/\1/p' <<<"$notice" | head -1)
grep -qE '^(In the last 10 minutes|While the screen was off)' <<<"$text" || fail "the summary's words: $text"
for app in $(adb shell pm list packages -3 </dev/null | tr -d '\r' | sed 's/^package://'); do
    grep -qF "$app" <<<"$text" && fail "the summary names $app"
done
ok "the tiles start, stop, pause and resume; the summary is low, local only, hidden on the lock screen: $text"

echo "== 8. a PIN: no count once the screen went off, nothing stopped from a locked phone"
# Bounded: twice Android 10's emulator stood still about here until the shard's time was over (docs/ci-flakes.md, 2026-12-31).
timeout 90 adb shell locksettings set-pin "$PIN" >/dev/null </dev/null || fail "the PIN was not set within 90 s"
PIN_SET=1
panel
grep -qE 'subtitle On, ' <<<"$(last_tile network)" || fail "the unlocked tile shows no count: $(last_tile network)"
clear_tile_log
adb shell input keyevent KEYCODE_SLEEP
sleep 3
grep -qE 'subtitle On$' <<<"$(last_tile network)" || fail "the tile kept its count after the screen went off: $(last_tile network)"
# The log cleared after the screen-off's line, so that the locked panel's own drawing is the one read (the claims
# review's minor). On Android 10 and 11 the tile is still listening when the screen comes on locked: it draws itself
# again then, as it does on the screen's change only while it listens, and neither the locked panel's closing nor its
# opening calls it again, so that the panel shows that drawing and the log has no line after the wake (2026-12-09, seen
# on dp-api30 and dp-api29: "tile network state 2 subtitle On" within half a second of the wake, none in 10 s with the
# locked panel open, while the locked tap still reached the tile as locked). There the log is cleared before the wake,
# still after the screen-off's line: what is read is the tile's last drawing on the locked phone with its screen on.
# Android 12 does the same: on CI's Android 12 the log cleared two seconds after the wake held no line of the tile with
# the locked panel open and SystemUI showing the tile (run 49556583015, "the locked panel did not draw the tile").
if [ "$SDK" -lt 32 ]; then clear_tile_log; fi
adb shell input keyevent KEYCODE_WAKEUP
sleep 2
[ "$SDK" -lt 32 ] || clear_tile_log
panel
dump_screen || fail "the locked screen could not be read"
# The tile's node: its text "Datapavan, ..." where SystemUI shows the tile large, its description alone where it shows
# it small (the lock screen's panel on Android 17). What it says is the tile's own line in the log. On the page of the
# panel where the tile is (datapavan_tile_node).
node=$(datapavan_tile_node || true)
bounds=$(grep -o 'bounds="[^"]*"' <<<"$node" | grep -o '[0-9]\+' | tr '\n' ' ' || true)
[ -n "$bounds" ] || fail "the locked phone's Quick Settings show no Datapavan tile on any of their pages (the last shown: $(panel_page))"
[ -n "$(last_tile network)" ] || fail "the locked panel did not draw the tile"
grep -qE 'subtitle On$' <<<"$(last_tile network)" || fail "the locked phone's tile says more than On: $(last_tile network)"
# SystemUI's own text of the tile, what anyone holding the locked phone reads: no count.
grep -qE 'sent|in the background|with the screen off' <<<"$node" && fail "SystemUI shows the tile's counts on the locked phone: $node"
clear_tile_log
set -- $bounds
adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
sleep 3
grep -q '^tile network click STOP locked true' <<<"$(tile_log)" || fail "the locked tap was not seen as locked: $(tile_log | tail -2)"
running || fail "a tap on the locked phone stopped the tunnel before the unlock"
adb shell input text "$PIN"
adb shell input keyevent KEYCODE_ENTER
within 20 stopped || fail "the tap did not stop the tunnel once the phone was unlocked"
adb shell locksettings clear --old "$PIN" >/dev/null
PIN_SET=""
ok "no count after screen-off; the locked tap waited for the unlock"

echo "== 9. another VPN up, or the slot taken from the last run: one tap starts nothing"
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
# Datapavan runs, and the lab's VPN takes the slot from it: Android revokes Advanced's (onRevoke).
adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null </dev/null
within 30 running || fail "the tunnel did not start before the lab's VPN"
adb shell input keyevent KEYCODE_HOME
observer_up
within 20 stopped || fail "the lab's VPN did not take the slot from Datapavan's"
# Kept in the sealed settings (W9, the threat model's fixes, m2), not in a plain file: the tile's ask below shows it was kept.
[ -z "$(state_file)" ] || fail "network_state is in a plain file: $(state_file)"
click "$TILE"
tile_said '^tile network click OTHER_VPN' || fail "the tile did not see the other VPN: $(tile_log | tail -2)"
within 20 has_id other-vpn-up || fail "the network screen did not say that another VPN is on"
vpn_still_up "$OBSERVER" || fail "the tile's tap took the lab's VPN's slot: $VPN_READ"
stopped || fail "the tunnel started beside the lab's VPN"
adb shell input keyevent KEYCODE_BACK
# The network screen's own switch with the lab's VPN up (the claims review's minor).
adb shell am start -n "$PKG/$NETWORK_SCREEN" >/dev/null </dev/null
tap_text "Turn on" || fail "the network screen has no Turn on"
within 15 has_id other-vpn-up || fail "the network screen's switch with the lab's VPN up did not ask first"
vpn_still_up "$OBSERVER" || fail "the network screen's first tap took the lab's VPN's slot: $VPN_READ"
stopped || fail "the network screen's first tap started the tunnel beside the lab's VPN"
adb shell input keyevent KEYCODE_BACK
observer_down
ok "the lab's VPN kept its slot; the tile and the network screen asked"
# The lab's VPN gone, as a tool still connecting would show none (review T2): the slot taken from the last run still has
# the tile ask first, and the confirmed start clears it.
adb shell input keyevent KEYCODE_HOME
click "$TILE"
tile_said '^tile network click OTHER_VPN' || fail "with the slot taken from the last run, the tile did not ask first: $(tile_log | tail -2)"
within 20 has_id other-vpn-maybe || fail "the network screen did not say that the slot was taken from the last run"
stopped || fail "the tile started the tunnel with the slot taken from the last run"
tap_id other-vpn-confirm || fail "no confirmation of the start"
within 30 running || fail "the confirmed start did not start the tunnel"
grep -q 'slot-taken false' <<<"$(dump)" || fail "the start did not clear the slot taken: $(dump | grep slot-taken)"
[ -z "$(state_file)" ] || fail "the start left network_state in a plain file: $(state_file)"
adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez stop true >/dev/null </dev/null
within 20 stopped || fail "the tunnel did not stop"
adb shell input keyevent KEYCODE_HOME
ok "the slot taken from the last run: the tile asked first, the confirmed start cleared it"

echo "== 10. a restart without always-on, then always-on with lockdown"
adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null </dev/null
within 30 running || fail "the tunnel did not start without always-on"
grep -q '^ *always-on false lockdown false' <<<"$(dump)" || fail "the tunnel read always-on where none is set: $(dump | grep always-on)"
adb shell input keyevent KEYCODE_HOME
consent_before=$(adb shell appops get "$PKG" ACTIVATE_VPN </dev/null | tr -d '\r' | head -1)
reboot_and_unlock
# Android's VPN consent, read on each side of the restart (docs/ci-flakes.md, 2026-12-15 and 2026-12-17).
consent_after=$(adb shell appops get "$PKG" ACTIVATE_VPN </dev/null | tr -d '\r' | head -1)
echo "note: Android's VPN consent for $PKG before the restart: '$consent_before'; after it: '$consent_after'"
sleep 10
stopped || fail "the tunnel came back after a restart without always-on"
panel
# The tile's service draws it a few seconds after the panel opens following a boot, Android 15's SystemUI showing it
# "Unavailable" meanwhile (docs/ci-flakes.md, 2026-11-30 and 2026-12-01): its line is waited for, not read once.
tile_off() { grep -q 'subtitle Off until you turn it on' <<<"$(last_tile network)"; }
within 20 tile_off || fail "the tile after a restart without always-on: $(last_tile network)"
adb shell cmd statusbar collapse >/dev/null
adb shell am start -n "$PKG/$NETWORK_SCREEN" >/dev/null </dev/null
within 20 has_id setup-open || fail "the network screen did not open after the restart"
tap_id setup-open
within 20 has_id setup-checklist || fail "the checklist did not open"
scroll_to_id_from_top setup-item-always-on-attention || fail "the checklist's always-on does not need a look after the restart"
adb shell input keyevent KEYCODE_HOME
# Review T1: always-on with lockdown turned on in Android's VPN settings while the tunnel runs, as the checklist tells
# the user to: Android does not start the tunnel again, and the tile's Off reads lockdown again and asks first. The app
# is stopped first: a start sent to the task the checklist is on top of would only bring it to the front.
adb shell am force-stop "$PKG"
old_screens_gone "$PKG"
adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null </dev/null
within 30 running || fail "the tunnel did not start before always-on was set"
grep -q '^ *always-on false lockdown false' <<<"$(dump)" || fail "always-on read before it was set: $(dump | grep always-on)"
ALWAYS_ON_SET=1
adb shell am start -a android.settings.VPN_SETTINGS >/dev/null </dev/null
within 20 screen_has "Datapavan Advanced" || fail "Android's VPN settings do not list Datapavan Advanced"
tap_gear_of "Datapavan Advanced" || fail "no settings button on Datapavan Advanced's row of Android's VPN settings"
within 20 screen_has "Always-on VPN" || fail "Datapavan Advanced's VPN page did not open"
settings_switch_on "Always-on VPN"
settings_switch_on "Block connections without VPN"
adb shell input keyevent KEYCODE_HOME
running || fail "turning on always-on in Android's settings stopped the tunnel"
within 20 reads_lockdown || fail "the running tunnel did not read always-on and lockdown again: $(dump | grep always-on)"
click "$TILE"
tile_said '^tile network click LOCKDOWN' || fail "the tile's Off after lockdown was turned on was a plain stop: $(tile_log | tail -2)"
within 20 has_id lockdown-stop-confirm || fail "the tile's Off after lockdown was turned on did not ask first"
running || fail "the tile's Off after lockdown was turned on stopped the tunnel"
adb shell input keyevent KEYCODE_BACK
ok "lockdown turned on while the tunnel ran: read again, and the tile's Off asked first"
adb shell am force-stop "$PKG"
adb shell settings put secure always_on_vpn_app "$PKG"
adb shell settings put secure always_on_vpn_lockdown 1
sleep 3
reboot_and_unlock
within 60 running || fail "Android did not start the always-on tunnel at the unlock"
grep -q '^ *always-on true lockdown true' <<<"$(dump)" || fail "the tunnel did not read always-on and lockdown: $(dump | grep always-on)"
seen=0
click_network_seen || seen=$?
[ "$seen" != 2 ] ||
    fail "SystemUI showed the Datapavan tile Unavailable at each of three openings of the panel after the reboot, 35 s apart: its tile never took what the service drew"
[ "$seen" = 0 ] || fail "the tile's service saw no click after the reboot: $(tile_log | tail -2)"
grep -q '^tile network click LOCKDOWN' <<<"$(tile_log)" || fail "the tile's Off under lockdown was a plain stop: $(tile_log | tail -2)"
within 20 has_id lockdown-stop-confirm || fail "the tile's Off under lockdown did not open the stop's confirmation"
running || fail "the tile's Off under lockdown stopped the tunnel"
tap_id lockdown-stop-confirm
within 20 stopped || fail "the confirmed stop did not stop the tunnel"
sleep 60
stopped || fail "Android started the always-on tunnel again after Advanced stopped it"
adb shell settings delete secure always_on_vpn_app >/dev/null
adb shell settings put secure always_on_vpn_lockdown 0
sleep 3
reboot_and_unlock
ALWAYS_ON_SET=""
ok "Off until you turn it on after a restart; lockdown read and kept; no restart after Advanced's own stop"
no_crash_since "$run_mark" || fail "$(crash_said $? verify-onboarding.sh "$PKG")"
ok "no crash"

echo "ONBOARDING CHECK PASSED (Android $SDK)"

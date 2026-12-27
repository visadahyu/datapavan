#!/usr/bin/env bash
# Runs Datapavan Advanced's release build, with its the network part service, as users get it, on an emulator: R8 has
# shrunk and renamed its code, and its Rust library is optimised. The other checks run the debug build, which has test
# entries; this one has none, so it turns the network part on from its screen. It checks that traffic passes the tunnel
# (a TCP request and a UDP echo to the test server), that Android names each flow's app, that the log keeps nothing
# until a retention is chosen on the screen (ADR 0040) and then gets records (the three calls the Rust
# library makes into the network part's code, which R8 renamed until 2026-11-10). Last, the network part's memory
# (W9 part 4, scripts/network-memory.sh, docs/network-memory.md): five cycles from a force-stop, each read with its
# screen open, with the service alone 60 s after it closed, under a fixed load and 60 s after it; the footprint's
# medians are held to their budget and to the baseline in scripts/testdata/network-memory-baseline.tsv (where the image,
# the emulator and the device are the baseline's; otherwise the last line says the baseline was not compared, and on
# GitHub a warning does), and the values and parts go to build/network-memory/ and, on CI, to the job summary.
#
# The release APK is signed here with a key made for this run and thrown away, never the project's. With --signed,
# the APK given is installed as it is: a release's signed APK, from scripts/verify-signed-release.sh advanced
# (ADR 0049), or a rehearsal's.
# Emulator only: it uninstalls the network part, with its log, before and after.
#
#   scripts/verify-network-release.sh [path/to/Datapavan-Advanced-release-unsigned.apk]
#   scripts/verify-network-release.sh --signed path/to/datapavan-advanced-<version>.apk
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SIGNED=""
if [ "${1:-}" = --signed ]; then
    SIGNED=${2:?usage: scripts/verify-network-release.sh --signed path/to/datapavan-advanced-<version>.apk}
    shift 2
fi
UNSIGNED="${1:-$ROOT/android/app/build-advanced/outputs/apk/release/app-release-unsigned.apk}"
PKG=org.visadahyu.datapavan.advanced
HOST=10.0.2.2
# The test server, started on ports of this computer found free and held until the check ends
# (scripts/host-ports.sh): NETWORK_TEST_PORT, or a base picked from 8790 up.
# shellcheck source=scripts/host-ports.sh
. "$ROOT/scripts/host-ports.sh"
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"
# The memory's cycles, points, budget and baseline, and vpn_up.
# shellcheck source=scripts/network-memory.sh
. "$ROOT/scripts/network-memory.sh"

is_emulator || {
    echo "verify-network-release.sh runs on an emulator only: it uninstalls the network part and its log" >&2
    exit 2
}

WORK=$(mktemp -d)
SERVER=""
cleanup() {
    adb uninstall "$PKG" >/dev/null 2>&1 || true
    [ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true
    rm -rf "$WORK"
}
check_evidence_on cleanup
host_server || exit 1

# What a tap on "Turn on" met, when the tunnel did not come up (CI, 2026-11-11 and 12: no crash, and the
# service never started): the screen's texts, the window in front, and Android's own lines about the network part
# and the VPN. A release build writes nothing to the log itself.
what_happened() {
    if dump_screen 2>/dev/null; then
        echo "On the screen:"
        adb shell cat "$DUMP" 2>/dev/null | grep -o 'text="[^"]\+"' | head -20 || true
    fi
    echo "In front: $(window_dump_now | sed -n 's/.*mCurrentFocus=//p' | head -1)"
    echo "Android's log about the network part and the VPN:"
    adb logcat -d -v brief 2>/dev/null | tr -d '\r' | grep -E "$PKG|^[VDIWEF]/Vpn[[:space:]]*\(" | tail -20 || true
}

fail() {
    check_failed "$*"
    echo "RELEASE CHECK FAILED: $*" >&2
    what_happened >&2
    adb logcat -d -b crash 2>/dev/null | tail -40 >&2 || true
    echo "How the network process last ended:" >&2
    adb shell dumpsys activity exit-info "$PKG" 2>/dev/null | tr -d '\r' | grep -E 'timestamp=|reason=' | head -6 >&2 || true
    echo "the network part's own account:" >&2
    adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" 2>/dev/null | tr -d '\r' | sed -n 's/^ *//p' | tail -10 >&2 || true
    exit 1
}

# The network part's own lines in its service dump, which a release build keeps to whether the tunnel runs (W9, the
# threat model's fixes, m3): what the service wrote, after Android's own header.
service_lines() {
    adb shell dumpsys activity service "$PKG/org.visadahyu.datapavan.network.NetworkVpnService" "$@" </dev/null | tr -d '\r' |
        awk '/^ *Client:/ { client = 1; next } client && NF { sub(/^ */, ""); print }'
}
# Whether the choice labelled $1 is the one selected on the screen: its node, or one around it, selected or checked. The
# log's retention is read on the network screen, as a user reads it: the release build's dump no longer says it.
chosen() {
    dump_screen || return 1
    adb shell cat "$DUMP" >"$WORK/chosen.xml" 2>/dev/null || return 1
    python3 -I -c '
import sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
parents = {child: parent for parent in root.iter() for child in parent}
for node in root.iter("node"):
    if node.get("text") == sys.argv[2]:
        while node is not None:
            if "true" in (node.get("selected"), node.get("checked")):
                sys.exit(0)
            node = parents.get(node)
sys.exit(1)' "$WORK/chosen.xml" "$1"
}

echo "== Datapavan Advanced's release build, on $(adb shell getprop ro.product.model | tr -d '\r'), Android $(adb shell getprop ro.build.version.release | tr -d '\r')"
if [ -n "$SIGNED" ]; then
    [ -f "$SIGNED" ] || fail "no signed APK at $SIGNED"
    cp "$SIGNED" "$WORK/network-release.apk"
else
    [ -f "$UNSIGNED" ] || fail "no release APK at $UNSIGNED (./gradlew -Pdatapavan.edition=advanced --project-cache-dir .gradle-advanced :app:assembleRelease)"
    nm_sign_throwaway "$UNSIGNED" "$WORK/network-release.apk"
fi
# A profileable build is a diagnostic variant, never the release, and its numbers are not the release's (W9 part 4).
tools=$(find "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}/build-tools" -maxdepth 1 -mindepth 1 -type d | sort -V | tail -1)
manifest=$("$tools/aapt2" dump xmltree --file AndroidManifest.xml "$WORK/network-release.apk")
grep -q 'application' <<<"$manifest" || fail "aapt2 read no manifest from the APK"
grep -qi 'profileable' <<<"$manifest" && fail "the APK is profileable: a diagnostic variant, not the release"

# The device's time before the install: a crash of the app from here on, its first start included, fails the check.
run_mark=$(log_mark)
adb uninstall "$PKG" >/dev/null 2>&1 || true
adb install "$WORK/network-release.apk" >/dev/null
allow_vpn "$PKG" || fail "Android did not take the VPN consent for $PKG"
# ADR 0047's switch, never answered, reads as on in Advanced (W9, part 1): turned off by taps, as a user who answered
# "No" has it, so that the log keeps what the retention chosen below says.
profile_off_by_taps "$PKG" || fail "the switch could not be turned off by taps in the release build"
[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -lt 37 ] || adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
# In a release build the network screen is not exported (ADR 0045): it is reached as users reach it, from
# the audit's network page. start_audit sets the app's language to English, so that buttons are found by
# their English text.
# On CI the tap once did not start the tunnel, with no crash and the service never started (2026-11-11):
# a second tap, if the first did nothing.
up=""
for attempt in 1 2; do
    start_audit "$PKG" || fail "the audit of the release build did not show its summary"
    open_tab network || fail "no network page in the release build's audit"
    tap_id open-network || fail "no way to the network part on the release build's network page"
    # The network screen opens over the audit: its button is looked for once the screen shows it.
    within 15 screen_has "Turn on" || echo "  the network screen showed no \"Turn on\" within 15 s"
    if ! tap_text "Turn on"; then
        [ "$attempt" = 2 ] || fail "no \"Turn on\" button on the network screen"
        echo "  no \"Turn on\" button the second time"
    fi
    within 25 vpn_up && { up=1; break; }
    if [ "$attempt" = 1 ]; then
        echo "  the tunnel was not up 25 s after \"Turn on\": once more"
        what_happened | sed 's/^/    /'
    fi
done
[ -n "$up" ] || fail "the network part's tunnel did not come up: $VPN_READ"
echo "ok: the release build's tunnel is up, turned on from its screen"

# The log keeps nothing until the user chooses (ADR 0040); the user then chooses 30 days on the screen,
# before any traffic, so that the records below are kept.
scroll_to "Don't keep any" || fail "no choice of the log's retention on the network screen"
chosen "Don't keep any" || fail "the release build's log keeps records before the user chose"
# The lines above the choices grow while the tunnel starts, and can move a choice from under a tap (Android 12, CI run
# 51555118924): it is looked at, and tapped again where it was missed.
kept=""
for _ in 1 2 3; do
    tap_text "30 days" || fail "no choice of 30 days for the log on the network screen"
    within 10 chosen "30 days" && { kept=yes; break; }
done
[ -n "$kept" ] || fail "choosing 30 days on the screen three times did not set the log's retention"
echo "ok: the release build's log keeps nothing until the user chooses, and keeps 30 days once chosen"
# m3: the release build's dump says whether the tunnel runs, and nothing else: no counter, setting, tile or log.
lines=$(service_lines)
[ "$lines" = "running true" ] || fail "the release build's dump says more than whether the tunnel runs: $(tr '\n' ';' <<<"$lines" | cut -c1-300)"
echo "ok: the release build's dump says only that the tunnel runs"

answer=$(timeout 15 adb shell "printf 'GET /ping HTTP/1.0\r\n\r\n' | nc -w 5 $HOST $PORT" | tr -d '\r' || true)
grep -q '^pong$' <<<"$answer" || fail "no answer over TCP through the release build"
answer=$(timeout 8 adb shell "echo probe-release | nc -u -q 2 $HOST $((PORT + 1))" | tr -d '\r' || true)
grep -q '^probe-release$' <<<"$answer" || fail "no UDP echo through the release build"
echo "ok: TCP and UDP pass the release build's tunnel"

# The network screen closed, the audit under it in front again.
adb shell input keyevent KEYCODE_BACK
sleep 1
# The network screen again, as users reach it, for "Now" (W9, the threat model's fixes, m3).
# Not start_audit, whose force-stop would end the tunnel: the audit, still open under the network screen, is brought back.
adb shell am start -n "$PKG/org.visadahyu.datapavan.MainActivity" >/dev/null </dev/null
within 30 has_id nav-summary || fail "the audit of the release build did not show again"
open_tab network || fail "no network page in the release build's audit"
tap_id open-network || fail "no way to the network part on the release build's network page"
within 15 screen_has "Turn off" || fail "the network screen did not open again"

# Android names the app of the release build's flows (the owner lookup, which R8 renamed until 2026-11-10): "Now" shows
# the shell's row, by its package; and the log gets its records about 30 s after the flow ends (the log's call): the
# shell's history holds the test server. Both read on the screens, as a user reads them, since the release build's dump
# says neither (m3).
tap_text "See what apps send now" || fail "no way to \"Now\" on the release build's network screen"
# The shell's row, scrolled to: "Now" adds new apps at the end of its list.
shell_row() {
    local n
    for n in 1 2 3 4 5 6 7 8; do
        screen_has_holding com.android.shell && return 0
        drag_up
    done
    return 1
}
within 20 shell_row || fail "\"Now\" does not show the shell's row: Android named no app"
echo "ok: Android names the app of the release build's flows"
# Its history, from the log, holds the test server once the engine handed the records over, about 30 s after the flow.
recorded() {
    shell_row || return 1
    tap_holding com.android.shell || return 1
    within 10 screen_has "History of" || return 1
    # The connections stand below what the day adds up to, by the kinds of destination, and below its comparison with other days.
    local n
    for n in 1 2 3 4 5 6 7 8; do
        screen_has_holding "$HOST" && return 0
        drag_up
    done
    adb shell input keyevent KEYCODE_BACK </dev/null
    sleep 1
    return 1
}
within 90 recorded || fail "the release build's log got no record of the shell's connection to $HOST"
# Back from the history to "Now", and from "Now" to the network screen, whose memory is measured next.
adb shell input keyevent KEYCODE_BACK </dev/null
sleep 1
adb shell input keyevent KEYCODE_BACK </dev/null
echo "ok: the release build's log gets records"

# The debug builds' ways in are not in a release build (W7's fix round, and part 2's store, key and picture
# commands): its dump takes no tunnel, route or chain and prints no tunnel's state and no flow's route. The file named does not exist; a build that read the
# commands would say so.
# The dump of a release build, asked with the debug commands, says only whether the tunnel runs (m3): since m3 a check
# that only looked for a debug command's answer passed whatever the build did (the review's E10), so each now asks
# for that one line and nothing else, after each command is given.
only_running() {
    local lines
    lines=$(service_lines "$@")
    [ "$lines" = "running true" ] || { echo "$lines" | head -3 | tr '\n' ' '; return 1; }
}
said=$(only_running tunnel-add 1 none.conf tunnel-route 2000 1 tunnel-remove 1 tunnel-store tunnel-key-time \
    tunnel-key-probe open qr-decode none.png chain 127.0.0.1 10870 2000 udp all unchain chain-stored on chain-tool) ||
    fail "the release build's dump answered a debug command: $said"
echo "ok: the release build's dump takes no tunnel, store, key, picture or chain command, and shows no tunnel or flow"

# Nor the encrypted resolver's (W8, part 1): no setting, no lab tables, no validation or captive portal from the check,
# and no way named.
said=$(only_running dns-apply dns-strict on dns-choice odoh dns-validated off dns-portal on dns-pairs default) ||
    fail "the release build's dump answered a DNS debug command: $said"
echo "ok: the release build's dump takes no DNS command"

# The network part's memory, last, from a force-stop in each cycle (W9 part 4, scripts/network-memory.sh): the
# screen kept awake through the 60 s waits.
adb shell svc power stayon true
nm_begin "${NETWORK_MEMORY_OUT:-$ROOT/build/network-memory/$(date -u +%Y%m%dT%H%M%SZ)-release${SIGNED:+-signed}}" "${SIGNED:-$UNSIGNED}"
echo "  the network part's memory: $NM_CYCLES cycles, each from a force-stop"
nm_measure || fail "the network part's memory could not be measured (above)"
nm_finish gate || fail "the network part's memory failed its gate (above)"
# "Holds to its baseline" only when every point was compared and passed; otherwise what was not compared, and why.
if [ -z "$NM_NOT_COMPARED" ]; then
    echo "ok: the network part's memory is within its budget, returns after the load and holds to its baseline"
else
    echo "ok: the network part's memory is within its budget and returns after the load; its baseline was not compared $NM_NOT_COMPARED"
fi

no_crash_since "$run_mark" || fail "$(crash_said $? verify-network-release.sh "$PKG")"
echo "ok: no crash"
echo "== Datapavan Advanced's release build passed"

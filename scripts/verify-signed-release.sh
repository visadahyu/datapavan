#!/usr/bin/env bash
# Runs a really signed release of one edition on an emulator (docs/RELEASE.md, "Every release", step 7): the
# edition must know itself genuine, show the data pack the notes name, refuse a damaged copy of that pack and refuse
# the pack again as not newer. Run scripts/verify-signed.py on the same directory first, which checks the files from
# the published keys.
#
#   basic      the smoke test and the shortcut check first, and no INTERNET permission at the end; the smoke test
#              answers the first start's question (ADR 0047) by taps when the release asks it;
#   advanced   (ADR 0049) installed alone, its first start's onboarding answered by taps as a user who keeps the
#              profile off does (profile_off_by_taps, as scripts/verify-network-release.sh does); then the same
#              checks of the copy and the pack, then the network part's release check
#              (scripts/verify-network-release.sh --signed) on the same signed APK: the tunnel turned on from its
#              screen, its traffic, its log and its memory, gated absolutely by the budget and the baseline (on
#              dp-api35-ci, whose image, emulator and device are the baseline's); last, the signed APK's memory
#              against the same commit's unsigned release on the same emulator, in turn, A B B A, gated relatively
#              (scripts/network-memory.sh --compare, W9 part 4; docs/network-memory.md): both gates apply. The
#              unsigned APK is UNSIGNED_APK, or the release
#              directory's to-sign-advanced/datapavan-advanced-<version>-unsigned.apk (scripts/prepare-signing.sh),
#              looked for in DIRECTORY and beside it; it must hold the signed APK's files, its signature aside.
#
# Only for emulators: it uninstalls the edition before and after. Use CI's image (dp-api35-ci): on the Android 11
# emulator the file picker would not pick a file that adb put in Downloads.
#
# The APK is the one the notes name for the edition. From 0.2.0 one notes file holds a block for each edition
# (ADR 0049, decision 6): a line "Datapavan Basic" or "Datapavan Advanced", then its "APK:" line. Notes of 0.1.2 and
# earlier have no blocks and name datapavan-<version>.apk.
#
#   scripts/verify-signed-release.sh DIRECTORY [EDITION [UNSIGNED_APK]]    EDITION: basic, the default, or advanced
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT=${1:?usage: scripts/verify-signed-release.sh DIRECTORY [basic|advanced]}
EDITION=${2:-basic}
DOWNLOADS=/sdcard/Download
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

fail() {
    echo "VERIFY FAILED: $*" >&2
    if adb shell uiautomator dump "$DUMP" >/dev/null 2>&1; then
        adb shell cat "$DUMP" | grep -o 'text="[^"]\+"' | head -24 >&2 || true
    fi
    exit 1
}
expect() { scroll_to "$1" || { scroll_to_top; scroll_to "$1"; } || fail "expected \"$1\""; echo "ok: $1"; }
# A line of the notes outside the editions' blocks, such as "Data pack".
field() { sed -n "s/^$1: //p" "$OUT/notes.txt" | head -1; }
# A line of one edition's block ($1, as "Datapavan Advanced"); in notes of 0.1.2 and earlier, which have no blocks,
# the line itself.
block_field() {
    awk -v edition="$1" -v name="$2: " '
        $0 == edition { inside = 1; next }
        $0 == "" { inside = 0 }
        inside && index($0, name) == 1 { print substr($0, length(name) + 1); found = 1; exit }
        END { if (!found) exit 1 }' "$OUT/notes.txt" && return 0
    head -1 "$OUT/notes.txt" | grep_whole -q "^Datapavan [0-9]" && field "$2"
}

case $EDITION in
    basic) PKG=org.visadahyu.datapavan; NAME="Datapavan Basic" ;;
    advanced) PKG=org.visadahyu.datapavan.advanced; NAME="Datapavan Advanced" ;;
    *) fail "the edition is basic or advanced, not \"$EDITION\"" ;;
esac
apk_name=$(block_field "$NAME" APK || true)
case $EDITION:$apk_name in
    basic:datapavan-basic-*.apk | basic:datapavan-0.1.[0-2].apk | advanced:datapavan-advanced-*.apk) ;;
    *) fail "the notes name no APK of $NAME (\"$apk_name\")" ;;
esac
is_emulator || fail "not an emulator: this script uninstalls Datapavan"
apk="$OUT/$apk_name"
pack_name=$(field "Data pack")
pack="$OUT/$pack_name"
sequence=$(printf '%s\n' "$pack_name" | sed -n 's/^datapavan-data-\([0-9]*\)\.pack$/\1/p')
[ -f "$apk" ] && [ -f "$pack" ] && [ -n "$sequence" ] || fail "the notes in $OUT name no APK or data pack that is there"

adb uninstall "$PKG" >/dev/null 2>&1 || true
if [ "$EDITION" = basic ]; then
    # A release published before ADR 0047's question (0.1.2 and earlier, by its file name) opens on its summary; any
    # later one asks first, which the smoke test answers by taps (W9 parts 3 and 3b's review, K1).
    case $apk_name in
        datapavan-0.1.[0-2].apk) SMOKE_NO_QUESTION=1 "$ROOT/scripts/smoke.sh" "$apk" ;;
        *) "$ROOT/scripts/smoke.sh" "$apk" ;;
    esac
    "$ROOT/scripts/verify-shortcuts.sh" | tail -1
else
    adb install "$apk" >/dev/null || fail "Android does not install $apk_name"
    # Advanced's first start opens onboarding (W9, part 2), answered by taps as a user who answers "No" does, the
    # switch then read off, as scripts/verify-network-release.sh does for a release build.
    profile_off_by_taps "$PKG" || fail "Advanced's onboarding and switch could not be answered by taps"
fi
start_audit "$PKG" || fail "no overview"
tap_id settings || fail "no settings button"
sleep 1
tap_text "Is this copy genuine?" || fail "no own-copy entry"
sleep 1
expect "It matches Datapavan"
adb shell input keyevent KEYCODE_BACK
sleep 1
for _ in 1 2 3 4 5; do tap_text "Data sources" && break; done
sleep 1
screen_has "Datapavan compares your apps" || fail "data sources did not open"
expect "Data pack $sequence of "
expect "$(tail -n +3 "$pack" | sha256sum | cut -d' ' -f1)"
scroll_to_top

damaged=$(mktemp)
trap 'rm -f "$damaged"' EXIT
python3 -I - "$pack" "$damaged" <<'PY'
import pathlib, sys
data = bytearray(pathlib.Path(sys.argv[1]).read_bytes())
data[-100] ^= 1
pathlib.Path(sys.argv[2]).write_bytes(data)
PY
adb push "$pack" "$DOWNLOADS/$pack_name" >/dev/null
adb push "$damaged" "$DOWNLOADS/datapavan-damaged.pack" >/dev/null

import_pack() {
    local tapped=""
    for _ in 1 2 3; do tap_text "Import a data pack" && tapped=1 && break; done
    [ -n "$tapped" ] || fail "no import button"
    for _ in $(seq 1 10); do
        if screen_has "Recent" || screen_has "Downloads" || screen_has "$1"; then break; fi
        sleep 1
    done
    if ! screen_has "$1"; then
        tap_desc "Show roots" || fail "no list of places"
        sleep 1
        tap_text "Downloads" || fail "no Downloads"
        sleep 2
    fi
    tap_text "$1" || fail "the picker does not show $1"
    sleep 2
}
import_pack datapavan-damaged.pack
expect "The signature does not match"
import_pack "$pack_name"
expect "This pack is not newer than the one in use."
adb shell rm -f "$DOWNLOADS/$pack_name" "$DOWNLOADS/datapavan-damaged.pack"
if [ "$EDITION" = basic ]; then
    if adb shell dumpsys package "$PKG" | grep_whole -q "android.permission.INTERNET"; then
        fail "the release holds the INTERNET permission"
    fi
    adb uninstall "$PKG" >/dev/null
else
    # The network part as users get it, on the same signed APK; it uninstalls Advanced before and after.
    adb uninstall "$PKG" >/dev/null
    "$ROOT/scripts/verify-network-release.sh" --signed "$apk"
    # Its memory against the same commit's unsigned release (W9 part 4): the same files, the signature aside.
    unsigned=${3:-}
    if [ -z "$unsigned" ]; then
        for dir in "$OUT/to-sign-advanced" "$OUT/../to-sign-advanced"; do
            [ ! -f "$dir/${apk_name%.apk}-unsigned.apk" ] || { unsigned="$dir/${apk_name%.apk}-unsigned.apk"; break; }
        done
    fi
    [ -n "$unsigned" ] && [ -f "$unsigned" ] ||
        fail "no unsigned APK of the release beside it: give to-sign-advanced/${apk_name%.apk}-unsigned.apk as the third argument"
    entries() { unzip -v "$1" | awk '$NF !~ /^META-INF\// && $7 ~ /^[0-9a-f]{8}$/ { print $7, $NF }' | sort; }
    [ "$(entries "$unsigned")" = "$(entries "$apk")" ] ||
        fail "$(basename "$unsigned") does not hold the files of $apk_name: not the same build"
    "$ROOT/scripts/network-memory.sh" --compare "$unsigned" "$apk" ||
        fail "the signed release's memory is higher than the same commit's unsigned release's"
fi
echo "== the signed release of $NAME passed on the emulator"

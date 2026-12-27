#!/usr/bin/env bash
# ADR 0047 decision 8's limit for Basic in Android's private space (profile_limit_private_space_basic; W9, part 3, the
# audit's major 6), checked as the words say it, in the profile shard: Basic installed in a private space checks the
# apps of that space alone, not the others on the phone, and the main profile's Basic does not see the space's apps.
# Android makes a private space from Android 15 on; adb's shell makes one with `pm create-user` and its user type
# android.os.usertype.profile.PRIVATE, as Settings does. The project's own panic fixtures stand in for apps: .a in the
# main profile alone, .b in the space alone. Each Basic opens an app's page by its debug extra (screen_for_tests
# app:PACKAGE): the page of an app it can see, its summary for one it cannot. The space's Basic also says so, as a plain
# fact, on the page about its own copy (W9's threat model's fixes, M8). The space, the fixtures and Basic's data are
# removed after. Before Android 15, or where Android refuses the space, it says NOT RUN and why; with
# PRIVATE_SPACE_REQUIRED=1, as on CI's profile shard, a refusal from Android 15 on fails instead (W9 parts 3 and 3b's
# review, the claims review's minor 4), so that the check never passes there unrun.
#
#   scripts/verify-private-space.sh [Basic's debug APK]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BASIC_APK="${1:-$ROOT/android/app/build/outputs/apk/debug/app-debug.apk}"
BASIC=org.visadahyu.datapavan
FIXTURE=org.visadahyu.datapavan.panicfixture
A=$FIXTURE.a
B=$FIXTURE.b
# shellcheck source=scripts/adb-ui.sh
. "$ROOT/scripts/adb-ui.sh"

[ -n "${ANDROID_SERIAL:-}" ] || { echo "set ANDROID_SERIAL to the emulator's serial" >&2; exit 2; }
is_emulator || { echo "verify-private-space.sh runs on an emulator only" >&2; exit 2; }
SDK=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
SPACE=""

cleanup() {
    [ -z "$SPACE" ] || adb shell pm remove-user "$SPACE" >/dev/null 2>&1 || true
    for app in "$A" "$B"; do adb uninstall "$app" >/dev/null 2>&1 || true; done
    adb shell pm clear "$BASIC" >/dev/null 2>&1 || true
}
check_evidence_on cleanup

fail() {
    check_failed "$*"
    echo "PRIVATE SPACE CHECK FAILED: $*" >&2
    adb shell pm list users >&2 || true
    exit 1
}
ok() { echo "ok: $*"; }

if [ "$SDK" -lt 35 ]; then
    echo "NOT RUN: Android $SDK has no private space (Android 15 and later)"
    exit 0
fi
"$ROOT/scripts/panic-fixture/build.sh" >/dev/null
made=$(adb shell pm create-user --profileOf 0 --user-type android.os.usertype.profile.PRIVATE "Private space" </dev/null 2>&1 | tr -d '\r')
SPACE=$(sed -n 's/^Success: created user id \([0-9]*\)$/\1/p' <<<"$made")
if [ -z "$SPACE" ]; then
    [ "${PRIVATE_SPACE_REQUIRED:-}" != 1 ] || fail "Android $SDK made no private space here, with PRIVATE_SPACE_REQUIRED=1: $made"
    echo "NOT RUN: Android $SDK made no private space here: $made"
    exit 0
fi
adb shell am start-user -w "$SPACE" </dev/null | tr -d '\r' | grep_whole -q '^Success' || fail "the private space $SPACE did not start"
grep -qE "UserInfo\{$SPACE:[^}]*\} running" <<<"$(adb shell pm list users </dev/null | tr -d '\r')" || fail "the private space $SPACE does not run"

# Basic in both profiles, .a in the main profile alone and .b in the space alone. adb's install reaches every running
# user, the space included; install-existing makes sure of it, and each fixture is then removed from the other profile.
# The device's time before the install: a crash of the app from here on fails the check.
run_mark=$(log_mark)
adb install -r "$BASIC_APK" >/dev/null
adb install -r "$ROOT/build/panic-fixture/panic-fixture-a.apk" >/dev/null
adb install -r "$ROOT/build/panic-fixture/panic-fixture-b.apk" >/dev/null
for app in "$BASIC" "$B"; do adb shell pm install-existing --user "$SPACE" "$app" </dev/null >/dev/null; done
adb shell pm uninstall --user "$SPACE" "$A" </dev/null >/dev/null || true
adb shell pm uninstall --user 0 "$B" </dev/null >/dev/null
for pair in "0 $A" "$SPACE $B"; do
    set -- $pair
    grep -qx "package:$2" <<<"$(adb shell pm list packages --user "$1" </dev/null | tr -d '\r')" || fail "$2 is not installed for user $1"
done
grep -qx "package:$A" <<<"$(adb shell pm list packages --user "$SPACE" </dev/null | tr -d '\r')" && fail "$A is installed in the private space too"
grep -qx "package:$B" <<<"$(adb shell pm list packages --user 0 </dev/null | tr -d '\r')" && fail "$B is installed in the main profile too"

# Basic's question answered "No" by its file in each profile, so that each opens on its screens.
for user in 0 "$SPACE"; do
    adb shell "run-as $BASIC --user $user sh -c 'mkdir -p no_backup && printf off > no_backup/profile'" </dev/null
done
adb shell input keyevent KEYCODE_WAKEUP </dev/null
adb shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
adb shell cmd locale set-app-locales "$BASIC" --locales en </dev/null >/dev/null 2>&1 || true

# Whether the screen names the package $1: an app's page shows it under its name (between isolates, so not by its start).
names() { dump_screen && adb shell cat "$DUMP" </dev/null 2>/dev/null | grep_whole -qF "$1"; }
# Basic in the user $1 opens the page of $2: true once it shows that page, false once it shows its summary instead.
sees() {
    adb shell am force-stop --user "$1" "$BASIC" </dev/null
    timeout -k 5 60 adb shell am start -W --user "$1" -n "$BASIC/org.visadahyu.datapavan.MainActivity" \
        --es screen_for_tests "app:$2" </dev/null >/dev/null
    for _ in $(seq 1 90); do
        names "$2" && return 0
        # The summary can show for a frame as the audit loads, before the page opens: read again a moment later.
        if has_id nav-summary; then
            sleep 3
            names "$2" && return 0
            has_id nav-summary && return 1
        fi
        sleep 1
    done
    fail "Basic in user $1 showed neither the page of $2 nor its summary"
}
sees "$SPACE" "$B" || fail "Basic in the private space does not see $B, installed in the space"
sees "$SPACE" "$A" && fail "Basic in the private space sees $A, installed only in the main profile"
ok "Basic in the private space checks the space's apps ($B) and not the main profile's ($A)"
sees 0 "$A" || fail "the main profile's Basic does not see $A"
sees 0 "$B" && fail "the main profile's Basic sees $B, installed only in the private space"
ok "the main profile's Basic does not see the private space's apps"
# The page about Basic's own copy says so as a plain fact in the space, never as a signal (W9's threat model's fixes, M8;
# the audit's J12; ADR 0047, decision 8): scripts/verify-own-copy.sh checks that the main profile's page does not.
adb shell am force-stop --user "$SPACE" "$BASIC" </dev/null
timeout -k 5 60 adb shell am start -W --user "$SPACE" -n "$BASIC/org.visadahyu.datapavan.MainActivity" \
    --es screen_for_tests settings:own_copy </dev/null >/dev/null
within 60 screen_has "Is this copy genuine" || fail "Basic in the private space did not open the page about its copy"
scroll_to "This copy runs in a space of its own" || fail "Basic's page in the private space does not say that it runs in a space of its own"
# The space is no signal (the fix round's review, O m2): its own reading finds none, read below the fact once it is done.
within 20 screen_has "None of these signs was found." ||
    fail "Basic's page in the private space shows a signal, or no reading: $(adb shell cat "$DUMP" </dev/null | grep -o 'text="[^"]*"' | tr '\n' ' ')"
ok "Basic's page about its copy says, in the private space, that it sees only the space's apps, and finds no signal"
adb shell input keyevent KEYCODE_HOME </dev/null
no_crash_since "$run_mark" "$BASIC" || fail "$(crash_said $? verify-private-space.sh "$BASIC")"
ok "no crash"
echo "== the private space check passed"

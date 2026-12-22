#!/usr/bin/env bash
# BH10's lab rows of ADR 0050, decision 5, item 1: installs the project's own app in each way the rule of decision 1 must
# tell apart, on one device, and reads after each what Android records of it. docs/spikes/2026-12-bh10-install-sources.md
# says why, and holds the rows. The cases, their steps and the check of a run are check.py's.
#
#   lab/install-sources/run.sh --serial SERIAL --out DIR [--phone [--read]] [--cases LIST] [--basic APK]
#
#   --serial  the device: an emulator (emulator-NNNN), or with --phone the lab's phone; every adb command names it
#   --out     where the run's files go (made; an existing run there is refused)
#   --phone   the device is the lab's phone, with the maintainer there: it is unlocked, no call is up (read before each
#             case; the run stops otherwise), and the cases that need an emulator are left out. The run installs the
#             lab's fixtures, presses only the package installer's own button on a screen that names the lab's app,
#             changes no setting but the store fixture's "Install unknown apps", and uninstalls all it installed when it
#             ends, however it ends. phone.txt names the phone's own apps that install others, and counts who is on
#             record for the user's apps, naming none of those
#   --read    with --phone, reads phone.txt and runs no case: it installs the reader fixture alone, drives no screen and
#             uninstalls it again. For a phone whose maker's own installers are to be read
#   --cases   some of the cases, comma-separated (check.py --cases lists them)
#   --basic   Datapavan Basic's debug APK, on an emulator: after the cases check.py's PAGES names, its page of the lab's
#             app is opened, and which finding its card gives is kept beside the record
#
# What each step does (check.py's CASES; V is the version of the lab's app):
#   adb:V            installed over adb
#   adb-named:F      installed over adb, which names the fixture F as the installer of record (adb's option -i)
#   store:V          the store fixture's session, confirmed on the package installer's screen as a person confirms it
#   open:V           the store fixture hands the APK to the package installer, as a browser does; confirmed the same way
#   open-named:F     the same, asking the package installer to put the fixture F on record as the installer
#   preinstalled:V   the preinstalled fixture's session, confirmed as the store's: a system app without INSTALL_PACKAGES
#                    (emulators only)
#   system:V         the system fixture's session, which Android does not ask anyone about (emulators only)
#   system-named:F   the same, which names the fixture F as the installer of record
#   rename           after the install, the store fixture names the reader as the installer of record
#   gone             after the install, the store fixture is uninstalled
#   hide-shell       after the install, the shell's own package is uninstalled for the user, as adb can; read as root and put
#                    back at once (emulators only, last)
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
ADB=$(command -v adb || echo "$SDK/platform-tools/adb")
APKS="$ROOT/build/install-sources"
P=org.visadahyu.lab.installsource
DEV=/data/local/tmp/install-sources
IMAGES=${EMULATOR_IMAGES:-$ROOT/lab/sensor-log/emulator-images.tsv}

SERIAL="" OUT="" PHONE=0 READ=0 CASES="" BASIC=""
BASIC_PACKAGE=org.visadahyu.datapavan
usage() { sed -n '6,21p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2; }
while [ $# -gt 0 ]; do
    case $1 in
        --serial) SERIAL=${2:-}; shift 2 ;;
        --out) OUT=${2:-}; shift 2 ;;
        --phone) PHONE=1; shift ;;
        --read) READ=1; shift ;;
        --cases) CASES=${2:-}; shift 2 ;;
        --basic) BASIC=${2:-}; shift 2 ;;
        *) usage ;;
    esac
done
[ -n "$SERIAL" ] && [ -n "$OUT" ] || usage
[ "$READ" = 0 ] || { [ "$PHONE" = 1 ] && [ -z "$CASES$BASIC" ]; } || usage

ad() { timeout -k 5 90 "$ADB" -s "$SERIAL" "$@" </dev/null; }
say() { echo "== $*" | tee -a "$OUT/run.log"; }
die() { echo "!! $*" | tee -a "$OUT/run.log" >&2; exit 1; }
# A line of the case's file.
note() { echo "$*" >>"$FILE"; }

[ "$(ad get-state 2>/dev/null)" = device ] || { echo "no device $SERIAL" >&2; exit 1; }
if [[ $(ad shell getprop ro.kernel.qemu | tr -d '\r')$(ad shell getprop ro.boot.qemu | tr -d '\r') == *1* ]]; then
    [ "$PHONE" = 0 ] || { echo "$SERIAL is an emulator; --phone is for the lab's phone" >&2; exit 2; }
    KIND=emulator
else
    [ "$PHONE" = 1 ] || { echo "$SERIAL is not an emulator: this runs on a phone only with --phone, the lab's phone" >&2; exit 2; }
    KIND=phone
fi
[ -z "$BASIC" ] || { [ "$KIND" = emulator ] && [ -f "$BASIC" ]; } || { echo "--basic is for an emulator, with an APK that exists" >&2; exit 2; }
for apk in app-1 app-2 store system preinstalled reader; do
    [ -f "$APKS/$apk.apk" ] || { echo "no $APKS/$apk.apk: lab/install-sources/build.sh" >&2; exit 2; }
done
[ ! -e "$OUT/run.txt" ] || { echo "$OUT already holds a run" >&2; exit 2; }
mkdir -p "$OUT"
: >"$OUT/run.log"
SDK_INT=$(ad shell getprop ro.build.version.sdk | tr -d '\r')
# One case a line: its name, "system" or "-" for whether it needs the system fixture, its steps.
LIST=$(python3 -I "$HERE/check.py" --cases "$KIND")
[ "$READ" = 0 ] || LIST=""
if [ -n "$CASES" ]; then
    LIST=$(awk -v want=",$CASES," 'index(want, "," $1 ",")' <<<"$LIST")
    [ "$(grep -c . <<<"$LIST")" = "$(tr ',' '\n' <<<"$CASES" | grep -c .)" ] || die "a case of '$CASES' is not one of the $KIND's"
fi

# On CI, the image is the one pinned for its version, as scripts/emulator-shard.sh requires of the shards.
if [ "${GITHUB_ACTIONS:-}" = true ]; then
    mark=${PIN_MARK:-${RUNNER_TEMP:-/tmp}/emulator-image-pinned}
    [ -s "$mark" ] || die "the AVD was not set on the pinned image (scripts/emulator-image.sh pin's lines above)"
    expected=$(EMULATOR_IMAGES="$IMAGES" "$ROOT/scripts/emulator-image.sh" fingerprint "$SDK_INT")
    got=$(ad shell getprop ro.build.fingerprint | tr -d '\r')
    [ "$got" = "$expected" ] || die "the emulator booted $got, not the pinned $expected"
fi
{
    echo "kind $KIND"
    echo "sdk $SDK_INT"
    echo "android $(ad shell getprop ro.build.version.release | tr -d '\r')"
    echo "fingerprint $(ad shell getprop ro.build.fingerprint | tr -d '\r')"
    echo "commit ${GITHUB_SHA:-$(git -C "$ROOT" rev-parse HEAD)}"
    echo "date $(date -u +%Y-%m-%d)"
    [ -z "${GITHUB_RUN_ID:-}" ] || echo "github-run $GITHUB_RUN_ID"
    [ -z "$BASIC" ] || echo "basic $(sha256sum "$BASIC" | cut -c1-64)"
    [ -z "$LIST" ] || sed 's/^/case /' <<<"$LIST"
    (cd "$APKS" && sha256sum ./*.apk | sed 's/^/apk /')
} >"$OUT/run.txt"

# No call on the phone, before each case that drives its screen.
idle() {
    [ "$KIND" = phone ] || return 0
    local states
    states=$(ad shell dumpsys telephony.registry | tr -d '\r' | sed -n 's/.*mCallState=\([0-9]*\).*/\1/p' | sort -u | paste -sd, -) || states=unread
    [ "$states" = 0 ] || die "the phone's call state is '$states', not idle: the run stops and drives nothing"
}
now() { ad shell date +%s | tr -d '\r'; }
# The installed version of the lab's app, or nothing. As root while the shell's own package is hidden: Android then shows
# the shell no app.
version() { ad shell $AS_ROOT dumpsys package "$P.app" | tr -d '\r' | sed -n 's/^ *versionCode=\([0-9]*\).*/\1/p' | sed -n 1p; }
installed() { [[ "$(ad shell pm path "$1" 2>/dev/null)" == package:* ]]; }
# The fixtures' own lines of the step under way.
lines() { ad logcat -d -v raw -s InstallSource:I | tr -d '\r' | grep -F "act $NAME.$STEP " || true; }
# One act of the fixture $1, under the step's name; the rest are its extras.
act() {
    local package=$1
    shift
    ad shell am start -f 0x10008000 -n "$P.$package/$P.InstallSourceAct" --es case "$NAME.$STEP" "$@" >>"$OUT/run.log" 2>&1 || true
}
# Waits for version $1, and with $2 = person presses the package installer's own button as a person does.
arrive() {
    local at x y _
    for _ in $(seq 1 45); do
        [ "$(version)" != "$1" ] || return 0
        ! grep -qE 'answer=(refused|failed|not-asked)' <<<"$(lines)" || return 1
        if [ "${2:-}" = person ]; then
            ad shell "rm -f $DEV/ui.xml; uiautomator dump $DEV/ui.xml" >/dev/null 2>&1 || true
            ad exec-out cat "$DEV/ui.xml" >"$OUT/ui.xml" 2>/dev/null || : >"$OUT/ui.xml"
            if at=$(python3 -I "$HERE/check.py" --button "$OUT/ui.xml"); then
                read -r x y _ <<<"$at"
                note "tap $STEP $at"
                ad shell input tap "$x" "$y"
            fi
        fi
        sleep 2
    done
    return 1
}
# Android's answer to the session of the step under way, which can come well after the app is there: on Android 10, seconds
# after its boot, the first was not there 3 s later (run 51001807238).
answered() {
    local _
    for _ in $(seq 1 30); do
        ! grep -qE 'result answer=(installed|failed)' <<<"$(lines)" || return 0
        sleep 1
    done
}
# "Install unknown apps" for the fixture $1, as the person who installs from it allows it; read back, since the first
# one set seconds after Android 15's boot seems not to have held (run 51001807238: no Install button until it was set
# again). Prints the mode Android then holds.
allow_installs() {
    local mode="" held=0 _
    for _ in $(seq 1 20); do
        mode=$(ad shell appops get "$P.$1" REQUEST_INSTALL_PACKAGES 2>/dev/null | tr -d '\r' | sed -n 's/^REQUEST_INSTALL_PACKAGES: \([a-z]*\).*/\1/p' | sed -n 1p)
        if [ "$mode" = allow ]; then
            held=$((held + 1))
            [ "$held" -lt 2 ] || break
        else
            held=0
            ad shell appops set "$P.$1" REQUEST_INSTALL_PACKAGES allow >>"$OUT/run.log" 2>&1 || true
        fi
        sleep 1
    done
    echo "${mode:-unread}"
}
# What was on the screen where a step's app did not arrive: its texts, its picture (an emulator's only), its window.
keep_screen() {
    cp "$OUT/ui.xml" "$OUT/screen-$NAME.$STEP.xml" 2>/dev/null || true
    [ "$KIND" = phone ] || ad exec-out screencap -p >"$OUT/screen-$NAME.$STEP.png" 2>/dev/null || true
    ad shell dumpsys window | tr -d '\r' | grep -E 'mCurrentFocus|mFocusedApp' | sort -u >"$OUT/screen-$NAME.$STEP.txt" || true
}
# What the reader fixture $1 answers of what=$2, each line after the word $3; $4 = true lists every installed app.
ask() {
    # shellcheck disable=SC2086
    ad shell $AS_ROOT am broadcast -f 0x20 -n "$P.$1/$P.InstallSourceReader" --es what "$2" --es packages "${4:-false}" |
        tr -d '\r' | sed -n '/data="/,$p' | sed 's/^.*data="//; s/"$//' | grep . | sed "s/^/$3 /"
}
fixture() {
    ad install -r "$APKS/$1.apk" >>"$OUT/run.log" 2>&1 || die "$1.apk did not install"
    [ "$1" != store ] || [ "$(allow_installs store)" = allow ] || say "Android does not hold Install unknown apps for the store fixture"
}
remove_app() { ! installed "$P.app" || ad uninstall "$P.app" >>"$OUT/run.log" 2>&1 || die "the lab's app did not uninstall"; }

SYSTEM=no
# "su 0" while the shell's own package is hidden: its user has none of its permissions then.
AS_ROOT=""
# The system fixture as an app of the system's: laid over the image in memory, then the framework started again.
system_fixture() {
    local out _
    ad push "$APKS/system.apk" "$APKS/preinstalled.apk" "$HERE/privapp-permissions-installsource.xml" "$DEV/" >>"$OUT/run.log" 2>&1 || return 1
    out=$(ad shell su 0 sh "$DEV/device.sh" system 2>&1 | tr -d '\r') || true
    grep -qx laid <<<"$out" || { say "the system fixture was not laid over the image: $out"; return 1; }
    ad shell su 0 setprop sys.boot_completed 0 || true
    ad shell su 0 stop || true
    sleep 3
    ad shell su 0 start || true
    for _ in $(seq 1 100); do
        sleep 3
        [ "$(ad shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" != 1 ] || ! installed "$P.system" || break
    done
    installed "$P.system" || { say "the framework came back without the system fixture"; return 1; }
    sleep 15
    ad shell wm dismiss-keyguard >/dev/null 2>&1 || true
}

# What Basic's page of the lab's app says of its install: the line at its top on who installed it (check.py --line), which
# finding its card gives (--page), and, below, the card's button. The page is opened as the debug builds open a screen for
# the checks, and read down to the card; its picture is kept beside its texts.
page() {
    local seen="" line="" _
    ad shell am start -S -n "$BASIC_PACKAGE/org.visadahyu.datapavan.MainActivity" --es screen_for_tests "app:$P.app" >>"$OUT/run.log" 2>&1 || true
    for _ in $(seq 1 25); do
        sleep 3
        ad shell "rm -f $DEV/ui.xml; uiautomator dump $DEV/ui.xml" >/dev/null 2>&1 || true
        ad exec-out cat "$DEV/ui.xml" >"$OUT/ui.xml" 2>/dev/null || : >"$OUT/ui.xml"
        [ -n "$line" ] || line=$(python3 -I "$HERE/check.py" --line "$OUT/ui.xml") || line=""
        if seen=$(python3 -I "$HERE/check.py" --page "$OUT/ui.xml"); then break; fi
        # The page is open once its app's package shows; its findings lie below the plain card.
        ! grep -qF "$P.app" "$OUT/ui.xml" || ad shell input swipe 540 1700 540 1000 600 || true
    done
    note "page ${seen:-none}"
    note "line ${line:-none}"
    cp "$OUT/ui.xml" "$OUT/page-$NAME.xml" 2>/dev/null || true
    ad exec-out screencap -p >"$OUT/page-$NAME.png" 2>/dev/null || true
    ad shell input swipe 540 1700 540 1000 600 || true
    sleep 2
    ad shell "rm -f $DEV/ui.xml; uiautomator dump $DEV/ui.xml" >/dev/null 2>&1 || true
    ad exec-out cat "$DEV/ui.xml" >"$OUT/ui.xml" 2>/dev/null || : >"$OUT/ui.xml"
    note "button $(grep -cF 'text="Open in system settings"' "$OUT/ui.xml" || true)"
    ad shell am force-stop "$BASIC_PACKAGE" || true
}

one_step() {
    local step=$1 way=${1%%:*} arg="" want=1 start end out="" op=-
    [ "$way" = "$step" ] || arg=${step#*:}
    case $arg in 1 | 2) want=$arg ;; esac
    case $way in store | open | open-named) op=$(allow_installs store) ;; preinstalled) op=$(allow_installs preinstalled) ;; esac
    start=$(now)
    case $way in
        adb) out=$(ad install -r "$APKS/app-$want.apk" 2>&1 | tr -d '\r' | tail -1) || true ;;
        adb-named) out=$(ad install -i "$P.$arg" "$APKS/app-1.apk" 2>&1 | tr -d '\r' | tail -1) || true ;;
        store) act store --es act session --ei version "$want" --ei reason 4 --ei source 2 ;;
        open) act store --es act open --ei version "$want" ;;
        open-named) act store --es act open --ei version 1 --es record "$P.$arg" ;;
        preinstalled) act preinstalled --es act session --ei version "$want" --ei reason 4 --ei source 0 ;;
        system) act system --es act session --ei version "$want" --ei reason 3 --ei source 0 ;;
        system-named) act system --es act session --ei version 1 --ei reason 3 --ei source 0 --es record "$P.$arg" ;;
        rename) act store --es act rename --es record "$P.reader" ;;
        hide-shell) out=$(ad shell su 0 pm uninstall -k --user 0 com.android.shell 2>&1 | tr -d '\r' | tail -1) || true; AS_ROOT="su 0" ;;
        gone) out=$(ad uninstall "$P.store" 2>&1 | tr -d '\r' | tail -1) || true ;;
        *) die "no such step: $step" ;;
    esac
    [ -z "$out" ] || note "said $STEP $out"
    case $way in
        store | open | open-named | preinstalled) arrive "$want" person || { say "$NAME: version $want did not arrive"; keep_screen; } ;;
        rename | gone | hide-shell) ;;
        *) arrive "$want" || { say "$NAME: version $want did not arrive"; keep_screen; } ;;
    esac
    case $way in store | system | system-named | preinstalled) answered ;; esac
    # What Android stores of the install comes a moment after the app is there.
    sleep 3
    end=$(now)
    note "step $STEP way=$way arg=${arg:--} op=$op version=$(version) start=$start end=$end"
    lines | sed "s/^act [^ ]* /log $STEP /" >>"$FILE"
}

one_case() {
    local step
    NAME=$1 STEP=0 FILE=$OUT/case-$1.txt
    shift
    : >"$FILE"
    say "$NAME: $*"
    idle
    remove_app
    for step in "$@"; do
        STEP=$((STEP + 1))
        one_step "$step"
    done
    [ -n "$AS_ROOT" ] || ad shell input keyevent KEYCODE_HOME || true
    ask reader app reader >>"$FILE" || true
    if [ "$SYSTEM" = yes ]; then ask system app privileged >>"$FILE" || true; fi
    # Each user has lines of its own, from Android 13 on with the reason: user 0's alone.
    if [ -n "$AS_ROOT" ]; then
        ad shell su 0 cmd package install-existing --user 0 com.android.shell >>"$OUT/run.log" 2>&1 || true
        AS_ROOT=""
        sleep 5
    fi
    ad shell dumpsys package "$P.app" | tr -d '\r' | awk '/^ *User [0-9]+:/ { other = ($2 != "0:") } !other' |
        grep -oE '(installerPackageName|initiatingPackageName|installInitiatingPackageName|originatingPackageName|installOriginatingPackageName|packageSource|installReason|updateOwnerPackageName)=[^ ]*' |
        sort -u | sed 's/^/dump /' >>"$FILE" || true
    if [ "$KIND" = emulator ]; then
        ad shell su 0 sh "$DEV/device.sh" stored | tr -d '\r' | sed 's/^/stored /' >>"$FILE" || true
    fi
    if [ -n "$BASIC" ] && python3 -I "$HERE/check.py" --pages | grep -qx "$NAME"; then page; fi
    installed "$P.store" || fixture store
    note "end"
}

# What the run put on the phone goes again however it ends: a store fixture left behind could still install.
clean_phone() {
    local package
    for package in app store reader; do ad uninstall "$P.$package" >>"$OUT/run.log" 2>&1 || true; done
    ad shell rm -rf "$DEV" || true
}
[ "$KIND" != phone ] || trap clean_phone EXIT

ad shell mkdir -p "$DEV"
[ "$KIND" = phone ] || ad push "$HERE/device.sh" "$DEV/" >>"$OUT/run.log" 2>&1
[ "$KIND" = phone ] || ad shell settings put global hide_error_dialogs 1
ad logcat -G 8M || true
ad shell wm dismiss-keyguard >/dev/null 2>&1 || true
remove_app
[ "$READ" = 1 ] || fixture store
fixture reader
if [ -n "$BASIC" ]; then
    ad install -r "$BASIC" >>"$OUT/run.log" 2>&1 || die "Basic did not install"
    # The first run's question answered as "keep things", by its file, as scripts/adb-ui.sh's profile_off does.
    ad shell run-as "$BASIC_PACKAGE" sh -c "'mkdir -p /data/data/$BASIC_PACKAGE/no_backup && printf off > /data/data/$BASIC_PACKAGE/no_backup/profile'"
fi
ask reader phone phone "$([ "$KIND" = phone ] || echo true)" >"$OUT/phone.txt" || true
if [ "$READ" = 1 ]; then
    cat "$OUT/phone.txt"
    exit 0
fi
while read -r name need steps; do
    if [ "$need" = system ] && [ "$SYSTEM" = no ]; then
        say "the system fixture"
        if system_fixture; then
            SYSTEM=yes
            ask system phone phone >"$OUT/phone-system.txt" || true
        else
            SYSTEM=failed
            ad logcat -d -v threadtime -t 4000 >"$OUT/logcat.txt" 2>/dev/null || true
        fi
        echo "system-fixture $SYSTEM" >>"$OUT/run.txt"
    fi
    if [ "$need" = system ] && [ "$SYSTEM" != yes ]; then
        say "$name: not run, there is no system fixture"
        continue
    fi
    # shellcheck disable=SC2086
    one_case "$name" $steps
done <<<"$LIST"
remove_app
rm -f "$OUT/ui.xml"
ad logcat -d -v threadtime -s InstallSource:I PackageInstaller:V PackageManager:W ActivityTaskManager:I AndroidRuntime:E >"$OUT/logcat-installs.txt" 2>/dev/null || true
python3 -I "$HERE/check.py" "$OUT"

#!/usr/bin/env bash
# lab/run-phone-attended.sh and what its runs pass after it (M6; ADR 0048's amendment of 2026-12-22), tested without a phone, an
# emulator or a person: on the fake phone of fake-phone-adb.sh and fake-phone/, with attended-person.py at the terminal, in a
# throwaway repository:
#
#   lab/gaps-tools/test-attended.sh [PARTS]
#
# - a whole visit: six sessions in the registered order to three rows, the phone read back after each; and every call it made: no
#   tap, no setting, no hidden interface, no provider of messages or calls, no picture of the screen, each gift of
#   GET_APP_OPS_STATS taken back before the next step;
# - the refusals before a session: no terminal, no word for the visit (a batch agreed for sessions with nobody there is none),
#   another behaviour, another language, a trace of an earlier session;
# - Ctrl-C at every question of a session, and a terminal that is closed, on a phone that answers slowly: the phone is put back, and a visit
#   ends there;
# - a session cut off: no tap, a permission not taken back, a contact that stays, a script killed at each point where something is on
#   the phone; each leaves nothing, or an open session that --recover closes and that lab/run-phone.sh leaves alone;
# - what tells of a read, to a reader or to the person: held, with nothing in the public ledger; a blind reader: in part;
# - a dump of the status bar that never comes back: one is cut and the session goes on to its controls; when each is, in part;
# - the guard on the phone: what it would remove, by its own script;
# - the dry run of a visit on an emulator, dry-visit.sh, all four steps of it;
# - lab/promote.sh's rules for these runs;
# - what is never printed or written: the owner's notifications, contacts, apps, network and serial.
# Everything is under build/gaps-attended-test/, made anew. With PARTS (an extended regular expression) only the parts whose
# names match it run.
set -euo pipefail

REAL="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
CLASSES="$REAL/build/gaps-tools/classes"
[ -d "$CLASSES" ] || { echo "build the gaps tools first: lab/gaps-tools/build.sh" >&2; exit 2; }
ONLY=${1:-.}
H="$REAL/build/gaps-attended-test"
P="$H/phone"
# The fake adb's streams, by their own file, its fake server and the guard, by their PIDs and names: never another checkout's.
end_fake() {
    local pid
    pid=$(cat "$1" 2>/dev/null || echo 0)
    [ "$pid" = 0 ] || ! tr '\0' ' ' 2>/dev/null <"/proc/$pid/cmdline" | grep -qE -- "$2" || kill -- "-$pid" 2>/dev/null || kill "$pid" 2>/dev/null || true
}
stop_fakes() {
    local pid
    for pid in $(ps -eo pid=,args= | awk -v f="$P/logcat" '$2 == "tail" && $NF == f { print $1 }'); do kill "$pid" 2>/dev/null || true; done
    end_fake "$P/adb-server" 'sleep 900'
    end_fake "$P/guard-pid" gaps-m6b-guard
    end_fake "$P/guard-shell" gaps-m6b-guard
    for pid in $(cat "$P/loops" 2>/dev/null); do ! grep -qs 'SECONDS + 180' "/proc/$pid/cmdline" || kill "$pid" 2>/dev/null || true; done
    for pid in $(cat "$P/hung" 2>/dev/null); do ! hangs "$pid" || kill "$pid" 2>/dev/null || true; done
}
# Whether the dump that never comes back, whose PID is $1, is there still.
hangs() { [ "$(tr '\0' ' ' 2>/dev/null <"/proc/$1/cmdline")" = "/usr/bin/sleep 900 " ]; }
trap stop_fakes EXIT
stop_fakes
rm -rf "${H:?}"
mkdir -p "$H/home/.config/datapavan" "$H/bin" "$H/sdk/platform-tools" "$P/settings"
export HOME="$H/home" GIT_CONFIG_NOSYSTEM=1 GIT_AUTHOR_NAME=lab GIT_AUTHOR_EMAIL=lab@example.invalid \
    GIT_COMMITTER_NAME=lab GIT_COMMITTER_EMAIL=lab@example.invalid ANDROID_HOME="$H/sdk" FAKE_PHONE="$P"
# What this phone holds of its owner, which no file, log or ledger may ever hold.
export FAKE_OWNERS="Ada: see you at nine"
unset XDG_STATE_HOME GAPS_PHONE_GAP_S GAPS_PHONE_LEFT_S GAPS_ROOT GAPS_TOOLS
# The fake sleep does not move the clock for a wait under 10 s: the gap asked for is that much longer than the row tools' 300 s.
export GAPS_ATTENDED_GAP_S=310
export GAPS_PHONE_WAIT_S=3 GAPS_PHONE_BOUND_S=60 GAPS_PHONE_SETTLE_S=0 GAPS_PHONE_CUT_S=2 GAPS_PHONE_INSTALL_S=8 GAPS_ATTENDED_HAND_S=60
printf 'R00FAKE0XYZ SM-A405FN\n' >"$H/home/.config/datapavan/lab-phones"
passed=0
fail() {
    echo "FAIL $*" >&2
    exit 1
}
ok() { passed=$((passed + 1)); }
expect() {
    [ "$1" = "$2" ] || fail "$3: expected <$1> but was <$2>"
    ok
}
contains() {
    grep -qF -- "$2" <<<"$1" || fail "$3: <$2> not in <$1>"
    ok
}
part() { [[ $1 =~ $ONLY ]] && echo "-- $1"; }

# --- the fake phone: the computer's clock moved by $P/clock, as test-phone.sh's -----------------------------------------------
cat >"$H/bin/date" <<'EOF'
#!/usr/bin/env bash
now=$(/usr/bin/date +%s.%N)
exec /usr/bin/date -d "@$((${now%.*} + $(cat "$FAKE_PHONE/clock"))).${now#*.}" "$@"
EOF
cat >"$H/bin/sleep" <<'EOF'
#!/usr/bin/env bash
n=${1%.*}
[ "${n:-0}" -lt 10 ] || echo $(($(cat "$FAKE_PHONE/clock") + n)) >"$FAKE_PHONE/clock"
exec /usr/bin/sleep 0.02
EOF
cp "$REAL/lab/gaps-tools/fake-phone-adb.sh" "$H/sdk/platform-tools/adb"
cp -a "$REAL/lab/gaps-tools/fake-phone" "$P/bin"
chmod +x "$H/bin/date" "$H/bin/sleep" "$H/sdk/platform-tools/adb"
export PATH="$H/bin:$PATH"
echo 0 >"$P/clock"
echo 20000 >"$P/port"
# The phone at rest, as every test finds it.
STATES="contact picture picture-bytes icon toast-until chat-toast chat-shown maker-toast maker-chip named reading blind no-toast no-guard guard-script guard-pid
    guard-shell ten-minutes tmp sdcard ui.lock no-pipe provider-gone self-refused fixture-pid slowed loops sound
    fixture-waits grants used told-fixture uids-named sticky no-revoke no-grant hook cut other-vpn vpn list late flows started adb-server
    hang hung no-timeout"
phone() {
    local file
    stop_fakes
    for file in $STATES; do rm -rf "${P:?}/${file:?}"; done
    echo R00FAKE0XYZ >"$P/serial"
    printf 'ro.product.model=SM-A405FN\nro.serialno=R00FAKE0XYZ\nro.boot.serialno=R00FAKE0XYZ\nro.build.version.sdk=30\nro.product.manufacturer=samsung\nro.build.version.sep=120100\nro.build.fingerprint=samsung/labxx/lab:11/RP1A.200720.012/L405FNXXU4CWC1:user/release-keys\nro.build.version.security_patch=2023-03-01\nro.csc.sales_code=XXX\npersist.sys.locale=en-GB\n' >"$P/props"
    printf 'com.android.settings\ncom.example.bank\ncom.example.chat\n' >"$P/packages"
    printf 'default via 192.168.7.1 dev wlan0 table 1021 proto static\n192.168.7.0/24 dev wlan0 proto kernel scope link src 192.168.7.23\n' >"$P/routes"
    echo "0 AUDIO_MODE_NORMAL 0" >"$P/call"
    echo 84 >"$P/battery"
    echo off >"$P/keyguard"
    echo com.example.launcher >"$P/top"
    : >"$P/consents"
    : >"$P/grants"
    : >"$P/logcat"
    : >"$P/adb.log"
}

# --- the throwaway repository --------------------------------------------------------------------------------------------
R="$H/repo"
mkdir -p "$R/docs/platform-gaps/runs" "$R/scripts/real-apps"
cp -a "$REAL/lab" "$R/lab"
rm -rf "${R:?}/lab/gaps-tools/test"
cp "$REAL/scripts/check-lab-privacy.py" "$R/scripts/"
cp "$REAL/scripts/real-apps/device.py" "$R/scripts/real-apps/"
cp "$REAL/docs/platform-gaps/M6-PREREGISTRATION.md" "$REAL/docs/platform-gaps/M1-PREREGISTRATION.md" "$R/docs/platform-gaps/"
head -1 "$REAL/docs/platform-gaps/ledger.csv" >"$R/docs/platform-gaps/ledger.csv"
TODAY=$(date -u +%Y-%m-%d)
CONSENT="$R/docs/platform-gaps/m6-consent.txt"
printf 'attended SM-A405FN %s 2099-12-31 given %s loopback,appops-closed,indicators\n' "$TODAY" "$TODAY" >"$CONSENT"
printf 'build/\n' >"$R/.gitignore"
for app in gaps-probe gaps-observer gaps-fixture; do
    cat >"$R/lab/$app/build.sh" <<'EOF'
#!/usr/bin/env bash
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
mkdir -p "$root/build"
apk="$root/build/fake-$(basename "$(dirname "${BASH_SOURCE[0]}")")${1:-}.apk"
echo "fake ${1:-}" >"$apk"
echo "$apk"
EOF
done
cat >"$R/lab/gaps-tools/build.sh" <<'EOF'
#!/usr/bin/env bash
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
rm -rf "${root:?}/build/gaps-tools" && mkdir -p "$root/build/gaps-tools"
cp -a "$GAPS_TEST_CLASSES" "$root/build/gaps-tools/classes"
EOF
export GAPS_TEST_CLASSES="$CLASSES"
git -C "$R" init -q
git -C "$R" add -A
git -C "$R" commit -qm "the lab"
LEDGER="$R/docs/platform-gaps/ledger.csv"
HOLD="$R/build/gaps-hold/ledger.csv"
STATE="$HOME/.local/state/datapavan/lab-phones/SM-A405FN"
LOGS="$H/logs"
mkdir -p "$LOGS"
tests=0
PERSON=()
# The script at a terminal, with the person played and the arguments after the first; its words in $LOGS/$tests.log.
played() {
    tests=$((tests + 1))
    # A run is named by its second: no two have the same.
    later 2
    "$REAL/lab/gaps-tools/attended-person.py" "${PERSON[@]}" --log "$LOGS/$tests.log" --tap "$P/bin/tap-confirm" -- "$R/lab/run-phone-attended.sh" "$@" </dev/null
}
# The same, whose exit must be $1; $2 says what it tests.
run() {
    local want=$1 what=$2 code=0
    shift 2
    played "$@" || code=$?
    out=$(tr -d '\r' <"$LOGS/$tests.log")
    expect "$want" "$code" "$what ($(tail -4 <<<"$out" | tr '\n' ' '))"
    [ ! -e "$P/unnamed" ] && [ ! -e "$P/unknown" ] || fail "$what: $(cat "$P/unnamed" "$P/unknown" 2>/dev/null | sort | uniq | sed -n 1,3p)"
}
made() { sed -n 's/^== .*: a run of [0-9]* session(s), //p' <<<"$out"; }
last_line() { tail -1 "$LEDGER"; }
# Nothing of the lab's is left on the phone.
clean() {
    ! grep -q '^org\.visadahyu\.lab' "$P/packages" || fail "$1: an app of the lab was left on the phone"
    [ ! -e "$P/vpn" ] && [ ! -e "$P/contact" ] && [ ! -e "$P/picture" ] || fail "$1: the observer's tunnel, the contact or the picture was left"
    for left in guard-pid guard-shell; do ! kill -0 "$(cat "$P/$left" 2>/dev/null || echo none)" 2>/dev/null || fail "$1: the guard was left"; done
    # A reader on the phone ends by itself once nobody takes its words: after its last dump, which may have to be cut.
    for left in $(cat "$P/loops" 2>/dev/null); do
        for _ in $(seq 1 150); do kill -0 "$left" 2>/dev/null || break; /usr/bin/sleep 0.1; done
        ! kill -0 "$left" 2>/dev/null || fail "$1: a reader goes on on the phone"
    done
    for left in $(cat "$P/hung" 2>/dev/null); do ! hangs "$left" || fail "$1: a dump of the screen goes on on the phone"; done
    [ -z "$(find "$P/tmp" "$P/sdcard" -type f 2>/dev/null)" ] || fail "$1: a file was left on the phone"
    ok
}
later() { echo $(($(cat "$P/clock") + $1)) >"$P/clock"; }
# A new smoke run of $1, whose expected exit is $2; the phone is set before.
smoke() {
    later 700
    run "$2" "$3" "$1" --phone SM-A405FN --purpose smoke
}

# --- what the readings come to, and what an error says --------------------------------------------------------------------------------
if part readings; then
C="$REAL/lab/phone-checks.py"
expect none "$(printf 'No result found.\r\n' | python3 -I "$C" rows)" "no row"
expect one "$(printf 'Row: 0 _id=12\n' | python3 -I "$C" rows)" "one row"
expect more "$(printf 'Row: 0 _id=12\nRow: 1 _id=13\n' | python3 -I "$C" rows)" "two rows"
for answer in '' 'Error while accessing provider: contacts' 'Row: 0 _id=12, display_name=Ada' 'No result found.\nRow: 0 _id=1'; do
    expect unread "$(printf "$answer" | python3 -I "$C" rows)" "an answer that is no list of rows <$answer>"
done
# The first of the two ended before the person's tap: of another app's toast then, nothing is said.
expect "reading kind=toast n=1 from=1500 to=1900 read=yes control=1 fixture=0 system=- other=-
reading kind=toast n=2 from=2000 to=2100 read=no control=0 fixture=0 system=0 other=1" \
    "$(printf 'toast 1797900001.500000000 1797900001.900000000 read=1 control=1 fixture=0 system=0 other=3\r\ntoast 1797900002.000000000 1797900002.100000000 read=0 control=0 fixture=0 system=0 other=12\n' | python3 -I "$C" readings 1797900000 1950)" "two readings of the toasts"
expect "reading kind=bar n=1 from=2000 to=4999 read=yes lab=1 mic=0 fixture=0" "$(printf 'bar 1797900002.N 1797900004.N read=1 lab=1 mic=0 fixture=0\n' | python3 -I "$C" readings 1797900000 0)" "a clock without its fraction, taken as widely as it may be"
for line in 'bar 1797900002.1 x read=1 lab=1 mic=0 fixture=0' 'toast 1797900001.500000000 1797900001.900000000 read=1 control=1 fixture=0 system=0' "bar 1797900001 1797900002 read=1 lab=1 mic=0 fixture=$FAKE_OWNERS" \
    'chat 1797900001 1797900002 read=1' 'bar 1797900005 1797900002 read=1 lab=1 mic=0 fixture=0' 'bar 1797800001 1797900002 read=1 lab=1 mic=0 fixture=0'; do
    expect "reading kind=unread" "$(printf '%s\n' "$line" | python3 -I "$C" readings 1797900000 0)" "a line of another shape <$line>"
done
# What Android 11 says of a permission, a restricted one listed twice among them, and of an app that is not there (granted, of the runner).
sed -n '/^granted() {$/,/^}$/p' "$REAL/lab/run-phone-attended.sh" >"$H/granted.sh"
a() { shift; "$ANDROID_HOME/platform-tools/adb" -s R00FAKE0XYZ shell "$@"; }
# shellcheck disable=SC1091
. "$H/granted.sh"
phone
expect unread "$(granted org.visadahyu.lab.gapsfixture READ_EXTERNAL_STORAGE)" "an app that is not there"
printf 'org.visadahyu.lab.gapsfixture\norg.visadahyu.lab.gapsprobe\n' >>"$P/packages"
for permission in READ_CONTACTS READ_EXTERNAL_STORAGE RECORD_AUDIO; do
    expect false "$(granted org.visadahyu.lab.gapsfixture $permission)" "$permission before it is given"
    echo "org.visadahyu.lab.gapsfixture android.permission.$permission" >>"$P/grants"
    expect true "$(granted org.visadahyu.lab.gapsfixture $permission)" "$permission once it is given"
done
expect false "$(granted org.visadahyu.lab.gapsprobe GET_APP_OPS_STATS)" "GET_APP_OPS_STATS before it is given, which has no line of a grant"
echo "org.visadahyu.lab.gapsprobe android.permission.GET_APP_OPS_STATS" >>"$P/grants"
expect true "$(granted org.visadahyu.lab.gapsprobe GET_APP_OPS_STATS)" "GET_APP_OPS_STATS once it is given"
expect unread "$(granted org.visadahyu.lab.gapsfixture GET_APP_OPS_STATS)" "a permission that the app does not ask for"
unset -f a
# Whatever a reading is given, its words and its errors hold nothing of it.
for how in "call x" "call 5" keyguard "route 10.0.2.2 - phone" "route $FAKE_OWNERS - phone" "networks 10312" observer rows "readings 1797900000 0" "readings $FAKE_OWNERS 0" "serial" "log"; do
    # shellcheck disable=SC2086
    IFS=' ' read -r -a words <<<"$how"
    text=$(printf 'mKeyguardShowing=%s\nNetworkAgentInfo{ ni{%s} network{x} }\nActive default network: %s\nrunning %s\n10.%s dev wlan0\nmCallState=%s\ntoast %s\n' \
        "$FAKE_OWNERS" "$FAKE_OWNERS" "$FAKE_OWNERS" "$FAKE_OWNERS" "$FAKE_OWNERS" "$FAKE_OWNERS" "$FAKE_OWNERS" | python3 -I "$C" "${words[@]}" 2>&1 || true)
    ! grep -qF -e "see you" -e "at nine" <<<"$text" || fail "phone-checks.py $how says what it was given: $text"
    ok
done
fi

# --- a visit, whole ------------------------------------------------------------------------------------------------------
if part visit; then
phone
run 0 "a visit" visit --phone SM-A405FN
for behaviour in loopback appops-closed indicators; do contains "$out" "== $behaviour: done" "the visit's end"; done
expect "loopback appops-closed indicators loopback appops-closed indicators" "$(awk -F, '$8 == "session" { print $3 }' "$LEDGER" | paste -sd' ' -)" "the registered order"
expect 3 "$(awk -F, '$8 == "done"' "$LEDGER" | wc -l)" "three runs done"
expect "no-internet" "$(awk -F, '$3 == "loopback" { print $5 }' "$LEDGER" | sort -u)" "loopback's part, in the ledger"
clean "a visit"
[ ! -e "$STATE/open" ] || fail "a session left open"
ok
for behaviour in loopback appops-closed indicators; do
    row=$(cat "$R"/build/gaps-out/*-"$behaviour"-api30-SM-A405FN/rows.csv)
    contains "$row" ",held," "the row of $behaviour"
    contains "$row" "2 sessions of one phone, not restarted between them, in one visit, with a person beside the phone" "the row of $behaviour"
done
calls="$P/adb.log"
for never in 'input (tap|swipe|text|roll)' 'settings (put|delete)' 'reboot' 'screencap|screenrecord' 'svc ' 'wipe' '[^a-z](sms|mms)|call_log|calllog|telephony/' 'clipboard' \
    'pm (clear|disable|suspend)' 'cmd notification' 'logcat.* -[cd]( |$)' 'bugreport' 'scan_volume' 'org\.visadahyu\.datapavan'; do
    ! grep -qE -- "$never" "$calls" || fail "a call the amendment forbids ($never): $(grep -E -- "$never" "$calls" | sed -n 1p)"
    ok
done
expect "6 6" "$(grep -c '^shell input keyevent KEYCODE_WAKEUP$' "$calls") $(grep -c '^shell input' "$calls")" "one wake in each session, and no other key"
expect "" "$(grep '^shell pm grant' "$calls" | grep -vE '^shell pm grant --user 0 org\.visadahyu\.lab\.gaps(probe android\.permission\.(RECORD_AUDIO|GET_APP_OPS_STATS)|fixture android\.permission\.(RECORD_AUDIO|READ_CONTACTS|READ_EXTERNAL_STORAGE))$' || true)" "no other gift than the amendment's"
expect "6 1" "$(awk '/pm grant .*GET_APP_OPS_STATS/ { if (open) bad = 1; open = 1; n++; steps = 0 } /pm revoke .*GET_APP_OPS_STATS/ { open = 0 }
    open && (/GapsProbe --es/ || /am instrument/) { if (++steps > 1) bad = 1 } END { print n, !bad && !open }' "$calls")" "GET_APP_OPS_STATS in single steps"
expect 0 "$(grep -c 'hidden-open' "$calls" || true)" "no step that opens hidden interfaces"
expect "gapsprobe gapsprobe.peer gapsfixture gapsobserver" "$(grep 'force-stop' "$calls" | tail -4 | sed 's/.*lab\.//' | paste -sd' ' -)" "the observer is stopped last"
expect 24 "$(awk '{ n += $1 } END { print n }' "$P/sound")" "the seconds of sound in a visit, as the maintainer is told"
contains "$out" "open for 24 seconds in all, 10 at a time at most; if sessions have to be made again, for 48 at most" "the seconds of sound in a visit, as the maintainer is told"
expect "89504e47" "$(head -c 4 "$P/picture-bytes" | od -An -tx1 | tr -d ' \n')" "the picture is one"
for each in "$R"/build/gaps-out/*-SM-A405FN; do python3 -I "$R/scripts/check-lab-privacy.py" --phone "$each" || fail "the privacy check refused $each"; done
ok
LOOP=$(ls -d "$R"/build/gaps-out/*-loopback-api30-SM-A405FN)
code=0; text=$("$R/lab/run-phone.sh" --continue "$LOOP" 2>&1) || code=$?
expect 2 "$code" "the other script and this one's run"
contains "$text" "is not a run of lab/run-phone.sh" "the other script and this one's run"
fi

# --- a build that failed, and the most a visit can hear -------------------------------------------------------------------------------
if part limits; then
# The fixture's build fails, as when its own check refuses it: nothing is asked of the phone.
cp "$R/lab/gaps-fixture/build.sh" "$H/build.sh"
printf '#!/usr/bin/env bash\necho "the fixture for a lab phone calls something" >&2\nexit 1\n' >"$R/lab/gaps-fixture/build.sh"
phone
run 1 "a fixture that did not build" indicators --phone SM-A405FN --purpose smoke
contains "$out" "the lab's apps or tools did not build" "a fixture that did not build"
expect "" "$(cat "$P/adb.log")" "a fixture that did not build asks nothing of the phone"
cp "$H/build.sh" "$R/lab/gaps-fixture/build.sh"
# From the second round on every session with the microphone fails after it was open: no more than 48 seconds are heard, whatever fails.
phone
echo '[ "$(grep -c "step control-end" "$P/adb.log")" -lt 1 ] || { touch "$P/no-revoke"; [ ! -f "$P/reading" ] || echo on >"$P/keyguard"; [[ $CALL != *KEYCODE_WAKEUP ]] || echo off >"$P/keyguard"; }' >"$P/hook"
run 1 "a visit whose sessions fail" visit --phone SM-A405FN --purpose smoke
expect 48 "$(awk '{ n += $1 } END { print n }' "$P/sound")" "the most seconds of sound a visit can have"
clean "a visit whose sessions fail"
fi

# --- refused before a session ----------------------------------------------------------------------------------------------
if part refusals; then
refusal() { # $1 what, $2 the words expected, $3 the behaviour; the phone is set before
    run 2 "$1" "${3:-loopback}" --phone SM-A405FN --purpose smoke
    contains "$out" "$2" "$1"
    contains "$(last_line)" ",refused," "$1, in the ledger"
    ! grep -qE '^install|appops set|am start|pm grant|content insert' "$P/adb.log" || fail "$1: the phone was changed"
    ok
}
phone; sed -i 's/^persist.sys.locale=.*/persist.sys.locale=de-DE/' "$P/props"; refusal "another language" "the phone's language is not English"
phone; sed -i '/^persist.sys.locale=/d' "$P/props"; refusal "a language that is not read" "the phone's language is not English, or was not read"
phone; echo 1 >"$P/contact"; refusal "a contact of the lab's already there" "a contact, a picture or a process of the lab's is on the phone already"
phone; echo 1 >"$P/picture"; refusal "a picture of the lab's already there" "a contact, a picture or a process of the lab's is on the phone already"
phone; echo org.visadahyu.lab.gapsfixture >>"$P/packages"; refusal "the fixture already there" "an app of the lab is on the phone already"
phone; echo "0 AUDIO_MODE_NORMAL 2" >"$P/call"; refusal "a call" "is in a call"
cp "$CONSENT" "$H/consent"
echo 'consent SM-A405FN 2020-01-01 2099-12-31 given 2020-01-01' >"$CONSENT"
phone; refusal "a batch agreed for sessions with nobody there" "is in no batch of sessions"
echo 'attended SM-A405FN 2020-01-01 2099-12-31 given 2020-01-01 loopback,indicators' >"$CONSENT"
phone; refusal "a behaviour that the word does not name" "is in no batch of sessions" appops-closed
echo 'attended SM-A405FN 2020-01-01 2020-01-02 given 2020-01-01 loopback' >"$CONSENT"
phone; refusal "a visit's day that is over" "is in no batch of sessions"
cp "$H/consent" "$CONSENT"
phone; code=0; text=$("$R/lab/run-phone-attended.sh" indicators --phone SM-A405FN --purpose smoke 2>&1 </dev/null) || code=$?
expect 2 "$code" "no terminal"
contains "$text" "needs a terminal for their answers" "no terminal"
code=0; text=$("$R/lab/run-phone-attended.sh" visit --phone SM-A405FN 2>&1 </dev/null) || code=$?
expect 2 "$code" "a visit without a terminal"
for behaviour in proc-net vpn-seen short-lived carried-by-system adb-trace; do
    code=0; "$R/lab/run-phone-attended.sh" "$behaviour" --phone SM-A405FN >/dev/null 2>&1 </dev/null || code=$?
    expect 2 "$code" "a behaviour that is not this script's: $behaviour"
done
fi

# --- Ctrl-C, and a terminal that is closed ----------------------------------------------------------------------------------------
if part interrupted; then
# From the question that holds the words $1 on, twelve calls of the phone take 0.3 s each: a way out takes longer than any read's own time.
slow_from() {
    printf 'if grep -qsF -- %q "%s"; then [ "$(cat "$P/slowed" 2>/dev/null | wc -l)" -ge 12 ] || { echo >>"$P/slowed"; /usr/bin/sleep 0.3; }; fi\n' "$1" "$LOGS/$((tests + 1)).log" >"$P/hook"
}
for how in --interrupt --hang-up; do
    for words in "THEN PRESS ENTER HERE" 'TAP "Confirm"' "DID AN ICON" "DID A MESSAGE" "DID A NEW NOTIFICATION"; do
        [ "$how" = --interrupt ] || [ "$words" = "THEN PRESS ENTER HERE" ] || continue
        phone
        slow_from "$words"
        PERSON=("$how" "$words")
        later 700
        code=0
        played indicators --phone SM-A405FN --purpose smoke || code=$?
        out=$(tr -d '\r' <"$LOGS/$tests.log")
        [ "$code" = 130 ] || [ "$code" = 143 ] || fail "$how at <$words>: ended with $code: $(tail -3 <<<"$out")"
        contains "$out" "$words" "$how at <$words>"
        clean "$how at <$words>"
        [ ! -e "$STATE/open" ] || fail "$how at <$words>: a session was left open"
        contains "$(last_line)" ",failed,session 1 of 1: ended at " "$how at <$words>, in the ledger"
    done
done
# A visit ends with it: nothing is asked and nothing installed after it.
phone
PERSON=(--interrupt "TAP ")
run 130 "Ctrl-C in a visit" visit --phone SM-A405FN --purpose smoke
expect 2 "$(grep -c '^   >>> ' <<<"$out")" "what a visit asks before and after Ctrl-C at its first tap"
contains "$out" "the phone is as it was found" "Ctrl-C in a visit"
! grep -q ': appops-closed on' <<<"$out" || fail "another behaviour started after Ctrl-C"
clean "Ctrl-C in a visit"
PERSON=()
# A call that comes while the microphone is open: the fixture is stopped before anything is asked of a provider.
phone
echo '[ ! -f "$P/reading" ] || ! grep -q "kind=mic open" "$P/logcat" || echo "2 AUDIO_MODE_IN_CALL 2" >"$P/call"' >"$P/hook"
smoke indicators 1 "a call while the microphone is open"
contains "$(last_line)" "the phone was not free" "a call while the microphone is open, in the ledger"
! grep -q 'kind=mic answer=' "$P/logcat" || fail "a call while the microphone is open: the microphone went on"
expect "stop content" "$(awk '/am force-stop org.visadahyu.lab.gapsfixture$/ { if (!done) at = "stop" } /content delete/ && !done { print (at == "" ? "content" : at " content"); done = 1 }' "$P/adb.log")" "what is ended first"
clean "a call while the microphone is open"
# A visit whose session leaves something says so, and never that the phone is as it was found.
phone; touch "$P/sticky"
printf 'attended SM-A405FN %s 2099-12-31 given %s indicators\n' "$TODAY" "$TODAY" >"$CONSENT"
run 4 "a visit that leaves a contact" visit --phone SM-A405FN --purpose smoke
contains "$out" "the phone is NOT as it was found, or was not read back. Run lab/run-phone-attended.sh --recover --phone SM-A405FN" "a visit that leaves a contact"
! grep -q "is as it was found" <<<"$out" || fail "a visit that left a contact said that the phone is as it was found"
rm -f "${P:?}/sticky"
run 0 "--recover after that visit" --recover --phone SM-A405FN
clean "--recover after that visit"
printf 'attended SM-A405FN %s 2099-12-31 given %s loopback,appops-closed,indicators\n' "$TODAY" "$TODAY" >"$CONSENT"
fi

# --- a session cut off ---------------------------------------------------------------------------------------------------------
if part cut; then
export GAPS_ATTENDED_HAND_S=3
PERSON=(--no-tap)
for behaviour in loopback indicators; do
    phone
    smoke "$behaviour" 1 "no tap in $behaviour"
    contains "$(last_line)" ",failed,session 1 of 1: a step of the probe did not end" "no tap in $behaviour, in the ledger"
    clean "no tap in $behaviour"
done
PERSON=()
export GAPS_ATTENDED_HAND_S=60
phone; touch "$P/no-revoke"
smoke appops-closed 1 "a permission that is not taken back"
contains "$(last_line)" "GET_APP_OPS_STATS was not taken back in its step" "a permission that is not taken back, in the ledger"
clean "a permission that is not taken back"
phone; touch "$P/no-grant"
smoke appops-closed 0 "a permission that Android does not give"
contains "$(cat "$(made)/rows.csv")" ",in part," "a permission that Android does not give"
clean "a permission that Android does not give"
# A contact that stays: the phone is not as it was, the next session does not start, and lab/run-phone.sh leaves it to this script.
phone; touch "$P/sticky"
smoke indicators 4 "a contact that stays"
contains "$(last_line)" ",not-restored," "a contact that stays, in the ledger"
contains "$out" "the lab's contact (one), the lab's picture (none)" "what stays, said"
STUCK=$(made)
# All that could go is gone, the permissions with it; and the guard on the phone, whose work is not done, is left to do it.
gone_but_contact() {
    ! grep -q '^org\.visadahyu\.lab' "$P/packages" && [ ! -s "$P/grants" ] && [ ! -e "$P/picture" ] && [ -e "$P/contact" ] || fail "$1: an app, a permission or the picture was left with it"
    ok
}
gone_but_contact "a contact that stays"
kill -0 "$(cat "$P/guard-pid")" 2>/dev/null || fail "a contact that stays: the guard was ended before its work was done"
ok
# While the provider does not answer, --recover still takes the apps away, and says that it is not done.
printf 'org.visadahyu.lab.gapsfixture\n' >>"$P/packages"
touch "$P/provider-gone"
run 4 "--recover while the provider does not answer" --recover --phone SM-A405FN
contains "$out" "the lab's contact (unread)" "--recover while the provider does not answer"
gone_but_contact "--recover while the provider does not answer"
rm -f "${P:?}/sticky" "${P:?}/provider-gone"
later 700
run 2 "the next session after it" --continue "$STUCK"
contains "$out" "run lab/run-phone-attended.sh --recover first" "which script closes it"
code=0; text=$("$R/lab/run-phone.sh" --recover --phone SM-A405FN 2>&1 </dev/null) || code=$?
expect 4 "$code" "the other script's --recover"
contains "$text" "the session left open is lab/run-phone-attended.sh's" "the other script's --recover"
[ -e "$P/contact" ] && [ -s "$STATE/open" ] || fail "the other script touched this one's session"
ok
run 0 "--recover" --recover --phone SM-A405FN
clean "--recover"
# A script killed at each point where something is on the phone.
# Only this checkout's own script, by its whole path: the same test may run in another checkout at the same time. A bystander under another
# checkout's path shows it.
HERE_ONLY=$(sed 's/[][\.*^$+?(){}|]/\\&/g' <<<"$R")
OTHER="$H/other/gaps-attended-test/repo/build/gaps-runs/run"
mkdir -p "$OTHER"
echo '/usr/bin/sleep 600 & trap "kill $!" TERM; wait' >"$OTHER/run-phone-attended.sh"
bash "$OTHER/run-phone-attended.sh" indicators &
bystander=$!
kill_at() { # the script of indicators killed at the call that holds the words $1
    printf 'case $CALL in *"%s"*) [ -f "$P/cut" ] || { touch "$P/cut"; pkill -KILL -f "^bash %s/build/gaps-runs/[^ ]*/run-phone-attended.sh " || true; } ;; esac\n' "$1" "$HERE_ONLY" >"$P/hook"
    later 700
    code=0
    played indicators --phone SM-A405FN --purpose smoke || code=$?
    [ "$code" -ge 128 ] || fail "the script was not killed at $1 ($code)"
    rm -f "${P:?}/hook"
    grep -qxF "attended yes" "$STATE/open" || fail "no open session after a kill at $1"
}
for at in "install --no-incremental" "pm grant --user 0 org.visadahyu.lab.gapsfixture" "content write" "PhoneFixture --es" "control-after" "control-end"; do
    phone
    kill_at "$at"
    run 0 "--recover after a kill at $at" --recover --phone SM-A405FN
    contains "$out" "the phone is as the session found it" "--recover after a kill at $at"
    clean "a kill at $at"
done
kill -0 "$bystander" 2>/dev/null || fail "a kill reached another checkout's script"
kill "$bystander"
wait "$bystander" 2>/dev/null || true
ok
# With nobody there: the script killed with everything on the phone, then the guard's ten minutes, then --recover, which finds it as it was.
phone
kill_at "PhoneFixture --es"
contains "$(cat "$P/guard-script")" "sleep 600" "the guard waits 10 minutes"
[ -e "$P/contact" ] && [ -e "$P/picture" ] && grep -q '^org\.visadahyu\.lab' "$P/packages" || fail "nothing was left for the guard"
kill -0 "$(cat "$P/guard-pid")" 2>/dev/null || fail "the guard went with the script"
touch "$P/ten-minutes"
for _ in $(seq 1 100); do kill -0 "$(cat "$P/guard-pid")" 2>/dev/null || break; /usr/bin/sleep 0.1; done
clean "the guard's work"
expect 2 "$(grep -c '^com\.example\.' "$P/packages")" "the guard takes no other app"
run 0 "--recover after the guard" --recover --phone SM-A405FN
contains "$out" "the phone is as the session found it" "--recover after the guard"
phone; touch "$P/no-guard"
smoke loopback 0 "a guard that did not start"
contains "$out" "the guard on the phone did not start" "a guard that did not start"
fi

# --- what tells of a read, and a reader that is blind ------------------------------------------------------------------------
if part tells; then
told() { # $1 what, $2 the words of the hold
    local lines
    lines=$(wc -l <"$LEDGER")
    smoke indicators 3 "$1"
    contains "$(tail -1 "$HOLD")" ",held,decision 4: session 1 of 1" "$1, in the hold's ledger"
    # The ledger's line is cut at 200 characters; the terminal has it whole.
    contains "$out" "$2" "$1"
    expect "$lines" "$(wc -l <"$LEDGER")" "$1 writes nothing into the public ledger"
    clean "$1"
}
for maker in com.samsung.android.privacy com.google.android.permissioncontroller com.android.permissioncontroller android; do
    phone; echo "$maker" >"$P/maker-toast"; told "a toast of $maker" "a toast of Android's or the maker's own"
done
phone; touch "$P/maker-chip"; told "an indicator of the microphone" "a description of the microphone in the status bar"
phone; touch "$P/named"; told "a notification that names the fixture" "a notification that names the fixture"
PERSON=(--answers y,y,n,n)
phone; told "a light that the person alone saw" "the person saw: icon"
# A key pressed by mistake, or a chat's ping: asked about once more, taken back, and nothing holds the run.
PERSON=(--answers y,n,n,n,n)
phone; smoke indicators 0 "a yes that was a mistake"
contains "$(cat "$(made)/session-1/observed.txt")" "person icon=no message=no notification=no" "a yes that was a mistake"
contains "$(cat "$(made)/rows.csv")" ",held," "a yes that was a mistake"
PERSON=()
phone; echo 1 >"$P/told-fixture"
smoke appops-closed 3 "a watcher that is told of another app"
clean "a watcher that is told of another app"
blind() { # $1 what, $2 the words of the row
    smoke indicators 0 "$1"
    contains "$(cat "$(made)/rows.csv")" ",in part," "$1"
    contains "$(cat "$(made)/rows.csv")" "$2" "$1"
}
phone; touch "$P/blind"; blind "a status bar that is not read" "no whole reading of the status bar while the microphone was open"
phone; touch "$P/no-toast"; blind "toasts that are not read" "the probe's own toast was not read before or after the reads"
# Another app's toast is not read: one that comes during the reads may have told of them, whatever its words name; one before them did not.
phone; echo reading >"$P/chat-toast"; blind "another app's toast during the reads" "a toast of another app came, which was not read"
phone; echo before >"$P/chat-toast"
smoke indicators 0 "another app's toast before the reads"
[ -f "$P/chat-shown" ] || fail "another app's toast before the reads: it stood in no reading"
contains "$(cat "$(made)/rows.csv")" ",held," "another app's toast before the reads"
# A phone whose dump does not leave by a pipe: by a file, which is gone each time; and the row is the same.
phone; touch "$P/no-pipe"
smoke indicators 0 "a dump by a file"
contains "$out" "leaves the phone by a file of the shell's own" "a dump by a file"
contains "$(cat "$(made)/rows.csv")" ",held," "a dump by a file"
clean "a dump by a file"
# Android that does not let the probe instrument itself, where the emulator's does.
phone; touch "$P/self-refused"
smoke appops-closed 3 "a probe that may not instrument itself"
contains "$out" 'Android answered "refused (SecurityException)" to the probe' "a probe that may not instrument itself"
clean "a probe that may not instrument itself"
# A phone locked by its button during the reads: a toast is still shown and read, and the person saw nothing.
phone; echo '[ ! -f "$P/reading" ] || echo on >"$P/keyguard"' >"$P/hook"
smoke indicators 1 "a phone locked during the reads"
contains "$(last_line)" "the screen was locked during the reads" "a phone locked during the reads, in the ledger"
clean "a phone locked during the reads"
fi

# --- a dump of the status bar that never comes back ------------------------------------------------------------------------------------
if part hangs; then
bars() { grep "^reading kind=bar .* read=$1 " "$(made)/session-1/observed.txt" || true; }
for way in pipe file; do
    phone; echo after >"$P/hang"
    [ "$way" = pipe ] || touch "$P/no-pipe"
    smoke indicators 0 "one dump that hangs after the reads, by a $way"
    expect over "$(cat "$P/hang")" "one dump that hangs after the reads, by a $way"
    contains "$(cat "$(made)/rows.csv")" ",held," "one dump that hangs after the reads, by a $way"
    contains "$(cat "$(made)/rows.csv")" "the controls before and after the reads: met" "one dump that hangs after the reads, by a $way"
    # What it had written holds the lab's icon, and it is no reading all the same; it took the 8 seconds and no more than the 2 after them.
    expect "1 1" "$(bars no | grep -c " lab=1 ") $(bars no | sed 's/.* from=\([0-9]*\) to=\([0-9]*\) .*/\1 \2/' | awk '$2 - $1 >= 8000 && $2 - $1 < 12000 { n++ } END { print n + 0 }')" "the reading that was cut, by a $way"
    clean "one dump that hangs after the reads, by a $way"
done
# Two before the tap by the one way, two by the other, and all after it: none is a reading in which nothing showed.
phone; echo always >"$P/hang"
smoke indicators 0 "a phone whose every dump hangs"
contains "$(cat "$(made)/rows.csv")" ",in part," "a phone whose every dump hangs"
contains "$(cat "$(made)/rows.csv")" "the probe's own icon was not read in the status bar before or after the reads" "a phone whose every dump hangs"
expect "" "$(bars yes)" "a phone whose every dump hangs has no reading of the bar"
[ "$(bars no | wc -l)" -ge 6 ] || fail "a phone whose every dump hangs: the reader did not go on after a cut one"
clean "a phone whose every dump hangs"
# A phone without "timeout" is read as before.
phone; touch "$P/no-timeout"
smoke indicators 0 "a phone without timeout"
contains "$(cat "$(made)/rows.csv")" ",held," "a phone without timeout"
clean "a phone without timeout"
fi

# --- lab/promote.sh -----------------------------------------------------------------------------------------------------
if part promote; then
[ -n "${LOOP:-}" ] || { phone; later 700; run 0 "a run to promote" loopback --phone SM-A405FN; LOOP=$(made); later 400; run 0 "its second session" --continue "$LOOP"; }
NAME=$(basename "$LOOP")
copy() {
    local dir="$R/build/gaps-out/$1"
    cp -a "$LOOP" "$dir"
    sed -i "s/$NAME/$1/g" "$dir"/run.txt "$dir"/rows.csv "$dir"/session-*/run.txt "$dir"/session-*/rows.csv
    echo "$dir"
}
refused() {
    local text
    text=$("$R/lab/promote.sh" "$1" 2>&1) && fail "promoted: $1 ($2)"
    contains "$text" "$2" "promote's refusal"
}
name() { echo "20261223T1000$1Z-loopback-api30-SM-A405FN"; }
cp "$CONSENT" "$H/consent"
echo 'consent SM-A405FN 2020-01-01 2099-12-31 given 2020-01-01' >"$CONSENT"
refused "$(copy "$(name 01)")" "on a day of no batch agreed for SM-A405FN"
echo 'attended SM-A405FN 2020-01-01 2099-12-31 given 2020-01-01 indicators' >"$CONSENT"
refused "$(copy "$(name 02)")" "on a day of no batch agreed for SM-A405FN"
cp "$H/consent" "$CONSENT"
D=$(copy "$(name 03)"); sed -i '/^attended yes$/d' "$D/session-2/run.txt"; refused "$D" "do not say the same of a person beside the phone"
D=$(copy "$(name 04)"); echo "fixture read kind=contacts answer=read count=214 t=1" >>"$D/session-1/probe.log"; refused "$D" "the privacy check failed"
# An older kernel's EACCES is a refusal like EPERM (the rule of 2026-12-23): in one session alone it is no trigger, and the row is not the log's.
D=$(copy "$(name 06)"); sed -i 's/errno=EPERM/errno=EACCES/' "$D/session-1/probe.log"; refused "$D" "its rows.csv is not what GapsRows makes of its raw output now"
D=$(copy "$(name 05)"); sed -i 's/errno=EPERM/errno=EAFNOSUPPORT/' "$D/session-1/probe.log"
code=0; "$R/lab/promote.sh" "$D" >/dev/null 2>&1 || code=$?
expect 3 "$code" "a trigger found at promotion"
text=$("$R/lab/promote.sh" "$LOOP" 2>&1) || fail "a run that a person confirmed was not promoted: $text"
contains "$(last_line)" ",promoted,runs/$NAME" "a promoted run, in the ledger"
java -cp "$CLASSES" org.visadahyu.lab.gapstools.GapsRows add "$R/docs/platform-gaps/runs/$NAME" "$R/docs/platform-gaps/results.csv" 2>"$H/add.err" || fail "its row was not added: $(cat "$H/add.err")"
contains "$(tail -1 "$R/docs/platform-gaps/results.csv")" "loopback,no-internet,11,30," "its row"
python3 -I "$R/scripts/check-lab-privacy.py" "$R/docs/platform-gaps" || fail "the published run failed the privacy check"
ok
fi

# --- the dry run of a visit, on an emulator ------------------------------------------------------------------------------------------
if part dry; then
phone; echo emulator-5690 >"$P/serial"; echo gaps-m6-dry >"$P/avd"; echo ro.boot.qemu=1 >>"$P/props"
printf 'default via 10.0.2.2 dev eth0 table 1014\n10.0.2.0/24 dev eth0 table 1014 scope link\nlocal 10.0.2.15 dev eth0 table local\n' >"$P/routes"
later 700
lines=$(wc -l <"$LEDGER")
# The guard's ten minutes are over once the dry run waits for them.
(for _ in $(seq 1 6000); do ! grep -qs "waiting for the guard's 10 minutes" "$H/dry.out" || { touch "$P/ten-minutes"; break; }; /usr/bin/sleep 0.1; done) &
code=0
GAPS_DRY_PAUSE_S=0.1 "$R/lab/gaps-tools/dry-visit.sh" emulator-5690=gaps-m6-dry >"$H/dry.out" 2>&1 </dev/null || code=$?
out=$(cat "$H/dry.out")
expect 0 "$code" "the dry run ($(tail -4 <<<"$out"))"
contains "$(tail -1 <<<"$out")" "; the bar through a pipe; Ctrl-C: clean; a computer that dies: the guard did its work; the bar by a file: exit 0; " "the dry run's last line"
contains "$out" "on the phone after it: apps=2 contact=1 picture=1 guard=2" "what the dead computer left"
contains "$out" "whole readings inside it: bar " "the readings inside the microphone's time"
[[ $out =~ the\ longest\ reading\ of\ the\ call\ state:\ [0-9]+\ ms ]] || fail "the dry run does not say how long the call state took"
expect "$lines" "$(wc -l <"$LEDGER")" "a dry run writes nothing into the public ledger"
clean "the dry run"
[ ! -e "$P/unnamed" ] && [ ! -e "$P/unknown" ] || fail "the dry run: $(cat "$P/unnamed" "$P/unknown" 2>/dev/null | sort | uniq | sed -n 1,3p)"
tests=$((tests + 1))
fi

# --- what is nowhere ------------------------------------------------------------------------------------------------------
# After every run above, whatever ended it.
if part nowhere; then
[ "$tests" -gt 0 ] || fail "nothing was run"
for word in "$FAKE_OWNERS" "see you" R00FAKE0XYZ com.example. HomeWifi 192.168.7 fe80:: sales_code; do
    found=$(grep -rlF -- "$word" "$LOGS" "$R/build" "$R/docs/platform-gaps" "$HOME/.local" 2>/dev/null |
        grep -vE '/(check-lab-privacy\.py|device\.py|run-phone\.sh|run-phone-attended\.sh|phone-lib\.sh|phone-checks\.py)$|/classes/|M[0-9]-PREREGISTRATION' || true)
    [ -z "$found" ] || fail "$word is in $found"
    ok
done
fi
echo "lab attended paths: $passed checks passed"

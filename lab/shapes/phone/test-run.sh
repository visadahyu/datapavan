#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# The test of run.sh on a phone that is none (standins/adb.py): each of its rules, by what it keeps, what it says and what it sends. No device, no emulator, no adb.
#
#   lab/shapes/phone/test-run.sh [CASE...]
#
# **It refuses to run where a real adb could be reached.** The runner is started with an SDK that holds the stand-in alone, and is asked first which adb it would call; it runs in a network
# namespace of its own, where no server of adb's answers, with an empty /dev/bus/usb over the computer's own; and an `adb` in its path does nothing but fail the test.
#
# The sessions are played with the real peer, over the namespace's loopback, 3 s each (standins/set.py), by a player in the recorder's place (standins/player.py). After each case every file
# kept and every word said are searched for what the stand-in gives away in each answer; and every call it got is held against standins/allowed.txt.
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JOBS=${JOBS:-8} # side by side: most of a case is waiting
T=${SHAPES_PHONE_TEST:-}
if [ -z "$T" ]; then
    T=$(mktemp -d) FIRST=yes
    trap 'rm -rf "${T:?}"' EXIT
    mkdir -p "$T/sdk/platform-tools" "$T/bin" "$T/home/.config/datapavan" "$T/lab/shapes"
    # The namespace: this computer at .5 of a home network, the phone at .23, and no USB.
    cat >"$T/inside" <<'E'
#!/usr/bin/env bash
ip link set lo up && ip addr add 192.168.7.5/24 dev lo && ip addr add 192.168.7.23/32 dev lo && { [ ! -d /dev/bus/usb ] || mount -t tmpfs none /dev/bus/usb; } && exec "$@"
E
    # Compiled once: the phone answers some thousand times.
    cp -r "$HERE/../"*.py "$HERE/../speech" "$T/lab/shapes/" && mkdir "$T/lab/shapes/phone" && cp -r "$HERE/standins" "$T/lab/shapes/phone/" && python3 -m compileall -q "$T/lab" || exit 1
    cat >"$T/sdk/platform-tools/adb" <<E
#!/usr/bin/env bash
# The two that are asked most are answered here, as standins/adb.py answers them.
if [ "\$1 \$2" = "-s R00FAKE0XYZ" ] && [ ! -e "\$FAKE_PHONE/flags/gone" ]; then
    case "\${*:3}" in
        get-state) echo get-state >>"\$FAKE_PHONE/calls"; echo device; exit 0 ;;
        "shell settings get "*) if [ "\$7" != always_on_vpn_app ]; then echo "\${*:3}" >>"\$FAKE_PHONE/calls"; cat "\$FAKE_PHONE/settings/\$7" 2>/dev/null || echo null; exit 0; fi ;;
    esac
fi
exec python3 -I -S -c "import sys; sys.path.insert(0, sys.argv.pop(1)); import adb" "$T/lab/shapes/phone/standins" "\$@"
E
    printf '#!/usr/bin/env bash\necho "$*" >>%q\nexit 99\n' "$T/real-adb" >"$T/bin/adb"
    # As much of this computer's disk as a case says.
    printf '#!/usr/bin/env bash\nprintf "Avail\\n%%sG\\n" "$(cat "$FAKE_PHONE/flags/disk" 2>/dev/null || echo 900)"\n' >"$T/bin/df"
    chmod +x "$T/sdk/platform-tools/adb" "$T/bin/adb" "$T/bin/df" "$T/inside"
    printf '# the lab phones\nR00FAKE0XYZ SM-A405FN\n' >"$T/home/.config/datapavan/lab-phones"
fi
export SHAPES_PHONE_TEST=$T HOME=$T/home ANDROID_HOME=$T/sdk PATH="$T/bin:$PATH" SHAPES_PHONE_WAITS="8 4 0.3 1 1.5" GAPS_PHONE_WAIT_S=1 GAPS_PHONE_BOUND_S=20 GAPS_PHONE_SETTLE_S=0
unset ANDROID_SDK_ROOT GAPS_PHONE_GAP_S ROOM REGISTRATION
inside() { unshare --user --map-root-user --net --mount "$T/inside" "$@"; }
why=$(inside true 2>&1) || { echo "run.sh's test: NOT RUN: no namespaces here: $why"; exit 0; }
# What the runner itself would call, by its own way to find it, and what that is.
asked=$(inside bash -c 'set -uo pipefail; ROOT=/ TOOLS=$1; . "$1/phone-lib.sh"; echo "$ADB"' sh "$HERE/../..")
[ "$asked" = "$T/sdk/platform-tools/adb" ] && grep -qF "phone/standins" "$asked" && [ "$(command -v adb)" = "$T/bin/adb" ] ||
    { echo "run.sh's test: REFUSED: it would reach $asked, and that is no stand-in"; exit 1; }

failed=0
bad() { echo "FAILED: $NAME: $*"; tail -12 "$C/out" 2>/dev/null | sed 's/^/    /'; failed=1; }
A=org.visadahyu.lab.recorder.a B=org.visadahyu.lab.recorder.b ADV=org.visadahyu.datapavan.advanced.lab
# A phone with the three apps on it, and a set with these sessions: the case's own folder, C.
fresh() { # SESSION...
    C=$T/$NAME; SET=$C/set PHONE=$C/phone STATE=$C/state/datapavan/lab-phones/SM-A405FN
    rm -rf "${C:?}"; mkdir -p "$C/state" "$PHONE"/{flags,apks,played,players,lab,settings}
    python3 -I -B "$HERE/standins/set.py" "$SET" "$@" || bad "no set"
    python3 -m compileall -q "$SET/frozen"
    cp "$SET/frozen/recorder-a.apk" "$PHONE/apks/$A.apk"; cp "$SET/frozen/recorder-b.apk" "$PHONE/apks/$B.apk"; cp "$SET/frozen/advanced.apk" "$PHONE/apks/$ADV.apk"
    echo 3 >"$PHONE/settings/stay_on_while_plugged_in"
    : >"$PHONE/calls"; : >"$C/out"; : >"$C/all"
}
flag() { printf '%s\n' "${2:-yes}" >"$PHONE/flags/$1"; }
unflag() { rm -f "$PHONE/flags/$1"; }
run() { # COMMAND [WORDS...]
    FAKE_PHONE=$PHONE XDG_STATE_HOME=$C/state inside timeout -k 5 "${LIMIT:-100}" "$HERE/run.sh" "$1" "$SET" "${@:2}" >"$C/out" 2>&1
    CODE=$?
    cat "$C/out" >>"$C/all"
}
play() { ROOM=empty run run "$@"; }
# The same, prepared: as `prepare` left it once for all the cases, before the first.
prepared() { fresh "$@"; rm -rf "${PHONE:?}"; cp -r "$T/base/phone" "$PHONE" && cp -r "$T/base/state/." "$C/state/" && cp "$T/base/set/prepared" "$SET/" && : >"$PHONE/calls" || bad "not prepared"; }
code() { [ "$CODE" = "$1" ] || bad "exit $CODE, not $1"; }
says() { grep -qF -- "$1" "$C/out" || bad "does not say: $1"; }
told() { cat "$SET"/runs/*/sessions/ledger.tsv 2>/dev/null | cut -f1,4 | tr '\t' ' '; }
tells() { [ "$(told)" = "$(printf '%s\n' "$@")" ] || bad "the ledger says: $(told | paste -sd'|')"; }
tells_like() { local n=0 line; while read -r line; do n=$((n + 1)); [[ $line =~ ${!n:-^$} ]] || bad "line $n of the ledger: $line"; done < <(told); [ "$n" = $# ] || bad "$n lines in the ledger, not $#"; }
# Waits until the ledger has so many lines, half a minute at the most.
lines() { for _ in $(seq 300); do [ "$(told | wc -l)" -lt "$1" ] || return 0; sleep 0.1; done; }
called() { grep -qE -- "$1" "$PHONE/calls" || bad "never said to the phone: $1"; }
not_called() { ! grep -E -- "$1" "$PHONE/calls" || bad "said to the phone: $1"; }
of() { python3 -I -c 'import glob, json, sys; print(eval(sys.argv[2], {"s": json.load(open(glob.glob(sys.argv[1])[0]))}))' "$SET/runs/*/sessions/$1/session.json" "$2"; }

# ---- What a session needs.

# With nothing changed on the phone, and nothing said that would.
case_check() {
    fresh c01-a30-1
    run check; code 0; [ "$(grep -c "^  ok " "$C/out")" = 14 ] || bad "not all fourteen"
    not_called "^shell (pm grant|pm revoke|appops set|settings (put|delete)|am |pm uninstall|run-as)"; [ ! -e "$STATE/open" ] && [ ! -e "$SET/prepared" ] || bad "it kept something"
}
# Each has a line of its own and a word on what is wrong, whatever the others came to. $1: the lines that are to say no, in their order, by how they begin.
no() { code 1; [ "$(sed -n 's/^  NO  //p' "$C/out" | cut -c1-200)" = "$1" ] || bad "says no to: $(sed -n 's/^  NO  //p' "$C/out" | paste -sd'|')"; }
case_check_the_phone() {
    fresh c01-a30-1
    flag sdk 31; flag call; flag battery 39; flag locked; flag asleep; run check
    no "Android 11: another version
no call, and the audio mode normal: the phone is in a call or its call state is not normal (telephony, policy, audio)
its battery at 40 % or more: at 39 %
unlocked: showing
its screen on: Asleep"
    # A messenger's call leaves the telephone's own state at rest.
    for f in sdk call battery locked asleep; do unflag $f; done; flag voip; run check; no "no call, and the audio mode normal: the phone is in a call or its call state is not normal (policy, audio)"
}
case_check_its_networks() {
    fresh c01-a30-1
    flag other-vpn; flag always-on; flag closed 18850,18856; flag covered; flag nc-stays 2; run check
    no "no VPN set always-on: one is: a person switches it off
no VPN up: one is, or unread: a person switches it off
the home screen, or one of the study's, in front: another's is: press Home on the phone
the peer's ports reached from it:  18850/tcp 18856/udp, and 2 of this check's own processes still on the phone"
    for f in other-vpn always-on closed covered nc-stays; do unflag $f; done; flag no-wifi; run check; no "on Wi-Fi: not its default network, or unread"
}
case_check_the_rest() {
    fresh c01-a30-1
    flag records; flag disk 50; echo another >"$PHONE/apks/$B.apk"; rm "$PHONE/apks/$A.apk"; run check
    no "the three apps, each the set's own: the recorder A: not there;the recorder B: $(echo another | sha256sum | cut -c1-16), ANOTHER than the set's
nothing records, by Android's list and by its record: recording 1 running 0
50 GB of this computer's disk free: 50 GB"
    unflag records; unflag disk; flag uses; run check; says "nothing records, by Android's list and by its record: recording 0 running 1"
    flag model SM-A505FN; run check; code 2; says "not the device named"; unflag model
    flag gone; run check; code 2; says "the device is not there"; unflag gone
    # The phone's lock is the lab's, shared with its other runners.
    mkdir -p "$STATE"; echo "another run" >"$STATE/holder"; exec 8>>"$STATE/lock"; flock 8; run check; code 2; says "the phone is in use: another run"; exec 8>&-
    echo x >>"$SET/frozen/shapes/study.py"; run check; code 2; says "not as it was made: shapes/study.py"
}

# ---- What is changed, and put back.

case_prepare_and_restore() {
    fresh c01-a30-1; run prepare; code 0; says "the observer reads Android's record of use"
    [ "$(sort "$PHONE/grants")" = "$ADV android.permission.GET_APP_OPS_STATS" ] && [ "$(sed '/^$/d' "$PHONE/ops" | sort | paste -sd,)" = "$ADV ACTIVATE_VPN,$ADV GET_USAGE_STATS" ] || bad "not the three grants alone: $(cat "$PHONE/grants" "$PHONE/ops")"
    [ "$(cat "$PHONE/settings/stay_on_while_plugged_in")" = 7 ] && [ -e "$PHONE/vpn" ] && [ -e "$PHONE/onboarding" ] || bad "not ready"
    # What the phone was is known before anything is changed.
    [ "$(grep -nE "settings get secure enabled_accessibility_services" "$PHONE/calls" | tail -1 | cut -d: -f1)" -lt "$(grep -nE "pm grant" "$PHONE/calls" | head -1 | cut -d: -f1)" ] || bad "changed before it was read"
    # Another runner of this phone's finds it left open, and by whom.
    grep -q "^left-open-by:lab/shapes/phone/run.sh " "$STATE/open" || bad "nobody's"
    # Once more, and what the phone was stays what it was.
    cp "$STATE/open" "$C/open"; run prepare; code 0; cmp -s "$STATE/open" "$C/open" && [ "$(cat "$STATE/shapes-stay-on")" = 3 ] || bad "read anew from a phone that was changed"
    run restore; code 0; says "the phone is as it was found"
    [ -z "$(ls "$PHONE/apks")" ] && [ "$(cat "$PHONE/settings/stay_on_while_plugged_in")" = 3 ] && [ ! -e "$STATE/open" ] && [ ! -e "$SET/prepared" ] && [ ! -e "$SET/stopped" ] || bad "not put back"
    [ "$(grep -c "^shell pm uninstall " "$PHONE/calls")" = 3 ] || bad "not the three apps"
    # A setting that was not there is not there again.
    fresh c01-a30-1; rm "$PHONE/settings/stay_on_while_plugged_in"; run prepare; code 0; run restore; code 0; [ ! -e "$PHONE/settings/stay_on_while_plugged_in" ] || bad "a setting was left"
}
# Where the phone is not as it was, that is said by the name of what differs, and nothing goes on; and an app that cannot be taken off is told too.
case_not_as_found() {
    prepared c01-a30-1
    echo 1 >"$PHONE/settings/private_dns_mode"; run restore; code 4; says "the phone is not as it was found: setting-private_dns_mode"
    [ -e "$STATE/open" ] && grep -q "the phone is not as it was found: setting-private_dns_mode" "$SET/stopped" || bad "it does not end the study"
    play; code 3; run prepare; code 3
    run restore --accept; code 0; [ ! -e "$STATE/open" ] || bad "not closed"
    prepared c01-a30-1; flag stuck; run restore; code 4; says "one of the study's apps is there still"; [ "$(cat "$PHONE/settings/stay_on_while_plugged_in")" = 3 ] || bad "the setting was not put back"
}
# Android refuses what the study stands on: this phone's answer, kept to be told, and no run.
case_no_grant() {
    fresh c01-a30-1; flag no-grant; run prepare; code 5; says "this phone's answer: Android did not grant GET_APP_OPS_STATS"; grep -q "GET_APP_OPS_STATS" "$SET/answer.txt" || bad "not kept"
    play; code 2; says "was not prepared"; unflag no-grant; run restore; code 0
    fresh c01-a30-1; flag no-record; run prepare; code 5; says "this phone's answer: Android's record of use could not be read: result=refused"
}
case_what_it_refuses() {
    fresh --study c01-a30-1; play; code 2; says "waits for its registration"
    sha256sum "$SET/frozen/SUMS" >"$C/registration"; REGISTRATION=$C/registration play; code 2; says "was not prepared"
    run run; code 2; says "only by the maintainer's word that nobody is in it"
    run install; code 2; run restore x; code 2; run run 0; code 2
    # A grant that Android took back since: found before a session is spent on it.
    prepared c01-a30-1; grep -v GET_APP_OPS_STATS "$PHONE/grants" >"$C/grants"; cp "$C/grants" "$PHONE/grants"; play; code 2; says "Android's record of use is not open to the observer: run.sh prepare"; [ -z "$(told)" ] || bad "a session was spent"
    prepared c01-a30-1; rm "$STATE/open"; echo "packages x" >"$STATE/open"; play; code 2; run restore; code 2; says "left open by run-phone.sh"; [ -s "$STATE/open" ] || bad "another runner's snapshot is gone"
}

# ---- Sessions.

case_whole() {
    prepared c03-a30-1 c10-a30-1 c01-a30-1
    flag air-loses 5
    play 2; code 0; tells "c03-a30-1 whole" "c10-a30-1 whole"; says "# 3 sessions: 2 kept, 0 given up, 1 missing"
    [ "$(of c10-a30-1 '[s["format"], s["cell"], sorted(s["uids"].items()), len(s["heard"]["A"]), s["heard"]["B"], s["others"], s["by"]["engine"]]')" = "['study phone 1', 10, [('A', 10301), ('B', 10302)], 1, [], 7, 'e']" ] || bad "its label: $(of c10-a30-1 s)"
    [ "$(of c10-a30-1 'sum(n - m for n, _, m, _ in (c["u"] for c in s["came"].values()))')" -gt 0 ] || bad "the air's loss is not told"
    # The peer counted a connection's bytes as they were before TLS, and to the last.
    [ "$(of c03-a30-1 's["came"]["A"]["s"][1] == s["came"]["A"]["s"][3] > 0')" = True ] || bad "not the connection's bytes"
    # B behind before A in front; each told whether it records, and holding the permission; and between runs neither may.
    [ "$(grep -oE "session c10-a30-1.[AB] .*" "$PHONE/calls" | paste -sd,)" = "session c10-a30-1.B --ez records true,session c10-a30-1.A --ez records true" ] || bad "not in its order"
    # Between its last start and its end a session costs the phone no list of windows.
    [ -z "$(awk '/session c10-a30-1.A/ { on = 1 } /lab-packets stop/ { on = 0 } on && /dumpsys window$/' "$PHONE/calls")" ] || bad "the windows were asked for within a session"
    ! grep -q RECORD_AUDIO "$PHONE/grants" && [ ! -e "$PHONE/sensor" ] && [ -e "$PHONE/vpn" ] || bad "not left idle"
    [ -z "$(pgrep -f "$SET/frozen/shapes/phone/../peer.py")" ] || bad "its peer runs on"
    play; code 0; says "nothing is missing"; [ "$(told | tail -1)" = "c01-a30-1 whole" ] || bad "it did not go on"
    run private; code 0; run restore; code 0
}
# No try, and told apart: a call, another's screen, a cable, the Wi-Fi, which comes back as another connection. Each comes once within the session, which is played again when the phone is free.
case_interrupted() {
    prepared c01-a30-1; flag within "once
call:1500:2000
covered:1500:2000
gone:1500:2000
wifi-140:1500:0"
    play; code 0
    tells "c01-a30-1 interrupted: the phone was not free" "c01-a30-1 interrupted: another screen was in front" "c01-a30-1 interrupted: adb was away" \
        "c01-a30-1 interrupted: the Wi-Fi was away, or came back as another connection" "c01-a30-1 whole"
}
# Three running that did not begin for one reason end the run, and the list is not spent on what lasts. The next run may go on with the session: five in all, counted apart from its tries, and it is
# given up. What the recorder said of it in the phone's log is kept, and not whom it did not reach.
case_broken_off_five_times() {
    prepared c01-a30-1 c03-a30-1; flag refused; export SHAPES_PHONE_WAITS="1 4 0.3 1 1.5"
    play; code 1; says "three tries running did not begin, and for one reason: an app did not begin; what is left is not played"; tells_like "^c01-a30-1 not begun: A did not begin"{,,}
    play 1; code 0; tells_like "^c01-a30-1 not begun: A did not begin"{,,,,}; says "# 2 sessions: 0 kept, 1 given up, 1 missing"
    [ "$(cat "$SET"/runs/*/logs/*.txt | cut -d' ' -f2- | sort -u)" = "session=c01-a30-1.A result=failed error=ConnectionRefusedError" ] || bad "not the recorder's own lines, or more: $(cat "$SET"/runs/*/logs/*.txt | head -2)"
}
# After one that did not begin the addresses and the ports are looked at again: what does not serve any more ends the run at once, and is named.
case_a_port_that_closed() {
    prepared c01-a30-1 c03-a30-1; export SHAPES_PHONE_WAITS="1 4 0.3 1 1.5"
    flag refused; flag then "lab-packets start|closed|18850,18852"; play; code 1; says "the phone does not reach the peer's ports any more: 18850/tcp 18852/tcp"; tells "c01-a30-1 not begun: A did not begin"
    unflag closed; flag then "lab-packets start|no-address"; play; code 1; says "have no address in one network any more"; [ "$(told | wc -l)" = 2 ] || bad "more than one was spent on it"
    # Where what the private check looks for is not read again, what was known serves for the last look, and the study is not stopped for it.
    unflag no-address; flag then "lab-packets start|no-name"; play; code 1; says "what the private check looks for cannot be read any more"; [ ! -e "$SET/stopped" ] || bad "the study was stopped for it"
}
# No microphone of the study's stays open beside a call: once it has come its recorders are stopped, and nothing else is said to the phone but what reads. It is told that the phone was not free.
case_a_long_call() {
    prepared c10-a30-1; flag within "once call:1500:60000"; play; code 4; says "in a call"; says "the phone was not free for 0 minutes"; tells "c10-a30-1 interrupted: the phone was not free"
    [ -z "$(ls "$PHONE/players")" ] || bad "a recorder runs on"
    [ "$(grep -vE "^(get-state|shell (echo @audio|dumpsys (activity activities|window|battery|power|connectivity)( |$)|getprop|ip |ps |pm list|date|settings get)|logcat -d)" "$PHONE/calls-in-a-call" | sort -u)" = "shell am force-stop $A
shell am force-stop $B" ] || bad "said to a phone in a call: $(sort -u "$PHONE/calls-in-a-call")"
    [ "$(grep -n "" "$PHONE/calls-in-a-call" | grep -m1 "force-stop" | cut -d: -f1)" -le 5 ] || bad "not first"
    # And where the run ends just then, before it has looked: its last act is the same.
    prepared c01-a30-1; flag within "once call:300:60000"; (for _ in $(seq 300); do [ -e "$PHONE/flags/call" ] && { pkill -TERM -f "^bash $SET/frozen/shapes/phone/run.sh"; break; }; sleep 0.1; done) &
    SHAPES_PHONE_WAITS="8 4 0.3 9 1.5" play; wait; code 4; tells "c01-a30-1 interrupted: the runner was ended within it"; [ -z "$(ls "$PHONE/players")" ] || bad "a recorder runs on after its run"
    # Of a reading that was slow or empty that is said, and no call.
    asks() { bash -c 'eval "$(sed -n "/^written()/,/^}/p" "$1")"; written "$2"' sh "$HERE/run.sh" "$1"; }
    [ "$(asks "the phone is in a call or its call state is not normal (audio)")" = "the phone was not free" ] && [ "$(asks "reading the call state took 2400 ms, more than 2000 ms")" = "whether the phone was free took too long to read" ] &&
        [ "$(asks "the call state could not be read (telephony)")" = "whether the phone was free could not be read" ] && [ "$(asks "the phone left adb, and did not come back within 180 s")" = "adb was away" ] || bad "not its reason"
}
# Another's screen that comes up at the last moment: no app of the study's is put over it, no recorder before its session and Advanced not a second time.
case_over_somebodys_screen() {
    prepared c01-a30-1; flag then "lab-packets start|covered"; play; code 1; tells "c01-a30-1 interrupted: another screen was in front"; not_called "ShapesRecorderPhoneActivity"
    fresh c01-a30-1; flag no-tunnel; flag then "MainActivity --ez start true|covered"; SHAPES_PHONE_WAITS="1 4 0.3 1 1.5" run prepare; code 2; says "Look at the phone"; [ "$(grep -c "MainActivity --ez start true" "$PHONE/calls")" = 1 ] || bad "started over it"
    unflag covered; unflag no-tunnel
}
# A session that was judged with the phone as it should be at both ends is a try, whatever comes to the phone after it.
case_no_excuse_after() {
    fresh c01-a30-1
    asks() { bash -c 'eval "$(sed -n "/^no_fault()/,/^}/p" "$1")"; device_there() { false; }; JUDGED=$2 WHY="not kept: it did not stand"; no_fault; echo "$WHY"' sh "$HERE/run.sh" "$1"; }
    [ "$(asks yes)" = "not kept: it did not stand" ] && [ "$(asks "")" = "interrupted: adb was away" ] || bad "$(asks yes), $(asks "")"
}
# Three tries that the peer's count voids, one for a datagram more than were sent and two for the air: given up, and the study goes on.
case_three_tries() {
    prepared c01-a30-1 c10-a30-1; flag air-loses 14; flag air-adds "once 60"; play 1; code 0
    tells_like "^c01-a30-1 not kept: the peer counted otherwise than sent: [0-9]+ datagrams of [0-9]+ bytes came of A's [0-9]+ of [0-9]+$" "^c01-a30-1 not kept: A: [0-9]+ of its [0-9]+ datagrams, 1[0-9]\.[0-9]%, were lost on the air"{,}
    says "0 kept, 1 given up, 1 missing"; [ ! -e "$SET/stopped" ] || bad "the study was stopped"
}
# Counted otherwise than sent three times running, by the engine or the peer, over two sessions and two runs: the end, until a person has read why.
case_counted_otherwise() {
    prepared c01-a30-1 c03-a30-1; flag no-mark "once"; play 1; code 0; tells_like "^c01-a30-1 not kept: A was counted otherwise than sent: " "^c01-a30-1 whole$"; [ "$(cat "$SET/against")" = 0 ] || bad "a whole one does not begin the count anew"
    flag cuts-a-byte; play; code 3; tells_like . . "^c03-a30-1 not kept: the peer counted otherwise than sent: A's connection s brought [0-9]+ bytes of [0-9]+$"{,,}
    grep -q "three tries running were counted otherwise than sent" "$SET/stopped" || bad "not stopped"
    unflag cuts-a-byte; play; code 3; run check; code 0; run restore; code 0
}
# An engine that began afresh, and another way than straight on, are faults of the try: the first of each, and then a third that is whole.
case_the_state() {
    prepared c01-a30-1; flag restarts "once"
    (lines 1; flag went tool; lines 2; unflag went) & play; code 0; wait
    tells "c01-a30-1 not kept: the engine started afresh" "c01-a30-1 not kept: A's flows went tool, not direct" "c01-a30-1 whole"
}
case_stop() {
    prepared c01-a30-1 c10-a30-1; (for _ in $(seq 200); do grep -q "session goes" "$SET"/runs/*/peer.log 2>/dev/null && { "$HERE/run.sh" stop "$SET" >/dev/null; break; }; sleep 0.1; done) & play; code 1; wait
    tells "c01-a30-1 whole"; says "stopped at a person's word; what is left is not played"; [ ! -e "$SET/stop" ] || bad "the next run would stop too"
    # The battery ends a run, and is nobody's fault: no line of any session.
    flag battery 39; play; code 2; says "its battery at 40"
}
# Not free for as long as it waits: the run ends, and the phone was told nothing meanwhile.
case_never_free() {
    prepared c01-a30-1; flag within "once covered:1000:60000"; play; code 1; says "waiting: another screen is in front"; says "the phone was not free for 0 minutes: another screen is in front"
    [ "$(grep -c "ShapesRecorderPhoneActivity" "$PHONE/calls")" = 1 ] || bad "a session was begun over somebody's screen"
}
# A session that was told whole stays where it is, whatever ends the runner after that: by a signal while its apps are being stopped, and by a crash that left the note that it was being played.
# And of one that was broken off a trace that was cut is not kept: nobody could search it, and the study would stop for it.
case_whole_stays() {
    prepared c01-a30-1 c03-a30-1 c07-a30-1; flag slow-stop 2; (lines 1; pkill -TERM -f "^bash $SET/frozen/shapes/phone/run.sh") & play; wait; tells "c01-a30-1 whole"; unflag slow-stop
    local r; r=$(echo "$SET"/runs/*); [ -f "$r/sessions/c01-a30-1/session.json" ] && [ -z "$(ls "$r/broken")" ] || bad "a whole session was put away"
    rm "$r/ended"; echo "1 1" >"$r/owner"; echo c01-a30-1 >"$r/playing"
    run recover; code 0; tells "c01-a30-1 whole"; [ -f "$r/sessions/c01-a30-1/session.json" ] && [ ! -e "$r/playing" ] || bad "recover put a whole session away"
    rm "$r/ended"; echo "1 1" >"$r/owner"; echo c03-a30-1 >"$r/playing"; mkdir "$r/sessions/c03-a30-1"; head -c 100 "$r/sessions/c01-a30-1/engine-0.bin" >"$r/sessions/c03-a30-1/engine-0.bin"
    run recover; code 0; tells "c01-a30-1 whole" "c03-a30-1 interrupted: the runner ended within it"; [ -d "$r/broken/c03-a30-1-1" ] && [ ! -e "$r/broken/c03-a30-1-1/engine-0.bin" ] && [ ! -e "$SET/stopped" ] || bad "a cut trace"
}
# A runner that is killed leaves its peer, its session and the phone as they stand.
case_recover() {
    prepared c01-a30-1; (for _ in $(seq 200); do grep -q "session goes" "$SET"/runs/*/peer.log 2>/dev/null && { sleep 0.5; pkill -KILL -f "^bash $SET/frozen/shapes/phone/run.sh"; break; }; sleep 0.1; done) & play; wait
    [ -f "$SET"/runs/*/playing ] && [ -n "$(pgrep -f "$SET/frozen/shapes/phone/../peer.py")" ] || bad "nothing was left, so this shows nothing"
    play; code 2; says "run.sh recover"
    run recover; code 0; says "the phone is idle, and prepared"; tells "c01-a30-1 interrupted: the runner ended within it"
    [ -z "$(pgrep -f "$SET/frozen/shapes/phone/../peer.py")" ] && [ -z "$(ls "$PHONE/players")" ] && ! grep -q RECORD_AUDIO "$PHONE/grants" || bad "something runs on"
    play; code 0; [ "$(told | tail -1)" = "c01-a30-1 whole" ] || bad "it does not go on"
}
# The second line: something of the phone's owner did come into a file. It is told by its file and kind, never by its text, and ends the study.
case_a_find() {
    prepared c01-a30-1; echo "seen at 192.168.7.23" >"$SET/notes.txt"; run private; code 3; says "an address in notes.txt"; ! grep -q 192.168 "$C/out" || bad "it says it"
    grep -q "the private check found something" "$SET/stopped" || bad "not stopped"; play; code 3
    rm "$SET/stopped" "$SET/notes.txt"; run private; code 0; says "nothing of anybody's"
}

# The installs are the maintainer's: no program here calls that script, this test neither. By its text it waits for a terminal, says no serial, and grants and starts nothing.
case_install_by_hand() {
    fresh c01-a30-1
    ! grep -v '^ *#' "$HERE/run.sh" "$HERE/apps.sh" "$HERE/test.sh" | grep -E 'install\.sh|checks install|adb.* install' || bad "a program installs"
    grep -qF '[ -t 0 ] && [ -t 1 ] || refuse' "$HERE/install.sh" || bad "it does not wait for a terminal"
    # And no program of this folder is given an address as a word, which the list of processes would show.
    ! grep -nE 'reads (own|listen) .*(PHONE_AT|HOST)' "$HERE/run.sh" || bad "an address is a word of a program"
    ! grep -nE '(echo|printf|cat).*SERIAL|pm grant|appops|am start|settings (put|delete)' "$HERE/install.sh" || bad "it says the serial, or does more than install"
}

# ---- After every case: nothing private kept or said, and no call but the allowed.

GIVEN='R00FAKE0XYZ|192\.168\.7\.|fe80::|1234:56ff|02:11:22:33:44:55|021122334455|0a:bb:cc|HomeWifi|com\.example|10777|u0a777'
after_each() {
    local found patterns
    # The case's own words to the runner's folder are not the runner's: notes.txt is taken away by its case.
    found=$(grep -rlaE "$GIVEN" "$SET" "$C/state" "$C/all" | grep -v "^$SET/frozen/")
    ! grep -iw call "$SET"/runs/*/{run.txt,sessions/ledger.tsv} 2>/dev/null || bad "it is kept that there was a call"
    [ -z "$found" ] || bad "something of the phone's was kept or said: $(sed "s|$C/||" <<<"$found" | paste -sd' '): $(grep -rhaoE ".{0,40}($GIVEN)" $found | head -3)"
    # And the stand-in did give all of it away, or this shows nothing.
    [ "$(FAKE_PHONE=$PHONE "$ANDROID_HOME/platform-tools/adb" -s R00FAKE0XYZ shell dumpsys battery 2>/dev/null | head -1 | grep -oE "$GIVEN" | sort -u | wc -l)" -ge 9 ] || bad "the stand-in gives nothing away"
    patterns=$(grep -v '^#' "$HERE/standins/allowed.txt" | sed -e "s/\bP\b/(org\\\\.visadahyu\\\\.(lab\\\\.recorder\\\\.[ab]|datapavan\\\\.advanced\\\\.lab))/g; s/\bR\b/(org\\\\.visadahyu\\\\.lab\\\\.recorder\\\\.[ab])/g; s/\bV\b/(org\\\\.visadahyu\\\\.datapavan\\\\.advanced\\\\.lab)/g")
    found=$(grep -vxE "$patterns" "$PHONE/calls" | sort -u)
    [ -z "$found" ] || bad "said to the phone, and not allowed: $found"
    [ ! -e "$PHONE/unknown" ] || bad "the stand-in does not know: $(cat "$PHONE/unknown")"
    [ ! -e "$PHONE/unnamed" ] || bad "a call that named no phone"
    [ ! -s "$PHONE/player.err" ] || bad "the player: $(tail -3 "$PHONE/player.err")"
    [ ! -e "$T/real-adb" ] || bad "a real adb was asked for: $(cat "$T/real-adb")"
}

one() {
    NAME=$1
    local began=$SECONDS
    "case_$NAME"
    after_each
    [ "$failed" != 0 ] || echo "$NAME: $((SECONDS - began)) s"
    pkill -KILL -f "$C/" 2>/dev/null
    [ -n "${KEEP:-}" ] || rm -rf "${C:?}"
    exit "$failed"
}
if [ "${ONE:-}" = yes ]; then one "$1"; fi
# The longest first, so that none of them is begun last.
[ $# -gt 0 ] || set -- counted_otherwise interrupted a_long_call $(declare -F | sed -n 's/^declare -f case_//p' | grep -vx -e counted_otherwise -e interrupted -e a_long_call)
if [ "${FIRST:-}" = yes ]; then
    NAME=base; fresh c01-a30-1; run prepare
    [ "$CODE" = 0 ] || { bad "the phone cannot be prepared: exit $CODE"; exit 1; }
fi
status=0
printf '%s\n' "$@" | ONE=yes xargs -P "$JOBS" -n 1 "${BASH_SOURCE[0]}" || status=1
[ "$status" = 0 ] || exit 1
echo "run.sh's test passed: $# cases, in $SECONDS s"

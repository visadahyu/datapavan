#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Runs the microphone's study on the lab's one phone (README.md): sessions of the project's own apps alone, one after another, by the list of a set (order.py).
#
#   lab/shapes/phone/run.sh check SET             whether the phone is as a session needs it; changes nothing
#   lab/shapes/phone/run.sh prepare SET           once after the installs (install.sh): what the phone is, kept as digests; then what is changed below
#   lab/shapes/phone/run.sh run SET [N]           the next N missing sessions of the list, or all. ROOM=empty: the maintainer's word that nobody is in the room, which
#                                                 the microphone hears. REGISTRATION=FILE: for a set that is no trial, the file that holds the sum of its copies
#   lab/shapes/phone/run.sh stop SET              ends a run after the session being played
#   lab/shapes/phone/run.sh restore SET [--accept]     takes the three apps from the phone, puts its setting back, and reads it back against what `prepare` found.
#                                                 --accept closes it although something differs, once a person has read what does
#   lab/shapes/phone/run.sh recover SET           after a crash, a loss of power or a killed runner: ends what it left running, here and there, and tells its session
#   lab/shapes/phone/run.sh private SET           whether anything kept holds what is somebody's own (private.py)
#
# What it changes on the phone, whole: for Advanced's lab build alone the permission GET_APP_OPS_STATS and the app-ops GET_USAGE_STATS and ACTIVATE_VPN, and two files of its own that
# say its first screens were seen; RECORD_AUDIO of the two recorders, before each session; the setting that keeps the screen on while charging; and these three apps started and stopped.
# `restore` takes all of it back. It never installs, restarts the phone, wakes or unlocks it, sends a key or a tap, answers a dialog, takes a picture of the screen, reads messages, calls,
# the clipboard, accounts or another app's log, or changes Wi-Fi, mobile data, flight mode, Private DNS, Play Protect or the lock. The Wi-Fi's name is asked for once a run,
# into this script's memory alone, to look for it in what was kept.
#
# **No microphone of the study's stays open beside a call.** When a session breaks off, whatever for, and when a run ends, the two recorders are stopped before anything else is asked or done, in a
# call too: it is all that this script ever sends to a phone in a call. No app of the study's is started over somebody's screen: before each start the home screen or one of the study's own is in front.
#
# A session is what study.sh makes of it on an emulator, but for what a phone has not: no firewall that counts, no capture beside the engine's trace. Its peer runs on this computer, at its address
# in the network the phone is on, ports 18850 to 18859, which the maintainer opens for the phone alone. In that place stand the peer's totals (study_phone.py).
#
# **What a try comes to.** `whole`; "not kept", a try that did not stand, three a session; and "interrupted" (the phone not free, adb away, another app in front, the Wi-Fi) or "not begun", no
# tries, five a session together. After an interruption the runner waits until the phone is free, and sends it nothing meanwhile. Three tries running that did not begin for one reason end the run, so
# that a fault that lasts is not paid for with the list; after each of them the addresses and the ports are looked at again. What is kept says "the phone was not free", and never that there was a
# call, or when; the terminal says why.
#
# **What ends the study, until a person takes the file SET/stopped away:** three tries running that were counted otherwise than sent, by the engine or by the peer; a find of the private check;
# a phone that is not as it was found.
#
# Nothing of anybody's is written. adb's own words are dropped; an answer of the phone is read on the stream or in memory, and what is kept is what reads.py lets through; the phone is `A40`.
#
# Exit: 0 done, 1 a session failed or something is missing, 2 refused, 3 the study is stopped, 4 the phone is not as it was found, 5 this phone's answer is that it cannot be done.
set -euo pipefail
# A reader of its words that goes away (a closed terminal, a pipe) ends none of it: the phone is put in order first.
trap : PIPE

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TOP="$(cd "$HERE/../.." && pwd)" # lab/, or a set's own copies
usage() { awk '/^#   lab/ { on = 1 } on && !/^#   / { exit } on { sub(/^#   /, ""); print }' "$0" >&2; exit 2; }
refuse() { echo "refused: $*" >&2; exit 2; }

COMMAND=${1:-} WORD=${3:-}
case $COMMAND:$# in check:2 | prepare:2 | stop:2 | recover:2 | private:2 | restore:2 | run:[23]) ;; restore:3) [ "$WORD" = --accept ] || usage ;; *) usage ;; esac
[ "$COMMAND" != run ] || [[ ${WORD:-1} =~ ^[1-9][0-9]*$ ]] || usage
SET=$(realpath -- "$2") && [ -f "$SET/frozen/SUMS" ] || refuse "$2 is no set with its copies (order.py freeze)"
# Always by the set's own copy of this script and of all it calls.
[ "$TOP" = "$SET/frozen" ] || exec "$SET/frozen/shapes/phone/run.sh" "$COMMAND" "$SET" "${@:3}"
if [ "$COMMAND" = stop ]; then
    touch "$SET/stop"
    echo "a run of this set ends after the session being played; one that is not going on is not begun either, until its next \`run\`"
    exit 0
fi

ROOT=$SET TOOLS=$TOP RUNNER=run.sh
. "$HERE/apps.sh"
reads() { python3 -I -B "$HERE/reads.py" "$@"; }
order() { python3 -I -B "$HERE/order.py" "$@"; }
study() { python3 -I -B "$HERE/study_phone.py" "$@"; }
tools() { python3 -I -B "$HERE/../$1" "${@:2}"; }
said_wrong=$(order whole "$SET") || refuse "$said_wrong"

SERVICE=$ADVANCED/org.visadahyu.datapavan.network.NetworkVpnService
SCREEN=org.visadahyu.lab.shapesapp.ShapesRecorderPhoneActivity
# A's peer has the four ports from PORT on, B's the four from ALSO.
PORT=18850 ALSO=18855
FLOOR=50 # GB of this computer's disk that stay free: the machine's rule
# Seconds: that a session has to begin; that the phone may be away or in use before a run ends; between two looks at a phone that is not free; between two looks within a session; that a
# word from the phone has to reach the peer's ports. The tests shorten them.
read -r BEGIN READY_S PAUSE LOOK_S REACH_S <<<"${SHAPES_PHONE_WAITS:-60 600 10 5 12}"
W='' HALT='' WHY='' REST='' KNOWN='' PP='' UID_A='' UID_B='' UID_ADVANCED='' PHONE_AT='' HOST='' HOME_APP='' WIFI='' JUDGED='' FILL=0 EPOCH='' LOUD='' NTH=1
LEFT_BY=left-open-by:lab/shapes/phone/run.sh
# In the snapshot too, so that another runner of this phone's that reads it back says whose it is.
snapshot_rest() { echo "$LEFT_BY yes"; }
open_ours() { grep -q "^$LEFT_BY " "$STATE/open"; }
changed_by_us() { [ -s "$STATE/open" ] && open_ours && echo yes || echo no; }

note() { if [ -n "$W" ]; then echo "$*" | tee -a "$W/run.txt"; else echo "$*"; fi; }
# A line on the run: to the terminal with the hour, and with the words $2 where they are others; into the run's own notes as $1 and without it.
line_on() { echo "$(date -u +%H:%M) ${2:-$1}"; echo "$1" >>"$W/run.txt"; }
stamp() { date -u +%Y-%m-%dT%H:%M:%SZ; }
stop_study() {
    HALT="the study stops: $1"
    echo "$(stamp) $1" >>"$SET/stopped"
    note "!! $HALT. Read why; it goes on once a person has taken $SET/stopped away"
}
# Whether some line of the standard input fits. Read to its end: a grep that stops early ends what writes to it, and pipefail then says no.
has() { grep -E -- "$1" >/dev/null; }
first() { local text; text=$(cat); echo "${text%%$'\n'*}"; }

take_phone() {
    name_device
    lock_phone || exit 2
    trap 'rm -f "$STATE/holder" "$STATE/now"' EXIT
    echo "the shapes lab's study on the phone, process $$, since $(stamp)" >"$STATE/holder"
    identify || exit 2
    CALL_COMMAND=$(checks call-command)
}

# ---- Reading the phone. Nothing here changes it.

# At rest: no call, and the audio mode normal, by the rule of the lab's other runners; REST says why not. In a shell of its own, since that rule ends the shell it is asked in.
at_rest() {
    if REST=$( (call_guard) 2>&1); then return 0; fi
    REST=${REST##*: }
    return 1
}
# What is written of the reason $1: of a call that the phone was not free. That its state could not be read is another thing, and is said.
written() {
    case $1 in
        *"is in a call"*) echo "the phone was not free" ;;
        "reading the call state took"*) echo "whether the phone was free took too long to read" ;;
        "the call state could not be read"*) echo "whether the phone was free could not be read" ;;
        *"left adb"*) echo "adb was away" ;;
        *) echo "$1" ;;
    esac
}
uid_of() { a shell pm list packages -U "$1" | tr -d '\r' | sed -n "s/^package:${1//./\\.} uid:\([0-9]*\)$/\1/p" | first; }
take_uids() {
    UID_A=$(uid_of "$RECORDER_A") UID_B=$(uid_of "$RECORDER_B") UID_ADVANCED=$(uid_of "$ADVANCED")
    [ -n "$UID_A" ] && [ -n "$UID_B" ] && [ -n "$UID_ADVANCED" ]
}
networks() { a shell dumpsys connectivity | reads networks "${UID_ADVANCED:--}" 2>/dev/null; }
# Android writes "mWakefulness=Awake", One UI "getWakefulnessLocked()=Awake" (lab/gaps-lib.sh, fact_screen).
wakefulness() { a shell dumpsys power | tr -d '\r' | sed -nE 's/^ *(mWakefulness|getWakefulnessLocked\(\))=([A-Za-z]+)$/\2/p' | first; }
battery() { a shell dumpsys battery | tr -d '\r' | sed -nE 's/^ *level: *([0-9]+)$/\1/p' | first; }
free_disk() { df --output=avail -BG "$SET" | tail -1 | tr -dc 0-9; }
net() { a shell dumpsys activity service "$SERVICE" "$@" | tr -d '\r' | sed 's/^ *//'; }
packets() { net lab-packets "$@" | sed -n '/^lab-\(usage lab-\)\{0,1\}packets /p' | first; }
# Whose screen is in front: ours, home, another, none, or a dialog that weighs an install. Never which.
front() {
    local top
    top=$(on_top) || top="- -"
    if weighs "$top"; then echo dialog; return; fi
    case ${top%% *} in "$RECORDER_A" | "$RECORDER_B" | "$ADVANCED") echo ours ;; -) echo none ;; "$HOME_APP") echo home ;; *) echo another ;; esac
}
home_app() {
    HOME_APP=$(a shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tr -d '\r' | sed -nE 's|^([A-Za-z0-9_.]+)/[A-Za-z0-9_.$]+$|\1|p' | first) || HOME_APP=""
    HOME_APP=${HOME_APP:-unread}
}
# The phone's address and this computer's in the network they share, into this script's memory.
addresses() {
    PHONE_AT=$(a shell ip -o -4 addr show wlan0 | tr -d '\r' | sed -nE 's/.*\binet ([0-9.]+\/[0-9]+) .*/\1/p' | first) && [ -n "$PHONE_AT" ] || return 1
    HOST=$({ echo "$PHONE_AT"; ip -o addr; } | reads own 2>/dev/null)
}
# The ports of the peer's that nothing sent by the phone reached, each by its own protocol.
ports_missed() {
    local port want=() tcp=() udp=() line='' left
    for port in "$PORT" "$ALSO"; do tcp+=("$port" "$((port + 2))" "$((port + 3))") udp+=("$((port + 1))"); done
    for port in "${tcp[@]}"; do want+=("$port/tcp"); done
    for port in "${udp[@]}"; do want+=("$port/udp"); done
    exec 5< <(exec 7>&-; echo "${PHONE_AT%/*} $HOST" | reads listen "${want[@]}" "$REACH_S" 2>/dev/null)
    read -r line <&5 || { exec 5<&-; echo "one of them is taken on this computer"; return; }
    A_BOUND=20 a_once shell "for p in ${tcp[*]}; do nc -w 3 $HOST \$p </dev/null >/dev/null 2>&1 & done; for p in ${udp[*]}; do (echo x | nc -u -q 1 -w 1 $HOST \$p >/dev/null 2>&1) & done; wait" >/dev/null || true
    read -r line <&5 || line="missed all"
    exec 5<&-
    line=${line#missed}
    # Each of them ends by itself. Counted on the phone, so that no other's name crosses the cable.
    left=$(a shell "ps -A -o ARGS | grep -c '^nc -[uw] '; true" | tr -d '\r' | sed -nE '/^[0-9]+$/p' | first) || left=''
    [ "$left" = 0 ] || line="${line:+$line, and }${left:-an unread number} of this check's own processes still on the phone"
    echo "$line"
}
microphone() { { a shell dumpsys audio && echo @record && a shell dumpsys appops --op RECORD_AUDIO; } | reads microphone 2>/dev/null | paste -sd' '; }
# What there is to look for in what was kept, into KNOWN: the serial, both ends' addresses, the Wi-Fi's name, the other apps. From a pipe into memory, and never a file.
know() {
    KNOWN=$({
        printf '@serial\n%s\n@phone\n' "$SERIAL"
        a shell ip -o addr && a shell ip -o link
        printf '\n@here\n'
        ip -o addr && ip -o link
        printf '\n@wifi\n'
        a shell dumpsys wifi
        printf '\n@packages\n'
        a shell pm list packages -U
    } | python3 -I -B "$HERE/private.py" known)
}
# Looks for it in the folder $1, or in all that the set keeps besides its copies and in this runner's own notes on the phone. A find ends the study.
private_look() {
    local finds paths=("$@")
    [ $# -gt 0 ] || mapfile -t paths < <(find "$SET" -mindepth 1 -maxdepth 1 ! -name frozen; find "$STATE" -maxdepth 1 -type f \( -name open -o -name shapes-stay-on \))
    [ "${#paths[@]}" -gt 0 ] || return 0
    finds=$(printf '%s\n' "$KNOWN" | python3 -I -B "$HERE/private.py" look "$UID_A,$UID_B,$UID_ADVANCED" "${paths[@]}") && return 0
    note "$finds"
    stop_study "the private check found something, or could not look"
    return 1
}

# Everything a session needs, a line each, and all of them whatever the first come to. $1: whether the phone was prepared, "yes" or "no".
check_phone() {
    local bad=0 value reads_=''
    line() { if [ -z "$2" ]; then echo "  ok  $1"; else echo "  NO  $1: $2"; bad=$((bad + 1)); fi; }
    echo "the phone, $MODEL:"
    value=$(prop ro.build.version.sdk) || value=''
    line "Android 11" "$([ "$value" = "$API" ] || echo "another version")"
    line "no call, and the audio mode normal" "$(at_rest || echo "$REST")"
    value=$(battery) || value=''
    line "its battery at $BATTERY_MIN % or more" "$([ "${value:-0}" -ge "$BATTERY_MIN" ] || echo "at ${value:-an unread level} %")"
    value=$(keyguard) || value=unread
    line "unlocked" "$([ "$value" = off ] || echo "$value")"
    value=$(wakefulness) || value=''
    line "its screen on" "$([ "$value" = Awake ] || echo "${value:-unread}")"
    line "the three apps, each the set's own" "$(sums_there | { grep -v "the set's own$" || true; } | paste -sd';')"
    take_uids || true
    reads_=$(networks) || reads_=unread
    line "on Wi-Fi" "$(has '^wifi [0-9]' <<<"$reads_" || echo "not its default network, or unread")"
    value=$(setting secure always_on_vpn_app) || value=unread
    line "no VPN set always-on" "$([[ $value = null || -z $value ]] || echo "one is: a person switches it off")"
    if [ "$1" = yes ]; then line "no other VPN up" "$(! has '^vpn [0-9]+ other' <<<"$reads_" && has '^vpns' <<<"$reads_" || echo "one is, or unread")"
    else line "no VPN up" "$(has '^vpns 0$' <<<"$reads_" || echo "one is, or unread: a person switches it off")"; fi
    value=$(front) || value=unread
    line "the home screen, or one of the study's, in front" "$(case $value in ours | home) ;; another) echo "another's is: press Home on the phone" ;; dialog) echo "a dialog of Android's is: look at the phone" ;; *) echo unread ;; esac)"
    if addresses; then
        line "the peer's ports reached from it" "$(ports_missed)"
    else line "the peer's ports reached from it" "no address of its own, or none of this computer's in its network"; fi
    value=$(microphone) || value=unread
    line "nothing records, by Android's list and by its record" "$([ "$value" = "recording 0 running 0" ] || echo "${value:-unread}")"
    line "what the private check looks for can be read" "$(know 2>&1 >/dev/null || true)"
    line "$FLOOR GB of this computer's disk free" "$([ "$(free_disk)" -gt "$FLOOR" ] || echo "$(free_disk) GB")"
    [ "$bad" = 0 ]
}

# ---- What it changes, and takes back.

# Nothing is sent to a phone in a call, but for this: the study's own recorders are stopped. A phone that is away is asked again once it is back (LOUD).
hush() {
    local app
    LOUD=''
    for app in "$RECORDER_A" "$RECORDER_B"; do A_BOUND=10 a_once shell am force-stop "$app" >/dev/null || LOUD=yes; done
    [ -z "$LOUD" ]
}
quiet() { at_rest || { WHY="interrupted: $(written "$REST")"; return 1; }; }
# Whether an app of the study's may be put in front: only over the home screen or another of the study's.
nobody_there() {
    local seen _
    # Between two screens Android names none for a moment.
    for _ in 1 2 3; do seen=$(front); [ "$seen" = none ] || break; sleep 1; done
    case $seen in ours | home) return 0 ;; esac
    device_there && WHY="interrupted: another screen was in front" || WHY="interrupted: adb was away"
    return 1
}
tunnel_up() { networks | paste -sd' ' | has '^wifi [0-9-]+ vpns 1 vpn [0-9]+ ours$'; }
start_tunnel() {
    local try
    for try in 1 2 3; do
        quiet && nobody_there && networks | has '^vpns 0$' || return 1
        a_once shell am start -n "$ADVANCED/org.visadahyu.datapavan.network.MainActivity" --ez start true >/dev/null || true
        for _ in $(seq "$BEGIN"); do
            ! tunnel_up || return 0
            sleep 1
        done
        a shell am force-stop "$ADVANCED" >/dev/null || true
    done
    return 1
}
# An observer of the session's own: a new one says once, at its first reading, whether Android's record of use is open to it. REST says what is not.
watch_microphones() {
    local dump=''
    net sensor-stop >/dev/null || true
    net sensor-start ops | has '^sensor-started ' || { REST="the observer did not start"; return 1; }
    for _ in $(seq 10); do
        dump=$(net sensor-dump | reads observer 2>/dev/null) || dump=''
        ! has '^sensor-ops-(grant .*granted=true|failed .*op=record_audio )' <<<"$dump" || break
        sleep 0.5
    done
    has '^sensor-ops-grant .*granted=true' <<<"$dump" || { REST="Android's record of use is not open to the observer"; return 1; }
    ! has '^sensor-ops-failed .*op=record_audio ' <<<"$dump" || { REST="Android's record of use could not be read: $(sed -nE 's/^sensor-ops-failed .*op=record_audio .*(result=[A-Za-z0-9_-]+).*/\1/p' <<<"$dump" | first)"; return 1; }
    has '^sensor-ops-stats op=record_audio readings=[1-9]' <<<"$dump" || { REST="Android's record of use was not read"; return 1; }
    # What it says of its sources is of its last reading: the first answer came before any.
    net sensor-start ops | has '^sensor-sources .*usage=read' || { REST="the observer may not read which app is in use"; return 1; }
}
# Where Android refuses what the study stands on, that is what this phone has to say, and is kept to be told.
answer() {
    echo "$(stamp) $1" >>"$SET/answer.txt"
    echo "this phone's answer: $1. The study cannot be made on it as it is; \`restore\` puts the phone back" >&2
    exit 5
}

prepare() {
    local stay list home=/data/data/$ADVANCED/no_backup
    [ ! -e "$SET/stopped" ] || { cat "$SET/stopped" >&2; exit 3; }
    take_phone
    home_app
    check_phone "$(changed_by_us)" || refuse "the phone is not as a session needs it"
    if [ -s "$STATE/open" ]; then
        # Of a `prepare` that broke off, or of another set: what the phone was is known already, and is never read again from a phone that was changed.
        open_ours || refuse "the phone was left open by $(open_runner): its --recover first"
        echo "what the phone was is known from before"
    else
        stay=$(setting global stay_on_while_plugged_in) && [[ $stay =~ ^(null|[0-9]+)$ ]] || refuse "the setting that keeps the screen on could not be read"
        snapshot >"$STATE/now" || refuse "the phone could not be read whole"
        # Its apps as they are to be once these three are gone.
        list=$(a shell pm list packages | tr -d '\r' | grep -vxF -e "package:$RECORDER_A" -e "package:$RECORDER_B" -e "package:$ADVANCED" | LC_ALL=C sort | digest) || refuse "the phone's apps could not be read"
        echo "$stay" >"$STATE/shapes-stay-on"
        sed "s/^packages .*/packages $list/" "$STATE/now" >"$STATE/open.new" && mv "$STATE/open.new" "$STATE/open"
        echo "what the phone is was read, as digests"
    fi
    # From here on it is changed.
    quiet || refuse "$REST"
    a shell pm grant --user 0 "$ADVANCED" android.permission.GET_APP_OPS_STATS >/dev/null || answer "Android did not grant GET_APP_OPS_STATS"
    a shell appops set --user 0 "$ADVANCED" GET_USAGE_STATS allow >/dev/null || answer "Android did not allow GET_USAGE_STATS"
    a shell appops set --user 0 "$ADVANCED" ACTIVATE_VPN allow >/dev/null && a shell appops get --user 0 "$ADVANCED" ACTIVATE_VPN | has 'ACTIVATE_VPN: allow' || answer "Android did not allow ACTIVATE_VPN"
    a shell settings put global stay_on_while_plugged_in 7 >/dev/null || refuse "the setting that keeps the screen on was not taken"
    # Onboarding seen and ADR 0047's switch off, by files of the debug build, as record.sh writes them.
    a shell am force-stop "$ADVANCED" >/dev/null
    a shell run-as "$ADVANCED" sh -c "'mkdir -p $home && printf off >$home/profile && echo seen=what,profile,retention,tool,start >$home/setup && echo summary=off >>$home/setup'" >/dev/null ||
        refuse "Advanced's own files could not be written: is it the debug build?"
    # An app that is told of an install while its own tunnel is up is cut off from every answer (adb-ui.sh, install_told): first Android is to have told them all.
    A_BOUND=90 a_once shell am wait-for-broadcast-idle >/dev/null || echo "Android did not say that it had told the apps of the installs"
    start_tunnel || refuse "Advanced's tunnel did not come up${WHY:+: $WHY}. Look at the phone: where Android asks whether the VPN may be set up, answer it, and run this again"
    watch_microphones || answer "$REST"
    net sensor-stop >/dev/null || true
    printf '%s\n' "prepared $(stamp)" "uid $UID_A" "uid $UID_B" "uid $UID_ADVANCED" >"$SET/prepared"
    echo "prepared: the tunnel is up, and the observer reads Android's record of use"
}

restore() {
    local left='' stay
    take_phone
    at_rest || refuse "$REST"
    [ ! -s "$STATE/open" ] || open_ours || refuse "the phone was left open by $(open_runner): its --recover"
    remove_apps && echo "the study's three apps are not on the phone" || left="one of the study's apps is there still"
    if [ ! -s "$STATE/open" ]; then
        [ -z "$left" ] || { echo "!! $left: run it again" >&2; exit 4; }
        rm -f "$SET/prepared"
        echo "the phone was not prepared: there is nothing to compare it with"
        return
    fi
    stay=$(cat "$STATE/shapes-stay-on")
    if [ "$stay" = null ]; then a shell settings delete global stay_on_while_plugged_in >/dev/null; else a shell settings put global stay_on_while_plugged_in "$stay" >/dev/null; fi || true
    if [ -z "$left" ] && left=$(read_back); then
        echo "the phone is as it was found"
    else
        echo "!! the phone is not as it was found: $left" >&2
        if [ "$WORD" != --accept ]; then
            stop_study "the phone is not as it was found: $left"
            echo "look at each on the phone, and run it again; or \`restore SET --accept\` closes it as it is" >&2
            exit 4
        fi
        echo "closed at a person's word (--accept)"
    fi
    rm -f "$STATE/open" "$STATE/shapes-stay-on" "$STATE/now" "$SET/prepared"
}

# ---- The peer, whose own words are kept but for every address in them.

who() { [ -r "/proc/$1/stat" ] && echo "$1 $(sed 's/.*) //' "/proc/$1/stat" | cut -d' ' -f20)"; }
start_peer() {
    local had
    touch "$W/peer.log"
    had=$(wc -l <"$W/peer.log")
    # Neither it nor what reads it holds the phone's lock, or it would outlive a killed runner.
    python3 -I -B "$HERE/../peer.py" --plans "$SET/frozen/sessions" --out "$W/apps" --bind "$HOST" --port "$PORT" --also "$ALSO" --refused "$W/refused" \
        > >(exec 7>&-; exec python3 -I -B "$HERE/reads.py" clean >>"$W/peer.log") 2>&1 7>&- </dev/null &
    PP=$!
    who "$PP" >"$W/peer.pid"
    for _ in $(seq 40); do
        ! tail -n "+$((had + 1))" "$W/peer.log" | has '^peer ready' || return 0
        kill -0 "$PP" 2>/dev/null || return 1
        sleep 0.25
    done
    return 1
}
# The peer of the run in the folder $1, by its number and when it began: never another process that has the number since.
end_peer() {
    local peer
    peer=$(cat "$1/peer.pid" 2>/dev/null) || return 0
    [ "$(who "${peer%% *}")" != "$peer" ] || { kill "${peer%% *}" 2>/dev/null; sleep 0.5; [ "$(who "${peer%% *}")" != "$peer" ] || kill -9 "${peer%% *}" 2>/dev/null; } || true
    rm -f "$1/peer.pid"
}
# Whether the line $1 comes in the peer's log after its first $2 lines within $3 seconds; false at once where the peer said that this session failed, and SAID has its words.
SAID=''
comes() {
    local name=${1#session *: } until=$((SECONDS + $3)) new
    name=${name%.[A-Z]} SAID=''
    while :; do
        new=$(tail -n "+$(($2 + 1))" "$W/peer.log")
        ! grep -xF -- "$1" <<<"$new" >/dev/null || return 0
        SAID=$(sed -nE "s/^session failed: (${name//./\\.}(\.[A-Z])?: .*)/\1/p" <<<"$new" | first)
        [ -z "$SAID" ] && [ "$SECONDS" -lt "$until" ] || return 1
        sleep 0.25
    done
}

# ---- A session.

of_cell() { sed -n "s/^$2\t//p" "$SET/frozen/sessions/$1.cell"; }
# The session's apps, a line each: letter, who, place, sound, played.
apps_of() { of_cell "$1" app; }
package_of() { case $1 in lab-a) echo "$RECORDER_A" ;; lab-b) echo "$RECORDER_B" ;; *) return 1 ;; esac; }
uid_for() { case $1 in lab-a) echo "$UID_A" ;; lab-b) echo "$UID_B" ;; esac; }

# The phone's state and the engine's, a line each and none on anybody else, into the file $1.
read_state() {
    local networks_ engine
    networks_=$(networks) && engine=$(a shell dumpsys activity service "$SERVICE" | reads engine "$UID_A" "$UID_B" 2>/dev/null) || return 1
    {
        printf '%s\n' "$networks_" "$engine"
        echo "awake $(wakefulness)"
        echo "doze $(a shell dumpsys deviceidle get deep | tr -d '\r' | sed -nE '/^[A-Z_]+$/p' | first) $(a shell dumpsys deviceidle get light | tr -d '\r' | sed -nE '/^[A-Z_]+$/p' | first)"
    } >"$1"
}
# What must be so at each end of a session, and what must not have changed between the two; says what is not.
right_state() {
    local want
    for want in "vpns 1" "running true" "routes-held false" "awake Awake"; do grep -qxF "$want" "$1" || { echo "not '$want'"; return 1; }; done
    grep -qE '^wifi [0-9]+$' "$1" || { echo "no Wi-Fi"; return 1; }
    grep -qE '^vpn [0-9]+ ours$' "$1" || { echo "no VPN of Advanced's"; return 1; }
}
SAME='^(wifi|vpn|counters-since|doze) '
same_state() { [ "$(grep -E "$SAME" "$1")" = "$(grep -E "$SAME" "$2")" ] || { echo "changed: $(diff <(grep -E "$SAME" "$1") <(grep -E "$SAME" "$2") | grep '^[<>]' | tr '\n' ' ')"; return 1; }; }
KEPT_FLOWS=512 # of whatever app, the engine keeps the last (NetworkVpnService.kt)
# The ways that the app $1 took between the two states.
ways_since() { awk -v uid="$1" '$1 != "way" { next } FILENAME == ARGV[1] { had[$2 " " $3] = $4; next } $2 == uid && $4 > had[$2 " " $3] + 0 { print $3 }' "$2" "$3" | sort | paste -sd' '; }
right_ways() {
    local letter who ways before=$W/state/$1.before after=$W/state/$1.after
    while IFS=$'\t' read -r letter who _; do
        ways=$(ways_since "$(uid_for "$who")" "$before" "$after")
        [ "$ways" != direct ] || continue
        # Once the engine keeps as many as it may, an old one goes for each that comes, and the count of a way may stand still.
        [ -z "$ways" ] && [ "$(awk '/^way/ { n += $NF } END { print n + 0 }' "$after")" -ge "$KEPT_FLOWS" ] && grep -q "^way $(uid_for "$who") direct " "$after" ||
            { echo "$letter's flows went ${ways:-no way}, not direct"; return 1; }
    done < <(apps_of "$1")
}

# Everything before an app begins. Where it fails WHY says so, and it is no try.
before() {
    local name=$1 letter who sound uids=() room=0 n answer why uids_
    quiet || return 1
    WHY="not begun: the phone was not ready"
    while IFS=$'\t' read -r letter who _ sound _ <&6; do
        uids+=("$(uid_for "$who")")
        a shell am force-stop "$(package_of "$who")" >/dev/null || return 1
        # An app holds the microphone's permission only where it records, as in study 1.
        a shell pm "$([ "$sound" = - ] && echo revoke || echo grant)" --user 0 "$(package_of "$who")" android.permission.RECORD_AUDIO >/dev/null || { WHY="not begun: RECORD_AUDIO was not taken"; return 1; }
        n=$(tools shapes.py room "$SET/frozen/sessions/$name.$letter.plan") || { WHY="not begun: no room for its trace"; return 1; }
        room=$((room + n))
    done 6< <(apps_of "$name")
    read_state "$W/state/$name.before" || { WHY="not begun: the state could not be read"; return 1; }
    why=$(right_state "$W/state/$name.before") || { WHY="not begun: $why"; return 1; }
    WIFI=$(sed -n 's/^wifi //p' "$W/state/$name.before")
    # A file that came after its session was given up is not the next one's.
    a shell run-as "$ADVANCED" sh -c "'rm -f no_backup/lab/packets-*.bin'" >/dev/null || true
    uids_=$(IFS=,; echo "${uids[*]}")
    answer=$(packets start "$uids_" "$room") || answer=''
    # No answer is adb's failure, and asked again; another answer is this build's, and would be the same for every session.
    [ -n "$answer" ] || { WHY="not begun: the trace's start was not answered"; return 1; }
    [ "$answer" = "lab-packets started $room" ] || { HALT="the engine did not take a trace of $room records"; WHY="not begun: $HALT"; return 1; }
    answer=$(packets status) || answer=''
    [[ $answer =~ ^lab-packets\ on\ ([0-9]+)\ $room\ ([0-9]+)\ [0-9]+$ ]] || { WHY="not begun: the trace is not on"; return 1; }
    FILL=${BASH_REMATCH[1]} EPOCH=${BASH_REMATCH[2]}
    watch_microphones || { WHY="not begun: $REST"; return 1; }
}

ms() { date +%s%3N; }
# The app whose screen is on top by Android's list of activities, "-" where it names none. That one list alone, as study 1 asked: phone-lib.sh's on_top asks for the windows as well, too much
# every few seconds while packets are counted.
top_app() {
    a shell dumpsys activity activities | tr -d '\r' | awk '
        !r && match($0, /(topResumedActivity=|mResumedActivity: )ActivityRecord\{[^ ]* [^ ]* [^ \/]*\//) { r = substr($0, RSTART, RLENGTH); sub(/\/$/, "", r); sub(/.* /, "", r) }
        END { print (r == "" ? "-" : r) }'
}
# Whether the app $1 is in front. Between two screens Android names none for a moment: then it is asked again, up to three times a second apart.
in_front() {
    local top _
    for _ in 1 2 3 4; do
        top=$(top_app) || top=-
        [ "$top" != "$1" ] || return 0
        [ "$top" = - ] || return 1
        sleep 1
    done
    return 1
}
# A look within a session, every few seconds: adb, a call, the app in front.
glance() {
    device_there || { WHY="interrupted: adb was away"; return 1; }
    quiet || return 1
    in_front "$1" || { device_there && WHY="interrupted: another screen was in front" || WHY="interrupted: adb was away"; return 1; }
}
# The session's apps in their order, each begun before the next is put in front of it; then the session's own time.
play() {
    local name=$1 lines letter who sound last='' zero='' looked=0 now port records ends=$((LASTS * 1000))
    WHY="not begun: its peer did not start"
    kill -0 "$PP" 2>/dev/null || start_peer || return 1
    lines=$(wc -l <"$W/peer.log")
    while IFS=$'\t' read -r letter who _ sound _ <&6; do
        port=$PORT records=()
        [ "$letter" = A ] || port=$ALSO
        [ "$sound" = - ] || records=(--ez records true)
        quiet && nobody_there || return 1
        WHY="not begun: $letter did not begin"
        # Sent once, whatever is answered: a start sent twice is two.
        a_once shell am start -n "$(package_of "$who")/$SCREEN" --es peer "$HOST:$port" --es session "$name.$letter" "${records[@]}" >/dev/null || return 1
        comes "session begun: $name.$letter" "$lines" "$BEGIN" || return 1
        last=$(package_of "$who")
    done 6< <(apps_of "$name")
    glance "$last" || return 1
    WHY="not begun: not all of its apps began"
    for _ in $(seq $((BEGIN * 2))); do
        zero=$(sed -n "$((lines + 1)),\$s/^session goes: ${name//./\\.}\.. //p" "$W/peer.log" | first)
        [ -z "$zero" ] || break
        sleep 0.5
    done
    [ -n "$zero" ] || return 1
    WHY="not kept: it did not come whole"
    while now=$(($(ms) - zero)); [ "$now" -lt "$ends" ]; do
        if [ $((now - looked)) -ge $((LOOK_S * 1000)) ]; then
            glance "$last" || return 1
            looked=$now
        fi
        sleep 0.2
    done
    glance "$last" || return 1
    WHY="not kept: it did not come whole"
    while IFS=$'\t' read -r letter _ <&6; do
        comes "session whole: $name.$letter" "$lines" "$BEGIN" || { WHY+=${SAID:+": $SAID"}; return 1; }
    done 6< <(apps_of "$name")
}

# What the session left, gathered into its folder; then whether it stands.
after() {
    local name=$1 folder=$W/sessions/$1 letter who words
    WHY="not kept: what it left could not be gathered"
    mkdir -p "$folder" && cp "$SET/frozen/sessions/$name".* "$folder/" || return 1
    while IFS=$'\t' read -r letter who _; do
        mv "$W/apps/$name.$letter" "$folder/$letter" || return 1
        echo "$letter $(uid_for "$who")"
    done < <(apps_of "$name") >"$folder/uids.txt"
    net sensor-dump | reads observer >"$folder/observer.txt" 2>/dev/null || return 1
    words=$(take_trace "$name") || {
        WHY="not kept: ${words:-its trace was not kept}"
        # So it would be for every session.
        [[ $words != "the engine counted "* ]] || HALT=$words
        return 1
    }
    quiet || return 1
    # The phone was as it should be at both ends: from here on what is wrong is the session's.
    JUDGED=yes
    # Its label names the copies and the builds that every session of the set was made with, and is made only where it stands.
    words=$(study label "$folder" $(sed 's/^/--by /' "$SET/frozen/made.txt")) || { WHY="not kept: $words"; return 1; }
}
take_trace() {
    local name=$1 folder=$W/sessions/$1 status fill epoch others file='' size got='' why _
    status=$(packets status) || status=''
    for _ in 1 2 3; do [ "$(packets stop)" != "lab-packets stopped" ] || break; sleep 1; done
    [[ $status =~ ^lab-packets\ on\ ([0-9]+)\ [0-9]+\ ([0-9]+)\ ([0-9]+)$ ]] || { echo "the trace did not run to the end"; return 1; }
    fill=${BASH_REMATCH[1]} epoch=${BASH_REMATCH[2]} others=${BASH_REMATCH[3]}
    printf '%s\t%s\t%s\t%s\t%s\t%s\n' "$name" "$FILL" "$fill" "$EPOCH" "$epoch" "$others" >>"$W/trace.tsv"
    echo "packets $others" >"$folder/others.txt"
    read_state "$W/state/$name.after" || { echo "the state after it could not be read"; return 1; }
    [ "$epoch" = "$EPOCH" ] || { echo "the engine started afresh"; return 1; }
    # A greeting, two marks and the plan's own connection are in every session.
    [ $((fill - FILL)) -ge 4 ] || { echo "the engine counted $((fill - FILL)) packets of its apps, and $others of others: not their UIDs, or not in the tunnel"; return 1; }
    why=$(right_state "$W/state/$name.after") && why=$(same_state "$W/state/$name.before" "$W/state/$name.after") && why=$(right_ways "$name") || { echo "$why"; return 1; }
    # Once: a stopped trace gives its file once. Its answer may be lost, so the file is looked for whatever it was.
    packets drain >/dev/null || true
    for _ in $(seq 30); do
        file=$(a shell run-as "$ADVANCED" ls no_backup/lab | tr -d '\r' | sed -nE '/^packets-[0-9]+\.bin$/p' | sort -t- -k2 -n | tail -1) || file=''
        [ -z "$file" ] || break
        sleep 1
    done
    [ -n "$file" ] || { echo "the trace's file did not come"; return 1; }
    size=$(a shell run-as "$ADVANCED" stat -c %s "no_backup/lab/$file" | tr -d '\r' | sed -nE '/^[0-9]+$/p' | first)
    for _ in 1 2 3; do
        a_once exec-out run-as "$ADVANCED" cat "no_backup/lab/$file" >"$folder/engine-0.bin" || true
        [ "$(stat -c %s "$folder/engine-0.bin")" != "$size" ] || { got=yes; break; }
        sleep 1
    done
    a shell run-as "$ADVANCED" rm -f "no_backup/lab/$file" >/dev/null || true
    [ -n "$got" ] || { echo "the trace's file was not read whole"; return 1; }
    why=$(tools shapes.py head "$folder/engine-0.bin" 2>/dev/null) && why=$(cut -f2 <<<"$why") || { echo "the trace's file is not whole"; return 1; }
    [ "$why" = 0 ] || { echo "its trace dropped $why packets"; return 1; }
}

# Whether what broke a try off was no fault of its own: then WHY says that in the place of what it led to. Not asked once the session was judged: a call that comes later excuses nothing.
no_fault() {
    local now
    [[ $WHY != "interrupted: "* ]] || return 0
    [ -z "$JUDGED" ] || return 0
    if ! device_there; then WHY="interrupted: adb was away"; return 0; fi
    quiet || return 0
    now=$(networks | sed -n 's/^wifi //p') || now=''
    [ -z "$WIFI" ] || [ "$now" = "$WIFI" ] || WHY="interrupted: the Wi-Fi was away, or came back as another connection"
}
# The recorders' own lines in the phone's log since its second $2.
keep_log() { a logcat -d -v epoch -T "$2.000" -s ShapesLab:I | reads log >"$W/logs/$1-$NTH.txt" 2>/dev/null || true; }
# The number of the next try at the session $1 in this run, into NTH: what a try leaves is told by it, and not by its hour.
count_try() { NTH=1; while [ -n "$(find "$W/broken" "$W/logs" -maxdepth 1 -name "$1-$NTH*" 2>/dev/null)" ]; do NTH=$((NTH + 1)); done; }
put_away() {
    local letter trace=$W/sessions/$1/engine-0.bin
    # A trace that was cut can be read by nobody, the private check neither.
    [ ! -f "$trace" ] || tools shapes.py head "$trace" >/dev/null 2>&1 || rm -f "$trace"
    [ ! -d "$W/sessions/$1" ] || mv "$W/sessions/$1" "$W/broken/$1-$NTH"
    for letter in A B; do [ ! -d "$W/apps/$1.$letter" ] || { mkdir -p "$W/broken/$1-$NTH-apps"; mv "$W/apps/$1.$letter" "$W/broken/$1-$NTH-apps/$letter"; }; done
}
# What became of the session that was being played when the runner ended. One that was labelled and told whole before that stays where it is.
leave_session() { # NAME WORDS
    if [ -f "$W/sessions/$1/session.json" ] && grep -q "^$1	.*	whole$" "$W/sessions/ledger.tsv" 2>/dev/null; then
        against no
        line_on "$1: whole"
    else
        count_try "$1"
        put_away "$1"
        study tell "$W/sessions" "$1" "$2"
        line_on "$1: $2"
    fi
    rm -f "$W/playing"
}
# Three tries running that were counted otherwise than sent, whatever runs they were in, end the study.
against() {
    local n=0
    [ "$1" = no ] || n=$(($(cat "$SET/against" 2>/dev/null || echo 0) + 1))
    echo "$n" >"$SET/against"
    [ "$n" -lt 3 ] || stop_study "three tries running were counted otherwise than sent"
}
attempt() {
    local name=$1 since='' good=''
    WIFI='' JUDGED='' WHY='' REST=''
    echo "$name" >"$W/playing"
    since=$(a shell date +%s | tr -d '\r' | sed -nE '/^[0-9]{10}$/p' | first) || since=''
    count_try "$name"
    # A whole one is no longer being played, whatever ends the runner now.
    if before "$name" && play "$name" && after "$name"; then
        good=yes WHY=whole
        rm -f "$W/playing"
        against no
    fi
    hush || true
    if [ -z "$good" ]; then
        no_fault
        [ -z "$since" ] || ! device_there || keep_log "$name" "$since"
    fi
    if [ -n "$good" ]; then
        line_on "$name: whole"
    else
        # Its peer may not have heard that it is over, above all where the Wi-Fi went: the next try has one of its own, which says nothing late of this one.
        end_peer "$W"
        put_away "$name"
        study tell "$W/sessions" "$name" "$WHY"
        line_on "$name: $WHY" "$name: $WHY${REST:+ ($REST)}"
        [[ $WHY != "not kept: "*"counted otherwise than sent"* ]] || against yes
    fi
    rm -f "$W/playing"
}

# ---- A run.

# Whether the run ends before the next try; HALT says why.
enough() {
    local level
    [ -z "$HALT" ] || return 0
    if [ -e "$SET/stop" ]; then HALT="stopped at a person's word"
    elif [ -e "$SET/stopped" ]; then HALT="the study is stopped"
    elif [ "$(free_disk)" -le "$FLOOR" ]; then HALT="under $FLOOR GB of this computer's disk free"
    else
        level=$(battery) || level=''
        [ -n "$level" ] && [ "$level" -lt "$BATTERY_MIN" ] || return 1
        HALT="the phone's battery is under $BATTERY_MIN %"
    fi
}
# Whether the phone is free for a session; REST says why not. Someone else's app in front means that someone is using it.
free() {
    local seen
    device_there || { REST="adb is away"; return 1; }
    at_rest || return 1
    [ "$(keyguard)" = off ] || { REST="it is locked"; return 1; }
    [ "$(wakefulness)" = Awake ] || { REST="its screen is off"; return 1; }
    seen=$(networks) && has '^wifi [0-9]' <<<"$seen" || { REST="its Wi-Fi is away"; return 1; }
    ! has '^vpn [0-9]+ other' <<<"$seen" || { REST="another VPN is up"; return 1; }
    case $(front) in ours | home) ;; *) REST="another screen is in front"; return 1 ;; esac
}
MENDS=0
wait_free() {
    local until=$((SECONDS + READY_S)) told=''
    while :; do
        [ -z "$LOUD" ] || ! device_there || hush || true
        if free; then
            tunnel_up && return 0
            # A tunnel that went down is started again, three times a run at the most.
            [ "$MENDS" -lt 3 ] || { HALT="Advanced's tunnel does not stay up"; return 1; }
            MENDS=$((MENDS + 1))
            note "Advanced's tunnel is down: started again"
            ! start_tunnel || return 0
            REST="Advanced's tunnel does not come up; look at the phone for Android's own question on the VPN"
        fi
        [ "$told" = "$REST" ] || { line_on "waiting: $(written "$REST")" "waiting: $REST"; told=$REST; }
        ! enough || return 1
        [ "$SECONDS" -lt "$until" ] || {
            HALT="the phone was not free for $((READY_S / 60)) minutes"
            [ "$(written "$REST")" = "the phone was not free" ] || HALT+=": $(written "$REST")"
            return 1
        }
        sleep "$PAUSE"
    done
}

# After a session that did not begin: what may have changed under the run is looked at again, before the peer is begun on it. HALT says what does not serve any more.
look_again() {
    local missed known=$KNOWN
    device_there && at_rest || return 0
    addresses || { HALT="the phone and this computer have no address in one network any more"; return 1; }
    missed=$(ports_missed)
    [ -z "$missed" ] || { HALT="the phone does not reach the peer's ports any more:$missed"; return 1; }
    # What was known stays known: the run's last look needs it, whatever is read now.
    if know 2>/dev/null; then KNOWN=$known$'\n'$KNOWN; else KNOWN=$known HALT="what the private check looks for cannot be read any more"; return 1; fi
}
# How many tries running did not begin for one reason, whichever sessions they were of; an interruption between two says nothing.
RUNNING=0 REASON=''
not_begun() {
    local reason=${WHY/ [AB] did/ an app did}
    case $WHY in "interrupted: "*) return ;; "not begun: "*) ;; *) RUNNING=0 REASON=''; return ;; esac
    if [ "$reason" = "$REASON" ]; then RUNNING=$((RUNNING + 1)); else RUNNING=1 REASON=$reason; fi
    if [ "$RUNNING" -ge 3 ]; then HALT="three tries running did not begin, and for one reason: ${reason#not begun: }"; else look_again || true; fi
}

# Every end of a run comes here once: the peer ended, the phone left idle, and what was kept looked at.
finish() {
    local code=$?
    set +e
    trap '' INT TERM HUP PIPE
    trap - EXIT
    hush || { device_wait && hush; }
    end_peer "$W"
    [ ! -f "$W/playing" ] || leave_session "$(cat "$W/playing")" "interrupted: the runner was ended within it"
    if device_there && at_rest; then idle_phone; else note "!! the phone could not be left idle: \`recover\` does it"; code=4; fi
    private_look
    [ ! -e "$SET/stopped" ] || code=3
    note "$(order status "$SET" | tail -1)"
    stamp >"$W/ended"
    rm -f "$W/owner" "$SET/stop" "$STATE/holder" "$STATE/now"
    exit "$code"
}
# No recorder runs or may record, and nothing watches or counts; the tunnel stays up for the next run.
idle_phone() {
    local app
    for app in "$RECORDER_A" "$RECORDER_B"; do
        a shell am force-stop "$app" >/dev/null
        a shell pm revoke --user 0 "$app" android.permission.RECORD_AUDIO >/dev/null
    done
    net sensor-stop >/dev/null
    packets stop >/dev/null
    return 0
}

run_sessions() {
    local limit=${WORD:-1000} now='' name begun=0 trial next
    [ ! -e "$SET/stopped" ] || { cat "$SET/stopped" >&2; exit 3; }
    [ "${ROOM:-}" = empty ] || refuse "the microphone hears the room: only by the maintainer's word that nobody is in it (ROOM=empty)"
    trial=$(sed -n 's/^# trial //p' "$SET/frozen/list.tsv")
    [ "$trial" = yes ] || { [ -f "${REGISTRATION:-}" ] && grep -qF "$(sha256sum <"$SET/frozen/SUMS" | cut -d' ' -f1)" "$REGISTRATION"; } ||
        refuse "a session of the study waits for its registration, which holds the sum of this set's copies (REGISTRATION=FILE; order.py registered SET)"
    [ -f "$SET/prepared" ] || refuse "the phone was not prepared for this set: run.sh prepare"
    [ -z "$(find "$SET/runs" -maxdepth 2 -name owner 2>/dev/null)" ] || refuse "a run before this one did not come to its end: run.sh recover"
    take_phone
    [ -s "$STATE/open" ] && open_ours || refuse "what the phone was is not known any more: run.sh prepare"
    home_app
    rm -f "$SET/stop"
    check_phone yes || refuse "the phone is not as a session needs it"
    [ "$(printf 'uid %s\n' "$UID_A" "$UID_B" "$UID_ADVANCED")" = "$(grep '^uid ' "$SET/prepared")" ] || refuse "an app was installed anew since the phone was prepared: restore, install and prepare"
    know || refuse "the private check has nothing to look by"
    # Android may have taken a grant back since: that is found here, and not by five tries at each session.
    watch_microphones || refuse "$REST: run.sh prepare"

    W=$SET/runs/a40-$(date -u +%Y%m%dT%H%M%SZ)
    mkdir -p "$SET/runs" && mkdir "$W" && mkdir "$W/sessions" "$W/apps" "$W/state" "$W/broken" "$W/logs"
    echo "ROOM=$ROOM" >"$W/how"
    who $$ >"$W/owner"
    trap finish EXIT
    trap 'exit 130' INT
    trap 'exit 143' TERM HUP
    # The firmware's build and its security patch are the same on every phone of the model.
    printf '%s\n' "BUILD=$(prop ro.build.display.id | sed -nE '/^[A-Za-z0-9._-]+$/p' | first)" "PATCH=$(prop ro.build.version.security_patch | sed -nE '/^[0-9-]+$/p' | first)" >>"$W/how"
    note "== A40, $(stamp): a run of the set; its folder is runs/$(basename "$W")"
    start_peer || { note "the peer did not start"; exit 1; }
    while :; do
        next=$(order next "$SET") || { note "$next"; exit 1; }
        read -r name LASTS <<<"$next"
        [ -n "$name" ] || { note "nothing is missing"; break; }
        if [ "$name" != "$now" ]; then
            [ "$begun" -lt "$limit" ] || break
            begun=$((begun + 1)) now=$name
        fi
        ! enough && wait_free || { note "$HALT; what is left is not played"; exit 1; }
        attempt "$name"
        private_look "$W" || exit 3
        not_begun
    done
}

recover() {
    local run found=''
    # What it left running on this computer needs no phone.
    for run in "$SET"/runs/*/; do
        run=${run%/}
        [ -f "$run/owner" ] || continue
        [ "$(who "$(cut -d' ' -f1 "$run/owner")")" != "$(cat "$run/owner")" ] || refuse "runs/$(basename "$run") goes on still: run.sh stop"
        found=yes W=$run
        end_peer "$run"
        [ ! -f "$run/playing" ] || leave_session "$(cat "$run/playing")" "interrupted: the runner ended within it"
        stamp >"$run/ended"
        rm -f "$run/owner"
    done
    [ -n "$found" ] || echo "no run of this set was broken off"
    take_phone
    hush || true
    at_rest || refuse "$REST: what else runs on the phone is ended once it is free"
    take_uids || refuse "the study's apps are not on the phone"
    idle_phone || true
    know || refuse "the private check has nothing to look by"
    private_look || exit 3
    if [ -f "$SET/prepared" ]; then echo "the phone is idle, and prepared: \`run\` goes on"; else echo "the phone is not prepared for this set: \`prepare\`, or \`restore\`"; fi
}

case $COMMAND in
    check)
        take_phone
        home_app
        check_phone "$(changed_by_us)" || exit 1
        ;;
    prepare) prepare ;;
    run) run_sessions ;;
    restore) restore ;;
    recover) recover ;;
    private)
        take_phone
        take_uids || refuse "the study's apps are not on the phone: their UIDs are not known"
        know || refuse "not all of it could be read"
        private_look || exit 3
        echo "nothing of anybody's in what is kept"
        ;;
esac

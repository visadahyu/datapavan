# SPDX-License-Identifier: Apache-2.0
# The microphone's study (lab/shapes/README.md): what record.sh does otherwise with POOL=study. Sourced by it, never run by itself.
#
# A session is one of situations.py's: several apps at once, each under its UID in one trace; the network part's observer beside them, with Android's own
# record of use by the grant GET_APP_OPS_STATS; the apps started in the order the session gives, so that the last one is in front. The lab's app is built
# twice (lab/shapes-recorder). Two programs of other makers take part in seven situations (programs.sh), on an emulator alone.
#
# **No room is heard.** 1. The emulator is started with `-audio none`. 2. A word that lets it hear this computer (`-allow-host-audio`) is refused (emulator.sh).
# 3. Before each session and every few seconds within it, this computer's sound server is asked for its recording streams and the emulator's processes
# for their open sound devices (study.py, `silence`): one of the emulator's ends the study, and so does a sound server that does not answer. The emulator
# opens a source only when the guest records, so the first look that could see it comes some seconds into a recording; then the capture goes too.
# 4. The lab's app drops what it reads.
#
# **Nothing of the study's apps goes to a stranger.** The phone's firewall refuses every packet of these apps that is not for this computer (10.0.2.2) or the
# phone itself, and counts it: one such packet ends the study, but for the tool's: while a tool is on, Advanced asks its encrypted name servers through it too, and
# these packets are the tool's own (a real Android 14, 2026-12-24: 36 and 33 of them, all refused). They get nowhere either, are counted for each session and told
# with the table. The phone's own apps, Google's among them, are not fenced: what they send elsewhere is counted for each session (left.txt).
#
# What ends the study, and not a run alone, is written into STOP_FILE, which night.py does not take away: a sound stream, a stranger's address, three
# sessions running that the engine counted otherwise than the apps sent. The other emulator then breaks off its session too.
. "$TOOL/programs.sh"

RECORDER=org.visadahyu.lab.recorder
declare -A PKG=([lab-a]=$RECORDER.a [lab-b]=$RECORDER.b [tool]=$TESTTOOL [mumla]=$MUMLA [luanti]=$LUANTI) UID_OF=()
OURS+="|${MUMLA//./[.]}|${LUANTI//./[.]}"
SENDER=${PKG[lab-a]} SOUND=(-audio none) KIND=shapes-record AROUND=60
HOST=10.0.2.2 LISTEN_EVERY=5 HEARD='' STOPPED=''
[ -z "${EMULATOR_ARGS:-}" ] || refuse "the study's emulator gets no words but the study's own (EMULATOR_ARGS)"
# A's peer has the four ports from PEER on, B's the four from PEER + 5; Luanti's server PEER + 4 and Mumble's PEER + 9.
ALSO=$((PEER + 5)) LUANTI_PORT=$((PEER + 4)) MUMBLE_PORT=$((PEER + 9))
MORE_PORTS=("$ALSO" "$((ALSO + 1))" "$((ALSO + 2))" "$((ALSO + 3))" "$LUANTI_PORT" "$MUMBLE_PORT")
study() { python3 -I "$TOOL/study.py" "$@"; }

take_sender() {
    if [ -n "$FROZEN" ]; then
        cp "$FROZEN/recorder-a.apk" "$FROZEN/recorder-b.apk" "$W/" || refuse "no recorder in $FROZEN"
    else (
        flock 9
        { [ -n "$FAKE" ] || "$R/lab/shapes-recorder/build.sh" >/dev/null; } && cp "$R/build/shapes-recorder/recorder-a.apk" "$R/build/shapes-recorder/recorder-b.apk" "$W/"
    ) 9>"$R/build/shapes-sender.lock" || refuse "the recorder was not built"; fi
    echo "sender=$(cat "$W/recorder-a.apk" "$W/recorder-b.apk" | sha256sum | cut -c1-16)" >"$W/made.txt"
}
# sessions.txt as any run's: name, seconds, link, screen, wake lock.
make_plans() {
    local names=("${CLASSES[@]}")
    [ -z "${ROWS:-}" ] || mapfile -t names < <(cut -f4 "$ROWS")
    # A set's sessions were made with it (night.py freeze), and are what was registered; none is made anew at night, by whatever encoder is there then.
    if [ -n "$FROZEN" ]; then
        mkdir "$W/plans" && for name in "${names[@]}"; do cp "$FROZEN/sessions/$name".* "$W/plans/" || refuse "no session $name in $FROZEN"; done
    else
        python3 -I "$TOOL/situations.py" make "$W/plans" "${names[@]}" ${FAKE:+--kept --short} || refuse "no plans"
    fi
    for name in "${names[@]}"; do
        [ "$(of_cell "$name" android)" = "$API" ] || refuse "$name is not of API $API"
        printf '%s\t%s\t-\ton\t-\n' "$name" "$(of_cell "$name" seconds)"
    done >"$W/sessions.txt"
    ! needs tool || take_tool
    # The lane guard of this computer sees a command, and not what a script installs within it: so the script asks for the word itself.
    { ! needs mumla && ! needs luanti; } || [ "${WITH_PROGRAMS:-}" = yes ] ||
        refuse "these sessions install programs of other makers: only by the maintainer's word for these two files (WITH_PROGRAMS=yes, programs.sh)"
}
of_cell() { sed -n "s/^$2\t//p" "$W/plans/$1.cell"; }
# The session's apps, a line each: letter, who, place, sound, played.
apps_of() { of_cell "$1" app; }
needs() { grep -qE "^app	.	$1	" "$W"/plans/*.cell; }
tell() { study tell "$W/sessions" "$1" "$2"; }
close_ledger() { WHOLE=$(study close "$W/sessions" "$W/sessions.txt" "${HALT:-the run ended before it}"); }
# A situation ends once a recording was missing twice from Android's list; sets.py says the same of the nights after.
skip() {
    [ "$(cat "$W/sessions/ledger.tsv" 2>/dev/null | grep -c "^${1%%-*}-.*not in Android's list of recordings")" -ge 2 ] && echo "its situation ended"
}
# Ends the run, and the study with it. Its capture stays, for whoever reads why, but where the emulator may have heard something.
stop_study() {
    HALT="the study stops: $1"
    HEARD=${2:-} STOPPED=yes
    [ -z "${STOP_FILE:-}" ] || echo "$(date -u +%FT%TZ) $S $1" >>"$STOP_FILE"
}

install_all() {
    local who
    install_app "$W/recorder-a.apk" "the recorder A"
    install_app "$W/recorder-b.apk" "the recorder B"
    install_app "$W/advanced.apk" "Advanced"
    ! needs tool || install_app "$W/test-tool.apk" "the test tool"
    for who in mumla luanti; do ! needs $who || install_program $who || note "${DOWN[$who]}: its sessions are not played"; done
    ADVANCED_UID=$(uid_of $ADVANCED)
    for who in lab-a lab-b tool mumla luanti; do UID_OF[$who]=$(uid_of "${PKG[$who]}"); done
    SENDER_UID=${UID_OF[lab-a]}
    [ -n "$SENDER_UID" ] && [ -n "${UID_OF[lab-b]}" ] && [ -n "$ADVANCED_UID" ] || end "Android gives no UID for the recorders or Advanced"
    note "the recorders are UIDs $SENDER_UID and ${UID_OF[lab-b]}, Advanced $ADVANCED_UID; tool ${UID_OF[tool]:--}, Mumla ${UID_OF[mumla]:--}, Luanti ${UID_OF[luanti]:--}"
    echo "SENDER_UID=$SENDER_UID" >>"$W/how"
    # What the observer reads: which app was in use, and Android's own record of it.
    a shell appops set $ADVANCED GET_USAGE_STATS allow >/dev/null 2>&1
    a shell pm grant $ADVANCED android.permission.GET_APP_OPS_STATS >/dev/null 2>&1 || end "Android did not grant the network part its record of use"
}

set_way() {
    local password who
    if needs tool; then
        password=$(python3 -I -c 'import secrets; print(secrets.token_urlsafe(15))')
        CHAIN=("${UID_OF[tool]}" udp "$SENDER_UID" datapavan "$password")
        a shell am start-foreground-service -n $TESTTOOL/.ToolService --ei port $TOOL_PORT --es user datapavan --es password "$password" >/dev/null 2>&1
        for _ in $(seq 20); do
            ! grep -q "^listening $TOOL_PORT" <<<"$(a logcat -d -v raw -s DatapavanTestTool:I 2>/dev/null | tr -d '\r')" || break
            sleep 1
        done
    fi
    fence || end "the phone's firewall did not take the fence"
    for who in mumla luanti; do
        needs $who && [ -z "${DOWN[$who]:-}" ] || continue
        "serve_${who/mumla/mumble}" || { DOWN[$who]="$who's server did not start"; note "${DOWN[$who]}: its sessions are not played"; continue; }
        # Once in and out again: a recording is open meanwhile, so this computer is asked before and after.
        silent || end "$HALT"
        "meet_$who" || { DOWN[$who]="$who did not come to its server"; note "${DOWN[$who]}: its sessions are not played"; }
        silent || end "$HALT"
    done
}
root() { a shell su 0 "$@"; }
# Every packet of the study's apps for another address than this computer's or the phone's own is refused and counted. The phone's own apps are not fenced:
# what they send elsewhere is let through and counted, so that it can be told. A chain of its own, so that its counts are.
fence() {
    local ip uid to here
    for ip in iptables ip6tables; do
        here=$([ $ip = iptables ] && echo "$HOST 127.0.0.0/8" || echo ::1)
        root $ip -N shapes_lab >/dev/null 2>&1
        root $ip -F shapes_lab && root $ip -D OUTPUT -j shapes_lab >/dev/null 2>&1
        for uid in "${UID_OF[@]}"; do
            [ -n "$uid" ] || continue
            for to in $here; do root $ip -A shapes_lab -m owner --uid-owner "$uid" -d "$to" -j RETURN || return 1; done
            root $ip -A shapes_lab -m owner --uid-owner "$uid" -j REJECT || return 1
        done
        for to in $here; do root $ip -A shapes_lab -d "$to" -j RETURN || return 1; done
        # Advanced carries what others send, which was counted when they sent it.
        root $ip -A shapes_lab -m owner --uid-owner "$ADVANCED_UID" -j RETURN && root $ip -A shapes_lab -j RETURN || return 1
        root $ip -I OUTPUT -j shapes_lab || return 1
    done
} >>"$W/fence.txt" 2>&1
# What the fence counted since it stands: "REFUSED PASSED LEFT BYTES", the packets of the study's apps that it refused and let through, and the other apps' that
# left for elsewhere. No answer, or a chain that nothing leads to, is none that anybody may trust. The rules with their counts, whole, go into the file $1.
fenced() {
    local ip told all=''
    for ip in iptables ip6tables; do
        root $ip -C OUTPUT -j shapes_lab >/dev/null 2>&1 || return 1
        told=$(root $ip -v -S shapes_lab 2>/dev/null | tr -d '\r') && grep -q -- '-j REJECT' <<<"$told" || return 1
        all+="# $ip"$'\n'$told$'\n'
    done
    echo "$all" >"$1"
    awk '/^-A/ {
        for (i = 1; i < NF; i++) if ($i == "-c") { n = $(i + 1); size = $(i + 2) }
        if (/-j REJECT/) refused += n; else if (/--uid-owner/) { if (/ -d /) passed += n } else if (!/ -d /) { left += n; bytes += size }
    } END { print refused + 0, passed + 0, left + 0, bytes + 0 }' <<<"$all"
}
# Whose the packets were that the rules in the file $1 refused: "tool 36", by the UIDs' own rules.
refused_of() {
    local who n
    for who in "${!UID_OF[@]}"; do
        [ -n "${UID_OF[$who]}" ] || continue
        n=$(awk -v uid="${UID_OF[$who]}" '/-j REJECT/ { for (i = 1; i < NF; i++) { if ($i == "--uid-owner") of = $(i + 1); if ($i == "-c") c = $(i + 1) } if (of == uid) n += c } END { print n + 0 }' "$1")
        [ "$n" = 0 ] || echo "$who $n"
    done | sort | paste -sd, | sed 's/,/, /g'
}
# How many of them were the tool's.
tools_own() { refused_of "$1" | tr ',' '\n' | awk '$1 == "tool" { n = $2 } END { print n + 0 }'; }
# Reads the fence into the file $1; not where it refused something of an app's that is not the tool, which ends the study.
no_stranger() {
    local n
    fenced "$1.rules" >"$1" || { WHY="not kept: the fence could not be read"; return 1; }
    n=$(($(cut -d' ' -f1 "$1") - $(tools_own "$1.rules")))
    [ "$n" = 0 ] || { stop_study "$n packets for an address that is not the lab's ($(refused_of "$1.rules"))"; WHY="not kept: $HALT"; return 1; }
}
# The emulator hears nothing of this computer's.
silent() {
    local words code=0
    words=$(study silence "$EMU") || code=$?
    [ "$code" != 0 ] || return 0
    alive || return 1
    stop_study "$words" yes
    WHY="not kept: $HALT"
    return 1
}

# ---- A session.

room_of() {
    local plan all=0 n
    for plan in "$W/plans/$1".?.plan; do n=$(python3 -I "$TOOL/shapes.py" room "$plan") || { echo "$n"; return 1; }; all=$((all + n)); done
    [ "$all" -le 1048576 ] || { echo "its trace may need $all records"; return 1; }
    echo "$all"
}
# How many of the flows that the engine keeps, its last 512 of whatever app and session, went each way: "UID WAY COUNT" a line, into the file $1.
KEPT_FLOWS=512
ways_now() {
    local dump
    dump=$(net) && grep -q '^running ' <<<"$dump" && sed -n 's/^flow-route \([^ ]* [^ ]* [0-9]*\)$/\1/p' <<<"$dump" >"$1"
}
# The ways that the app $1 took since the first of the two lists.
ways_since() { awk -v uid="$1" 'FILENAME == ARGV[1] { had[$1 " " $2] = $3; next } $1 == uid && $3 > had[$1 " " $2] + 0 { print $2 }' "$2" "$3" | sort | paste -sd' '; }
right_ways() {
    local letter who ways want before=$W/state/$1.ways after=$W/state/$1.ways-after
    ways_now "$after" || { echo "the ways of its flows could not be read"; return 1; }
    while IFS=$'\t' read -r letter who _; do
        # The tool's own way out is the engine's choice, and is not asked for.
        [ "$who" != tool ] || continue
        ways=$(ways_since "${UID_OF[$who]}" "$before" "$after") want=direct
        [ "$(of_cell "$1" via)" != chain ] || want=tool
        [ "$ways" != "$want" ] || continue
        # Once the engine keeps as many as it may, an old one goes for each that comes, and the count of a way may stand still.
        [ -z "$ways" ] && [ "$(awk '{ n += $3 } END { print n + 0 }' "$after")" -ge "$KEPT_FLOWS" ] && grep -q "^${UID_OF[$who]} $want " "$after" ||
            { echo "$letter's flows went ${ways:-no way}, not $want"; return 1; }
    done < <(apps_of "$1")
}
eval "one_$(declare -f before)"
eval "one_$(declare -f after)"
before() {
    local letter who sound uids=()
    while IFS=$'\t' read -r letter who _ sound _; do
        [ -z "${DOWN[$who]:-}" ] || { unready "${DOWN[$who]}"; return 1; }
        uids+=("${UID_OF[$who]}")
        a shell am force-stop "${PKG[$who]}" >/dev/null 2>&1
        # An app holds the microphone's permission only where it records: else Advanced's candidates would have a reason that the session does not give.
        [[ $who != lab-* ]] || a shell pm "$([ "$sound" = - ] && echo revoke || echo grant)" "${PKG[$who]}" android.permission.RECORD_AUDIO >/dev/null 2>&1
    done < <(apps_of "$1")
    # force-stop takes the tool's service with it.
    [ "$(of_cell "$1" via)" != chain ] || start_tool || { unready "the tool did not come up"; return 1; }
    if [ "$(of_cell "$1" via)" = chain ]; then chain_on; else grep -qx "chain off" <<<"$(net unchain)"; fi || { unready "the chain is not as the session asks"; return 1; }
    silent || { unready "${WHY#not kept: }"; return 1; }
    mkdir -p "$W/state"
    no_stranger "$W/state/$1.fence" || { unready "${WHY#not kept: }"; return 1; }
    TRACED=$(IFS=,; echo "${uids[*]}")
    one_before "$1" || return 1
    watch_microphones || return 1
    ways_now "$W/state/$1.ways" || { unready "the ways of its flows could not be read"; return 1; }
}
# An observer of the session's own. A new one and never one cleared: it says once, at its first reading, whether Android's record of use is open to it, and
# it tells of an app's use only what changed since its last reading.
watch_microphones() {
    local dump='' _
    net sensor-stop >/dev/null
    grep -q '^sensor-started ' <<<"$(net sensor-start ops)" || { unready "the observer did not start"; return 1; }
    for _ in $(seq 10); do
        dump=$(net sensor-dump)
        ! grep -q '^sensor-ops-grant .*granted=true' <<<"$dump" || break
        sleep 0.5
    done
    grep -q '^sensor-ops-grant .*granted=true' <<<"$dump" || { unready "Android's record of use is not open to the observer"; return 1; }
    # What it says of its sources is of its last reading: the first answer came before any.
    grep -q '^sensor-sources .*usage=read' <<<"$(net sensor-start ops)" || { unready "the observer may not read which app is in use"; return 1; }
}
# How often the tool has said that it listens: its log keeps what it said at each start.
listens() { a logcat -d -v raw -s DatapavanTestTool:I 2>/dev/null | tr -d '\r' | grep -c "^listening $TOOL_PORT"; }
start_tool() {
    local before
    before=$(listens)
    a shell am start-foreground-service -n $TESTTOOL/.ToolService --ei port $TOOL_PORT --es user datapavan --es password "${CHAIN[4]}" >/dev/null 2>&1
    for _ in $(seq 20); do [ "$(listens)" -le "$before" ] || return 0; sleep 0.5; done
    return 1
}
run_peer() { exec python3 -I "$TOOL/peer.py" --plans "$W/plans" --out "$W/apps" --port "$PEER" --also "$ALSO" --refused "$W/refused"; }
# Three tries of a session are all, whatever block they were in: TRIED has how many failed before this one (night.py). One that never began is no try (sets.py).
once_more() {
    local had
    had=$(awk -F'\t' -v name="$1" '$1 == name { print $2 }' "${TRIED:-/dev/null}")
    [ $((${had:-0} + $(grep "^$1	" "$W/sessions/ledger.tsv" | grep -vc "	not played"))) -lt 3 ]
}
# Which activity is on top, by Android's own list, into TOP: "none" where the list names none, as while screens change; nothing where it did not come.
# The list is read whole, and then asked. It is tens of kilobytes long and the line wanted is among its first: a grep that stops there, in a pipe from adb,
# ends adb in the midst of the rest, and pipefail then says of the app in front that it is not. So no session of the trial of 2026-12-24 was played.
TOP=''
read_top() {
    local list
    TOP=''
    list=$(a shell dumpsys activity activities 2>/dev/null | tr -d '\r') && [ -n "$list" ] || return 1
    # topResumedActivity since Android 13, mResumedActivity before.
    TOP=$(sed -nE '/topResumedActivity=|mResumedActivity: /{s/.*ActivityRecord\{[^ ]* [^ ]* ([^ }]*).*/\1/p;q}' <<<"$list")
    TOP=${TOP:-none}
}
on_top() { read_top && grep -qE "^$1" <<<"$TOP"; }
in_front() { on_top "${PKG[$1]//./\\.}/"; }
# The same within a session. Between two apps Android's list names none for a moment, 0.6 s as Mumla went back behind the game (the trial of 2026-12-25): asked again, up to
# three times a second apart. Another app that it names, or a phone that stays with none, is what it was.
still_in_front() {
    ! in_front "$1" || return 0
    for _ in 1 2 3; do [ "$TOP" = none ] || return 1; sleep 1; ! in_front "$1" || return 0; done
    return 1
}
# What is there in its place, for the ledger.
instead() { echo "in front: ${TOP:-the phone gave no list}"; }
ms() { date +%s%3N; }
# When the session's first recording begins, in ms.
first_record() { cat "$W/plans/$1".?.plan | awk -F'\t' '$1 == "record" && (!n || $2 < n) { n = $2 } END { print int(n / 1000) }'; }

# The session's apps in their order, each begun before the next is put in front of it; then the session's own time, with what the runner does within it.
play() {
    local name=$1 lines letter who sound played last='' zero='' lasts=$((LASTS * 1000)) listened=0 acts=() now k port played_any='' near='' there=''
    WHY="not played: it did not begin"
    kill -0 "$PP" 2>/dev/null || start_peer || return 1
    lines=$(wc -l <"$W/peer.log")
    screen
    # A game takes a while to be joined: before anybody's clock runs.
    ! apps_of "$name" | cut -f2 | grep -qx luanti || join_luanti || { WHY="not played: luanti did not begin"; return 1; }
    # On their own descriptor: adb takes what stands on the standard input.
    while IFS=$'\t' read -r letter who _ sound played <&6; do
        if [ "$played" = yes ]; then
            played_any=yes port=$PEER
            [ "$letter" = A ] || port=$ALSO
            a shell am start -n "${PKG[$who]}/org.visadahyu.lab.shapesapp.ShapesRecorderActivity" --es peer "$HOST:$port" --es session "$name.$letter" \
                $([ "$sound" = - ] || echo "--ez records true") >>"$W/starts.txt" 2>&1 || return 1
            says "session begun: $name.$letter" "$lines" "$BEGIN" || return 1
        elif [ "$who" != tool ]; then
            begin_program "$who" "$name" || { WHY="not played: $who did not begin"; return 1; }
        fi
        [ "$who" = tool ] || last=$who
    done 6< <(apps_of "$name")
    for _ in 1 2 3 4 5 6; do ! in_front "$last" || { there=yes; break; }; sleep 0.5; done
    [ -n "$there" ] || { WHY="not played: $last is not in front; $(instead)"; return 1; }
    WHY="not kept: it did not come whole"
    if [ -n "$played_any" ]; then
        for _ in $(seq "$BEGIN"); do
            zero=$(tail -n "+$((lines + 1))" "$W/peer.log" | sed -n "s/^session goes: $name\\.. //p" | head -1)
            [ -z "$zero" ] || break
            alive || return 1
            sleep 0.5
        done
        [ -n "$zero" ] || return 1
    else
        zero=$(($(ms) + 1000))
        # The phone's clock beside this computer's, asked in between two readings of it.
        now=$(ms) k=$(a shell date +%s%3N 2>/dev/null | tr -dc 0-9)
        [ -n "$k" ] || return 1
        echo $((zero + k - (now + $(ms)) / 2)) >"$W/zero.txt"
    fi
    # What is done at which moment, by the session and by its programs.
    mapfile -t acts < <({ of_cell "$name" do; program_acts "$name"; } | sort -n)
    k=0
    [ $(($(ms) - zero)) -lt "$(first_record "$name")" ] || { WHY="not played: its apps were not all there before its recording began"; return 1; }
    while now=$(($(ms) - zero)); [ "$now" -lt "$lasts" ]; do
        alive || return 1
        while [ "$k" -lt "${#acts[@]}" ] && [ $((${acts[$k]%%$'\t'*} / 1000)) -le "$now" ]; do
            act "$name" "${acts[$k]#*$'\t'}" || { WHY="not kept: ${acts[$k]#*$'\t'} was not done"; ! needs mumla || keep_screen "$name"; return 1; }
            # Behind another, Mumla comes to the front to be tapped, and goes again.
            # Ended while it was in front, it leaves the phone to whatever was behind it, and nobody else is asked to stand there (the look of 2026-12-25).
            case ${acts[$k]#*$'\t'} in mumla-near) near=yes ;; mumla-on*) near='' ;; mumla-off) [ "$last" != mumla ] || last='' ;; esac
            k=$((k + 1))
        done
        # An act that is due comes first: a look takes a moment.
        if [ $((now - listened)) -ge $((LISTEN_EVERY * 1000)) ] && { [ "$k" -ge "${#acts[@]}" ] || [ $((${acts[$k]%%$'\t'*} / 1000 - now)) -gt 1500 ]; }; then
            silent || return 1
            [ ! -s "${STOP_FILE:-/dev/null}" ] || { HALT="the study stopped"; WHY="not kept: $HALT"; return 1; }
            [ -n "$near" ] || [ -z "$last" ] || still_in_front "$last" || { WHY="not kept: $last is no longer in front; $(instead)"; return 1; }
            listened=$now
        fi
        sleep 0.2
    done
    [ -z "$last" ] || still_in_front "$last" || { WHY="not kept: $last is no longer in front; $(instead)"; return 1; }
    while IFS=$'\t' read -r letter _ _ _ played <&6; do
        [ "$played" != yes ] || says "session whole: $name.$letter" "$lines" 60 || { WHY+=${SAID:+": $SAID"}; return 1; }
    done 6< <(apps_of "$name")
}
act() {
    case $2 in
        # The phone's own switch, from Android 12 on.
        mic-off) a shell cmd sensor_privacy enable 0 microphone >>"$W/acts.txt" 2>&1 && echo "$1 $(date -u +%T) mic-off" >>"$W/acts.txt" ;;
        *) act_program "$@" ;;
    esac
}
after() {
    local name=$1 folder=$W/sessions/$1 letter who played words
    WHY="not kept: what it left could not be gathered"
    mkdir -p "$folder" && cp "$W/plans/$name".* "$folder/" || return 1
    while IFS=$'\t' read -r letter who _ _ played; do
        [ "$played" != yes ] || mv "$W/apps/$name.$letter" "$folder/$letter" || return 1
        echo "$letter ${UID_OF[$who]}"
    done < <(apps_of "$name") >"$folder/uids.txt"
    [ ! -f "$W/zero.txt" ] || mv "$W/zero.txt" "$folder/"
    # Read once the recordings are closed, and before the way's own questions.
    net sensor-dump | grep '^sensor-' >"$folder/observer.txt"
    no_stranger "$W/state/$name.fence-after" && silent || return 1
    # A fence that counted none of this session's own packets does not stand where they go.
    [ "$(cut -d' ' -f2 "$W/state/$name.fence-after")" -gt "$(cut -d' ' -f2 "$W/state/$name.fence")" ] || { WHY="not kept: the fence saw none of its apps' packets"; return 1; }
    paste -d' ' "$W/state/$name.fence" "$W/state/$name.fence-after" | awk '{ print "packets", $7 - $3; print "bytes", $8 - $4 }' >"$folder/left.txt"
    echo "tool $(($(tools_own "$W/state/$name.fence-after.rules") - $(tools_own "$W/state/$name.fence.rules")))" >>"$folder/left.txt"
    ! grep -qw luanti <<<"$(apps_of "$name")" || still_in_game || { WHY="not kept: luanti was no longer in its game"; return 1; }
    if ! one_after "$name"; then
        # Too few packets are a wrong UID where an app of the lab's played, and would be so for every session. Of another program they are its own failure.
        [[ $HALT != "under UID "* ]] || apps_of "$name" | cut -f5 | grep -qx yes || HALT=''
        return 1
    fi
    if words=$(study judge "$folder"); then against no; return 0; fi
    WHY="not kept: $words"
    note "$name: $words"
    [[ $words != *"counted otherwise than sent"* ]] || against yes
    return 1
}
# Three sessions running that were counted otherwise than sent end the study: running on this emulator, whatever blocks its night is played in.
AGAINST=0
against() {
    local file=${STOP_FILE:+$STOP_FILE-against-$P}
    [ -z "$file" ] || [ ! -f "$file" ] || AGAINST=$(cat "$file")
    if [ "$1" = yes ]; then AGAINST=$((AGAINST + 1)); else AGAINST=0; fi
    [ -z "$file" ] || echo "$AGAINST" >"$file"
    [ "$AGAINST" -lt 3 ] || stop_study "three sessions running were counted otherwise than sent"
}
# After each try, whole or not: the microphones on again, no app of the study's running, and what a broken one left out of the way.
put_back() {
    local letter who
    [ -z "$(of_cell "$1" do)" ] || a shell cmd sensor_privacy disable 0 microphone >>"$W/acts.txt" 2>&1
    while IFS=$'\t' read -r letter who _; do
        [ "$who" = tool ] || a shell am force-stop "${PKG[$who]}" >/dev/null 2>&1 </dev/null
        [ ! -d "$W/apps/$1.$letter" ] || { mkdir -p "$W/broken/$1-apps"; mv "$W/apps/$1.$letter" "$W/broken/$1-apps/$letter-$(date -u +%H%M%S)"; }
    done < <(apps_of "$1")
    rm -f "$W/zero.txt"
}
eval "one_$(declare -f no_need_of_capture)"
no_need_of_capture() { [ -z "$STOPPED" ] && one_no_need_of_capture; }
eval "one_$(declare -f clean_up)"
clean_up() {
    stop_servers
    one_clean_up
    # What the emulator may have heard of this computer is nobody's to look at.
    [ -z "$HEARD" ] || rm -f "$W/capture.pcap"
}

# ---- The end.

label_all() {
    local folder done
    for folder in "$W"/sessions/*/; do
        [ -d "$folder" ] && [ ! -f "$folder/session.json" ] || continue
        if grep -qx "$(basename "$folder") network ok ok" "$W/network.txt" 2>/dev/null; then
            study label "${folder%/}" $(sed 's/^/--by /' "$W/made.txt")
        else
            tell "$(basename "$folder")" "not labelled: its network, or the run, was not the same after it"
        fi
    done | tee -a "$W/labels.txt"
    mapfile -t done < <(labelled)
    if [ "${#done[@]}" -gt 0 ]; then
        timeout -k 5 1800 python3 -I "$TOOL/study.py" beside "${done[@]}" --capture "$W/capture.pcap" --port "A=$PEER" --port "B=$ALSO" >"$W/beside.tsv" || note "the capture could not be read beside the traces"
    fi
    close_ledger
    SAME=$(awk -F'\t' '$2 == "same" || $2 == "nothing to compare"' "$W/beside.tsv" 2>/dev/null | wc -l)
    note "== $WHOLE of $PLANNED sessions whole, $SAME of ${#done[@]} as the capture has them, or with nothing to compare; $W"
    [ "$WHOLE" -eq "$PLANNED" ]
}

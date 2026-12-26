# SPDX-License-Identifier: Apache-2.0
# The two programs of other makers in the microphone's study, Mumla and Luanti, and their servers: how each is checked, set and played. Sourced by study.sh.
#
# Nothing is fetched here: PROGRAMS (~/.cache/datapavan/study1) holds the files, and programs.tsv the SHA-256 each must have. The two APKs are
# installed only where the maintainer gave their word for these two files (WITH_PROGRAMS=yes, night.py --with-programs), on the run's own emulator alone, which is removed at the end. The servers are Debian's packages, unpacked into the run's folder and run from there as the
# ordinary user, on this computer's loopback; the unpacked folder goes at the run's end.
#
# **One that cannot be played costs its own sessions and no other's:** DOWN says why, study.sh leaves those sessions unplayed, and the run goes on.
#
# What is read of the two programs is from their sources, Mumla 3.7.3 and Luanti 5.18.1, and since the trial of 2026-12-25 from an emulator of Android 14, the one version that plays them.
MUMLA=se.lublin.mumla LUANTI=net.minetest.minetest
PROGRAMS=${PROGRAMS:-$HOME/.cache/datapavan/study1}
declare -A SERVER=() DOWN=()
# Where Mumla's button "Connect" is on the screen.
CONNECT=''

# A copy in the run's folder of the file $1 of PROGRAMS, refused where it is not the one that programs.tsv names: what is hashed is what is then used.
checked() {
    local want copy=$W/programs/${1##*/}
    want=$(awk -F'\t' -v file="$1" '$2 == file { print $1 }' "$TOOL/programs.tsv")
    mkdir -p "$W/programs" && [ -n "$want" ] && cp "$PROGRAMS/$1" "$copy" 2>/dev/null && [ "$(sha256sum "$copy" | cut -d' ' -f1)" = "$want" ] ||
        { rm -f "$copy"; note "$1 is not the file it should be" >&2; return 1; }
    echo "$copy"
}
apk_of() { awk -F'\t' -v dir="$1/" 'index($2, dir) == 1 && $2 ~ /\.apk$/ { print $2 }' "$TOOL/programs.tsv"; }
# Installs the program $1 and sets it, or says in DOWN why not.
install_program() {
    local apk try
    apk=$(checked "$(apk_of "$1")") || { DOWN[$1]="$1 is not the file it should be"; return 1; }
    for try in 1 2 3; do
        ! LIMIT=300 a install --no-incremental -r "$apk" >"$W/install.txt" 2>&1 || break
        [ "$try" -lt 3 ] || { DOWN[$1]="$1 was not installed: $(tail -1 "$W/install.txt")"; return 1; }
        sleep "$AGAIN"
    done
    rm -f "$apk"
    "set_$1" || { DOWN[$1]="$1 could not be set"; return 1; }
}

# ---- What each is told, before its first start.
# A file on the emulator for an app that has not run yet, written by root and read back: its path, its owner, its SELinux context; the folder of it that is new
# and gets the same; its text on the standard input.
app_file() {
    local at=$1 owner=$2 context=$3 top=$4 text
    text=$(cat)
    root mkdir -p "$(dirname "$at")" && feed shell su 0 sh -c "'cat >$at'" <<<"$text" >/dev/null && root chown -R "$owner" "$top" && root chcon -R "$context" "$top" >/dev/null &&
        [ "$(root cat "$at" | tr -d '\r')" = "$text" ]
}
# Mumla: it sends all the time, whatever it hears ("continuous"), says nothing aloud, and is past its first screens. The names are those of Settings.java at 3.7.3.
set_mumla() {
    local uid at=/data/data/$MUMLA
    uid=$(uid_of $MUMLA)
    a shell pm grant $MUMLA android.permission.RECORD_AUDIO >/dev/null 2>&1 || return 1
    [ "$API" -lt 33 ] || a shell pm grant $MUMLA android.permission.POST_NOTIFICATIONS >/dev/null 2>&1
    [ -n "$uid" ] && app_file "$at/shared_prefs/${MUMLA}_preferences.xml" "$uid:$uid" "$(root stat -c %C "$at" | tr -d '\r')" "$at/shared_prefs" <<'X'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="audioInputMethod">continuous</string>
    <string name="defaultUsername">lab</string>
    <boolean name="firstRun" value="false" />
    <boolean name="useTts" value="false" />
    <boolean name="chatNotify" value="false" />
    <boolean name="autoReconnect" value="false" />
</map>
X
}
# Luanti reads minetest.conf in the folder "Minetest" of its files on the shared storage (Utils.java, porting_android.cpp and main.cpp at 5.18.1), which it makes at its
# first start where it is not there. It is there before, so that no start of it goes by the makers' settings: those ask their servers for updates and lists. The
# owner and group are those that Android gives an app's folder there (1078, ext_data_rw).
LUANTI_FILES=/data/media/0/Android/data/$LUANTI
set_luanti() {
    local uid
    uid=$(uid_of $LUANTI)
    [ -n "$uid" ] && luanti_settings | app_file "$LUANTI_FILES/files/Minetest/minetest.conf" "$uid:1078" u:object_r:media_rw_data_file:s0 "$LUANTI_FILES" &&
        root chmod -R u+rwX,g+rwXs,o-rwx "$LUANTI_FILES"
}
# Our server alone. An empty address is asked nothing (serverlistmgr.lua, dlg_version_info.lua). The menu opens on the tab that joins, with the server and the name
# filled in, and a name that is new is made at the same button. It walks on by itself from the moment it is in the game, by the setting that the key for walking on
# turns over (localplayer.cpp and game.cpp at 5.18.1): the key itself, pressed as the next app came to the front, was thrown away with all others, and the game stood
# still for a whole session, one packet a second in the place of ten (the trial of 2026-12-25). It sends its place by the picture's frames, ten a second only at rates like 60 and 30 of them (the survey of open programs'
# sources, client.cpp at 5.18.1): 30, whether it is in front or not.
luanti_settings() {
    printf '%s = %s\n' name lab address "$HOST" remote_port "$LUANTI_PORT" maintab_LAST online enable_split_login_register false serverlist_url '' update_information_url '' \
        contentdb_url '' send_pre_v25_init false enable_sound false viewing_range 20 fps_max 30 fps_max_unfocused 30 pause_on_lost_focus false autojump true \
        continuous_forward true
}

# ---- The servers.

unpack_servers() {
    [ -z "${SERVER[root]:-}" ] || return 0
    local file at
    mkdir -p "$W/servers/root" "$W/servers/home"
    while read -r file; do
        at=$(checked "$file") && dpkg-deb -x "$at" "$W/servers/root" || return 1
        rm -f "$at"
    done < <(awk -F'\t' '$2 ~ /^servers\// { print $2 }' "$TOOL/programs.tsv")
    # Luanti looks for its own files beside the folder it runs from.
    ln -s ../share "$W/servers/root/usr/libexec/share"
    SERVER[root]=$W/servers
}
serving() { # NAME PORT WORDS...: started as this user in the servers' folder, and waited for until its port is this computer's own
    local name=$1 port=$2
    shift 2
    (cd "$W/servers" && exec env -i PATH=/usr/bin:/bin HOME="$W/servers/home" LD_LIBRARY_PATH="$W/servers/root/usr/lib/x86_64-linux-gnu" QT_PLUGIN_PATH="$W/servers/root/usr/lib/x86_64-linux-gnu/qt5/plugins" \
        "$@") >"$W/servers/$name.log" 2>&1 &
    SERVER[$name]=$!
    for _ in $(seq 40); do
        kill -0 "${SERVER[$name]}" 2>/dev/null || return 1
        if [ -n "$(ss -Hlun "sport = :$port")" ]; then
            # On the loopback and nowhere else: the emulator reaches it as its host.
            [ -z "$(ss -Hltun "sport = :$port" | awk '$5 !~ /^127\.0\.0\.1:/')" ] || { note "$name listens elsewhere than on this computer's own address"; return 1; }
            return 0
        fi
        sleep 0.5
    done
    return 1
}
serve_mumble() {
    unpack_servers || return 1
    printf '%s\n' "database=$W/servers/mumble.sqlite" host=127.0.0.1 "port=$MUMBLE_PORT" serverpassword= bandwidth=558000 users=4 allowping=true bonjour=False logfile= >"$W/servers/mumble.ini"
    serving mumble "$MUMBLE_PORT" "$W/servers/root/usr/bin/mumble-server" -fg -ini "$W/servers/mumble.ini"
}
# A flat world of nothing but ground, so that who walks goes on walking; and so slowly, a twentieth of a block a second, that a whole session stays
# within the blocks of the map that were sent at its beginning: each new one is acknowledged by a packet more (the same survey). Debian's server also opens a TCP port for
# its counts, by default 30000 for each: a second server on this computer then ends at its start (the trial of 2026-12-25). It gets the number of the game's own port.
serve_luanti() {
    unpack_servers || return 1
    mkdir -p "$W/servers/world"
    printf '%s\n' 'gameid = minetest' 'backend = sqlite3' 'player_backend = sqlite3' 'auth_backend = sqlite3' 'mod_storage_backend = sqlite3' >"$W/servers/world/world.mt"
    printf '%s\n' 'bind_address = 127.0.0.1' "port = $LUANTI_PORT" 'server_announce = false' 'ipv6_server = false' 'mg_name = flat' 'mg_flags = nocaves,nodungeons,nodecorations,noores,light' \
        'mgflat_spflags = nolakes,nohills,nocaverns' 'enable_damage = false' 'creative_mode = true' 'mobs_spawn = false' 'max_users = 2' 'movement_speed_walk = 0.05' "prometheus_listener_address = 127.0.0.1:$LUANTI_PORT" >"$W/servers/luanti.conf"
    serving luanti "$LUANTI_PORT" "$W/servers/root/usr/libexec/luanti/luantiserver" --config "$W/servers/luanti.conf" --world "$W/servers/world" --gameid minetest --logfile ''
}
stop_server() {
    [ -n "${SERVER[$1]:-}" ] || return 0
    kill "${SERVER[$1]}" 2>/dev/null
    for _ in 1 2 3 4 5 6; do kill -0 "${SERVER[$1]}" 2>/dev/null || break; sleep 0.5; done
    kill -9 "${SERVER[$1]}" 2>/dev/null
    wait "${SERVER[$1]}" 2>/dev/null
    SERVER[$1]=''
}
# The servers' folder goes with them, also one that a run which broke off has left.
stop_servers() {
    stop_server mumble
    stop_server luanti
    [ ! -f "$W/servers/luanti.log" ] || tail -n 40 "$W/servers/luanti.log" >"$W/luanti.txt"
    [ ! -f "$W/servers/mumble.log" ] || tail -n 40 "$W/servers/mumble.log" >"$W/mumble.txt"
    rm -rf "${W:?}/servers" "${W:?}/programs"
    SERVER=()
}

# ---- What a person would do at the screen, by the screen's own list of what is on it.

# Where the button $1 is, "X Y", waited for up to $2 seconds.
button() {
    local latest=$((SECONDS + $2)) at='' list=/data/local/tmp/shapes-screen.xml
    while [ -z "$at" ] && [ "$SECONDS" -le "$latest" ]; do
        # The list of a moment ago is not this one's.
        a shell rm -f $list
        a shell uiautomator dump $list >/dev/null 2>&1
        at=$(a shell cat $list 2>/dev/null | study button "$1" 2>/dev/null)
        # Two numbers and nothing else are a place.
        [[ $at =~ ^[0-9]+\ [0-9]+$ ]] || { at=''; sleep 0.5; }
    done
    [ -n "$at" ] && echo "$at"
}
# Whether a line with $2 comes in the log of the server $1, past its first $3 such lines, within $4 seconds: what the program's own server says of it.
served() {
    local latest=$((SECONDS + $4))
    until [ "$(grep -c -- "$2" "$W/servers/$1.log")" -gt "$3" ]; do
        [ "$SECONDS" -le "$latest" ] && alive || return 1
        sleep 0.3
    done
}
# Mumla afresh, by a link to our server: it answers a link only where it is new (MumlaActivity.java, onCreate), with a question and a button "Connect".
ask_mumla() {
    a shell am force-stop $MUMLA >/dev/null 2>&1
    a shell am start -a android.intent.action.VIEW -d "mumble://lab@$HOST:$MUMBLE_PORT/" -n $MUMLA/.app.MumlaActivity >>"$W/starts.txt" 2>&1 || return 1
    CONNECT=$(button Connect 30)
}
# Taps it, and waits until the server has it in.
connect_mumla() {
    local before
    before=$(grep -c Authenticated "$W/servers/mumble.log")
    a shell input tap $CONNECT
    served mumble Authenticated "$before" "$1"
}
# Once a run, before any session: our server's certificate is nobody's that Mumla knows, and it asks. "Allow" keeps it for as long as the emulator is there.
meet_mumla() {
    local allow before
    ask_mumla || { keep_screen meet-mumla; return 1; }
    before=$(grep -c Authenticated "$W/servers/mumble.log")
    a shell input tap $CONNECT
    allow=$(button Allow 30) && a shell input tap $allow && served mumble Authenticated "$before" 20
    before=$?
    [ "$before" = 0 ] || keep_screen meet-mumla
    a shell am force-stop $MUMLA >/dev/null 2>&1
    return "$before"
}
# Where the button "Login" stands in Luanti's menu, "X Y". The game draws its menu itself, so that the screen's own list has nothing of it: the place is that of a picture of 5.18.1's tab "Join
# Game" at 2400 by 1080, the menu being in the middle and as large as the screen's short side lets it. Enter does not join there: the tab begins in the field that searches (the look of 2026-12-25).
login_at() {
    a shell wm size 2>/dev/null | grep -oE '[0-9]+x[0-9]+' | tail -1 | awk -Fx 'NF == 2 { w = $1 > $2 ? $1 : $2; h = $1 > $2 ? $2 : $1; printf "%d %d\n", w / 2 + 643 * h / 1080, 830 * h / 1080 }'
}
# Luanti's game on our server. Its first start unpacks its files, which may take a minute; then a tap on "Login" joins, once its menu is there. The
# server is a new one for each time: an old one still has the player that was cut off, and refuses a second of its name.
join_luanti() {
    local _ login
    login=$(login_at)
    [ -n "$login" ] || return 1
    a shell am force-stop $LUANTI >/dev/null 2>&1
    stop_server luanti
    serve_luanti || return 1
    a shell am start -n $LUANTI/.MainActivity >>"$W/starts.txt" 2>&1 || return 1
    for _ in $(seq 120); do ! on_top "$LUANTI/[a-z.]*GameActivity" || break; alive || return 1; sleep 1; done
    for _ in 1 2 3 4 5 6; do
        sleep "$MENU"
        a shell input tap $login
        ! served luanti 'joins game' 0 6 || break
    done
    grep -q 'joins game' "$W/servers/luanti.log" || return 1
    # The world comes, and it walks (luanti_settings), before another app is put in front of it.
    sleep "$MENU"
}
MENU=5
[ -z "$FAKE" ] || MENU=1
meet_luanti() {
    join_luanti
    local code=$?
    [ "$code" = 0 ] || keep_screen meet-luanti
    a shell am force-stop $LUANTI >/dev/null 2>&1
    return "$code"
}
# A game that its server lost is no other app in play.
still_in_game() { [ "$(grep -oE 'joins game|leaves game|times out' "$W/servers/luanti.log" | tail -1)" = 'joins game' ]; }

# What stands on the screen as a program does not do what it should, for who reads the run afterwards: a picture and the screen's own list.
keep_screen() {
    mkdir -p "$W/logs"
    a exec-out screencap -p >"$W/logs/$1-$(date -u +%H%M%S).png" 2>/dev/null
    a shell uiautomator dump /data/local/tmp/shapes-screen.xml >/dev/null 2>&1
    a shell cat /data/local/tmp/shapes-screen.xml >"$W/logs/$1-$(date -u +%H%M%S).xml" 2>/dev/null
}

# ---- In a session.

# Brings a program to where it waits for the session: Mumla with its question on the screen, connected to nothing; Luanti, in its game already, to the front.
begin_program() {
    case $1 in
        mumla) ask_mumla ;;
        luanti) a shell am start -n $LUANTI/.GameActivity >>"$W/starts.txt" 2>&1 ;;
    esac
}
# MOMENT<tab>WHAT for each thing the runner does to a program in the session $1. Mumla behind another comes to the front for some seconds to be tapped: Android lets a recording
# begin only there.
program_acts() {
    local letter who place _
    while IFS=$'\t' read -r letter who place _; do
        [ "$who" = mumla ] || continue
        awk -F'\t' -v place="$place" '$1 == "record" {
            if (place == "behind") printf "%d\tmumla-near\n", ($2 > 6000000 ? $2 - 6000000 : 0)
            printf "%d\tmumla-on %s\n%d\tmumla-off\n", $2, place, $2 + $3
        }' "$W/plans/$1.$letter.plan"
    done < <(apps_of "$1")
}
act_program() {
    case $2 in
        mumla-near) a shell am start -n $MUMLA/.app.MumlaActivity >>"$W/starts.txt" 2>&1 && CONNECT=$(button Connect 5) ;;
        # A connection sends, and records, from its first moment.
        "mumla-on "*)
            connect_mumla 10 || return 1
            [ "${2#* }" = front ] || { sleep 1; begin_program luanti; }
            ;;
        mumla-off) a shell am force-stop $MUMLA ;;
        *) return 1 ;;
    esac
}

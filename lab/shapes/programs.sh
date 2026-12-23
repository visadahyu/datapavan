# SPDX-License-Identifier: Apache-2.0
# The two programs of other makers in the microphone's study, Mumla and Luanti, and their servers: how each is checked, set and played. Sourced by study.sh.
#
# Nothing is fetched here: PROGRAMS (~/.cache/datapavan/study1) holds the files, and programs.tsv the SHA-256 each must have. The two APKs are
# installed only where the maintainer gave their word for these two files (WITH_PROGRAMS=yes, night.py --with-programs), on the run's own emulator alone, which is removed at the end. The servers are Debian's packages, unpacked into the run's folder and run from there as the
# ordinary user, on this computer's loopback; the unpacked folder goes at the run's end.
MUMLA=se.lublin.mumla LUANTI=net.minetest.minetest
PROGRAMS=${PROGRAMS:-$HOME/.cache/datapavan/study1}
declare -A SERVER=()

# The file $1 of PROGRAMS, refused where it is not the one that programs.tsv names.
checked() {
    local want
    want=$(awk -F'\t' -v file="$1" '$2 == file { print $1 }' "$TOOL/programs.tsv")
    [ -n "$want" ] && [ "$(sha256sum "$PROGRAMS/$1" 2>/dev/null | cut -d' ' -f1)" = "$want" ] || { note "$1 is not the file it should be"; return 1; }
    echo "$PROGRAMS/$1"
}
apk_of() { awk -F'\t' -v dir="$1/" 'index($2, dir) == 1 && $2 ~ /\.apk$/ { print $2 }' "$TOOL/programs.tsv"; }
install_program() {
    local apk
    apk=$(checked "$(apk_of "$1")" | tail -1) && [ -f "$apk" ] || { note "refused: $1 is not installed"; exit 1; }
    install_app "$apk" "$1"
    "set_$1" || end "$1 could not be set"
}

# ---- What each is told, before its first start.
# An app's own file on the emulator, written by root and given to the app: $1 the package, $2 the file below its data folder; its text on the standard input.
app_file() {
    local at=/data/data/$1/$2 uid
    uid=$(uid_of "$1")
    [ -n "$uid" ] && root mkdir -p "$(dirname "$at")" && feed shell su 0 sh -c "'cat >$at'" && root chown -R "$uid:$uid" "/data/data/$1/${2%%/*}" && root restorecon -R "/data/data/$1" >/dev/null 2>&1
}
# Mumla: it sends all the time, whatever it hears ("continuous"), says nothing aloud, and is past its first screens. The names are those of Settings.java at 3.7.3.
set_mumla() {
    a shell pm grant $MUMLA android.permission.RECORD_AUDIO >/dev/null 2>&1 || return 1
    [ "$API" -lt 33 ] || a shell pm grant $MUMLA android.permission.POST_NOTIFICATIONS >/dev/null 2>&1
    app_file $MUMLA "shared_prefs/${MUMLA}_preferences.xml" <<'X'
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
# Luanti: our server alone, no list of servers, no news, and a key that walks on until it is pressed again. It sends its place by the picture's frames, ten a
# second only at rates like 60 and 30 of them (the survey of open programs' sources, client.cpp at 5.18.1): 30, whether it is in front or not.
set_luanti() {
    luanti_settings | app_file $LUANTI files/minetest.conf
}
luanti_settings() {
    printf '%s = %s\n' name lab address "$HOST" remote_port "$LUANTI_PORT" serverlist_url '' update_information_url '' contentdb_url '' send_pre_v25_init false enable_sound false \
        viewing_range 20 fps_max 30 fps_max_unfocused 30 autojump true keymap_autoforward KEY_KEY_F
}

# ---- The servers.

unpack_servers() {
    [ -z "${SERVER[root]:-}" ] || return 0
    local file at
    SERVER[root]=$W/servers
    mkdir -p "$W/servers/root" "$W/servers/home"
    while read -r file; do
        at=$(checked "$file" | tail -1) && [ -f "$at" ] && dpkg-deb -x "$at" "$W/servers/root" || return 1
    done < <(awk -F'\t' '$2 ~ /^servers\// { print $2 }' "$TOOL/programs.tsv")
    # Luanti looks for its own files beside the folder it runs from.
    ln -s ../share "$W/servers/root/usr/libexec/share"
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
# within the blocks of the map that were sent at its beginning: each new one is acknowledged by a packet more (the same survey).
serve_luanti() {
    unpack_servers || return 1
    mkdir -p "$W/servers/world"
    printf '%s\n' 'gameid = minetest' 'backend = sqlite3' 'player_backend = sqlite3' 'auth_backend = sqlite3' 'mod_storage_backend = sqlite3' >"$W/servers/world/world.mt"
    printf '%s\n' 'bind_address = 127.0.0.1' "port = $LUANTI_PORT" 'server_announce = false' 'ipv6_server = false' 'mg_name = flat' 'mg_flags = nocaves,nodungeons,nodecorations,noores,light' \
        'mgflat_spflags = nolakes,nohills,nocaverns' 'enable_damage = false' 'creative_mode = true' 'mobs_spawn = false' 'max_users = 2' 'movement_speed_walk = 0.05' >"$W/servers/luanti.conf"
    serving luanti "$LUANTI_PORT" "$W/servers/root/usr/libexec/luanti/luantiserver" --config "$W/servers/luanti.conf" --world "$W/servers/world" --gameid minetest --logfile ''
}
stop_servers() {
    local name
    for name in mumble luanti; do
        [ -z "${SERVER[$name]:-}" ] || { kill "${SERVER[$name]}" 2>/dev/null; sleep 1; kill -9 "${SERVER[$name]}" 2>/dev/null; wait "${SERVER[$name]}" 2>/dev/null; }
    done
    [ -z "${SERVER[root]:-}" ] || { [ ! -f "$W/servers/luanti.log" ] || tail -n 40 "$W/servers/luanti.log" >"$W/luanti.txt"; rm -rf "${W:?}/servers"; }
    SERVER=()
}

# ---- In a session. **Not tried on Android yet:** the words below are from the two programs' sources, and the first dry run shows whether they hold.

begin_program() {
    case $1 in
        # Open, and connected to nothing: its recording begins with the session's.
        mumla) a shell am start -n $MUMLA/.app.MumlaActivity >>"$W/starts.txt" 2>&1 && sleep 3 ;;
        # Its menu's button stands where the last game was joined from; Enter joins.
        luanti) a shell am start -n $LUANTI/net.minetest.minetest.MainActivity >>"$W/starts.txt" 2>&1 && sleep 15 && a shell input keyevent KEYCODE_ENTER && sleep 8 && a shell input keyevent KEYCODE_F ;;
    esac
}
# MOMENT<tab>WHAT for each thing the runner does to a program in the session $1.
program_acts() {
    local letter who place _
    while IFS=$'\t' read -r letter who place _; do
        [ "$who" = mumla ] || continue
        awk -F'\t' -v place="$place" '$1 == "record" { printf "%d\tmumla-on %s\n%d\tmumla-off\n", $2, place, $2 + $3 }' "$W/plans/$1.$letter.plan"
    done < <(apps_of "$1")
}
act_program() {
    case $2 in
        # A connection sends from its first moment. Where another program is in front, that one is brought back.
        "mumla-on "*)
            a shell am start -a android.intent.action.VIEW -d "mumble://lab@$HOST:$MUMBLE_PORT/" -n $MUMLA/.app.MumlaActivity >>"$W/starts.txt" 2>&1 || return 1
            [ "${2#* }" = front ] || { sleep 1; a shell am start -n $LUANTI/net.minetest.minetest.GameActivity >>"$W/starts.txt" 2>&1; }
            ;;
        mumla-off) a shell am force-stop $MUMLA ;;
        *) return 1 ;;
    esac
}
